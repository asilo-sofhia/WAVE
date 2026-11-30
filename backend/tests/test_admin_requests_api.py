"""Tests for admin requests (CONTRACT §4 "Admin requests"): the phone sends its request, the owner lists and
approves it, and the phone picks up its ID card. Run from backend/."""
import datetime as dt
import json
import sys
from pathlib import Path

import pytest

pytest.importorskip("fastapi", reason="server tests need requirements-server.txt")
from cryptography.hazmat.primitives.asymmetric import ec  # noqa: E402
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

BACKEND = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND))
sys.path.insert(0, str(Path(__file__).resolve().parent))
from server import admin_requests as ar  # noqa: E402
from server.main import create_app  # noqa: E402
from server.places import MemoryPlaceStore, StorageUnavailable  # noqa: E402
from signing import wave_sign as ws  # noqa: E402
from test_places import ROOT_ID  # noqa: E402
from test_places_api import settings_for  # noqa: E402


@pytest.fixture()
def root():
    return Ed25519PrivateKey.generate()


def client(settings, store=None) -> TestClient:
    return TestClient(create_app(settings, place_store=MemoryPlaceStore(), request_store=store or ar.MemoryAdminRequestStore()))


def new_request(name="Ana Cruz", place="testplace"):
    key = ec.generate_private_key(ec.SECP256R1())
    return key, ws.make_admin_request(name, place, key.public_key())


def owner_header(root, at=None):
    return {"Authorization": ar.owner_token(ROOT_ID, root, at or dt.datetime.now(dt.timezone.utc))}


def send(c, text):
    return c.post("/v1/admin-requests", content=json.dumps({"request": text}), headers={"Content-Type": "application/json"})


def test_request_id_is_the_key_hash():
    _, text = new_request()
    fields = ws.parse_admin_request(text)
    rid = ar.request_id_for(fields["admin_public_key"])
    assert len(rid) == 32 and all(ch in "0123456789abcdef" for ch in rid)


def test_full_flow_send_list_approve_pick_up(tmp_path, root):
    _, text = new_request()
    with client(settings_for(tmp_path, root)) as c:
        r = send(c, text)
        assert r.status_code == 200 and r.json()["result"] == "RECEIVED"
        rid = r.json()["request_id"]
        assert r.headers["cache-control"] == "no-store"

        assert c.get(f"/v1/admin-requests/{rid}").json() == {"status": "PENDING"}

        listed = c.get("/v1/admin-requests", headers=owner_header(root)).json()["requests"]
        assert [(x["request_id"], x["admin_name"], x["place_id"], x["status"]) for x in listed] == \
            [(rid, "Ana Cruz", "testplace", "PENDING")]
        assert listed[0]["request"] == text

        cert = ws.certify_admin(ws.parse_admin_request(listed[0]["request"]), "testplace", "Test Place", 30, ROOT_ID, root)
        r = c.post(f"/v1/admin-requests/{rid}/cert", content=json.dumps({"cert": cert}))
        assert r.status_code == 200 and r.json()["result"] == "STORED"

        assert c.get(f"/v1/admin-requests/{rid}").json() == {"status": "CERTIFIED", "cert": cert}
        # Approved requests leave the owner's list.
        assert c.get("/v1/admin-requests", headers=owner_header(root)).json()["requests"] == []


def test_sending_twice_keeps_one_request(tmp_path, root):
    _, text = new_request()
    with client(settings_for(tmp_path, root)) as c:
        a, b = send(c, text).json(), send(c, text).json()
        assert a == b
        assert len(c.get("/v1/admin-requests", headers=owner_header(root)).json()["requests"]) == 1


def test_unknown_request_is_404(tmp_path, root):
    with client(settings_for(tmp_path, root)) as c:
        r = c.get("/v1/admin-requests/" + "0" * 32)
        assert r.status_code == 404 and r.json()["result"] == "NOT_FOUND"


@pytest.mark.parametrize("body", [b"", b"[]", b'{"request": 5}', b'{"request": "WAVEREQ:1:junk"}', b'{"request": "hello"}'])
def test_junk_requests_are_malformed(tmp_path, root, body):
    with client(settings_for(tmp_path, root)) as c:
        r = c.post("/v1/admin-requests", content=body)
        assert r.status_code == 400 and r.json()["result"] == "MALFORMED"


def test_too_large_request(tmp_path, root):
    with client(settings_for(tmp_path, root)) as c:
        r = c.post("/v1/admin-requests", content=b"x" * (ar.MAX_REQUEST_BYTES + 1))
        assert r.status_code == 413 and r.json()["result"] == "TOO_LARGE"


def test_owner_list_needs_a_root_signed_sign_in(tmp_path, root):
    other = Ed25519PrivateKey.generate()
    with client(settings_for(tmp_path, root)) as c:
        assert c.get("/v1/admin-requests").status_code == 401
        assert c.get("/v1/admin-requests", headers=owner_header(other)).status_code == 401
        old = dt.datetime.now(dt.timezone.utc) - dt.timedelta(minutes=10)
        assert c.get("/v1/admin-requests", headers=owner_header(root, at=old)).status_code == 401
        assert c.get("/v1/admin-requests", headers={"Authorization": "Bearer x"}).status_code == 401
        assert c.get("/v1/admin-requests", headers=owner_header(root)).status_code == 200


def test_card_for_another_phone_is_refused(tmp_path, root):
    _, text = new_request()
    _, other_text = new_request()
    with client(settings_for(tmp_path, root)) as c:
        rid = send(c, text).json()["request_id"]
        wrong = ws.certify_admin(ws.parse_admin_request(other_text), "testplace", "Test Place", 30, ROOT_ID, root)
        r = c.post(f"/v1/admin-requests/{rid}/cert", content=json.dumps({"cert": wrong}))
        assert r.status_code == 403 and r.json()["result"] == "WRONG_REQUEST"
        assert c.get(f"/v1/admin-requests/{rid}").json() == {"status": "PENDING"}


def test_card_not_signed_by_a_root_key_is_refused(tmp_path, root):
    _, text = new_request()
    fake_root = Ed25519PrivateKey.generate()
    with client(settings_for(tmp_path, root)) as c:
        rid = send(c, text).json()["request_id"]
        forged = ws.certify_admin(ws.parse_admin_request(text), "testplace", "Test Place", 30, ROOT_ID, fake_root)
        r = c.post(f"/v1/admin-requests/{rid}/cert", content=json.dumps({"cert": forged}))
        assert r.status_code == 403 and r.json()["result"] == "BAD_SIGNATURE"


def test_card_for_unknown_request_is_404(tmp_path, root):
    _, text = new_request()
    with client(settings_for(tmp_path, root)) as c:
        cert = ws.certify_admin(ws.parse_admin_request(text), "testplace", "Test Place", 30, ROOT_ID, root)
        rid = ar.request_id_for(ws.parse_admin_request(text)["admin_public_key"])
        r = c.post(f"/v1/admin-requests/{rid}/cert", content=json.dumps({"cert": cert}))
        assert r.status_code == 404


def test_owner_can_decline(tmp_path, root):
    _, text = new_request()
    with client(settings_for(tmp_path, root)) as c:
        rid = send(c, text).json()["request_id"]
        assert c.post(f"/v1/admin-requests/{rid}/reject").status_code == 401  # owner only
        r = c.post(f"/v1/admin-requests/{rid}/reject", headers=owner_header(root))
        assert r.status_code == 200 and r.json()["result"] == "REJECTED"
        assert c.get(f"/v1/admin-requests/{rid}").json() == {"status": "REJECTED"}


def test_requests_are_off_without_root_keys(tmp_path):
    _, text = new_request()
    with client(settings_for(tmp_path)) as c:
        r = send(c, text)
        assert r.status_code == 503 and r.json()["result"] == "UPLOADS_OFF"


def test_queue_is_capped(tmp_path, root, monkeypatch):
    monkeypatch.setattr(ar, "MAX_PENDING", 2)
    with client(settings_for(tmp_path, root)) as c:
        assert send(c, new_request()[1]).json()["result"] == "RECEIVED"
        assert send(c, new_request()[1]).json()["result"] == "RECEIVED"
        r = send(c, new_request()[1])
        assert r.status_code == 503 and r.json()["result"] == "TOO_MANY"


class BrokenStore(ar.MemoryAdminRequestStore):
    def add(self, record):
        raise StorageUnavailable("database error (OperationalError)")

    def get(self, request_id):
        raise StorageUnavailable("database error (OperationalError)")


def test_database_down(tmp_path, root):
    _, text = new_request()
    with client(settings_for(tmp_path, root), store=BrokenStore()) as c:
        assert send(c, text).json()["result"] == "STORAGE_UNAVAILABLE"
        assert c.get("/v1/admin-requests/" + "0" * 32).status_code == 503
