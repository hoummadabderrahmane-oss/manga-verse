# MangaVerse API (Phase 3, app 0.4.0)

FastAPI + PostgreSQL + SQLAlchemy + Alembic + Redis. This is the backend the Android app
talks to. It serves the shared catalogue, accounts, and the per-user library / reading
progress / download metadata that syncs between devices.

Nothing here is deployed. There is no hosted server; you run it locally.

## What it does

- Registration and login with argon2id password hashing.
- JWT access tokens (15 min) plus opaque refresh tokens with rotation and reuse detection.
- Catalogue read endpoints, and admin-only catalogue upsert endpoints (disabled unless a key is set).
- Per-user library, reading progress and download-metadata REST endpoints.
- `POST /v1/sync`: one call that pushes local changes and pulls everything since a cursor.
- Last-write-wins conflict resolution on the client's `updatedAt` clock, with tombstones for deletes.
- Structured JSON logs with a request id, and one error shape for every failure.

## Run it locally

### Option A: Docker Compose (recommended)

```bash
cd backend
cp .env.example .env
# edit .env: set MANGAVERSE_SECRET_KEY (openssl rand -hex 32) and MANGAVERSE_ADMIN_API_KEY
docker compose up --build
```

That starts PostgreSQL, Redis, a one-shot `migrate` job (`alembic upgrade head`), then the API
on <http://localhost:8000>. Check it with:

```bash
curl -s http://localhost:8000/health          # {"status":"ok"}
open http://localhost:8000/docs                # interactive API docs
```

### Option B: Python directly

```bash
cd backend
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env            # then edit the values

# you need PostgreSQL and Redis running and reachable at the URLs in .env
alembic upgrade head
python -m scripts.seed_sample_catalogue      # optional: the app's 16 SAMPLE DATA titles
uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
```

`--host 0.0.0.0` matters: a phone on the same Wi-Fi reaches the API over your machine's LAN IP,
not `localhost`.

## Point the Android app at it

In the app: **Profile -> Cloud sync -> Server URL**.

- Android emulator on the same machine: `http://10.0.2.2:8000/`
- Physical phone (Galaxy A15) on the same Wi-Fi: `http://<your-lan-ip>:8000/`, for example
  `http://192.168.1.24:8000/`. Find the IP with `ip addr` / `ifconfig` / `ipconfig`.

Debug builds allow plain HTTP. Release builds refuse cleartext, so they need an HTTPS URL.

## Tests

```bash
pip install -r requirements-dev.txt
pytest -q
```

The suite starts a real PostgreSQL server (bundled by `pgserver`) in a temporary directory,
runs the Alembic migrations against it, and drives the app through FastAPI's `TestClient`.
Redis is replaced by `fakeredis` because no Redis server is installed in the build environment.

## Layout

```
app/
  config.py         settings (env prefix MANGAVERSE_)
  db.py             engine / session
  models.py         SQLAlchemy tables
  schemas.py        pydantic request and response models
  security.py       argon2 hashing, JWT, refresh tokens
  deps.py           auth dependency, admin-key dependency
  redis_client.py   rate limiting
  logging_config.py JSON logs
  sync_service.py   last-write-wins merge + pull
  routers/          auth, catalogue, userdata, sync
alembic/            migrations (0001_initial)
tests/              pytest suite
scripts/            sample-catalogue seeder
docs/API.md         endpoint reference and conflict policy
```

## Security notes

- Passwords: argon2id via `argon2-cffi`, verified in constant time even when the account does
  not exist (a dummy hash is checked) so login timing does not reveal registered emails.
- Refresh tokens are opaque random strings; only their SHA-256 is stored. Each login starts a
  family; replaying a used token revokes the whole family.
- Every user-data query is filtered by the authenticated user's id taken from the JWT. No
  endpoint accepts a user id from the client.
- Login is rate limited per client IP + email in Redis. If Redis is down the limiter fails open
  and logs a warning, so a Redis outage does not lock everyone out.
- `MANGAVERSE_ENV=production` refuses to start with the default secret.
- Admin catalogue writes need `X-Admin-Key` and are disabled entirely when no key is configured.

## Known limits (read this before calling it done)

- Not deployed anywhere. No server exists yet.
- Docker is not installed in the environment this was built in, so `docker-compose.yml` was
  syntax-checked by parsing the YAML, not launched. The Python path above is what was actually run.
- No real Redis was available; tests use `fakeredis`. The rate limiter itself has not been
  exercised against a real Redis server.
- The catalogue is seeded by hand (admin endpoint or `scripts/seed_sample_catalogue.py`). No
  provider integration exists in this phase.
- Sample titles are invented placeholders and are marked `is_sample=true`.
