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
from app.compliance import removal_enforcement_ready
from app.providers.registry import apply_compliance_gate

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


# The two capabilities the owner approved on 2026-12-11. These call the real endpoints, so they are
# the only proof that chapter discovery and page retrieval work against the live service; the
# fixture tests prove the mapping, not the endpoint.

LIVE_TITLE_ID = "dc07afaa-643a-4bf4-a9d0-b21ecc101736"


@pytest.mark.skipif(not OPT_IN, reason=SKIP_REASON)
def test_mangadex_live_chapter_discovery_returns_chapters_with_their_group():
    provider = apply_compliance_gate(MangaDexProvider())
    chapters = provider.chapters(LIVE_TITLE_ID, limit=5).items
    assert chapters, "MangaDex live feed returned no chapters"
    first = chapters[0]
    assert first.provider == "mangadex"
    assert first.provider_id
    assert first.number_label is not None
    assert first.language == "en"
    assert first.source_url.startswith("https://mangadex.org/chapter/")
    assert first.scanlation_group, "the live feed must name the group that released the chapter"


@pytest.mark.skipif(not OPT_IN, reason=SKIP_REASON)
@pytest.mark.skipif(
    not removal_enforcement_ready(),
    reason="native reading is held closed until removal enforcement is in place")
def test_mangadex_live_page_retrieval_returns_page_urls():
    provider = apply_compliance_gate(MangaDexProvider())
    chapters = provider.chapters(LIVE_TITLE_ID, limit=5).items
    readable = next((c for c in chapters if c.readable), None)
    assert readable is not None, "no readable chapter in the live feed"
    pages = provider.pages(readable.provider_id)
    assert pages.page_urls, "MangaDex live at-home returned no page URLs"
    assert pages.expires_in_seconds == 900
    assert all(url.startswith(pages.base_url) for url in pages.page_urls)
