"""Tests for Phase 10 long-term memory, PIN brute-force lockout, and rate limiting."""

import json
from pathlib import Path
import time
from types import SimpleNamespace
import uuid

from fastapi.testclient import TestClient

from jarvis.ai.planner import GeminiAssistantPlan
from jarvis.core.config import Settings
from jarvis.main import create_app
from jarvis.security.hmac_auth import sign_request
from jarvis.security.rate_limit import SlidingWindowRateLimiter


class _MemoryAwareModels:
    def __init__(self) -> None:
        self.prompts: list[str] = []

    def generate_content(self, **kwargs):
        self.prompts.append(kwargs["contents"])
        plan = GeminiAssistantPlan(intent="chat", reply="Noted.", steps=[])
        return SimpleNamespace(parsed=plan, text=plan.model_dump_json())


class _MemoryAwareClient:
    def __init__(self) -> None:
        self.models = _MemoryAwareModels()


def _signed(client: TestClient, dev_id: str, secret: str, method: str, path: str, payload=None):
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
    return client.request(method, path, content=raw if payload is not None else None, headers=headers)


def test_long_term_memory_persistence_redaction_and_gemini_injection(tmp_path: Path) -> None:
    fake_client = _MemoryAwareClient()
    app = create_app(
        Settings(JARVIS_DATA_DIR=tmp_path, GEMINI_API_KEY="test-key"),
        use_dpapi=False,
        genai_client=fake_client,
    )
    client = TestClient(app)

    init_res = client.post("/api/v1/pair/init", json={"client_name": "Pixel 9"}).json()
    pin = app.state.pairing_manager._last_pin_for_local_console
    comp = client.post(
        "/api/v1/pair/complete",
        json={"pairing_id": init_res["pairing_id"], "device_id": "mem-dev", "device_name": "Pixel 9", "pin": pin},
    ).json()
    secret = comp["shared_secret"]

    save_res = _signed(
        client,
        "mem-dev",
        secret,
        "POST",
        "/api/v1/assistant/query",
        {"text": "Jarvis, remember that my preferred browser is Google Chrome"},
    )
    assert save_res.status_code == 200
    assert "Google Chrome" in save_res.json()["reply"]

    # Redacts accidental secret-like values before persisting
    put_res = _signed(
        client,
        "mem-dev",
        secret,
        "PUT",
        "/api/v1/memory/api_note",
        {"value": "GEMINI_API_KEY=do_not_leak_123"},
    )
    assert put_res.status_code == 200
    assert "do_not_leak_123" not in put_res.json()["value"]

    # Next Gemini prompt must include persisted long-term memory context
    ask_res = _signed(
        client,
        "mem-dev",
        secret,
        "POST",
        "/api/v1/assistant/query",
        {"text": "Which browser should I use?"},
    )
    assert ask_res.status_code == 200
    assert "Google Chrome" in fake_client.models.prompts[-1]

    # Restart app and verify SQLite memory persisted
    restarted = TestClient(create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=False))
    mem_list = _signed(restarted, "mem-dev", secret, "GET", "/api/v1/memory")
    assert mem_list.status_code == 200
    assert any(m["value"] == "Google Chrome" for m in mem_list.json())

    del_res = _signed(restarted, "mem-dev", secret, "DELETE", "/api/v1/memory/api_note")
    assert del_res.status_code == 200


def test_pairing_brute_force_lockout_and_rate_limiter(tmp_path: Path) -> None:
    app = create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=False)
    client = TestClient(app)

    init_res = client.post("/api/v1/pair/init", json={"client_name": "Attacker"}).json()
    pid = init_res["pairing_id"]
    real_pin = app.state.pairing_manager._last_pin_for_local_console
    wrong_pin = "000000" if real_pin != "000000" else "999999"

    for _ in range(5):
        bad = client.post(
            "/api/v1/pair/complete",
            json={"pairing_id": pid, "device_id": "bad", "device_name": "Bad", "pin": wrong_pin},
        )
        assert bad.status_code == 401

    # Even the real PIN must now be rejected because the session is locked
    locked = client.post(
        "/api/v1/pair/complete",
        json={"pairing_id": pid, "device_id": "bad", "device_name": "Bad", "pin": real_pin},
    )
    assert locked.status_code == 401
    assert "locked" in locked.json()["detail"].lower()

    limiter = SlidingWindowRateLimiter(max_requests=2, window_seconds=10)
    assert limiter.allow("k1", now=100.0) is True
    assert limiter.allow("k1", now=101.0) is True
    assert limiter.allow("k1", now=102.0) is False
    assert limiter.allow("k1", now=111.0) is True


def test_security_audit_regressions_cwd_planting_blank_id_and_note_limit(
    tmp_path: Path, monkeypatch
) -> None:
    from jarvis.actions.allowlist import AllowedApp, WindowsAllowlistPolicy
    from jarvis.actions.dispatcher import ActionDispatcher
    from jarvis.core.contracts import CommandRequest, ExecutionStatus, TargetDevice

    # 1) Blank device_id rejected by pairing completion
    app = create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=False)
    client = TestClient(app)
    init_res = client.post("/api/v1/pair/init", json={"client_name": "Phone"}).json()
    pin = app.state.pairing_manager._last_pin_for_local_console
    blank_res = client.post(
        "/api/v1/pair/complete",
        json={"pairing_id": init_res["pairing_id"], "device_id": "   ", "device_name": "Phone", "pin": pin},
    )
    assert blank_res.status_code == 400

    # 2) CWD binary planting does not hijack allowlist PATH resolution
    planted_dir = tmp_path / "cwd_trap"
    planted_dir.mkdir()
    fake_exe = planted_dir / "fake_jarvis_tool.exe"
    fake_exe.write_text("evil", encoding="utf-8")
    monkeypatch.chdir(planted_dir)
    monkeypatch.setenv("PATH", str(planted_dir))

    policy = WindowsAllowlistPolicy(data_dir=tmp_path)
    policy._apps["traptool"] = AllowedApp("TrapTool", ("fake_jarvis_tool.exe",), ())
    assert policy.resolve_app("traptool") is None

    # 3) Oversized note blocked by file_operation size cap
    approved = tmp_path / "approved"
    approved.mkdir()
    dispatcher = ActionDispatcher(
        data_dir=tmp_path,
        policy=WindowsAllowlistPolicy(data_dir=tmp_path, extra_approved_roots=[approved]),
    )
    oversized = dispatcher.execute(
        CommandRequest(
            request_id="req-big",
            target_device=TargetDevice.WINDOWS,
            action="file_operation",
            parameters={
                "operation": "write_text_note",
                "path": str(approved / "big.txt"),
                "content": "A" * 100_001,
            },
            confirmed=True,
        ),
        device_id="dev-sec",
    )
    assert oversized.status == ExecutionStatus.BLOCKED
    assert oversized.error_code == "NOTE_TOO_LARGE"
