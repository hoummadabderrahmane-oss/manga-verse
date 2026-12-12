"""Catalogue service tests: merging, degradation, caching, filters and paging.

These use fake in-process providers, so nothing here touches the network; the adapters themselves
are covered in tests/test_provider_adapters.py.
"""
import fakeredis
import redis

from app.catalog.service import CatalogCache, CatalogService
from app.providers.base import Provider, ProviderRateLimited, ProviderTitle, ProviderUnavailable
from app.providers.registry import ProviderRegistry


class FakeProvider(Provider):
    def __init__(self, pid, records, fail=None):
        self.id = pid
        self.name = pid.title()
        self.attribution = f"Metadata from {pid}"
        self.terms_url = "https://example.invalid/terms"
        self.reviewed_on = "2026-12-10"
        self.audited_enabled = True
        self.disabled_reason = None
        # The gate reads capabilities off the provider, so a fake declares what it is approved for.
        self.declared_capabilities = {
            "metadata_search": {"status": "approved"},
            "title_details": {"status": "approved"},
        }
        self._records = records
        self._fail = fail
        self.calls = 0

    def search(self, query, *, limit=20, offset=0, kind=None):
        self.calls += 1
        if self._fail:
            raise self._fail
        return list(self._records)[offset:offset + limit]

    def get(self, provider_id):
        return next((r for r in self._records if r.provider_id == provider_id), None)


def record(provider, pid, name, **kw):
    return ProviderTitle(provider=provider, provider_id=pid, title=name,
                         attribution=f"Metadata from {provider}", **kw)


def registry_with(*providers, enabled=("a", "b")):
    registry = ProviderRegistry(list(providers))
    for provider in registry.all():
        provider.enabled = provider.id in enabled
        # The real registry gates fakes against the compliance record, which knows nothing about
        # "a" and "b"; put back what each fake declared so these tests exercise merging, not the gate.
        provider.capabilities = dict(getattr(provider, "declared_capabilities", {}))
    return registry


def fresh_cache():
    """A cache per test, so one test's cached response never decides another test's outcome."""
    return CatalogCache(client=fakeredis.FakeRedis(decode_responses=True), ttl=60)


def service_with(*providers, enabled=("a", "b"), cache=None):
    return CatalogService(registry=registry_with(*providers, enabled=enabled),
                          cache=cache or fresh_cache(), timeout=2.0, page_size=20)


def test_results_from_two_providers_merge_into_one_card_with_both_sources():
    a = FakeProvider("a", [record("a", "1", "Ashfall Lantern", year=2021, cover_url="https://cdn/a.jpg")])
    b = FakeProvider("b", [record("b", "9", "Ashfall Lantern", year=2021)])
    result = service_with(a, b).search("ashfall")
    assert result.total == 1
    card = result.items[0]
    assert [s.provider for s in card.sources] == ["a", "b"]
    assert card.cover_url == "https://cdn/a.jpg"


def test_disabled_provider_is_reported_and_never_queried():
    a = FakeProvider("a", [record("a", "1", "Ashfall Lantern")])
    b = FakeProvider("b", [record("b", "9", "Ashfall Lantern")])
    result = service_with(a, b, enabled=("a",)).search("ashfall")
    statuses = {s.provider: s for s in result.sources}
    assert statuses["b"].status == "disabled"
    assert b.calls == 0
    assert statuses["a"].status == "ok" and statuses["a"].count == 1


def test_one_provider_failing_degrades_instead_of_failing_the_request():
    a = FakeProvider("a", [record("a", "1", "Ashfall Lantern")])
    b = FakeProvider("b", [], fail=ProviderUnavailable("b is down"))
    result = service_with(a, b).search("ashfall")
    statuses = {s.provider: s for s in result.sources}
    assert statuses["b"].status == "error" and "down" in statuses["b"].message
    assert result.degraded is True
    assert [i.title for i in result.items] == ["Ashfall Lantern"]


def test_rate_limited_provider_is_reported_as_rate_limited():
    a = FakeProvider("a", [], fail=ProviderRateLimited("a", 30))
    result = service_with(a, FakeProvider("b", []), enabled=("a",)).search("x")
    assert result.sources[0].status == "rate_limited"
    assert "30" in result.sources[0].message


def test_unexpected_exception_in_an_adapter_does_not_break_the_request():
    class Exploding(FakeProvider):
        def search(self, *a, **kw):
            raise ValueError("boom")

    result = service_with(Exploding("a", []), FakeProvider("b", [record("b", "1", "Ashfall Lantern")]),
                          enabled=("a", "b")).search("ashfall")
    assert [i.title for i in result.items] == ["Ashfall Lantern"]
    assert result.degraded is True


def test_second_identical_search_is_served_from_cache():
    a = FakeProvider("a", [record("a", "1", "Ashfall Lantern")])
    b = FakeProvider("b", [])
    service = service_with(a, b)
    first = service.search("ashfall")
    second = service.search("ashfall")
    assert a.calls == 1 and b.calls == 1
    assert first.cached is False and second.cached is True


def test_cache_falls_back_to_memory_when_redis_is_down():
    class BrokenRedis:
        def get(self, *a, **kw):
            raise redis.RedisError("down")

        def setex(self, *a, **kw):
            raise redis.RedisError("down")

    a = FakeProvider("a", [record("a", "1", "Ashfall Lantern")])
    service = service_with(a, FakeProvider("b", []), cache=CatalogCache(client=BrokenRedis(), ttl=60))
    assert service.search("ashfall").total == 1
    assert service.search("ashfall").cached is True
    assert a.calls == 1  # the in-process cache answered the second time


def test_filters_and_paging_run_after_deduplication():
    a = FakeProvider("a", [record("a", str(i), f"Title {i}", kind="Manhwa" if i % 2 else "Manga",
                                 genres=("Drama",), year=2000 + i) for i in range(10)])
    service = service_with(a, FakeProvider("b", []), enabled=("a",))
    page = service.search("title", kind="Manhwa", limit=2, offset=1)
    assert page.total == 5
    assert len(page.items) == 2
    assert all(item.kind == "Manhwa" for item in page.items)


def test_detail_merges_the_same_series_from_other_sources():
    a = FakeProvider("a", [record("a", "1", "Ashfall Lantern", year=2021)])
    b = FakeProvider("b", [record("b", "9", "Ashfall Lantern", year=2021)])
    detail = service_with(a, b).title("a", "1")
    assert detail is not None
    assert detail.id == "a:1"
    assert [s.provider for s in detail.sources] == ["a", "b"]


def test_detail_on_a_disabled_provider_returns_nothing():
    a = FakeProvider("a", [record("a", "1", "Ashfall Lantern")])
    b = FakeProvider("b", [record("b", "9", "Ashfall Lantern")])
    assert service_with(a, b, enabled=("a",)).title("b", "9") is None


def test_attribution_reaches_the_api_shape():
    a = FakeProvider("a", [record("a", "1", "Ashfall Lantern")])
    card = service_with(a, FakeProvider("b", [])).search("ashfall").items[0]
    assert "Metadata from a" in card.attribution
    assert card.sources[0].attribution == "Metadata from a"
