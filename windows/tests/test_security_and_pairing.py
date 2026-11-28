"""Security, pairing, DPAPI storage, anti-replay, and redaction tests."""

import json
import time
import uuid
from pathlib import Path

from fastapi.testclient import TestClient

from jarvis.core.config import Settings
from jarvis.core.logging_config import redact_secrets
from jarvis.main import create_app
from jarvis.security.hmac_auth import sign_request


def _signed_headers(
    device_id: str,
    secret: str,
    method: str,
    path: str,
    body: bytes = b"",
    timestamp: str | None = None,
    nonce: str | None = None,
) -> dict[str, str]:
    ts = timestamp or str(int(time.time()))
    nc = nonce or uuid.uuid4().hex
    sig = sign_request(secret.encode("utf-8"), method, path, ts, nc, body)
    return {
        "X-Jarvis-Device-Id": device_id,
        "X-Jarvis-Timestamp": ts,
        "X-Jarvis-Nonce": nc,
        "X-Jarvis-Signature": sig,
    }


def _pair_test_device(client: TestClient, app, device_id: str = "pixel-test-1") -> str:
    init_res = client.post("/api/v1/pair/init", json={"client_name": "Pixel 9"})
    assert init_res.status_code == 200
    pairing_id = init_res.json()["pairing_id"]
    pin = app.state.pairing_manager._last_pin_for_local_console
    assert pin is not None

    complete_res = client.post(
        "/api/v1/pair/complete",
        json={
            "pairing_id": pairing_id,
            "device_id": device_id,
            "device_name": "Pixel 9",
            "pin": pin,
        },
    )
    assert complete_res.status_code == 200
    return complete_res.json()["shared_secret"]


def test_pairing_rejects_wrong_pin_and_reuse(tmp_path: Path) -> None:
    app = create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=True)
    client = TestClient(app)

    init_res = client.post("/api/v1/pair/init", json={"client_name": "Pixel 9"})
    pairing_id = init_res.json()["pairing_id"]
    real_pin = app.state.pairing_manager._last_pin_for_local_console
    wrong_pin = "000000" if real_pin != "000000" else "999999"

    bad = client.post(
        "/api/v1/pair/complete",
        json={
            "pairing_id": pairing_id,
            "device_id": "dev-1",
            "device_name": "Pixel",
            "pin": wrong_pin,
        },
    )
    assert bad.status_code == 401

    ok = client.post(
        "/api/v1/pair/complete",
        json={
            "pairing_id": pairing_id,
            "device_id": "dev-1",
            "device_name": "Pixel",
            "pin": real_pin,
        },
    )
    assert ok.status_code == 200

    reused = client.post(
        "/api/v1/pair/complete",
        json={
            "pairing_id": pairing_id,
            "device_id": "dev-1",
            "device_name": "Pixel",
            "pin": real_pin,
        },
    )
    assert reused.status_code == 400


def test_dpapi_persistence_across_restart(tmp_path: Path) -> None:
    app1 = create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=True)
    client1 = TestClient(app1)
    secret = _pair_test_device(client1, app1, "phone-persist")

    raw_file = (tmp_path / "paired_devices.json").read_text(encoding="utf-8")
    assert secret not in raw_file

    app2 = create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=True)
    client2 = TestClient(app2)
    headers = _signed_headers("phone-persist", secret, "GET", "/api/v1/system/info")
    res = client2.get("/api/v1/system/info", headers=headers)
    assert res.status_code == 200


def test_auth_rejects_replay_skew_tampered_body_and_revoked(tmp_path: Path) -> None:
    app = create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=False)
    client = TestClient(app)
    secret = _pair_test_device(client, app, "phone-sec")

    # Missing headers
    assert client.get("/api/v1/system/info").status_code == 401

    # Replay nonce
    headers = _signed_headers("phone-sec", secret, "GET", "/api/v1/system/info", nonce="fixed-nonce")
    assert client.get("/api/v1/system/info", headers=headers).status_code == 200
    assert client.get("/api/v1/system/info", headers=headers).status_code == 401

    # Skewed timestamp
    old_ts = str(int(time.time()) - 300)
    skew_headers = _signed_headers("phone-sec", secret, "GET", "/api/v1/system/info", timestamp=old_ts)
    assert client.get("/api/v1/system/info", headers=skew_headers).status_code == 401

    # Tampered body
    signed_body = json.dumps({"request_id": "r1", "target_device": "windows", "action": "get_system_info"}).encode()
    tampered_body = json.dumps({"request_id": "r1", "target_device": "windows", "action": "lock_workstation"}).encode()
    body_headers = _signed_headers("phone-sec", secret, "POST", "/api/v1/commands/execute", body=signed_body)
    body_headers["Content-Type"] = "application/json"
    assert client.post("/api/v1/commands/execute", content=tampered_body, headers=body_headers).status_code == 401

    # Revoke device
    del_headers = _signed_headers("phone-sec", secret, "DELETE", "/api/v1/devices/phone-sec")
    assert client.delete("/api/v1/devices/phone-sec", headers=del_headers).status_code == 200
    after_revoke = _signed_headers("phone-sec", secret, "GET", "/api/v1/system/info")
    assert client.get("/api/v1/system/info", headers=after_revoke).status_code == 401


def test_secret_redaction_helper() -> None:
    msg = "Header X-Jarvis-Signature: abc123def GEMINI_API_KEY=secretKey99 pin=123456"
    redacted = redact_secrets(msg)
    assert "abc123def" not in redacted
    assert "secretKey99" not in redacted
    assert "123456" not in redacted
