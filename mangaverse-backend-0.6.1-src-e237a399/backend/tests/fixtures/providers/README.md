# Provider fixtures: provenance

Most of these files are **verbatim responses captured from the live provider APIs** on 2026-12-10
(UTC timestamps in `CAPTURE_MANIFEST.tsv`). They exist so the provider adapters can be tested
against the real response shape instead of a shape I invented. **One file is not a capture:**
`jikan_manga_search.handwritten.json` was written by hand, because the Jikan API never answered
from this machine. It says so in its own `_note` field and in the test that uses it.

- `mangadex_manga_list.json` - `GET https://api.mangadex.org/manga?limit=3&includes[]=cover_art&contentRating[]=safe`, HTTP 200
- `kitsu_manga_list.json` - `GET https://kitsu.io/api/edge/manga?page[limit]=3`, HTTP 200
- `mangaupdates_search.json` - `POST https://api.mangaupdates.com/v1/series/search` body `{"search":"crown","perpage":3}`, HTTP 200
- `shikimori_manga_list.json` - `GET https://shikimori.one/api/mangas?limit=3`, HTTP 200
- `jikan_manga_search.handwritten.json` - **SYNTHETIC, not a capture.** `api.jikan.moe` never
  answered from the build machine (curl exit 28, HTTP 000, three attempts), so this payload was
  written by hand against the documented v4 shape. The Jikan adapter exists
  (`app/providers/jikan.py`) and is disabled by default; `CAPTURE_MANIFEST.tsv` records the Jikan
  attempts as HTTP 000 with zero captures.

Rules for these files:

- Test data only. They are never bundled into the Android app, never served by the API, and never
  shown to a user.
- They contain real titles, authors and image URLs because that is what the providers returned.
  Nothing here is redistributed as app content; the app gets metadata from the live API through the
  backend, with attribution.
- Do not edit them to make a test pass. If a provider changes its shape, capture a fresh response
  and add it beside the old one, noting both dates.

## Captured chapter fixtures (2026-12-11)

- `mangadex_chapter_feed.json`: a real `GET /manga/{id}/feed` response for
  `dc07afaa-643a-4bf4-a9d0-b21ecc101736` (14 English chapters, `includes[]=scanlation_group`).
  Used to prove the chapter mapping: number, label, page count, scanlation group, chapter link.
- `mangadex_at_home.json`: a real `GET /at-home/server/{chapter_id}` response. The `baseUrl` in it
  is guaranteed by MangaDex for 15 minutes only, so this file is a shape-and-mapping fixture and
  never a usable address. Nothing in the suite fetches the page images it names.

Both were captured with the timestamp recorded in `CAPTURE_MANIFEST.tsv`. Anything a test builds
inline is synthetic and says so.
