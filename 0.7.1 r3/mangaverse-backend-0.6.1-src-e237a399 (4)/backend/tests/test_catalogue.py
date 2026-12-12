from tests.conftest import auth_headers, register


def _seed(client, headers, items):
    r = client.put("/v1/admin/manga", json=items, headers=headers)
    assert r.status_code == 204, r.text


def test_admin_endpoint_requires_key(client):
    body = register(client, "cat1@example.com")
    r = client.put("/v1/admin/manga", json=[{"id": "t01", "title": "X"}], headers=auth_headers(body["tokens"]))
    assert r.status_code == 403


def test_admin_endpoint_wrong_key(client):
    r = client.put("/v1/admin/manga", json=[{"id": "t01", "title": "X"}], headers={"X-Admin-Key": "nope"})
    assert r.status_code == 403


def test_catalogue_requires_auth(client):
    assert client.get("/v1/manga").status_code == 401


def test_catalogue_list_get_and_chapters(client, monkeypatch):
    from app.config import get_settings

    monkeypatch.setattr(get_settings(), "admin_api_key", "test-admin-key")
    admin = {"X-Admin-Key": "test-admin-key"}
    _seed(client, admin, [
        {"id": "t01", "title": "The Lost Crown", "genres": ["Fantasy", "Drama"], "chapter_count": 12, "is_sample": True},
        {"id": "t02", "title": "Ashfall Requiem", "genres": ["Action"], "chapter_count": 3, "is_sample": True},
    ])
    assert client.put("/v1/admin/manga/t01/chapters",
                      json=[{"number": 1, "title": "Arrival", "page_count": 18}, {"number": 2, "page_count": 20}],
                      headers=admin).status_code == 204

    tok = register(client, "cat2@example.com")["tokens"]
    h = auth_headers(tok)
    listing = client.get("/v1/manga", headers=h)
    assert listing.status_code == 200
    assert listing.json()["total"] >= 2
    assert {"id", "title", "genres", "chapter_count", "is_sample"} <= set(listing.json()["items"][0])

    one = client.get("/v1/manga/t01", headers=h)
    assert one.status_code == 200
    assert one.json()["genres"] == ["Fantasy", "Drama"]

    ch = client.get("/v1/manga/t01/chapters", headers=h)
    assert ch.status_code == 200
    assert [c["number"] for c in ch.json()["items"]] == [2, 1]

    assert client.get("/v1/manga/nope", headers=h).status_code == 404
    assert client.get("/v1/manga/nope/chapters", headers=h).status_code == 404


def test_catalogue_search(client, monkeypatch):
    from app.config import get_settings

    monkeypatch.setattr(get_settings(), "admin_api_key", "k2")
    admin = {"X-Admin-Key": "k2"}
    _seed(client, admin, [{"id": "t07", "title": "Shadow Realm"}, {"id": "t12", "title": "Eternal Bloom"}])
    h = auth_headers(register(client, "cat3@example.com")["tokens"])
    r = client.get("/v1/manga", params={"q": "shadow"}, headers=h)
    assert r.status_code == 200
    assert [i["id"] for i in r.json()["items"]] == ["t07"]
    # LIKE wildcards in the query are stripped, not executed
    r = client.get("/v1/manga", params={"q": "%"}, headers=h)
    assert r.status_code == 200
    assert r.json()["total"] >= 2
