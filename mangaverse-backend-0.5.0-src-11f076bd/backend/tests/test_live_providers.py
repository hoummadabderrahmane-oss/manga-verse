"""Live HTTP tests against the providers the compliance record enables.

These are the only tests in the suite that touch the network. They are opt-in: `pytest.ini` adds
`-m "not live"`, so a normal run deselects them, and each test also skips unless
MANGAVERSE_LIVE_PROVIDER_TESTS=1. Run them with:

    MANGAVERSE_LIVE_PROVIDER_TESTS=1 python -m pytest tests/test_live_providers.py -m live -v

Only MangaDex and MangaUpdates are contacted, because those are the two providers whose terms the
compliance record accepts. A disabled provider is never called from here: the audit's decision not
to use it means the suite must not use it either. Each test makes one request, well inside the
published rate limits, and asserts only on the shape the adapter promises: no test here records a
provider response as a fixture.
"""
import os

import pytest

from app.providers.mangadex import MangaDexProvider
from app.providers.mangaupdates import MangaUpdatesProvider

pytestmark = pytest.mark.live

OPT_IN = os.environ.get("MANGAVERSE_LIVE_PROVIDER_TESTS") == "1"
SKIP_REASON = "live provider tests are opt-in: set MANGAVERSE_LIVE_PROVIDER_TESTS=1"


@pytest.mark.skipif(not OPT_IN, reason=SKIP_REASON)
def test_mangadex_live_search_returns_mapped_titles():
    titles = MangaDexProvider().search("moon", limit=3)
    assert titles, "MangaDex live search returned no titles"
    first = titles[0]
    assert first.provider == "mangadex"
    assert first.title
    assert first.source_url.startswith("https://mangadex.org/title/")
    assert first.attribution == "Metadata from MangaDex"


@pytest.mark.skipif(not OPT_IN, reason=SKIP_REASON)
def test_mangaupdates_live_search_returns_mapped_titles_without_artwork():
    titles = MangaUpdatesProvider().search("moon", limit=3)
    assert titles, "MangaUpdates live search returned no titles"
    first = titles[0]
    assert first.provider == "mangaupdates"
    assert first.title
    assert first.source_url.startswith("https://www.mangaupdates.com/series/")
    assert first.attribution == "Metadata from MangaUpdates"
    assert first.cover_url is None, "MangaUpdates is metadata only; artwork must never be returned"
