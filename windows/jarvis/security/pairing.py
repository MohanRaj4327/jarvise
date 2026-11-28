"""Time-limited one-time PIN pairing manager for Android-to-Windows trust setup."""

import hmac
import secrets
import time
from dataclasses import dataclass
from threading import Lock

from jarvis.security.device_store import DeviceStore, PairedDevice


@dataclass
class PairingSession:
    pairing_id: str
    challenge: str
    pin: str
    client_name: str
    expires_at: int
    used: bool = False
    failed_attempts: int = 0


class PairingManager:
    """Manages short-lived pairing challenges with 6-digit one-time PIN verification."""

    MAX_FAILED_ATTEMPTS = 5

    def __init__(self, device_store: DeviceStore, ttl_seconds: int = 180) -> None:
        self._device_store = device_store
        self._ttl_seconds = ttl_seconds
        self._sessions: dict[str, PairingSession] = {}
        self._lock = Lock()
        self._last_pin_for_local_console: str | None = None

    def create_session(self, client_name: str, now: int | None = None) -> PairingSession:
        ts = int(time.time()) if now is None else now
        pin = f"{secrets.randbelow(1_000_000):06d}"
        session = PairingSession(
            pairing_id=secrets.token_urlsafe(16),
            challenge=secrets.token_hex(16),
            pin=pin,
            client_name=client_name,
            expires_at=ts + self._ttl_seconds,
        )
        with self._lock:
            expired = [k for k, s in self._sessions.items() if s.expires_at <= ts or s.used]
            for k in expired:
                del self._sessions[k]
            self._sessions[session.pairing_id] = session
            self._last_pin_for_local_console = pin
        return session

    def complete_session(
        self,
        pairing_id: str,
        device_id: str,
        device_name: str,
        pin: str,
        now: int | None = None,
    ) -> PairedDevice:
        clean_device_id = device_id.strip()
        clean_device_name = device_name.strip()
        if not clean_device_id or not clean_device_name:
            raise ValueError("device_id and device_name must not be blank")
        ts = int(time.time()) if now is None else now
        with self._lock:
            session = self._sessions.get(pairing_id)
            if session is None:
                raise ValueError("Unknown pairing session")
            if session.used:
                raise ValueError("Pairing session already used")
            if ts > session.expires_at:
                raise ValueError("Pairing session expired")
            if session.failed_attempts >= self.MAX_FAILED_ATTEMPTS:
                raise PermissionError("Pairing session locked after too many invalid PIN attempts")
            if not hmac.compare_digest(session.pin, pin.strip()):
                session.failed_attempts += 1
                raise PermissionError("Invalid pairing PIN")
            session.used = True

        shared_secret = secrets.token_hex(32)
        device = PairedDevice(
            device_id=clean_device_id,
            device_name=clean_device_name,
            shared_secret=shared_secret,
            paired_at=ts,
            last_seen_at=ts,
            revoked=False,
        )
        return self._device_store.upsert(device)
