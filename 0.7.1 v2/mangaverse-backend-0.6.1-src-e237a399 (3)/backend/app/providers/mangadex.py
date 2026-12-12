"""MangaDex adapter: metadata search and detail, plus chapter discovery and page URLs.

Compliance (see docs/PROVIDER_AUDIT.md and app/compliance/__init__.py):
  - https://api.mangadex.org/docs/ - API is public and free for projects that credit MangaDex,
    credit scanlation groups and honour their removal requests "if you allow reading chapters", and
    run no ads or paid services.
  - https://api.mangadex.org/docs/04-chapter/retrieving-chapter/ - page images come from
    GET /at-home/server/:chapterId, whose base URL is guaranteed for 15 minutes.
  - https://api.mangadex.org/docs/02-authentication/ - never send auth headers to *.mangadex.network
    or uploads.mangadex.org.
Chapter discovery and page retrieval are gated on the `chapter_discovery` and `native_reading`
capability records, both approved by the owner on 2026-12-11 with conditions.
Images are never copied, re-hosted or stored: only URLs are passed through, and the phone loads
them from MangaDex's own host.
"""
from __future__ import annotations

from datetime import datetime, timezone

import httpx

from .base import (KINDS, STATUSES, Provider, ProviderChapter, ProviderChapterPage, ProviderPages,
                   ProviderRateLimited,
                   ProviderTitle, ProviderUnavailable, RateLimiter)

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


def _now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat()


def _group_name(value: object) -> str | None:
    """A group called "Unknown" tells nobody anything, so it is reported as no group at all."""
    if not isinstance(value, str):
        return None
    name = value.strip()
    if not name or name.lower() in {"unknown", "n/a", "none"}:
        return None
    return name


def _first_float(value) -> float | None:
    if value is None:
        return None
    text = str(value).strip()
    if not text:
        return None
    try:
        return float(text)
    except ValueError:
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

    # --- chapters and pages (capability-gated) ---
    def chapters(self, provider_id: str, *, language: str = "en", limit: int = 100,
                 offset: int = 0) -> ProviderChapterPage:
        self.require_capability("chapter_discovery")
        payload = self._get(f"/manga/{provider_id}/feed", {
            "limit": max(1, min(limit, MAX_LIMIT)),
            "offset": max(0, offset),
            "translatedLanguage[]": [language],
            "includes[]": ["scanlation_group"],
            "order[chapter]": "asc",
        })
        chapters: list[ProviderChapter] = []
        for item in payload.get("data") or []:
            attributes = item.get("attributes") or {}
            group_name = None
            group_id = None
            title_id = None
            for relationship in item.get("relationships") or []:
                if relationship.get("type") == "scanlation_group":
                    group_id = relationship.get("id")
                    group_name = _group_name((relationship.get("attributes") or {}).get("name"))
                elif relationship.get("type") == "manga":
                    title_id = relationship.get("id")
            external_url = attributes.get("externalUrl") or None
            chapters.append(ProviderChapter(
                provider=self.id,
                provider_id=item["id"],
                number=_first_float(attributes.get("chapter")),
                number_label=(attributes.get("chapter") or None),
                title=(attributes.get("title") or None),
                language=attributes.get("translatedLanguage") or language,
                published_at=attributes.get("publishAt"),
                pages=_first_int(attributes.get("pages")),
                # A chapter with no group is reported as unknown, never as an empty string that
                # would read like a group name.
                scanlation_group=group_name,
                scanlation_group_id=group_id,
                title_id=title_id,
                source_url=f"https://mangadex.org/chapter/{item['id']}",
                external_url=external_url,
                # MangaDex hosts some chapters elsewhere (the publisher's own reader). Those are
                # never read here: the app links out or says it cannot open them.
                readable=bool(external_url is None and not attributes.get("isUnavailable")),
            ))
        return ProviderChapterPage(items=tuple(chapters), total=_first_int(payload.get("total")),
                                   limit=limit, offset=offset)

    def chapter(self, chapter_id: str) -> ProviderChapter:
        """One chapter, with its scanlation group. Used to check removals before serving pages."""
        self.require_capability("chapter_discovery")
        payload = self._get(f"/chapter/{chapter_id}", {"includes[]": ["scanlation_group"]})
        data = payload.get("data") or {}
        attributes = data.get("attributes") or {}
        group_name = None
        group_id = None
        title_id = None
        for relationship in data.get("relationships") or []:
            if relationship.get("type") == "scanlation_group":
                group_id = relationship.get("id")
                group_name = _group_name((relationship.get("attributes") or {}).get("name"))
            elif relationship.get("type") == "manga":
                title_id = relationship.get("id")
        external_url = attributes.get("externalUrl") or None
        return ProviderChapter(
            provider=self.id,
            provider_id=data.get("id") or chapter_id,
            number=_first_float(attributes.get("chapter")),
            number_label=(attributes.get("chapter") or None),
            title=(attributes.get("title") or None),
            language=attributes.get("translatedLanguage") or "en",
            published_at=attributes.get("publishAt"),
            pages=_first_int(attributes.get("pages")),
            scanlation_group=group_name,
            scanlation_group_id=group_id,
            title_id=title_id,
            source_url=f"https://mangadex.org/chapter/{data.get('id') or chapter_id}",
            external_url=external_url,
            readable=bool(external_url is None and not attributes.get("isUnavailable")),
        )

    def pages(self, chapter_id: str, *, quality: str = "data-saver") -> ProviderPages:
        self.require_capability("native_reading")
        wanted = "dataSaver" if quality == "data-saver" else "data"
        payload = self._get(f"/at-home/server/{chapter_id}", {})
        chapter = payload.get("chapter") or {}
        base_url = (payload.get("baseUrl") or "").rstrip("/")
        names = chapter.get(wanted) or []
        folder = "data-saver" if wanted == "dataSaver" else "data"
        page_urls = tuple(f"{base_url}/{folder}/{chapter.get('hash')}/{name}" for name in names)
        return ProviderPages(
            provider=self.id,
            chapter_id=chapter_id,
            quality=quality,
            base_url=base_url,
            page_urls=page_urls,
            issued_at=_now_iso(),
            # MangaDex guarantees the base URL for 15 minutes; we tell the app so it can refresh.
            expires_in_seconds=900,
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
