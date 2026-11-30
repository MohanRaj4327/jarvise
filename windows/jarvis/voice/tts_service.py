"""Text-to-Speech synthesis using Gemini TTS online with Piper TTS offline fallback."""

import base64
import io
import logging
from pathlib import Path
import subprocess
import tempfile
from typing import Any, Callable
import wave

from google import genai
from google.genai import types

from jarvis.core.contracts import (
    TtsBackendChoice,
    TtsRequest,
    TtsResponse,
    VoiceStatusResponse,
)


def _pcm_l16_to_wav(pcm_bytes: bytes, sample_rate: int = 24000, channels: int = 1) -> bytes:
    """Wrap raw 16-bit signed PCM audio into a standard RIFF WAV container."""
    if pcm_bytes.startswith(b"RIFF"):
        return pcm_bytes
    buf = io.BytesIO()
    with wave.open(buf, "wb") as wf:
        wf.setnchannels(channels)
        wf.setsampwidth(2)
        wf.setframerate(sample_rate)
        wf.writeframes(pcm_bytes)
    return buf.getvalue()


def _default_piper_runner(exe: Path, model: Path, text: str, out_wav: Path) -> None:
    subprocess.run(
        [str(exe), "--model", str(model), "--output_file", str(out_wav)],
        input=text.encode("utf-8"),
        shell=False,
        capture_output=True,
        timeout=30,
        check=True,
    )


class VoiceSynthesizer:
    """Synthesizes speech audio via Gemini TTS (online) or Piper TTS (offline)."""

    def __init__(
        self,
        gemini_api_key: str,
        gemini_tts_model: str,
        gemini_tts_fallback_model: str = "gemini-2.5-flash-preview-tts",
        gemini_tts_api_version: str = "v1alpha",
        timeout_ms: int = 20000,
        default_voice: str = "Kore",
        piper_executable: str = "",
        piper_model_path: str = "",
        genai_client: Any = None,
        piper_runner: Callable[[Path, Path, str, Path], None] | None = None,
        logger: logging.Logger | None = None,
    ) -> None:
        self._api_key = gemini_api_key.strip()
        self._gemini_tts_model = gemini_tts_model
        self._gemini_tts_fallback_model = gemini_tts_fallback_model.strip()
        self._api_version = gemini_tts_api_version.strip() or "v1alpha"
        self._timeout_ms = timeout_ms
        self._default_voice = default_voice
        self._piper_exe = Path(piper_executable) if piper_executable.strip() else None
        self._piper_model = Path(piper_model_path) if piper_model_path.strip() else None
        self._client = genai_client
        self._piper_runner = piper_runner or _default_piper_runner
        self._logger = logger or logging.getLogger("jarvis.voice")

    def status(self) -> VoiceStatusResponse:
        piper_configured = self._piper_exe is not None and self._piper_model is not None
        piper_ready = bool(
            piper_configured
            and self._piper_exe is not None
            and self._piper_model is not None
            and self._piper_exe.is_file()
            and self._piper_model.is_file()
        )
        return VoiceStatusResponse(
            gemini_tts_configured=bool(self._api_key) or self._client is not None,
            gemini_tts_model=self._gemini_tts_model,
            piper_configured=piper_configured,
            piper_ready=piper_ready,
            default_voice=self._default_voice,
        )

    def synthesize(self, req: TtsRequest) -> TtsResponse:
        voice = (req.voice_name or self._default_voice).strip() or self._default_voice
        errors: list[str] = []

        if req.backend in (TtsBackendChoice.AUTO, TtsBackendChoice.GEMINI_ONLINE):
            audio, mime, model_used, err = self._try_gemini(req.text, voice)
            if audio is not None:
                return TtsResponse(
                    success=True,
                    backend_used="gemini_online",
                    mime_type=mime,
                    audio_base64=base64.b64encode(audio).decode("ascii"),
                    fallback_to_client_tts=False,
                    detail=f"Synthesized via {model_used} ({voice}).",
                )
            if err:
                errors.append(f"Gemini TTS: {err}")

        if req.backend in (TtsBackendChoice.AUTO, TtsBackendChoice.PIPER_OFFLINE):
            audio, err = self._try_piper(req.text)
            if audio is not None:
                return TtsResponse(
                    success=True,
                    backend_used="piper_offline",
                    mime_type="audio/wav",
                    audio_base64=base64.b64encode(audio).decode("ascii"),
                    fallback_to_client_tts=False,
                    detail="Synthesized offline via Piper TTS.",
                )
            if err:
                errors.append(f"Piper TTS: {err}")

        return TtsResponse(
            success=False,
            backend_used="android_tts_fallback",
            mime_type="audio/wav",
            audio_base64=None,
            fallback_to_client_tts=True,
            detail="; ".join(errors) if errors else "No server TTS backend available; use Android TextToSpeech.",
        )

    def _get_client(self) -> Any:
        if self._client is not None:
            return self._client
        if not self._api_key:
            return None
        opts = types.HttpOptions(
            api_version=self._api_version,
            timeout=self._timeout_ms,
            retry_options=types.HttpRetryOptions(attempts=2),
        )
        self._client = genai.Client(api_key=self._api_key, http_options=opts)
        return self._client

    def _try_gemini(self, text: str, voice: str) -> tuple[bytes | None, str, str, str | None]:
        client = self._get_client()
        if client is None:
            return None, "audio/wav", self._gemini_tts_model, "GEMINI_API_KEY is not configured"

        models = [self._gemini_tts_model]
        if self._gemini_tts_fallback_model and self._gemini_tts_fallback_model not in models:
            models.append(self._gemini_tts_fallback_model)

        last_err: str | None = None
        for model_id in models:
            try:
                config = types.GenerateContentConfig(
                    response_modalities=["AUDIO"],
                    speech_config=types.SpeechConfig(
                        voice_config=types.VoiceConfig(
                            prebuilt_voice_config=types.PrebuiltVoiceConfig(voice_name=voice)
                        )
                    ),
                )
                response = client.models.generate_content(
                    model=model_id,
                    contents=text,
                    config=config,
                )
                inline = response.candidates[0].content.parts[0].inline_data
                raw_bytes = inline.data
                if isinstance(raw_bytes, str):
                    raw_bytes = base64.b64decode(raw_bytes)
                mime = getattr(inline, "mime_type", None) or "audio/wav"
                if "l16" in mime.lower() or "pcm" in mime.lower():
                    raw_bytes = _pcm_l16_to_wav(raw_bytes)
                    mime = "audio/wav"
                return raw_bytes, mime, model_id, None
            except Exception as exc:
                last_err = f"{model_id}: {exc}"
                self._logger.warning("Gemini TTS model '%s' failed: %s", model_id, exc)
        return None, "audio/wav", self._gemini_tts_model, last_err

    def _try_piper(self, text: str) -> tuple[bytes | None, str | None]:
        if self._piper_exe is None or self._piper_model is None:
            return None, "Piper executable/model path not configured"
        if not self._piper_exe.is_file() or not self._piper_model.is_file():
            return None, "Configured Piper executable or voice model file does not exist"
        try:
            with tempfile.TemporaryDirectory() as tmp_dir:
                out_wav = Path(tmp_dir) / "piper_out.wav"
                self._piper_runner(self._piper_exe, self._piper_model, text, out_wav)
                if not out_wav.is_file():
                    return None, "Piper did not produce an output WAV file"
                return out_wav.read_bytes(), None
        except Exception as exc:
            self._logger.warning("Piper TTS failed: %s", exc)
            return None, str(exc)
