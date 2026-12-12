"""Shikimori adapter. Real HTTP against https://shikimori.one/api. DISABLED by default.

Audit (docs/PROVIDER_AUDIT.md, 2026-12-10): https://shikimori.one/api/doc/1.0 documents 5 requests
per second and 90 per minute, and requires the User-Agent to carry the registered OAuth application
name. The user agreement at https://shikimori.one/terms contains no clause granting a third-party app
the right to display its catalogue data and no attribution or image rule, so the adapter stays off
until a new documented review or written permission changes the compliance record. No setting can
switch it on.
"""
from __future__ import annotations

import httpx

from .base import Provider, ProviderRateLimited, ProviderTitle, ProviderUnavailable, RateLimiter
from ..catalog.normalization import (classify_kind, normalize_alt_titles, normalize_count,
                                     normalize_description, normalize_genres, normalize_rating,
                                     normalize_status, normalize_year)

BASE_URL = "https://shikimori.one"
USER_AGENT = "MangaVerse/0.5.0 (metadata client; +https://mangaverse.example/contact)"
_NOT_COMICS = {"novel", "one_shot"}


class ShikimoriProvider(Provider):
    id = "shikimori"
    name = "Shikimori"
    attribution = "Metadata from Shikimori"
    terms_url = "https://shikimori.one/api/doc/1.0"
    reviewed_on = "2026-12-10"
    audited_enabled = False
    disabled_reason = ("the Shikimori user agreement contains no clause granting a third-party app the "
                       "right to display its catalogue data, and no attribution or image rule")

    def __init__(self, client: httpx.Client | None = None, limiter: RateLimiter | None = None):
        self._client = client or httpx.Client(
            base_url=BASE_URL, timeout=httpx.Timeout(10.0, connect=5.0),
            headers={"User-Agent": USER_AGENT, "Accept": "application/json"},
        )
        # Documented: 5/s and 90/min. 4/s with a burst of 4 stays under the minute allowance.
        self._limiter = limiter or RateLimiter(rate_per_second=4.0, burst=4)

    def _get(self, path: str, params: dict):
        self._limiter.acquire()
        try:
            response = self._client.get(path, params=params, headers={"User-Agent": USER_AGENT})
        except httpx.HTTPError as error:
            raise ProviderUnavailable(f"shikimori request failed: {error}") from error
        if response.status_code == 429:
            retry_after = response.headers.get("Retry-After")
            raise ProviderRateLimited("shikimori", float(retry_after) if retry_after else None)
        if response.status_code == 404:
            return None
        if response.status_code >= 400:
            raise ProviderUnavailable(f"shikimori returned {response.status_code}")
        try:
            return response.json()
        except ValueError as error:
            raise ProviderUnavailable("shikimori returned a body that is not JSON") from error

    def _to_title(self, item: dict) -> ProviderTitle | None:
        if not isinstance(item, dict):
            return None
        raw_kind = (item.get("kind") or "").casefold()
        if raw_kind in _NOT_COMICS:
            return None
        title = (item.get("name") or item.get("russian") or "").strip()
        if not item.get("id") or not title:
            return None
        image = item.get("image") or {}
        image_url = image.get("original")
        if image_url and image_url.startswith("/"):
            image_url = f"{BASE_URL}{image_url}"
        genres = normalize_genres([g.get("name") or g.get("russian") for g in item.get("genres") or []
                                   if isinstance(g, dict)])
        released = item.get("released_on") or item.get("aired_on")
        return ProviderTitle(
            provider=self.id,
            provider_id=str(item["id"]),
            title=title,
            description=normalize_description(item.get("description")),
            alt_titles=normalize_alt_titles([item.get("russian"), *(item.get("english") or []),
                                             *(item.get("japanese") or []), *(item.get("synonyms") or [])], title),
            authors=(),
            genres=genres,
            kind=classify_kind(raw_kind, *genres),
            status=normalize_status(item.get("status")),
            year=normalize_year(released),
            rating=normalize_rating(item.get("score")),
            rating_count=None,
            chapter_count=normalize_count(item.get("chapters")),
            cover_url=image_url,
            source_url=f"{BASE_URL}{item.get('url') or '/mangas/' + str(item['id'])}",
            attribution=self.attribution,
            language="ru",
            extra={"kind": raw_kind, "myanimelist_id": item.get("myanimelist_id")},
        )

    def search(self, query: str, *, limit: int = 20, offset: int = 0, kind: str | None = None) -> list[ProviderTitle]:
        self._require_enabled()
        per_page = max(1, min(limit, 50))
        params = {"limit": per_page, "page": max(0, offset) // per_page + 1, "order": "popularity"}
        if query.strip():
            params["search"] = query.strip()
        body = self._get("/api/mangas", params)
        titles = [t for t in (self._to_title(i) for i in (body or [])) if t]
        if kind:
            titles = [t for t in titles if t.kind.casefold() == kind.casefold()]
        return titles

    def get(self, provider_id: str) -> ProviderTitle | None:
        self._require_enabled()
        return self._to_title(self._get(f"/api/mangas/{provider_id}", {}))
