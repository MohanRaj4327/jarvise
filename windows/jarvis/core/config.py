"""Configuration management for JARVIS Windows Companion."""

from functools import lru_cache
from pathlib import Path
from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


_WINDOWS_ROOT = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    """Runtime settings loaded from environment variables or local windows/.env file."""

    model_config = SettingsConfigDict(
        env_file=(_WINDOWS_ROOT / ".env", ".env"),
        env_file_encoding="utf-8",
        extra="ignore",
    )

    app_name: str = "JARVIS 2.0 Windows Companion"
    app_version: str = "2.0.0"
    api_version: str = "v1"
    environment: str = Field(default="development", alias="JARVIS_ENV")
    host: str = Field(default="127.0.0.1", alias="JARVIS_HOST")
    port: int = Field(default=8765, alias="JARVIS_PORT")

    gemini_api_key: str = Field(default="", alias="GEMINI_API_KEY")
    gemini_model: str = Field(default="gemini-4-hydrogen", alias="JARVIS_GEMINI_MODEL")
    gemini_tts_model: str = Field(default="gemini-3.8-flash-tts", alias="JARVIS_GEMINI_TTS_MODEL")
    gemini_tts_voice: str = Field(default="Kore", alias="JARVIS_GEMINI_TTS_VOICE")
    piper_executable: str = Field(default="", alias="JARVIS_PIPER_BIN")
    piper_model_path: str = Field(default="", alias="JARVIS_PIPER_MODEL")

    tls_cert_path: str = Field(default="", alias="JARVIS_TLS_CERT")
    tls_key_path: str = Field(default="", alias="JARVIS_TLS_KEY")

    data_dir: Path = Field(default=_WINDOWS_ROOT / ".jarvis_data", alias="JARVIS_DATA_DIR")
    max_clock_skew_seconds: int = 60
    nonce_ttl_seconds: int = 300


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    """Return cached runtime settings."""
    return Settings()
