import sqlite3
from dataclasses import dataclass
from pathlib import Path
from typing import Self

from .models import Network, Portal


@dataclass(frozen=True)
class Mapping:
    room_id: str
    network: Network
    remote_id: str
    name: str
    group_id: int
    member_id: int | None
    since_ms: int

    @property
    def active(self) -> bool:
        return self.since_ms > 0 and self.member_id is not None


class Store:
    def __init__(self, path: Path):
        self.path = path
        self.db = sqlite3.connect(path)
        self.db.row_factory = sqlite3.Row
        self.db.executescript("""
            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY, value TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS mappings (
                room_id TEXT PRIMARY KEY, network TEXT NOT NULL, remote_id TEXT NOT NULL,
                name TEXT NOT NULL, group_id INTEGER NOT NULL UNIQUE,
                member_id INTEGER, since_ms INTEGER NOT NULL DEFAULT 0
            );
            CREATE TABLE IF NOT EXISTS delivered (
                event_id TEXT PRIMARY KEY, delivered_ms INTEGER NOT NULL
            );
        """)

    def __enter__(self) -> Self:
        return self

    def __exit__(self, *_: object) -> None:
        self.db.close()

    def get(self, key: str) -> str | None:
        row = self.db.execute("SELECT value FROM settings WHERE key=?", (key,)).fetchone()
        return row[0] if row else None

    def set(self, key: str, value: str) -> None:
        with self.db:
            self.db.execute("INSERT OR REPLACE INTO settings VALUES (?, ?)", (key, value))

    @property
    def owner(self) -> int | None:
        owner = self.get("owner")
        return int(owner) if owner is not None else None

    def claim_owner(self, contact_id: int) -> bool:
        with self.db:
            inserted = self.db.execute(
                "INSERT OR IGNORE INTO settings VALUES ('owner', ?)", (str(contact_id),)
            )
        return inserted.rowcount == 1

    def add(self, portal: Portal, group_id: int, name: str) -> None:
        with self.db:
            self.db.execute(
                "INSERT INTO mappings (room_id, network, remote_id, name, group_id) "
                "VALUES (?, ?, ?, ?, ?)",
                (portal.room_id, portal.network, portal.remote_id, name, group_id),
            )

    def set_member(self, group_id: int, member_id: int) -> None:
        with self.db:
            self.db.execute(
                "UPDATE mappings SET member_id=? WHERE group_id=?", (member_id, group_id)
            )

    def activate(self, group_id: int, since_ms: int) -> None:
        with self.db:
            self.db.execute("UPDATE mappings SET since_ms=? WHERE group_id=?", (since_ms, group_id))

    def by_room(self, room_id: str) -> Mapping | None:
        row = self.db.execute("SELECT * FROM mappings WHERE room_id=?", (room_id,)).fetchone()
        return Mapping(**row) if row else None

    def by_group(self, group_id: int) -> Mapping | None:
        row = self.db.execute("SELECT * FROM mappings WHERE group_id=?", (group_id,)).fetchone()
        return Mapping(**row) if row else None

    def active(self) -> list[Mapping]:
        rows = self.db.execute("SELECT * FROM mappings WHERE since_ms>0 AND member_id IS NOT NULL")
        return [Mapping(**row) for row in rows]

    def delivered(self, event_id: str) -> bool:
        return (
            self.db.execute("SELECT 1 FROM delivered WHERE event_id=?", (event_id,)).fetchone()
            is not None
        )

    def mark_delivered(self, event_id: str, now_ms: int) -> None:
        with self.db:
            self.db.execute("INSERT OR IGNORE INTO delivered VALUES (?, ?)", (event_id, now_ms))

    def checkpoint(self, cursor: str, prune_before_ms: int) -> None:
        with self.db:
            self.db.execute("INSERT OR REPLACE INTO settings VALUES ('cursor', ?)", (cursor,))
            self.db.execute("DELETE FROM delivered WHERE delivered_ms<?", (prune_before_ms,))
