# Phase 4 test report, 0.5.0-phase4

Run on 2026-12-10 on the build machine. Backend: Python 3.10, real PostgreSQL started by
`pgserver`, Redis replaced by `fakeredis`, no Docker. Android: JVM unit tests under Robolectric,
sdk 34. There is no physical phone attached to this machine, so no test here ran on a device.

Every test in this report is labelled by kind. A test that replays a stored response is never
described as a live check, and a test whose fixture was hand-written is never described as a
capture.

| Section | Kind | Tests | Result |
| --- | --- | --- | --- |
| 1. Live HTTP | real network call | 2 | 2 passed |
| 2. Captured-response fixture | replayed capture | 14 | 14 passed |
| 3. Synthetic fixture | hand-written payload | 1 | 1 passed |
| 4. Disabled-provider enforcement | in-process | 7 | 7 passed |
| 5. Rate limiting | in-process + replayed 429 | 3 | 3 passed |
| 6. Attribution | in-process | 3 | 3 passed |
| 7. Provider-failure handling | replayed failures | 4 | 4 passed |
| 8. Rest of the backend suite | mixed | 79 | 79 passed |
| 9. Android client | mock HTTP server + Robolectric | 58 | 58 passed |

Backend default run: `python -m pytest -q` gives **111 passed, 2 deselected**. The two deselected
tests are the live ones; `pytest.ini` adds `-m "not live"` so a normal run never touches the
network. With `MANGAVERSE_LIVE_PROVIDER_TESTS=1 python -m pytest tests/test_live_providers.py -m live`
those two run and pass. 111 + 2 = 113 backend tests in total.

## 1. Live HTTP: 2 tests, 2 passed

`tests/test_live_providers.py`, opt-in, run on 2026-12-10 with the environment variable set:

| Test | Provider | What it asserts |
| --- | --- | --- |
| `test_mangadex_live_search_returns_mapped_titles` | MangaDex | one real search returns titles with `provider=mangadex`, a `mangadex.org/title/` URL and the MangaDex attribution string |
| `test_mangaupdates_live_search_returns_mapped_titles_without_artwork` | MangaUpdates | one real search returns titles with `provider=mangaupdates`, a `mangaupdates.com/series/` URL, the MangaUpdates attribution string, and `cover_url is None` |

These are the only two providers contacted live, because they are the only two the compliance
record enables. Kitsu, Jikan, Shikimori and AniList are **not** called by the suite: the audit's
reason for leaving them off is their terms, and a test that calls them anyway would use them. What
was done for those four is a one-off reachability probe by hand, recorded in `PROVIDER_AUDIT.md`
and in the capture manifest: `api.jikan.moe` never answered (`curl` exit 28, HTTP status 000, three
attempts), the other three answered 200.

Not covered by any live test: chapter lists, image downloads, pagination past the first page, and
behaviour under a real 429.

## 2. Captured-response fixture: 14 tests, 14 passed

Each test replays a response that was captured from the real API on 2026-12-10 through an
`httpx.MockTransport`, so no network call happens at test time. `tests/fixtures/providers/CAPTURE_MANIFEST.tsv`
records the provider, method, URL, UTC capture time and HTTP status for every capture.

| Provider | Tests | Fixture files |
| --- | --- | --- |
| MangaDex | 4 | `mangadex_manga_list.json`, `mangadex_manga_detail.json` |
| MangaUpdates | 4 | `mangaupdates_search.json`, `mangaupdates_series_detail.json` |
| Kitsu | 2 | `kitsu_manga_list.json`, `kitsu_manga_detail.json` |
| Shikimori | 2 | `shikimori_manga_list.json`, `shikimori_manga_detail.json` |
| AniList | 2 | `anilist_search.json` |

Kitsu, Shikimori and AniList are disabled, so their adapter tests flip `provider.enabled = True`
on the instance to exercise the mapping code. That is a unit test of parsing, not a claim that the
provider is usable: the compliance record still decides what the app may call.

The MangaDex and MangaUpdates tests also assert the rules the audit requires: cover URLs point at
`uploads.mangadex.org` and are never copied, MangaUpdates never returns a cover URL at all, paging
parameters match the documented shape, and the safe content filter is sent.

## 3. Synthetic fixture: 1 test, 1 passed

`test_jikan_handwritten_fixture_mapping` uses `jikan_manga_search.handwritten.json`. That file was
**written by hand**, not captured, because `api.jikan.moe` never answered from this machine. The
test name and the file name both say so, and the fixture's own JSON carries a `_note` field saying
it is synthetic.

What this proves: the adapter maps a Jikan-shaped payload into `ProviderTitle` correctly. What it
does not prove: that the real API returns that shape today, or that the endpoint is reachable. A
real capture is needed before Jikan could be considered for enabling, and Jikan is disabled anyway.

## 4. Disabled-provider enforcement: 7 tests, 7 passed

| Test | What it proves |
| --- | --- |
| `test_kitsu_is_disabled_by_default_and_cannot_be_forced_on` | Kitsu refuses to run even with `enabled = True` set on the instance, because its compliance entry is locked |
| `test_no_configuration_or_environment_can_enable_a_disabled_provider` | with `MANGAVERSE_PROVIDER_OVERRIDES` and `MANGAVERSE_PROVIDERS_ENABLE` both set to every provider id, the settings object has no such fields and the registry still enables only MangaDex and MangaUpdates |
| `test_default_registry_enables_only_the_audited_providers` | the default registry's enabled list is exactly `["mangadex", "mangaupdates"]`, and the disabled ones carry a reason |
| `test_registry_enabled_set_always_equals_the_compliance_record` | for every provider, `provider.enabled == bool(compliance["audited_enabled"])` |
| `test_disabled_provider_is_reported_and_never_queried` | the catalogue service reports a disabled provider as `disabled` and never calls it |
| `test_detail_on_a_disabled_provider_returns_nothing` | a detail request against a disabled provider returns nothing |
| `test_providers_endpoint_reports_the_compliance_record` | `/v1/catalog/providers` returns the record, with the review date and the reason for each disabled provider |

This is the enforcement the user asked for: activation follows the compliance record and nothing
else. There is no environment variable, config key or request parameter that changes it.

## 5. Rate limiting: 3 tests, 3 passed

| Test | What it proves |
| --- | --- |
| `test_rate_limiter_waits_instead_of_exceeding_the_allowance` | the token bucket sleeps instead of sending a second request inside the interval, using an injected clock and sleep |
| `test_mangadex_429_becomes_rate_limited_with_retry_after` | a 429 from the provider becomes `ProviderRateLimited` carrying the provider's retry-after value, not a generic error |
| `test_rate_limited_provider_is_reported_as_rate_limited` | the catalogue service surfaces that as `status: "rate_limited"` for that source while the other sources still answer |

The configured limits follow the published numbers: MangaDex 4 requests/second, MangaUpdates 1
request/second with a burst of 2 (the policy asks for "reasonable spacing" and caching, not a
number). Not tested: sustained load over minutes, and the real retry-after value from a real 429.

## 6. Attribution: 3 tests, 3 passed

| Test | What it proves |
| --- | --- |
| `test_every_adapter_reports_attribution_and_a_terms_url` | every adapter, enabled or not, exposes a non-empty attribution string and an `https://` terms URL, and the review date is `2026-12-10` |
| `test_attribution_reaches_the_api_shape` | the attribution text reaches the response object the client parses |
| `test_search_returns_titles_with_attribution_and_source` | an authenticated search response carries `attribution` and `sources` per title over real HTTP against the app |

The Android side shows that string unchanged under the results and on the details screen
(`AttributionLine`), which `CatalogGatewayTest` covers for parsing.

## 7. Provider-failure handling: 4 tests, 4 passed

| Test | What it proves |
| --- | --- |
| `test_mangadex_server_error_becomes_unavailable` | a 500 becomes `ProviderUnavailable`, not a crash |
| `test_anilist_graphql_errors_become_unavailable` | a GraphQL `errors` array becomes `ProviderUnavailable` |
| `test_one_provider_failing_degrades_instead_of_failing_the_request` | one failing source still returns the other source's results, with `degraded: true` |
| `test_unexpected_exception_in_an_adapter_does_not_break_the_request` | an adapter raising something unexpected is caught and the request still answers |

Not tested: real timeouts against a slow provider. The client timeout is 6 seconds by config
(`catalog_provider_timeout_seconds`) and the timeout path is exercised only through the unit-level
error mapping.

## 8. Rest of the backend suite: 79 tests, 79 passed

| File | Tests | Covers |
| --- | --- | --- |
| `test_auth.py` | 16 | register, login, refresh, token rejection |
| `test_sync.py` | 11 | the Phase 3 sync protocol |
| `test_userdata.py` | 9 | library, progress, history, downloads |
| `test_normalization.py` | 13 | title, author, genre and rating normalisation |
| `test_dedup_filters.py` | 10 | cross-source merging, filters, paging |
| `test_catalogue.py` | 5 | catalogue service basics |
| `test_catalog_api.py` | 5 | the endpoints not counted above (auth required, filters, 422s, 404) |
| `test_catalog_service.py` | 5 | caching and merge behaviour not counted above |
| `test_ops.py` | 4 | health and ops endpoints |
| `test_schema_matches_models.py` | 1 | the database schema matches the models |

`test_catalog_service.py` builds fake adapters in-process. Those fakes are **synthetic**: they
prove the merge, cache and degradation logic, not any provider's real behaviour.

## 9. Android client: 58 tests, 58 passed

`./gradlew testDebugUnitTest`, 7 classes, 0 failures, 0 skipped.

| Class | Tests | Covers |
| --- | --- | --- |
| `CatalogGatewayTest` | 7 | the client contract against a mock HTTP server: paths, query parameters, bearer token, parsing, caching, offline fallback, only enabled providers reaching the UI |
| `CloudSyncTest` | 19 | Phase 3 sync, unchanged, plus the fake API gaining the catalogue calls |
| `DatabaseTest` | 16 | Room reads and writes |
| `ApiClientTest` | 6 | HTTP client behaviour |
| `MigrationV3Test` | 3 | v2 to v3 migration, still passing |
| `MigrationV4Test` | 3 | v3 to v4: the two cache tables exist and are empty; the upgrade deletes no rows at all, so every manga row, chapter and genre survives; a sample title the user touched keeps its library entry, progress, history and download |
| `ScreenshotSmokeTest` | 4 | every screen renders |

The screenshots from `ScreenshotSmokeTest` are Robolectric renders on the JVM, not captures from a
phone. Discover now renders the catalogue; with no backend reachable inside the test, its
screenshot shows the catalogue's unavailable state, which is the honest first-run state.

Two earlier tests were edited in this phase, both because the schema moved and Discover was
rewritten. `MigrationV3Test.freshInstallCreatesVersion3` asserted the then-current schema version
and now asserts version 4 under the name `freshInstallCreatesTheCurrentSchemaVersion`.
`MigrationV4Test.sampleRowWithUserDataIsKeptAlongWithEveryUserRow` expected three chapters where
the fixture inserts one; that was a mistake in the new test and is corrected. Its sibling test now
asserts that an upgrade deletes nothing, because the app no longer removes sample rows on upgrade.
No other earlier test changed.

Sample content is no longer seeded by the app at all: `MangaVerseAppState` used to call
`container.seeder.seedIfNeeded()` on start, and that call is gone. The screenshot test seeds the
labelled sample rows into its own in-memory database, which is why its renders show a library.

## 10. What none of this proves

- No test proves the app talks to a running backend from a phone. There is no device on this
  machine and no deployed server.
- No live test exists for Kitsu, Jikan, Shikimori or AniList, by design.
- Jikan has no real capture. Any statement that all six adapters were checked against real
  responses was wrong, and this report corrects it.
- Chapter extraction, page images and reading are not implemented and are not tested.
- Docker is not installed here, so `docker-compose.yml` is checked for syntax only.
