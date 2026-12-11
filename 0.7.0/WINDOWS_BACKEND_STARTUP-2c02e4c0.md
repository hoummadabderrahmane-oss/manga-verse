# MangaVerse backend on Windows (for the Galaxy A15 test)

Two ways to run it. Docker Desktop is the quick one and it is what you are already using; the Python
route is the fallback. The phone reaches the PC over Wi-Fi, so the server must listen on all
interfaces and Windows must allow the port.

Everything below was checked against this source tree: the migration command was run here against a
real PostgreSQL and created the 10 tables at version 0003, and the gate-test start command was run
here and answered `/health/build` with `test_build: true`. Docker itself is not installed on this
machine, so the compose file is checked for syntax and against the commands its services run, not
executed.

## Route A: Docker Desktop (recommended)

Unzip `mangaverse-backend-0.6.0-src.zip`, open PowerShell in that folder.

1. Create the environment file:

```powershell
copy .env.example .env
```

2. Open `.env` and set the admin key (needed for the removal endpoints, including posting a test
   removal). Any long random string works:

```
MANGAVERSE_ADMIN_API_KEY=put-a-long-random-string-here
```

Leave the rest as it is for a local test. `MANGAVERSE_DATABASE_URL` inside the stack already points at
the `db` service.

3. Start the stack:

```powershell
docker compose up -d --build
docker compose ps
```

`docker compose ps` should show `db` and `redis` healthy, `migrate` exited (0), and `api` running. The
api container has its own healthcheck that polls `/health`, so give it about half a minute after the
build finishes.

Check the PORTS column in that same output: only the api should be published on every interface
(`0.0.0.0:8000->8000/tcp`). Postgres and Redis are bound to loopback only
(`127.0.0.1:5432->5432/tcp`, `127.0.0.1:6379->6379/tcp`), so they are reachable from a `psql` on the PC
and not from the phone or anyone else on the Wi-Fi. Published Docker ports bypass the Windows firewall,
so this is the difference between a local database and one open to the network with a default password.
If you see `0.0.0.0` on 5432 or 6379, the compose file is an older copy.

4. Check it:

```powershell
curl http://localhost:8000/health/build
```

The normal backend must answer:

```json
{"test_build": false, "removal_enforcement_ready": false, "mangadex_native_reading": "proposed"}
```

5. Gate-test mode in the same stack. Both want port 8000, so stop the normal api container first and
   run the gate-test command as a one-off with the api service's port and environment:

```powershell
docker compose stop api
docker compose run --rm --service-ports api python -m app.gate_test_build --i-authorise-gate-test
```

It prints the banner, then `gate-test backend listening on http://0.0.0.0:8000`, then keeps running.
Leave that window open while you test. `docker compose run` starts `db`, `redis` and `migrate` first if
they are not up, so this works after a reboot too.

6. In a second window, confirm the gate is open:

```powershell
curl http://localhost:8000/health/build
```

It must answer `{"test_build": true, "removal_enforcement_ready": true, "mangadex_native_reading": "approved"}`.
If it says `false`, the normal container is still serving: run `docker compose stop api` again.

7. Back to the closed state:

```powershell
# Ctrl+C in the gate-test window, then
docker compose up -d api
curl http://localhost:8000/health/build    # test_build: false again
```

8. Logs, when something looks wrong:

```powershell
docker compose logs -f api
docker compose logs migrate
```

Postgres and Redis are published on loopback only (see step 3). If something else on the PC already
uses 5432 or 6379, stop it or change those mappings in `docker-compose.yml`.

Never run `docker compose down -v`. The `-v` flag deletes the named volume, which is your database:
schema, accounts and library would be gone. `docker compose down` on its own is safe, and
`docker compose stop` is safe.

## Route B: Python on the PC (no Docker)

1. Install **Python 3.11+** from python.org (tick "Add python.exe to PATH") and **PostgreSQL 14+** from
   enterprisedb.com, keeping the password you set for the `postgres` user. Redis is optional: without
   it the backend uses an in-process cache and reading still works.

2. In **SQL Shell (psql)**:

```
CREATE USER mangaverse WITH PASSWORD 'pick-a-password';
CREATE DATABASE mangaverse OWNER mangaverse;
\q
```

3. In PowerShell, in the unzipped backend folder:

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
copy .env.example .env
```

Edit `.env` and set these three lines (every setting uses the `MANGAVERSE_` prefix):

```
MANGAVERSE_DATABASE_URL=postgresql+psycopg://mangaverse:pick-a-password@localhost:5432/mangaverse
MANGAVERSE_SECRET_KEY=put-a-long-random-string-here
MANGAVERSE_ADMIN_API_KEY=put-a-long-random-string-here
```

4. Create the schema:

```powershell
python -m alembic upgrade head
```

It must print three migrations, 0001, 0002 and 0003, and leave `alembic_version` at `0003`.

5. Start the normal backend:

```powershell
python -m uvicorn app.main:app --host 0.0.0.0 --port 8000
```

6. Or start the gate-test backend:

```powershell
python -m app.gate_test_build --i-authorise-gate-test
```

Without that flag the process refuses to start, on purpose. It serves on `0.0.0.0:8000`; set
`MANGAVERSE_PORT` or `MANGAVERSE_HOST` if you need different ones.

## Let the phone reach the PC (both routes)

1. `ipconfig`: note the IPv4 address of the Wi-Fi adapter, for example `192.168.1.24`.
2. Allow the port once, in an **Administrator** PowerShell:

```powershell
New-NetFirewallRule -DisplayName "MangaVerse 8000" -Direction Inbound -Protocol TCP -LocalPort 8000 -Action Allow -Profile Private
```

3. On the phone: **Profile -> Cloud sync -> server address**, enter `192.168.1.24:8000` (your PC's
   address, port 8000). The app accepts a bare `ip:port` and adds `http://`.
4. Check from the phone's browser: `http://192.168.1.24:8000/health` returns `{"status":"ok"}`. If it
   does not, the firewall or the Wi-Fi network is the problem, not the app. Discover says "could not
   load the catalog" whenever this check fails.

## Troubleshooting

- `ModuleNotFoundError: app` - you are not in the backend folder, or the venv is not active.
- `connection refused` from the phone but fine on the PC - the server is bound to `127.0.0.1`; restart with `--host 0.0.0.0`, or with Docker check that `docker compose ps` shows `api` running with the port mapping `0.0.0.0:8000->8000/tcp`.
- Database password error - `MANGAVERSE_DATABASE_URL` does not match the Postgres user.
- Alembic says "Can't locate revision" - the `alembic` folder was not unzipped with the rest.
- Chapter list empty - MangaDex is slow or blocked; the app shows the error with a Retry.
- Removal endpoint returns 403 - `MANGAVERSE_ADMIN_API_KEY` is empty, which disables the admin routes.
