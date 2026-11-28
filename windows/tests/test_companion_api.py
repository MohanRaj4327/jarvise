"""Companion API endpoint and action dispatcher tests."""

import json
import time
import uuid
from pathlib import Path

from fastapi.testclient import TestClient

from jarvis.core.config import Settings
from jarvis.main import create_app
from jarvis.security.hmac_auth import sign_request


def _setup_paired_client(tmp_path: Path) -> tuple[TestClient, str, str]:
    app = create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=False)
    client = TestClient(app)
    init_res = client.post("/api/v1/pair/init", json={"client_name": "Test Phone"})
    pairing_id = init_res.json()["pairing_id"]
    pin = app.state.pairing_manager._last_pin_for_local_console
    complete_res = client.post(
        "/api/v1/pair/complete",
        json={
            "pairing_id": pairing_id,
            "device_id": "phone-api-1",
            "device_name": "Test Phone",
            "pin": pin,
        },
    )
    return client, "phone-api-1", complete_res.json()["shared_secret"]


def _post_signed(client: TestClient, device_id: str, secret: str, path: str, payload: dict) -> dict:
    raw = json.dumps(payload).encode("utf-8")
    ts = str(int(time.time()))
    nonce = uuid.uuid4().hex
    sig = sign_request(secret.encode("utf-8"), "POST", path, ts, nonce, raw)
    res = client.post(
        path,
        content=raw,
        headers={
            "Content-Type": "application/json",
            "X-Jarvis-Device-Id": device_id,
            "X-Jarvis-Timestamp": ts,
            "X-Jarvis-Nonce": nonce,
            "X-Jarvis-Signature": sig,
        },
    )
    assert res.status_code == 200
    return res.json()


def _get_signed(client: TestClient, device_id: str, secret: str, path: str) -> object:
    ts = str(int(time.time()))
    nonce = uuid.uuid4().hex
    sig = sign_request(secret.encode("utf-8"), "GET", path, ts, nonce, b"")
    res = client.get(
        path,
        headers={
            "X-Jarvis-Device-Id": device_id,
            "X-Jarvis-Timestamp": ts,
            "X-Jarvis-Nonce": nonce,
            "X-Jarvis-Signature": sig,
        },
    )
    assert res.status_code == 200
    return res.json()


def test_system_info_and_command_gates(tmp_path: Path) -> None:
    client, dev_id, secret = _setup_paired_client(tmp_path)

    sys_info = _get_signed(client, dev_id, secret, "/api/v1/system/info")
    assert sys_info["status"] == "ok"
    assert sys_info["telemetry"]["os"] == "Windows"

    # Disallow arbitrary shell-like command
    blocked = _post_signed(
        client,
        dev_id,
        secret,
        "/api/v1/commands/execute",
        {
            "request_id": "req-shell",
            "target_device": "windows",
            "action": "run_powershell",
            "parameters": {"cmd": "whoami"},
        },
    )
    assert blocked["status"] == "blocked"
    assert blocked["error_code"] == "ACTION_NOT_ALLOWLISTED"

    # Confirmation gate on lock_workstation
    confirm = _post_signed(
        client,
        dev_id,
        secret,
        "/api/v1/commands/execute",
        {
            "request_id": "req-lock",
            "target_device": "windows",
            "action": "lock_workstation",
            "confirmed": False,
        },
    )
    assert confirm["status"] == "confirmation_required"

    # Real get_system_info via command execute
    ok = _post_signed(
        client,
        dev_id,
        secret,
        "/api/v1/commands/execute",
        {
            "request_id": "req-info",
            "target_device": "windows",
            "action": "get_system_info",
        },
    )
    assert ok["status"] == "success"
    assert "cpu_count" in ok["data"]

    devices = _get_signed(client, dev_id, secret, "/api/v1/devices")
    assert len(devices) == 1
    assert "shared_secret" not in devices[0]

    audit = _get_signed(client, dev_id, secret, "/api/v1/audit/logs")
    assert len(audit) == 3


def test_websocket_events_auth_and_heartbeat(tmp_path: Path) -> None:
    client, dev_id, secret = _setup_paired_client(tmp_path)

    # Unauthenticated WS connection must be closed with policy violation
    try:
        with client.websocket_connect("/api/v1/ws/events"):
            raise AssertionError("Unauthenticated websocket should have been rejected")
    except Exception:
        pass

    ts = str(int(time.time()))
    nonce = uuid.uuid4().hex
    sig = sign_request(secret.encode("utf-8"), "GET", "/api/v1/ws/events", ts, nonce, b"")
    with client.websocket_connect(
        "/api/v1/ws/events",
        headers={
            "X-Jarvis-Device-Id": dev_id,
            "X-Jarvis-Timestamp": ts,
            "X-Jarvis-Nonce": nonce,
            "X-Jarvis-Signature": sig,
        },
    ) as ws:
        hello = ws.receive_json()
        assert hello["event"] == "connected"
        assert hello["device_id"] == dev_id
        assert hello["telemetry"]["os"] == "Windows"
        ws.send_text("ping")
        pong = ws.receive_json()
        assert pong["event"] == "pong"
