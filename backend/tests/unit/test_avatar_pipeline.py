import asyncio
import base64
from contextlib import asynccontextmanager
from io import BytesIO
import json
from types import SimpleNamespace

import httpx
from PIL import Image
import pytest
from sqlalchemy.orm.exc import StaleDataError

from app.integrations import avatar_preprocess
from app.integrations.avatar_preprocess import PreparationError, place_face
from app.modules.avatar import worker
from app.modules.avatar.pipeline import ImageEditor, PipelineError, normalize_illustration
from app.platform.config import Settings


def settings(provider):
    return SimpleNamespace(avatar_generation_enabled=True, app_env='dev', avatar_image_timeout=30,
        avatar_image_provider=provider, avatar_image_base_url='https://image.example.invalid/api',
        avatar_image_api_key='fictional-secret', avatar_image_model='fictional-editor')


def picture(mode='RGB'):
    out = BytesIO(); Image.new(mode, (512, 512), 'white').save(out, format='PNG'); return out.getvalue()


@pytest.mark.parametrize('provider,model', [('qwen', 'fictional-editor'),
    ('doubao', 'doubao-seedream-5-0-pro-260628'), ('doubao', 'doubao-seedream-4-0-250828')])
def test_provider_photo_edit_contract_and_download_does_not_forward_token(provider, model):
    seen = []
    raw = picture()
    def handler(request):
        seen.append(request)
        if request.method == 'GET':
            assert 'Authorization' not in request.headers
            return httpx.Response(200, content=raw)
        assert request.headers['Authorization'] == 'Bearer fictional-secret'
        body = json.loads(request.content)
        assert body['model'] == model
        if provider == 'qwen':
            assert request.url.path.endswith('/services/aigc/multimodal-generation/generation')
            assert body['input']['messages'][0]['content'][0]['image'].startswith('data:image/jpeg;base64,')
            assert body['parameters']['n'] == 1
            return httpx.Response(200, json={'output': {'choices': [{'message': {'content': [
                {'image': 'https://dashscope-test.oss-cn-beijing.aliyuncs.com/generated.png?signature=fictional'}]}}]}})
        assert request.url.path.endswith('/images/generations')
        assert body['response_format'] == 'b64_json' and body['image'].startswith('data:image/jpeg;base64,')
        assert body['watermark'] is False
        if model == 'doubao-seedream-5-0-pro-260628':
            assert body['size'] == '1024x1024' and body['output_format'] == 'jpeg'
        else:
            assert body['size'] == '2048x2048' and 'output_format' not in body
        return httpx.Response(200, json={'data': [{'b64_json': base64.b64encode(raw).decode()}]})
    config = settings(provider); config.avatar_image_model = model
    result = asyncio.run(ImageEditor(config, httpx.MockTransport(handler)).edit(b'fictional-photo', 'image/jpeg'))
    with Image.open(BytesIO(result)) as image:
        assert image.mode == 'RGBA' and image.size == (512, 512)
    assert len(seen) == (2 if provider == 'qwen' else 1)


@pytest.mark.parametrize('url', ['http://127.0.0.1/private', 'https://evil.invalid/p',
    'https://dashscope-test.oss-cn-beijing.aliyuncs.com.evil.invalid/x',
    'https://user@dashscope-test.oss-cn-beijing.aliyuncs.com/x'])
def test_qwen_output_url_is_restricted_to_provider_storage(url):
    seen = []
    def handler(request):
        seen.append(request)
        return httpx.Response(200, json={'output': {'choices': [{'message': {'content': [{'image': url}]}}]}})
    with pytest.raises(PipelineError) as error:
        asyncio.run(ImageEditor(settings('qwen'), httpx.MockTransport(handler)).edit(b'photo', 'image/jpeg'))
    assert error.value.code == 'IMAGE_EDIT_FAILED' and len(seen) == 1


@pytest.mark.parametrize('network_error', [httpx.ReadTimeout, httpx.RemoteProtocolError])
def test_interrupted_exchange_is_unknown_and_does_not_retry_paid_generation(network_error):
    calls = []
    def handler(request):
        calls.append(request)
        raise network_error('fictional-private-provider-error')
    with pytest.raises(PipelineError) as error:
        asyncio.run(ImageEditor(settings('doubao'), httpx.MockTransport(handler)).edit(b'photo', 'image/jpeg'))
    assert error.value.code == 'IMAGE_RESULT_UNKNOWN' and len(calls) == 1
    assert 'private' not in str(error.value)


@pytest.mark.parametrize('status,body,code', [
    (400, {'error': {'code': 'InputImageSensitiveContentDetected'}}, 'IMAGE_CONTENT_REJECTED'),
    (400, {'error': {'code': 'InputImageSensitiveContentDetected.PrivacyInformation'}}, 'IMAGE_REAL_PERSON_RESTRICTED'),
    (400, {'error': {'code': 'OutputImageSensitiveContentDetected.PolicyViolation'}}, 'IMAGE_CONTENT_REJECTED'),
    (400, {'error': {'code': 'InputImageRiskDetection'}}, 'IMAGE_CONTENT_REJECTED'),
    (400, {'error': {'code': 'InvalidParameter.TaskTypeConstraint'}}, 'IMAGE_SERVICE_REQUEST_REJECTED'),
    (400, {'error': {'code': 'ContentSecurityDetectionError'}}, 'IMAGE_SERVICE_UNAVAILABLE'),
    (200, {'data': [{'error': {'code': 'OutputImageSensitiveContentDetected'}}]}, 'IMAGE_CONTENT_REJECTED'),
    (200, {'data': [{'b64_json': '!'}]}, 'IMAGE_RESPONSE_INVALID'),
    (200, {'data': []}, 'IMAGE_RESPONSE_INVALID'),
    (401, {'error': {'message': 'fictional-private-provider-error'}}, 'IMAGE_SERVICE_ACCESS_DENIED'),
    (429, {}, 'IMAGE_SERVICE_LIMIT_REACHED'),
    (503, {}, 'IMAGE_SERVICE_UNAVAILABLE'),
])
def test_image_provider_failures_are_classified_without_exposing_messages(status, body, code):
    calls = []

    def handler(request):
        calls.append(request)
        return httpx.Response(status, json=body)

    with pytest.raises(PipelineError) as error:
        asyncio.run(ImageEditor(settings('doubao'), httpx.MockTransport(handler)).edit(b'photo', 'image/jpeg'))
    assert str(error.value) == code and len(calls) == 1


def test_api_with_external_avatar_worker_needs_metadata_only():
    config = dict(avatar_generation_enabled=True, avatar_image_base_url='https://image.example.invalid/api',
        avatar_image_model='fictional-editor')
    assert Settings(avatar_worker_external=True, **config).avatar_generation_enabled
    with pytest.raises(ValueError, match='THA3 worker configuration'):
        Settings(**config)


def test_avatar_worker_stays_available_after_cycle_failure(monkeypatch):
    database = object()
    attempts = []

    @asynccontextmanager
    async def session_factory():
        yield database

    async def maintenance(db):
        assert db is database
        attempts.append('maintenance')
        if len(attempts) == 1:
            raise StaleDataError('fictional private database detail')
        raise asyncio.CancelledError

    async def delay(seconds):
        attempts.append(seconds)

    monkeypatch.setattr('app.platform.db.session_factory', session_factory)
    monkeypatch.setattr('app.platform.storage.S3Storage', lambda settings: object())
    monkeypatch.setattr(worker, 'get_settings', lambda: SimpleNamespace(avatar_worker_external=False))
    monkeypatch.setattr(worker.service, 'maintenance', maintenance)
    monkeypatch.setattr(worker.asyncio, 'sleep', delay)
    with pytest.raises(asyncio.CancelledError):
        asyncio.run(worker.serve())
    assert attempts == ['maintenance', 5, 'maintenance']


def test_face_placement_creates_tha3_layout_and_rejects_bad_bounds():
    image = Image.new('RGBA', (400, 600))
    image.paste((255, 128, 20, 255), (100, 100, 200, 200))
    placed = place_face(image, (100, 100, 100, 100))
    with Image.open(BytesIO(placed)) as result:
        assert result.size == (512, 512) and result.mode == 'RGBA'
        assert result.getpixel((256, 142)) == (255, 128, 20, 255)
        assert result.getpixel((0, 0))[3] == 0
    with pytest.raises(ValueError): place_face(image, (-20, 100, 100, 100))
    with pytest.raises(PipelineError): normalize_illustration(b'not-an-image')


def test_face_placement_normalizes_nearly_opaque_cutout():
    image = Image.new('RGBA', (400, 600))
    image.paste((255, 128, 20, 251), (180, 160, 240, 240))
    with Image.open(BytesIO(place_face(image, (120, 80, 180, 220)))) as result:
        assert result.getchannel('A').getextrema() == (0, 255)
    image.putalpha(100)
    with pytest.raises(PreparationError, match='PREPARE_CUTOUT_INVALID'):
        place_face(image, (120, 80, 180, 220))


def test_preprocessing_cli_distinguishes_no_face_and_multiple_faces(monkeypatch):
    def reject(*args):
        raise PreparationError(reason)

    monkeypatch.setattr(avatar_preprocess, 'prepare', reject)
    monkeypatch.setattr('sys.argv', ['avatar_preprocess', '--cascade', 'cascade', '--models', 'models'])
    for reason in ('PREPARE_NO_FACE', 'PREPARE_MULTIPLE_FACES'):
        monkeypatch.setattr('sys.stdin', SimpleNamespace(buffer=BytesIO(b'fictional image')))
        with pytest.raises(SystemExit) as result:
            avatar_preprocess.main()
        assert result.value.code == avatar_preprocess.PREPARE_EXIT_CODES[reason]
