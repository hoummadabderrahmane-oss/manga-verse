"""Provider adapter tests, run against responses captured from the live APIs on 2026-12-10.

Every test in this file is a FIXTURE test: it replays a stored response (tests/fixtures/providers,
with CAPTURE_MANIFEST.tsv recording URL, UTC time and HTTP status) through the adapter with an httpx
MockTransport. No test in this file makes a network call. The one exception to "captured" is Jikan,
whose fixture is hand-written because api.jikan.moe never answered from this machine; its test says
so in its name.
"""
import json
import pathlib

import httpx
import pytest

from app.catalog.normalization import KINDS, STATUSES
from app.providers.anilist import AniListProvider
from app.providers.base import ProviderDisabled, ProviderRateLimited, ProviderUnavailable, RateLimiter
from app.providers.jikan import JikanProvider
from app.providers.kitsu import KitsuProvider
from app.providers.mangadex import MangaDexProvider
from app.providers.mangaupdates import MangaUpdatesProvider
from app.providers.registry import build_registry
from app.providers.shikimori import ShikimoriProvider

FIXTURES = pathlib.Path(__file__).parent / "fixtures" / "providers"


def load(name):
    return json.loads((FIXTURES / name).read_text(encoding="utf-8"))


def client_for(base_url, payload, status=200, headers=None, calls=None):
    def handler(request):
        if calls is not None:
            calls.append(request)
        return httpx.Response(status, json=payload, headers=headers or {})
    return httpx.Client(transport=httpx.MockTransport(handler), base_url=base_url)


# --- MangaDex -----------------------------------------------------------------------------------

def test_mangadex_search_maps_captured_response():
    provider = MangaDexProvider(client=client_for("https://api.mangadex.org", load("mangadex_manga_list.json")))
    titles = provider.search("crown", limit=3)
    assert titles, "captured MangaDex response should map to at least one title"
    first = titles[0]
    assert first.provider == "mangadex"
    assert first.title
    assert first.source_url.startswith("https://mangadex.org/title/")
    assert first.attribution == "Metadata from MangaDex"
    assert first.kind in KINDS and first.status in STATUSES


def test_mangadex_cover_url_points_at_mangadex_cdn_not_a_copy():
    provider = MangaDexProvider(client=client_for("https://api.mangadex.org", load("mangadex_manga_list.json")))
    covers = [t.cover_url for t in provider.search("crown", limit=5) if t.cover_url]
    assert covers, "at least one captured record carries cover art"
    assert all(url.startswith("https://uploads.mangadex.org/covers/") for url in covers)


def test_mangadex_detail_maps_captured_response():
    provider = MangaDexProvider(client=client_for("https://api.mangadex.org", load("mangadex_manga_detail.json")))
    detail = provider.get("dc07afaa-1b6b-4f2a-9d1c-2f5c0d9a1e77")
    assert detail is not None
    assert detail.title and detail.provider_id


def test_mangadex_sends_paging_and_safe_content_filter():
    calls = []
    provider = MangaDexProvider(client=client_for("https://api.mangadex.org", load("mangadex_manga_list.json"), calls=calls))
    provider.search("crown", limit=7, offset=14)
    params = calls[0].url.params
    assert params["limit"] == "7" and params["offset"] == "14"
    assert params["contentRating[]"] == "safe"
    assert calls[0].headers["User-Agent"].startswith("MangaVerse/")


def test_mangadex_429_becomes_rate_limited_with_retry_after():
    provider = MangaDexProvider(client=client_for(
        "https://api.mangadex.org", {}, status=429, headers={"X-RateLimit-Retry-After": "12"}))
    with pytest.raises(ProviderRateLimited) as error:
        provider.search("crown")
    assert error.value.retry_after == 12


def test_mangadex_server_error_becomes_unavailable():
    provider = MangaDexProvider(client=client_for("https://api.mangadex.org", {}, status=500))
    with pytest.raises(ProviderUnavailable):
        provider.search("crown")


# --- MangaUpdates -------------------------------------------------------------------------------

def test_mangaupdates_search_maps_captured_response_and_drops_novels():
    provider = MangaUpdatesProvider(client=client_for("https://api.mangaupdates.com/v1", load("mangaupdates_search.json")))
    titles = provider.search("crown", limit=25)
    assert titles
    assert all(t.provider == "mangaupdates" for t in titles)
    assert all(t.extra.get("type", "").casefold() != "novel" for t in titles)
    assert all(t.attribution == "Metadata from MangaUpdates" for t in titles)


def test_mangaupdates_never_returns_a_cover_url():
    provider = MangaUpdatesProvider(client=client_for("https://api.mangaupdates.com/v1", load("mangaupdates_search.json")))
    assert all(t.cover_url is None for t in provider.search("crown", limit=25))


def test_mangaupdates_detail_maps_captured_response():
    provider = MangaUpdatesProvider(client=client_for("https://api.mangaupdates.com/v1", load("mangaupdates_series_detail.json")))
    detail = provider.get("38054903440")
    assert detail is not None
    assert detail.provider_id == "38054903440"
    assert detail.source_url.startswith("https://www.mangaupdates.com/series/")
    assert detail.cover_url is None


def test_mangaupdates_paging_is_page_and_perpage():
    calls = []
    provider = MangaUpdatesProvider(client=client_for("https://api.mangaupdates.com/v1", load("mangaupdates_search.json"), calls=calls))
    provider.search("crown", limit=10, offset=20)
    body = json.loads(calls[0].content.decode())
    assert body["page"] == 3 and body["perpage"] == 10


# --- Kitsu --------------------------------------------------------------------------------------

def test_kitsu_maps_captured_response_and_scales_ratings():
    provider = KitsuProvider(client=client_for("https://kitsu.io/api/edge", load("kitsu_manga_list.json")))
    provider.enabled = True  # adapter test: the compliance gate is covered separately
    titles = provider.search("crown", limit=3)
    assert titles
    assert all(t.rating is None or 0 < t.rating <= 10 for t in titles)
    assert all(t.source_url.startswith("https://kitsu.app/manga/") for t in titles)
    assert all(t.status in STATUSES for t in titles)


def test_kitsu_detail_maps_captured_response():
    provider = KitsuProvider(client=client_for("https://kitsu.io/api/edge", load("kitsu_manga_detail.json")))
    provider.enabled = True
    detail = provider.get("1")
    assert detail is not None
    assert detail.kind in KINDS
    assert detail.cover_url is None or detail.cover_url.startswith("https://media.kitsu.")


def test_kitsu_is_disabled_by_default_and_cannot_be_forced_on():
    provider = KitsuProvider(client=client_for("https://kitsu.io/api/edge", load("kitsu_manga_list.json")))
    with pytest.raises(ProviderDisabled):
        provider.search("crown")
    kitsu = build_registry().get("kitsu")
    assert kitsu.enabled is False


# --- Jikan (hand-written fixture) ----------------------------------------------------------------

def test_jikan_handwritten_fixture_mapping():
    provider = JikanProvider(client=client_for("https://api.jikan.moe/v4", load("jikan_manga_search.handwritten.json")))
    provider.enabled = True
    titles = provider.search("ashfall", limit=5)
    assert len(titles) == 1
    item = titles[0]
    assert item.title == "Lantern of Ashfall"
    assert item.kind == "Manhwa"
    assert item.status == "Ongoing"
    assert item.year == 2021
    assert item.rating == 7.81
    assert item.chapter_count == 84
    assert item.authors == ("Ito Renji",)
    assert "Hai no Chouchin" in item.alt_titles


# --- Shikimori -----------------------------------------------------------------------------------

def test_shikimori_maps_captured_response_and_absolutises_images():
    provider = ShikimoriProvider(client=client_for("https://shikimori.one", load("shikimori_manga_list.json")))
    provider.enabled = True
    titles = provider.search("crown", limit=5)
    assert titles
    for item in titles:
        assert item.cover_url is None or item.cover_url.startswith("https://shikimori.one/")
        assert item.source_url.startswith("https://shikimori.one/")


def test_shikimori_detail_maps_captured_response():
    provider = ShikimoriProvider(client=client_for("https://shikimori.one", load("shikimori_manga_detail.json")))
    provider.enabled = True
    detail = provider.get("1")
    assert detail is not None
    assert detail.kind in KINDS


# --- AniList -------------------------------------------------------------------------------------

def test_anilist_maps_captured_response_and_scales_scores():
    provider = AniListProvider(client=client_for("https://graphql.anilist.co", load("anilist_search.json")))
    provider.enabled = True
    titles = provider.search("crown", limit=5)
    assert titles
    for item in titles:
        assert item.rating is None or 0 < item.rating <= 10
        assert item.source_url.startswith("https://anilist.co/manga/")
        assert item.kind in KINDS


def test_anilist_sends_a_graphql_query_with_paging():
    calls = []
    provider = AniListProvider(client=client_for("https://graphql.anilist.co", load("anilist_search.json"), calls=calls))
    provider.enabled = True
    provider.search("crown", limit=10, offset=20)
    body = json.loads(calls[0].content.decode())
    assert "Page(page:" in body["query"]
    assert body["variables"] == {"search": "crown", "page": 3, "perPage": 10}


def test_anilist_graphql_errors_become_unavailable():
    payload = {"data": None, "errors": [{"message": "Too many requests"}]}
    provider = AniListProvider(client=client_for("https://graphql.anilist.co", payload, status=400))
    provider.enabled = True
    with pytest.raises(ProviderUnavailable):
        provider.search("crown")


# --- shared behaviour ----------------------------------------------------------------------------

def test_every_adapter_reports_attribution_and_a_terms_url():
    for provider in build_registry().all():
        assert provider.attribution
        assert provider.terms_url.startswith("https://")
        assert provider.reviewed_on == "2026-12-10"


def test_default_registry_enables_only_the_audited_providers():
    registry = build_registry()
    assert [p.id for p in registry.enabled()] == ["mangadex", "mangaupdates"]
    statuses = {s["id"]: s for s in registry.statuses()}
    assert statuses["kitsu"]["disabled_reason"]
    assert statuses["anilist"]["disabled_reason"]
    assert statuses["mangadex"]["disabled_reason"] is None


def test_no_configuration_or_environment_can_enable_a_disabled_provider(monkeypatch):
    """The user's requirement: activation follows the compliance record and nothing else."""
    from app.compliance import enabled_ids
    from app.config import get_settings

    monkeypatch.setenv("MANGAVERSE_PROVIDER_OVERRIDES", "kitsu,jikan,shikimori,anilist,mangadex")
    monkeypatch.setenv("MANGAVERSE_PROVIDERS_ENABLE", "kitsu,jikan,shikimori,anilist")
    get_settings.cache_clear()
    try:
        settings = get_settings()
        assert not hasattr(settings, "provider_overrides")
        assert not hasattr(settings, "providers_enable")
        registry = build_registry()
        assert {p.id for p in registry.enabled()} == enabled_ids() == {"mangadex", "mangaupdates"}
        for provider_id in ("kitsu", "jikan", "shikimori", "anilist"):
            assert registry.get(provider_id).enabled is False
            assert registry.get(provider_id).disabled_reason
    finally:
        get_settings.cache_clear()


def test_registry_enabled_set_always_equals_the_compliance_record():
    from app.compliance import enabled_ids

    registry = build_registry()
    assert {p.id for p in registry.enabled()} == enabled_ids()
    for provider in registry.all():
        assert provider.enabled is bool(provider.compliance["audited_enabled"])


def test_rate_limiter_waits_instead_of_exceeding_the_allowance():
    now = [0.0]
    slept = []

    def clock():
        return now[0]

    def sleep(seconds):
        slept.append(seconds)
        now[0] += seconds

    limiter = RateLimiter(rate_per_second=1.0, burst=1, clock=clock, sleep=sleep)
    limiter.acquire()
    limiter.acquire()
    assert len(slept) == 1
    assert 0.9 <= slept[0] <= 1.1
