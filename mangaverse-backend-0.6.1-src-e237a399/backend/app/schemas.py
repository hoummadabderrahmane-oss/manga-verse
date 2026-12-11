from typing import Literal

from pydantic import BaseModel, ConfigDict, EmailStr, Field

Shelf = Literal["Reading", "Completed", "PlanToRead", "OnHold", "Dropped", "Downloaded"]
DlState = Literal["Queued", "Downloading", "Paused", "Failed", "Completed"]
Id = Field(min_length=1, max_length=64, pattern=r"^[A-Za-z0-9._:\-]+$")
Ms = Field(ge=0, le=4_102_444_800_000)  # epoch milliseconds, up to year 2100


class Strict(BaseModel):
    model_config = ConfigDict(extra="forbid", from_attributes=True)


class RegisterIn(Strict):
    email: EmailStr
    password: str = Field(min_length=10, max_length=128)


class LoginIn(Strict):
    email: EmailStr
    password: str = Field(min_length=1, max_length=128)


class RefreshIn(Strict):
    refresh_token: str = Field(min_length=20, max_length=200)


class TokensOut(Strict):
    access_token: str
    refresh_token: str
    token_type: Literal["bearer"] = "bearer"
    expires_in: int


class UserOut(Strict):
    id: str
    email: str


class AuthOut(Strict):
    user: UserOut
    tokens: TokensOut


class LibraryIn(Strict):
    manga_id: str = Id
    shelf: Shelf
    added_at: int = Ms
    updated_at: int = Ms
    deleted: bool = False


class LibraryOut(LibraryIn):
    server_seq: int


class ProgressIn(Strict):
    manga_id: str = Id
    # A chapter number can be fractional (12.5), so this is a float end to end.
    chapter_number: float = Field(ge=0, le=100_000)
    page: int = Field(ge=0, le=100_000)
    total_pages: int = Field(ge=0, le=100_000)
    updated_at: int = Ms


class ProgressOut(ProgressIn):
    server_seq: int


class DownloadIn(Strict):
    id: str = Id
    manga_id: str = Id
    chapter_number: int = Field(ge=0, le=100_000)
    state: DlState
    progress: float = Field(ge=0, le=1)
    size_mb: float = Field(ge=0, le=100_000)
    updated_at: int = Ms
    deleted: bool = False


class DownloadOut(DownloadIn):
    server_seq: int


class SyncIn(Strict):
    device_id: str = Id
    cursor: int = Field(default=0, ge=0)
    library: list[LibraryIn] = Field(default_factory=list, max_length=500)
    progress: list[ProgressIn] = Field(default_factory=list, max_length=500)
    downloads: list[DownloadIn] = Field(default_factory=list, max_length=500)


class Issue(Strict):
    entity: Literal["library", "progress", "downloads"]
    key: str
    reason: str


class SyncOut(Strict):
    cursor: int
    has_more: bool
    library: list[LibraryOut]
    progress: list[ProgressOut]
    downloads: list[DownloadOut]
    conflicts: list[Issue]  # pushed change lost: the server already had a newer (or tied) version
    rejected: list[Issue]  # pushed change refused, e.g. timestamp too far in the future


class MangaIn(Strict):
    id: str = Id
    title: str = Field(min_length=1, max_length=300)
    author: str = Field(default="", max_length=200)
    kind: Literal["Manga", "Manhwa", "Webtoon"] = "Manga"
    status: Literal["Ongoing", "Completed", "Hiatus"] = "Ongoing"
    synopsis: str = Field(default="", max_length=5000)
    genres: list[str] = Field(default_factory=list, max_length=20)
    chapter_count: int = Field(default=0, ge=0, le=100_000)
    rating: float = Field(default=0, ge=0, le=5)
    source: str = Field(default="", max_length=100)
    is_sample: bool = False


class MangaOut(MangaIn):
    pass


class ChapterIn(Strict):
    number: int = Field(ge=0, le=100_000)
    title: str | None = Field(default=None, max_length=300)
    page_count: int = Field(default=0, ge=0, le=10_000)


class ChapterOut(ChapterIn):
    pass


class Page(BaseModel):
    total: int
    limit: int
    offset: int
