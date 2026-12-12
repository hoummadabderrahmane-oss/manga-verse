from tests.conftest import auth_headers, register


def test_register_returns_user_and_tokens(client):
    body = register(client, "a1@example.com")
    assert body["user"]["email"] == "a1@example.com"
    assert body["tokens"]["token_type"] == "bearer"
    assert body["tokens"]["expires_in"] == 900
    assert body["tokens"]["access_token"].count(".") == 2


def test_register_stores_argon2_hash_not_plaintext(client, db_session):
    from sqlalchemy import select
    from app.models import User

    register(client, "a2@example.com", "super-secret-passphrase")
    user = db_session.scalar(select(User).where(User.email == "a2@example.com"))
    assert user.password_hash.startswith("$argon2id$")
    assert "super-secret-passphrase" not in user.password_hash


def test_duplicate_email_is_409(client):
    register(client, "dup@example.com")
    r = client.post("/v1/auth/register", json={"email": "dup@example.com", "password": "another-long-password"})
    assert r.status_code == 409
    assert r.json()["error"]["message"]


def test_duplicate_email_is_case_insensitive(client):
    register(client, "Mixed@Example.com")
    r = client.post("/v1/auth/register", json={"email": "mixed@example.com", "password": "another-long-password"})
    assert r.status_code == 409


def test_weak_password_rejected(client):
    r = client.post("/v1/auth/register", json={"email": "weak@example.com", "password": "short"})
    assert r.status_code == 422
    assert r.json()["error"]["code"] == "validation_error"
    assert any(d["field"] == "password" for d in r.json()["error"]["details"])


def test_invalid_email_rejected(client):
    r = client.post("/v1/auth/register", json={"email": "not-an-email", "password": "long-enough-password"})
    assert r.status_code == 422


def test_extra_field_rejected(client):
    r = client.post("/v1/auth/register", json={"email": "x@example.com", "password": "long-enough-password", "is_admin": True})
    assert r.status_code == 422


def test_login_ok(client):
    register(client, "login@example.com", "long-enough-password")
    r = client.post("/v1/auth/login", json={"email": "login@example.com", "password": "long-enough-password"})
    assert r.status_code == 200
    assert r.json()["user"]["email"] == "login@example.com"


def test_login_wrong_password_and_unknown_user_look_identical(client):
    register(client, "same@example.com", "long-enough-password")
    bad = client.post("/v1/auth/login", json={"email": "same@example.com", "password": "wrong-password-here"})
    unknown = client.post("/v1/auth/login", json={"email": "nobody@example.com", "password": "wrong-password-here"})
    assert bad.status_code == unknown.status_code == 401
    assert bad.json() == unknown.json()


def test_me_requires_token(client):
    r = client.get("/v1/auth/me")
    assert r.status_code == 401


def test_me_rejects_garbage_token(client):
    r = client.get("/v1/auth/me", headers={"Authorization": "Bearer not-a-jwt"})
    assert r.status_code == 401


def test_me_returns_owner(client):
    body = register(client, "me@example.com")
    r = client.get("/v1/auth/me", headers=auth_headers(body["tokens"]))
    assert r.status_code == 200
    assert r.json()["email"] == "me@example.com"


def test_refresh_rotates_and_old_token_is_rejected(client):
    body = register(client, "rot@example.com")
    first = body["tokens"]["refresh_token"]
    r = client.post("/v1/auth/refresh", json={"refresh_token": first})
    assert r.status_code == 200
    second = r.json()["refresh_token"]
    assert second != first
    again = client.post("/v1/auth/refresh", json={"refresh_token": first})
    assert again.status_code == 401


def test_refresh_reuse_revokes_whole_family(client):
    body = register(client, "fam@example.com")
    first = body["tokens"]["refresh_token"]
    second = client.post("/v1/auth/refresh", json={"refresh_token": first}).json()["refresh_token"]
    # replay the used token -> family revoked
    assert client.post("/v1/auth/refresh", json={"refresh_token": first}).status_code == 401
    # the newest token in the same family is now dead too
    assert client.post("/v1/auth/refresh", json={"refresh_token": second}).status_code == 401


def test_logout_revokes_family(client):
    body = register(client, "out@example.com")
    rt = body["tokens"]["refresh_token"]
    assert client.post("/v1/auth/logout", json={"refresh_token": rt}).status_code == 204
    assert client.post("/v1/auth/refresh", json={"refresh_token": rt}).status_code == 401


def test_login_rate_limited(client):
    from app.config import get_settings

    s = get_settings()
    register(client, "rl@example.com", "long-enough-password")
    codes = []
    for _ in range(s.login_rate_limit + 1):
        codes.append(client.post("/v1/auth/login", json={"email": "rl@example.com", "password": "wrong-password-x"}).status_code)
    assert 429 in codes
    assert codes[-1] == 429
