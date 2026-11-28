"""Tests for Phase 9 multi-device automation routines and closed-loop client step reporting."""

import json
from pathlib import Path
import time
import uuid

from fastapi.testclient import TestClient

from jarvis.core.config import Settings
from jarvis.main import create_app
from jarvis.security.hmac_auth import sign_request


class _DummyAdapter:
    def launch_executable(self, exe_path: Path, args=None) -> int:
        return 99

    def open_path(self, target: Path) -> None:
        pass

    def open_url(self, url: str) -> bool:
        return True

    def lock_workstation(self) -> bool:
        return True

    def send_virtual_key(self, vk_code: int) -> None:
        pass

    def capture_screen(self, output_path: Path) -> tuple[int, int]:
        return (1920, 1080)


def _signed_call(client: TestClient, dev_id: str, secret: str, method: str, path: str, payload=None):
    raw = json.dumps(payload).encode("utf-8") if payload is not None else b""
    ts = str(int(time.time()))
    nonce = uuid.uuid4().hex
    sig = sign_request(secret.encode("utf-8"), method, path, ts, nonce, raw)
    headers = {
        "X-Jarvis-Device-Id": dev_id,
        "X-Jarvis-Timestamp": ts,
        "X-Jarvis-Nonce": nonce,
        "X-Jarvis-Signature": sig,
    }
    if payload is not None:
        headers["Content-Type"] = "application/json"
    res = client.request(method, path, content=raw if payload is not None else None, headers=headers)
    assert res.status_code == 200, res.text
    return res.json()


def test_cross_device_routines_and_client_step_results_loop(tmp_path: Path) -> None:
    app = create_app(
        Settings(JARVIS_DATA_DIR=tmp_path),
        use_dpapi=False,
        action_adapter=_DummyAdapter(),
    )
    client = TestClient(app)

    init_res = client.post("/api/v1/pair/init", json={"client_name": "Pixel 9"}).json()
    pin = app.state.pairing_manager._last_pin_for_local_console
    comp = client.post(
        "/api/v1/pair/complete",
        json={
            "pairing_id": init_res["pairing_id"],
            "device_id": "phone-multi-1",
            "device_name": "Pixel 9",
            "pin": pin,
        },
    ).json()
    secret = comp["shared_secret"]

    routines = _signed_call(client, "phone-multi-1", secret, "GET", "/api/v1/automation/routines")
    assert {r["routine_id"] for r in routines} >= {
        "deep_study_sync",
        "morning_briefing_sync",
        "lockdown_sync",
    }

    study = _signed_call(
        client,
        "phone-multi-1",
        secret,
        "POST",
        "/api/v1/automation/trigger",
        {"routine_id": "deep_study_sync", "conversation_id": "conv-auto-1"},
    )
    assert study["status"] == "success"
    assert len(study["windows_results"]) == 2
    assert len(study["pending_client_steps"]) == 1
    assert study["pending_client_steps"][0]["action"] == "set_study_mode"

    # Confirmation gate on lockdown_sync
    gated = _signed_call(
        client,
        "phone-multi-1",
        secret,
        "POST",
        "/api/v1/automation/trigger",
        {"routine_id": "lockdown_sync", "confirmed": False},
    )
    assert gated["status"] == "confirmation_required"

    confirmed = _signed_call(
        client,
        "phone-multi-1",
        secret,
        "POST",
        "/api/v1/automation/trigger",
        {"routine_id": "lockdown_sync", "confirmed": True},
    )
    assert confirmed["status"] == "success"
    assert confirmed["windows_results"][0]["action"] == "lock_workstation"
    assert len(confirmed["pending_client_steps"]) == 2

    # Closed-loop Android execution report persisted into conversation memory
    report = _signed_call(
        client,
        "phone-multi-1",
        secret,
        "POST",
        "/api/v1/assistant/step-results",
        {
            "conversation_id": "conv-auto-1",
            "results": [
                {
                    "request_id": study["pending_client_steps"][0]["request_id"],
                    "status": "success",
                    "target_device": "android",
                    "action": "set_study_mode",
                    "message": "Study Mode enabled.",
                    "data": {"enabled": "true"},
                }
            ],
        },
    )
    assert report["recorded"] is True
    assert report["count"] == 1
    history = _signed_call(client, "phone-multi-1", secret, "GET", "/api/v1/conversations/conv-auto-1")
    assert len(history["turns"]) == 2
    assert "Study Mode enabled" in history["turns"][-1]["text"]
