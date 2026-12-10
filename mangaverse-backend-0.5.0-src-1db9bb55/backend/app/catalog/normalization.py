"""Turn each provider's own vocabulary into the app's one vocabulary.

Every provider names things differently: Kitsu says "finished", Jikan says "Finished", MangaDex says
"completed", Shikimori says "released". The app only ever sees Ongoing / Completed / Hiatus /
Cancelled / Unknown, and Manga / Manhwa / Manhua / Webtoon / Unknown. Everything here is pure: no
network, no database, so it can be tested directly.
"""
from __future__ import annotations

import re
import unicodedata
from typing import Iterable

KINDS = ("Manga", "Manhwa", "Manhua", "Webtoon", "Unknown")
STATUSES = ("Ongoing", "Completed", "Hiatus", "Cancelled", "Unknown")

# Provider type strings, folded, to the app's kind. Anything absent maps to Unknown, and Unknown
# records are dropped by the adapters that know they are not comics (novels, artbooks).
_KIND_ALIASES = {
    "manga": "Manga", "comic": "Manga", "comics": "Manga", "oel": "Manga", "doujinshi": "Manga",
    "one shot": "Manga", "oneshot": "Manga", "one-shot": "Manga", "manhwa": "Manhwa",
    "manhua": "Manhua", "webtoon": "Webtoon", "web comic": "Webtoon", "webcomic": "Webtoon",
    "web novel": "Unknown", "novel": "Unknown", "light novel": "Unknown", "artbook": "Unknown",
}

_STATUS_ALIASES = {
    "ongoing": "Ongoing", "publishing": "Ongoing", "current": "Ongoing", "releasing": "Ongoing",
    "ongoing (scan)": "Ongoing", "ongoing (licensed)": "Ongoing", "airing": "Ongoing",
    "completed": "Completed", "complete": "Completed", "finished": "Completed", "released": "Completed",
    "6 volumes (complete)": "Completed",
    "hiatus": "Hiatus", "on hiatus": "Hiatus", "paused": "Hiatus",
    "cancelled": "Cancelled", "canceled": "Cancelled", "discontinued": "Cancelled", "dropped": "Cancelled",
    "upcoming": "Unknown", "unreleased": "Unknown", "tba": "Unknown", "anons": "Unknown",
    "not yet published": "Unknown", "unknown": "Unknown",
}

# Only spelling and casing differences are folded here; genres are not merged across meanings.
_GENRE_ALIASES = {
    "sci fi": "Sci-Fi", "sci-fi": "Sci-Fi", "science fiction": "Sci-Fi",
    "shounen": "Shounen", "shonen": "Shounen", "shoujo": "Shoujo", "shojo": "Shoujo",
    "seinen": "Seinen", "josei": "Josei", "slice of life": "Slice of Life",
    "school life": "School Life", "gender bender": "Gender Bender", "martial arts": "Martial Arts",
    "post apocalyptic": "Post-Apocalyptic", "post-apocalyptic": "Post-Apocalyptic",
    "supernatural": "Supernatural", "super natural": "Supernatural",
    "shounen ai": "Shounen Ai", "shoujo ai": "Shoujo Ai", "shonen ai": "Shounen Ai",
    "yaoi": "Yaoi", "yuri": "Yuri", "ecchi": "Ecchi", "harem": "Harem", "mecha": "Mecha",
    "isekai": "Isekai", "video games": "Video Games", "video game": "Video Games",
    "game": "Video Games", "historical": "Historical", "psychological": "Psychological",
    "mystery": "Mystery", "horror": "Horror", "drama": "Drama", "comedy": "Comedy",
    "romance": "Romance", "action": "Action", "adventure": "Adventure", "fantasy": "Fantasy",
    "tragedy": "Tragedy", "sports": "Sports", "music": "Music", "smut": "Smut", "mature": "Mature",
    "adult": "Adult", "kids": "Kids", "magic": "Magic", "medical": "Medical", "military": "Military",
    "police": "Police", "cooking": "Cooking", "gourmet": "Gourmet", "dementia": "Dementia",
    "demons": "Demons", "vampire": "Vampire", "vampires": "Vampire", "space": "Space",
    "samurai": "Samurai", "ninja": "Ninja", "survival": "Survival", "time travel": "Time Travel",
    "reincarnation": "Reincarnation", "villainess": "Villainess", "reverse harem": "Reverse Harem",
    "school": "School Life", "shoujo-ai": "Shoujo Ai", "shounen-ai": "Shounen Ai",
    "boys love": "Boys Love", "girls love": "Girls Love", "gore": "Gore", "josei": "Josei",
    "super power": "Super Power", "superpowers": "Super Power", "delinquents": "Delinquents",
    "workplace": "Workplace", "office workers": "Workplace", "crossdressing": "Crossdressing",
    "gender swap": "Gender Bender", "monsters": "Monsters", "ghosts": "Ghosts",
    "parody": "Parody", "parody": "Parody", "anthology": "Anthology",
}

CANONICAL_GENRES = tuple(sorted(set(_GENRE_ALIASES.values())))


def fold(text: str) -> str:
    """Lower-case, accent-free, punctuation-free form used for keys and lookups."""
    decomposed = unicodedata.normalize("NFKD", text)
    stripped = "".join(ch for ch in decomposed if not unicodedata.combining(ch))
    return " ".join(stripped.casefold().replace("&", " and ").split())


def _punct_free(text: str) -> str:
    return "".join(ch if (ch.isalnum() or ch.isspace()) else " " for ch in text)


def title_key(title: str) -> str:
    """The key two records from different providers must share to be the same series.

    Diacritics, punctuation, case and a leading article are dropped, so "The Crown" and "crown"
    meet; the year check in deduplication keeps different series apart.
    """
    key = " ".join(_punct_free(fold(title or "")).split())
    for article in ("the ", "a ", "an "):
        if key.startswith(article) and len(key) > len(article) + 2:
            return key[len(article):]
    return key


_SPECIFIC_KINDS = ("Manhwa", "Manhua", "Webtoon")


def _kind_of(hint: str | None) -> str:
    if not hint:
        return "Unknown"
    key = " ".join(fold(str(hint)).split())
    if key in _KIND_ALIASES:
        return _KIND_ALIASES[key]
    for alias, kind in _KIND_ALIASES.items():
        if kind != "Unknown" and len(alias) > 3 and alias in key:
            return kind
    return "Unknown"


def classify_kind(*hints: str | None) -> str:
    """The most specific hint wins: a specific kind beats a generic "manga"/"comic" label.

    Providers disagree about which field carries the useful word, so every hint is consulted before
    falling back to the generic label. Kitsu says subtype "manga" for manhwa too, while the genre
    list or the country of origin names the real format.
    """
    found = [_kind_of(hint) for hint in hints]
    for kind in _SPECIFIC_KINDS:
        if kind in found:
            return kind
    for kind in found:
        if kind != "Unknown":
            return kind
    return "Unknown"


def normalize_status(value: str | None) -> str:
    if not value:
        return "Unknown"
    key = " ".join(fold(str(value)).split())
    if key in _STATUS_ALIASES:
        return _STATUS_ALIASES[key]
    for alias, status in _STATUS_ALIASES.items():
        if alias in key:
            return status
    return "Unknown"


def normalize_genre(value: str | None) -> str | None:
    if not value:
        return None
    key = " ".join(fold(str(value)).split())
    if not key:
        return None
    if key in _GENRE_ALIASES:
        return _GENRE_ALIASES[key]
    # Unknown genre: keep the provider's word, title-cased, so nothing is silently dropped.
    return " ".join(word.capitalize() for word in str(value).replace("-", " ").split())


def normalize_genres(values: Iterable[str | None]) -> tuple[str, ...]:
    seen: list[str] = []
    for value in values:
        genre = normalize_genre(value)
        if genre and genre not in seen:
            seen.append(genre)
    return tuple(seen)


def normalize_year(value) -> int | None:
    if value is None:
        return None
    text = str(value).strip()
    match = re.search(r"(1[89]\d{2}|20\d{2}|21\d{2})", text)
    return int(match.group(1)) if match else None


def normalize_rating(value) -> float | None:
    """Scores arrive as 0-10 (MangaDex/MangaUpdates/Shikimori/Jikan) or 0-100 (Kitsu/AniList)."""
    if value is None or value == "":
        return None
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    if number <= 0:
        return None
    if number > 10:  # 0-100 scale
        number = number / 10.0
    return round(min(number, 10.0), 2)


def normalize_count(value) -> int | None:
    if value is None or value == "":
        return None
    text = str(value).strip()
    head = text.split(".")[0].split()[0] if text.split() else ""
    try:
        number = int(head)
    except (TypeError, ValueError):
        return None
    return number if number >= 0 else None


def normalize_description(value: str | None) -> str:
    """Provider synopses carry markup and hard wraps. Keep the words, drop the noise."""
    if not value:
        return ""
    text = re.sub(r"<br\s*/?>", "\n", str(value), flags=re.IGNORECASE)
    text = re.sub(r"<[^>]+>", "", text)
    text = text.replace("&amp;", "&").replace("&quot;", '"').replace("&#039;", "'").replace("&lt;", "<").replace("&gt;", ">")
    text = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", text)  # markdown links -> label
    text = re.sub(r"[ \t]+", " ", text)
    return text.strip()


def normalize_alt_titles(values: Iterable[str | None], primary: str) -> tuple[str, ...]:
    primary_key = title_key(primary)
    out: list[str] = []
    for value in values:
        if not value:
            continue
        text = " ".join(str(value).split())
        if not text or title_key(text) == primary_key:
            continue
        if text not in out:
            out.append(text)
    return tuple(out)
