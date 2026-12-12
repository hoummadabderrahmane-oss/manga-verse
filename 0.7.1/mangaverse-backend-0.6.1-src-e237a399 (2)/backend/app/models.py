import uuid
from datetime import datetime, timezone

from sqlalchemy import BigInteger, Boolean, DateTime, Float, ForeignKey, Index, Integer, Sequence, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from .db import Base

# One sequence orders every synced write across all tables. Clients pull "everything after seq N".
sync_seq = Sequence("sync_seq")


def now_utc() -> datetime:
    return datetime.now(timezone.utc)


def new_id() -> str:
    return str(uuid.uuid4())


class User(Base):
    __tablename__ = "users"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    email: Mapped[str] = mapped_column(String(320), unique=True, index=True)
    password_hash: Mapped[str] = mapped_column(String(255))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)


class RefreshToken(Base):
    """Opaque refresh tokens, stored as SHA-256 hashes. One family per login; reuse revokes the family."""

    __tablename__ = "refresh_tokens"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    family_id: Mapped[str] = mapped_column(String(36), index=True)
    token_hash: Mapped[str] = mapped_column(String(64), unique=True)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    used: Mapped[bool] = mapped_column(Boolean, default=False)
    revoked: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)


class Manga(Base):
    """Shared catalogue. Written only through the admin endpoints until providers arrive."""

    __tablename__ = "manga"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    title: Mapped[str] = mapped_column(String(300), index=True)
    author: Mapped[str] = mapped_column(String(200), default="")
    kind: Mapped[str] = mapped_column(String(20), default="Manga")
    status: Mapped[str] = mapped_column(String(20), default="Ongoing")
    synopsis: Mapped[str] = mapped_column(Text, default="")
    genres: Mapped[str] = mapped_column(Text, default="")  # comma separated
    chapter_count: Mapped[int] = mapped_column(Integer, default=0)
    rating: Mapped[float] = mapped_column(Float, default=0.0)
    source: Mapped[str] = mapped_column(String(100), default="")
    is_sample: Mapped[bool] = mapped_column(Boolean, default=False)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)


class Chapter(Base):
    __tablename__ = "chapters"
    manga_id: Mapped[str] = mapped_column(ForeignKey("manga.id", ondelete="CASCADE"), primary_key=True)
    number: Mapped[int] = mapped_column(Integer, primary_key=True)
    title: Mapped[str | None] = mapped_column(String(300), nullable=True)
    page_count: Mapped[int] = mapped_column(Integer, default=0)


class LibraryEntry(Base):
    __tablename__ = "library_entries"
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    manga_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    shelf: Mapped[str] = mapped_column(String(20))
    added_at: Mapped[int] = mapped_column(BigInteger)
    updated_at: Mapped[int] = mapped_column(BigInteger)  # client clock, epoch ms: the LWW key
    deleted: Mapped[bool] = mapped_column(Boolean, default=False)  # tombstone
    device_id: Mapped[str] = mapped_column(String(64), default="")
    server_seq: Mapped[int] = mapped_column(BigInteger, index=True)
    __table_args__ = (Index("ix_library_user_seq", "user_id", "server_seq"),)


class ReadingProgress(Base):
    __tablename__ = "reading_progress"
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    manga_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    # Float, not int: chapter 12.5 must stay 12.5. Migration 0004 changed the column type.
    chapter_number: Mapped[float] = mapped_column(Float)
    page: Mapped[int] = mapped_column(Integer)
    total_pages: Mapped[int] = mapped_column(Integer)
    updated_at: Mapped[int] = mapped_column(BigInteger)
    device_id: Mapped[str] = mapped_column(String(64), default="")
    server_seq: Mapped[int] = mapped_column(BigInteger, index=True)
    __table_args__ = (Index("ix_progress_user_seq", "user_id", "server_seq"),)


class DownloadRecord(Base):
    """Download metadata only. The files live on the device that downloaded them."""

    __tablename__ = "download_records"
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    manga_id: Mapped[str] = mapped_column(String(64))
    chapter_number: Mapped[int] = mapped_column(Integer)
    state: Mapped[str] = mapped_column(String(20))
    progress: Mapped[float] = mapped_column(Float, default=0.0)
    size_mb: Mapped[float] = mapped_column(Float, default=0.0)
    updated_at: Mapped[int] = mapped_column(BigInteger)
    deleted: Mapped[bool] = mapped_column(Boolean, default=False)
    device_id: Mapped[str] = mapped_column(String(64), default="")
    server_seq: Mapped[int] = mapped_column(BigInteger, index=True)
    __table_args__ = (Index("ix_downloads_user_seq", "user_id", "server_seq"),)


class ChapterRemoval(Base):
    """
    A scanlation group's request that its chapters stop being served.

    MangaDex's API terms require honouring these, so a row here is enforcement, not a note: the
    chapter list omits matching chapters and page retrieval refuses them. A removal can target one
    chapter, a whole group, or a title; revoking it restores service without deleting the record of
    the request.
    """

    __tablename__ = "chapter_removals"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    provider: Mapped[str] = mapped_column(String(32), index=True)
    # At least one of these says what is covered.
    chapter_id: Mapped[str | None] = mapped_column(String(64), nullable=True, index=True)
    scanlation_group_id: Mapped[str | None] = mapped_column(String(64), nullable=True, index=True)
    scanlation_group: Mapped[str | None] = mapped_column(String(200), nullable=True, index=True)
    title_id: Mapped[str | None] = mapped_column(String(64), nullable=True, index=True)
    reason: Mapped[str] = mapped_column(Text)
    requested_by: Mapped[str] = mapped_column(String(200))
    source_reference: Mapped[str] = mapped_column(String(500), default="")
    status: Mapped[str] = mapped_column(String(16), default="active")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    revoked_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    revoked_reason: Mapped[str | None] = mapped_column(Text, nullable=True)


class RemovalEnforcementEvent(Base):
    """
    What enforcement actually did, so an audit can reconstruct it: which removal covered which
    chapter, what was blocked, when, and why. Written for every block, and for a check that could not
    be completed (a fail-closed refusal records itself too).
    """

    __tablename__ = "removal_enforcement_events"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    removal_id: Mapped[str | None] = mapped_column(
        ForeignKey("chapter_removals.id", ondelete="SET NULL"), nullable=True, index=True)
    provider: Mapped[str] = mapped_column(String(32), index=True)
    chapter_id: Mapped[str | None] = mapped_column(String(64), nullable=True, index=True)
    # list_hidden | page_refused | check_failed
    action: Mapped[str] = mapped_column(String(32), index=True)
    outcome: Mapped[str] = mapped_column(String(16))
    detail: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, index=True)
