import time

from tests.conftest import auth_headers, register


def now_ms():
    return int(time.time() * 1000)


def test_library_requires_auth(client):
    assert client.get("/v1/library").status_code == 401
    assert client.put("/v1/library/t01", json={"shelf": "Reading"}).status_code == 401


def test_library_put_get_delete(client):
    h = auth_headers(register(client, "lib1@example.com")["tokens"])
    put = client.put("/v1/library/t01", json={"shelf": "Reading"}, headers=h)
    assert put.status_code == 200, put.text
    assert put.json()["shelf"] == "Reading"
    assert put.json()["server_seq"] > 0

    assert [i["manga_id"] for i in client.get("/v1/library", headers=h).json()] == ["t01"]

    assert client.delete("/v1/library/t01", headers=h).status_code == 204
    assert client.get("/v1/library", headers=h).json() == []
    assert client.delete("/v1/library/t01", headers=h).status_code == 404


def test_library_bad_shelf_is_validation_error(client):
    h = auth_headers(register(client, "lib2@example.com")["tokens"])
    r = client.put("/v1/library/t01", json={"shelf": "Nonsense"}, headers=h)
    assert r.status_code == 422
    assert r.json()["error"]["code"] == "validation_error"


def test_library_stale_write_conflicts(client):
    h = auth_headers(register(client, "lib3@example.com")["tokens"])
    t = now_ms()
    assert client.put("/v1/library/t01", json={"shelf": "Reading", "updated_at": t}, headers=h).status_code == 200
    stale = client.put("/v1/library/t01", json={"shelf": "Completed", "updated_at": t - 1000}, headers=h)
    assert stale.status_code == 409
    assert client.get("/v1/library", headers=h).json()[0]["shelf"] == "Reading"


def test_library_future_timestamp_rejected(client):
    h = auth_headers(register(client, "lib4@example.com")["tokens"])
    r = client.put("/v1/library/t01", json={"shelf": "Reading", "updated_at": now_ms() + 60 * 60 * 1000}, headers=h)
    assert r.status_code == 422
    assert "future" in r.json()["error"]["message"]


def test_progress_crud(client):
    h = auth_headers(register(client, "prog1@example.com")["tokens"])
    r = client.put("/v1/progress/t01", json={"chapter_number": 3, "page": 7, "total_pages": 20}, headers=h)
    assert r.status_code == 200
    assert r.json()["page"] == 7
    assert client.get("/v1/progress/t01", headers=h).json()["chapter_number"] == 3
    assert len(client.get("/v1/progress", headers=h).json()) == 1
    assert client.get("/v1/progress/nope", headers=h).status_code == 404


def test_download_metadata_crud(client):
    h = auth_headers(register(client, "dl1@example.com")["tokens"])
    body = {"id": "dl-1", "manga_id": "t01", "chapter_number": 2, "state": "Completed",
            "progress": 1.0, "size_mb": 42.5, "updated_at": now_ms()}
    r = client.put("/v1/downloads/dl-1", json=body, headers=h)
    assert r.status_code == 200, r.text
    assert r.json()["size_mb"] == 42.5
    assert [d["id"] for d in client.get("/v1/downloads", headers=h).json()] == ["dl-1"]
    assert client.delete("/v1/downloads/dl-1", headers=h).status_code == 204
    assert client.get("/v1/downloads", headers=h).json() == []


def test_download_path_id_must_match_body(client):
    h = auth_headers(register(client, "dl2@example.com")["tokens"])
    body = {"id": "dl-a", "manga_id": "t01", "chapter_number": 1, "state": "Queued",
            "progress": 0, "size_mb": 0, "updated_at": now_ms()}
    assert client.put("/v1/downloads/dl-b", json=body, headers=h).status_code == 422


def test_users_cannot_see_each_others_data(client):
    a = auth_headers(register(client, "iso-a@example.com")["tokens"])
    b = auth_headers(register(client, "iso-b@example.com")["tokens"])
    client.put("/v1/library/t01", json={"shelf": "Reading"}, headers=a)
    client.put("/v1/progress/t01", json={"chapter_number": 5, "page": 1, "total_pages": 9}, headers=a)
    client.put("/v1/downloads/dl-x", json={"id": "dl-x", "manga_id": "t01", "chapter_number": 1, "state": "Completed",
                                          "progress": 1.0, "size_mb": 3.0, "updated_at": now_ms()}, headers=a)

    assert client.get("/v1/library", headers=b).json() == []
    assert client.get("/v1/progress", headers=b).json() == []
    assert client.get("/v1/downloads", headers=b).json() == []
    assert client.delete("/v1/library/t01", headers=b).status_code == 404
    assert len(client.get("/v1/library", headers=a).json()) == 1
