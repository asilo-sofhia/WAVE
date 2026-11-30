"""Admin enrolment requests and their ID cards, carried by the server (CONTRACT §4 "Admin requests", §6).

The server only carries them: a request holds no secrets (a name, a place id and a public key), and an ID card is
signed offline by the owner's root key and only works with the private key that never leaves the admin's phone.
So the phone uploads its request, the owner approves it on their laptop exactly as before, and the phone picks up
its ID card. Every ID card is checked against the root keys before it is stored, and again by the phone.

A request's id is derived from its public key (`request_id`), so the phone can ask for its own ID card without
keeping anything from the upload.
"""
from __future__ import annotations

import datetime as dt
import hashlib
import json
import threading
from dataclasses import dataclass, replace
from typing import Protocol

from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

from signing import wave_sign as ws

from .places import StorageUnavailable

MAX_REQUEST_BYTES = 4 * 1024
#: At most this many requests wait for the owner at once, so a flood of junk can't fill the database.
MAX_PENDING = 500
#: How far an owner sign-in's time may be from the server's clock.
OWNER_AUTH_WINDOW = dt.timedelta(minutes=5)
OWNER_DOMAIN = ws.OWNER_DOMAIN
OWNER_SCHEME = ws.OWNER_SCHEME

PENDING = "PENDING"
CERTIFIED = "CERTIFIED"
REJECTED = "REJECTED"

RECEIVED = "RECEIVED"
TOO_MANY = "TOO_MANY"
NOT_FOUND = "NOT_FOUND"
WRONG_REQUEST = "WRONG_REQUEST"
OWNER_ONLY = "OWNER_ONLY"


def request_id_for(admin_public_key_b64url: str) -> str:
    """First 32 hex characters of SHA-256 over the admin key's SPKI DER bytes (the decoded admin_public_key)."""
    return hashlib.sha256(ws.b64u_decode(admin_public_key_b64url)).hexdigest()[:32]


def _now_text(now: dt.datetime) -> str:
    return now.astimezone(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


@dataclass(frozen=True)
class AdminRequestRecord:
    request_id: str
    request: str
    admin_name: str
    place_id: str
    status: str
    cert: str | None
    #: ISO UTC with "Z".
    received_at: str

    def for_phone(self) -> dict:
        """What the phone sees: the status, plus the ID card once certified."""
        return {"status": self.status, **({"cert": self.cert} if self.status == CERTIFIED else {})}

    def for_owner(self) -> dict:
        return {"request_id": self.request_id, "admin_name": self.admin_name, "place_id": self.place_id,
                "status": self.status, "received_at": self.received_at, "request": self.request}


class AdminRequestStore(Protocol):
    kind: str

    def add(self, record: AdminRequestRecord) -> str:
        """RECEIVED (new or already there: the stored one is kept) or TOO_MANY."""

    def get(self, request_id: str) -> AdminRequestRecord | None: ...

    def pending(self) -> list[AdminRequestRecord]:
        """Requests waiting for the owner, oldest first."""

    def certify(self, request_id: str, cert: str) -> bool:
        """Stores the ID card; False if there is no such request."""

    def reject(self, request_id: str) -> bool:
        """Marks a waiting request as declined; False if there is no such request or it was already certified."""


class MemoryAdminRequestStore:
    """For tests and local runs. Everything is lost when the server stops."""

    kind = "memory"

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._records: dict[str, AdminRequestRecord] = {}

    def add(self, record: AdminRequestRecord) -> str:
        with self._lock:
            if record.request_id in self._records:
                return RECEIVED
            if sum(1 for r in self._records.values() if r.status == PENDING) >= MAX_PENDING:
                return TOO_MANY
            self._records[record.request_id] = record
            return RECEIVED

    def get(self, request_id: str) -> AdminRequestRecord | None:
        with self._lock:
            return self._records.get(request_id)

    def pending(self) -> list[AdminRequestRecord]:
        with self._lock:
            return sorted((r for r in self._records.values() if r.status == PENDING), key=lambda r: r.received_at)

    def certify(self, request_id: str, cert: str) -> bool:
        with self._lock:
            old = self._records.get(request_id)
            if old is None:
                return False
            self._records[request_id] = replace(old, status=CERTIFIED, cert=cert)
            return True

    def reject(self, request_id: str) -> bool:
        with self._lock:
            old = self._records.get(request_id)
            if old is None or old.status == CERTIFIED:
                return False
            self._records[request_id] = replace(old, status=REJECTED)
            return True


def read_request(body: bytes, now: dt.datetime) -> tuple[str, AdminRequestRecord | None]:
    """(VALID, record) or (MALFORMED, None) for an uploaded `{"request": "WAVEREQ:1:..."}`. Never raises."""
    try:
        raw = json.loads(body.decode("utf-8"))
        text = raw.get("request") if isinstance(raw, dict) else None
        if not isinstance(text, str):
            return ws.MALFORMED, None
        fields = ws.parse_admin_request(text)
        return ws.VALID, AdminRequestRecord(
            request_id=request_id_for(fields["admin_public_key"]), request=text.strip(),
            admin_name=fields["admin_name"], place_id=fields["place_id"], status=PENDING, cert=None,
            received_at=_now_text(now),
        )
    except Exception:  # noqa: BLE001 - uploads come from anyone; junk is just MALFORMED
        return ws.MALFORMED, None


def check_cert_for(request_id: str, body: bytes, root_keys: dict[str, Ed25519PublicKey],
                   now: dt.datetime) -> tuple[str, str | None]:
    """(VALID, cert text) when the body holds an ID card that is valid now and was made for this request's key."""
    try:
        raw = json.loads(body.decode("utf-8"))
        text = raw.get("cert") if isinstance(raw, dict) else None
        if not isinstance(text, str):
            return ws.MALFORMED, None
        result, cert = ws.verify_cert(text, root_keys, at=now)
        if result != ws.VALID:
            return result, None
        if request_id_for(cert["admin_public_key"]) != request_id:
            return WRONG_REQUEST, None
        return ws.VALID, text.strip()
    except Exception:  # noqa: BLE001
        return ws.MALFORMED, None


def owner_token(root_key_id: str, root_key, now: dt.datetime) -> str:
    """Same as wave_sign.owner_token (the owner's laptop makes it; kept here for tests)."""
    return ws.owner_token(root_key_id, root_key, now)


def is_owner(header: str | None, root_keys: dict[str, Ed25519PublicKey], now: dt.datetime) -> bool:
    """True when the header is signed by a root key within [OWNER_AUTH_WINDOW] of now. Never raises."""
    try:
        scheme, _, value = (header or "").partition(" ")
        if scheme != OWNER_SCHEME:
            return False
        key_id, seconds, signature = value.strip().split(".")
        key = root_keys.get(key_id)
        if key is None or not seconds.isdigit():
            return False
        signed_at = dt.datetime.fromtimestamp(int(seconds), dt.timezone.utc)
        if abs(now - signed_at) > OWNER_AUTH_WINDOW:
            return False
        return ws.verify_raw(key, ws.b64u_decode(signature), OWNER_DOMAIN + f"{key_id}.{seconds}".encode("ascii"))
    except Exception:  # noqa: BLE001
        return False


__all__ = ["StorageUnavailable"]
