"""The admin path for scanlation groups' removal requests.

This is the only way a removal gets recorded: an operator with the admin key files the request that
a group sent, with a reference to it. There is no user-facing way to add or remove one, and nothing
here can be triggered by a provider's response.
"""
from fastapi import APIRouter, Depends, HTTPException, Query
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from ..compliance.removals import create_removal, revoke_removal
from ..compliance import PROVIDERS
from ..db import get_db
from ..deps import require_admin
from ..models import ChapterRemoval, RemovalEnforcementEvent

router = APIRouter(prefix="/v1/compliance", tags=["compliance"])


class RemovalIn(BaseModel):
    provider: str = Field(description="Provider the removal applies to, e.g. mangadex")
    reason: str = Field(min_length=3, description="What the group asked for, in their words")
    requested_by: str = Field(min_length=2, description="Who asked: the group or its representative")
    source_reference: str = Field(
        default="", description="Where the request arrived, e.g. an email subject and date")
    chapter_id: str | None = None
    scanlation_group_id: str | None = None
    scanlation_group: str | None = None
    title_id: str | None = None


class RevokeIn(BaseModel):
    reason: str = Field(min_length=3, description="Why the removal no longer applies")


class RemovalOut(BaseModel):
    id: str
    provider: str
    chapter_id: str | None
    scanlation_group_id: str | None
    scanlation_group: str | None
    title_id: str | None
    reason: str
    requested_by: str
    source_reference: str
    status: str
    created_at: str
    revoked_at: str | None
    revoked_reason: str | None


def _out(row: ChapterRemoval) -> RemovalOut:
    return RemovalOut(
        id=row.id, provider=row.provider, chapter_id=row.chapter_id,
        scanlation_group_id=row.scanlation_group_id, scanlation_group=row.scanlation_group,
        title_id=row.title_id, reason=row.reason, requested_by=row.requested_by,
        source_reference=row.source_reference, status=row.status,
        created_at=row.created_at.isoformat() if row.created_at else "",
        revoked_at=row.revoked_at.isoformat() if row.revoked_at else None,
        revoked_reason=row.revoked_reason,
    )


@router.post("/removals", response_model=RemovalOut, status_code=201)
def record_removal(body: RemovalIn, db: Session = Depends(get_db), _: None = Depends(require_admin)):
    """Records a removal request. It takes effect on the next chapter or page read."""
    if body.provider not in PROVIDERS:
        raise HTTPException(400, f"unknown provider {body.provider}")
    try:
        removal = create_removal(
            db, provider=body.provider, reason=body.reason, requested_by=body.requested_by,
            chapter_id=body.chapter_id, scanlation_group_id=body.scanlation_group_id,
            scanlation_group=body.scanlation_group, title_id=body.title_id,
            source_reference=body.source_reference,
        )
    except ValueError as error:
        raise HTTPException(400, str(error)) from error
    return _out(removal)


@router.get("/removals", response_model=list[RemovalOut])
def list_removals(provider: str | None = Query(default=None), status: str | None = Query(default=None),
                  db: Session = Depends(get_db), _: None = Depends(require_admin)):
    stmt = select(ChapterRemoval)
    if provider:
        stmt = stmt.where(ChapterRemoval.provider == provider)
    if status:
        stmt = stmt.where(ChapterRemoval.status == status)
    rows = db.scalars(stmt.order_by(ChapterRemoval.created_at.desc())).all()
    return [_out(row) for row in rows]


@router.post("/removals/{removal_id}/revoke", response_model=RemovalOut)
def revoke(removal_id: str, body: RevokeIn, db: Session = Depends(get_db),
           _: None = Depends(require_admin)):
    removal = revoke_removal(db, removal_id, body.reason)
    if removal is None:
        raise HTTPException(404, "removal not found")
    return _out(removal)


class EnforcementOut(BaseModel):
    id: str
    removal_id: str | None
    provider: str
    chapter_id: str | None
    action: str
    outcome: str
    detail: str
    created_at: str


@router.get("/enforcement", response_model=list[EnforcementOut])
def list_enforcement(provider: str | None = Query(default=None),
                     chapter_id: str | None = Query(default=None),
                     removal_id: str | None = Query(default=None),
                     limit: int = Query(default=100, ge=1, le=500),
                     db: Session = Depends(get_db), _: None = Depends(require_admin)):
    """The audit trail: what enforcement blocked, when, and which removal did it."""
    stmt = select(RemovalEnforcementEvent)
    if provider:
        stmt = stmt.where(RemovalEnforcementEvent.provider == provider)
    if chapter_id:
        stmt = stmt.where(RemovalEnforcementEvent.chapter_id == chapter_id)
    if removal_id:
        stmt = stmt.where(RemovalEnforcementEvent.removal_id == removal_id)
    rows = db.scalars(stmt.order_by(RemovalEnforcementEvent.created_at.desc()).limit(limit)).all()
    return [EnforcementOut(
        id=row.id, removal_id=row.removal_id, provider=row.provider, chapter_id=row.chapter_id,
        action=row.action, outcome=row.outcome, detail=row.detail,
        created_at=row.created_at.isoformat() if row.created_at else "") for row in rows]
