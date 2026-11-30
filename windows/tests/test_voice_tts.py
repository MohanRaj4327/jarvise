"""Tests for Gemini TTS online, Piper TTS offline, fallback chain, and voice endpoints."""

import base64
import json
from pathlib import Path
import time
from types import SimpleNamespace
import uuid

from fastapi.testclient import TestClient

from jarvis.core.config import Settings
from jarvis.core.contracts import TtsBackendChoice, TtsRequest
from jarvis.main import create_app
from jarvis.security.hmac_auth import sign_request
from jarvis.voice.tts_service import VoiceSynthesizer


class _FakeVoiceModels:
    def __init__(self, raw_audio: bytes = b"\x00\x01" * 16, mime: str = "audio/L16;rate=24000", fail: bool = False):
        self._raw = raw_audio
        self._mime = mime
        self._fail = fail
        self.calls: list[dict] = []

    def generate_content(self, **kwargs):
        self.calls.append(kwargs)
        if self._fail:
            raise RuntimeError("Gemini TTS service error")
        inline = SimpleNamespace(data=self._raw, mime_type=self._mime)
        part = SimpleNamespace(inline_data=inline)
        cand = SimpleNamespace(content=SimpleNamespace(parts=[part]))
        return SimpleNamespace(candidates=[cand])


class _FakeVoiceClient:
    def __init__(self, **kwargs):
        self.models = _FakeVoiceModels(**kwargs)


def _pair_and_headers(client: TestClient, app, method: str, path: str, body: bytes = b"") -> dict[str, str]:
    init_res = client.post("/api/v1/pair/init", json={"client_name": "Pixel 9"})
    pid = init_res.json()["pairing_id"]
    pin = app.state.pairing_manager._last_pin_for_local_console
    comp = client.post(
        "/api/v1/pair/complete",
        json={"pairing_id": pid, "device_id": "voice-dev-1", "device_name": "Pixel 9", "pin": pin},
    )
    secret = comp.json()["shared_secret"]
    ts = str(int(time.time()))
    nonce = uuid.uuid4().hex
    sig = sign_request(secret.encode("utf-8"), method, path, ts, nonce, body)
    return {
        "Content-Type": "application/json",
        "X-Jarvis-Device-Id": "voice-dev-1",
        "X-Jarvis-Timestamp": ts,
        "X-Jarvis-Nonce": nonce,
        "X-Jarvis-Signature": sig,
    }


def test_gemini_tts_wraps_pcm_in_wav_and_piper_fallback(tmp_path: Path) -> None:
    fake_exe = tmp_path / "piper.exe"
    fake_model = tmp_path / "en_US.onnx"
    fake_exe.write_text("stub", encoding="utf-8")
    fake_model.write_text("stub", encoding="utf-8")

    # 1) Gemini online succeeds and wraps L16 PCM into valid RIFF WAV
    synth_online = VoiceSynthesizer(
        gemini_api_key="k",
        gemini_tts_model="gemini-3.8-flash-tts",
        genai_client=_FakeVoiceClient(),
    )
    res_online = synth_online.synthesize(TtsRequest(text="Systems nominal.", backend=TtsBackendChoice.AUTO))
    assert res_online.success is True
    assert res_online.backend_used == "gemini_online"
    assert res_online.audio_base64 is not None
    assert base64.b64decode(res_online.audio_base64).startswith(b"RIFF")

    # 2) Gemini fails -> auto falls back to Piper offline
    def _fake_piper(exe: Path, model: Path, text: str, out_wav: Path) -> None:
        assert exe == fake_exe
        assert model == fake_model
        out_wav.write_bytes(b"RIFF\x24\x00\x00\x00WAVEfmt ")

    synth_fallback = VoiceSynthesizer(
        gemini_api_key="k",
        gemini_tts_model="gemini-3.8-flash-tts",
        piper_executable=str(fake_exe),
        piper_model_path=str(fake_model),
        genai_client=_FakeVoiceClient(fail=True),
        piper_runner=_fake_piper,
    )
    res_piper = synth_fallback.synthesize(TtsRequest(text="Offline speech", backend=TtsBackendChoice.AUTO))
    assert res_piper.success is True
    assert res_piper.backend_used == "piper_offline"
    assert res_piper.fallback_to_client_tts is False


def test_voice_api_endpoints_and_client_fallback_signal(tmp_path: Path) -> None:
    app = create_app(Settings(JARVIS_DATA_DIR=tmp_path, GEMINI_API_KEY=""), use_dpapi=False)
    client = TestClient(app)

    status_headers = _pair_and_headers(client, app, "GET", "/api/v1/voice/status")
    status_res = client.get("/api/v1/voice/status", headers=status_headers)
    assert status_res.status_code == 200
    assert status_res.json()["gemini_tts_model"] == "gemini-3.8-flash-tts"
    assert status_res.json()["piper_ready"] is False

    raw = json.dumps({"text": "Hello", "backend": "auto"}).encode("utf-8")
    # Reuse paired device by generating new signed headers
    dev = app.state.device_store.get("voice-dev-1")
    ts = str(int(time.time()))
    nonce = uuid.uuid4().hex
    sig = sign_request(dev.shared_secret.encode("utf-8"), "POST", "/api/v1/voice/tts", ts, nonce, raw)
    tts_res = client.post(
        "/api/v1/voice/tts",
        content=raw,
        headers={
            "Content-Type": "application/json",
            "X-Jarvis-Device-Id": "voice-dev-1",
            "X-Jarvis-Timestamp": ts,
            "X-Jarvis-Nonce": nonce,
            "X-Jarvis-Signature": sig,
        },
    )
    assert tts_res.status_code == 200
    body = tts_res.json()
    assert body["success"] is False
    assert body["fallback_to_client_tts"] is True
    assert body["backend_used"] == "android_tts_fallback"


def test_gemini_tts_model_fallback_and_v1alpha_config() -> None:
    called_models: list[str] = []

    class _FallbackTtsModels:
        def generate_content(self, **kwargs):
            called_models.append(kwargs["model"])
            if kwargs["model"] == "gemini-3.8-flash-tts":
                raise RuntimeError("503 primary TTS overloaded")
            inline = SimpleNamespace(data=b"\x00\x01" * 16, mime_type="audio/L16;rate=24000")
            part = SimpleNamespace(inline_data=inline)
            cand = SimpleNamespace(content=SimpleNamespace(parts=[part]))
            return SimpleNamespace(candidates=[cand])

    synth = VoiceSynthesizer(
        gemini_api_key="k",
        gemini_tts_model="gemini-3.8-flash-tts",
        gemini_tts_fallback_model="gemini-2.5-flash-preview-tts",
        gemini_tts_api_version="v1alpha",
        genai_client=SimpleNamespace(models=_FallbackTtsModels()),
    )
    assert synth._api_version == "v1alpha"
    res = synth.synthesize(TtsRequest(text="Testing TTS fallback.", backend=TtsBackendChoice.AUTO))
    assert res.success is True
    assert res.backend_used == "gemini_online"
    assert called_models == ["gemini-3.8-flash-tts", "gemini-2.5-flash-preview-tts"]
    assert "gemini-2.5-flash-preview-tts" in res.detail
