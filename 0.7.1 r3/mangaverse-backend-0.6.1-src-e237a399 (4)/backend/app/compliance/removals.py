"""Enforcement of scanlation groups' removal requests.

MangaDex's API terms require an app that lets people read chapters to honour a group's removal
request. A row in `chapter_removals` is that request, and this module is where it takes effect:

* a chapter list omits every chapter a removal covers;
* page retrieval refuses a covered chapter before any page URL is fetched;
* revoking a removal restores service without losing the record of the request.

Matching is deliberately broad: a removal covers a chapter id, a scanlation group id, a group name,
or a whole title. A removal that covers nothing is rejected when it is created.
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Iterable, Sequence

from sqlalchemy import select
from sqlalchemy.orm import Session

from ..db import get_engine
from ..models import ChapterRemoval, RemovalEnforcementEvent, new_id, now_utc


class RemovalCheckFailed(RuntimeError):
    """The removal table could not be read. Reading is refused rather than allowed."""


@dataclass(frozen=True)
class RemovalDecision:
    """Why something is blocked. `removal_id` is the row that did it."""

    removal_id: str
    reason: str
    requested_by: str

    def message(self, provider: str) -> str:
        return (f"{provider} may not serve this chapter: the scanlation group asked for it to be "
                f"removed ({self.reason})")


class RemovalGate:
    """The read side of removal enforcement, as the catalogue service uses it."""

    def record(self, *, removal_id: str | None, provider: str, chapter_id: str | None,
               action: str, outcome: str, detail: str = "") -> None:
        """Writes one line of the audit trail. Never raises: an audit failure must not change a
        decision that was already made, but it is reported to the caller's log by the DB gate."""
        return None

    def blocked_ids(self, provider: str, chapters: Iterable) -> set[str]:
        """Chapter ids from `chapters` that a removal covers."""
        raise NotImplementedError

    def blocked_map(self, provider: str, chapters: Iterable) -> dict[str, str]:
        """chapter id -> the removal that covers it."""
        raise NotImplementedError

    def blocked_chapter(self, provider: str, *, chapter_id: str,
                        scanlation_group_id: str | None = None,
                        scanlation_group: str | None = None,
                        title_id: str | None = None) -> RemovalDecision | None:
        """The removal covering this chapter, or None."""
        raise NotImplementedError


class DbRemovalGate(RemovalGate):
    """Reads the removals table. One short session per call, so it works from any request."""

    def __init__(self, session_factory=None):
        self._session_factory = session_factory

    def record(self, *, removal_id: str | None, provider: str, chapter_id: str | None,
               action: str, outcome: str, detail: str = "") -> None:
        import logging

        session = None
        try:
            session = self._session()
            session.add(RemovalEnforcementEvent(
                id=new_id(), removal_id=removal_id, provider=provider, chapter_id=chapter_id,
                action=action, outcome=outcome, detail=detail, created_at=now_utc()))
            session.commit()
        except Exception:  # noqa: BLE001 - the decision stands even if the audit row cannot be written
            logging.getLogger("mangaverse.removals").exception("could not record enforcement event")
        finally:
            if session is not None:
                session.close()

    def _session(self) -> Session:
        if self._session_factory is not None:
            return self._session_factory()
        get_engine()
        from ..db import _SessionLocal  # the sessionmaker the engine was built with

        return _SessionLocal()

    def _active(self, session: Session, provider: str) -> Sequence[ChapterRemoval]:
        return session.scalars(
            select(ChapterRemoval).where(
                ChapterRemoval.provider == provider,
                ChapterRemoval.status == "active",
            )
        ).all()

    def blocked_map(self, provider: str, chapters: Iterable) -> dict[str, str]:
        rows = list(chapters)
        if not rows:
            return {}
        try:
            session = self._session()
        except Exception as error:  # noqa: BLE001
            raise RemovalCheckFailed(f"could not open the removal store: {error}") from error
        try:
            removals = self._active(session, provider)
            if not removals:
                return {}
            blocked: dict[str, str] = {}
            for chapter in rows:
                hit = _matches(removals, chapter.provider_id, chapter.scanlation_group_id,
                               chapter.scanlation_group, None)
                if hit is not None:
                    blocked[chapter.provider_id] = hit.id
            return blocked
        except RemovalCheckFailed:
            raise
        except Exception as error:  # noqa: BLE001
            raise RemovalCheckFailed(f"could not read removals: {error}") from error
        finally:
            session.close()

    def blocked_ids(self, provider: str, chapters: Iterable) -> set[str]:
        return set(self.blocked_map(provider, chapters).keys())

    def _blocked_ids_legacy(self, provider: str, chapters: Iterable) -> set[str]:
        rows = list(chapters)
        if not rows:
            return set()
        try:
            session = self._session()
        except Exception as error:  # noqa: BLE001
            raise RemovalCheckFailed(f"could not open the removal store: {error}") from error
        try:
            removals = self._active(session, provider)
            if not removals:
                return set()
            blocked: set[str] = set()
            for chapter in rows:
                if _matches(removals, chapter.provider_id, chapter.scanlation_group_id,
                            chapter.scanlation_group, None):
                    blocked.add(chapter.provider_id)
            return blocked
        except RemovalCheckFailed:
            raise
        except Exception as error:  # noqa: BLE001 - any failure to read removals refuses the list
            raise RemovalCheckFailed(f"could not read removals: {error}") from error
        finally:
            session.close()

    def blocked_chapter(self, provider: str, *, chapter_id: str,
                        scanlation_group_id: str | None = None,
                        scanlation_group: str | None = None,
                        title_id: str | None = None) -> RemovalDecision | None:
        try:
            session = self._session()
        except Exception as error:  # noqa: BLE001
            raise RemovalCheckFailed(f"could not open the removal store: {error}") from error
        try:
            removal = _matches(self._active(session, provider), chapter_id, scanlation_group_id,
                               scanlation_group, title_id)
            if removal is None:
                return None
            return RemovalDecision(removal.id, removal.reason, removal.requested_by)
        except RemovalCheckFailed:
            raise
        except Exception as error:  # noqa: BLE001 - any failure to read removals refuses the chapter
            raise RemovalCheckFailed(f"could not read removals: {error}") from error
        finally:
            session.close()


def _matches(removals: Sequence[ChapterRemoval], chapter_id: str | None,
             group_id: str | None, group_name: str | None,
             title_id: str | None) -> ChapterRemoval | None:
    for removal in removals:
        if removal.chapter_id and chapter_id and removal.chapter_id == chapter_id:
            return removal
        if removal.scanlation_group_id and group_id and removal.scanlation_group_id == group_id:
            return removal
        if (removal.scanlation_group and group_name
                and removal.scanlation_group.strip().lower() == group_name.strip().lower()):
            return removal
        if removal.title_id and title_id and removal.title_id == title_id:
            return removal
    return None


def create_removal(session: Session, *, provider: str, reason: str, requested_by: str,
                   chapter_id: str | None = None, scanlation_group_id: str | None = None,
                   scanlation_group: str | None = None, title_id: str | None = None,
                   source_reference: str = "") -> ChapterRemoval:
    """Records a removal request. Raises ValueError when it would cover nothing."""
    if not any((chapter_id, scanlation_group_id, scanlation_group, title_id)):
        raise ValueError("a removal must name a chapter, a scanlation group, or a title")
    removal = ChapterRemoval(
        id=new_id(), provider=provider, chapter_id=chapter_id,
        scanlation_group_id=scanlation_group_id, scanlation_group=scanlation_group,
        title_id=title_id, reason=reason, requested_by=requested_by,
        source_reference=source_reference, status="active", created_at=now_utc(),
    )
    session.add(removal)
    session.commit()
    session.refresh(removal)
    return removal


def revoke_removal(session: Session, removal_id: str, reason: str) -> ChapterRemoval | None:
    removal = session.get(ChapterRemoval, removal_id)
    if removal is None:
        return None
    removal.status = "revoked"
    removal.revoked_at = now_utc()
    removal.revoked_reason = reason
    session.commit()
    session.refresh(removal)
    return removal
