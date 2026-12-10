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
