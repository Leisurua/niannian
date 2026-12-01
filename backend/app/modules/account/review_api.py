from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, Depends, Query, Request, Response
from pydantic import AwareDatetime, Field, model_validator

from app.modules.account import review
from app.modules.audit.service import record
from app.modules.auth.schemas import Input
from app.platform.authentication import current_identity
from app.platform.config import get_settings
from app.platform.errors import AppError
from app.platform.uow import transaction

router = APIRouter(prefix='/v1/admin', tags=['Account review'])


class AccountSearch(Input):
    search: str = Field(default='', max_length=120)
    status: Literal['ACTIVE', 'SUSPENDED', 'DELETED'] | None = None
    limit: int = Field(default=20, ge=1, le=100)
    cursor: str | None = Field(default=None, max_length=512)


class AuditFilters(Input):
    actor_id: UUID | None = None
    user_id: UUID | None = None
    deletion_id: UUID | None = None
    result: Literal['SUCCEEDED', 'DENIED', 'FAILED'] | None = None
    since: AwareDatetime | None = None
    until: AwareDatetime | None = None
    limit: int = Field(default=20, ge=1, le=100)
    cursor: str | None = Field(default=None, max_length=512)

    @model_validator(mode='after')
    def chronological(self):
        if self.since and self.until and self.since >= self.until:
            raise ValueError('开始时间必须早于结束时间。')
        return self


def authorize(request, response, actor, action, target_type, target_id=None):
    request.state.audit_target = (action, target_type, target_id)
    settings = get_settings()
    if not settings.can_review_accounts(actor.user_id):
        raise AppError('ACCOUNT_REVIEW_DENIED', '当前账号无账户运维权限。', 403)
    response.headers['Cache-Control'] = 'no-store'
    return settings


async def reviewed(db, request, actor):
    await record(db, actor.user_id, *request.state.audit_target, request_id=request.state.request_id)


@router.post('/accounts/search', operation_id='reviewAccountList')
async def accounts(body: AccountSearch, request: Request, response: Response,
                   actor=Depends(current_identity), db=Depends(transaction)):
    settings = authorize(request, response, actor, review.LIST, 'USER_DIRECTORY')
    result = await review.account_page(db, actor, settings, body)
    await reviewed(db, request, actor)
    return result


@router.get('/accounts/{user_id}', operation_id='reviewAccountDetail')
async def detail(user_id: UUID, request: Request, response: Response,
                 actor=Depends(current_identity), db=Depends(transaction)):
    authorize(request, response, actor, review.DETAIL, 'USER', user_id)
    result = await review.account_detail(db, user_id)
    await reviewed(db, request, actor)
    return result


@router.get('/accounts/{user_id}/deletion', operation_id='reviewAccountDeletion')
async def deletion(user_id: UUID, request: Request, response: Response,
                   actor=Depends(current_identity), db=Depends(transaction)):
    authorize(request, response, actor, review.DELETION, 'USER', user_id)
    result = await review.deletion_progress(db, user_id)
    if result:
        request.state.audit_target = (review.DELETION, 'ACCOUNT_DELETION', UUID(result['id']))
    await reviewed(db, request, actor)
    return {'deletion': result}


@router.get('/account-deletion-queue', operation_id='listAccountDeletionQueue')
async def deletion_queue(request: Request, response: Response,
                         stage: Literal['LOCAL', 'BACKUP', 'PROVIDERS'] | None = None,
                         limit: int = Query(20, ge=1, le=100), cursor: str | None = Query(None, max_length=512),
                         actor=Depends(current_identity), db=Depends(transaction)):
    settings = authorize(request, response, actor, review.QUEUE, 'ACCOUNT_DELETION_QUEUE')
    result = await review.deletion_queue(db, actor, settings, stage, limit, cursor)
    await reviewed(db, request, actor)
    return result


@router.get('/account-review-audit', operation_id='listAccountReviewAudit')
async def activity(request: Request, response: Response, filters: Annotated[AuditFilters, Query()],
                   actor=Depends(current_identity), db=Depends(transaction)):
    settings = authorize(request, response, actor, review.ACTIVITY, 'ACCOUNT_REVIEW_AUDIT')
    result = await review.activity_page(db, actor, settings, filters)
    await reviewed(db, request, actor)
    return result
