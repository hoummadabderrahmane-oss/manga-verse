# Phase 4: catalogue metadata, 0.5.0

Status: **built, tested, not marked complete.** Waiting for your review before Phase 5.

## What this phase adds

Discover used to show invented sample titles. It now shows a catalogue that the backend fetches
from real providers, and the app is honest about where each result came from.

- Backend gateway with four authenticated endpoints under `/v1/catalog`: `providers`, `filters`,
  `search`, `titles/{provider_id}/{item_id}`.
- Six provider adapters, each behind the compliance record: MangaDex and MangaUpdates enabled,
  Kitsu, Jikan, Shikimori and AniList disabled with the reason stored in the record.
- Cross-source merging so one series from two sources becomes one card listing both sources, with
  filters and paging applied after the merge.
- Redis cache in front of the providers (15 minute TTL) with an in-process fallback when Redis is
  down, so a repeated search does not re-hit a provider.
- Android: Room cache tables for catalogue results, Discover rebuilt on the catalogue with
  All/Manga/Manhwa/Manhua/Webtoon chips, covers loaded from the provider's own URL, a details
  screen for catalogue titles, and the attribution string shown under results and on details.

Phase 4 is metadata only. It does not fetch chapter lists, pages or images for reading, and it does
not download anything.

## Sample data

The app seeds nothing. `MangaVerseAppState` used to call the sample seeder on start, which gave a
fresh install invented manga, library entries, reading progress, history and download rows. That
call is gone, so a new install opens on an empty library, empty history and empty downloads, with
the empty-state copy, and Discover shows only what the catalogue returns. The seeder class stays in
the tree for tests and previews and is never called by the app.

An existing install keeps everything it has. The v3 to v4 upgrade creates the two catalogue cache
tables and deletes no rows at all, so sample rows that were seeded by an older build are still there
and still labelled SAMPLE DATA. Removing them is the user's choice, not a migration's.

`scripts/seed_sample_catalogue.py` in the backend is a developer aid, never run by the server and
not part of any install path.

## How enabling works

`app/compliance/__init__.py` holds the machine-readable record of the terms review: quotes, terms
URL, review date, rate limit, image rule and decision per provider. `app/providers/registry.py`
sets each adapter's `enabled` from that record and from nothing else. There is no override switch.
`MANGAVERSE_PROVIDER_OVERRIDES` existed in an earlier draft and has been removed; a test sets it,
and a second invented variable, to every provider id and asserts the registry still enables only
MangaDex and MangaUpdates.

Turning a provider on takes a new terms review, an edit to its `audited_enabled` entry, and a new
review date. Kitsu additionally needs written permission from Kitsu, because its terms forbid this
use outright.

## Test evidence

`TEST_REPORT_PHASE4.md` has the counts by kind. In short: 113 backend tests (111 default plus 2
opt-in live HTTP), all passing, and 58 Android JVM tests, all passing. Two providers were checked
against the live API; four were checked against stored responses only, and Jikan against a
hand-written payload because its API never answered from this machine.

## Running it

Backend, as in Phase 3:

```
cd backend
python -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env            # set MANGAVERSE_DATABASE_URL, MANGAVERSE_JWT_SECRET
alembic upgrade head
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

No new environment variable is needed for Phase 4. `catalog_cache_ttl_seconds`,
`catalog_provider_timeout_seconds` and `catalog_page_size` have working defaults.

Android: build `0.5.0-phase4` against the same backend address you used for Phase 3. Discover calls
`/v1/catalog/search`; if the backend is unreachable it falls back to the last cached answer and says
so.

## Known limitations

- Cover images come from MangaDex's CDN and are loaded by the phone directly. MangaUpdates supplies
  no images, so its titles show the app's generated cover art.
- Search quality depends on the provider. MangaDex matches titles well; MangaUpdates matches series
  names and returns novels, which the adapter drops.
- The app has no device test here. Screenshots in this phase are Robolectric renders.
- A series that exists on both sources merges only when the normalised titles match closely; a
  differently transliterated title stays as two cards.
- The catalogue cache is per device and is not synced between devices. Library, progress, history
  and downloads remain the synced data.
- Nothing in this phase extracts chapters, and the reader still shows what it showed in Phase 3.

## What I did not do

- I did not enable any provider whose terms I could not quote in its favour.
- I did not build a scraper, and Jikan's adapter is documented as calling an unofficial scraper
  only because the record keeps it off.
- I did not mark this phase complete.
