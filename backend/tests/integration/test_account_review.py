import asyncio
import json
from datetime import timedelta
from uuid import UUID, uuid4

import pytest
from sqlalchemy import text

from app.modules.account import service
from app.platform.config import get_settings
from app.platform.identifiers import utcnow
from backend.tests.support import URL, login, post

pytestmark = pytest.mark.skipif(not URL, reason='Set TEST_DATABASE_URL to run PostgreSQL integration tests')
DIRECTORY = '/v1/admin/accounts/search'
AUDIT = '/v1/admin/account-review-audit'
QUEUE = '/v1/admin/account-deletion-queue'


def register(client, name):
    response = client.post('/v1/auth/register', json={
        'username': name, 'password': 'fictional account review passphrase', 'display_name': '虚构家庭成员',
        'device': {'device_id': str(uuid4()), 'name': 'fictional device', 'app_version': '0.1.0'},
    })
    assert response.status_code == 201
    result = response.json()
    return result['user']['id'], {'Authorization': 'Bearer ' + result['access_token']}


def test_demo_login_never_grants_account_review(system, monkeypatch):
    client, *_ = system
    actor, headers = login(client, 'demo-child')
    monkeypatch.setenv('ACCOUNT_REVIEW_OPERATOR_IDS', json.dumps([actor]))
    get_settings.cache_clear()
    assert client.post(DIRECTORY, headers=headers, json={}).status_code == 403


def test_operator_directory_filters_and_family_detail(system, monkeypatch):
    client, engine, *_ = system
    monkeypatch.setenv('AUTH_MODE', 'password')
    get_settings.cache_clear()
    operator, ops = register(client, 'operator_account')
    subject, ordinary = register(client, 'sample_person')
    suspended, _ = register(client, 'sample_disabled')
    family = post(client, '/v1/families', ordinary, {'name': '虚构查阅家庭'}).json()['id']
    path = '/v1/admin/accounts/' + subject
    assert client.post(DIRECTORY, json={}).status_code == 401
    assert client.post(DIRECTORY, headers=ops, json={}).status_code == 403
    monkeypatch.setenv('ACCOUNT_REVIEW_OPERATOR_IDS', json.dumps([operator]))
    get_settings.cache_clear()
    assert client.get(path, headers=ordinary).status_code == 403
    assert client.get(path+'/deletion', headers=ordinary).status_code == 403
    assert client.get(AUDIT, headers=ordinary).status_code == 403
    with engine.begin() as conn:
        conn.execute(text("UPDATE \"user\" SET global_status='SUSPENDED' WHERE id=:id"), {'id': suspended})
    first = client.post(DIRECTORY, headers=ops, json={'search':'SAMPLE_', 'limit':1})
    assert first.status_code == 200 and first.headers['cache-control'] == 'no-store'
    cursor = first.json()['page']['next_cursor']
    second = client.post(DIRECTORY, headers=ops, json={'search':'sample_', 'limit':1, 'cursor':cursor})
    assert {first.json()['items'][0]['id'], second.json()['items'][0]['id']} == {subject, suspended}
    assert not second.json()['page']['has_more']
    assert client.post(DIRECTORY, headers=ops, json={'cursor':cursor, 'status':'ACTIVE'}).status_code == 400
    assert client.post(DIRECTORY, headers=ops, json={'search':'%', 'limit':1}).json()['items'] == []
    page = client.post(DIRECTORY, headers=ops, json={'status':'SUSPENDED'}).json()['items']
    assert len(page) == 1 and page[0]['id'] == suspended and page[0]['status'] == 'SUSPENDED'
    detail = client.get(path, headers=ops)
    assert detail.status_code == 200 and detail.headers['cache-control'] == 'no-store'
    assert set(detail.json()['account']) == {'id', 'username', 'status', 'created_at'}
    assert detail.json()['memberships'] == [{'family_id': family, 'family_name': '虚构查阅家庭',
                                             'role': 'CHILD', 'status': 'ACTIVE'}]
    assert client.get(path+'/deletion', headers=ops).json() == {'deletion':None}
    missing = str(uuid4())
    assert client.get('/v1/admin/accounts/'+missing, headers=ops).status_code == 404
    events = client.get(AUDIT, headers=ops).json()['items']
    assert any(e['actor_id'] == operator and e['target_id'] == subject and e['result'] == 'SUCCEEDED'
               and e['action'] == 'ACCOUNT_REVIEW_DETAIL' and e['created_at'] for e in events)
    assert any(e['actor_id'] == subject and e['target_id'] == subject and e['result'] == 'DENIED' for e in events)
    assert any(e['actor_id'] == operator and e['target_id'] == missing and e['result'] == 'DENIED' for e in events)
    assert all(set(e) == {'actor_id','target_id','target_type','result','action','created_at'} for e in events)
    monkeypatch.delenv('ACCOUNT_REVIEW_OPERATOR_IDS')
    get_settings.cache_clear()
    assert client.get(path, headers=ops).status_code == 403


def test_deletion_progress_keeps_tombstone_and_verified_states(system, monkeypatch):
    client, engine, factory, storage = system
    monkeypatch.setenv('AUTH_MODE', 'password')
    get_settings.cache_clear()
    operator, ops = register(client, 'operator_progress')
    subject, personal = register(client, 'erased_progress')
    monkeypatch.setenv('ACCOUNT_REVIEW_OPERATOR_IDS', json.dumps([operator]))
    get_settings.cache_clear()
    async def note_copy():
        async with factory() as db:
            await service.note_provider_resource(db, UUID(subject), 'COSYVOICE:private-workspace',
                                                 {'resource_id':'fictional-remote-resource'})
            await db.commit()
    asyncio.run(note_copy())
    token = 'fictional-receipt-only-for-test-' + uuid4().hex
    response = client.post('/v1/me/deletion', headers=personal,
                           json={'confirmation':'DELETE_MY_ACCOUNT','receipt_token':token})
    assert response.status_code == 202
    receipt_id = response.json()['id']
    path = '/v1/admin/accounts/' + subject
    placeholder = {'id':subject, 'username':None, 'status':'DELETED', 'created_at':None}
    assert client.get(path, headers=ops).json() == {'account':placeholder, 'memberships':[]}
    assert client.post(DIRECTORY, headers=ops, json={'search':subject,'status':'DELETED'}).json()['items'] == [placeholder]
    assert client.post(DIRECTORY, headers=ops, json={'search':'erased_progress'}).json()['items'] == []
    pending = client.get(path+'/deletion', headers=ops)
    assert pending.headers['cache-control'] == 'no-store'
    progress = pending.json()['deletion']
    assert progress['status'] == 'PENDING' and progress['local_status'] == 'PENDING'
    assert progress['backup']['status'] == 'REQUIRES_OPERATOR'
    assert progress['providers'] == [{'category':'家人音色','tracked':1,'confirmed':0}]
    assert all(value not in pending.text for value in (token, 'private-workspace', 'fictional-remote-resource'))
    assert asyncio.run(service.process_one(factory, storage, get_settings()))
    progress = client.get(path+'/deletion', headers=ops).json()['deletion']
    assert progress['status'] == 'PENDING' and progress['local_status'] == 'ERASED'
    with engine.begin() as conn:
        conn.execute(text('UPDATE account_deletion SET backup_confirmed_at=now()'))
    assert client.get(path+'/deletion', headers=ops).json()['deletion']['status'] == 'PENDING'
    with engine.begin() as conn:
        conn.execute(text('UPDATE provider_copy SET confirmed_at=now()'))
    complete = client.get(path+'/deletion', headers=ops).json()['deletion']
    assert complete['status'] == 'COMPLETED' and complete['providers'][0]['confirmed'] == 1
    events = client.get(AUDIT, headers=ops).json()['items']
    assert any(e['actor_id'] == operator and e['target_type'] == 'ACCOUNT_DELETION' and e['target_id'] == receipt_id
               and e['result'] == 'SUCCEEDED' for e in events)
    with engine.connect() as conn:
        stored = conn.execute(text("SELECT metadata_redacted FROM audit_log WHERE action LIKE 'ACCOUNT_REVIEW_%'")).scalars()
        assert all(set(row) <= {'error_code'} for row in stored)


def test_queue_orders_pending_deadlines_and_filters_each_stage(system, monkeypatch):
    client, engine, factory, _ = system
    monkeypatch.setenv('AUTH_MODE', 'password')
    get_settings.cache_clear()
    operator, ops = register(client, 'queue_operator')
    _, ordinary = register(client, 'queue_ordinary')
    monkeypatch.setenv('ACCOUNT_REVIEW_OPERATOR_IDS', json.dumps([operator]))
    get_settings.cache_clear()
    receipts = {}
    for label in ('late', 'local', 'external', 'complete'):
        user_id, headers = register(client, 'queue_' + label)
        if label == 'external':
            async def note_copy():
                async with factory() as db:
                    await service.note_possible_copy(db, UUID(user_id), 'LLM:fictional.invalid')
                    await db.commit()
            asyncio.run(note_copy())
        result = client.post('/v1/me/deletion', headers=headers, json={
            'confirmation':'DELETE_MY_ACCOUNT', 'receipt_token':'fictional-queue-receipt-token-' + uuid4().hex})
        assert result.status_code == 202
        receipts[label] = result.json()['id']

    with engine.begin() as conn:
        conn.execute(text("UPDATE account_deletion SET local_status='ERASED' WHERE id <> :id"), {'id':receipts['local']})
        conn.execute(text("UPDATE account_deletion SET backup_due_at=now()-interval '1 day' WHERE id=:id"),
                     {'id':receipts['late']})
        conn.execute(text("UPDATE account_deletion SET backup_confirmed_at=now() WHERE id IN (:a,:b)"),
                     {'a':receipts['external'], 'b':receipts['complete']})

    assert client.get(QUEUE, headers=ordinary).status_code == 403
    first = client.get(QUEUE, headers=ops, params={'limit':1})
    assert first.status_code == 200 and first.headers['cache-control'] == 'no-store'
    page = first.json()
    assert page['items'][0]['id'] == receipts['late'] and page['items'][0]['backup_overdue']
    assert set(page['items'][0]) == {'id','user_id','requested_at','local_status','backup_due_at',
                                    'backup_pending','backup_overdue','providers_pending'}
    cursor = page['page']['next_cursor']
    second = client.get(QUEUE, headers=ops, params={'cursor':cursor}).json()
    assert [row['id'] for row in second['items']] == [receipts['local'], receipts['external']]
    assert not second['page']['has_more']
    assert client.get(QUEUE, headers=ops, params={'cursor':cursor,'stage':'BACKUP'}).status_code == 400
    for stage, expected in (('LOCAL',['local']), ('BACKUP',['late','local']), ('PROVIDERS',['external'])):
        result = client.get(QUEUE, headers=ops, params={'stage':stage})
        assert [row['id'] for row in result.json()['items']] == [receipts[x] for x in expected]


def test_audit_filters_receipt_and_account_events_across_pages(system, monkeypatch):
    client, _, _, _ = system
    monkeypatch.setenv('AUTH_MODE', 'password')
    get_settings.cache_clear()
    operator, ops = register(client, 'audit_operator')
    uid, subject = register(client, 'audit_subject')
    _, ordinary = register(client, 'audit_outsider')
    monkeypatch.setenv('ACCOUNT_REVIEW_OPERATOR_IDS', json.dumps([operator]))
    get_settings.cache_clear()
    receipt = client.post('/v1/me/deletion', headers=subject, json={
        'confirmation':'DELETE_MY_ACCOUNT', 'receipt_token':'fictional-audit-receipt-token-' + uuid4().hex})
    assert receipt.status_code == 202
    receipt_id = receipt.json()['id']
    route = '/v1/admin/accounts/' + uid
    since = utcnow() - timedelta(minutes=1)
    assert client.get(route, headers=ops).status_code == 200
    assert client.get(route+'/deletion', headers=ops).status_code == 200
    assert client.get(route, headers=ordinary).status_code == 403
    filters = {'actor_id':operator, 'user_id':uid, 'result':'SUCCEEDED', 'since':since.isoformat(),
               'until':(utcnow()+timedelta(minutes=1)).isoformat(), 'limit':1}
    first = client.get(AUDIT, headers=ops, params=filters).json()
    assert first['items'][0]['target_id'] == receipt_id
    cursor = first['page']['next_cursor']
    second = client.get(AUDIT, headers=ops, params={**filters,'cursor':cursor}).json()
    assert [row['target_id'] for row in second['items']] == [uid]
    assert not second['page']['has_more']
    assert client.get(AUDIT, headers=ops, params={**filters,'cursor':cursor,'result':'DENIED'}).status_code == 400
    receipt_only = client.get(AUDIT, headers=ops, params={'deletion_id':receipt_id}).json()
    assert [row['target_id'] for row in receipt_only['items']] == [receipt_id]
    denied = client.get(AUDIT, headers=ops, params={'user_id':uid,'result':'DENIED'}).json()
    assert [row['target_id'] for row in denied['items']] == [uid]
    assert client.get(AUDIT, headers=ops, params={'until':since.isoformat(),'user_id':uid}).json()['items'] == []
    assert client.get(AUDIT, headers=ops, params={'since':'2026-12-01T12:00:00'}).status_code == 422
