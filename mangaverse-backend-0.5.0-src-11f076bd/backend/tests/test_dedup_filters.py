"""Deduplication and filter/ordering tests."""
from app.catalog.deduplication import merge_records
from app.catalog.filters import apply_filters, relevance, sort_items
from app.providers.base import ProviderTitle


_NAMES = {"mangadex": "MangaDex", "mangaupdates": "MangaUpdates", "kitsu": "Kitsu", "anilist": "AniList",
          "jikan": "Jikan", "shikimori": "Shikimori"}


def title(provider, pid, name, **kw):
    return ProviderTitle(provider=provider, provider_id=pid, title=name,
                         attribution=f"Metadata from {_NAMES.get(provider, provider)}", **kw)


def test_same_series_on_two_sources_becomes_one_card_with_two_sources():
    merged = merge_records([
        title("mangadex", "a", "The Crown", year=2005, genres=("Drama",), cover_url="https://cdn/x.jpg", source_url="https://mangadex.org/title/a"),
        title("mangaupdates", "b", "CROWN!", year=2005, genres=("Romance",), source_url="https://mangaupdates.com/series/b"),
    ])
    assert len(merged) == 1
    card = merged[0]
    assert [s.provider for s in card.sources] == ["mangadex", "mangaupdates"]
    assert card.id == "mangadex:a"
    assert card.cover_url == "https://cdn/x.jpg"
    assert set(card.genres) == {"Drama", "Romance"}
    assert "MangaDex" in card.attribution and "MangaUpdates" in card.attribution


def test_different_years_stay_separate_series():
    merged = merge_records([
        title("mangadex", "a", "Crown", year=1994),
        title("mangadex", "b", "Crown", year=2026),
    ])
    assert len(merged) == 2


def test_one_unknown_year_still_merges():
    merged = merge_records([title("mangadex", "a", "Crown", year=None), title("kitsu", "b", "Crown", year=2005)])
    assert len(merged) == 1


def test_gaps_are_filled_only_from_sources_that_have_the_field():
    merged = merge_records([
        title("mangadex", "a", "Crown", status="Unknown", description=""),
        title("kitsu", "b", "Crown", status="Completed", description="A lamplighter.", year=2005),
    ])[0]
    assert merged.status == "Completed"
    assert merged.description == "A lamplighter."
    assert merged.year == 2005


def test_primary_source_wins_field_conflicts():
    merged = merge_records([
        title("mangadex", "a", "Crown", status="Ongoing", year=2005),
        title("kitsu", "b", "Crown", status="Completed", year=2005),
    ])[0]
    assert merged.status == "Ongoing"


def test_mangaupdates_never_supplies_artwork():
    merged = merge_records([title("mangaupdates", "b", "Crown", cover_url=None)])[0]
    assert merged.cover_url is None


def test_filters_by_kind_genre_status_and_rating():
    items = merge_records([
        title("mangadex", "a", "Ashfall Lantern", kind="Manhwa", genres=("Romance",), rating=8.0, status="Ongoing"),
        title("mangadex", "b", "Quiet Harbour", kind="Manga", genres=("Drama",), rating=6.0, status="Completed"),
    ])
    assert [i.title for i in apply_filters(items, kind="Manhwa")] == ["Ashfall Lantern"]
    assert [i.title for i in apply_filters(items, kind="All")] == ["Ashfall Lantern", "Quiet Harbour"]
    assert [i.title for i in apply_filters(items, genres=["Romance"])] == ["Ashfall Lantern"]
    assert [i.title for i in apply_filters(items, genres=["Romance", "Drama"])] == []
    assert [i.title for i in apply_filters(items, status="Completed")] == ["Quiet Harbour"]
    assert [i.title for i in apply_filters(items, min_rating=7.0)] == ["Ashfall Lantern"]


def test_relevance_prefers_exact_then_prefix_then_contains():
    exact = merge_records([title("mangadex", "1", "Crown")])[0]
    prefix = merge_records([title("mangadex", "2", "Crown of Thorns")])[0]
    contains = merge_records([title("mangadex", "3", "The Broken Crown")])[0]
    assert relevance(exact, "crown") > relevance(prefix, "crown") > relevance(contains, "crown")


def test_sorting_is_deterministic_so_paging_never_reshuffles():
    items = merge_records([title("mangadex", str(i), f"Title {i}", rating=float(i % 3)) for i in range(6)])
    first = [i.id for i in sort_items(items, "relevance", "title")]
    second = [i.id for i in sort_items(list(reversed(items)), "relevance", "title")]
    assert first == second


def test_every_sort_option_produces_an_order():
    items = merge_records([title("mangadex", str(i), f"Title {i}", rating=float(i), year=2000 + i, rating_count=i * 10)
                           for i in range(4)])
    for option in ("relevance", "rating", "title", "year", "popular"):
        assert len(sort_items(items, option, "title")) == 4
