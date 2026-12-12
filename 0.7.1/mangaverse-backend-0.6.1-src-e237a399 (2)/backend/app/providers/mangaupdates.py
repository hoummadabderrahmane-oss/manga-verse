"""MangaUpdates adapter. Metadata only, and no images at all.

Compliance (docs/PROVIDER_AUDIT.md, reviewed 2026-12-10), from the API's own Acceptable Use Policy
at https://api.mangaupdates.com/:
  - "You will credit MangaUpdates when using data provided by this API."
  - "You will use reasonable spacing between requests so as not to overwhelm the MangaUpdates
    servers, and employ caching mechanisms when accessing data."
  - "You will NOT use MangaUpdates data or API in a way that will: Deceive or defraud users; Assist
    or perform an illegal action; Create spam; Damage the database."

No numeric rate limit is published, so this adapter runs at 1 request/second with a burst of 2 and
the catalogue service caches every response. No image policy is published either, so this adapter
never returns a cover URL: cover_url is always None and the app draws its own placeholder. Artwork
is never taken from, hotlinked from or cached from MangaUpdates.
"""
from __future__ import annotations

import httpx

from .base import (Provider, ProviderRateLimited, ProviderTitle, ProviderUnavailable, RateLimiter)
from ..catalog.normalization import (classify_kind, normalize_count, normalize_genres, normalize_rating,
                                     normalize_status, normalize_year)

BASE_URL = "https://api.mangaupdates.com/v1"
USER_AGENT = "MangaVerse/0.5.0 (metadata client; +https://mangaverse.example/contact)"
MAX_PERPAGE = 50
# MangaUpdates also carries novels, artbooks and one-shots; the app's catalogue is comics only.
_WANTED_TYPES = {"manga", "manhwa", "manhua", "webtoon", "oel"}


def _text(value) -> str:
    return value.strip() if isinstance(value, str) else ""


class MangaUpdatesProvider(Provider):
    id = "mangaupdates"
    name = "MangaUpdates"
    attribution = "Metadata from MangaUpdates"
    terms_url = "https://api.mangaupdates.com/"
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
        self._limiter = limiter or RateLimiter(rate_per_second=1.0, burst=2)

    # --- HTTP ---
    def _request(self, method: str, path: str, **kwargs) -> dict:
        self._limiter.acquire()
        try:
            kwargs.setdefault("headers", {"User-Agent": USER_AGENT})
            response = self._client.request(method, path, **kwargs)
        except httpx.HTTPError as error:
            raise ProviderUnavailable(f"mangaupdates request failed: {error}") from error
        if response.status_code == 429:
            retry_after = response.headers.get("Retry-After")
            raise ProviderRateLimited("mangaupdates", float(retry_after) if retry_after else None)
        if response.status_code >= 400:
            raise ProviderUnavailable(f"mangaupdates returned {response.status_code}")
        try:
            return response.json()
        except ValueError as error:
            raise ProviderUnavailable("mangaupdates returned a body that is not JSON") from error

    # --- mapping ---
    def _to_title(self, record: dict) -> ProviderTitle | None:
        """None when the record is not a comic series (novel, artbook, ...)."""
        series_id = record.get("series_id")
        title = _text(record.get("title"))
        if series_id is None or not title:
            return None
        raw_type = _text(record.get("type"))
        if raw_type and raw_type.casefold() not in _WANTED_TYPES:
            return None
        genres = normalize_genres(g.get("genre") for g in record.get("genres") or [] if isinstance(g, dict))
        authors = tuple(a.get("name", "").strip() for a in record.get("authors") or []
                        if isinstance(a, dict) and a.get("name"))
        updated = record.get("last_updated") or {}
        return ProviderTitle(
            provider=self.id,
            provider_id=str(series_id),
            title=title,
            description=_text(record.get("description")),
            alt_titles=(),
            authors=tuple(a for a in authors if a),
            genres=genres,
            kind=classify_kind(raw_type, *genres),
            status=normalize_status(record.get("status")),
            year=normalize_year(record.get("year")),
            rating=normalize_rating(record.get("bayesian_rating")),
            rating_count=normalize_count(record.get("rating_votes")),
            chapter_count=normalize_count(record.get("latest_chapter")),
            cover_url=None,  # no image policy published: never serve their artwork
            source_url=_text(record.get("url")) or f"https://www.mangaupdates.com/series.html?id={series_id}",
            attribution=self.attribution,
            language="en",
            updated_at=updated.get("as_rfc3339") if isinstance(updated, dict) else None,
            extra={"type": raw_type, "no_images": True},
        )

    # --- public API ---
    def search(self, query: str, *, limit: int = 20, offset: int = 0, kind: str | None = None) -> list[ProviderTitle]:
        self._require_enabled()
        perpage = max(1, min(limit, MAX_PERPAGE))
        page = max(0, offset) // perpage + 1
        skip = max(0, offset) % perpage
        body = self._request("POST", "/series/search", json={"search": query.strip(), "page": page, "perpage": perpage})
        titles: list[ProviderTitle] = []
        for entry in body.get("results") or []:
            record = entry.get("record") if isinstance(entry, dict) else None
            if not isinstance(record, dict):
                continue
            mapped = self._to_title(record)
            if mapped is not None:
                titles.append(mapped)
        titles = titles[skip:]
        if kind:
            titles = [t for t in titles if t.kind.casefold() == kind.casefold()]
        return titles

    def get(self, provider_id: str) -> ProviderTitle | None:
        """Series detail. The search response above was captured live; this endpoint's record object
        is the same schema in the API's own OpenAPI document but was not exercised against the live
        API, which tests/fixtures/providers/README.md records."""
        self._require_enabled()
        body = self._request("GET", f"/series/{provider_id}")
        record = body.get("record") if isinstance(body, dict) else None
        if not isinstance(record, dict):
            record = body if isinstance(body, dict) and body.get("series_id") is not None else None
        return self._to_title(record) if record else None
