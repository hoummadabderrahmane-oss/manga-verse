# 0.4.1: what changed, and the evidence for each fix

App 0.4.1, `versionCode 10`. Backend unchanged. UI, branding, Room schema and offline behaviour
untouched: the same 16 DatabaseTest and 4 ScreenshotSmokeTest still pass, and the only screens that
changed in 0.4.0 are the same ones.

## 1. A pushed row is no longer acknowledged before the server's answer is checked

`CloudSync.syncNow()` in `data/remote/CloudSync.kt`.

Before: the push was acknowledged first, so every row in the request was marked `SYNCED`
unconditionally, then the pulled page was applied. A row the server had put in `conflicts` or
`rejected` was therefore marked synced even though the server never took it, and it was never
retried.

After:

- The pulled page is applied first, then the push is acknowledged. A row that the server refused
  but also sent back in the same response is resolved by that copy before anything is marked.
- `acknowledgePush(...)` takes a `refused: Set<Pair<String, String>>` built from
  `response.conflicts + response.rejected` and skips those keys. A rejected row keeps
  `syncState = PENDING`, so the next sync retries it.
- `SyncOutcome` gained a `rejected` count, and the Profile line says
  "N refused by the server, kept for retry".
- If the server reported a conflict for a row it did **not** send back, the stored cursor is reset
  to 0, so the next sync re-pulls everything and the tie is resolved to the server's copy instead
  of the same losing row being pushed on every sync. (`hasUnresolvedConflict`.)

## 2. A pulled delete no longer erases a newer local row

`applyPulled(...)` in the same file, for library entries and download records.

Before: `if (dto.deleted) { delete local }` with no comparison, so a delete made on another device
before a local re-add removed the re-add.

After: the delete is applied only when `dto.updatedAt >= local.updatedAt`, the same rule the server
uses for writes. An older tombstone leaves the newer local row alone and does not touch local
tombstones. A newer tombstone still deletes.

Push side checked too: a re-add calls `tombstones().forget(...)`, so the delete is not re-sent; a
tombstone is still only dropped after the server accepts it, and now also not dropped when the
server refused it.

## 3. The two skipped ApiClientTest cases

Real cause: **not** the product's HTTP logic. `RemoteApi.kt` built the refresh request and parsed
the error envelope with `org.json`, whose methods are stubs outside Android, so in a JVM unit test
every call threw `RuntimeException: Method put in org.json.JSONObject not mocked`. The refresh
therefore never reached the server and `apiErrorMessage` always fell through to "Server error 409".
The same code worked on a device, which is why it looked like a harness problem.

Fix: that path now uses Gson (already a dependency, plain Java, same behaviour on device and on the
JVM): the refresh body is `gson.toJson(RefreshRequest(...))`, the refresh response is parsed into
`TokensDto`, and the error envelope is parsed into `ErrorEnvelope`/`ErrorBody`. `KeystoreSecureStore`
still uses `org.json`, which is correct there: it only ever runs on Android.

## Evidence

Failing before the fix (`CloudSyncTest` against the 0.4.0 logic):

```
CloudSyncTest > conflictedRowIsNotMarkedSynced FAILED
CloudSyncTest > rejectedChangeStaysRetryable FAILED
CloudSyncTest > oldServerTombstoneDoesNotEraseANewerLocalRow FAILED
CloudSyncTest > oldDownloadTombstoneDoesNotEraseANewerLocalRecord FAILED
19 tests completed, 4 failed
```

Passing after (`CloudSyncTest`, 19/19), and the two ApiClientTest cases run with no `@Ignore`:

```
ApiClientTest: tests=6 skipped=0 failures=0
CloudSyncTest: tests=19 skipped=0 failures=0
```

Full suite: 48 tests, 48 passed, 0 skipped, 0 failed.

The regression tests:

- `conflictedRowIsNotMarkedSynced`: a conflicted row stays `PENDING` and the cursor is reset for
  reconciliation.
- `conflictResolvedByTheSamePullIsMarkedSynced`: when the server also sends its copy, the local row
  takes it and is marked synced.
- `rejectedChangeStaysRetryable`: a rejected progress row stays `PENDING`.
- `oldServerTombstoneDoesNotEraseANewerLocalRow`: an older pulled delete leaves a newer local
  library row in place.
- `newerServerTombstoneStillDeletesTheLocalRow`: a newer pulled delete still deletes.
- `oldDownloadTombstoneDoesNotEraseANewerLocalRecord`: same rule for download records.
- `olderPushDoesNotResurrectADeletedRow`: a local delete followed by the server's delete leaves the
  row deleted and nothing pending.
