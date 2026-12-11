# MangaVerse API reference

Base URL in local development: `http://localhost:8000`. Interactive docs: `/docs`.
Everything except `/health` requires `Authorization: Bearer <access_token>` unless stated.

## Errors

Every failure uses one shape:

```json
{"error": {"code": "http_409", "message": "An account with this email already exists"}}
```

Validation failures add field details:

```json
{"error": {"code": "validation_error", "message": "Request validation failed",
           "details": [{"field": "password", "message": "String should have at least 10 characters"}]}}
```

| Status | When |
| --- | --- |
| 401 | Missing, malformed or expired access token; wrong email or password; bad refresh token |
| 403 | Admin endpoints called without a valid `X-Admin-Key` |
| 404 | Unknown title, or a row the user does not have |
| 409 | Duplicate email; or a write the server already has a newer-or-equal version of |
| 422 | Body/query validation failed, or `updated_at` is too far in the future |
| 429 | Too many login attempts |

Every response carries `x-request-id`; pass your own to correlate logs.

## Auth

| Method | Path | Body | Notes |
| --- | --- | --- | --- |
| POST | `/v1/auth/register` | `{email, password}` | 201. Password 10-128 chars. 409 on duplicate email (case-insensitive). |
| POST | `/v1/auth/login` | `{email, password}` | 200 `{user, tokens}`. Same 401 for unknown email and wrong password. Rate limited. |
| POST | `/v1/auth/refresh` | `{refresh_token}` | 200 `{access_token, refresh_token, token_type, expires_in}`. Rotates; replaying a used token revokes the family. |
| POST | `/v1/auth/logout` | `{refresh_token}` | 204. Revokes that token's family. |
| GET | `/v1/auth/me` | - | 200 `{id, email}`. |

`tokens` is `{access_token, refresh_token, token_type: "bearer", expires_in: 900}`.

## Catalogue

| Method | Path | Notes |
| --- | --- | --- |
| GET | `/v1/manga?q=&limit=&offset=` | `{total, limit, offset, items: [MangaOut]}` |
| GET | `/v1/manga/{manga_id}` | `MangaOut`, 404 if unknown |
| GET | `/v1/manga/{manga_id}/chapters?limit=&offset=` | `{total, limit, offset, items: [{number, title, page_count}]}`, newest first |
| PUT | `/v1/admin/manga` | `[MangaIn]`, header `X-Admin-Key`, 204 |
| PUT | `/v1/admin/manga/{manga_id}/chapters` | `[ChapterIn]`, header `X-Admin-Key`, 204 |

`MangaOut` = `{id, title, author, kind, status, synopsis, genres[], chapter_count, rating, source, is_sample}`.

## User data (REST)

Each endpoint works on the authenticated user's own rows only.

| Method | Path | Body | Notes |
| --- | --- | --- | --- |
| GET | `/v1/library` | - | `[LibraryOut]`, tombstones excluded |
| PUT | `/v1/library/{manga_id}` | `{shelf, updated_at?}` | 200 `LibraryOut`; 409 if the stored row is newer |
| DELETE | `/v1/library/{manga_id}` | - | 204; writes a tombstone (`deleted=true`) so other devices learn about it |
| GET | `/v1/progress` | - | `[ProgressOut]` |
| GET | `/v1/progress/{manga_id}` | - | `ProgressOut`, 404 if none |
| PUT | `/v1/progress/{manga_id}` | `{chapter_number, page, total_pages, updated_at?}` | 200 `ProgressOut` |
| GET | `/v1/downloads` | - | `[DownloadOut]`, metadata only |
| PUT | `/v1/downloads/{download_id}` | `DownloadIn` | Body `id` must equal the path id |
| DELETE | `/v1/downloads/{download_id}` | - | 204; tombstone |

`shelf` is one of `Reading`, `Completed`, `PlanToRead`, `OnHold`, `Dropped`, `Downloaded`.
Download `state` is one of `Queued`, `Downloading`, `Paused`, `Failed`, `Completed`.
Omitted `updated_at` is stamped by the server.

Download records are **metadata**: they describe what a device has downloaded. The files stay on
the device that downloaded them; nothing is uploaded or served here.

## Sync

`POST /v1/sync`

```json
{
  "device_id": "a15-abderrahmane",
  "cursor": 412,
  "library":  [{"manga_id": "t01", "shelf": "Reading", "added_at": 1765400000000,
                "updated_at": 1765400000123, "deleted": false}],
  "progress": [{"manga_id": "t01", "chapter_number": 4, "page": 12,
                "total_pages": 20, "updated_at": 1765400000456}],
  "downloads": [{"id": "t01-c4", "manga_id": "t01", "chapter_number": 4, "state": "Completed",
                 "progress": 1.0, "size_mb": 18.4, "updated_at": 1765400000789, "deleted": false}]
}
```

Response:

```json
{
  "cursor": 415,
  "has_more": false,
  "library": [...], "progress": [...], "downloads": [...],
  "conflicts": [{"entity": "library", "key": "t01", "reason": "server has a newer or equal version"}],
  "rejected":  [{"entity": "progress", "key": "t02", "reason": "updated_at is too far in the future"}]
}
```

- Each list in the request is capped at 500 items.
- `library`, `progress` and `downloads` in the response are everything with `server_seq > cursor`,
  **including tombstones** (`deleted: true`). Applying a tombstone is how a delete reaches the
  other device.
- `conflicts` lists pushed items the server did not apply because it already held a newer or equal
  version; the authoritative row is in the pulled lists. `rejected` lists pushed items refused
  outright (bad timestamp).
- Rows you just pushed may come back in the same response. That is harmless and idempotent.
- `has_more: true` means call again with the returned `cursor` before showing the result as done.

### Conflict policy

The client clock is the tiebreaker: `updatedAt`, epoch milliseconds, set on the device when the
row changes.

1. No stored row -> apply.
2. `incoming.updated_at > stored.updated_at` -> apply, bump `server_seq`.
3. Equal timestamps and identical content -> no-op (safe retry; `server_seq` is not bumped).
4. Equal timestamps, different content -> the **server** row wins and the push is reported in
   `conflicts`. Ties are rare and either answer is defensible; keeping the server's copy avoids
   two devices flapping forever.
5. `updated_at > now + 5 minutes` -> rejected with `future_timestamp`. A device with a badly wrong
   clock cannot poison a row for years.
6. Deletes are ordinary rows with `deleted = true`, so a delete followed by a re-add is just two
   LWW writes and ordering is preserved.

The client applies the same rule when pulling: it writes a pulled row only when the pulled
`updated_at` is greater than the local row's, so a device that was offline cannot clobber newer
local edits.

## Ops

| Method | Path | Notes |
| --- | --- | --- |
| GET | `/health` | `{"status":"ok"}`, or 503 `{"status":"database_unavailable"}` |

## Catalogue

All four catalogue endpoints need the same bearer token as the rest of the API. Only providers the
compliance record enables are ever called; a disabled provider is reported and skipped.

### `GET /v1/catalog/providers`

```json
{
  "reviewed_on": "2026-12-10",
  "providers": [
    {"provider": "mangadex", "name": "MangaDex", "enabled": true, "status": "ok", "message": null,
     "count": null, "attribution": "Metadata from MangaDex",
     "terms_url": "https://api.mangadex.org/docs/", "reviewed_on": "2026-12-10"}
  ]
}
```

`status` is one of `ok`, `error`, `timeout`, `rate_limited`, `disabled`, `skipped`. A disabled
provider carries the reason in `message`. The app shows only entries with `enabled: true`.

### `GET /v1/catalog/filters`

```json
{"kinds": ["All", "Manga", "Manhwa", "Manhua", "Webtoon"],
 "statuses": ["Ongoing", "Completed", "Hiatus", "Cancelled", "Unknown"],
 "sorts": ["relevance", "title", "rating", "year"],
 "genres": ["Action", "Adventure", "..."]}
```

The app draws its chips from this, so both sides use the same words.

### `GET /v1/catalog/search`

| Parameter | Type | Default | Notes |
| --- | --- | --- | --- |
| `q` | string | `""` | up to 100 characters; empty means a general listing |
| `kind` | string | none | `All`, `Manga`, `Manhwa`, `Manhua`, `Webtoon` |
| `genre` | repeated | none | canonical genre names |
| `status` | string | none | `Ongoing`, `Completed`, `Hiatus`, `Cancelled` |
| `min_rating` | float | none | 0 to 10 |
| `sort` | string | `relevance` | `relevance`, `title`, `rating`, `year` |
| `limit` | int | 20 | 1 to 50 |
| `offset` | int | 0 | 0 to 500 |

```json
{
  "items": [
    {"id": "mangadex:dc07afaa-...", "title": "Ashfall Lantern", "alt_titles": [],
     "description": "...", "authors": ["..."], "genres": ["Drama"], "kind": "Manhwa",
     "status": "Ongoing", "year": 2021, "rating": 8.1, "rating_count": 240, "chapter_count": 84,
     "cover_url": "https://uploads.mangadex.org/covers/dc07afaa-.../1.jpg",
     "source_url": "https://mangadex.org/title/dc07afaa-...",
     "sources": [{"provider": "mangadex", "provider_id": "dc07afaa-...",
                  "source_url": "https://mangadex.org/title/dc07afaa-...",
                  "attribution": "Metadata from MangaDex"}],
     "attribution": "Metadata from MangaDex"}
  ],
  "total": 1, "limit": 20, "offset": 0, "sort": "relevance", "query": "ashfall",
  "sources": [{"provider": "mangadex", "name": "MangaDex", "enabled": true, "status": "ok",
               "count": 1, "attribution": "Metadata from MangaDex",
               "terms_url": "https://api.mangadex.org/docs/", "reviewed_on": "2026-12-10"}],
  "cached": false, "degraded": false
}
```

- `id` is `<provider>:<provider_id>` of the primary source. It is stable across searches, so it is
  safe to cache and to link to.
- `cover_url` is a URL at the provider's own image host. The app loads it directly and never stores
  a copy. It is `null` when no enabled provider may supply artwork for that title.
- `attribution` is the exact string to display. `sources` lists every enabled provider that carries
  this series.
- `cached: true` means the answer came from the cache; `degraded: true` means at least one enabled
  source failed and the results are the rest.
- `422` for an unknown `sort`, `kind` or `status`. `401` without a token.

### `GET /v1/catalog/titles/{provider_id}/{item_id}`

Returns one title in the same shape as a search item, plus `source_status` for the provider that
served it. `404` when that provider does not have the title. A disabled provider returns `404`,
never a call to the provider.
