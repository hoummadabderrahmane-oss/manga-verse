from fastapi import APIRouter, Depends, HTTPException, Query
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from ..db import get_db
from ..deps import current_user, require_admin
from ..models import Chapter, Manga, User, now_utc
from ..schemas import ChapterIn, ChapterOut, MangaIn, MangaOut

router = APIRouter(prefix="/v1", tags=["catalogue"])


def _out(m: Manga) -> MangaOut:
    return MangaOut(id=m.id, title=m.title, author=m.author, kind=m.kind, status=m.status, synopsis=m.synopsis,
                    genres=[g for g in m.genres.split(",") if g], chapter_count=m.chapter_count, rating=m.rating,
                    source=m.source, is_sample=m.is_sample)


@router.get("/manga")
def list_manga(q: str | None = Query(default=None, max_length=100), limit: int = Query(default=50, ge=1, le=200),
               offset: int = Query(default=0, ge=0), db: Session = Depends(get_db), _: User = Depends(current_user)):
    stmt = select(Manga)
    if q:
        stmt = stmt.where(Manga.title.ilike(f"%{q.replace('%', '').replace('_', '')}%"))
    total = db.scalar(select(func.count()).select_from(stmt.subquery()))
    rows = db.scalars(stmt.order_by(Manga.title, Manga.id).limit(limit).offset(offset))
    return {"total": total, "limit": limit, "offset": offset, "items": [_out(m) for m in rows]}


@router.get("/manga/{manga_id}", response_model=MangaOut)
def get_manga(manga_id: str, db: Session = Depends(get_db), _: User = Depends(current_user)):
    m = db.get(Manga, manga_id)
    if m is None:
        raise HTTPException(404, "Title not found")
    return _out(m)


@router.get("/manga/{manga_id}/chapters")
def list_chapters(manga_id: str, limit: int = Query(default=100, ge=1, le=500), offset: int = Query(default=0, ge=0),
                  db: Session = Depends(get_db), _: User = Depends(current_user)):
    if db.get(Manga, manga_id) is None:
        raise HTTPException(404, "Title not found")
    total = db.scalar(select(func.count()).select_from(Chapter).where(Chapter.manga_id == manga_id))
    rows = db.scalars(select(Chapter).where(Chapter.manga_id == manga_id).order_by(Chapter.number.desc()).limit(limit).offset(offset))
    return {"total": total, "limit": limit, "offset": offset,
            "items": [ChapterOut(number=c.number, title=c.title, page_count=c.page_count) for c in rows]}


@router.put("/admin/manga", status_code=204, dependencies=[Depends(require_admin)])
def admin_upsert_manga(items: list[MangaIn], db: Session = Depends(get_db)):
    if len(items) > 500:
        raise HTTPException(422, "At most 500 titles per request")
    for it in items:
        m = db.get(Manga, it.id) or Manga(id=it.id)
        m.title, m.author, m.kind, m.status, m.synopsis = it.title, it.author, it.kind, it.status, it.synopsis
        m.genres = ",".join(it.genres)
        m.chapter_count, m.rating, m.source, m.is_sample, m.updated_at = it.chapter_count, it.rating, it.source, it.is_sample, now_utc()
        db.merge(m)
    db.commit()


@router.put("/admin/manga/{manga_id}/chapters", status_code=204, dependencies=[Depends(require_admin)])
def admin_upsert_chapters(manga_id: str, items: list[ChapterIn], db: Session = Depends(get_db)):
    if db.get(Manga, manga_id) is None:
        raise HTTPException(404, "Title not found")
    if len(items) > 2000:
        raise HTTPException(422, "At most 2000 chapters per request")
    for it in items:
        db.merge(Chapter(manga_id=manga_id, number=it.number, title=it.title, page_count=it.page_count))
    db.commit()
