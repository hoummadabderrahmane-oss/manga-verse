"""Removal enforcement: the fail-closed path, the pre-reading status check, and the audit trail.

These are the requirements the owner added on 2026-12-11: an unreadable removal store must refuse
reading rather than allow it, the app must be able to ask before a session starts, and every
decision must be reconstructable afterwards.
"""
import pytest
from sqlalchemy import select

from app.catalog.router import set_service_for_tests
from app.catalog.service import CatalogCache, CatalogService
from app.compliance.removals import DbRemovalGate, RemovalCheckFailed, RemovalGate, create_removal
from app.models import RemovalEnforcementEvent
from app.providers.base import (ChapterRemoved, Provider, ProviderChapter, ProviderChapterPage,
                                ProviderPages, ProviderUnavailable)
from app.providers.registry import ProviderRegistry
from tests.conftest import auth_headers, register

TITLE_ID = "dc07afaa-643a-4bf4-a9d0-b21ecc101736"


def chapter(number, chapter_id=None, group="Princess Alliance", group_id="group-1",
            title_id=TITLE_ID):
    chapter_id = chapter_id or f"ch-{number}"
    return ProviderChapter(
        provider="mangadex", provider_id=chapter_id, number=float(number), number_label=str(number),
        title=None, language="en", published_at="2023-10-31T16:26:57+00:00", title_id=title_id,
        pages=17,
        scanlation_group=group, scanlation_group_id=group_id,
        source_url=f"https://mangadex.org/chapter/{chapter_id}", readable=True)


class StubProvider(Provider):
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


class BrokenGate(RemovalGate):
    """A removal store that cannot be read, the way a dead database or a timeout looks."""

    def __init__(self, failure="removal store is unreachable"):
        self.failure = failure
        self.records = []

    def blocked_map(self, provider, chapters):
        raise RemovalCheckFailed(self.failure)

    def blocked_ids(self, provider, chapters):
        raise RemovalCheckFailed(self.failure)

    def blocked_chapter(self, provider, **kwargs):
        raise RemovalCheckFailed(self.failure)

    def record(self, **kwargs):
        self.records.append(kwargs)


@pytest.fixture(autouse=True)
def clean_removals(engine):
    from sqlalchemy import text

    with engine.begin() as connection:
        connection.execute(text("DELETE FROM removal_enforcement_events"))
        connection.execute(text("DELETE FROM chapter_removals"))
    yield


def service(provider, gate):
    declared = dict(provider.capabilities)
    registry = ProviderRegistry([provider])
    gated = registry.get("mangadex")
    gated.enabled = True
    gated.capabilities = declared
    return CatalogService(registry=registry, cache=CatalogCache(ttl=5), timeout=2.0, removals=gate)


# --- fail closed ---------------------------------------------------------------------------------

def test_an_unreadable_removal_store_refuses_the_chapter_list(db_session):
    provider = StubProvider([chapter(1)])
    with pytest.raises(ProviderUnavailable):
        service(provider, BrokenGate()).chapters("mangadex", TITLE_ID)


def test_an_unreadable_removal_store_refuses_pages_and_never_fetches_them(db_session):
    calls = []
    provider = StubProvider([chapter(1)], page_calls=calls)
    with pytest.raises(ProviderUnavailable):
        service(provider, BrokenGate()).pages("mangadex", "ch-1")
    assert calls == [], "a failed check must not fall through to the provider"


def test_an_unreadable_removal_store_refuses_the_status_check(db_session):
    provider = StubProvider([chapter(1)])
    with pytest.raises(ProviderUnavailable):
        service(provider, BrokenGate()).chapter_status("mangadex", "ch-1")


def test_a_failed_check_is_recorded_for_the_audit(db_session):
    gate = BrokenGate("removal store is unreachable")
    provider = StubProvider([chapter(1)])
    with pytest.raises(ProviderUnavailable):
        service(provider, gate).pages("mangadex", "ch-1")
    assert gate.records, "a refused read must leave an audit record"
    assert gate.records[-1]["action"] == "check_failed"
    assert gate.records[-1]["outcome"] == "refused"
    assert "unreachable" in gate.records[-1]["detail"]


# --- the pre-reading status check ----------------------------------------------------------------

def test_status_says_removed_with_the_reason(db_session):
    create_removal(db_session, provider="mangadex", scanlation_group="Princess Alliance",
                   reason="group asked us to stop", requested_by="Princess Alliance")
    provider = StubProvider([chapter(1)])
    status = service(provider, DbRemovalGate(session_factory=lambda: db_session)).chapter_status(
        "mangadex", "ch-1")
    assert status["removed"] is True
    assert status["reason"] == "group asked us to stop"
    assert status["requested_by"] == "Princess Alliance"
    assert status["readable"] is False


def test_status_says_not_removed_for_a_clean_chapter(db_session):
    provider = StubProvider([chapter(1)])
    status = service(provider, DbRemovalGate(session_factory=lambda: db_session)).chapter_status(
        "mangadex", "ch-1")
    assert status["removed"] is False
    assert status["readable"] is True


def test_status_endpoint_answers_200_with_removed_true(client, db_session):
    create_removal(db_session, provider="mangadex", title_id=TITLE_ID, reason="whole title",
                   requested_by="Princess Alliance")
    provider = StubProvider([chapter(1)])
    set_service_for_tests(service(provider, DbRemovalGate(session_factory=lambda: db_session)))
    try:
        headers = auth_headers(register(client, "status1@example.com")["tokens"])
        body = client.get("/v1/catalog/chapters/mangadex/ch-1/status", headers=headers).json()
        assert body["removed"] is True
        assert body["reason"] == "whole title"
    finally:
        set_service_for_tests(None)


def test_status_endpoint_answers_503_when_the_check_fails(client, db_session):
    provider = StubProvider([chapter(1)])
    set_service_for_tests(service(provider, BrokenGate()))
    try:
        headers = auth_headers(register(client, "status2@example.com")["tokens"])
        response = client.get("/v1/catalog/chapters/mangadex/ch-1/status", headers=headers)
        assert response.status_code == 503, response.text
        assert "removal status could not be checked" in response.text
    finally:
        set_service_for_tests(None)


def test_pages_endpoint_answers_503_when_the_check_fails(client, db_session):
    provider = StubProvider([chapter(1)])
    set_service_for_tests(service(provider, BrokenGate()))
    try:
        headers = auth_headers(register(client, "status3@example.com")["tokens"])
        response = client.get("/v1/catalog/chapters/mangadex/ch-1/pages", headers=headers)
        assert response.status_code == 503, response.text
    finally:
        set_service_for_tests(None)


# --- the audit trail -----------------------------------------------------------------------------

def test_a_refused_page_is_recorded_with_the_removal_that_did_it(db_session):
    removal = create_removal(db_session, provider="mangadex", chapter_id="ch-1",
                             reason="group asked", requested_by="Princess Alliance")
    provider = StubProvider([chapter(1)])
    with pytest.raises(ChapterRemoved):
        service(provider, DbRemovalGate(session_factory=lambda: db_session)).pages("mangadex", "ch-1")
    rows = db_session.scalars(select(RemovalEnforcementEvent)).all()
    assert len(rows) == 1
    assert rows[0].action == "page_refused"
    assert rows[0].outcome == "blocked"
    assert rows[0].removal_id == removal.id
    assert rows[0].chapter_id == "ch-1"
    assert rows[0].created_at is not None


def test_hidden_chapters_are_recorded_once_each(db_session):
    create_removal(db_session, provider="mangadex", scanlation_group="Princess Alliance",
                   reason="group asked", requested_by="Princess Alliance")
    provider = StubProvider([chapter(1), chapter(2), chapter(3, group="Other", group_id="g-2")])
    service(provider, DbRemovalGate(session_factory=lambda: db_session)).chapters("mangadex", TITLE_ID)
    rows = db_session.scalars(select(RemovalEnforcementEvent)).all()
    hidden = sorted(row.chapter_id for row in rows if row.action == "list_hidden")
    assert hidden == ["ch-1", "ch-2"]
    assert all(row.removal_id for row in rows)


def test_the_audit_trail_is_readable_through_the_admin_path(client, monkeypatch, db_session):
    from app.config import get_settings

    removal = create_removal(db_session, provider="mangadex", chapter_id="ch-1",
                             reason="group asked", requested_by="Princess Alliance")
    provider = StubProvider([chapter(1)])
    set_service_for_tests(service(provider, DbRemovalGate(session_factory=lambda: db_session)))
    try:
        headers = auth_headers(register(client, "audit1@example.com")["tokens"])
        assert client.get("/v1/catalog/chapters/mangadex/ch-1/pages", headers=headers).status_code == 451
    finally:
        set_service_for_tests(None)
    monkeypatch.setattr(get_settings(), "admin_api_key", "test-admin-key")
    rows = client.get("/v1/compliance/enforcement", params={"chapter_id": "ch-1"},
                      headers={"X-Admin-Key": "test-admin-key"}).json()
    assert len(rows) == 1
    assert rows[0]["action"] == "page_refused"
    assert rows[0]["removal_id"] == removal.id
    assert rows[0]["created_at"]
