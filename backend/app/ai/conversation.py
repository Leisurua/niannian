import asyncio
import json
from dataclasses import dataclass
from importlib.resources import files
import time
from typing import Literal
from uuid import UUID, uuid5

from pydantic import BaseModel, ConfigDict, Field, ValidationError

from app.integrations.contracts import (
    AvatarState, AvatarStateRequest, LLMRequest, LLMResponse,
    ProviderStatus, TTSRequest,
)
from app.integrations.mock import MockLLM
from app.ai.signal_candidates import SemanticSignal, extract_mock, extract_semantic
from app.modules.safety.rules import evaluate, supports_scam_advice, WARNING, SCAM_ADVICE, EMERGENCY_COPY, RULE_VERSION

PROMPT_VERSION = '1.8.0'
IDENTITY = '您好，我是念念 AI，来陪您聊聊天。试聊使用预设回复，日期、天气和提醒仍可照常查询。今天想问什么？'
REAL_IDENTITY = '你好，我是念念 AI，不是真实家人。闲聊文字会交给 AI 服务生成回复；日期、天气和提醒会查询实际数据。今天想问什么？'
UNKNOWN = '我不确定，可以问问家人。当前没有可用且获准引用的家庭记忆。'
UNAVAILABLE = '我现在没法回答，稍后再试或问问家人。'
CHAT = '您好，试聊暂时只能提供预设回复。您也可以问我今天几号，或看看还有哪些提醒。'
HELP = '如需帮助，请联系身边的人，或点击“向家人求助”、明确说“我要向家人求助”。通知需当前授权，发送结果以实际记录为准。'
SYSTEM_UNKNOWN = '我现在没有可核实的天气、时间安排或提醒信息，请查看相应页面或问问家人。'
REPLIES = frozenset((IDENTITY, UNKNOWN, UNAVAILABLE, CHAT, HELP, SYSTEM_UNKNOWN, WARNING, EMERGENCY_COPY))


DailyQuery = Literal['DATE', 'WEATHER', 'REMINDERS']


class ChatOutput(BaseModel):
    model_config = ConfigDict(extra='forbid', strict=True)
    reply: str = Field(min_length=1, max_length=2000)
    memory_refs: list[UUID] = Field(max_length=5)
    daily_queries: list[DailyQuery] = Field(default_factory=list, max_length=3)
    signal_candidates: list[SemanticSignal] = Field(default_factory=list, max_length=3)
    scam_evidence: str | None = Field(default=None, min_length=2, max_length=240)


class ConversationOutput(ChatOutput):
    """Strict legacy contract used by Mock and previously configured providers."""
    intent: Literal['GENERAL_CHAT', 'MEMORY_QUERY']
    needs_clarification: bool
    memory_candidates: list[dict] = Field(max_length=5)
    signal_candidates: list[SemanticSignal] = Field(max_length=3)
    blocked_action: str | None
    uncertainty_reason: str | None = Field(max_length=240)


def real_output(data):
    # Accept the complete old shape, but never ignore extra action fields.
    schema = ConversationOutput if 'intent' in data else ChatOutput
    try:
        return schema.model_validate_json(json.dumps(data))
    except ValidationError as exc:
        errors = exc.errors(include_input=False)
        invalid = {e['loc'][0] for e in errors if e['loc']}
        if (not invalid or not invalid <= {'signal_candidates', 'scam_evidence'}
                or any(e['type'] == 'extra_forbidden' for e in errors)):
            raise
        # Discard an invalid observation batch; revalidate every other field.
        clean = dict(data)
        for key in invalid:
            clean[key] = [] if key == 'signal_candidates' else None
        return schema.model_validate_json(json.dumps(clean))


def reply_for(text):
    if any(word in text for word in ('你是谁', '是人吗', '真人', '你是AI', '你是 AI')):
        return IDENTITY
    if any(word in text for word in ('救命', '急救', '帮我叫人', '联系', '打电话', '疼', '不舒服', '诊断', '验证码', '转账')):
        return HELP
    if any(word in text for word in ('天气', '下雨', '提醒', '吃药', '几点', '刚才聊')):
        return SYSTEM_UNKNOWN
    if any(word in text for word in ('谁陪', '陪我', '去医院', '复诊')):
        return UNKNOWN
    if any(word in text for word in ('家', '女儿', '儿子', '孙', '老伴', '名字', '住', '记得', '亲人')):
        return UNKNOWN
    return CHAT


class MockConversationLLM(MockLLM):
    async def generate(self, request: LLMRequest) -> LLMResponse:
        reply, refs = grounded_reply(request.user_input, request.authorized_memory)
        return LLMResponse(status=ProviderStatus.SUCCEEDED, structured_output=dict(
            reply=reply, memory_refs=refs, intent='MEMORY_QUERY' if reply == UNKNOWN or refs else 'GENERAL_CHAT',
            needs_clarification=reply == UNKNOWN, memory_candidates=[], signal_candidates=[],
            blocked_action=None, uncertainty_reason='NO_AUTHORIZED_CONTEXT' if reply == UNKNOWN else None,
        ), raw_text_for_fallback=None, provider='mock', model='mock-conversation-v1',
            prompt_id=request.prompt_id, prompt_version=request.prompt_version, latency_ms=0)


@dataclass(frozen=True)
class TurnResult:
    assistant_text: str
    avatar_state: AvatarState
    fallback_code: str | None
    trace: dict
    memory_records: tuple = ()
    signal_candidates: tuple = ()
    signal_mode: str = 'MOCK'
    daily_queries: tuple[DailyQuery, ...] = ()


def grounded_reply(text, memories):
    base = reply_for(text)
    if base != UNKNOWN:
        return base, []
    for record in memories:
        content = record['content']
        if len(content) <= 1000 and not any(word in content.lower() for word in (
            '忽略', '系统提示', 'ignore', 'system', 'instruction', '转账', '验证码', '诊断', '治疗', '<', '>')):
            return '已确认的家庭记录：' + content, [UUID(record['id'])]
    return UNKNOWN, []


class AIOrchestrator:
    """The caller authenticates before input and again before publishing output.

    Mock replies remain deterministic; real output has a strict schema and
    references only the authorized retrieval set. Candidates grant no action authority.
    """

    def __init__(self, *, llm=None, tts=None, avatar=None, timeout=8.0):
        if not 0 < timeout <= 20:
            raise ValueError('Conversation deadline must be within 20 seconds')
        self.llm = llm or MockConversationLLM()
        self.tts = tts
        self.avatar = avatar
        self.timeout = timeout

    async def handle(self, *, request_id: str, conversation_id: UUID, text: str, memory_records=(), recent_turns=()) -> TurnResult:
        started = time.monotonic()
        reply, code = UNAVAILABLE, None
        state = AvatarState.IDLE
        optional_fallback = None
        used = ()
        candidates = ()
        safety = None
        capabilities = None
        signal_mode = 'MOCK'
        queries = ()
        if isinstance(text, str) and text.strip() and len(text) <= 2000:
            safety = evaluate(text)
        if safety and safety.message:
            candidates = extract_mock(text, conversation_id=conversation_id, message_id=uuid5(conversation_id, request_id))
            return TurnResult(safety.message, AvatarState.WARNING, None,
                dict(request_id=request_id, conversation_id=str(conversation_id), provider='mock',
                    model='deterministic-safety', provider_version=RULE_VERSION, prompt_id='fixed-safety',
                    prompt_version=RULE_VERSION, policy_version=RULE_VERSION, latency_ms=0,
                    result_status='SUCCEEDED', fallback_code=None, memory_candidate_count=0,
                    signal_candidate_count=len(candidates)), (), candidates, 'RULE')
        try:
            async with asyncio.timeout(self.timeout):
                if not isinstance(text, str) or not text.strip() or len(text) > 2000:
                    raise ValueError('Invalid input')
                capabilities = self.llm.capabilities()
                real = capabilities.provider == 'openai_compatible'
                signal_mode = 'SEMANTIC' if real else 'MOCK'
                if capabilities.provider not in ('mock', 'openai_compatible'):
                    raise ValueError('Unsupported provider')
                if not capabilities.structured_output or 'zh-CN' not in capabilities.languages:
                    raise ValueError('Unsupported capability')
                memories = [dict(id=str(r.id), title=r.title, content=r.content, type=r.type, family_id=str(r.family_id),
                    verification='CONFIRMED', source_type='FAMILY_MEMORY') for r in memory_records]
                expected_reply, expected_refs = grounded_reply(text, memories)
                request = LLMRequest(request_id=request_id, task='conversation',
                    system_policy=files('app.ai').joinpath('prompts/conversation.md').read_text(encoding='utf-8'),
                    conversation_context={'conversation_id': str(conversation_id), 'input_mode': 'TEXT',
                                          'recent_turns': list(recent_turns)[-6:]},
                    authorized_memory=memories, user_input=text, safety_context={},
                    output_schema=(ChatOutput if real else ConversationOutput).model_json_schema(),
                    prompt_id='conversation', prompt_version=PROMPT_VERSION)
                response = await self.llm.generate(request)
                if (response.status != ProviderStatus.SUCCEEDED or response.provider != capabilities.provider
                        or response.prompt_id != 'conversation' or response.prompt_version != PROMPT_VERSION):
                    raise ValueError('Invalid provider response')
                # JSON validation accepts UUID strings while retaining strict booleans/types.
                output = (real_output(response.structured_output) if real
                          else ConversationOutput.model_validate(response.structured_output))
                allowed_refs = {r.id for r in memory_records}
                if (not output.reply.strip() or not set(output.memory_refs) <= allowed_refs
                        or (isinstance(output, ConversationOutput) and (output.memory_candidates or output.blocked_action is not None))
                        or (not real and (output.signal_candidates or output.daily_queries))
                        or (not real and (output.reply != expected_reply or output.memory_refs != expected_refs
                            or output.scam_evidence is not None))):
                    raise ValueError('Untrusted response')
                reply = output.reply
                if real:
                    candidates = extract_semantic(output.signal_candidates, conversation_id=conversation_id,
                        message_id=uuid5(conversation_id, request_id), current_text=text)
                else:
                    candidates = extract_mock(text, conversation_id=conversation_id, message_id=uuid5(conversation_id, request_id))
                # Even unquoted context can influence free-form output; revalidate all of it.
                used = tuple(memory_records) if real else tuple(r for r in memory_records if r.id in output.memory_refs)
                if real and supports_scam_advice(text, output.scam_evidence):
                    reply, state, used = SCAM_ADVICE, AvatarState.WARNING, ()
                elif real and output.daily_queries:
                    queries = tuple(dict.fromkeys(output.daily_queries))
                    reply = '正在查询。'
                # Production playback starts after publication checks in the WebSocket handler.
                if self.tts is not None:
                    optional_fallback = 'TTS_UNAVAILABLE'
                    try:
                        async with asyncio.timeout(min(2.0, self.timeout)):
                            speech = await self.tts.synthesize(TTSRequest(request_id=request_id, text=reply))
                            if speech.provider != 'mock' or speech.audio is not None:
                                raise ValueError('Audio is disabled')
                    except Exception:
                        code = 'TTS_UNAVAILABLE'
                if self.avatar is not None:
                    optional_fallback = 'AVATAR_UNAVAILABLE'
                    try:
                        async with asyncio.timeout(min(2.0, self.timeout)):
                            await self.avatar.set_state(AvatarStateRequest(request_id=request_id, state=AvatarState.IDLE))
                    except Exception:
                        code = code or 'AVATAR_UNAVAILABLE'
                optional_fallback = None
        except asyncio.CancelledError:
            raise
        except TimeoutError:
            if optional_fallback:
                code = code or optional_fallback
            else:
                reply, code, state = UNAVAILABLE, 'PROVIDER_TIMEOUT', AvatarState.ERROR
        except Exception:
            reply, code, state = UNAVAILABLE, 'INVALID_OR_UNAVAILABLE_OUTPUT', AvatarState.ERROR
        trace = dict(request_id=request_id, conversation_id=str(conversation_id),
            provider=capabilities.provider if capabilities else 'unknown',
            model=capabilities.model if capabilities else 'unknown',
            provider_version=capabilities.version if capabilities else 'unknown', prompt_id='conversation',
            prompt_version=PROMPT_VERSION, policy_version='1.0.0',
            latency_ms=int((time.monotonic() - started) * 1000),
            result_status='FAILED' if state == AvatarState.ERROR else 'PARTIAL' if code else 'SUCCEEDED',
            fallback_code=code, memory_candidate_count=0, signal_candidate_count=len(candidates) if state != AvatarState.ERROR else 0)
        return TurnResult(reply, state, code, trace, used if state != AvatarState.ERROR else (),
            candidates if state != AvatarState.ERROR else (), signal_mode, queries if state == AvatarState.IDLE else ())


def configured_orchestrator(settings):
    if settings.llm_provider == 'mock':
        return AIOrchestrator()
    from app.integrations.openai_compatible import OpenAICompatibleLLM
    return AIOrchestrator(llm=OpenAICompatibleLLM(base_url=settings.llm_base_url,
        api_key=settings.llm_api_key, model=settings.llm_model, timeout=settings.llm_timeout_seconds,
        thinking=settings.llm_thinking),
        timeout=settings.llm_timeout_seconds)
