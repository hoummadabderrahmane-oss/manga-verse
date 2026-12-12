# Test results, app 0.4.1

Run in the build environment: JDK 17, Gradle 8.9, no Android device. Counts come from the JUnit
XML Gradle wrote.

## Android (JVM: Robolectric + MockWebServer)

| Suite | Tests | Passed | Skipped | Failed |
| --- | --- | --- | --- | --- |
| DatabaseTest (phase 2, unchanged) | 16 | 16 | 0 | 0 |
| ScreenshotSmokeTest (phase 2, unchanged) | 4 | 4 | 0 | 0 |
| MigrationV3Test | 3 | 3 | 0 | 0 |
| CloudSyncTest | 19 | 19 | 0 | 0 |
| ApiClientTest | 6 | 6 | 0 | 0 |
| **Total** | **48** | **48** | **0** | **0** |

The two ApiClientTest cases that were `@Ignore`d in 0.4.0 now run and pass. The cause was
`org.json` being an unusable stub in JVM unit tests, not the HTTP logic; that path now uses Gson.
See `docs/CHANGES-0.4.1.md` for the failing-before / passing-after evidence and the regression
tests added for each review point.

## Not verified at all

- Nothing has run on a phone. The Galaxy A15 has never run 0.4.0 or 0.4.1.
- No end-to-end run of the Android client against the Python backend. The two halves are tested
  separately: the app against a fake API object and MockWebServer, the backend against a real
  PostgreSQL over real HTTP. There is no test that has the Kotlin client talking to FastAPI.
- `KeystoreSecureStore` is compiled only; the JVM has no AndroidKeyStore, so token encryption has
  never executed.
- The new Profile controls are rendered by the screenshot tests but nobody has typed into them.

## Backend (pytest, real PostgreSQL)

Unchanged in 0.4.1: 46 tests, 46 passed, plus a live uvicorn smoke run. See
`backend/docs/TEST_RESULTS.md`.
