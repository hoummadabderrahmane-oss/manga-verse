"""The capability gate: a capability is unusable unless the record approves it for that provider.

These tests exist so that no future change can exercise chapter discovery, native reading, embedded
browsing or offline downloads without an approval record naming the owner and the date. They are
written before either newly approved capability is exercised, which is the order the owner set.
"""
import copy

import pytest

from app import compliance
from app.catalog.router import ROUTE_CAPABILITIES
from app.catalog.service import CatalogCache, CatalogService
from app.compliance import (CAPABILITIES, PROVIDERS, capability_approved, capability_matrix,
                            capability_status, effective_capabilities)
from app.providers.base import ProviderCapabilityDenied
from app.providers.mangadex import MangaDexProvider
from app.providers.registry import ProviderRegistry, build_registry


def registry_with(monkeypatch, provider_id, capability, status, **overrides):
    """Patch one capability record and build a registry from it."""
    patched = copy.deepcopy(PROVIDERS)
    record = patched[provider_id]["capabilities"][capability]
    record["status"] = status
    record.update(overrides)
    monkeypatch.setattr(compliance, "PROVIDERS", patched)
    return ProviderRegistry([MangaDexProvider()])


def test_every_provider_has_a_record_for_every_capability():
    for provider_id in PROVIDERS:
        for capability in CAPABILITIES:
            record = PROVIDERS[provider_id]["capabilities"].get(capability)
            assert record is not None, f"{provider_id} has no record for {capability}"
            assert record["status"] in {"approved", "proposed", "disabled", "not_grounded"}
            assert "sources" in record and "read_on" in record


def test_phase4_permissions_are_unchanged():
    for provider_id in ("mangadex", "mangaupdates"):
        assert capability_approved(provider_id, "metadata_search")
        assert capability_approved(provider_id, "title_details")
    for provider_id in ("kitsu", "jikan", "shikimori", "anilist"):
        for capability in CAPABILITIES:
            assert not capability_approved(provider_id, capability), f"{provider_id}/{capability}"
            assert capability_status(provider_id, capability) == "disabled"


def test_native_reading_depends_on_removal_enforcement(monkeypatch):
    """The reader opens only while removal enforcement is in place, and closes again without it."""
    from app import compliance

    # The owner's rule (2026-12-11): only he opens the reader. Until he does, the switch stays False
    # and the capability reports proposed, whatever the tests say.
    assert compliance.removal_enforcement_ready() is False, (
        "the switch stays closed until the owner authorises opening it")
    assert compliance.capability_matrix()["mangadex"]["native_reading"] == "proposed"
    provider = build_registry().get("mangadex")
    with pytest.raises(ProviderCapabilityDenied):
        provider.pages("5a9d1282-9b6b-4853-b18e-396d54f0fc52")

    # The dependency is real in both directions: opening the switch would open the capability,
    # which is exactly why the switch is the owner's decision and not a build flag.
    monkeypatch.setattr(compliance, "REMOVAL_ENFORCEMENT_READY", True)
    assert compliance.capability_matrix()["mangadex"]["native_reading"] == "approved"


def test_the_two_new_capabilities_are_approved_by_the_owner_with_conditions():
    for capability in ("chapter_discovery", "native_reading"):
        record = PROVIDERS["mangadex"]["capabilities"][capability]
        assert record["status"] == "approved"
        assert record["approved_by"] == "user"
        assert record["approved_on"] == "2026-12-11"
        assert record["sources"]
    conditions = PROVIDERS["mangadex"]["capabilities"]["native_reading"]["conditions"]
    assert "credit the scanlation group for every chapter" in conditions
    assert "honour scanlation group removal requests" in conditions
    # The owner's six cache conditions ride on the approval itself, not beside it.
    for phrase in ("bounded", "clear cached chapter images when the reader closes",
                   "no persistent chapter storage", "no offline chapter downloads",
                   "no re-hosting or redistribution", "separate approval"):
        assert any(phrase in condition for condition in conditions), phrase


def test_approved_without_the_owners_name_is_treated_as_proposed(monkeypatch):
    registry = registry_with(monkeypatch, "mangadex", "chapter_discovery", "approved",
                             approved_by=None, approved_on=None)
    provider = registry.get("mangadex")
    assert provider.capability("chapter_discovery") == "proposed"
    with pytest.raises(ProviderCapabilityDenied):
        provider.require_capability("chapter_discovery")


def test_not_grounded_behaves_exactly_like_disabled():
    registry = build_registry()
    provider = registry.get("mangadex")
    assert provider.capability("embedded_browsing") == "not_grounded"
    with pytest.raises(ProviderCapabilityDenied):
        provider.require_capability("embedded_browsing")
    assert provider.capability("offline_downloads") == "disabled"
    with pytest.raises(ProviderCapabilityDenied):
        provider.require_capability("offline_downloads")


def test_no_configuration_or_environment_can_enable_a_capability(monkeypatch):
    from app.config import get_settings

    monkeypatch.setenv("MANGAVERSE_PROVIDER_OVERRIDES", "mangadex")
    monkeypatch.setenv("MANGAVERSE_ENABLE_OFFLINE_DOWNLOADS", "1")
    monkeypatch.setenv("MANGAVERSE_ENABLE_EMBEDDED_BROWSING", "1")
    get_settings.cache_clear()
    try:
        registry = build_registry()
        provider = registry.get("mangadex")
        assert provider.capability("offline_downloads") == "disabled"
        assert provider.capability("embedded_browsing") == "not_grounded"
        assert [p.id for p in registry.enabled_for("offline_downloads")] == []
    finally:
        get_settings.cache_clear()


def test_disabled_provider_capabilities_are_all_downgraded():
    registry = build_registry()
    for provider_id in ("kitsu", "jikan", "shikimori", "anilist"):
        provider = registry.get(provider_id)
        assert provider.enabled is False
        for capability in CAPABILITIES:
            assert provider.capability(capability) == "disabled"


def test_chapters_raise_when_chapter_discovery_is_not_approved(monkeypatch):
    registry = registry_with(monkeypatch, "mangadex", "chapter_discovery", "disabled",
                             approved_by=None, approved_on=None)
    provider = registry.get("mangadex")
    with pytest.raises(ProviderCapabilityDenied):
        provider.chapters("dc07afaa-643a-4bf4-a9d0-b21ecc101736")


def test_pages_raise_when_native_reading_is_not_approved(monkeypatch):
    registry = registry_with(monkeypatch, "mangadex", "native_reading", "disabled",
                             approved_by=None, approved_on=None)
    provider = registry.get("mangadex")
    with pytest.raises(ProviderCapabilityDenied):
        provider.pages("5a9d1282-9b6b-4853-b18e-396d54f0fc52")


def test_service_refuses_chapters_for_a_provider_without_the_capability(monkeypatch):
    registry = registry_with(monkeypatch, "mangadex", "chapter_discovery", "disabled",
                             approved_by=None, approved_on=None)
    service = CatalogService(registry=registry, cache=CatalogCache(ttl=5), timeout=1.0)
    with pytest.raises(ProviderCapabilityDenied):
        service.chapters("mangadex", "dc07afaa-643a-4bf4-a9d0-b21ecc101736")


def test_every_provider_route_declares_a_capability():
    from app.catalog.router import router

    provider_paths = {route.path for route in router.routes if "{provider_id}" in route.path}
    assert provider_paths, "expected provider-scoped routes"
    for path in provider_paths:
        assert path in ROUTE_CAPABILITIES, f"{path} does not declare a capability"
        assert ROUTE_CAPABILITIES[path] in CAPABILITIES


def test_capability_matrix_reports_effective_status():
    matrix = capability_matrix()
    assert matrix["mangadex"]["chapter_discovery"] == "approved"
    # Approved by the owner, held closed until removal enforcement lands (see the dedicated test).
    assert matrix["mangadex"]["native_reading"] in ("approved", "proposed")
    assert matrix["mangadex"]["embedded_browsing"] == "not_grounded"
    assert matrix["mangaupdates"]["metadata_search"] == "approved"
    assert matrix["mangaupdates"]["native_reading"] == "disabled"
    assert all(status == "disabled" for status in matrix["kitsu"].values())


def test_effective_capabilities_downgrade_a_disabled_provider():
    record = effective_capabilities("mangadex", provider_enabled=False)
    assert all(item["status"] == "disabled" for item in record.values())


def test_the_closed_reason_does_not_claim_enforcement_is_missing():
    """Removal enforcement is in the code now, so the refusal must not say it is still to come."""
    record = effective_capabilities("mangadex", True)["native_reading"]
    assert record["status"] == "proposed"
    reason = record["reason"]
    assert "enforced in the code" not in reason
    assert "not activated" in reason
    assert "approved by the owner" in reason
