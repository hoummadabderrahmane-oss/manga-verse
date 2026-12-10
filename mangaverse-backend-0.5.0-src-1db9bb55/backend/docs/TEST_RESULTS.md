# Backend test results (Phase 3)

Environment: Linux, Python 3.10.12. No Docker, no Redis server installed.

## pytest: 46 tests, 46 passed

```
$ cd backend && python3 -m pytest -q
46 passed
```

The suite is not mocked at the database level. `tests/conftest.py` starts a **real PostgreSQL**
server (`pgserver` ships the PostgreSQL binaries) in a temporary data directory, runs
`alembic upgrade head` against it, and points the app at it. Requests go through FastAPI's
`TestClient`, so routing, dependencies, validation, serialisation and SQL all execute.

Redis is the one substitution: `fakeredis` stands in for the real thing because no Redis server is
installed here. The rate limiter's logic is exercised; its network behaviour against a real Redis
is not.

Coverage by file:

- `test_auth.py` (16): register, argon2id hash actually stored, duplicate email 409 (also
  case-insensitive), weak password and bad email 422, extra field rejected, login, identical
  response for unknown user and wrong password, `/me` auth required, refresh rotation, refresh
  reuse revoking the family, logout, login rate limit.
- `test_catalogue.py` (5): admin key required and validated, auth required, list/get/chapters,
  search, LIKE wildcards stripped.
- `test_userdata.py` (9): library put/get/delete, shelf validation, stale write 409, future
  timestamp 422, progress CRUD, download metadata CRUD, path/body id mismatch, per-user isolation.
- `test_sync.py` (11): push then pull on a second device, tombstone propagation, stale push is a
  conflict, newer push wins, identical replay does not bump `server_seq`, future timestamp
  rejected, cursor monotonic with paging, per-user isolation, 500-item batch cap, download
  tombstones.
- `test_schema_matches_models.py` (1): Alembic autogenerate comparison - the hand-written
  migration and the SQLAlchemy models produce zero differences.
- `test_ops.py` (4): health, request-id echo, error shape on 404, OpenAPI served.

## Live smoke run (not part of pytest)

A script started the same real PostgreSQL, ran `alembic upgrade head`, seeded the sample
catalogue, launched **uvicorn** on 127.0.0.1 and drove it over HTTP:

```
health: {'status': 'ok'}
register: 201
me: {'id': '7211...', 'email': 'live@example.com'}
manga total: 16
login (redis down, must still work): 200
sync push: 200 cursor 3 lib 1 prog 1 dl 1
second device pull: 1 1 1
stale push conflicts: [{'entity': 'library', 'key': 't01', 'reason': 'server has a newer or equal version'}]
docs: 200   admin key required: 403
```

That run also proved the JSON request log and the fail-open rate limiter (Redis pointed at a dead
port, login still worked).

## Not verified

- `docker-compose.yml` was never launched: Docker is not installed in this environment. The YAML
  was parsed and its services checked (`db`, `redis`, `migrate`, `api`), nothing more.
- No deployment. There is no hosted server.
- No phone has ever talked to this backend.
