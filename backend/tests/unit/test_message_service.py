import asyncio
from datetime import datetime, timezone
from types import SimpleNamespace
from uuid import uuid4

import pytest

from app.modules.message import service
from app.platform.errors import AppError


class FakeResult:
    def __init__(self, rows):
        self._rows = rows

    def all(self):
        return self._rows


class FakeDB:
    def __init__(self, row=None, deliveries=None, sender_name=''):
        self.row = row
        self.deliveries = deliveries or []
        self.sender_name = sender_name
        self.deleted = []
        self.flushed = False

    async def get(self, model, pk):
        if self.row and self.row.id == pk:
            return self.row
        return None

    async def execute(self, query):
        return FakeResult(self.deliveries)

    async def scalar(self, query):
        return self.sender_name

    async def delete(self, obj):
        self.deleted.append(obj)

    async def flush(self):
        self.flushed = True


def test_view_includes_sender_name():
    fid = uuid4()
    uid = uuid4()
    mid = uuid4()
    did = uuid4()
    row = SimpleNamespace(
        id=mid, sequence=1, family_id=fid, sender_user_id=uid,
        destination_role='ELDER', priority='NORMAL', text='你好',
        created_at=datetime(2026, 12, 8, 10, 0, tzinfo=timezone.utc),
    )
    delivery = SimpleNamespace(id=did, received_at=None, read_at=None)
    db = FakeDB(row=row, deliveries=[(delivery, uuid4())], sender_name='小明')
    actor = SimpleNamespace(user_id=uid)

    res = asyncio.run(service.view(db, row, actor))
    assert res['sender_name'] == '小明'
    assert res['payload'] == {'text': '你好'}
    assert res['deliveries'][0]['status'] == 'QUEUED'


def test_delete_own_message_succeeds_and_records_audit(monkeypatch):
    fid = uuid4()
    uid = uuid4()
    mid = uuid4()
    row = SimpleNamespace(id=mid, family_id=fid, sender_user_id=uid)
    db = FakeDB(row=row)
    actor = SimpleNamespace(user_id=uid)
    audits = []

    async def fake_binding(_db, _actor):
        return SimpleNamespace(family_id=fid)

    async def fake_record(_db, user_id, action, resource_type, resource_id, family_id, request_id):
        audits.append((user_id, action, resource_type, resource_id, family_id, request_id))

    monkeypatch.setattr(service, 'current_binding', fake_binding)
    monkeypatch.setattr(service.audit, 'record', fake_record)

    asyncio.run(service.delete(db, actor, mid, 'req-1'))
    assert db.deleted == [row]
    assert db.flushed is True
    assert audits == [(uid, 'MESSAGE_DELETED', 'FAMILY_MESSAGE', mid, fid, 'req-1')]


def test_delete_rejects_other_sender_or_wrong_family(monkeypatch):
    fid = uuid4()
    other_fid = uuid4()
    sender_id = uuid4()
    other_user = uuid4()
    mid = uuid4()
    row = SimpleNamespace(id=mid, family_id=fid, sender_user_id=sender_id)
    db = FakeDB(row=row)

    async def same_family(_db, _actor):
        return SimpleNamespace(family_id=fid)

    monkeypatch.setattr(service, 'current_binding', same_family)
    with pytest.raises(AppError) as forbidden:
        asyncio.run(service.delete(db, SimpleNamespace(user_id=other_user), mid, 'req-2'))
    assert forbidden.value.status_code == 403
    assert forbidden.value.code == 'MESSAGE_DELETE_FORBIDDEN'
    assert db.deleted == []

    async def wrong_family(_db, _actor):
        return SimpleNamespace(family_id=other_fid)

    monkeypatch.setattr(service, 'current_binding', wrong_family)
    with pytest.raises(AppError) as not_found:
        asyncio.run(service.delete(db, SimpleNamespace(user_id=sender_id), mid, 'req-3'))
    assert not_found.value.status_code == 404
    assert not_found.value.code == 'MESSAGE_NOT_FOUND'
