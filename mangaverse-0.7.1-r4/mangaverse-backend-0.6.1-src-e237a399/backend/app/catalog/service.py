"""The catalogue service: ask every enabled provider, merge, cache, and degrade honestly.

Rules this file exists to keep:
  - Only providers the compliance gate enabled are queried. Disabled ones still appear in the
    response, with their audited reason, so the app can say why a source is missing.
  - One provider failing never fails the request: its status says what happened, the rest still
    answer, and `degraded` is set so the app can offer a retry.
  - Redis is a cache, never a dependency. If it is down, results come from an in-process cache or
    straight from the provider.
  - Provider responses are cached, not user data, and nothing is stored beyond the TTL.
"""
from __future__ import annotations

import hashlib
import json
import logging
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import asdict

from ..compliance.removals import DbRemovalGate, RemovalCheckFailed, RemovalGate
from ..providers.base import (ChapterRemoved, Provider, ProviderCapabilityDenied, ProviderDisabled,
                              ProviderError,
                              ProviderRateLimited, ProviderTitle, ProviderUnavailable)
from ..providers.registry import ProviderRegistry, build_registry
from .deduplication import MergedTitle, merge_records
from .filters import apply_filters, sort_items
from .schemas import (CatalogDetailResponse, CatalogSearchResponse, CatalogTitle, ChapterListResponse,
                      ChapterOut, PagesResponse, SourceRef, SourceStatus)

log = logging.getLogger("mangaverse.catalog")

# One provider page is capped so a single search never fans out into dozens of upstream calls.
MAX_FETCH = 50


class CatalogCache:
    """Redis when it answers, an in-process dict when it does not. Never fails a request."""

    def __init__(self, client=None, ttl: int = 900, max_entries: int = 512):
        self._client = client
        self._ttl = ttl
        self._memory: dict[str, tuple[float, str]] = {}
        self._max_entries = max_entries
        self.hits = 0
        self.misses = 0

    def _redis(self):
        if self._client is not None:
            return self._client
        try:
            from ..redis_client import get_redis
            return get_redis()
        except Exception:  # pragma: no cover - defensive
            return None

    def get(self, key: str):
        client = self._redis()
        if client is not None:
            try:
                raw = client.get(f"catalog:{key}")
                if raw:
                    self.hits += 1
                    return json.loads(raw)
            except Exception as error:
                log.warning("catalog cache: redis read failed (%s), using memory", type(error).__name__)
        entry = self._memory.get(key)
        if entry is not None and entry[0] > time.monotonic():
            self.hits += 1
            return json.loads(entry[1])
        self.misses += 1
        return None

    def set(self, key: str, value) -> None:
        payload = json.dumps(value, ensure_ascii=False)
        client = self._redis()
        if client is not None:
            try:
                client.setex(f"catalog:{key}", self._ttl, payload)
                return
            except Exception as error:
                log.warning("catalog cache: redis write failed (%s), using memory", type(error).__name__)
        if len(self._memory) >= self._max_entries and self._memory:
            self._memory.pop(next(iter(self._memory)))
        self._memory[key] = (time.monotonic() + self._ttl, payload)

    def clear(self) -> None:
        self._memory.clear()


def _cache_key(provider_id: str, query: str, limit: int, offset: int) -> str:
    digest = hashlib.sha256(json.dumps([query, limit, offset], sort_keys=True).encode()).hexdigest()[:20]
    return f"{provider_id}:search:{digest}"


def title_to_dict(title: ProviderTitle) -> dict:
    data = asdict(title)
    for field in ("alt_titles", "authors", "genres"):
        data[field] = list(data[field])
    return data


def title_from_dict(data: dict) -> ProviderTitle:
    return ProviderTitle(
        **{**data,
           "alt_titles": tuple(data.get("alt_titles") or ()),
           "authors": tuple(data.get("authors") or ()),
           "genres": tuple(data.get("genres") or ())}
    )


def _to_schema(merged: MergedTitle) -> CatalogTitle:
    return CatalogTitle(
        id=merged.id,
        title=merged.title,
        alt_titles=merged.alt_titles,
        description=merged.description,
        authors=merged.authors,
        genres=merged.genres,
        kind=merged.kind,
        status=merged.status,
        year=merged.year,
        rating=merged.rating,
        rating_count=merged.rating_count,
        chapter_count=merged.chapter_count,
        cover_url=merged.cover_url,
        source_url=merged.source_url,
        sources=[SourceRef(provider=s.provider, provider_id=s.provider_id, source_url=s.source_url,
                           attribution=s.attribution) for s in merged.sources],
        attribution=merged.attribution,
    )


class CatalogService:
    def __init__(self, registry: ProviderRegistry | None = None, cache: CatalogCache | None = None,
                 timeout: float = 6.0, page_size: int = 20, removals: RemovalGate | None = None):
        self.registry = registry or build_registry()
        self.cache = cache or CatalogCache()
        self.timeout = timeout
        self.page_size = page_size
        # Scanlation groups' removal requests are enforced here, on every read of chapters or pages.
        self.removals = removals or DbRemovalGate()

    # --- provider access ---
    def _fetch(self, provider: Provider, query: str, limit: int, offset: int) -> tuple[list[ProviderTitle], bool]:
        key = _cache_key(provider.id, query, limit, offset)
        cached = self.cache.get(key)
        if cached is not None:
            return [title_from_dict(item) for item in cached], True
        titles = provider.search(query, limit=limit, offset=offset)
        self.cache.set(key, [title_to_dict(t) for t in titles])
        return titles, False

    @staticmethod
    def _status(provider: Provider, state: str, *, message: str | None = None, count: int | None = None) -> SourceStatus:
        return SourceStatus(
            provider=provider.id, name=provider.name, enabled=provider.enabled, status=state,
            message=message, count=count, attribution=provider.attribution,
            terms_url=provider.terms_url, reviewed_on=provider.reviewed_on,
        )

    def _statuses(self, errors: dict[str, tuple[str, str]], counts: dict[str, int]) -> list[SourceStatus]:
        out: list[SourceStatus] = []
        for provider in self.registry.all():
            if not provider.enabled:
                out.append(self._status(provider, "disabled", message=provider.disabled_reason))
            elif provider.id in errors:
                state, message = errors[provider.id]
                out.append(self._status(provider, state, message=message))
            else:
                out.append(self._status(provider, "ok", count=counts.get(provider.id)))
        return out

    # --- public API ---
    def search(self, query: str = "", *, kind: str | None = None, genres: list[str] | None = None,
               status: str | None = None, min_rating: float | None = None, sort: str = "relevance",
               limit: int | None = None, offset: int = 0) -> CatalogSearchResponse:
        limit = limit or self.page_size
        offset = max(0, offset)
        # Fetch one window per provider and page inside it. Ordering is deterministic, so paging is
        # stable; the window is capped at MAX_FETCH per provider (documented as a limitation). It is
        # wider than the page because filters run after deduplication and can drop records.
        window = min(MAX_FETCH, max((limit + offset) * 3, self.page_size))
        records: list[ProviderTitle] = []
        errors: dict[str, tuple[str, str]] = {}
        counts: dict[str, int] = {}
        cache_hits = 0
        # Only providers approved for metadata search are queried; the capability gate, not just the
        # on/off flag, decides.
        enabled = self.registry.enabled_for("metadata_search")
        if enabled:
            with ThreadPoolExecutor(max_workers=len(enabled)) as pool:
                futures = {pool.submit(self._fetch, provider, query, window, 0): provider for provider in enabled}
                for future, provider in futures.items():
                    try:
                        titles, was_cached = future.result(timeout=self.timeout)
                    except ProviderRateLimited as error:
                        errors[provider.id] = ("rate_limited", f"rate limited{' for %ss' % int(error.retry_after) if error.retry_after else ''}")
                        log.warning("catalog: %s rate limited", provider.id)
                        continue
                    except ProviderDisabled as error:
                        errors[provider.id] = ("disabled", str(error.reason))
                        continue
                    except ProviderUnavailable as error:
                        errors[provider.id] = ("error", str(error))
                        log.warning("catalog: %s unavailable: %s", provider.id, error)
                        continue
                    except TimeoutError:
                        errors[provider.id] = ("timeout", f"no answer within {self.timeout:.0f}s")
                        log.warning("catalog: %s timed out", provider.id)
                        continue
                    except ProviderError as error:  # any other adapter failure
                        errors[provider.id] = ("error", str(error))
                        continue
                    except Exception as error:  # never let one adapter break the request
                        errors[provider.id] = ("error", f"{type(error).__name__}: {error}")
                        log.exception("catalog: %s raised", provider.id)
                        continue
                    records.extend(titles)
                    counts[provider.id] = len(titles)
                    cache_hits += 1 if was_cached else 0

        merged = merge_records(records)
        filtered = apply_filters(merged, kind=kind, genres=genres, status=status, min_rating=min_rating)
        ordered = sort_items(filtered, sort, query)
        page = ordered[offset:offset + limit]
        statuses = self._statuses(errors, counts)
        return CatalogSearchResponse(
            items=[_to_schema(item) for item in page],
            total=len(ordered),
            limit=limit,
            offset=offset,
            sort=sort,
            query=query,
            sources=statuses,
            cached=bool(enabled) and cache_hits == len(enabled),
            degraded=bool(errors),
        )

    # --- chapters and pages (capability-gated) ---
    def chapters(self, provider_id: str, item_id: str, *, language: str = "en",
                 limit: int = 100, offset: int = 0) -> ChapterListResponse:
        provider = self.registry.get(provider_id)
        if provider is None:
            raise ProviderUnavailable(f"unknown provider {provider_id}")
        record = provider.capabilities.get("chapter_discovery") or {}
        provider.require_capability("chapter_discovery")
        page = provider.chapters(item_id, language=language, limit=limit, offset=offset)
        try:
            blocked = self.removals.blocked_map(provider.id, page.items)
        except RemovalCheckFailed as error:
            # Fail closed: an unreadable removal store is not permission to serve chapters.
            self.removals.record(removal_id=None, provider=provider.id, chapter_id=None,
                                 action="check_failed", outcome="refused", detail=str(error))
            raise ProviderUnavailable(
                "removal status could not be checked, so chapters are not being served") from error
        for chapter_id, removal_id in blocked.items():
            self.removals.record(removal_id=removal_id, provider=provider.id, chapter_id=chapter_id,
                                 action="list_hidden", outcome="blocked",
                                 detail="chapter hidden from the list at a scanlation group's request")
        visible = [chapter for chapter in page.items if chapter.provider_id not in blocked]
        return ChapterListResponse(
            provider=provider.id,
            provider_name=provider.name,
            attribution=provider.attribution,
            terms_url=provider.terms_url,
            conditions=list(record.get("conditions") or []),
            total=page.total,
            limit=page.limit,
            offset=page.offset,
            has_more=page.has_more,
            removed=len(blocked),
            items=[ChapterOut(
                provider=chapter.provider,
                chapter_id=chapter.provider_id,
                number=chapter.number,
                number_label=chapter.number_label,
                title=chapter.title,
                language=chapter.language,
                pages=chapter.pages,
                published_at=chapter.published_at,
                scanlation_group=chapter.scanlation_group,
                source_url=chapter.source_url,
                external_url=chapter.external_url,
                readable=chapter.readable,
            ) for chapter in visible],
        )

    def chapter_status(self, provider_id: str, chapter_id: str) -> dict:
        """
        Whether this chapter may be read, answered before any page is fetched.

        The app asks this first and only starts a reading session on a clear "not removed". If the
        check itself fails, this raises, so the app refuses instead of guessing.
        """
        provider = self.registry.get(provider_id)
        if provider is None:
            raise ProviderUnavailable(f"unknown provider {provider_id}")
        provider.require_capability("chapter_discovery")
        info = provider.chapter(chapter_id) if hasattr(provider, "chapter") else None
        try:
            decision = self.removals.blocked_chapter(
                provider.id, chapter_id=chapter_id,
                scanlation_group_id=getattr(info, "scanlation_group_id", None),
                scanlation_group=getattr(info, "scanlation_group", None),
                title_id=getattr(info, "title_id", None))
        except RemovalCheckFailed as error:
            self.removals.record(removal_id=None, provider=provider.id, chapter_id=chapter_id,
                                 action="check_failed", outcome="refused", detail=str(error))
            raise ProviderUnavailable(
                "removal status could not be checked, so this chapter is not being served") from error
        if decision is not None:
            self.removals.record(removal_id=decision.removal_id, provider=provider.id,
                                 chapter_id=chapter_id, action="status_refused", outcome="blocked",
                                 detail=decision.reason)
        return {
            "provider": provider.id,
            "chapter_id": chapter_id,
            "removed": decision is not None,
            "reason": decision.reason if decision else None,
            "requested_by": decision.requested_by if decision else None,
            "scanlation_group": getattr(info, "scanlation_group", None),
            "readable": bool(getattr(info, "readable", True)) and decision is None,
        }

    def pages(self, provider_id: str, chapter_id: str, *, quality: str = "data-saver") -> PagesResponse:
        provider = self.registry.get(provider_id)
        if provider is None:
            raise ProviderUnavailable(f"unknown provider {provider_id}")
        record = provider.capabilities.get("native_reading") or {}
        provider.require_capability("native_reading")
        # A removed chapter never reaches the page endpoint, whatever the app asks for.
        try:
            if hasattr(provider, "chapter"):
                info = provider.chapter(chapter_id)
                decision = self.removals.blocked_chapter(
                    provider.id, chapter_id=chapter_id,
                    scanlation_group_id=info.scanlation_group_id,
                    scanlation_group=info.scanlation_group,
                    title_id=getattr(info, "title_id", None))
            else:
                decision = self.removals.blocked_chapter(provider.id, chapter_id=chapter_id)
        except RemovalCheckFailed as error:
            # Fail closed: if the check cannot be completed, no pages are served.
            self.removals.record(removal_id=None, provider=provider.id, chapter_id=chapter_id,
                                 action="check_failed", outcome="refused", detail=str(error))
            raise ProviderUnavailable(
                "removal status could not be checked, so this chapter is not being served") from error
        if decision is not None:
            self.removals.record(removal_id=decision.removal_id, provider=provider.id,
                                 chapter_id=chapter_id, action="page_refused", outcome="blocked",
                                 detail=decision.reason)
            raise ChapterRemoved(provider.id, chapter_id, decision.reason)
        pages = provider.pages(chapter_id, quality=quality)
        if not pages.page_urls:
            # An external or unavailable chapter has no page images. Say so instead of handing the
            # app an empty reader.
            raise ProviderUnavailable(
                f"{provider.name} returned no page images for this chapter; it is probably hosted "
                "on the publisher's own site")
        return PagesResponse(
            provider=provider.id,
            chapter_id=pages.chapter_id,
            quality=pages.quality,
            base_url=pages.base_url,
            pages=list(pages.page_urls),
            issued_at=pages.issued_at,
            expires_in_seconds=pages.expires_in_seconds,
            attribution=provider.attribution,
            conditions=list(record.get("conditions") or []),
        )

    def title(self, provider_id: str, item_id: str) -> CatalogDetailResponse | None:
        provider = self.registry.get(provider_id)
        if provider is None or not provider.enabled:
            return None
        if provider.capability("title_details") != "approved":
            return None
        record = provider.get(item_id)
        if record is None:
            return None
        # Look for the same series on the other enabled sources so the detail screen can list them.
        siblings: list[ProviderTitle] = []
        for other in self.registry.enabled():
            if other.id == provider.id:
                continue
            try:
                found, _ = self._fetch(other, record.title, 5, 0)
            except ProviderError:
                continue
            siblings.extend(found)
        merged = merge_records([record, *siblings])
        primary = next((m for m in merged if m.id == f"{provider.id}:{item_id}"), merged[0])
        schema = _to_schema(primary)
        return CatalogDetailResponse(**schema.model_dump(),
                                     source_status=self._status(provider, "ok", count=1))
