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


@dataclass(frozen=True)
class ProviderChapter:
    provider: str
    provider_id: str
    number: int
    title: str | None
    language: str
    published_at: str | None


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

    def _require_enabled(self) -> None:
        if not self.enabled:
            raise ProviderDisabled(self.id, self.disabled_reason or "not reviewed")

    @abstractmethod
    def search(self, query: str, *, limit: int = 20, offset: int = 0, kind: str | None = None) -> list[ProviderTitle]:
        ...

    @abstractmethod
    def get(self, provider_id: str) -> ProviderTitle | None:
        ...

    def chapters(self, provider_id: str) -> list[ProviderChapter]:
        """Chapter metadata only. Adapters that cannot do this honestly return an empty list."""
        return []
