# MangaVerse 0.7.1-r4 - test report

versionCode 19, versionName 0.7.1-phase5-r4 (standard), 0.7.1-phase5-r4-GATETEST (gate-test flavour).
Baseline 0.7.1-r3.

## What changed

`MangaVerseRoot` in `ui/App.kt` composed only the selected destination inside a `Crossfade`, so every tab
change destroyed the previous screen and rebuilt it on return. It now keeps a saved-state slot per
destination with `rememberSaveableStateHolder()`, and the crossfade content reads the destination from the
crossfade target instead of from `state.tab`, so the outgoing half of the animation still draws its own
screen.

- One `SaveableStateProvider` per tab, keyed by the destination name; details screens are keyed per title.
- Scroll positions, search text, selected shelf and sort are `rememberSaveable`-backed already, so they
  now survive the tab change instead of being thrown away.
- The five-tab bar, artwork, palette and crossfade are unchanged. The bar still has exactly five tabs.
- No database collector, catalogue call, provider permission, compliance gate, reader path, HTTP policy,
  backend or migration was touched. `MangaVerseAppState` still owns the only flow collections.
- Discover already refuses to reload the catalogue when it holds items, so a returning tab shows what it
  had. That is now proven by request count, not by reading the code.

Small additions made for testability and accessibility: `testTag` on each bottom-bar item, on the five
list containers and on the Library search field, and `selected` semantics on `ChipPill` so a chip reports
whether it is on (a screen reader benefit too). No behaviour change from these.

## Tests

New `TabStateRetentionTest`, four tests, JVM + Robolectric rendering the real `MangaVerseRoot` against a
real MockWebServer that counts catalogue searches:

1. `discoverKeepsItsSearchTextAndScrollThroughAllFiveTabs` - types "lantern", scrolls the Discover list,
   visits Library, Downloads, History, Profile and returns. The list's own scroll semantics read the same
   offset before and after (asserted equal within 0.5px), and the search field still holds "lantern".
2. `libraryKeepsItsSearchShelfAndSort` - types in the Library filter, picks the Completed shelf and the
   Title sort, leaves and comes back: the query is still there and both chips still report selected.
3. `switchingTabsSendsNoCatalogueRequest` - counts `/v1/catalog/search` requests at the server, then
   rounds the five tabs twice: the count does not move. This is the "no unnecessary catalogue requests"
   requirement, proven the same way the cleartext gate was.
4. `aDatabaseChangeShowsUpInLibraryWithoutReopeningIt` - inserts a library row while sitting on Library;
   it appears through the state's existing flow collection with no reopening.

Standard flavour, full suite: 112 tests, 0 failed, 3 skipped, in three grouped `--no-daemon` runs
(54 + 39 + 19). Skips, with reasons: `DeliveryScreenshotsTest.chaptersListFromLiveMangadex`,
`readerRefusesARemovedChapter`, `readerRefusedWhileGated`, all of which call `assumeBackend()` and skip
when nothing answers at http://10.0.2.2:8000/health. No backend ran here.

Gate-test flavour: 17 tests, 0 failed (BrowserModeTest, CleartextEnforcementTest, TabStateRetentionTest).
`BuildVariantTest` is standard-flavour only by design and is not part of that run.

Backend: unchanged, same 0.6.1 tree. Last measured 189 passed, 4 deselected at r2. Not re-run.

## What is not proven

- No device. There is no phone and no emulator here, so there is no before/after tab-switch timing, no
  frame-time measurement and no Galaxy A15 verification. Nothing in this report is a device measurement,
  and no performance number is claimed.
- What is proven is state retention and zero extra catalogue requests on tab switches, measured on the
  JVM. Whether the rebuild that still happens on re-entry costs frames on his phone is not measured here.
- Images: the screens reuse their existing image loading and caching, and nothing re-fetches the
  catalogue, but image re-fetch counts were not measured, so no claim is made about them.
- Reader, details and back navigation are covered by the existing ReaderIntegrationTest and the details
  flow tests, which pass; the new per-title saved-state key is not separately device-tested.
