"""MangaDex adapter. Metadata only: search, detail. No chapter images, no reading endpoints.

Compliance (see docs/PROVIDER_AUDIT.md, reviewed 2026-12-10):
  - https://api.mangadex.org/docs/ - credit MangaDex, no ads or paid services, honour scanlation
    group removal requests.
  - https://api.mangadex.org/docs/2-limitations/ - non-spoofed User-Agent required, ~5 req/s per IP,
    HTTP 429 with X-RateLimit-Retry-After, size above 100 refused.
Cover images are not copied, cached or re-served: the URL MangaDex serves is passed through.
"""
from __future__ import annotations

import httpx

from .base import (KINDS, STATUSES, Provider, ProviderRateLimited, ProviderTitle, ProviderUnavailable,
                   RateLimiter)

BASE_URL = "https://api.mangadex.org"
COVERS_URL = "https://uploads.mangadex.org/covers"
USER_AGENT = "MangaVerse/0.5.0 (metadata client; +https://mangaverse.example/contact)"
MAX_LIMIT = 100
_LANGUAGE_KIND = {"ja": "Manga", "ko": "Manhwa", "zh": "Manhua", "zh-hk": "Manhua"}


def _english(mapping: dict | None) -> str | None:
    if not mapping:
        return None
    for key in ("en", *mapping.keys()):
        value = mapping.get(key)
        if isinstance(value, str) and value.strip():
            return value.strip()
    return None


def _first_int(value) -> int | None:
    if value is None:
        return None
    text = str(value).strip()
    if not text:
        return None
    head = text.split(".")[0]
    try:
        return int(head)
    except ValueError:
        return None


class MangaDexProvider(Provider):
    id = "mangadex"
    name = "MangaDex"
    attribution = "Metadata from MangaDex"
    terms_url = "https://api.mangadex.org/docs/"
    reviewed_on = "2026-12-10"
    audited_enabled = True
    enabled = True
    disabled_reason = None

    def __init__(self, client: httpx.Client | None = None, limiter: RateLimiter | None = None):
        self._client = client or httpx.Client(
            base_url=BASE_URL,
            timeout=httpx.Timeout(10.0, connect=5.0),
            headers={"User-Agent": USER_AGENT, "Accept": "application/json"},
        )
        self._limiter = limiter or RateLimiter(rate_per_second=4.0, burst=4)

    # --- HTTP ---
    def _get(self, path: str, params: dict) -> dict:
        self._limiter.acquire()
        try:
            response = self._client.get(path, params=params, headers={"User-Agent": USER_AGENT})
        except httpx.HTTPError as error:
            raise ProviderUnavailable(f"mangadex request failed: {error}") from error
        if response.status_code == 429:
            retry_after = response.headers.get("X-RateLimit-Retry-After")
            raise ProviderRateLimited("mangadex", float(retry_after) if retry_after else None)
        if response.status_code >= 400:
            raise ProviderUnavailable(f"mangadex returned {response.status_code}")
        try:
            return response.json()
        except ValueError as error:
            raise ProviderUnavailable("mangadex returned a body that is not JSON") from error

    # --- mapping ---
    def _to_title(self, item: dict) -> ProviderTitle:
        attributes = item.get("attributes") or {}
        title = _english(attributes.get("title")) or (item.get("id") or "Untitled")
        alt = []
        for entry in attributes.get("altTitles") or []:
            value = _english(entry)
            if value and value != title:
                alt.append(value)
        description = _english(attributes.get("description")) or ""
        genres = []
        for tag in attributes.get("tags") or []:
            name = _english((tag.get("attributes") or {}).get("name"))
            if name and name not in genres:
                genres.append(name)
        language = (attributes.get("originalLanguage") or "").lower()
        kind = _LANGUAGE_KIND.get(language, "Unknown")
        if kind not in KINDS:
            kind = "Unknown"
        status = (attributes.get("status") or "").capitalize()
        if status not in STATUSES:
            status = "Unknown"
        cover_url = None
        for relationship in item.get("relationships") or []:
            if relationship.get("type") == "cover_art":
                filename = (relationship.get("attributes") or {}).get("fileName")
                if filename:
                    cover_url = f"{COVERS_URL}/{item['id']}/{filename}"
        return ProviderTitle(
            provider=self.id,
            provider_id=item["id"],
            title=title,
            description=description,
            alt_titles=tuple(alt),
            genres=tuple(genres),
            kind=kind,
            status=status,
            year=attributes.get("year"),
            chapter_count=_first_int(attributes.get("lastChapter")),
            cover_url=cover_url,
            source_url=f"https://mangadex.org/title/{item['id']}",
            attribution=self.attribution,
            language="en",
            updated_at=attributes.get("updatedAt"),
            extra={"content_rating": attributes.get("contentRating"), "original_language": language},
        )

    # --- public API ---
    def search(self, query: str, *, limit: int = 20, offset: int = 0, kind: str | None = None) -> list[ProviderTitle]:
        self._require_enabled()
        params = {
            "limit": max(1, min(limit, MAX_LIMIT)),
            "offset": max(0, offset),
            "includes[]": "cover_art",
            "contentRating[]": "safe",
            "order[relevance]": "desc",
        }
        if query.strip():
            params["title"] = query.strip()
        body = self._get("/manga", params)
        titles = [self._to_title(item) for item in body.get("data") or [] if item.get("id")]
        if kind:
            titles = [t for t in titles if t.kind.lower() == kind.lower()]
        return titles

    def get(self, provider_id: str) -> ProviderTitle | None:
        self._require_enabled()
        body = self._get(f"/manga/{provider_id}", {"includes[]": "cover_art"})
        data = body.get("data")
        return self._to_title(data) if isinstance(data, dict) and data.get("id") else None
