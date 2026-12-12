"""AniList adapter. Real HTTP against the GraphQL API at https://graphql.anilist.co. DISABLED.

Audit (docs/PROVIDER_AUDIT.md, 2026-12-10). API terms of use, quoted:
  "Free for non-commercial usage."
  "Prohibited from use within competing noncomplementary services of the same nature. This includes,
   but is not limited to Anime/Manga list/tracker services."
  "Hoarding or mass collection of data from the AniList API is strictly prohibited."
Manga Verse keeps a library with reading progress, so it reads as a manga list/tracker service and
sits inside the prohibited class; the naming rules would apply too. Off until a new documented
review or written permission changes the compliance record. No setting can switch it on.

Rate limiting: 90 requests/minute, currently degraded to 30 requests/minute, with X-RateLimit-* and
Retry-After on 429, so the adapter runs at 0.5 requests/second.
"""
from __future__ import annotations

import httpx

from .base import Provider, ProviderRateLimited, ProviderTitle, ProviderUnavailable, RateLimiter
from ..catalog.normalization import (classify_kind, normalize_alt_titles, normalize_count,
                                     normalize_description, normalize_genres, normalize_rating,
                                     normalize_status, normalize_year)

ENDPOINT = "https://graphql.anilist.co"
USER_AGENT = "MangaVerse/0.5.0 (metadata client; +https://mangaverse.example/contact)"
_NOT_COMICS = {"NOVEL"}
_COUNTRY_KIND = {"KR": "Manhwa", "CN": "Manhua", "TW": "Manhua", "JP": "Manga"}

_MEDIA_FIELDS = """
  id
  title { romaji english native }
  description(asHtml: false)
  genres
  status
  chapters
  volumes
  averageScore
  popularity
  startDate { year }
  coverImage { extraLarge large }
  siteUrl
  format
  countryOfOrigin
"""

_SEARCH = f"""
query ($search: String, $page: Int, $perPage: Int) {{
  Page(page: $page, perPage: $perPage) {{
    pageInfo {{ total currentPage lastPage hasNextPage }}
    media(search: $search, type: MANGA, sort: SEARCH_MATCH) {{ {_MEDIA_FIELDS} }}
  }}
}}
"""

_BY_ID = f"query ($id: Int) {{ Media(id: $id, type: MANGA) {{ {_MEDIA_FIELDS} }} }}"


class AniListProvider(Provider):
    id = "anilist"
    name = "AniList"
    attribution = "Metadata from AniList"
    terms_url = "https://anilist.gitbook.io/anilist-apiv2-docs/docs/guide/terms-of-use"
    reviewed_on = "2026-12-10"
    audited_enabled = False
    disabled_reason = ("the API terms prohibit use inside competing manga list/tracker services, and "
                       "Manga Verse keeps a library with reading progress; the naming rules would also apply")

    def __init__(self, client: httpx.Client | None = None, limiter: RateLimiter | None = None):
        self._client = client or httpx.Client(
            timeout=httpx.Timeout(10.0, connect=5.0),
            headers={"User-Agent": USER_AGENT, "Content-Type": "application/json", "Accept": "application/json"},
        )
        # 30/min while degraded; 0.5/s with a burst of 2 never reaches it.
        self._limiter = limiter or RateLimiter(rate_per_second=0.5, burst=2)

    def _post(self, query: str, variables: dict) -> dict:
        self._limiter.acquire()
        try:
            response = self._client.post(ENDPOINT, json={"query": query, "variables": variables},
                                         headers={"User-Agent": USER_AGENT})
        except httpx.HTTPError as error:
            raise ProviderUnavailable(f"anilist request failed: {error}") from error
        if response.status_code == 429:
            retry_after = response.headers.get("Retry-After")
            raise ProviderRateLimited("anilist", float(retry_after) if retry_after else None)
        if response.status_code >= 400:
            raise ProviderUnavailable(f"anilist returned {response.status_code}")
        try:
            body = response.json()
        except ValueError as error:
            raise ProviderUnavailable("anilist returned a body that is not JSON") from error
        if body.get("errors"):
            message = body["errors"][0].get("message", "GraphQL error") if isinstance(body["errors"][0], dict) else "GraphQL error"
            raise ProviderUnavailable(f"anilist error: {message}")
        return body.get("data") or {}

    def _to_title(self, media: dict) -> ProviderTitle | None:
        if not isinstance(media, dict) or not media.get("id"):
            return None
        if (media.get("format") or "").upper() in _NOT_COMICS:
            return None
        titles = media.get("title") or {}
        title = (titles.get("english") or titles.get("romaji") or titles.get("native") or "").strip()
        if not title:
            return None
        genres = normalize_genres(media.get("genres") or [])
        country = (media.get("countryOfOrigin") or "").upper()
        kind = classify_kind(media.get("format"), *genres)
        if kind == "Unknown" and country in _COUNTRY_KIND:
            kind = _COUNTRY_KIND[country]
        cover = media.get("coverImage") or {}
        return ProviderTitle(
            provider=self.id,
            provider_id=str(media["id"]),
            title=title,
            description=normalize_description(media.get("description")),
            alt_titles=normalize_alt_titles([titles.get("romaji"), titles.get("native")], title),
            authors=(),
            genres=genres,
            kind=kind,
            status=normalize_status(media.get("status")),
            year=normalize_year((media.get("startDate") or {}).get("year")),
            rating=normalize_rating(media.get("averageScore")),
            rating_count=normalize_count(media.get("popularity")),
            chapter_count=normalize_count(media.get("chapters")),
            cover_url=cover.get("extraLarge") or cover.get("large"),
            source_url=media.get("siteUrl") or f"https://anilist.co/manga/{media['id']}",
            attribution=self.attribution,
            language="en",
            extra={"format": media.get("format"), "country": country},
        )

    def search(self, query: str, *, limit: int = 20, offset: int = 0, kind: str | None = None) -> list[ProviderTitle]:
        self._require_enabled()
        per_page = max(1, min(limit, 50))
        page = max(0, offset) // per_page + 1
        data = self._post(_SEARCH, {"search": query.strip() or None, "page": page, "perPage": per_page})
        media = ((data.get("Page") or {}).get("media") or [])
        titles = [t for t in (self._to_title(m) for m in media) if t]
        if kind:
            titles = [t for t in titles if t.kind.casefold() == kind.casefold()]
        return titles

    def get(self, provider_id: str) -> ProviderTitle | None:
        self._require_enabled()
        data = self._post(_BY_ID, {"id": int(provider_id)})
        return self._to_title(data.get("Media") or {})
