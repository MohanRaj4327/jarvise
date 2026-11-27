"""Security utilities: HMAC-SHA256 canonical signing and replay protection."""

import hashlib
import hmac
import time
from threading import Lock


def canonical_payload(method: str, path: str, timestamp: str, nonce: str, body: bytes) -> bytes:
    """Build canonical signing string matching shared v1 protocol."""
    body_hash = hashlib.sha256(body).hexdigest()
    return f"{method.upper()}\n{path}\n{timestamp}\n{nonce}\n{body_hash}".encode("utf-8")


def sign_request(
    secret: bytes,
    method: str,
    path: str,
    timestamp: str,
    nonce: str,
    body: bytes = b"",
) -> str:
    """Compute lowercase hex HMAC-SHA256 signature."""
    payload = canonical_payload(method, path, timestamp, nonce, body)
    return hmac.new(secret, payload, hashlib.sha256).hexdigest()


class NonceCache:
    """In-memory single-use nonce cache with TTL eviction."""

    def __init__(self, ttl_seconds: int = 300) -> None:
        self._ttl_seconds = ttl_seconds
        self._seen: dict[str, float] = {}
        self._lock = Lock()

    def check_and_record(self, key: str, now: float | None = None) -> bool:
        """Return True if nonce is fresh and record it; False if replayed."""
        ts = time.time() if now is None else now
        with self._lock:
            expired = [k for k, exp in self._seen.items() if exp <= ts]
            for k in expired:
                del self._seen[k]
            if key in self._seen:
                return False
            self._seen[key] = ts + self._ttl_seconds
            return True
