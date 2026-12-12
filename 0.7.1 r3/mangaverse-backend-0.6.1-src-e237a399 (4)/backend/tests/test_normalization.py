"""Normalisation and classification tests. Pure functions, no network, no database."""
from app.catalog.normalization import (KINDS, STATUSES, classify_kind, normalize_alt_titles,
                                       normalize_count, normalize_description, normalize_genres,
                                       normalize_rating, normalize_status, normalize_year, title_key)


def test_title_key_ignores_case_accents_punctuation_and_articles():
    assert title_key("The Crown") == "crown"
    assert title_key("CROWN!") == "crown"
    assert title_key("Märchen Crown") == "marchen crown"
    assert title_key("  Crown   of  Thorns ") == "crown of thorns"
    assert title_key("A Silent Voice") == "silent voice"


def test_title_key_keeps_non_latin_titles_distinct():
    assert title_key("王者天下") == "王者天下"
    assert title_key("王者天下") != title_key("王国")


def test_title_key_empty_is_empty():
    assert title_key("") == ""
    assert title_key("!!!") == ""


def test_classify_kind_maps_provider_words():
    assert classify_kind("manhwa") == "Manhwa"
    assert classify_kind("MANGA") == "Manga"
    assert classify_kind("manhua") == "Manhua"
    assert classify_kind("webtoon") == "Webtoon"
    assert classify_kind("novel") == "Unknown"
    assert classify_kind(None, "") == "Unknown"


def test_classify_kind_uses_genre_hint_when_type_is_vague():
    assert classify_kind("comic", "Webtoon") == "Webtoon"


def test_every_kind_is_in_the_app_vocabulary():
    for raw in ("manga", "manhwa", "manhua", "webtoon", "novel", None, "one_shot"):
        assert classify_kind(raw) in KINDS


def test_status_mapping_across_providers():
    assert normalize_status("finished") == "Completed"      # Kitsu
    assert normalize_status("Finished") == "Completed"      # Jikan
    assert normalize_status("completed") == "Completed"     # MangaDex
    assert normalize_status("released") == "Completed"      # Shikimori
    assert normalize_status("Publishing") == "Ongoing"
    assert normalize_status("current") == "Ongoing"
    assert normalize_status("6 Volumes (Complete)") == "Completed"  # MangaUpdates free text
    assert normalize_status("On Hiatus") == "Hiatus"
    assert normalize_status("discontinued") == "Cancelled"
    assert normalize_status(None) == "Unknown"
    for raw in ("finished", "Publishing", "nonsense", None):
        assert normalize_status(raw) in STATUSES


def test_rating_scales_from_0_100_and_0_10():
    assert normalize_rating("71.36") == 7.14
    assert normalize_rating(8.5) == 8.5
    assert normalize_rating(0) is None
    assert normalize_rating(None) is None
    assert normalize_rating("n/a") is None
    assert normalize_rating(100) == 10.0


def test_count_handles_strings_and_free_text():
    assert normalize_count(84) == 84
    assert normalize_count("12.0") == 12
    assert normalize_count("6 Volumes (Complete)") == 6
    assert normalize_count("") is None
    assert normalize_count(None) is None


def test_year_extracted_from_dates_and_strings():
    assert normalize_year("2005-01-01") == 2005
    assert normalize_year("2005") == 2005
    assert normalize_year(1994) == 1994
    assert normalize_year("") is None


def test_genres_alias_dedupe_and_keep_unknown_words():
    genres = normalize_genres(["sci-fi", "Sci-Fi", "shounen", "Shounen", "School Life", "Cooking"])
    assert genres == ("Sci-Fi", "Shounen", "School Life", "Cooking")


def test_description_strips_markup_and_markdown_links():
    text = normalize_description('<p>Hello<br/>world</p> [Bliss](https://example/groups.html?id=1) says &amp; more')
    assert "<" not in text and "]" not in text
    assert "Bliss says & more" in text


def test_alt_titles_drop_the_primary_title():
    assert normalize_alt_titles(["Crown", "THE CROWN", "Korona"], "Crown") == ("Korona",)
