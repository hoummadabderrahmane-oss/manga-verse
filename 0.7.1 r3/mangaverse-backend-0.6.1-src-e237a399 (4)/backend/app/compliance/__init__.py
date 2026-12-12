"""Provider compliance record: what was read, when, and what it allows.

This module is the single source of truth the registry and the API read. docs/PROVIDER_AUDIT.md is
the long form; this is the machine-readable summary that ships in every response, so the app can
show which sources are live and why the others are off.
"""
from __future__ import annotations

REVIEWED_ON = "2026-12-10"

PROVIDERS = {
    "mangadex": {
        "name": "MangaDex",
        "audited_enabled": True,
        "terms_url": "https://api.mangadex.org/docs/",
        "sources": ["https://api.mangadex.org/docs/", "https://api.mangadex.org/docs/2-limitations/"],
        "rate_limit": "~5 requests/second per IP; 429 with X-RateLimit-Retry-After",
        "attribution": "Metadata from MangaDex",
        "images": "cover URL passed through from uploads.mangadex.org; never copied or re-served",
        "quotes": [
            "You MUST credit MangaDex",
            "You CANNOT run ads or paid services on your website and/or apps",
        ],
        "decision": "enabled",
        "reason": None,
    },
    "mangaupdates": {
        "name": "MangaUpdates",
        "audited_enabled": True,
        "terms_url": "https://api.mangaupdates.com/",
        "sources": ["https://api.mangaupdates.com/"],
        "rate_limit": "no numeric limit published: 'reasonable spacing' plus caching, so 1 req/s",
        "attribution": "Metadata from MangaUpdates",
        "images": "no image policy published, so no artwork is used at all",
        "quotes": [
            "You will credit MangaUpdates when using data provided by this API.",
            "You will use reasonable spacing between requests so as not to overwhelm the MangaUpdates servers, and employ caching mechanisms when accessing data.",
        ],
        "decision": "enabled",
        "reason": None,
    },
    "kitsu": {
        "name": "Kitsu",
        "audited_enabled": False,
        "terms_url": "https://kitsu.app/terms",
        "sources": ["https://kitsu.app/terms"],
        "rate_limit": "not stated in the terms",
        "attribution": "Metadata from Kitsu",
        "images": "not permitted: the terms forbid use of Kitsu Content apart from the Kitsu Services",
        "quotes": [
            "Kitsu hereby grants to you a personal, fully revocable, non-transferable and non-exclusive license to access and use the Kitsu Services.",
            "You may not, under any circumstances, make commercial use of, copy, access or otherwise use Kitsu content available through the Kitsu Services ... separate or apart from your use of Kitsu Services.",
        ],
        "decision": "disabled",
        "reason": "Kitsu's terms (1.3) forbid using Kitsu content apart from the Kitsu Services, and the licence is personal",
        # Locked off. Written permission from Kitsu, and a new audit, are the only way it comes back.
    },
    "jikan": {
        "name": "Jikan",
        "audited_enabled": False,
        "terms_url": "https://docs.api.jikan.moe/",
        "sources": ["https://docs.api.jikan.moe/"],
        "rate_limit": "60 requests/minute, 3 requests/second, 24 hour cache",
        "attribution": "Metadata via Jikan (unofficial MyAnimeList API)",
        "images": "proxied MyAnimeList artwork; MyAnimeList's terms do not permit the underlying scraping",
        "quotes": [
            "Jikan is an Unofficial MyAnimeList API. It scrapes the website to satisfy the need for a complete API - which MyAnimeList lacks.",
        ],
        "decision": "disabled",
        "reason": "Jikan is an unofficial scraper of MyAnimeList with no terms granting redistribution, so using it would be scraping MyAnimeList by another route",
    },
    "shikimori": {
        "name": "Shikimori",
        "audited_enabled": False,
        "terms_url": "https://shikimori.one/api/doc/1.0",
        "sources": ["https://shikimori.one/api/doc/1.0", "https://shikimori.one/terms"],
        "rate_limit": "5 requests/second, 90 requests/minute, User-Agent must name the OAuth app",
        "attribution": "Metadata from Shikimori",
        "images": "no image rule published and no grant to display its data",
        "quotes": [
            "API access is limited to 5 rps and 90 rpm; the User-Agent must carry the registered OAuth application name or the IP may be banned",
        ],
        "decision": "disabled",
        "reason": "the Shikimori user agreement contains no clause granting a third-party app the right to display its catalogue data, and no attribution or image rule",
    },
    "anilist": {
        "name": "AniList",
        "audited_enabled": False,
        "terms_url": "https://anilist.gitbook.io/anilist-apiv2-docs/docs/guide/terms-of-use",
        "sources": [
            "https://anilist.gitbook.io/anilist-apiv2-docs/docs/guide/terms-of-use",
            "https://anilist.gitbook.io/anilist-apiv2-docs/docs/guide/rate-limiting",
            "https://anilist.co/terms",
        ],
        "rate_limit": "90 requests/minute (currently degraded to 30), X-RateLimit-* and Retry-After on 429",
        "attribution": "Metadata from AniList",
        "images": "cover images served by AniList; the API terms prohibit hoarding or using it as a data store",
        "quotes": [
            "Free for non-commercial usage.",
            "Prohibited from use within competing noncomplementary services of the same nature. This includes, but is not limited to Anime/Manga list/tracker services.",
            "Hoarding or mass collection of data from the AniList API is strictly prohibited.",
        ],
        "decision": "disabled",
        "reason": "the API terms prohibit use inside competing manga list/tracker services, and Manga Verse keeps a library with reading progress; the naming rules would also apply",
    },
}


def describe(provider_id: str) -> dict:
    return PROVIDERS[provider_id]


def enabled_ids() -> set[str]:
    """The only source of truth for which providers may be queried.

    There is deliberately no environment variable, request parameter or config file that adds to
    this set. Activation follows a documented terms review and nothing else; tests enforce it.
    """
    return {pid for pid, record in PROVIDERS.items() if record["audited_enabled"]}

# --------------------------------------------------------------------------------------------------
# Capability approvals (2026-12-11)
#
# A provider being enabled says its metadata may be used. It says nothing about chapters, reading or
# images: each of those is a separate capability with its own record, its own sources and, when it
# is approved, the owner's approval and date. A capability is effective only when it is `approved`
# AND carries `approved_by` and `approved_on`, so no code path can approve one by accident.
#
# status values:
#   approved      official source permits it and the owner approved it
#   proposed      grounded in an official source, waiting for the owner's approval; behaves as denied
#   disabled      not permitted, or there is nothing to read
#   not_grounded  no official statement found either way; behaves as denied rather than inferred
# --------------------------------------------------------------------------------------------------

CAPABILITIES = (
    "metadata_search",
    "title_details",
    "chapter_discovery",
    "native_reading",
    "embedded_browsing",
    "offline_downloads",
)

APPROVAL_OWNER = "user"

# The owner's conditions on native_reading, recorded verbatim in intent (2026-12-11).
READING_CONDITIONS = (
    "the page cache must be bounded",
    "clear cached chapter images when the reader closes",
    "no persistent chapter storage",
    "no offline chapter downloads",
    "no re-hosting or redistribution of page images",
    "any longer-term caching requires separate approval",
)


# The owner's order (2026-12-11): native reading stays closed until scanlation-group removal
# requests are enforced in the code. This is that switch. While it is False, native_reading is
# reported as "proposed", which behaves exactly like disabled, so nothing can open a chapter.
#
# Closed on the owner's instruction (2026-12-11) until every enforcement requirement is implemented
# and tested: cached pages invalidated, the reader checking status before it loads, Android
# integration tests, fail-closed behaviour, and an audit record of each decision.
REMOVAL_ENFORCEMENT_READY = False

# True only inside the labelled gate-test backend (app/gate_test_build.py), so a response can say which
# build served it. It never changes an approval; it only reports that the second hold is lifted.
TEST_BUILD_ACTIVE = False

# The capabilities that depend on removal enforcement being in place.
BLOCKED_UNTIL_ENFORCEMENT = ("native_reading",)


def removal_enforcement_ready() -> bool:
    """True once the removal-request mechanism is implemented and its tests pass."""
    return REMOVAL_ENFORCEMENT_READY


def _cap(status: str, *, sources=(), read_on: str | None = None, conditions=(), approved_by=None,
         approved_on=None, reason: str | None = None) -> dict:
    return {
        "status": status,
        "sources": list(sources),
        "read_on": read_on,
        "conditions": list(conditions),
        "approved_by": approved_by,
        "approved_on": approved_on,
        "reason": reason,
    }


PROVIDERS["mangadex"]["capabilities"] = {
    "metadata_search": _cap("approved", sources=["https://api.mangadex.org/docs/"], read_on=REVIEWED_ON,
                            approved_by=APPROVAL_OWNER, approved_on=REVIEWED_ON),
    "title_details": _cap("approved", sources=["https://api.mangadex.org/docs/"], read_on=REVIEWED_ON,
                          approved_by=APPROVAL_OWNER, approved_on=REVIEWED_ON),
    "chapter_discovery": _cap(
        "approved",
        sources=["https://api.mangadex.org/docs/",
                 "https://api.mangadex.org/manga/{id}/feed"],
        read_on="2026-12-11",
        conditions=["credit MangaDex", "credit the scanlation group for every chapter",
                    "honour scanlation group removal requests"],
        approved_by=APPROVAL_OWNER, approved_on="2026-12-11"),
    "native_reading": _cap(
        "approved",
        sources=["https://api.mangadex.org/docs/",
                 "https://api.mangadex.org/docs/04-chapter/retrieving-chapter/",
                 "https://api.mangadex.org/docs/02-authentication/"],
        read_on="2026-12-11",
        conditions=["credit MangaDex", "credit the scanlation group for every chapter",
                    "honour scanlation group removal requests", *READING_CONDITIONS],
        approved_by=APPROVAL_OWNER, approved_on="2026-12-11"),
    "embedded_browsing": _cap("not_grounded", read_on="2026-12-11",
                              reason="no official statement read about presenting mangadex.org as an "
                                     "integrated reading surface; mangadex.org/terms did not load"),
    "offline_downloads": _cap("disabled", read_on="2026-12-11",
                              reason="no official source permits storing copies of pages on a device"),
}

PROVIDERS["mangaupdates"]["capabilities"] = {
    "metadata_search": _cap("approved", sources=["https://api.mangaupdates.com/"], read_on=REVIEWED_ON,
                            approved_by=APPROVAL_OWNER, approved_on=REVIEWED_ON),
    "title_details": _cap("approved", sources=["https://api.mangaupdates.com/"], read_on=REVIEWED_ON,
                          approved_by=APPROVAL_OWNER, approved_on=REVIEWED_ON),
    "chapter_discovery": _cap("disabled", read_on=REVIEWED_ON,
                              reason="MangaUpdates carries metadata only and has no chapter content"),
    "native_reading": _cap("disabled", read_on=REVIEWED_ON,
                           reason="no chapter content exists to read"),
    "embedded_browsing": _cap("not_grounded", read_on="2026-12-11",
                              reason="the acceptable use policy covers the API, not embedding the site"),
    "offline_downloads": _cap("disabled", read_on=REVIEWED_ON,
                              reason="no chapter content exists to download"),
}

for _provider_id in ("kitsu", "jikan", "shikimori", "anilist"):
    PROVIDERS[_provider_id]["capabilities"] = {
        capability: _cap("disabled", read_on=REVIEWED_ON,
                         reason=PROVIDERS[_provider_id].get("reason") or "provider is disabled")
        for capability in CAPABILITIES
    }


def capability_record(provider_id: str, capability: str) -> dict:
    """The stored record, or a disabled stand-in when there is none. Never invents an approval."""
    record = (PROVIDERS.get(provider_id, {}).get("capabilities") or {}).get(capability)
    if record is None:
        return _cap("disabled", reason="no capability record")
    return record


def capability_status(provider_id: str, capability: str) -> str:
    return capability_record(provider_id, capability).get("status", "disabled")


def capability_approved(provider_id: str, capability: str) -> bool:
    """Approved means approved AND recorded with the owner's name and date. Nothing else counts."""
    record = capability_record(provider_id, capability)
    return (record.get("status") == "approved"
            and bool(record.get("approved_by"))
            and bool(record.get("approved_on")))


def effective_capabilities(provider_id: str, provider_enabled: bool) -> dict[str, dict]:
    """What the code may actually do: the record, downgraded by anything that is not in force."""
    out: dict[str, dict] = {}
    for capability in CAPABILITIES:
        record = dict(capability_record(provider_id, capability))
        if not provider_enabled:
            record["status"] = "disabled"
            record["reason"] = record.get("reason") or "provider is disabled"
        elif record.get("status") == "approved" and not (
                record.get("approved_by") and record.get("approved_on")):
            record["status"] = "proposed"
            record["reason"] = "grounded, waiting for the owner's approval"
        elif record.get("status") == "approved" and capability in BLOCKED_UNTIL_ENFORCEMENT and not (
                removal_enforcement_ready()):
            record["status"] = "proposed"
            record["reason"] = "approved by the owner for native reading, not activated yet"
        out[capability] = record
    return out


def capability_matrix() -> dict[str, dict[str, str]]:
    """provider -> capability -> effective status. Used by the status endpoint and the tests."""
    return {pid: {cap: rec["status"] for cap, rec in effective_capabilities(
        pid, bool(PROVIDERS[pid].get("audited_enabled"))).items()}
        for pid in PROVIDERS}
