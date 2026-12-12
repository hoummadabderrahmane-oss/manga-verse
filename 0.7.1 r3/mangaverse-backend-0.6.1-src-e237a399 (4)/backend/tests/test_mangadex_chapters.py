"""MangaDex chapter discovery and page retrieval, against captured real responses.

Two kinds of fixture appear here and they are kept apart on purpose:

* `mangadex_chapter_feed.json` and `mangadex_at_home.json` are captured real responses (see
  tests/fixtures/providers/CAPTURE_MANIFEST.tsv). The at-home one carries a base URL that MangaDex
  guarantees for 15 minutes only, so it is a shape-and-mapping fixture, never a live address.
* anything built inline in a test is synthetic and labelled as such in the test name or comment.

Nothing in this file touches the network: the adapter runs against httpx.MockTransport.
"""
import json
import pathlib

import httpx
import pytest

from app import compliance

from app.catalog.router import set_service_for_tests
from app.catalog.schemas import ChapterListResponse, PagesResponse
from app.catalog.service import CatalogCache, CatalogService
from app.providers.base import (Provider, ProviderChapter, ProviderChapterPage, ProviderPages,
                                ProviderUnavailable)
from app.providers.mangadex import MangaDexProvider
from app.providers.registry import ProviderRegistry, apply_compliance_gate
from tests.conftest import auth_headers, register

FIXTURES = pathlib.Path(__file__).parent / "fixtures" / "providers"
TITLE_ID = "dc07afaa-643a-4bf4-a9d0-b21ecc101736"
CHAPTER_ID = "5a9d1282-9b6b-4853-b18e-396d54f0fc52"


def load(name):
    return json.loads((FIXTURES / name).read_text(encoding="utf-8"))


def client_for(payload, status=200, calls=None):
    def handler(request):
        if calls is not None:
            calls.append(request)
        return httpx.Response(status, json=payload)
    return httpx.Client(transport=httpx.MockTransport(handler), base_url="https://api.mangadex.org")


def provider_with(payload, calls=None):
    # The real gate, from the real compliance record: MangaDex is approved for chapter discovery.
    return apply_compliance_gate(MangaDexProvider(client=client_for(payload, calls=calls)))


def provider_with_pages(payload, calls=None, monkeypatch=None):
    """
    Page retrieval is approved but held closed until removal enforcement is in place, so these
    mapping tests open the switch for themselves and nothing else. The closed state has its own test
    in tests/test_capability_gate.py.
    """
    assert monkeypatch is not None
    monkeypatch.setattr(compliance, "REMOVAL_ENFORCEMENT_READY", True)
    return provider_with(payload, calls=calls)


# --- chapter discovery, captured feed -----------------------------------------------------------

def test_captured_feed_maps_to_chapters():
    page = provider_with(load("mangadex_chapter_feed.json")).chapters(TITLE_ID)
    chapters = page.items
    assert len(chapters) == 14
    assert page.total == 14
    assert page.has_more is False
    first = chapters[0]
    assert first.provider == "mangadex"
    assert first.provider_id == CHAPTER_ID
    assert first.number == 1.0
    assert first.number_label == "1"
    assert first.pages == 17
    assert first.language == "en"
    assert first.published_at == "2023-10-31T16:26:57+00:00"
    assert first.readable is True
    assert first.external_url is None


def test_captured_feed_carries_the_scanlation_group_name():
    chapters = provider_with(load("mangadex_chapter_feed.json")).chapters(TITLE_ID).items
    assert chapters[0].scanlation_group == "Princess Alliance"
    assert chapters[0].scanlation_group_id
    assert all(chapter.scanlation_group for chapter in chapters), "every captured chapter names its group"


def test_captured_feed_chapter_links_point_at_mangadex():
    chapters = provider_with(load("mangadex_chapter_feed.json")).chapters(TITLE_ID).items
    assert all(c.source_url == f"https://mangadex.org/chapter/{c.provider_id}" for c in chapters)


def test_feed_request_asks_for_english_in_order_with_groups():
    calls = []
    provider_with(load("mangadex_chapter_feed.json"), calls=calls).chapters(TITLE_ID, language="en", limit=20)
    url = str(calls[0].url)
    assert f"/manga/{TITLE_ID}/feed" in url
    assert "includes%5B%5D=scanlation_group" in url
    assert "translatedLanguage%5B%5D=en" in url
    assert "order%5Bchapter%5D=asc" in url
    assert "limit=20" in url


def test_feed_paging_offset_is_passed_through():
    calls = []
    provider_with(load("mangadex_chapter_feed.json"), calls=calls).chapters(TITLE_ID, offset=14)
    assert "offset=14" in str(calls[0].url)


# --- chapter discovery, synthetic edge cases ----------------------------------------------------

def synthetic_feed(*chapters):
    return {"result": "ok", "response": "collection", "data": [
        {"id": f"synthetic-{index}", "type": "chapter",
         "attributes": {"chapter": number, "title": None, "translatedLanguage": "en",
                        "publishAt": "2026-12-01T00:00:00+00:00", "pages": 10, **extra},
         "relationships": [] if not group else [
             {"id": "group-1", "type": "scanlation_group", "attributes": {"name": group}}]}
        for index, (number, extra, group) in enumerate(chapters)
    ]}


def test_synthetic_decimal_chapter_number_is_not_rounded():
    feed = synthetic_feed(("12.5", {}, None))
    chapter = provider_with(feed).chapters(TITLE_ID).items[0]
    assert chapter.number == 12.5
    assert chapter.number_label == "12.5"


def test_synthetic_chapter_without_a_number_is_null_not_zero():
    feed = synthetic_feed((None, {}, None))
    chapter = provider_with(feed).chapters(TITLE_ID).items[0]
    assert chapter.number is None
    assert chapter.number_label is None


def test_synthetic_chapter_with_no_group_reports_unknown_not_blank():
    feed = synthetic_feed(("1", {}, None))
    chapter = provider_with(feed).chapters(TITLE_ID).items[0]
    assert chapter.scanlation_group is None
    assert chapter.scanlation_group_id is None


def test_synthetic_group_named_unknown_is_treated_as_not_stated():
    # MangaDex does carry groups that call themselves "Unknown"; that is not attribution, so it is
    # reported the same way as a chapter with no group at all, and the app says "not stated".
    for name in ("Unknown", "unknown", "  ", "N/A"):
        chapter = provider_with(synthetic_feed(("1", {}, name))).chapters(TITLE_ID).items[0]
        assert chapter.scanlation_group is None, name


def test_synthetic_external_chapter_is_not_readable_here():
    feed = synthetic_feed(("7", {"externalUrl": "https://publisher.invalid/chapter/7"}, "Group"))
    chapter = provider_with(feed).chapters(TITLE_ID).items[0]
    assert chapter.readable is False
    assert chapter.external_url == "https://publisher.invalid/chapter/7"


def test_synthetic_unavailable_chapter_is_not_readable_here():
    feed = synthetic_feed(("8", {"isUnavailable": True}, "Group"))
    assert provider_with(feed).chapters(TITLE_ID).items[0].readable is False


# --- page retrieval, captured at-home response --------------------------------------------------

def test_captured_at_home_maps_to_page_urls(monkeypatch):
    pages = provider_with_pages(load("mangadex_at_home.json"), monkeypatch=monkeypatch).pages(CHAPTER_ID)
    assert pages.provider == "mangadex"
    assert pages.chapter_id == CHAPTER_ID
    assert pages.quality == "data-saver"
    assert len(pages.page_urls) == 17
    assert pages.expires_in_seconds == 900
    assert pages.base_url == "https://cmdxd98sb0x3yprd.mangadex.network"
    assert pages.page_urls[0].startswith(
        "https://cmdxd98sb0x3yprd.mangadex.network/data-saver/ff2aa2e54772009032870588f587c9a5/")


def test_captured_at_home_data_quality_uses_the_data_folder(monkeypatch):
    pages = provider_with_pages(load("mangadex_at_home.json"), monkeypatch=monkeypatch).pages(
        CHAPTER_ID, quality="data")
    assert pages.quality == "data"
    assert pages.page_urls[0].startswith(
        "https://cmdxd98sb0x3yprd.mangadex.network/data/ff2aa2e54772009032870588f587c9a5/")


def test_page_urls_stay_on_the_host_mangadex_returned(monkeypatch):
    payload = load("mangadex_at_home.json")
    pages = provider_with_pages(payload, monkeypatch=monkeypatch).pages(CHAPTER_ID)
    host = payload["baseUrl"].split("//", 1)[1]
    assert all(url.startswith(payload["baseUrl"]) for url in pages.page_urls)
    assert not any("uploads.mangadex.org" in url for url in pages.page_urls), (
        "page images never come from uploads.mangadex.org")


def test_no_authorization_header_is_sent_to_the_page_host(monkeypatch):
    calls = []
    provider_with_pages(load("mangadex_at_home.json"), calls=calls, monkeypatch=monkeypatch).pages(CHAPTER_ID)
    # Only the api.mangadex.org call happens here; the page host is fetched by the app, not us.
    assert len(calls) == 1
    assert calls[0].url.host == "api.mangadex.org"
    assert "authorization" not in {key.lower() for key in calls[0].headers.keys()}


# --- API contract, with a fake provider that carries the real approvals -------------------------

class ChapterStubProvider(Provider):
    """A fake MangaDex-shaped provider so the API contract is tested without the network."""

    def __init__(self, capabilities, chapters=(), pages=None):
        self.id = "mangadex"
        self.name = "MangaDex"
        self.attribution = "Metadata from MangaDex"
        self.terms_url = "https://api.mangadex.org/docs/"
        self.reviewed_on = "2026-12-10"
        self.audited_enabled = True
        self.disabled_reason = None
        self.capabilities = capabilities
        self._chapters = list(chapters)
        self._pages = pages

    def search(self, query, *, limit=20, offset=0, kind=None):
        return []

    def get(self, provider_id):
        return None

    def chapters(self, provider_id, *, language="en", limit=100, offset=0):
        self.require_capability("chapter_discovery")
        items = self._chapters[offset:offset + limit]
        return ProviderChapterPage(items=tuple(items), total=len(self._chapters), limit=limit, offset=offset)

    def pages(self, chapter_id, *, quality="data-saver"):
        self.require_capability("native_reading")
        return self._pages


APPROVED = {
    "chapter_discovery": {"status": "approved", "approved_by": "user", "approved_on": "2026-12-11",
                          "conditions": ["credit MangaDex",
                                         "credit the scanlation group for every chapter"]},
    "native_reading": {"status": "approved", "approved_by": "user", "approved_on": "2026-12-11",
                       "conditions": ["The cache must be bounded."]},
}
DENIED = {
    "chapter_discovery": {"status": "disabled", "reason": "not approved"},
    "native_reading": {"status": "disabled", "reason": "not approved"},
}


def service_with(provider):
    # The registry gates every provider from the compliance record, which would hand this fake the
    # real approvals; keep what the test declared instead, so a denial stays a denial.
    declared = dict(provider.capabilities)
    registry = ProviderRegistry([provider])
    gated = registry.get("mangadex")
    gated.enabled = True
    gated.capabilities = declared
    return CatalogService(registry=registry, cache=CatalogCache(ttl=5), timeout=2.0)


def chapter(number=1.0, label="1", readable=True, group="Princess Alliance"):
    return ProviderChapter(provider="mangadex", provider_id=CHAPTER_ID, number=number,
                           number_label=label, title=None, language="en",
                           published_at="2023-10-31T16:26:57+00:00", pages=17,
                           scanlation_group=group, scanlation_group_id="group-1",
                           source_url=f"https://mangadex.org/chapter/{CHAPTER_ID}",
                           readable=readable)


def test_chapters_endpoint_returns_group_attribution_and_conditions(client):
    set_service_for_tests(service_with(ChapterStubProvider(APPROVED, chapters=[chapter()])))
    try:
        headers = auth_headers(register(client, "chapters1@example.com")["tokens"])
        response = client.get(f"/v1/catalog/titles/mangadex/{TITLE_ID}/chapters", headers=headers)
        assert response.status_code == 200, response.text
        body = response.json()
        assert body["provider"] == "mangadex"
        assert body["attribution"] == "Metadata from MangaDex"
        assert body["terms_url"]
        assert body["items"][0]["scanlation_group"] == "Princess Alliance"
        assert body["items"][0]["number"] == 1.0
        assert body["items"][0]["readable"] is True
        assert body["items"][0]["source_url"].startswith("https://mangadex.org/chapter/")
        assert body["conditions"], "the page-cache conditions travel with chapter data"
    finally:
        set_service_for_tests(None)


def test_chapters_endpoint_pages_through_a_long_list(client):
    many = [chapter(number=float(n), label=str(n)) for n in range(1, 11)]
    set_service_for_tests(service_with(ChapterStubProvider(APPROVED, chapters=many)))
    try:
        headers = auth_headers(register(client, "chapters4@example.com")["tokens"])
        first = client.get(f"/v1/catalog/titles/mangadex/{TITLE_ID}/chapters",
                           params={"limit": 4, "offset": 0}, headers=headers).json()
        assert [i["number_label"] for i in first["items"]] == ["1", "2", "3", "4"]
        assert first["total"] == 10 and first["has_more"] is True and first["offset"] == 0
        last = client.get(f"/v1/catalog/titles/mangadex/{TITLE_ID}/chapters",
                          params={"limit": 4, "offset": 8}, headers=headers).json()
        assert [i["number_label"] for i in last["items"]] == ["9", "10"]
        assert last["has_more"] is False
    finally:
        set_service_for_tests(None)


def test_chapters_endpoint_reports_an_unreadable_chapter_as_such(client):
    set_service_for_tests(service_with(ChapterStubProvider(APPROVED, chapters=[chapter(readable=False)])))
    try:
        headers = auth_headers(register(client, "chapters2@example.com")["tokens"])
        body = client.get(f"/v1/catalog/titles/mangadex/{TITLE_ID}/chapters", headers=headers).json()
        assert body["items"][0]["readable"] is False
    finally:
        set_service_for_tests(None)


def test_chapters_endpoint_denies_a_provider_without_the_capability(client):
    set_service_for_tests(service_with(ChapterStubProvider(DENIED, chapters=[chapter()])))
    try:
        headers = auth_headers(register(client, "chapters3@example.com")["tokens"])
        response = client.get(f"/v1/catalog/titles/mangadex/{TITLE_ID}/chapters", headers=headers)
        assert response.status_code == 403, response.text
        # The API wraps every HTTP error as {"error": {"code": ..., "message": ...}}.
        message = response.json()["error"]["message"]
        assert message["error"] == "capability_not_approved"
        assert message["capability"] == "chapter_discovery"
        assert message["provider"] == "mangadex"
        assert message["reason"]
    finally:
        set_service_for_tests(None)


def test_pages_endpoint_returns_urls_quality_and_expiry(client):
    pages = ProviderPages(provider="mangadex", chapter_id=CHAPTER_ID, quality="data-saver",
                          base_url="https://cmdxd98sb0x3yprd.mangadex.network",
                          page_urls=("https://cmdxd98sb0x3yprd.mangadex.network/data-saver/hash/1.png",),
                          issued_at="2026-12-11T00:20:00Z", expires_in_seconds=900)
    set_service_for_tests(service_with(ChapterStubProvider(APPROVED, pages=pages)))
    try:
        headers = auth_headers(register(client, "pages1@example.com")["tokens"])
        response = client.get(f"/v1/catalog/chapters/mangadex/{CHAPTER_ID}/pages", headers=headers)
        assert response.status_code == 200, response.text
        body = response.json()
        assert body["pages"] == list(pages.page_urls)
        assert body["expires_in_seconds"] == 900
        assert body["quality"] == "data-saver"
        assert body["attribution"] == "Metadata from MangaDex"
    finally:
        set_service_for_tests(None)


def test_pages_endpoint_denies_when_native_reading_is_not_approved(client):
    set_service_for_tests(service_with(ChapterStubProvider(DENIED)))
    try:
        headers = auth_headers(register(client, "pages2@example.com")["tokens"])
        response = client.get(f"/v1/catalog/chapters/mangadex/{CHAPTER_ID}/pages", headers=headers)
        assert response.status_code == 403, response.text
        assert response.json()["error"]["message"]["capability"] == "native_reading"
    finally:
        set_service_for_tests(None)


def test_pages_endpoint_says_so_when_a_chapter_has_no_page_images(client):
    empty = ProviderPages(provider="mangadex", chapter_id=CHAPTER_ID, quality="data-saver",
                          base_url="", page_urls=(), issued_at="2026-12-11T00:20:00Z",
                          expires_in_seconds=900)
    set_service_for_tests(service_with(ChapterStubProvider(APPROVED, pages=empty)))
    try:
        headers = auth_headers(register(client, "pages3@example.com")["tokens"])
        response = client.get(f"/v1/catalog/chapters/mangadex/{CHAPTER_ID}/pages", headers=headers)
        assert response.status_code == 503, response.text
        assert "no page images" in response.json()["error"]["message"]
    finally:
        set_service_for_tests(None)


def test_chapters_require_a_signed_in_user(client):
    set_service_for_tests(service_with(ChapterStubProvider(APPROVED, chapters=[chapter()])))
    try:
        assert client.get(f"/v1/catalog/titles/mangadex/{TITLE_ID}/chapters").status_code == 401
    finally:
        set_service_for_tests(None)
