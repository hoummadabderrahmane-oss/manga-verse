"""Insert the app's built-in sample catalogue into the backend.

These 16 titles are invented placeholders (SAMPLE DATA), the same ids the Android app uses
(t01..t16). Nothing here is fetched from a provider; no real series is included.

    python -m scripts.seed_sample_catalogue          # needs MANGAVERSE_DATABASE_URL
"""
from __future__ import annotations

import sys

from sqlalchemy import select

from app.db import get_engine
from app.models import Chapter, Manga, now_utc

SAMPLE = [
    ("t01", "The Lost Crown", "I. Marchetti", "Fantasy", ["Fantasy", "Drama"], 24, 4.6),
    ("t02", "Ashfall Requiem", "K. Oyelaran", "Action", ["Action", "Supernatural"], 18, 4.3),
    ("t03", "Neon Kite", "S. Ferreira", "Sci-Fi", ["Sci-Fi", "Slice of Life"], 31, 4.1),
    ("t04", "The Lost Crown: Ashes", "I. Marchetti", "Fantasy", ["Fantasy"], 12, 4.2),
    ("t05", "Paper Tigers", "L. Nakamura", "Drama", ["Drama", "Sports"], 40, 4.5),
    ("t06", "Saltwater Sonata", "A. Duarte", "Romance", ["Romance", "Music"], 22, 4.0),
    ("t07", "Shadow Realm", "H. Bekker", "Horror", ["Horror", "Mystery"], 27, 4.4),
    ("t08", "The Cartographer's Debt", "M. Achebe", "Adventure", ["Adventure", "Fantasy"], 15, 3.9),
    ("t09", "Iron Lantern", "R. Volkov", "Action", ["Action", "Mecha"], 36, 4.2),
    ("t10", "Sunday Static", "J. Park", "Slice of Life", ["Slice of Life", "Comedy"], 19, 3.8),
    ("t11", "Hollow Season", "T. Almeida", "Mystery", ["Mystery", "Thriller"], 21, 4.1),
    ("t12", "Eternal Bloom", "N. Haddad", "Romance", ["Romance", "Fantasy"], 29, 4.7),
    ("t13", "Gutter Saints", "C. Mbeki", "Crime", ["Crime", "Drama"], 33, 4.0),
    ("t14", "Aurora Protocol", "V. Singh", "Sci-Fi", ["Sci-Fi", "Thriller"], 25, 4.3),
    ("t15", "Quiet Machinery", "E. Lindqvist", "Sci-Fi", ["Sci-Fi", "Drama"], 14, 3.7),
    ("t16", "The Long Commute", "P. Okafor", "Comedy", ["Comedy", "Slice of Life"], 45, 4.2),
]


def main() -> int:
    engine = get_engine()
    with engine.begin() as conn:
        from sqlalchemy.orm import Session

        with Session(bind=conn) as db:
            for mid, title, author, kind, genres, chapters, rating in SAMPLE:
                m = db.get(Manga, mid) or Manga(id=mid)
                m.title, m.author = title, author
                m.kind = "Manhwa" if kind == "Fantasy" else "Manga"
                m.status, m.synopsis = "Ongoing", "SAMPLE DATA placeholder synopsis."
                m.genres = ",".join(genres)
                m.chapter_count, m.rating = chapters, rating
                m.source, m.is_sample, m.updated_at = "sample", True, now_utc()
                db.merge(m)
                for n in range(1, min(chapters, 5) + 1):
                    db.merge(Chapter(manga_id=mid, number=n, title=f"Chapter {n}", page_count=18))
            db.flush()
            total = db.scalar(select(Manga).where(Manga.is_sample.is_(True)).with_only_columns(Manga.id).limit(1))
    print("SAMPLE DATA: seeded 16 placeholder titles (t01..t16) plus up to 5 chapters each.")
    print("First sample id present:", total)
    return 0


if __name__ == "__main__":
    sys.exit(main())
