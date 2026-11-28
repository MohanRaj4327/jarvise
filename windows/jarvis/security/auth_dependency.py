"""FastAPI authentication dependency enforcing HMAC-SHA256 + anti-replay headers."""

import hmac
import time
from fastapi import Header, HTTPException, Request, status

from jarvis.security.device_store import DeviceStore, PairedDevice
from jarvis.security.hmac_auth import NonceCache, sign_request


class RequestAuthenticator:
    """Validates signed v1 requests against paired devices and nonce cache."""

    def __init__(
        self,
        device_store: DeviceStore,
        nonce_cache: NonceCache,
        max_clock_skew_seconds: int = 60,
    ) -> None:
        self._device_store = device_store
        self._nonce_cache = nonce_cache
        self._max_skew = max_clock_skew_seconds

    async def verify(
        self,
        request: Request,
        x_jarvis_device_id: str | None = Header(default=None, alias="X-Jarvis-Device-Id"),
        x_jarvis_timestamp: str | None = Header(default=None, alias="X-Jarvis-Timestamp"),
        x_jarvis_nonce: str | None = Header(default=None, alias="X-Jarvis-Nonce"),
        x_jarvis_signature: str | None = Header(default=None, alias="X-Jarvis-Signature"),
    ) -> PairedDevice:
        if not all([x_jarvis_device_id, x_jarvis_timestamp, x_jarvis_nonce, x_jarvis_signature]):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Missing JARVIS authentication headers",
            )

        assert x_jarvis_device_id is not None
        assert x_jarvis_timestamp is not None
        assert x_jarvis_nonce is not None
        assert x_jarvis_signature is not None

        device = self._device_store.get(x_jarvis_device_id)
        if device is None or device.revoked:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Device not paired or has been revoked",
            )

        try:
            ts = int(x_jarvis_timestamp)
        except ValueError as exc:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid timestamp header",
            ) from exc

        now = time.time()
        if abs(now - ts) > self._max_skew:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Request timestamp outside allowed clock skew window",
            )

        body = await request.body()
        expected_sig = sign_request(
            secret=device.shared_secret.encode("utf-8"),
            method=request.method,
            path=request.url.path,
            timestamp=x_jarvis_timestamp,
            nonce=x_jarvis_nonce,
            body=body,
        )
        if not hmac.compare_digest(expected_sig, x_jarvis_signature.lower()):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid request signature",
            )

        nonce_key = f"{device.device_id}:{x_jarvis_nonce}"
        if not self._nonce_cache.check_and_record(nonce_key, now=now):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Replay detected: nonce already used",
            )

        self._device_store.touch_last_seen(device.device_id)
        return device
