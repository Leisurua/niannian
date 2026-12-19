import asyncio
from datetime import timedelta
from threading import Event
from uuid import UUID

import pytest
from app.modules.conversation import proactive, summary
from app.modules.conversation.models import Conversation
from app.platform.config import get_settings
from app.platform.identifiers import utcnow
from app.worker.tasks import run_one
from sqlalchemy import text

from backend.tests.support import (
    URL,
    grant,
    handshake,
    household,
    login,
    post,
    start,
    ws_frame,
)

pytestmark = pytest.mark.skipif(not URL, reason='Explicit disposable TEST_DATABASE_URL required')


def self_grant(client, home):
    result = post(client, '/v1/consents', home[4], dict(family_id=home[0], subject_user_id=home[3],
        grantee_user_id=home[3], scope='CONVERSATION_SUMMARY', source='SETTINGS'))
    assert result.status_code == 201, result.text
    return result.json()['id']


def converse(client, home, utterance='你好，今天想种花', end=True):
    cid = start(client, home)
    with client.websocket_connect('/v1/ws/conversations/' + cid, headers=home[4]) as ws:
        handshake(ws, cid)
        ws.send_json(ws_frame(cid, 'text.input', 2, {'text': utterance}))
        assert ws.receive_json()['payload']['state'] == 'THINKING'
        assert ws.receive_json()['type'] == 'assistant.text'
        assert ws.receive_json()['type'] == 'assistant.state'
        if end:
            ws.send_json(ws_frame(cid, 'session.end', 3, {'reason': 'USER'}))
            assert ws.receive_json()['type'] == 'assistant.state'
    return cid


def drain(factory):
    async def work():
        for _ in range(30):
            if not await run_one(factory):
                return
        pytest.fail('Summary tasks failed to drain')
    asyncio.run(work())


def read(client, cid, headers, reason='FAMILY_CHECK_IN'):
    return client.get('/v1/conversations/' + cid, headers={**headers, **({'X-Access-Reason': reason} if reason else {})})


def test_current_recap_and_repeat_use_only_authorized_topics(system, monkeypatch):
    from app.modules.conversation import api
    client, engine, _, _ = system
    home = household(client)
    grant(client, home, 'CONVERSATION_SUMMARY')
    generated = []
    generate = api.generate_turn

    async def track_generation(*args, **kwargs):
        generated.append(args[5])
        return await generate(*args, **kwargs)

    monkeypatch.setattr(api, 'generate_turn', track_generation)
    cid = start(client, home)
    with client.websocket_connect('/v1/ws/conversations/' + cid, headers=home[4]) as ws:
        handshake(ws, cid)

        def recap(sequence, command='text.input'):
            ws.send_json(ws_frame(cid, command, sequence, {'text': '刚才聊了什么？'} if command == 'text.input' else {}))
            reply = ws.receive_json()
            assert reply['type'] == 'assistant.text' and reply['in_reply_to'] == sequence
            assert reply['payload']['source_labels'] == [summary.SOURCE]
            assert ws.receive_json()['payload']['state'] == 'IDLE'
            return reply['payload']['text']

        assert '检查本人回顾授权' in recap(2)
        consent_id = self_grant(client, home)
        assert '还没有可回顾' in recap(3)
        utterance = '今天想种花，synthetic-private-recap'
        ws.send_json(ws_frame(cid, 'text.input', 4, {'text': utterance}))
        assert ws.receive_json()['payload']['state'] == 'THINKING'
        assert ws.receive_json()['type'] == 'assistant.text'
        assert ws.receive_json()['type'] == 'assistant.state'
        with engine.begin() as conn:
            conn.execute(text('UPDATE conversation SET summary_text=:value WHERE id=:id'),
                {'value': '\n'.join((summary.TOPICS[0], summary.LEGACY_TOPICS[0])), 'id': cid})
        recalled = recap(5)
        assert summary.TOPICS[0] in recalled and 'synthetic-private-recap' not in recalled
        assert summary.TOPICS[3] in recalled and summary.LEGACY_TOPICS[0] not in recalled
        assert recap(6, 'repeat') == recalled

        ws.send_json(ws_frame(cid, 'text.input', 7, {'text': '今天少打扰我'}))
        pause = ws.receive_json()['payload']
        assert pause['source_labels'] == ['主动陪伴设置']
        assert ws.receive_json()['payload']['state'] == 'IDLE'
        ws.send_json(ws_frame(cid, 'repeat', 8))
        assert ws.receive_json()['payload'] == pause
        assert ws.receive_json()['payload']['state'] == 'IDLE'

        assert recap(9) == recalled
        assert post(client, '/v1/consents/' + consent_id + '/revoke', home[4]).status_code == 201
        assert '检查本人回顾授权' in recap(10, 'repeat')
        assert '检查本人回顾授权' in recap(11)
    assert generated == [utterance]


@pytest.mark.parametrize('change', ['revoke', 'expire'])
def test_previous_recap_rechecks_last_session_without_falling_back(system, change):
    client, engine, factory, _ = system
    home = household(client)
    consent_id = self_grant(client, home)
    converse(client, home, '你是谁')
    previous = converse(client, home, '今天想种花，synthetic-private-recap')
    drain(factory)
    cid = start(client, home)
    with client.websocket_connect('/v1/ws/conversations/' + cid, headers=home[4]) as ws:
        handshake(ws, cid)

        def ask(sequence, query=None):
            ws.send_json(ws_frame(cid, 'text.input' if query else 'repeat', sequence, {'text': query} if query else {}))
            event = ws.receive_json()
            assert event['type'] == 'assistant.text'
            assert event['payload']['source_labels'] == [summary.PREVIOUS_SOURCE]
            assert ws.receive_json()['payload']['state'] == 'IDLE'
            return event['payload']['text']

        answer = ask(2, '念念，我们上次聊了什么？')
        assert '日常生活' in answer and 'synthetic-private-recap' not in answer
        assert ask(3, '接着上次聊') == answer
        if change == 'revoke':
            assert post(client, '/v1/consents/' + consent_id + '/revoke', home[4]).status_code == 201
        else:
            with engine.begin() as conn:
                conn.execute(text('UPDATE conversation SET summary_retention_until=now() WHERE id=:id'), {'id': previous})
        assert '没有可用的回顾' in ask(4)


def test_standing_grant_two_sessions_reason_audit_and_revoke(system):
    client, engine, factory, _ = system
    home = household(client)
    self_grant(client, home)
    sharing = grant(client, home, 'CONVERSATION_SUMMARY')
    ids = [converse(client, home), converse(client, home, '你是谁')]
    assert all(read(client, cid, home[2]).json()['summary'] is None for cid in ids)
    drain(factory)
    for cid in ids:
        assert read(client, cid, home[2], None).status_code == 422
        assert read(client, cid, home[2], 'free text').status_code == 422
        response = read(client, cid, home[2])
        assert response.status_code == 200 and response.json()['summary_status'] == 'READY'
        assert response.headers['cache-control'] == 'no-store'
        assert response.json()['summary'] in summary.TOPICS
    with engine.connect() as conn:
        assert conn.execute(text("SELECT count(*) FROM consent WHERE scope='CONVERSATION_SUMMARY' AND grantee_user_id<>subject_user_id")).scalar() == 1
        assert conn.execute(text("SELECT count(*) FROM consent WHERE scope='NOTIFICATION_TO_FAMILY'")).scalar() == 0
        assert set(conn.execute(text("SELECT DISTINCT kind FROM task_outbox")).scalars()) == {'CONVERSATION_SUMMARY'}
        audits = conn.execute(text("SELECT reason, metadata_redacted FROM audit_log WHERE action='CONVERSATION_READ' AND actor_user_id=:id"), {'id': home[1]}).all()
        assert len(audits) == 4 and all(row.reason == 'FAMILY_CHECK_IN' for row in audits)
        assert all(not row.metadata_redacted for row in audits)
    assert post(client, '/v1/consents/' + sharing + '/revoke', home[4]).status_code == 201
    assert all(read(client, cid, home[2]).status_code == 404 for cid in ids)
    assert all(read(client, cid, home[4], None).json()['summary'] for cid in ids)


@pytest.mark.parametrize('provider', ['mock', 'openai_compatible'])
def test_summary_denial_preserves_basic_conversation_and_never_stores_raw_text(system, monkeypatch, provider):
    from app.ai.conversation import MockConversationLLM
    monkeypatch.setattr(MockConversationLLM, 'provider', provider, raising=False)
    client, engine, factory, _ = system
    home = household(client)
    grant(client, home, 'CONVERSATION_SUMMARY')
    cid = converse(client, home, 'synthetic-private-unapproved-text')
    assert post(client, '/v1/conversations/' + cid + '/summary', home[4]).status_code == 403
    with engine.connect() as conn:
        row = conn.execute(text('SELECT summary_text, provider_metadata FROM conversation')).one()
        assert row.summary_text is None and 'synthetic-private' not in str(row)
        assert conn.execute(text('SELECT count(*) FROM task_outbox')).scalar() == 0


def test_latest_summary_requires_reason_and_current_authorization(system):
    client, engine, factory, _ = system
    home = household(client)
    path = f'/v1/families/{home[0]}/members/{home[3]}/latest-conversation-summary'
    headers = {**home[2], 'X-Access-Reason': 'FOLLOW_UP'}
    assert client.get(path, headers=home[2]).status_code == 422
    assert client.get(path, headers=headers).status_code == 403
    self_grant(client, home)
    sharing = grant(client, home, 'CONVERSATION_SUMMARY')
    assert client.get(path, headers=headers).json()['summary'] is None
    converse(client, home)
    newest = converse(client, home, '你是谁')
    drain(factory)
    response = client.get(path, headers=headers)
    assert response.status_code == 200 and response.headers['cache-control'] == 'no-store'
    assert response.json() == dict(family_id=home[0], owner_user_id=home[3], summary_status='READY', summary=summary.TOPICS[1])
    with engine.connect() as conn:
        assert conn.execute(text("SELECT count(*) FROM audit_log WHERE action='CONVERSATION_READ' AND target_id=:id AND reason='FOLLOW_UP'"),
                            {'id': newest}).scalar() == 1
    _, outsider = login(client, 'demo-caregiver')
    assert client.get(path, headers={**outsider, 'X-Access-Reason': 'FOLLOW_UP'}).status_code in (403, 404)
    assert post(client, '/v1/consents/' + sharing + '/revoke', home[4]).status_code == 201
    assert client.get(path, headers=headers).status_code == 403


@pytest.mark.parametrize('change', ['self_revoke', 'reader_expiry', 'owner_membership', 'reader_membership', 'deleted', 'deleted_state', 'retention', 'other_family'])
@pytest.mark.parametrize('provider', ['mock', 'openai_compatible'])
def test_summary_current_permissions_and_resource_states(system, monkeypatch, change, provider):
    from app.ai.conversation import MockConversationLLM
    monkeypatch.setattr(MockConversationLLM, 'provider', provider, raising=False)
    client, engine, factory, _ = system
    home = household(client)
    own = self_grant(client, home)
    sharing = grant(client, home, 'CONVERSATION_SUMMARY')
    cid = converse(client, home)
    with engine.connect() as conn:
        assert conn.execute(text("SELECT provider_metadata->>'provider' FROM conversation WHERE id=:id"), {'id': cid}).scalar() == provider
    drain(factory)
    assert read(client, cid, home[2]).json()['summary']
    headers = home[2]
    if change == 'self_revoke':
        assert post(client, '/v1/consents/' + own + '/revoke', home[4]).status_code == 201
    elif change == 'other_family':
        _, headers = login(client, 'demo-caregiver')
    else:
        with engine.begin() as conn:
            if change == 'reader_expiry':
                conn.execute(text("UPDATE consent SET expires_at=now()-interval '1 second' WHERE id=:id"), {'id': sharing})
            elif change in ('owner_membership', 'reader_membership'):
                conn.execute(text("UPDATE family_member SET status='REVOKED' WHERE user_id=:id"), {'id': home[3] if change == 'owner_membership' else home[1]})
            elif change == 'deleted':
                conn.execute(text('UPDATE conversation SET deleted_at=now() WHERE id=:id'), {'id': cid})
            elif change == 'deleted_state':
                conn.execute(text("UPDATE conversation SET status='DELETED' WHERE id=:id"), {'id': cid})
            else:
                conn.execute(text("UPDATE conversation SET summary_retention_until=now()-interval '1 second' WHERE id=:id"), {'id': cid})
    response = read(client, cid, headers)
    if change in ('self_revoke', 'retention'):
        assert response.status_code == 200 and response.json()['summary'] is None
        drain(factory)
        with engine.connect() as conn:
            assert conn.execute(text('SELECT summary_text FROM conversation WHERE id=:id'), {'id': cid}).scalar() is None
    else:
        assert response.status_code == 404


def test_empty_failure_no_raw_fallback_dead_task_and_old_version_fence(system):
    client, engine, factory, _ = system
    home = household(client); own = self_grant(client, home)
    empty = start(client, home)
    assert post(client, '/v1/conversations/' + empty + '/summary', home[4]).json()['status'] == 'FAILED'
    cid = converse(client, home)
    async def prepare():
        async with factory() as db:
            row = await db.get(Conversation, UUID(cid))
            result = row.summary_version, await summary.prepare(db, row.id, row.summary_version)
            await db.commit()
            return result
    version, prepared = asyncio.run(prepare())
    assert post(client, '/v1/consents/' + own + '/revoke', home[4]).status_code == 201
    async def stale():
        async with factory() as db:
            await summary.complete(db, UUID(cid), version, prepared)
            await db.commit()
    asyncio.run(stale()); drain(factory)
    assert read(client, cid, home[4], None).json()['summary'] is None
    self_grant(client, home)
    cid2 = converse(client, home)
    with engine.begin() as conn:
        conn.execute(text("UPDATE task_outbox SET status='DEAD' WHERE resource_id=:id AND kind='CONVERSATION_SUMMARY'"), {'id': cid2})
    async def maintenance():
        async with factory() as db:
            await summary.maintenance(db); await db.commit()
    asyncio.run(maintenance())
    result = read(client, cid2, home[4], None).json()
    assert result['summary_status'] == 'FAILED' and result['summary'] is None


def test_legacy_weather_recap_keeps_one_theme_when_updated(system):
    client, engine, factory, _ = system
    home = household(client)
    self_grant(client, home)
    cid = converse(client, home)
    with engine.begin() as conn:
        conn.execute(text("UPDATE conversation SET summary_text=:value, summary_status='READY' WHERE id=:id"),
            {'value': summary.LEGACY_TOPICS[0], 'id': cid})
    assert read(client, cid, home[4], None).json()['summary'] == summary.TOPICS[3]

    async def update_topic():
        async with factory() as db:
            row = await db.get(Conversation, UUID(cid))
            await summary.add_topic(db, row, summary.TOPICS[3])
            await summary.request(db, row)
            await db.commit()

    asyncio.run(update_topic())
    drain(factory)
    assert read(client, cid, home[4], None).json()['summary'] == summary.TOPICS[3]


def preferences(client, home):
    path = f'/v1/families/{home[0]}/proactive-preferences/{home[3]}'
    body = dict(timezone='UTC', window_start='00:00', window_end='23:59', daily_cap=3)
    assert client.get(path, headers=home[4]).json()['daily_cap'] == 0
    result = client.put(path, headers={**home[2], 'If-Match': '1'}, json=body)
    assert result.status_code == 200, result.text
    return path, body, result.json()['version']


def test_proactive_joint_confirmation_version_idempotency_and_owner_only_pause(system):
    client, engine, factory, _ = system
    home = household(client); path, body, version = preferences(client, home)
    assert post(client, path + '/confirm', home[2], {'version': version}).status_code == 403
    assert post(client, path + '/confirm', home[4], {'version': version - 1}).status_code == 409
    assert post(client, path + '/confirm', home[4], {'version': version}, key='confirm').json()['confirmed']
    assert post(client, path + '/confirm', home[4], {'version': version}, key='confirm').json()['confirmed']
    assert post(client, path + '/confirm', home[4], {'version': version + 1}, key='confirm').status_code == 409
    assert post(client, path + '/pause-today', home[2]).status_code == 403
    assert post(client, path + '/pause-today', home[4], key='pause').json()['paused_on']
    assert post(client, path + '/pause-today', home[4], key='pause').status_code == 200
    assert post(client, path + '/pause-today', home[2], {'paused': False}).status_code == 403
    assert post(client, path + '/pause-today', home[4], {'paused': False}, key='resume').json()['paused_on'] is None
    assert post(client, path + '/pause-today', home[4], {'paused': False}, key='resume').json()['confirmed']
    assert client.put(path, headers={**home[2], 'If-Match': str(version)}, json=body | {'daily_cap': 2}).json()['confirmed'] is False
    assert client.put(path, headers={**home[2], 'If-Match': str(version)}, json=body).status_code == 409
    assert client.put(path, headers={**home[2], 'If-Match': str(version + 1)}, json=body | {'daily_cap': 4}).status_code == 422


def test_proactive_no_socket_no_quota_concurrent_claim_pause_and_timezone_carry(system):
    client, engine, factory, _ = system
    home = household(client); path, body, version = preferences(client, home)
    post(client, path + '/confirm', home[4], {'version': version})
    cid = converse(client, home, end=False)
    now = utcnow()
    with engine.begin() as conn:
        conn.execute(text("UPDATE conversation SET started_at=now()-interval '1 hour' WHERE id=:id"), {'id': cid})
    async def tick(now=now):
        async with factory() as db:
            await proactive.tick(db, get_settings(), now); await db.commit()
    asyncio.run(tick())
    with engine.connect() as conn:
        assert conn.execute(text('SELECT count(*) FROM proactive_daily_counter')).scalar() == 0
    with engine.connect() as lease:
        lease.execute(text('SELECT pg_advisory_xact_lock(:key)'), {'key': proactive.lock_id(UUID(cid))})
        async def race():
            await asyncio.gather(tick(), tick())
        asyncio.run(race())
        with engine.connect() as conn:
            assert conn.execute(text('SELECT sum(used_count) FROM proactive_daily_counter')).scalar() == 1
        post(client, path + '/pause-today', home[4])
        asyncio.run(tick(now + timedelta(minutes=31)))
    with engine.connect() as conn:
        assert conn.execute(text('SELECT sum(used_count) FROM proactive_daily_counter')).scalar() == 1
    updated = client.put(path, headers={**home[2], 'If-Match': str(version)}, json=body | {'timezone': 'Asia/Shanghai'})
    assert updated.status_code == 200 and updated.json()['paused_on']
    with engine.connect() as conn:
        assert conn.execute(text('SELECT max(used_count) FROM proactive_daily_counter')).scalar() >= 1


def test_worker_notification_rechecked_by_live_socket_and_pause_text(system, monkeypatch):
    from app.modules.conversation import api
    client, engine, factory, _ = system
    home = household(client); path, _, version = preferences(client, home)
    post(client, path + '/confirm', home[4], {'version': version})
    cid = start(client, home)
    old = utcnow() - timedelta(hours=1)
    monkeypatch.setattr(api, 'utcnow', lambda: old)
    with engine.begin() as conn:
        conn.execute(text('UPDATE conversation SET started_at=:old WHERE id=:id'), {'old': old, 'id': cid})
    async def tick():
        async with factory() as db:
            await proactive.tick(db, get_settings()); await db.commit()
    with client.websocket_connect('/v1/ws/conversations/' + cid, headers=home[4]) as ws:
        handshake(ws, cid)
        asyncio.run(tick())
        event = ws.receive_json()
        assert event['type'] == 'assistant.text' and event['payload']['text'] == proactive.INVITATION
        ws.send_json(ws_frame(cid, 'text.input', 2, {'text': '今天少打扰我'}))
        assert '今天已减少' in ws.receive_json()['payload']['text']
        assert ws.receive_json()['type'] == 'assistant.state'
    assert client.get(path, headers=home[4]).json()['paused_on']


def test_named_reader_needs_summary_permission_and_live_processing_grant(system):
    client, engine, factory, _ = system
    home = household(client); self_grant(client, home)
    reader, headers = login(client, 'demo-caregiver')
    invitation = post(client, f'/v1/families/{home[0]}/invitations', home[2], dict(target_role='CAREGIVER',
        expires_at=(utcnow() + timedelta(hours=1)).isoformat())).json()['token']
    assert post(client, f'/v1/family-invitations/{invitation}/accept', headers, {'confirm_identity': True}).status_code == 200
    cid = converse(client, home); drain(factory)
    grant_body = dict(family_id=home[0], subject_user_id=home[3], grantee_user_id=reader, scope='CONVERSATION_SUMMARY', source='SETTINGS')
    assert post(client, '/v1/consents', home[4], grant_body).status_code == 201
    assert read(client, cid, headers).status_code == 404
    with engine.begin() as conn:
        conn.execute(text('UPDATE family_member SET permission_codes=CAST(:codes AS jsonb) WHERE user_id=:id'),
            {'codes': '{"SUMMARY_READ":true}', 'id': reader})
    assert read(client, cid, headers).json()['summary']
    assert read(client, cid, home[2]).status_code == 404
    with engine.begin() as conn:
        conn.execute(text("UPDATE consent SET expires_at=now()-interval '1 second' WHERE subject_user_id=grantee_user_id AND scope='CONVERSATION_SUMMARY'"))
    assert read(client, cid, headers).json()['summary'] is None


def test_retention_does_not_extend_and_missing_deadline_is_hidden(system):
    client, engine, factory, _ = system
    home = household(client); self_grant(client, home)
    cid = converse(client, home)
    with engine.connect() as conn:
        initial = conn.execute(text('SELECT summary_retention_until FROM conversation WHERE id=:id'), {'id': cid}).scalar()
        assert utcnow() < initial <= utcnow() + timedelta(hours=24)
    for _ in range(2):
        assert post(client, f'/v1/conversations/{cid}/summary', home[4]).status_code == 202
    drain(factory)
    with engine.begin() as conn:
        assert conn.execute(text('SELECT summary_retention_until FROM conversation WHERE id=:id'), {'id': cid}).scalar() == initial
        conn.execute(text('UPDATE conversation SET summary_retention_until=NULL WHERE id=:id'), {'id': cid})
    assert read(client, cid, home[4], None).json()['summary'] is None


def test_reserved_invitation_rechecks_pause_version_and_timestamp(system):
    client, engine, factory, _ = system
    home = household(client); path, body, version = preferences(client, home)
    post(client, path + '/confirm', home[4], {'version': version})
    cid = converse(client, home, end=False)
    now = utcnow(); old = now - timedelta(hours=1)
    with engine.begin() as conn:
        conn.execute(text('UPDATE conversation SET started_at=:old WHERE id=:id'), {'old': old, 'id': cid})
    async def reserve():
        async with factory() as db:
            await proactive.tick(db, get_settings(), now); await db.commit()
    with engine.connect() as lease:
        lease.execute(text('SELECT pg_advisory_xact_lock(:key)'), {'key': proactive.lock_id(UUID(cid))})
        asyncio.run(reserve())
    import json
    payload = json.dumps(dict(version=version, stamp=now.isoformat()))
    async def check(payload=payload):
        async with factory() as db:
            row = await db.get(Conversation, UUID(cid))
            value = await proactive.accept(db, row, payload, old)
            await db.commit()
            return value
    assert asyncio.run(check())
    assert not asyncio.run(check(json.dumps(dict(version=version, stamp=old.isoformat()))))
    post(client, path + '/pause-today', home[4])
    assert not asyncio.run(check())
    updated = client.put(path, headers={**home[2], 'If-Match': str(version)}, json=body).json()
    post(client, path + '/confirm', home[4], {'version': updated['version']})
    assert not asyncio.run(check())


def test_listener_failure_closes_and_releases_socket_lease(system, monkeypatch):
    from app.modules.conversation import api
    from starlette.websockets import WebSocketDisconnect
    client, _, _, _ = system
    home = household(client); cid = start(client, home)
    released = Event()
    release_connection_lease = api.release_connection_lease
    async def observed_release(lease, actor_id):
        await release_connection_lease(lease, actor_id)
        released.set()
    async def failed_listener(connection, queue):
        raise RuntimeError('fictional listener failure')
    with monkeypatch.context() as patch:
        patch.setattr(api, 'listen_proactive', failed_listener)
        patch.setattr(api, 'release_connection_lease', observed_release)
        with client.websocket_connect('/v1/ws/conversations/' + cid, headers=home[4]) as ws:
            assert ws.receive_json()['type'] == 'session.ready'
            with pytest.raises(WebSocketDisconnect):
                ws.receive_json()
        assert released.wait(5), 'Server cleanup did not finish after listener failure'
    assert not api._connections
    with client.websocket_connect('/v1/ws/conversations/' + cid, headers=home[4]) as ws:
        handshake(ws, cid)


@pytest.mark.parametrize('response', ['ACCEPT', 'DECLINE', 'PAUSE_TODAY', 'STALE', 'CHANGED', 'EXPIRED'])
def test_invitation_is_silent_and_only_current_acceptance_calls_model(system, monkeypatch, response):
    from types import SimpleNamespace
    from app.ai.conversation import AIOrchestrator, MockConversationLLM
    from app.main import app
    from app.modules.conversation import api

    class CountingLLM(MockConversationLLM):
        calls = 0
        async def generate(self, request):
            self.calls += 1
            return await super().generate(request)

    client, engine, factory, _ = system
    home = household(client); path, body, version = preferences(client, home)
    post(client, path + '/confirm', home[4], {'version': version})
    cid = start(client, home)
    old = utcnow() - timedelta(hours=1)
    monkeypatch.setattr(api, 'utcnow', lambda: old)
    with engine.begin() as conn:
        conn.execute(text('UPDATE conversation SET started_at=:old WHERE id=:id'), {'old': old, 'id': cid})
    llm = CountingLLM()
    monkeypatch.setattr(app.state, 'conversation_orchestrator', AIOrchestrator(llm=llm), raising=False)
    async def tick():
        async with factory() as db:
            # Scheduling must work independently of the Mock/real provider profile.
            await proactive.tick(db, SimpleNamespace(provider_mode='real'))
            await db.commit()
    with client.websocket_connect('/v1/ws/conversations/' + cid, headers=home[4]) as ws:
        handshake(ws, cid)
        asyncio.run(tick())
        invitation = ws.receive_json()['payload']
        assert invitation['text'] == proactive.INVITATION
        assert invitation['speech_mode'] == 'none' and llm.calls == 0
        assert 'Mock' not in invitation['source_labels']
        if response == 'EXPIRED':
            current = proactive.utcnow()
            monkeypatch.setattr(proactive, 'utcnow', lambda: current + timedelta(minutes=6))
        if response == 'CHANGED':
            assert client.put(path, headers={**home[2], 'If-Match': str(version)}, json=body | {'daily_cap': 0}).status_code == 200
        invitation_id = str(UUID(int=1)) if response == 'STALE' else invitation['proactive_invitation_id']
        action = response if response in ('ACCEPT', 'DECLINE', 'PAUSE_TODAY') else 'ACCEPT'
        # Invitation actions must not be reinterpreted as commands from the accompanying text.
        payload = dict(text='我要向家人求助', proactive_invitation_id=invitation_id, proactive_response=action)
        ws.send_json(ws_frame(cid, 'text.input', 2, payload))
        first = ws.receive_json()
        if response == 'ACCEPT':
            assert first['payload']['state'] == 'THINKING'
            reply = ws.receive_json()
            assert reply['type'] == 'assistant.text' and reply['in_reply_to'] == 2
            assert llm.calls == 1
        elif response in ('STALE', 'CHANGED', 'EXPIRED'):
            assert first['type'] == 'error' and first['payload']['code'] == 'PROACTIVE_INVITATION_EXPIRED'
        else:
            assert first['type'] == 'assistant.text'
            assert first['payload']['source_labels'] == ['主动陪伴设置']
            if response == 'DECLINE':
                assert first['payload']['speech_mode'] == 'none'
        assert ws.receive_json()['type'] == 'assistant.state'
        assert llm.calls == int(response == 'ACCEPT')
        # A second click on the same invitation cannot start another turn.
        ws.send_json(ws_frame(cid, 'text.input', 3, payload))
        assert ws.receive_json()['payload']['code'] == 'PROACTIVE_INVITATION_EXPIRED'
        assert ws.receive_json()['type'] == 'assistant.state'
    assert bool(client.get(path, headers=home[4]).json()['paused_on']) == (response == 'PAUSE_TODAY')
    with engine.connect() as conn:
        assert conn.execute(text('SELECT sum(used_count) FROM proactive_daily_counter')).scalar() == 1
