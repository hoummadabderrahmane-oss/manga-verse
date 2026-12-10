"""Last-write-wins merge for the three synced tables.

Rule: a pushed change is applied only if its updated_at is strictly greater than the stored row's.
Equal timestamps with different content keep the server row (reported as a conflict); identical
content is a no-op, so retries are safe. Deletes are rows with deleted=true (tombstones), so a
delete and a later re-add are ordinary LWW writes.
"""
from dataclasses import dataclass, field

from sqlalchemy import select
from sqlalchemy.orm import Session

from .models import DownloadRecord, LibraryEntry, ReadingProgress, sync_seq
from .schemas import DownloadIn, Issue, LibraryIn, ProgressIn

APPLIED, UNCHANGED, CONFLICT = "applied", "unchanged", "conflict"


def next_seq(db: Session) -> int:
    return db.execute(sync_seq.next_value()).scalar_one()


@dataclass
class MergeResult:
    conflicts: list[Issue] = field(default_factory=list)
    rejected: list[Issue] = field(default_factory=list)


def _merge(db, model, pk, user_id, device_id, incoming, fields, entity, key, now_ms, max_skew, res: MergeResult):
    if incoming.updated_at > now_ms + max_skew:
        res.rejected.append(Issue(entity=entity, key=key, reason="updated_at is too far in the future"))
        return None
    row = db.get(model, pk)
    values = {f: getattr(incoming, f) for f in fields}
    if row is None:
        row = model(**pk_kwargs(model, pk), **values, device_id=device_id, server_seq=next_seq(db))
        db.add(row)
        return APPLIED
    same = all(getattr(row, f) == v for f, v in values.items())
    if incoming.updated_at > row.updated_at:
        for f, v in values.items():
            setattr(row, f, v)
        row.device_id = device_id
        row.server_seq = next_seq(db)
        return APPLIED
    if incoming.updated_at == row.updated_at and same:
        return UNCHANGED
    res.conflicts.append(Issue(entity=entity, key=key, reason="server has a newer or equal version"))
    return CONFLICT


def pk_kwargs(model, pk):
    names = [c.name for c in model.__table__.primary_key.columns]
    return dict(zip(names, pk))


def merge_library(db: Session, user_id: str, device_id: str, item: LibraryIn, now_ms: int, skew: int, res: MergeResult):
    return _merge(db, LibraryEntry, (user_id, item.manga_id), user_id, device_id, item,
                  ["shelf", "added_at", "updated_at", "deleted"], "library", item.manga_id, now_ms, skew, res)


def merge_progress(db: Session, user_id: str, device_id: str, item: ProgressIn, now_ms: int, skew: int, res: MergeResult):
    return _merge(db, ReadingProgress, (user_id, item.manga_id), user_id, device_id, item,
                  ["chapter_number", "page", "total_pages", "updated_at"], "progress", item.manga_id, now_ms, skew, res)


def merge_download(db: Session, user_id: str, device_id: str, item: DownloadIn, now_ms: int, skew: int, res: MergeResult):
    return _merge(db, DownloadRecord, (user_id, item.id), user_id, device_id, item,
                  ["manga_id", "chapter_number", "state", "progress", "size_mb", "updated_at", "deleted"],
                  "downloads", item.id, now_ms, skew, res)


def pull(db: Session, model, user_id: str, cursor: int, limit: int):
    stmt = (select(model).where(model.user_id == user_id, model.server_seq > cursor)
            .order_by(model.server_seq).limit(limit))
    return list(db.scalars(stmt))
