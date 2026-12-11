"""Jikan adapter. Real HTTP against https://api.jikan.moe/v4. DISABLED by default.

Audit (docs/PROVIDER_AUDIT.md, 2026-12-10, https://docs.api.jikan.moe/): "Jikan is an Unofficial
MyAnimeList API. It scrapes the website to satisfy the need for a complete API - which MyAnimeList
lacks." Published limits: 60 requests/minute, 3 requests/second, 24 hour cache. There are no Jikan
terms granting redistribution and the data is scraped MyAnimeList, so the adapter stays off until a
new documented review or written permission changes the compliance record. No setting can switch it
on.
"""
from __future__ import annotations

import httpx

from .base import Provider, ProviderRateLimited, ProviderTitle, ProviderUnavailable, RateLimiter
from ..catalog.normalization import (classify_kind, normalize_alt_titles, normalize_count,
                                     normalize_description, normalize_genres, normalize_rating,
                                     normalize_status, normalize_year)

BASE_URL = "https://api.jikan.moe/v4"
USER_AGENT = "MangaVerse/0.5.0 (metadata client; +https://mangaverse.example/contact)"
_NOT_COMICS = {"novel", "light novel"}


class JikanProvider(Provider):
    id = "jikan"
    name = "Jikan"
    attribution = "Metadata via Jikan (unofficial MyAnimeList API)"
    terms_url = "https://docs.api.jikan.moe/"
    reviewed_on = "2026-12-10"
    audited_enabled = False
    disabled_reason = ("Jikan is an unofficial scraper of MyAnimeList with no terms granting "
                       "redistribution, so using it would be scraping MyAnimeList by another route")

    def __init__(self, client: httpx.Client | None = None, limiter: RateLimiter | None = None):
        self._client = client or httpx.Client(
            base_url=BASE_URL, timeout=httpx.Timeout(10.0, connect=5.0),
            headers={"User-Agent": USER_AGENT, "Accept": "application/json"},
        )
        # Documented allowance is 3/s and 60/min; 2/s keeps the shared IP well inside it.
        self._limiter = limiter or RateLimiter(rate_per_second=2.0, burst=3)

    def _get(self, path: str, params: dict) -> dict:
        self._limiter.acquire()
        try:
            response = self._client.get(path, params=params, headers={"User-Agent": USER_AGENT})
        except httpx.HTTPError as error:
            raise ProviderUnavailable(f"jikan request failed: {error}") from error
        if response.status_code == 429:
            retry_after = response.headers.get("Retry-After")
            raise ProviderRateLimited("jikan", float(retry_after) if retry_after else None)
        if response.status_code == 404:
            return {}
        if response.status_code >= 400:
            raise ProviderUnavailable(f"jikan returned {response.status_code}")
        try:
            return response.json()
        except ValueError as error:
            raise ProviderUnavailable("jikan returned a body that is not JSON") from error

    def _to_title(self, item: dict) -> ProviderTitle | None:
        raw_type = (item.get("type") or "").casefold()
        if raw_type in _NOT_COMICS:
            return None
        title = (item.get("title_english") or item.get("title") or "").strip()
        if not item.get("mal_id") or not title:
            return None
        titles = [t.get("title") for t in item.get("titles") or [] if isinstance(t, dict)]
        images = item.get("images") or {}
        jpg = images.get("jpg") or {}
        published = item.get("published") or {}
        year = ((published.get("prop") or {}).get("from") or {}).get("year")
        genres = normalize_genres([g.get("name") for g in item.get("genres") or [] if isinstance(g, dict)]
                                  + [t.get("name") for t in item.get("themes") or [] if isinstance(t, dict)])
        authors = tuple(a.get("name", "").strip() for a in item.get("authors") or []
                        if isinstance(a, dict) and a.get("name"))
        return ProviderTitle(
            provider=self.id,
            provider_id=str(item["mal_id"]),
            title=title,
            description=normalize_description(item.get("synopsis")),
            alt_titles=normalize_alt_titles([*titles, *(item.get("title_synonyms") or [])], title),
            authors=authors,
            genres=genres,
            kind=classify_kind(item.get("type"), *genres),
            status=normalize_status(item.get("status")),
            year=normalize_year(year),
            rating=normalize_rating(item.get("score")),
            rating_count=normalize_count(item.get("scored_by")),
            chapter_count=normalize_count(item.get("chapters")),
            cover_url=jpg.get("large_image_url") or jpg.get("image_url"),
            source_url=item.get("url") or f"https://myanimelist.net/manga/{item['mal_id']}",
            attribution=self.attribution,
            language="en",
            extra={"type": item.get("type"), "mal_id": item["mal_id"]},
        )

    def search(self, query: str, *, limit: int = 20, offset: int = 0, kind: str | None = None) -> list[ProviderTitle]:
        self._require_enabled()
        per_page = max(1, min(limit, 25))
        page = max(0, offset) // per_page + 1
        params = {"limit": per_page, "page": page, "order_by": "members", "sort": "desc"}
        if query.strip():
            params["q"] = query.strip()
        else:
            params["q"] = "manga"
        body = self._get("/manga", params)
        titles = [t for t in (self._to_title(i) for i in body.get("data") or []) if t]
        if kind:
            titles = [t for t in titles if t.kind.casefold() == kind.casefold()]
        return titles

    def get(self, provider_id: str) -> ProviderTitle | None:
        self._require_enabled()
        body = self._get(f"/manga/{provider_id}", {})
        data = body.get("data")
        return self._to_title(data) if isinstance(data, dict) else None
