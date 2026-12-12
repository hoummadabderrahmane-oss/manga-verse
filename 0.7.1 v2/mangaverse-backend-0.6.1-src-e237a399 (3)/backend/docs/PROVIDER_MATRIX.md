# Provider matrix, 0.5.0-phase4

Reviewed on 2026-12-10. The full record, with the quotes each decision rests on, is in
`PROVIDER_AUDIT.md` and in `app/compliance/__init__.py`. This page is the one-screen version.

| Provider | In the app | Metadata | Artwork | Rate limit we implement | Attribution shown | Basis |
| --- | --- | --- | --- | --- | --- | --- |
| MangaDex | enabled | yes | provider-hosted cover URLs, never copied | 4 req/s | "Metadata from MangaDex" | public API docs, no clause against this use |
| MangaUpdates | enabled | yes | none, ever | 1 req/s, burst 2 | "Metadata from MangaUpdates" | Acceptable Use Policy: credit required, reasonable spacing, caching |
| Kitsu | disabled, locked | adapter complete | n/a | 1 req/s | n/a | terms 1.3 forbid using Kitsu content apart from Kitsu services |
| Jikan | disabled | adapter complete | n/a | 1 req/s | n/a | unofficial scraper of MyAnimeList, so the underlying terms are not ours to rely on |
| Shikimori | disabled | adapter complete | n/a | 5 req/s, 90 req/min | n/a | API docs require an OAuth app in the user agent and grant no display right |
| AniList | disabled | adapter complete | n/a | 0.5 req/s | n/a | terms exclude "anime/manga list/tracker services", which this app is |

Enabled means the app can call it. Disabled means the adapter exists and is tested against a stored
response, but nothing can turn it on: no environment variable, no config key, no request parameter.
See section 4 of `TEST_REPORT_PHASE4.md` for the tests that hold that line.

`GET /v1/catalog/providers` returns this record to the app, which shows only the enabled providers
as sources and shows each one's attribution under the results.
