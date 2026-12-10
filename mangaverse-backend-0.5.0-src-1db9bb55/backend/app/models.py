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
    chapter_number: Mapped[int] = mapped_column(Integer)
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
