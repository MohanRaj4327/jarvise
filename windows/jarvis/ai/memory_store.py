"""SQLite-backed long-term preference and user-fact memory store with safety limits."""

from pathlib import Path
import re
import sqlite3
from threading import Lock
import time

from pydantic import BaseModel

from jarvis.core.logging_config import redact_secrets

_FORBIDDEN_KEY_TERMS = ("password", "passcode", "secret", "token", "api_key", "apikey", "pin", "credential")


class MemoryEntry(BaseModel):
    key: str
    value: str
    updated_at: int


class MemoryStore:
    """Thread-safe SQLite store for JARVIS long-term user preferences and facts."""

    MAX_ENTRIES = 100
    MAX_VALUE_LEN = 500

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
        clean_key = re.sub(r"[^a-z0-9_]+", "_", key.strip().lower()).strip("_")[:80]
        if not clean_key:
            raise ValueError("Memory key cannot be empty")
        if any(term in clean_key for term in _FORBIDDEN_KEY_TERMS):
            raise ValueError("Refusing to store sensitive credential or secret in assistant memory")

        clean_val = redact_secrets(value.strip())[: self.MAX_VALUE_LEN]
        if "AIza" in value or "***REDACTED***" in clean_val and clean_val.strip() == "***REDACTED***":
            raise ValueError("Refusing to store secret/API key in assistant memory")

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
            # Evict oldest entries beyond MAX_ENTRIES.
            conn.execute(
                """
                DELETE FROM user_memory WHERE key IN (
                    SELECT key FROM user_memory ORDER BY updated_at DESC LIMIT -1 OFFSET ?
                )
                """,
                (self.MAX_ENTRIES,),
            )
            conn.commit()
        return MemoryEntry(key=clean_key, value=clean_val, updated_at=now)

    def get(self, key: str) -> MemoryEntry | None:
        clean_key = re.sub(r"[^a-z0-9_]+", "_", key.strip().lower()).strip("_")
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
        clean_key = re.sub(r"[^a-z0-9_]+", "_", key.strip().lower()).strip("_")
        with self._lock, self._connect() as conn:
            cur = conn.execute("DELETE FROM user_memory WHERE key = ?", (clean_key,))
            conn.commit()
            return cur.rowcount > 0

    def clear_all(self) -> int:
        with self._lock, self._connect() as conn:
            cur = conn.execute("DELETE FROM user_memory")
            conn.commit()
            return cur.rowcount
