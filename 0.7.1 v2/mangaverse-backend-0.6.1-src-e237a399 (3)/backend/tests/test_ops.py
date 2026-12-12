def test_health(client):
    r = client.get("/health")
    assert r.status_code == 200
    assert r.json() == {"status": "ok"}


def test_request_id_header_echoed(client):
    r = client.get("/health", headers={"x-request-id": "abc123"})
    assert r.headers["x-request-id"] == "abc123"


def test_unknown_route_uses_error_shape(client):
    r = client.get("/v1/does-not-exist")
    assert r.status_code == 404
    assert set(r.json()["error"]) >= {"code", "message"}


def test_openapi_is_served(client):
    r = client.get("/openapi.json")
    assert r.status_code == 200
    paths = r.json()["paths"]
    for p in ("/v1/auth/register", "/v1/auth/login", "/v1/auth/refresh", "/v1/sync", "/v1/library/{manga_id}"):
        assert p in paths
