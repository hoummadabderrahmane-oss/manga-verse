# Phase 3: backend, accounts and cloud sync

App 0.4.0 (`versionCode 9`). Phase 2 behaviour is untouched: the same 16 database tests and 4
screenshot tests still pass.

## What is new in the app

- `data/remote/`: Retrofit + OkHttp client for the MangaVerse backend.
  - `Api.kt`: the JSON contract, field for field with `backend/docs/API.md`.
  - `SecureStore.kt`: `KeystoreSecureStore` keeps the access and refresh tokens encrypted with an
    AES-256-GCM key held by the Android Keystore. `MemorySecureStore` is the JVM stand-in.
  - `RemoteApi.kt`: attaches the bearer token; on a 401 it swaps the refresh token and replays
    once; `apiErrorMessage` turns a failure into something a person can read.
  - `CloudSync.kt`: sign in / register / sign out, the server address, and `syncNow()`.
- Room schema v3: `downloads.syncState` and `sync_tombstones.payload`, with `MIGRATION_2_3`.
  Downloads created before this version open as `SYNCED` so they are not pushed on first sync.
- `Profile -> Cloud sync`: server address, email and password, Sign in / Create account, Sync now,
  Sign out, and a one-line result. Same panel, type and colours as the rest of the screen.
- Manifest: `INTERNET` and `ACCESS_NETWORK_STATE`. Plain HTTP is allowed **only in debug builds**
  through `src/debug/res/xml/network_security_config.xml`; release keeps Android's default and
  refuses cleartext.

## How sync works

1. Push every pending library row, progress row and download record, plus the tombstones for rows
   deleted since the last sync.
2. Pull everything the server has after the stored cursor (`local.sync_cursor`), following
   `has_more` for up to 20 pages.
3. Apply each pulled row when its `updatedAt` is greater than or equal to the local one, and mark
   it `SYNCED`. Ties go to the server, the same rule the server applies.
4. A row is marked synced only if it still holds exactly what was pushed, so an edit made during
   the call is not lost.
5. A pulled row for a title this device does not have is skipped and counted, because the local
   table has a foreign key to `manga`.
6. A tombstone is deleted only after the server has accepted it.

Triggers: app start when signed in, 2.5 s after a local change (when "Sync automatically" is on),
and the Sync now button.

## What is deliberately not synced

Reading history, preferences and download files. The backend has no endpoint for them in this
phase, and download files stay on the device that downloaded them.

## Server address

- Emulator on the same machine: `http://10.0.2.2:8000/` (the debug default).
- Phone on the same Wi-Fi: `http://<your-lan-ip>:8000/`, typed into Profile -> Cloud sync.
- Release builds default to `https://api.mangaverse.example/`, a placeholder; a real HTTPS host
  has to be set before a release build can sync.

## Known gaps

See `docs/TEST_RESULTS.md`. In short: no phone run, no real two-device sync, the Keystore store is
compiled but never executed, and the 401-refresh path plus server error-body display are
unverified.
