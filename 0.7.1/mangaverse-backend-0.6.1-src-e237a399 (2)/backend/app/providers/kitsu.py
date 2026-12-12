"""Kitsu adapter. Real HTTP against https://kitsu.io/api/edge. DISABLED by default.

Audit (docs/PROVIDER_AUDIT.md, 2026-12-10, https://kitsu.app/terms): the terms grant only "a
personal, fully revocable, non-transferable and non-exclusive license", and 1.3 forbids using "Kitsu
content ... separate or apart from your use of Kitsu Services". A third-party app showing its
catalogue is outside that, so the adapter is written, tested against a captured response, and off.
There is no switch: activation follows the compliance record in app/compliance, and this record says
off until Kitsu grants written permission and the audit is redone. Kitsu publishes no numeric rate
limit, so the adapter runs at 1 req/s.
"""
from __future__ import annotations

import httpx

from .base import Provider, ProviderRateLimited, ProviderTitle, ProviderUnavailable, RateLimiter
from ..catalog.normalization import (classify_kind, normalize_alt_titles, normalize_count,
                                     normalize_description, normalize_genres, normalize_rating,
                                     normalize_status, normalize_year)

BASE_URL = "https://kitsu.io/api/edge"
USER_AGENT = "MangaVerse/0.5.0 (metadata client; +https://mangaverse.example/contact)"
MAX_LIMIT = 20
_NOT_COMICS = {"novel", "oneshot", "one_shot", "doujin"}


class KitsuProvider(Provider):
    id = "kitsu"
    name = "Kitsu"
    attribution = "Metadata from Kitsu"
    terms_url = "https://kitsu.app/terms"
    reviewed_on = "2026-12-10"
    audited_enabled = False
    disabled_reason = ("Kitsu's terms (1.3) forbid using Kitsu content apart from the Kitsu Services, "
                       "and the licence is personal")

    def __init__(self, client: httpx.Client | None = None, limiter: RateLimiter | None = None):
        self._client = client or httpx.Client(
            base_url=BASE_URL, timeout=httpx.Timeout(10.0, connect=5.0),
            headers={"User-Agent": USER_AGENT, "Accept": "application/vnd.api+json"},
        )
        self._limiter = limiter or RateLimiter(rate_per_second=1.0, burst=2)

    def _get(self, path: str, params: dict) -> dict:
        self._limiter.acquire()
        try:
            response = self._client.get(path, params=params, headers={"User-Agent": USER_AGENT})
        except httpx.HTTPError as error:
            raise ProviderUnavailable(f"kitsu request failed: {error}") from error
        if response.status_code == 429:
            retry_after = response.headers.get("Retry-After")
            raise ProviderRateLimited("kitsu", float(retry_after) if retry_after else None)
        if response.status_code == 404:
            return {}
        if response.status_code >= 400:
            raise ProviderUnavailable(f"kitsu returned {response.status_code}")
        try:
            return response.json()
        except ValueError as error:
            raise ProviderUnavailable("kitsu returned a body that is not JSON") from error

    def _to_title(self, item: dict) -> ProviderTitle | None:
        attributes = item.get("attributes") or {}
        subtype = (attributes.get("subtype") or "").casefold()
        if subtype in _NOT_COMICS:
            return None
        titles = attributes.get("titles") or {}
        title = (attributes.get("canonicalTitle") or titles.get("en") or titles.get("en_jp")
                 or titles.get("ja_jp") or "").strip()
        if not item.get("id") or not title:
            return None
        genres = normalize_genres([])
        poster = attributes.get("posterImage") or {}
        slug = attributes.get("slug") or item["id"]
        return ProviderTitle(
            provider=self.id,
            provider_id=str(item["id"]),
            title=title,
            description=normalize_description(attributes.get("synopsis")),
            alt_titles=normalize_alt_titles(
                [titles.get("en"), titles.get("en_jp"), titles.get("ja_jp")], title),
            authors=(),
            genres=genres,
            kind=classify_kind(subtype),
            status=normalize_status(attributes.get("status")),
            year=normalize_year(attributes.get("startDate")),
            rating=normalize_rating(attributes.get("averageRating")),
            rating_count=normalize_count(attributes.get("userCount")),
            chapter_count=normalize_count(attributes.get("chapterCount")),
            cover_url=poster.get("original") or poster.get("medium"),
            source_url=f"https://kitsu.app/manga/{slug}",
            attribution=self.attribution,
            language="en",
            updated_at=attributes.get("updatedAt"),
            extra={"subtype": subtype},
        )

    def search(self, query: str, *, limit: int = 20, offset: int = 0, kind: str | None = None) -> list[ProviderTitle]:
        self._require_enabled()
        per_page = max(1, min(limit, MAX_LIMIT))
        params = {"page[limit]": per_page, "page[offset]": max(0, offset)}
        if query.strip():
            params["filter[text]"] = query.strip()
        else:
            params["sort"] = "-userCount"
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
