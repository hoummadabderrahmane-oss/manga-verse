"""The catalogue API's shapes. The Android client is written against exactly these."""
from __future__ import annotations

from pydantic import BaseModel, Field


class SourceRef(BaseModel):
    provider: str
    provider_id: str
    source_url: str
    attribution: str


class CatalogTitle(BaseModel):
    id: str = Field(description="Stable app id: '<provider>:<provider_id>' of the primary source")
    title: str
    alt_titles: list[str] = []
    description: str = ""
    authors: list[str] = []
    genres: list[str] = []
    kind: str = "Unknown"
    status: str = "Unknown"
    year: int | None = None
    rating: float | None = None
    rating_count: int | None = None
    chapter_count: int | None = None
    cover_url: str | None = Field(default=None, description="Provider-hosted image URL, or null when no provider may supply artwork")
    source_url: str = ""
    sources: list[SourceRef] = []
    attribution: str = ""


class SourceStatus(BaseModel):
    provider: str
    name: str
    enabled: bool
    status: str = Field(description="ok | error | timeout | rate_limited | disabled | skipped")
    message: str | None = None
    count: int | None = None
    attribution: str = ""
    terms_url: str = ""
    reviewed_on: str = ""


class CatalogSearchResponse(BaseModel):
    items: list[CatalogTitle]
    total: int
    limit: int
    offset: int
    sort: str
    query: str = ""
    sources: list[SourceStatus]
    cached: bool = False
    degraded: bool = Field(default=False, description="True when at least one enabled source failed")


class CatalogDetailResponse(CatalogTitle):
    sources: list[SourceRef] = []
    source_status: SourceStatus | None = None


class ChapterOut(BaseModel):
    provider: str
    chapter_id: str
    number: float | None = Field(
        default=None, description="Chapter number; null when the source gives none. Not always whole.")
    number_label: str | None = Field(
        default=None, description="The chapter number exactly as the source printed it, e.g. '12.5'")
    title: str | None = None
    language: str = "en"
    pages: int | None = None
    published_at: str | None = None
    scanlation_group: str | None = Field(
        default=None,
        description="The group that released this chapter. Null means unknown, and the app must say so rather than invent one")
    source_url: str | None = None
    external_url: str | None = Field(
        default=None, description="Set when the chapter lives on the publisher's own site, not here")
    readable: bool = Field(
        default=True, description="False when this chapter cannot be opened in the reader")


class ChapterListResponse(BaseModel):
    provider: str
    provider_name: str
    attribution: str
    terms_url: str
    conditions: list[str] = []
    items: list[ChapterOut]
    total: int | None = Field(
        default=None, description="How many chapters the source says it has, when it says")
    limit: int = 100
    offset: int = 0
    has_more: bool = Field(
        default=False, description="True when another page of chapters exists after this one")
    removed: int = Field(
        default=0, description="Chapters hidden because a scanlation group asked for their removal")
    unavailable_reason: str | None = Field(
        default=None, description="Set when the source cannot supply chapters, so the app can say why")


class PagesResponse(BaseModel):
    provider: str
    chapter_id: str
    quality: str
    base_url: str
    pages: list[str]
    issued_at: str
    expires_in_seconds: int = Field(
        description="How long the base URL is good for; MangaDex guarantees 15 minutes")
    attribution: str
    scanlation_group: str | None = None
    conditions: list[str] = []
