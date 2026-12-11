"""The one place that knows which providers exist and which are switched on.

Enabling is a compliance decision and nothing else. Each adapter declares what the audit found
(`audited_enabled`), and the registry copies that into `enabled`. There is no environment variable,
config key or request parameter that can add a provider: the user's decision is that a provider
whose terms do not allow it stays off until a new documented review or written permission changes
the compliance record itself. MangaDex and MangaUpdates are on because their terms were read and
allow it; Kitsu, Jikan, Shikimori and AniList are off.
"""
from __future__ import annotations

from ..compliance import PROVIDERS, effective_capabilities
from .anilist import AniListProvider
from .base import Provider
from .jikan import JikanProvider
from .kitsu import KitsuProvider
from .mangadex import MangaDexProvider
from .mangaupdates import MangaUpdatesProvider
from .shikimori import ShikimoriProvider


def apply_compliance_gate(provider: Provider) -> Provider:
    """`enabled` comes from the audited record and from nowhere else."""
    record = PROVIDERS.get(provider.id, {})
    audited = bool(record.get("audited_enabled"))
    provider.compliance = record
    provider.enabled = audited
    # Capabilities come from the same record. Anything not approved with the owner's name and date
    # is downgraded here, so no adapter can be talked into a capability it was not given.
    provider.capabilities = effective_capabilities(provider.id, audited)
    provider.disabled_reason = None if audited else (record.get("reason") or provider.disabled_reason)
    return provider


class ProviderRegistry:
    def __init__(self, providers: list[Provider] | None = None):
        chosen = providers if providers is not None else default_providers()
        self._providers = {p.id: apply_compliance_gate(p) for p in chosen}

    def all(self) -> list[Provider]:
        return list(self._providers.values())

    def enabled(self) -> list[Provider]:
        return [p for p in self._providers.values() if p.enabled]

    def enabled_for(self, capability: str) -> list[Provider]:
        """Providers that are enabled AND approved for this capability."""
        return [p for p in self._providers.values() if p.enabled and p.capability(capability) == "approved"]

    def get(self, provider_id: str) -> Provider | None:
        return self._providers.get(provider_id)

    def statuses(self) -> list[dict]:
        return [p.status() for p in self._providers.values()]


def default_providers() -> list[Provider]:
    return [MangaDexProvider(), KitsuProvider(), JikanProvider(), MangaUpdatesProvider(),
            ShikimoriProvider(), AniListProvider()]


def build_registry() -> ProviderRegistry:
    return ProviderRegistry()


registry = ProviderRegistry()
