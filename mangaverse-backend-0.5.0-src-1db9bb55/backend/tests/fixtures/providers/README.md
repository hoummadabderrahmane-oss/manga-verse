# Provider fixtures: provenance

These files are **verbatim responses captured from the live provider APIs** on 2026-12-10
(UTC timestamps in `CAPTURE_MANIFEST.tsv`). They exist so the provider adapters can be tested
against the real response shape instead of a shape I invented.

- `mangadex_manga_list.json` - `GET https://api.mangadex.org/manga?limit=3&includes[]=cover_art&contentRating[]=safe`, HTTP 200
- `kitsu_manga_list.json` - `GET https://kitsu.io/api/edge/manga?page[limit]=3`, HTTP 200
- `mangaupdates_search.json` - `POST https://api.mangaupdates.com/v1/series/search` body `{"search":"crown","perpage":3}`, HTTP 200
- `shikimori_manga_list.json` - `GET https://shikimori.one/api/mangas?limit=3`, HTTP 200
- Jikan: no fixture. `api.jikan.moe` timed out from the build machine (curl exit 28, HTTP 000), so
  there is no captured Jikan response and no Jikan adapter was written.

Rules for these files:

- Test data only. They are never bundled into the Android app, never served by the API, and never
  shown to a user.
- They contain real titles, authors and image URLs because that is what the providers returned.
  Nothing here is redistributed as app content; the app gets metadata from the live API through the
  backend, with attribution.
- Do not edit them to make a test pass. If a provider changes its shape, capture a fresh response
  and add it beside the old one, noting both dates.
