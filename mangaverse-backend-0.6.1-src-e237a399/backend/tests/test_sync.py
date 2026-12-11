import time

from tests.conftest import auth_headers, register


def now_ms():
    return int(time.time() * 1000)


def sync(client, h, **body):
    payload = {"device_id": "dev-a", "cursor": 0, "library": [], "progress": [], "downloads": []}
    payload.update(body)
    r = client.post("/v1/sync", json=payload, headers=h)
    assert r.status_code == 200, r.text
    return r.json()


def lib(manga_id, shelf, updated_at, deleted=False, added_at=None):
    return {"manga_id": manga_id, "shelf": shelf, "added_at": added_at or updated_at,
            "updated_at": updated_at, "deleted": deleted}


def test_sync_requires_auth(client):
    r = client.post("/v1/sync", json={"device_id": "dev-a", "cursor": 0})
    assert r.status_code == 401


def test_push_then_pull_on_second_device(client):
    a = auth_headers(register(client, "s1@example.com")["tokens"])
    t = now_ms()
    out = sync(client, a, device_id="phone", library=[lib("t01", "Reading", t)])
    assert out["conflicts"] == [] and out["rejected"] == []
    assert [i["manga_id"] for i in out["library"]] == ["t01"]
    assert out["cursor"] > 0

    b = sync(client, a, device_id="tablet", cursor=0)
    assert [i["manga_id"] for i in b["library"]] == ["t01"]
    assert b["library"][0]["shelf"] == "Reading"


def test_tombstone_propagates_to_second_device(client):
    h = auth_headers(register(client, "s2@example.com")["tokens"])
    t = now_ms()
    first = sync(client, h, device_id="phone", library=[lib("t01", "Reading", t)])
    cursor = first["cursor"]
    second = sync(client, h, device_id="phone", cursor=cursor, library=[lib("t01", "Reading", t + 5000, deleted=True)])
    assert second["library"][0]["deleted"] is True
    assert second["cursor"] > cursor

    fresh = sync(client, h, device_id="tablet", cursor=0)
    assert fresh["library"][0]["deleted"] is True


def test_last_write_wins_stale_push_is_a_conflict(client):
    h = auth_headers(register(client, "s3@example.com")["tokens"])
    t = now_ms()
    sync(client, h, device_id="phone", library=[lib("t01", "Reading", t)])
    out = sync(client, h, device_id="tablet", library=[lib("t01", "Completed", t - 60_000)])
    assert len(out["conflicts"]) == 1
    assert out["conflicts"][0]["entity"] == "library"
    assert out["conflicts"][0]["key"] == "t01"
    assert out["library"][0]["shelf"] == "Reading"


def test_newer_push_wins(client):
    h = auth_headers(register(client, "s4@example.com")["tokens"])
    t = now_ms()
    sync(client, h, device_id="phone", library=[lib("t01", "Reading", t)])
    out = sync(client, h, device_id="tablet", library=[lib("t01", "Completed", t + 10_000)])
    assert out["conflicts"] == []
    assert out["library"][0]["shelf"] == "Completed"


def test_identical_replay_is_idempotent_and_does_not_bump_seq(client):
    h = auth_headers(register(client, "s5@example.com")["tokens"])
    t = now_ms()
    first = sync(client, h, device_id="phone", library=[lib("t01", "Reading", t)])
    seq = first["library"][0]["server_seq"]
    again = sync(client, h, device_id="phone", library=[lib("t01", "Reading", t)])
    assert again["conflicts"] == [] and again["rejected"] == []
    assert again["library"][0]["server_seq"] == seq


def test_future_timestamp_rejected(client):
    h = auth_headers(register(client, "s6@example.com")["tokens"])
    out = sync(client, h, device_id="phone", progress=[{"manga_id": "t01", "chapter_number": 1, "page": 1,
                                                        "total_pages": 10, "updated_at": now_ms() + 3_600_000}])
    assert out["rejected"] and out["rejected"][0]["entity"] == "progress"
    assert out["progress"] == []


def test_cursor_is_monotonic_and_paging_works(client, monkeypatch):
    from app.config import get_settings

    monkeypatch.setattr(get_settings(), "sync_page_size", 2)
    h = auth_headers(register(client, "s7@example.com")["tokens"])
    t = now_ms()
    sync(client, h, device_id="phone", library=[lib(f"t0{i}", "Reading", t + i) for i in range(1, 6)])

    seen, cursor, pages = [], 0, 0
    while True:
        out = sync(client, h, device_id="tablet", cursor=cursor)
        pages += 1
        assert out["cursor"] >= cursor
        cursor = out["cursor"]
        seen += [i["manga_id"] for i in out["library"]]
        if not out["has_more"]:
            break
        assert pages < 10
    assert sorted(seen) == ["t01", "t02", "t03", "t04", "t05"]
    assert pages >= 3


def test_sync_is_per_user(client):
    a = auth_headers(register(client, "s8-a@example.com")["tokens"])
    b = auth_headers(register(client, "s8-b@example.com")["tokens"])
    t = now_ms()
    sync(client, a, device_id="phone", library=[lib("t01", "Reading", t)])
    out = sync(client, b, device_id="phone", cursor=0)
    assert out["library"] == [] and out["cursor"] == 0


def test_sync_validation_caps_batch(client):
    h = auth_headers(register(client, "s9@example.com")["tokens"])
    too_many = [lib(f"m{i}", "Reading", 1) for i in range(501)]
    r = client.post("/v1/sync", json={"device_id": "d", "cursor": 0, "library": too_many}, headers=h)
    assert r.status_code == 422


def test_downloads_sync_with_tombstones(client):
    h = auth_headers(register(client, "s10@example.com")["tokens"])
    t = now_ms()
    dl = {"id": "dl-1", "manga_id": "t01", "chapter_number": 1, "state": "Completed",
          "progress": 1.0, "size_mb": 12.0, "updated_at": t, "deleted": False}
    out = sync(client, h, device_id="phone", downloads=[dl])
    assert out["downloads"][0]["id"] == "dl-1"
    dl2 = dict(dl, updated_at=t + 1000, deleted=True)
    out2 = sync(client, h, device_id="phone", cursor=out["cursor"], downloads=[dl2])
    assert out2["downloads"][0]["deleted"] is True
