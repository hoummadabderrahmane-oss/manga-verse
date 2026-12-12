# MangaVerse 0.7.1-r2 test report

versionCode 17, versionName `0.7.1-phase5-r2` (gate-test `0.7.1-phase5-r2-GATETEST`). This build adds the
release-path backend connectivity work; everything else is 0.7.1.

## Automated results (run for this build)

Android: **104 tests, 0 failed, 3 skipped**, run in groups on a 1-vCPU / 2 GB build machine.

| class | tests | notes |
|---|---|---|
| ApiClientTest | 6 | |
| BrowserModeTest | 10 | includes the WebView hardening pin |
| BuildVariantTest | 2 | standard flavour carries no test marker |
| CatalogGatewayTest | 15 | |
| CleartextPolicyTest | 6 | new: https always allowed, private ranges, LAN http needs the switch, public http refused, wiring pin |
| CloudSyncTest | 23 | new: a LAN http address is refused until the switch is on |
| DatabaseTest | 16 | |
| DeliveryScreenshotsTest | 4 | **3 skipped**: the live shots need a running backend; the harness render ran |
| MigrationV3Test / V4 / V5 | 3 / 3 / 1 | schema unchanged this round |
| ReaderIntegrationTest | 11 | removal, fail-closed and fractional-progress tests unchanged and green |
| ScreenshotSmokeTest | 4 | |

Backend: **189 passed, 4 deselected** (the four live-provider tests). Backend source unchanged this round.

## Skipped tests and why

- `DeliveryScreenshotsTest` x3: each needs a live backend at 127.0.0.1:8099. They skip rather than fail when
  none is running. The fourth test in that class is a harness render and ran.

## A note on timing, because it explains an earlier red run

`ReaderIntegrationTest` failed 10 of 11 in one run with "timed out waiting for search results". The cause was
the test's own 5-second wait-for-condition deadline on this 1-vCPU machine, not the app: with the deadline at
20 seconds the same tests pass, alone and in groups. The helper still fails when the condition never becomes
true, which is what it is for.

## Device evidence

**Nothing has run on a phone.** These are JVM and Robolectric results. The Windows-to-A15 procedure is
documented, not executed here.

## What this build changes

Release-path connectivity only: a `CleartextPolicy` that permits plain HTTP solely to a private or loopback
address and only after the user enables "Allow plain-HTTP local server" in Profile, a release-only network
security config, and the switch in Profile -> Cloud sync. The WebView keeps `MIXED_CONTENT_NEVER_ALLOW`.
