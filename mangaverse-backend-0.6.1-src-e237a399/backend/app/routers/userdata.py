"""REST endpoints for one user's library, progress and download records.

Every query filters on the authenticated user's id; there is no endpoint that takes a user id.
Writes go through the same last-write-wins merge as /v1/sync. A PUT without updated_at is stamped with the server clock.
"""
import time

from fastapi import APIRouter, Depends, HTTPException, Response
from sqlalchemy import select
from sqlalchemy.orm import Session

from ..config import get_settings
from ..db import get_db
from ..deps import current_user
from ..models import DownloadRecord, LibraryEntry, ReadingProgress, User
from ..schemas import DownloadIn, DownloadOut, LibraryIn, LibraryOut, ProgressIn, ProgressOut, Shelf
from ..sync_service import CONFLICT, MergeResult, merge_download, merge_library, merge_progress
from pydantic import BaseModel, Field

router = APIRouter(prefix="/v1", tags=["user data"])
DEVICE = "rest"


def _now() -> int:
    return int(time.time() * 1000)


class LibraryPut(BaseModel):
    shelf: Shelf
    updated_at: int | None = Field(default=None, ge=0)


class ProgressPut(BaseModel):
    chapter_number: int = Field(ge=0, le=100_000)
    page: int = Field(ge=0, le=100_000)
    total_pages: int = Field(ge=0, le=100_000)
    updated_at: int | None = Field(default=None, ge=0)


def _check(res: MergeResult, status):
    if res.rejected:
        raise HTTPException(422, res.rejected[0].reason)
    if status == CONFLICT:
        raise HTTPException(409, "The server has a newer version of this record")


# --- library ---
@router.get("/library", response_model=list[LibraryOut])
def get_library(db: Session = Depends(get_db), user: User = Depends(current_user)):
    rows = db.scalars(select(LibraryEntry).where(LibraryEntry.user_id == user.id, LibraryEntry.deleted.is_(False)).order_by(LibraryEntry.manga_id))
    return [LibraryOut.model_validate(r) for r in rows]


@router.put("/library/{manga_id}", response_model=LibraryOut)
def put_library(manga_id: str, body: LibraryPut, db: Session = Depends(get_db), user: User = Depends(current_user)):
    now = _now()
    existing = db.get(LibraryEntry, (user.id, manga_id))
    item = LibraryIn(manga_id=manga_id, shelf=body.shelf, added_at=existing.added_at if existing and not existing.deleted else now,
                     updated_at=body.updated_at or now, deleted=False)
    res = MergeResult()
    status = merge_library(db, user.id, DEVICE, item, now, get_settings().max_future_skew_ms, res)
    _check(res, status)
    db.commit()
    return LibraryOut.model_validate(db.get(LibraryEntry, (user.id, manga_id)))


@router.delete("/library/{manga_id}", status_code=204)
def delete_library(manga_id: str, db: Session = Depends(get_db), user: User = Depends(current_user)):
    row = db.get(LibraryEntry, (user.id, manga_id))
    if row is None or row.deleted:
        raise HTTPException(404, "Not in library")
    now = _now()
    item = LibraryIn(manga_id=manga_id, shelf=row.shelf, added_at=row.added_at, updated_at=max(now, row.updated_at + 1), deleted=True)
    res = MergeResult()
    merge_library(db, user.id, DEVICE, item, now, get_settings().max_future_skew_ms, res)
    db.commit()
    return Response(status_code=204)


# --- reading progress ---
@router.get("/progress", response_model=list[ProgressOut])
def get_progress(db: Session = Depends(get_db), user: User = Depends(current_user)):
    rows = db.scalars(select(ReadingProgress).where(ReadingProgress.user_id == user.id).order_by(ReadingProgress.manga_id))
    return [ProgressOut.model_validate(r) for r in rows]


@router.get("/progress/{manga_id}", response_model=ProgressOut)
def get_one_progress(manga_id: str, db: Session = Depends(get_db), user: User = Depends(current_user)):
    row = db.get(ReadingProgress, (user.id, manga_id))
    if row is None:
        raise HTTPException(404, "No progress for this title")
    return ProgressOut.model_validate(row)


@router.put("/progress/{manga_id}", response_model=ProgressOut)
def put_progress(manga_id: str, body: ProgressPut, db: Session = Depends(get_db), user: User = Depends(current_user)):
    now = _now()
    item = ProgressIn(manga_id=manga_id, chapter_number=body.chapter_number, page=body.page,
                      total_pages=body.total_pages, updated_at=body.updated_at or now)
    res = MergeResult()
    status = merge_progress(db, user.id, DEVICE, item, now, get_settings().max_future_skew_ms, res)
    _check(res, status)
    db.commit()
    return ProgressOut.model_validate(db.get(ReadingProgress, (user.id, manga_id)))


# --- download records (metadata) ---
@router.get("/downloads", response_model=list[DownloadOut])
def get_downloads(db: Session = Depends(get_db), user: User = Depends(current_user)):
    rows = db.scalars(select(DownloadRecord).where(DownloadRecord.user_id == user.id, DownloadRecord.deleted.is_(False)).order_by(DownloadRecord.id))
    return [DownloadOut.model_validate(r) for r in rows]


@router.put("/downloads/{download_id}", response_model=DownloadOut)
def put_download(download_id: str, body: DownloadIn, db: Session = Depends(get_db), user: User = Depends(current_user)):
    if body.id != download_id:
        raise HTTPException(422, "Path id and body id differ")
    res = MergeResult()
    status = merge_download(db, user.id, DEVICE, body, _now(), get_settings().max_future_skew_ms, res)
    _check(res, status)
    db.commit()
    return DownloadOut.model_validate(db.get(DownloadRecord, (user.id, download_id)))


@router.delete("/downloads/{download_id}", status_code=204)
def delete_download(download_id: str, db: Session = Depends(get_db), user: User = Depends(current_user)):
    row = db.get(DownloadRecord, (user.id, download_id))
    if row is None or row.deleted:
        raise HTTPException(404, "Unknown download record")
    now = _now()
    item = DownloadIn(id=row.id, manga_id=row.manga_id, chapter_number=row.chapter_number, state=row.state,
                      progress=row.progress, size_mb=row.size_mb, updated_at=max(now, row.updated_at + 1), deleted=True)
    merge_download(db, user.id, DEVICE, item, now, get_settings().max_future_skew_ms, MergeResult())
    db.commit()
    return Response(status_code=204)
