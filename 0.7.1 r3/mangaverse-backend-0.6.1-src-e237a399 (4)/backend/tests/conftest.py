import os
import pathlib
import tempfile

import fakeredis
import pgserver
import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine

BACKEND = pathlib.Path(__file__).resolve().parents[1]


@pytest.fixture(scope="session")
def pg():
    """A real PostgreSQL server (pgserver bundles the binaries) in a throwaway data directory."""
    data_dir = tempfile.mkdtemp(prefix="mvpg-")
    srv = pgserver.get_server(data_dir)
    try:
        yield srv
    finally:
        srv.cleanup()


@pytest.fixture(scope="session")
def engine(pg):
    url = pg.get_uri()  # postgresql://postgres:@/postgres?host=/tmp/...
    if url.startswith("postgresql://"):
        url = "postgresql+psycopg://" + url[len("postgresql://"):]
    eng = create_engine(url, future=True)
    from alembic import command
    from alembic.config import Config

    cfg = Config(str(BACKEND / "alembic.ini"))
    cfg.set_main_option("script_location", str(BACKEND / "alembic"))
    cfg.set_main_option("sqlalchemy.url", url)
    command.upgrade(cfg, "head")
    yield eng
    eng.dispose()


@pytest.fixture()
def client(engine, monkeypatch):
    from app import redis_client
    from app.db import set_engine_for_tests

    fake = fakeredis.FakeRedis(decode_responses=True)
    redis_client.set_redis_for_tests(fake)
    set_engine_for_tests(engine)
    from app.main import create_app

    app = create_app()
    with TestClient(app) as c:
        yield c
    fake.flushall()


@pytest.fixture()
def db_session(engine):
    from sqlalchemy.orm import sessionmaker
    return sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)()


def register(client, email="reader@example.com", password="correct-horse-battery"):
    r = client.post("/v1/auth/register", json={"email": email, "password": password})
    assert r.status_code == 201, r.text
    return r.json()


def auth_headers(tokens):
    return {"Authorization": f"Bearer {tokens['access_token']}"}
