"""Removal-request enforcement.

A scanlation group's removal request is only real if the code stops serving that group's chapters.
These tests cover three layers:

* the table and the matching rules (chapter, group id, group name, whole title, revocation);
* the catalogue service, where a blocked chapter disappears from the list and a blocked chapter is
  refused before any page URL is fetched (the provider's pages() must never be called);
* the admin endpoint that records and revokes requests, and the API's 451 for a removed chapter.

They run against a real PostgreSQL database through the shared `client` fixture.
"""
import pytest

from app.catalog.router import set_service_for_tests
from app.catalog.service import CatalogCache, CatalogService
from app.compliance import removals as removal_module
from app.compliance.removals import DbRemovalGate, create_removal, revoke_removal
from app.providers.base import (ChapterRemoved, Provider, ProviderChapter, ProviderChapterPage,
                                ProviderPages)
from app.providers.registry import ProviderRegistry
from tests.conftest import auth_headers, register

TITLE_ID = "dc07afaa-643a-4bf4-a9d0-b21ecc101736"


def chapter(number, chapter_id=None, group="Princess Alliance", group_id="group-1"):
    chapter_id = chapter_id or f"ch-{number}"
    return ProviderChapter(
        provider="mangadex", provider_id=chapter_id, number=float(number), number_label=str(number),
        title=None, language="en", published_at="2023-10-31T16:26:57+00:00", pages=17,
        scanlation_group=group, scanlation_group_id=group_id,
        source_url=f"https://mangadex.org/chapter/{chapter_id}", readable=True)


class StubProvider(Provider):
    """A MangaDex-shaped provider that counts page fetches, so enforcement can be proved."""

    def __init__(self, chapters, page_calls=None):
        self.id = "mangadex"
        self.name = "MangaDex"
        self.attribution = "Metadata from MangaDex"
        self.terms_url = "https://api.mangadex.org/docs/"
        self.reviewed_on = "2026-12-11"
        self.audited_enabled = True
        self.disabled_reason = None
        self.capabilities = {
            "chapter_discovery": {"status": "approved"},
            "native_reading": {"status": "approved"},
        }
        self._chapters = list(chapters)
        self._page_calls = page_calls if page_calls is not None else []

    def search(self, query, *, limit=20, offset=0, kind=None):
        return []

    def get(self, provider_id):
        return None

    def chapters(self, provider_id, *, language="en", limit=100, offset=0):
        self.require_capability("chapter_discovery")
        items = self._chapters[offset:offset + limit]
        return ProviderChapterPage(items=tuple(items), total=len(self._chapters), limit=limit, offset=offset)

    def chapter(self, chapter_id):
        self.require_capability("chapter_discovery")
        return next(c for c in self._chapters if c.provider_id == chapter_id)

    def pages(self, chapter_id, *, quality="data-saver"):
        self.require_capability("native_reading")
        self._page_calls.append(chapter_id)
        return ProviderPages(provider="mangadex", chapter_id=chapter_id, quality=quality,
                             base_url="https://cmdxd98sb0x3yprd.mangadex.network",
                             page_urls=("https://cmdxd98sb0x3yprd.mangadex.network/data-saver/h/p1.png",),
                             issued_at="2026-12-11T00:20:00Z", expires_in_seconds=900)


@pytest.fixture(autouse=True)
def clean_removals(engine):
    """The database is shared across the session, so each test starts with no removals at all."""
    from sqlalchemy import text

    with engine.begin() as connection:
        connection.execute(text("DELETE FROM chapter_removals"))
    yield


def service(provider, db_session):
    # The registry gates every provider from the compliance record; keep what the stub declared.
    declared = dict(provider.capabilities)
    registry = ProviderRegistry([provider])
    gated = registry.get("mangadex")
    gated.enabled = True
    gated.capabilities = declared
    gate = DbRemovalGate(session_factory=lambda: db_session)
    return CatalogService(registry=registry, cache=CatalogCache(ttl=5), timeout=2.0, removals=gate)


# --- the table and the matching rules ------------------------------------------------------------

def test_a_group_removal_hides_every_chapter_that_group_released(db_session):
    create_removal(db_session, provider="mangadex", scanlation_group="Princess Alliance",
                   reason="group asked us to stop", requested_by="Princess Alliance")
    chapters = [chapter(1), chapter(2, group="Other Group", group_id="group-2"), chapter(3)]
    gate = DbRemovalGate(session_factory=lambda: db_session)
    assert gate.blocked_ids("mangadex", chapters) == {"ch-1", "ch-3"}


def test_a_group_id_removal_matches_even_when_the_name_changed(db_session):
    create_removal(db_session, provider="mangadex", scanlation_group_id="group-1",
                   reason="group renamed itself", requested_by="Princess Alliance")
    gate = DbRemovalGate(session_factory=lambda: db_session)
    assert gate.blocked_ids("mangadex", [chapter(1, group="Renamed Group")]) == {"ch-1"}


def test_a_single_chapter_removal_leaves_the_rest_of_the_group_alone(db_session):
    create_removal(db_session, provider="mangadex", chapter_id="ch-2", reason="one chapter",
                   requested_by="Princess Alliance")
    gate = DbRemovalGate(session_factory=lambda: db_session)
    assert gate.blocked_ids("mangadex", [chapter(1), chapter(2), chapter(3)]) == {"ch-2"}


def test_a_title_removal_hides_the_whole_title(db_session):
    create_removal(db_session, provider="mangadex", title_id=TITLE_ID, reason="whole title",
                   requested_by="Princess Alliance")
    gate = DbRemovalGate(session_factory=lambda: db_session)
    decision = gate.blocked_chapter("mangadex", chapter_id="ch-9", title_id=TITLE_ID)
    assert decision is not None and decision.reason == "whole title"


def test_a_removal_for_another_provider_does_not_apply(db_session):
    create_removal(db_session, provider="mangaupdates", scanlation_group="Princess Alliance",
                   reason="not ours", requested_by="Princess Alliance")
    gate = DbRemovalGate(session_factory=lambda: db_session)
    assert gate.blocked_ids("mangadex", [chapter(1)]) == set()


def test_revoking_a_removal_restores_the_chapters(db_session):
    removal = create_removal(db_session, provider="mangadex", scanlation_group="Princess Alliance",
                             reason="group asked us to stop", requested_by="Princess Alliance")
    gate = DbRemovalGate(session_factory=lambda: db_session)
    assert gate.blocked_ids("mangadex", [chapter(1)]) == {"ch-1"}
    revoke_removal(db_session, removal.id, "the group withdrew the request")
    assert gate.blocked_ids("mangadex", [chapter(1)]) == set()
    # The record of the request survives the revocation.
    stored = db_session.get(removal_module.ChapterRemoval, removal.id)
    assert stored.status == "revoked" and stored.revoked_reason


def test_a_removal_that_names_nothing_is_rejected(db_session):
    with pytest.raises(ValueError):
        create_removal(db_session, provider="mangadex", reason="vague", requested_by="someone")


# --- the service --------------------------------------------------------------------------------

def test_chapters_omits_removed_chapters_and_counts_them(db_session):
    create_removal(db_session, provider="mangadex", scanlation_group="Princess Alliance",
                   reason="group asked us to stop", requested_by="Princess Alliance")
    provider = StubProvider([chapter(1), chapter(2, group="Other", group_id="group-2")])
    response = service(provider, db_session).chapters("mangadex", TITLE_ID)
    assert [item.chapter_id for item in response.items] == ["ch-2"]
    assert response.removed == 1


def test_pages_are_refused_for_a_removed_chapter_and_never_fetched(db_session):
    calls = []
    provider = StubProvider([chapter(1)], page_calls=calls)
    create_removal(db_session, provider="mangadex", scanlation_group="Princess Alliance",
                   reason="group asked us to stop", requested_by="Princess Alliance")
    with pytest.raises(ChapterRemoved):
        service(provider, db_session).pages("mangadex", "ch-1")
    assert calls == [], "a removed chapter must not reach the provider's page endpoint"


def test_pages_work_for_a_chapter_nobody_asked_to_remove(db_session):
    calls = []
    provider = StubProvider([chapter(1)], page_calls=calls)
    pages = service(provider, db_session).pages("mangadex", "ch-1")
    assert pages.pages and calls == ["ch-1"]


# --- the admin path and the API -----------------------------------------------------------------

def admin_key(monkeypatch, key="test-admin-key"):
    from app.config import get_settings

    settings = get_settings()
    monkeypatch.setattr(settings, "admin_api_key", key)
    return {"X-Admin-Key": key}


def test_recording_a_removal_needs_the_admin_key(client, monkeypatch):
    body = {"provider": "mangadex", "scanlation_group": "Princess Alliance",
            "reason": "group asked us to stop", "requested_by": "Princess Alliance"}
    assert client.post("/v1/compliance/removals", json=body).status_code == 403
    monkeypatch.setenv("MANGAVERSE_ADMIN_API_KEY", "")
    from app.config import get_settings

    get_settings.cache_clear()
    assert client.post("/v1/compliance/removals", json=body,
                       headers={"X-Admin-Key": "anything"}).status_code == 403
    get_settings.cache_clear()


def test_recording_and_revoking_a_removal_through_the_admin_path(client, monkeypatch):
    headers = admin_key(monkeypatch)
    body = {"provider": "mangadex", "scanlation_group": "Princess Alliance",
            "reason": "group asked us to stop", "requested_by": "Princess Alliance",
            "source_reference": "email 2026-12-11"}
    created = client.post("/v1/compliance/removals", json=body, headers=headers)
    assert created.status_code == 201, created.text
    removal = created.json()
    assert removal["status"] == "active" and removal["id"]

    listed = client.get("/v1/compliance/removals", headers=headers).json()
    assert any(row["id"] == removal["id"] for row in listed)

    revoked = client.post(f"/v1/compliance/removals/{removal['id']}/revoke",
                          json={"reason": "the group withdrew the request"}, headers=headers)
    assert revoked.status_code == 200
    assert revoked.json()["status"] == "revoked"


def test_a_removal_for_an_unknown_provider_is_rejected(client, monkeypatch):
    headers = admin_key(monkeypatch)
    body = {"provider": "not-a-provider", "scanlation_group": "X", "reason": "why",
            "requested_by": "someone"}
    assert client.post("/v1/compliance/removals", json=body, headers=headers).status_code == 400


def test_a_removed_chapter_answers_451_at_the_api(client, monkeypatch, db_session):
    create_removal(db_session, provider="mangadex", chapter_id="ch-1", reason="group asked",
                   requested_by="Princess Alliance")
    provider = StubProvider([chapter(1)])
    set_service_for_tests(service(provider, db_session))
    try:
        headers = auth_headers(register(client, "removed1@example.com")["tokens"])
        response = client.get("/v1/catalog/chapters/mangadex/ch-1/pages", headers=headers)
        assert response.status_code == 451, response.text
        detail = response.json()["error"]["message"]
        assert detail["error"] == "chapter_removed"
        assert detail["reason"] == "group asked"
    finally:
        set_service_for_tests(None)
