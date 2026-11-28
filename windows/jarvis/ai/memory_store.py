"""SQLite-backed long-term preference and user-fact memory store."""

from pathlib import Path
import sqlite3
from threading import Lock
import time

from pydantic import BaseModel

from jarvis.core.logging_config import redact_secrets


class MemoryEntry(BaseModel):
    key: str
    value: str
    updated_at: int


class MemoryStore:
    """Thread-safe SQLite store for JARVIS long-term user preferences and facts."""

    def __init__(self, data_dir: Path) -> None:
        self._data_dir = data_dir
        self._db_path = data_dir / "jarvis_memory.db"
        self._lock = Lock()
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        self._data_dir.mkdir(parents=True, exist_ok=True)
        return sqlite3.connect(self._db_path, check_same_thread=False)

    def _init_db(self) -> None:
        with self._lock, self._connect() as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS user_memory (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """
            )
            conn.commit()

    def set(self, key: str, value: str) -> MemoryEntry:
        clean_key = key.strip().lower()[:80]
        clean_val = redact_secrets(value.strip())[:1000]
        now = int(time.time())
        with self._lock, self._connect() as conn:
            conn.execute(
                """
                INSERT INTO user_memory (key, value, updated_at)
                VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET value=excluded.value, updated_at=excluded.updated_at
                """,
                (clean_key, clean_val, now),
            )
            conn.commit()
        return MemoryEntry(key=clean_key, value=clean_val, updated_at=now)

    def get(self, key: str) -> MemoryEntry | None:
        clean_key = key.strip().lower()
        with self._lock, self._connect() as conn:
            row = conn.execute(
                "SELECT key, value, updated_at FROM user_memory WHERE key = ?",
                (clean_key,),
            ).fetchone()
        if row is None:
            return None
        return MemoryEntry(key=row[0], value=row[1], updated_at=row[2])

    def list_all(self, limit: int = 50) -> list[MemoryEntry]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT key, value, updated_at FROM user_memory ORDER BY updated_at DESC LIMIT ?",
                (limit,),
            ).fetchall()
        return [MemoryEntry(key=r[0], value=r[1], updated_at=r[2]) for r in rows]

    def delete(self, key: str) -> bool:
        clean_key = key.strip().lower()
        with self._lock, self._connect() as conn:
            cur = conn.execute("DELETE FROM user_memory WHERE key = ?", (clean_key,))
            conn.commit()
            return cur.rowcount > 0
