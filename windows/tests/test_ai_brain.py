"""Tests for Gemini AI brain, offline fallback NLU, conversation memory, and orchestrator."""

import json
from pathlib import Path
import time
from types import SimpleNamespace
import uuid

from fastapi.testclient import TestClient

from jarvis.ai.planner import GeminiAssistantPlan, GeminiKeyValue, GeminiPlanStep
from jarvis.core.config import Settings
from jarvis.core.contracts import TargetDevice
from jarvis.main import create_app
from jarvis.security.hmac_auth import sign_request


class _FakeModels:
    def __init__(self, plans: list[GeminiAssistantPlan] | None = None, raise_error: bool = False) -> None:
        self._plans = list(plans or [])
        self._raise = raise_error
        self.calls: list[dict] = []

    def generate_content(self, **kwargs):
        self.calls.append(kwargs)
        if self._raise:
            raise RuntimeError("Simulated Gemini API outage")
        plan = self._plans.pop(0)
        return SimpleNamespace(parsed=plan, text=plan.model_dump_json())


class _FakeGenAIClient:
    def __init__(self, plans: list[GeminiAssistantPlan] | None = None, raise_error: bool = False) -> None:
        self.models = _FakeModels(plans=plans, raise_error=raise_error)


class _FakeActionAdapter:
    def __init__(self) -> None:
        self.urls: list[str] = []
        self.locked = False

    def launch_executable(self, exe_path: Path, args=None) -> int:
        return 1234

    def open_path(self, target: Path) -> None:
        pass

    def open_url(self, url: str) -> bool:
        self.urls.append(url)
        return True

    def lock_workstation(self) -> bool:
        self.locked = True
        return True

    def send_virtual_key(self, vk_code: int) -> None:
        pass

    def capture_screen(self, output_path: Path) -> tuple[int, int]:
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_bytes(b"PNG")
        return (1920, 1080)


def _pair_client(
    tmp_path: Path,
    gemini_api_key: str = "",
    genai_client=None,
) -> tuple[TestClient, str, str]:
    app = create_app(
        Settings(JARVIS_DATA_DIR=tmp_path, GEMINI_API_KEY=gemini_api_key),
        use_dpapi=False,
        genai_client=genai_client,
        action_adapter=_FakeActionAdapter(),
    )
    client = TestClient(app)
    init_res = client.post("/api/v1/pair/init", json={"client_name": "Pixel 9"})
    pairing_id = init_res.json()["pairing_id"]
    pin = app.state.pairing_manager._last_pin_for_local_console
    complete_res = client.post(
        "/api/v1/pair/complete",
        json={
            "pairing_id": pairing_id,
            "device_id": "phone-ai-1",
            "device_name": "Pixel 9",
            "pin": pin,
        },
    )
    return client, "phone-ai-1", complete_res.json()["shared_secret"]


def _signed_request(
    client: TestClient,
    device_id: str,
    secret: str,
    method: str,
    path: str,
    payload: dict | None = None,
) -> dict:
    raw = json.dumps(payload).encode("utf-8") if payload is not None else b""
    ts = str(int(time.time()))
    nonce = uuid.uuid4().hex
    sig = sign_request(secret.encode("utf-8"), method, path, ts, nonce, raw)
    headers = {
        "X-Jarvis-Device-Id": device_id,
        "X-Jarvis-Timestamp": ts,
        "X-Jarvis-Nonce": nonce,
        "X-Jarvis-Signature": sig,
    }
    if payload is not None:
        headers["Content-Type"] = "application/json"
    res = client.request(method, path, content=raw if payload is not None else None, headers=headers)
    assert res.status_code == 200, res.text
    return res.json()


def test_gemini_structured_planning_strips_disallowed_and_keeps_history(tmp_path: Path) -> None:
    fake_client = _FakeGenAIClient(
        plans=[
            GeminiAssistantPlan(
                intent="system_and_unsafe_attempt",
                reply="Checking your Windows system info.",
                steps=[
                    GeminiPlanStep(
                        target_device=TargetDevice.WINDOWS,
                        action="run_powershell",
                        parameters=[GeminiKeyValue(key="cmd", value="whoami")],
                    ),
                    GeminiPlanStep(
                        target_device=TargetDevice.WINDOWS,
                        action="get_system_info",
                    ),
                ],
            ),
            GeminiAssistantPlan(
                intent="lock_workstation",
                reply="Preparing to lock your PC.",
                steps=[
                    GeminiPlanStep(
                        target_device=TargetDevice.WINDOWS,
                        action="lock_workstation",
                        # Deliberately omit requires_confirmation to verify authoritative override
                        requires_confirmation=False,
                    )
                ],
            ),
        ]
    )
    client, dev_id, secret = _pair_client(tmp_path, gemini_api_key="test-key", genai_client=fake_client)

    res1 = _signed_request(
        client,
        dev_id,
        secret,
        "POST",
        "/api/v1/assistant/query",
        {"text": "Check my PC status", "source_device": "android"},
    )
    assert res1["brain_mode"] == "gemini"
    assert len(res1["steps"]) == 1
    assert res1["steps"][0]["action"] == "get_system_info"
    assert res1["steps"][0]["status"] == "success"
    assert "CPU" in res1["reply"]

    conv_id = res1["conversation_id"]
    res2 = _signed_request(
        client,
        dev_id,
        secret,
        "POST",
        "/api/v1/assistant/query",
        {"text": "Now lock it", "conversation_id": conv_id, "source_device": "android"},
    )
    assert res2["steps"][0]["status"] == "confirmation_required"
    assert len(res2["pending_confirmations"]) == 1
    assert "Check my PC status" in fake_client.models.calls[1]["contents"]


def test_offline_fallback_and_gemini_outage_truthful_execution(tmp_path: Path) -> None:
    # Simulate Gemini outage -> must gracefully fall back to offline NLU
    broken_client = _FakeGenAIClient(raise_error=True)
    client, dev_id, secret = _pair_client(tmp_path, gemini_api_key="test-key", genai_client=broken_client)

    yt = _signed_request(
        client,
        dev_id,
        secret,
        "POST",
        "/api/v1/assistant/query",
        {"text": "Jarvis, open YouTube and search for Hukum by Anirudh"},
    )
    assert yt["brain_mode"] == "offline_fallback"
    assert yt["steps"][0]["action"] == "youtube_search"
    assert yt["steps"][0]["parameters"]["query"] == "Hukum by Anirudh"
    # Truthful reporting: opened search results, never claims music playback started
    assert yt["steps"][0]["status"] == "success"
    assert "search results" in yt["reply"].lower()
    assert "playing" not in yt["reply"].lower()

    multi = _signed_request(
        client,
        dev_id,
        secret,
        "POST",
        "/api/v1/assistant/query",
        {"text": "Jarvis, turn on my phone flashlight and check PC system info"},
    )
    assert len(multi["steps"]) == 2
    assert len(multi["pending_client_steps"]) == 1
    assert multi["pending_client_steps"][0]["target_device"] == "android"
    assert multi["pending_client_steps"][0]["action"] == "toggle_flashlight"
    assert multi["steps"][1]["action"] == "get_system_info"
    assert multi["steps"][1]["status"] == "success"


def test_clarification_confirmation_resumption_and_persistence(tmp_path: Path) -> None:
    client, dev_id, secret = _pair_client(tmp_path, gemini_api_key="")

    clarify = _signed_request(
        client,
        dev_id,
        secret,
        "POST",
        "/api/v1/assistant/query",
        {"text": "Jarvis, open an app"},
    )
    assert clarify["needs_clarification"] is True
    assert clarify["clarification_question"]

    lock_req = _signed_request(
        client,
        dev_id,
        secret,
        "POST",
        "/api/v1/assistant/query",
        {"text": "Jarvis, lock my computer", "conversation_id": clarify["conversation_id"]},
    )
    assert len(lock_req["pending_confirmations"]) == 1
    step_id = lock_req["pending_confirmations"][0]["step_id"]

    # Confirm in natural language ("yes") on the next turn
    confirmed = _signed_request(
        client,
        dev_id,
        secret,
        "POST",
        "/api/v1/assistant/query",
        {
            "text": "yes",
            "conversation_id": clarify["conversation_id"],
            "confirmed_step_ids": [step_id],
        },
    )
    assert confirmed["pending_confirmations"] == []
    assert confirmed["steps"][0]["action"] == "lock_workstation"
    assert confirmed["steps"][0]["status"] == "success"

    # Restart app and verify conversation history persisted on disk
    restarted_app = create_app(Settings(JARVIS_DATA_DIR=tmp_path), use_dpapi=False)
    restarted_client = TestClient(restarted_app)
    history = _signed_request(
        restarted_client,
        dev_id,
        secret,
        "GET",
        f"/api/v1/conversations/{clarify['conversation_id']}",
    )
    assert len(history["turns"]) == 6

    deleted = _signed_request(
        restarted_client,
        dev_id,
        secret,
        "DELETE",
        f"/api/v1/conversations/{clarify['conversation_id']}",
    )
    assert deleted["deleted"] is True
