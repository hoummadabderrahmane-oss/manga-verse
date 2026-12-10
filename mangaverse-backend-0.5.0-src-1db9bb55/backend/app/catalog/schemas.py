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
