"""Provider adapter contract.

Every provider adapter turns one external catalogue into the same `ProviderTitle` shape, so the
catalogue service, deduplication and the Android client never depend on a provider's own JSON.

An adapter is enabled only when docs/PROVIDER_AUDIT.md records a completed review for it: terms,
rate limit, attribution and image policy read from the provider's own pages, with the review date.
A disabled adapter still exists so the API can tell the app which sources are off and why.
"""
from __future__ import annotations

import threading
import time
from abc import ABC, abstractmethod
from dataclasses import dataclass, field

KINDS = ("Manga", "Manhwa", "Manhua", "Webtoon", "Unknown")
STATUSES = ("Ongoing", "Completed", "Hiatus", "Cancelled", "Unknown")


class ProviderError(RuntimeError):
    """Base class for provider failures the API turns into a per-source error."""


class ProviderDisabled(ProviderError):
    """The provider is not enabled; `reason` is the audit finding."""

    def __init__(self, provider: str, reason: str):
        super().__init__(f"{provider} is disabled: {reason}")
        self.provider = provider
        self.reason = reason


class ProviderRateLimited(ProviderError):
    """The provider answered 429 (or its equivalent). `retry_after` is seconds, when it says."""

    def __init__(self, provider: str, retry_after: float | None = None):
        super().__init__(f"{provider} rate limited")
        self.provider = provider
        self.retry_after = retry_after


class ProviderUnavailable(ProviderError):
    """Network failure, timeout or an unexpected response."""


class ProviderCapabilityDenied(ProviderError):
    """The provider is enabled, but this capability is not approved. `reason` says why."""

    def __init__(self, provider: str, capability: str, reason: str):
        super().__init__(f"{provider} may not use {capability}: {reason}")
        self.provider = provider
        self.capability = capability
        self.reason = reason


class ChapterRemoved(ProviderError):
    """A scanlation group asked for this chapter to be removed, so it is not served."""

    def __init__(self, provider: str, chapter_id: str, reason: str):
        super().__init__(f"{provider} may not serve chapter {chapter_id}: {reason}")
        self.provider = provider
        self.chapter_id = chapter_id
        self.reason = reason


@dataclass(frozen=True)
class ProviderChapter:
    provider: str
    provider_id: str
    # A float, because chapter numbers are not always whole (12.5 exists). None when the source
    # gives no number at all, which is different from 0 and must not be shown as "0".
    number: float | None
    title: str | None
    language: str
    published_at: str | None
    number_label: str | None = None
    # The title this chapter belongs to, when the source says: a whole-title removal matches on it.
    title_id: str | None = None
    pages: int | None = None
    scanlation_group: str | None = None
    scanlation_group_id: str | None = None
    source_url: str | None = None
    external_url: str | None = None
    # False when the chapter cannot be read here: hosted on the publisher's own site, or the
    # source marks it unavailable. The app must not offer to read it.
    readable: bool = True


@dataclass(frozen=True)
class ProviderChapterPage:
    """One page of a chapter list, plus what the source says the full list holds."""

    items: tuple[ProviderChapter, ...]
    total: int | None
    limit: int
    offset: int

    @property
    def has_more(self) -> bool:
        if self.total is None:
            return False
        return self.offset + len(self.items) < self.total


@dataclass(frozen=True)
class ProviderPages:
    """Page URLs for one chapter. The bytes stay on the provider's own host, never ours."""

    provider: str
    chapter_id: str
    quality: str
    base_url: str
    page_urls: tuple[str, ...]
    issued_at: str
    expires_in_seconds: int


@dataclass(frozen=True)
class ProviderTitle:
    provider: str
    provider_id: str
    title: str
    description: str = ""
    alt_titles: tuple[str, ...] = ()
    authors: tuple[str, ...] = ()
    genres: tuple[str, ...] = ()
    kind: str = "Unknown"
    status: str = "Unknown"
    year: int | None = None
    rating: float | None = None
    rating_count: int | None = None
    chapter_count: int | None = None
    cover_url: str | None = None
    source_url: str = ""
    attribution: str = ""
    language: str = "en"
    updated_at: str | None = None
    extra: dict = field(default_factory=dict)


class RateLimiter:
    """Token bucket. Defaults sit just under the provider's documented allowance.

    MangaDex documents ~5 requests/second per IP; the adapter asks for 4 so a burst of users does
    not push the shared outbound IP over the line.
    """

    def __init__(self, rate_per_second: float, burst: int = 1, clock=time.monotonic, sleep=time.sleep):
        self.rate = rate_per_second
        self.burst = max(1, burst)
        self._clock = clock
        self._sleep = sleep
        self._tokens = float(self.burst)
        self._last = self._clock()
        self._lock = threading.Lock()
        self.waits = 0

    def acquire(self) -> None:
        with self._lock:
            now = self._clock()
            self._tokens = min(self.burst, self._tokens + (now - self._last) * self.rate)
            self._last = now
            if self._tokens < 1.0:
                wait = (1.0 - self._tokens) / self.rate
                self.waits += 1
                self._sleep(wait)
                self._tokens = 0.0
                self._last = self._clock()
            else:
                self._tokens -= 1.0


class Provider(ABC):
    id: str
    name: str
    attribution: str
    terms_url: str
    reviewed_on: str
    # What the audit decided. `enabled` is set from this by the registry and from nothing else.
    audited_enabled: bool = False
    disabled_reason: str | None = None
    # Filled by the registry.
    enabled: bool = False
    compliance: dict = {}

    def status(self) -> dict:
        return {
            "id": self.id,
            "name": self.name,
            "enabled": self.enabled,
            "attribution": self.attribution,
            "terms_url": self.terms_url,
            "reviewed_on": self.reviewed_on,
            "disabled_reason": self.disabled_reason,
        }

    # Filled by the registry from the compliance record: capability -> effective record.
    capabilities: dict = {}

    def _require_enabled(self) -> None:
        if not self.enabled:
            raise ProviderDisabled(self.id, self.disabled_reason or "not reviewed")

    def capability(self, name: str) -> str:
        return (self.capabilities.get(name) or {}).get("status", "disabled")

    def capability_reason(self, name: str) -> str:
        record = self.capabilities.get(name) or {}
        return record.get("reason") or "no capability record"

    def require_capability(self, name: str) -> None:
        """The gate every capability-bearing method calls before it touches the provider."""
        self._require_enabled()
        if self.capability(name) != "approved":
            raise ProviderCapabilityDenied(self.id, name, self.capability_reason(name))

    @abstractmethod
    def search(self, query: str, *, limit: int = 20, offset: int = 0, kind: str | None = None) -> list[ProviderTitle]:
        ...

    @abstractmethod
    def get(self, provider_id: str) -> ProviderTitle | None:
        ...

    def chapters(self, provider_id: str, *, language: str = "en", limit: int = 100,
                 offset: int = 0) -> list[ProviderChapter]:
        """Chapter metadata. Adapters that cannot do this honestly raise or return an empty list."""
        return []

    def pages(self, chapter_id: str, *, quality: str = "data-saver") -> ProviderPages:
        """Page URLs for a chapter. Only for providers with native_reading approved."""
        raise ProviderCapabilityDenied(self.id, "native_reading", "no page source in this adapter")
