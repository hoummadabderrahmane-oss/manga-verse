"""Catalogue API tests: the endpoints the Android app calls.

These run through FastAPI with a real PostgreSQL database and a fake catalogue service, so they check
the contract (auth, filters, error shapes) rather than any provider.
"""
from app.catalog.service import CatalogCache, CatalogService
from app.catalog.router import set_service_for_tests
from app.providers.base import Provider, ProviderTitle
from app.providers.registry import ProviderRegistry
from tests.conftest import auth_headers, register


class StubProvider(Provider):
    def __init__(self, pid, records):
        self.id = pid
        self.name = pid.title()
        self.attribution = f"Metadata from {pid}"
        self.terms_url = "https://example.invalid/terms"
        self.reviewed_on = "2026-12-10"
        self.audited_enabled = True
        self._records = records

    def search(self, query, *, limit=20, offset=0, kind=None):
        return self._records[offset:offset + limit]

    def get(self, provider_id):
        return next((r for r in self._records if r.provider_id == provider_id), None)


def stub_service():
    records = [
        ProviderTitle(provider="mangadex", provider_id="m1", title="Ashfall Lantern", kind="Manhwa",
                      genres=("Romance",), year=2021, rating=8.1, attribution="Metadata from MangaDex",
                      source_url="https://mangadex.org/title/m1", cover_url="https://uploads.mangadex.org/covers/m1/1.jpg"),
        ProviderTitle(provider="mangadex", provider_id="m2", title="Quiet Harbour", kind="Manga",
                      genres=("Drama",), year=2019, attribution="Metadata from MangaDex",
                      source_url="https://mangadex.org/title/m2"),
    ]
    registry = ProviderRegistry([StubProvider("mangadex", records)])
    return CatalogService(registry=registry, cache=CatalogCache(ttl=60), timeout=2.0)


def test_search_returns_titles_with_attribution_and_source(client):
    set_service_for_tests(stub_service())
    try:
        headers = auth_headers(register(client, "catalog1@example.com")["tokens"])
        response = client.get("/v1/catalog/search", params={"q": "ashfall"}, headers=headers)
        assert response.status_code == 200, response.text
        body = response.json()
        assert body["items"][0]["title"] == "Ashfall Lantern"
        assert body["items"][0]["attribution"] == "Metadata from MangaDex"
        assert body["items"][0]["sources"][0]["source_url"].startswith("https://mangadex.org/")
        assert body["sources"][0]["status"] == "ok"
        assert body["degraded"] is False
    finally:
        set_service_for_tests(None)


def test_kind_filter_limits_results(client):
    set_service_for_tests(stub_service())
    try:
        headers = auth_headers(register(client, "catalog2@example.com")["tokens"])
        body = client.get("/v1/catalog/search", params={"q": "", "kind": "Manhwa"}, headers=headers).json()
        assert [i["title"] for i in body["items"]] == ["Ashfall Lantern"]
        all_items = client.get("/v1/catalog/search", params={"q": "", "kind": "All"}, headers=headers).json()
        assert all_items["total"] == 2
    finally:
        set_service_for_tests(None)


def test_unknown_sort_and_kind_are_rejected_with_422(client):
    set_service_for_tests(stub_service())
    try:
        headers = auth_headers(register(client, "catalog3@example.com")["tokens"])
        assert client.get("/v1/catalog/search", params={"sort": "sideways"}, headers=headers).status_code == 422
        assert client.get("/v1/catalog/search", params={"kind": "LightNovel"}, headers=headers).status_code == 422
    finally:
        set_service_for_tests(None)


def test_catalog_requires_authentication(client):
    assert client.get("/v1/catalog/search", params={"q": "x"}).status_code == 401
    assert client.get("/v1/catalog/providers").status_code == 401


def test_providers_endpoint_reports_the_compliance_record(client):
    headers = auth_headers(register(client, "catalog4@example.com")["tokens"])
    body = client.get("/v1/catalog/providers", headers=headers).json()
    by_id = {p["id"]: p for p in body["providers"]}
    assert set(by_id) == {"mangadex", "mangaupdates", "kitsu", "jikan", "shikimori", "anilist"}
    assert by_id["mangadex"]["enabled"] is True and by_id["mangaupdates"]["enabled"] is True
    for provider_id in ("kitsu", "jikan", "shikimori", "anilist"):
        assert by_id[provider_id]["enabled"] is False
        assert by_id[provider_id]["disabled_reason"]
    assert body["reviewed_on"] == "2026-12-10"


def test_filters_endpoint_lists_the_app_vocabulary(client):
    headers = auth_headers(register(client, "catalog5@example.com")["tokens"])
    body = client.get("/v1/catalog/filters", headers=headers).json()
    assert body["kinds"][0] == "All"
    assert "Manhwa" in body["kinds"] and "Webtoon" in body["kinds"]
    assert body["sorts"][0] == "relevance"
    assert "Romance" in body["genres"]


def test_detail_returns_one_title_and_404s_for_unknown_source(client):
    set_service_for_tests(stub_service())
    try:
        headers = auth_headers(register(client, "catalog6@example.com")["tokens"])
        ok = client.get("/v1/catalog/titles/mangadex/m1", headers=headers)
        assert ok.status_code == 200
        assert ok.json()["title"] == "Ashfall Lantern"
        assert client.get("/v1/catalog/titles/kitsu/1", headers=headers).status_code == 404
        assert client.get("/v1/catalog/titles/mangadex/nope", headers=headers).status_code == 404
    finally:
        set_service_for_tests(None)
