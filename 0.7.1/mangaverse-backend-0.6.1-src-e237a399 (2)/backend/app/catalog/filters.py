"""Filtering and ordering for catalogue results.

Filters run after deduplication, so a title that matches on any source matches once, and a genre
only one source knows about still counts.
"""
from __future__ import annotations

from .deduplication import MergedTitle
from .normalization import fold, title_key

SORTS = ("relevance", "rating", "title", "year", "popular")


def _has_genre(item: MergedTitle, wanted: str) -> bool:
    target = fold(wanted)
    return any(fold(genre) == target for genre in item.genres)


def apply_filters(items: list[MergedTitle], *, kind: str | None = None, genres: list[str] | None = None,
                  status: str | None = None, min_rating: float | None = None) -> list[MergedTitle]:
    out = items
    if kind and kind.casefold() != "all":
        out = [i for i in out if i.kind.casefold() == kind.casefold()]
    if genres:
        out = [i for i in out if all(_has_genre(i, g) for g in genres)]
    if status:
        out = [i for i in out if i.status.casefold() == status.casefold()]
    if min_rating is not None:
        out = [i for i in out if i.rating is not None and i.rating >= min_rating]
    return out


def relevance(item: MergedTitle, query: str) -> float:
    """Deterministic relevance so paging through results never reshuffles the list."""
    q = title_key(query)
    if not q:
        return 0.0
    title = title_key(item.title)
    score = 0.0
    if title == q:
        score += 100.0
    elif title.startswith(q):
        score += 60.0
    elif q in title:
        score += 40.0
    for alt in item.alt_titles:
        alt_key = title_key(alt)
        if alt_key == q:
            score += 30.0
        elif q in alt_key:
            score += 15.0
    words = set(q.split())
    score += 5.0 * len(words & set(title.split()))
    score += item.rating or 0.0
    score += 1.0 if item.sources else 1.0
    score += 0.5 * max(0, len(item.sources) - 1)  # a title several sources agree on ranks a little higher
    return score


def sort_items(items: list[MergedTitle], sort: str, query: str = "") -> list[MergedTitle]:
    if sort == "rating":
        return sorted(items, key=lambda i: (-(i.rating or 0.0), i.title.casefold()))
    if sort == "title":
        return sorted(items, key=lambda i: (i.title.casefold(), i.id))
    if sort == "year":
        return sorted(items, key=lambda i: (-(i.year or 0), i.title.casefold()))
    if sort == "popular":
        return sorted(items, key=lambda i: (-(i.rating_count or 0), -(i.rating or 0.0), i.title.casefold()))
    return sorted(items, key=lambda i: (-relevance(i, query), i.title.casefold(), i.id))
