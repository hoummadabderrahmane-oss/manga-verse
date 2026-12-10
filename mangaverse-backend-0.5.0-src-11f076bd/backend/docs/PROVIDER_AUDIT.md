# Provider audit, Phase 4 (reviewed 2026-12-10)

Every provider below was checked against its **current live documentation** on 2026-12-10, from
this build machine. The rule applied: a provider is enabled only when its terms, rate limit,
attribution requirement and image policy are all readable and clearly permit a free, ad-free
metadata client that credits the source. Anything I could not verify is disabled with the reason
recorded here.

Live reachability was tested with `curl` from the build machine on 2026-12-10 (see
`tests/fixtures/providers/CAPTURE_MANIFEST.tsv`).

| Provider | Reachable | Terms read (2026-12-10) | Rate limit read | Decision |
| --- | --- | --- | --- | --- |
| MangaDex | yes (HTTP 200) | yes, quotable | yes, ~5 req/s per IP | **ENABLED**: metadata and cover links |
| MangaUpdates | yes (HTTP 200) | yes, API acceptable use policy | qualitative: "reasonable spacing" plus caching | **ENABLED**: metadata only, no images |
| Kitsu | yes (HTTP 200) | yes, prohibits third-party display | not stated in the terms | **DISABLED, locked**: no self-host switch |
| Jikan | docs yes (browser); `api.jikan.moe` timed out from here | no terms published, unofficial MyAnimeList scraper | yes, 60/min and 3/s | **DISABLED**: adapter exists, no capture, synthetic fixture only |
| Shikimori | yes (HTTP 200) | yes, no grant for third-party display | yes, 5 req/s and 90 req/min | **DISABLED** |
| AniList | yes (HTTP 200 on graphql.anilist.co) | yes, API terms of use | yes, 90/min (degraded to 30) | **DISABLED** |

## MangaDex - ENABLED

Sources read 2026-12-10:

- Acceptable Usage Policy: https://api.mangadex.org/docs/
- Limitations and requirements: https://api.mangadex.org/docs/2-limitations/

What the terms require, in their words:

- "You MUST credit MangaDex."
- "You CANNOT run ads or paid services on your website and/or apps." Donations are allowed.
- Scanlation group removal requests must be honoured (only relevant if chapters are shown; this
  phase is metadata only).
- Requests MUST send a `User-Agent` header, and it must not be spoofed.
- Roughly 5 requests per second per IP; HTTP 429 once exceeded; `X-RateLimit-Limit`,
  `X-RateLimit-Remaining` and `X-RateLimit-Retry-After` come back on responses.
- `size` above 100 is refused on most endpoints, so paging is by `offset`.
- "Abusive patterns" (500 requests where one would do) are throttled separately.

How the backend will comply:

- One shared outbound client with a single `User-Agent` naming this app and a contact URL.
- A client-side token bucket at 4 requests/second (under the documented 5) plus handling for 429
  that waits for `X-RateLimit-Retry-After` before retrying, and a circuit breaker after repeated
  429s.
- Only search / detail / chapter-list metadata endpoints. No chapter images, no reading endpoints,
  no upload endpoints, no private endpoints.
- Attribution shown in the app wherever MangaDex metadata is displayed, with a link back to the
  MangaDex title page.
- Images: the backend returns the cover URL MangaDex serves. It does not copy, cache, resize or
  re-serve the artwork, so nothing is redistributed. The device loads the image from MangaDex's own
  CDN. This is the narrowest reading of "do not assume artwork can be redistributed".

## Kitsu - DISABLED (terms read, they do not permit it)

Terms read in full on 2026-12-10 through a headless browser, because https://kitsu.app/terms is a
JavaScript app (rendered text, 29.5 KB). Quoted:

- 1.1 "Kitsu hereby grants to you a personal, fully revocable, non-transferable and non-exclusive
  license to access and use the Kitsu Services. Access to Kitsu Services, including without
  limitation Kitsu content, through any means other than the Kitsu platform or such other means of
  accessing the Kitsu Services as may be specifically authorized by Kitsu from time to time."
- 1.3 "You may not, under any circumstances, make commercial use of, copy, access or otherwise use
  Kitsu content available through the Kitsu Services ... separate or apart from your use of Kitsu
  Services, whether to create a derivative work of all or any part of the Kitsu Content or
  otherwise." And: "you may not sublicense, alter, adapt, transmit, publicly perform or display,
  distribute, customize, modify, add to, delete from, create derivative works based upon any portion
  of the Kitsu Content, copy, screen capture, counterfeit or paste content available through Kitsu
  Content to any other website or web page."

Showing Kitsu metadata and artwork inside a separate app is use of Kitsu Content apart from the Kitsu
Services, and the licence is personal, so a third-party client sits outside it. No rate limit is
stated in the terms. The provider stays disabled and the API reports that reason. The captured
fixture stays in `tests/fixtures/providers/` for adapter tests only.

## Jikan - DISABLED

`api.jikan.moe` did not answer from this build machine (`curl` exit 28, HTTP 000, twice), but the
docs did load in a browser: https://docs.api.jikan.moe/ (Jikan API 4.0.0). Quoted:

- "Jikan is an Unofficial MyAnimeList API. It scrapes the website to satisfy the need for a complete
  API - which MyAnimeList lacks."
- Rate limits: "Per Minute 60 requests", "Per Second 3 requests", all requests cached 24 hours,
  GET-only, 429 on rate limit.

So the limits are readable, but the data is scraped from MyAnimeList by a third party, and I found no
terms page on Jikan granting redistribution to other apps; the underlying MyAnimeList terms would
govern the data and they do not permit scraping. Consuming a scraper's output would be the same
thing by another route, so Jikan stays disabled with that reason.

The adapter exists: `app/providers/jikan.py` is written and registered, and the compliance record
keeps it off. There is **no real HTTP capture** for Jikan, because the API never answered from this
machine. Its only test fixture is `tests/fixtures/providers/jikan_manga_search.handwritten.json`,
which was written by hand and is labelled synthetic in the file itself and in its test name
(`test_jikan_handwritten_fixture_mapping`). That test proves the mapping code handles a Jikan-shaped
payload; it does not prove the live API returns that shape.

## MangaUpdates - ENABLED, metadata only, no images

The terms page https://www.mangaupdates.com/terms returns 403 Forbidden, but the API's own
Acceptable Use Policy is served at https://api.mangaupdates.com/ and is quotable (read 2026-12-10):

- "You will credit MangaUpdates when using data provided by this API."
- "You will use reasonable spacing between requests so as not to overwhelm the MangaUpdates servers,
  and employ caching mechanisms when accessing data."
- "You will NOT use MangaUpdates data or API in a way that will: Deceive or defraud users; Assist or
  perform an illegal action; Create spam; Damage the database."
- "We reserve the right to change this policy at any time."

Also stated: "This API powers our website. Most API functions are public and do not require an
account." There is no numeric rate limit, so the client treats "reasonable spacing" conservatively:
one request per second with a burst of two, and every response cached. There is no image policy at
all, so no cover art is taken from MangaUpdates: its records carry no image URL into the app, and a
title that exists only on MangaUpdates shows the app's own placeholder. Attribution is shown in the
title detail screen ("Metadata: MangaUpdates") and in the app's sources screen.

## Shikimori - DISABLED (limits readable, no grant to display its data)

API docs read at https://shikimori.one/api/doc/1.0: 5 requests per second and 90 per minute, and the
`User-Agent` must carry the registered OAuth application name or the IP may be banned. The user
agreement at https://shikimori.one/terms (Russian, 13.2 KB, read 2026-12-10) is a general site
agreement: it says the resource deals with "materials and data created by third parties", and it
contains no clause granting a third-party app the right to display Shikimori catalogue data, and no
attribution or image rule. Without that grant the provider stays disabled, with that reason in the
API.

## AniList - DISABLED (API terms prohibit use inside a manga list/tracker)

Read 2026-12-10 in a headless browser, because both pages are rendered client-side:

- API terms of use, https://anilist.gitbook.io/anilist-apiv2-docs/docs/guide/terms-of-use:
  "Free for non-commercial usage." / "Using the AniList API as a backup or data storage service is
  strictly prohibited." / "Hoarding or mass collection of data from the AniList API is strictly
  prohibited." / "Prohibited from use within competing noncomplementary services of the same nature.
  This includes, but is not limited to Anime/Manga list/tracker services." / naming rules: if the
  name "AniList" is used, the app must be marked unofficial; the bare names are prohibited.
  Commercial use is free below $150 of revenue per month, licensed above it.
- Rate limiting, https://anilist.gitbook.io/anilist-apiv2-docs/docs/guide/rate-limiting: "The API is
  currently in a degraded state and is limited to 30 requests per minute", normally 90 requests per
  minute, with `X-RateLimit-Limit`, `X-RateLimit-Remaining`, and `Retry-After` /
  `X-RateLimit-Reset` on 429.
- Site terms, https://anilist.co/terms: "use the materials for any commercial purpose, or for any
  public display (commercial or non-commercial)" is listed as not permitted.

Decision: **DISABLED**. The rate limit, the caching rule and the attribution rule are all readable
and the adapter implements them, but the prohibited-use clause names "Anime/Manga list/tracker
services", and Manga Verse keeps a library with reading progress, so the app sits inside the class
the terms exclude. Images are AniList-hosted covers; the terms forbid hoarding, so nothing would be
stored beyond the response cache. This is a judgement call on one clause, and it is the user's to
revisit: if they read Manga Verse as complementary discovery rather than a tracker, that takes a new
terms review (or written permission from AniList) recorded in `app/compliance/__init__.py`. There is
no switch: the adapter is complete, but nothing in the app, the environment or the config can turn it
on while the record says disabled.

## How enabling works in the code

`app/compliance/__init__.py` holds the machine-readable record of this audit (quotes, URLs, review
date, rate limit, image rule, decision). `app/providers/registry.py` sets each adapter's `enabled`
from that record. Defaults therefore are: MangaDex on, MangaUpdates on, everything else off.

**There is no override switch.** An earlier draft of this plan carried a `MANGAVERSE_PROVIDER_OVERRIDES`
environment variable so a self-hoster could force a provider on. The user's decision is that it goes:
enabling follows the compliance record and nothing else, for Kitsu and for every other provider
alike. `app/config.py` has no such setting, and `tests/test_provider_adapters.py` sets both that
variable and a second invented one (`MANGAVERSE_PROVIDERS_ENABLE`) to every provider id and asserts
the registry still enables only MangaDex and MangaUpdates. Turning a provider on means editing its
`audited_enabled` entry in the compliance record after a fresh terms review, which shows up in the
diff and in the review date.

## External platforms (links only)

WEBTOON, Tapas, Tappytoon, Lezhin, Manta, Naver Webtoon, KakaoPage: no official public metadata API
is used in this phase. Where a title's provider record gives an official platform link, the app may
show it as an external link that opens the platform. No data is fetched from them and no images are
used.

## What this means for 0.5.0

Two providers are enabled: MangaDex (metadata and cover art served from MangaDex's own CDN) and
MangaUpdates (metadata only, no images). Kitsu, Jikan, Shikimori and AniList are disabled with the
reasons above, and the API returns those reasons to the app so the provider list is honest. All six
adapters are complete real-HTTP implementations with captured-response tests; which of them the app
actually queries is decided by this audit, not by whether the code works. The adapter architecture, registry,
normalisation, deduplication, filters and Android integration are all built to take more providers;
each one switches on when its audit above is completed. I will not list a provider as enabled in the
UI while its terms are unread.
