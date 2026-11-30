"""Admin requests in Supabase Postgres (used when DATABASE_URL is set). Same rules as places_pg: row-level
security on with no policies (Supabase's public API can't touch the table), short connections, and database
errors become StorageUnavailable without the URL."""
from __future__ import annotations

from .admin_requests import CERTIFIED, MAX_PENDING, PENDING, RECEIVED, REJECTED, TOO_MANY, AdminRequestRecord
from .places_pg import PostgresPlaceStore

SCHEMA = """
create table if not exists wave_admin_requests (
  request_id text primary key,
  request text not null,
  admin_name text not null,
  place_id text not null,
  status text not null,
  cert text,
  received_at timestamptz not null
);
alter table wave_admin_requests enable row level security;
"""

COLUMNS = ("request_id", "request", "admin_name", "place_id", "status", "cert")
SELECT = f"""select {", ".join(COLUMNS)}, to_char(received_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')
from wave_admin_requests"""

# Adds the request only while fewer than MAX_PENDING wait; an existing request (same key) is kept as it is.
ADD = f"""
insert into wave_admin_requests (request_id, request, admin_name, place_id, status, received_at)
select %s, %s, %s, %s, '{PENDING}', %s
where (select count(*) from wave_admin_requests where status = '{PENDING}') < {MAX_PENDING}
on conflict (request_id) do nothing
returning request_id
"""


class PostgresAdminRequestStore(PostgresPlaceStore):
    """Reuses the place store's connection handling; only the table and queries differ."""

    kind = "postgres"

    def _run(self, work):
        def with_schema(conn):
            if not getattr(self, "_requests_schema_ready", False):
                conn.execute(SCHEMA)
                self._requests_schema_ready = True
            return work(conn)

        return super()._run(with_schema)

    def add(self, record: AdminRequestRecord) -> str:
        def work(conn):
            if conn.execute(SELECT + " where request_id = %s", (record.request_id,)).fetchone():
                return RECEIVED
            added = conn.execute(ADD, (record.request_id, record.request, record.admin_name, record.place_id,
                                       record.received_at)).fetchone()
            if added:
                return RECEIVED
            # Not added: either another upload of the same key won the race (fine) or the queue is full.
            exists = conn.execute(SELECT + " where request_id = %s", (record.request_id,)).fetchone()
            return RECEIVED if exists else TOO_MANY

        return self._run(work)

    def get(self, request_id: str) -> AdminRequestRecord | None:
        row = self._run(lambda conn: conn.execute(SELECT + " where request_id = %s", (request_id,)).fetchone())
        return _record(row) if row else None

    def pending(self) -> list[AdminRequestRecord]:
        return self._run(lambda conn: [_record(r) for r in conn.execute(
            SELECT + " where status = %s order by received_at", (PENDING,)).fetchall()])

    def certify(self, request_id: str, cert: str) -> bool:
        return self._run(lambda conn: conn.execute(
            "update wave_admin_requests set status = %s, cert = %s where request_id = %s returning request_id",
            (CERTIFIED, cert, request_id)).fetchone() is not None)

    def reject(self, request_id: str) -> bool:
        return self._run(lambda conn: conn.execute(
            "update wave_admin_requests set status = %s where request_id = %s and status <> %s returning request_id",
            (REJECTED, request_id, CERTIFIED)).fetchone() is not None)


def _record(row) -> AdminRequestRecord:
    request_id, request, admin_name, place_id, status, cert, received_at = row
    return AdminRequestRecord(request_id=request_id, request=request, admin_name=admin_name, place_id=place_id,
                              status=status, cert=cert, received_at=received_at)
