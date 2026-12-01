import asyncio
from io import BytesIO
import json
from pathlib import Path
from uuid import UUID, uuid4
import wave
from zipfile import ZipFile

import pytest
from alembic import command
from alembic.config import Config
from app.main import app
from app.modules.voice import worker
from app.modules.voice.models import VoicePreference, VoiceProfile
from app.platform.config import get_settings
from backend.tests.support import URL, household, post, start, ws_frame
from sqlalchemy import insert, select, text
from sqlalchemy.exc import DBAPIError

pytestmark = pytest.mark.skipif(not URL, reason='Disposable PostgreSQL required')


class Provider:
    async def create(self, sample, prefix):
        return 'cosyvoice-v3.5-flash-' + prefix

    async def query(self, voice_id):
        return 'OK'

    async def stream(self, text, voice_id, speed=1.0):
        yield b'\0\0' * 2400

    async def delete(self, voice_id):
        pass


@pytest.fixture
def family_voice_settings(monkeypatch):
    def enable():
        monkeypatch.setenv('APP_ENV', 'dev')
        monkeypatch.setenv('FAMILY_VOICE_ENABLED', 'true')
        monkeypatch.setenv('FAMILY_VOICE_WORKSPACE_ID', 'fictional')
        monkeypatch.setenv('FAMILY_VOICE_API_KEY', 'fictional')
        get_settings.cache_clear()
        return get_settings()
    return enable


def sample(frame=b'\0\0'):
    result = BytesIO()
    with wave.open(result, 'wb') as audio:
        audio.setnchannels(1)
        audio.setsampwidth(2)
        audio.setframerate(24000)
        audio.writeframes(frame * 240000)
    return result.getvalue()


def test_owner_approval_publication_cloud_stream_and_revoke(system, family_voice_settings):
    client, engine, factory, storage = system
    home = household(client)
    settings = family_voice_settings()
    created = post(client, '/v1/voice-profiles', home[2], dict(family_id=home[0],
        owner_user_id=home[1], display_name='测试家属')).json()
    profile = created['id']
    path = '/v1/voice-profiles/' + profile
    assert client.put(path + '/sample', headers=home[2], content=sample()).status_code == 200
    assert post(client, path + '/approve', home[4]).status_code == 403
    assert post(client, path + '/approve', home[2]).status_code == 200
    assert client.get('/v1/voice-profiles', headers=home[4], params={'family_id': home[0], 'available': True}).json()['items'] == []
    assert asyncio.run(worker.run_one(factory, storage, settings, provider=Provider()))
    assert client.get(path, headers=home[2]).json()['status'] == 'READY'
    assert client.get(path + '/sample', headers=home[2]).status_code == 404
    assert post(client, path + '/activate', home[2]).json()['status'] == 'ACTIVE'
    assert client.put('/v1/voice-preferences', headers=home[4], json=dict(family_id=home[0],
        voice_profile_id=profile, cloud_tts_allowed=True)).status_code == 200
    assert post(client, '/v1/consents', home[4], dict(family_id=home[0], subject_user_id=home[3],
        grantee_user_id=home[3], scope='VOICE', source='SETTINGS')).status_code == 201
    cid = start(client, home)

    class CountingProvider(Provider):
        def __init__(self):
            self.rates = []

        async def stream(self, text, voice_id, speed=1.0):
            self.rates.append(speed)
            async for pcm in super().stream(text, voice_id, speed):
                yield pcm

    provider = CountingProvider()
    app.state.family_voice_provider = provider
    try:
        with client.websocket_connect('/v1/ws/conversations/' + cid, headers=home[4]) as ws:
            previous = ws.receive_json()['sequence']

            def receive_audio(reply):
                nonlocal previous
                chunks = []
                while True:
                    event = ws.receive_json()
                    assert event['sequence'] == previous + 1
                    previous = event['sequence']
                    if event['type'] == 'assistant.text':
                        assert event['payload']['speech_mode'] == 'cloud'
                    if event['type'] == 'tts.chunk':
                        chunks.append(event['payload']['audio'])
                    assert event['type'] not in ('error', 'tts.error'), event
                    if event['type'] == 'tts.end':
                        assert chunks and event['in_reply_to'] == reply
                        return chunks, event['payload']['playback_id']

            ws.send_json(ws_frame(cid, 'session.start', 1, dict(client_session_id='test', input_mode='TEXT', audio_capabilities=['pcm_v1'])))
            receive_audio(1)
            ws.send_json(ws_frame(cid, 'text.input', 2, {'text': '你好'}))
            original, original_id = receive_audio(2)
            ws.send_json(ws_frame(cid, 'repeat', 3))
            repeated, repeated_id = receive_audio(3)
            assert repeated == original and repeated_id != original_id
            assert provider.rates == [1.0, 1.0]

            ws.send_json(ws_frame(cid, 'slow_down', 4))
            receive_audio(4)
            ws.send_json(ws_frame(cid, 'repeat', 5, {'speech_rate': 0.8}))
            receive_audio(5)
            assert provider.rates == [1.0, 1.0, 0.8]

            assert client.delete(path, headers=home[2]).status_code == 202
            event = ws.receive_json()
            assert event['type'] == 'tts.error'
            ws.send_json(ws_frame(cid, 'repeat', 6, {'speech_rate': 0.8}))
            response = ws.receive_json()
            assert response['type'] == 'assistant.text' and response['payload']['speech_mode'] == 'device'
            assert provider.rates == [1.0, 1.0, 0.8]
        pref = client.get('/v1/voice-preferences', headers=home[4], params={'family_id': home[0]}).json()
        assert pref['voice_profile_id'] is None and pref['cloud_tts_allowed'] is True

        class CleanupUnavailable(Provider):
            async def delete(self, voice_id):
                raise OSError('simulated provider outage')

        assert asyncio.run(worker.run_one(factory, storage, settings, provider=CleanupUnavailable()))
        assert not storage.objects
        revoked = client.get(path, headers=home[2]).json()
        assert revoked['status'] == 'REVOKED' and revoked['error_code'] == 'VOICE_CLEANUP_PENDING'
        with engine.begin() as db:
            db.execute(text("UPDATE task_outbox SET available_at=now() WHERE kind='VOICE_CLEANUP'"))
        assert asyncio.run(worker.run_one(factory, storage, settings, provider=Provider()))
        assert client.get(path, headers=home[2]).json()['status'] == 'DELETED'
    finally:
        del app.state.family_voice_provider
        get_settings.cache_clear()


def test_family_can_keep_five_published_voices_and_reuse_a_released_slot(system, monkeypatch):
    client, _, factory, storage = system
    family_id, child, child_headers, elder, elder_headers = household(client)
    monkeypatch.setenv('APP_ENV', 'dev')
    monkeypatch.setenv('FAMILY_VOICE_ENABLED', 'true')
    monkeypatch.setenv('FAMILY_VOICE_WORKSPACE_ID', 'fictional')
    monkeypatch.setenv('FAMILY_VOICE_API_KEY', 'fictional')
    get_settings.cache_clear()
    settings = get_settings()
    provider = Provider()
    paths = []
    for number, (owner, headers) in enumerate([(child, child_headers)] * 3 + [(elder, elder_headers)] * 3):
        response = post(client, '/v1/voice-profiles', headers,
                        dict(family_id=family_id, owner_user_id=owner, display_name=f'测试音色 {number + 1}'))
        assert response.status_code == 201
        path = f"/v1/voice-profiles/{response.json()['id']}"
        assert client.put(path + '/sample', headers=headers, content=sample()).status_code == 200
        assert post(client, path + '/approve', headers).json()['status'] == 'QUEUED'
        assert asyncio.run(worker.run_one(factory, storage, settings, provider=provider))
        paths.append((path, headers))

    for path, headers in paths[:5]:
        assert post(client, path + '/activate', headers).json()['status'] == 'ACTIVE'
        if path == paths[0][0]:
            assert client.put('/v1/voice-preferences', headers=elder_headers, json={
                'family_id': family_id, 'voice_profile_id': path.rsplit('/', 1)[1], 'cloud_tts_allowed': True,
            }).status_code == 200

    query = {'family_id': family_id, 'available': True}
    response = client.get('/v1/voice-profiles', headers=elder_headers, params=query).json()
    assert response['max_active_profiles'] == 5
    offered = response['items']
    assert {row['id'] for row in offered} == {path.rsplit('/', 1)[1] for path, _ in paths[:5]}
    preference = client.get('/v1/voice-preferences', headers=elder_headers, params={'family_id': family_id}).json()
    assert preference['voice_profile_id'] == paths[0][0].rsplit('/', 1)[1]
    assert post(client, paths[0][0] + '/activate', child_headers).json()['status'] == 'ACTIVE'

    sixth, sixth_headers = paths[5]
    response = post(client, sixth + '/activate', sixth_headers)
    assert response.status_code == 409
    assert response.json()['error']['code'] == 'VOICE_LIMIT_REACHED'
    assert client.get(sixth, headers=sixth_headers).json()['status'] == 'READY'
    assert client.delete(paths[1][0], headers=child_headers).status_code == 202
    assert post(client, sixth + '/activate', sixth_headers).json()['status'] == 'ACTIVE'
    offered = client.get('/v1/voice-profiles', headers=elder_headers, params=query).json()['items']
    assert {row['id'] for row in offered} == {path.rsplit('/', 1)[1] for path, _ in paths if path != paths[1][0]}


def test_voice_capacity_downgrade_preserves_active_voices_and_selection(system, monkeypatch):
    client, engine, _, _ = system
    family, owner, _, elder, _ = household(client)
    family_id, owner_id, elder_id = map(UUID, (family, owner, elder))
    selected_id, other_id = uuid4(), uuid4()
    with engine.begin() as db:
        db.execute(insert(VoiceProfile), [
            dict(id=profile_id, family_id=family_id, owner_user_id=owner_id, creator_user_id=owner_id,
                 display_name=label, status='ACTIVE')
            for profile_id, label in ((selected_id, '虚构音色一'), (other_id, '虚构音色二'))
        ])
        db.execute(insert(VoicePreference), dict(family_id=family_id, owner_user_id=elder_id,
            voice_profile_id=selected_id, cloud_tts_allowed=True))

    backend = Path(__file__).resolve().parents[2]
    config = Config(str(backend / 'alembic.ini'))
    config.set_main_option('script_location', str(backend / 'alembic'))
    monkeypatch.setenv('DATABASE_URL', URL)
    get_settings.cache_clear()
    with pytest.raises(DBAPIError, match='Cannot downgrade voice capacity'):
        command.downgrade(config, '20261121_password_accounts')

    with engine.connect() as db:
        rows = db.execute(select(VoiceProfile.id, VoiceProfile.status)
                          .where(VoiceProfile.family_id == family_id)).all()
        assert dict(rows) == {selected_id: 'ACTIVE', other_id: 'ACTIVE'}
        assert db.scalar(select(VoicePreference.voice_profile_id)
                         .where(VoicePreference.family_id == family_id)) == selected_id
        assert db.scalar(text("SELECT to_regclass('ix_voice_active_family') IS NOT NULL"))
        assert db.scalar(text("SELECT to_regclass('uq_voice_active') IS NULL"))
        assert db.scalar(text('SELECT version_num FROM alembic_version')) == '20261130_voice_capacity'


def test_assisted_recording_requires_elders_approval_of_exact_sample(system, family_voice_settings):
    client, _, factory, storage = system
    home = household(client)
    settings = family_voice_settings()
    created = post(client, '/v1/voice-profiles', home[2], dict(family_id=home[0],
        owner_user_id=home[3], display_name='长辈本人')).json()
    path = '/v1/voice-profiles/' + created['id']
    original = sample()
    uploaded = client.put(path + '/sample', headers=home[2], content=original)
    assert uploaded.status_code == 200
    retried = client.put(path + '/sample', headers=home[2], content=original)
    assert retried.json()['version'] == uploaded.json()['version']
    assert post(client, path + '/approve', home[2]).status_code == 403
    assert client.get(path + '/sample', headers=home[4]).content == original
    modified = sample(b'\1\0')
    assert client.put(path + '/sample', headers=home[2], content=modified).status_code == 409
    assert post(client, path + '/approve', home[4]).json()['status'] == 'QUEUED'
    storage.objects[f"voices/{created['id']}/sample.wav"] = modified

    class RecordingProvider(Provider):
        called = False

        async def create(self, audio, prefix):
            self.called = True
            return await super().create(audio, prefix)

    provider = RecordingProvider()
    assert asyncio.run(worker.run_one(factory, storage, settings, provider=provider))
    assert not provider.called
    detail = client.get(path, headers=home[4]).json()
    assert detail['status'] == 'FAILED' and detail['error_code'] == 'VOICE_SAMPLE_CHANGED'


def test_worker_rechecks_revocation_after_loading_profile(system, family_voice_settings, monkeypatch):
    client, _, factory, storage = system
    home = household(client)
    settings = family_voice_settings()
    profile = post(client, '/v1/voice-profiles', home[2], dict(family_id=home[0],
        owner_user_id=home[3], display_name='长辈本人')).json()['id']
    path = '/v1/voice-profiles/' + profile
    assert client.put(path + '/sample', headers=home[2], content=sample()).status_code == 200
    assert post(client, path + '/approve', home[4]).json()['status'] == 'QUEUED'

    original_access = worker.service.access
    revoked = False

    async def access(db, actor, profile_id, *, owner=False):
        nonlocal revoked
        if owner and str(profile_id) == profile and not revoked:
            response = await asyncio.to_thread(client.delete, path, headers=home[4])
            assert response.status_code == 202
            revoked = True
        return await original_access(db, actor, profile_id, owner=owner)

    class RecordingProvider(Provider):
        called = False

        async def create(self, audio, prefix):
            self.called = True
            return await super().create(audio, prefix)

    monkeypatch.setattr(worker.service, 'access', access)
    provider = RecordingProvider()
    assert asyncio.run(worker.run_one(factory, storage, settings, provider=provider))
    assert revoked and not provider.called
    assert client.get(path, headers=home[4]).json()['status'] == 'REVOKED'


def test_unapproved_expired_sample_cleanup_without_cloud_configuration(system):
    client, engine, factory, storage = system
    home = household(client)
    row = post(client, '/v1/voice-profiles', home[2], dict(family_id=home[0], owner_user_id=home[1], display_name='测试')).json()
    path = '/v1/voice-profiles/' + row['id']
    assert client.put(path + '/sample', headers=home[2], content=sample()).status_code == 200
    with engine.begin() as db:
        db.execute(text("UPDATE voice_profile SET expires_at=now()-interval '1 day'"))
    async def expire():
        from app.modules.voice.service import maintenance
        async with factory() as db:
            await maintenance(db)
            await db.commit()
        await worker.run_one(factory, storage, get_settings())
    asyncio.run(expire())
    assert not storage.objects
    assert client.get(path, headers=home[2]).json()['status'] == 'DELETED'


def test_owner_export_contains_current_voice_metadata_and_private_audio_only(system):
    client, _, _, storage = system
    home = household(client)
    created = post(client, '/v1/voice-profiles', home[2], dict(family_id=home[0],
        owner_user_id=home[1], display_name='本人声音')).json()
    path = '/v1/voice-profiles/' + created['id']
    audio = sample()
    assert client.put(path + '/sample', headers=home[2], content=audio).status_code == 200

    with ZipFile(BytesIO(client.get('/v1/me/export', headers=home[2]).content)) as archive:
        data = json.loads(archive.read('account.json'))
        profile = data['collections']['voice_profile'][0]
        assert data['format_version'] == 2
        assert profile['id'] == created['id'] and profile['status'] == 'PENDING'
        assert profile['sample_archive_path'] == f"voices/{created['id']}/sample.wav"
        assert archive.read(profile['sample_archive_path']) == audio
        assert 'provider_voice_id' not in str(data) and 'provider_workspace' not in str(data)

    with ZipFile(BytesIO(client.get('/v1/me/export', headers=home[4]).content)) as archive:
        assert json.loads(archive.read('account.json'))['collections']['voice_profile'] == []
