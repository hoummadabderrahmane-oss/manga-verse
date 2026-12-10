"""One series, several sources.

MangaDex and MangaUpdates both carry "Crown"; Kitsu carries it too. The app should show one card with
two source links, not three cards. Records are grouped by a folded title key and kept apart when
their years are known and more than a year apart, so a 1994 "Crown" and a 2026 "Crown" stay separate
series. Nothing is invented to fill a gap: a field missing from the primary source is taken from
another source only when that source actually has it.
"""
from __future__ import annotations

from dataclasses import dataclass, field

from ..providers.base import ProviderTitle
from .normalization import title_key

# Image-capable and richest metadata first. Only MangaDex currently supplies cover art, and its
# records win a field conflict so the card is stable from one search to the next.
PROVIDER_PRIORITY = ("mangadex", "mangaupdates", "kitsu", "anilist", "jikan", "shikimori")
_YEAR_TOLERANCE = 1


@dataclass(frozen=True)
class SourceRef:
    provider: str
    provider_id: str
    source_url: str
    attribution: str


@dataclass
class MergedTitle:
    key: str
    id: str
    title: str
    alt_titles: list[str] = field(default_factory=list)
    description: str = ""
    authors: list[str] = field(default_factory=list)
    genres: list[str] = field(default_factory=list)
    kind: str = "Unknown"
    status: str = "Unknown"
    year: int | None = None
    rating: float | None = None
    rating_count: int | None = None
    chapter_count: int | None = None
    cover_url: str | None = None
    source_url: str = ""
    sources: list[SourceRef] = field(default_factory=list)
    attribution: str = ""
    providers: list[str] = field(default_factory=list)


def _priority(record: ProviderTitle) -> int:
    try:
        return PROVIDER_PRIORITY.index(record.provider)
    except ValueError:
        return len(PROVIDER_PRIORITY)


def _merge_group(key: str, group: list[ProviderTitle]) -> MergedTitle:
    ordered = sorted(group, key=_priority)
    primary = ordered[0]
    merged = MergedTitle(
        key=key,
        id=f"{primary.provider}:{primary.provider_id}",
        title=primary.title,
        description=primary.description,
        kind=primary.kind,
        status=primary.status,
        year=primary.year,
        rating=primary.rating,
        rating_count=primary.rating_count,
        chapter_count=primary.chapter_count,
        cover_url=primary.cover_url,
        source_url=primary.source_url,
        attribution=primary.attribution,
    )
    alt: list[str] = []
    authors: list[str] = []
    genres: list[str] = []
    sources: list[SourceRef] = []
    credits: list[str] = []
    for record in ordered:
        if record.provider not in merged.providers:
            merged.providers.append(record.provider)
        sources.append(SourceRef(record.provider, record.provider_id, record.source_url, record.attribution))
        if record.attribution and record.attribution not in credits:
            credits.append(record.attribution)
        for value in record.alt_titles:
            if value and value not in alt and title_key(value) != key:
                alt.append(value)
        for value in record.authors:
            if value and value not in authors:
                authors.append(value)
        for value in record.genres:
            if value and value not in genres:
                genres.append(value)
        # Fill only genuine gaps from the other sources.
        if not merged.description and record.description:
            merged.description = record.description
        if merged.kind == "Unknown" and record.kind != "Unknown":
            merged.kind = record.kind
        if merged.status == "Unknown" and record.status != "Unknown":
            merged.status = record.status
        if merged.year is None and record.year is not None:
            merged.year = record.year
        if merged.rating is None and record.rating is not None:
            merged.rating = record.rating
        if merged.rating_count is None and record.rating_count is not None:
            merged.rating_count = record.rating_count
        if merged.chapter_count is None and record.chapter_count is not None:
            merged.chapter_count = record.chapter_count
        if merged.cover_url is None and record.cover_url:
            merged.cover_url = record.cover_url
    merged.alt_titles = alt
    merged.authors = authors
    merged.genres = genres
    merged.sources = sources
    merged.attribution = "; ".join(credits)
    return merged


def _compatible(a: int | None, b: int | None) -> bool:
    if a is None or b is None:
        return True
    return abs(a - b) <= _YEAR_TOLERANCE


def merge_records(records: list[ProviderTitle]) -> list[MergedTitle]:
    """Group records that describe the same series and merge each group into one title."""
    buckets: dict[str, list[list[ProviderTitle]]] = {}
    for record in records:
        key = title_key(record.title)
        if not key:
            continue
        groups = buckets.setdefault(key, [])
        for group in groups:
            if any(_compatible(record.year, other.year) for other in group):
                group.append(record)
                break
        else:
            groups.append([record])
    merged: list[MergedTitle] = []
    for key, groups in buckets.items():
        for group in groups:
            merged.append(_merge_group(key, group))
    return merged
