# JARVIS 2.0

A cross-device personal AI assistant spanning **Android (Kotlin + Jetpack Compose)** and **Windows 11 (Python + FastAPI)**, powered by the **Google Gemini API** with offline/online speech pipelines and HMAC-authenticated phone-to-PC communication.

## Architecture Overview

- **`android/`** — Clean Architecture + MVVM Jetpack Compose app (`com.jarvisassistant.app`, Min SDK 29)
  - `:app` — Application entrypoint, DI wiring, foreground service bindings, permissions
  - `:core` — Crypto/HMAC utilities, secure config, redacted logging, permission & OS helpers
  - `:domain` — Pure Kotlin models, use cases, local intent planner, HMAC signer, companion & voice interfaces
  - `:data` — Android Keystore AES-256-GCM credential store, OkHttp HMAC client, Vosk wake-word service, SpeechRecognizer, Android TTS, MediaProjection & phone-control dispatchers
  - `:features` — ViewModels & screen state machines
  - `:ui` — Futuristic blue/cyan JARVIS Compose theme, animated HUD orb, navigation, screens
- **`windows/`** — Modular Python 3.12 + FastAPI companion service (`127.0.0.1` by default)
  - `jarvis/api/` — Versioned `/api/v1` REST & WebSocket endpoints
  - `jarvis/ai/` — Google Gemini (`gemini-4-hydrogen`) structured planner, deterministic offline NLU fallback, conversation & SQLite long-term memory
  - `jarvis/automation/` — Cross-device automation routines (`deep_study_sync`, `morning_briefing_sync`, `lockdown_sync`)
  - `jarvis/actions/` — Allowlisted Windows controls (apps, approved folders/files, volume, screenshot, lock, sysinfo, media, YouTube search)
  - `jarvis/security/` — HMAC-SHA256 request verification, nonce replay cache, timestamp skew window, DPAPI storage, pairing with lockout & rate limiting
  - `jarvis/voice/` — Voice synthesis (Gemini TTS `gemini-3.8-flash-tts` online + Piper TTS offline + Android TTS fallback signal)
- **`shared/api-contracts/`** — Versioned JSON schemas & protocol specifications shared across Android and Windows
- **`docs/`** — Architecture, security model, protocol specification, setup guides, and phase tracking
- **`scripts/`** — Local dev, test, and ADB USB-forwarding helper scripts

## Quick Start

### Windows Companion
Set `GEMINI_API_KEY` in your local environment (or `windows/.env` — never commit secrets), and optionally `JARVIS_PIPER_BIN` / `JARVIS_PIPER_MODEL` for offline Piper TTS:
```powershell
.\scripts\dev-windows.ps1
```
Run tests:
```powershell
.\scripts\test-windows.ps1
```

### Android App
```powershell
.\scripts\test-android.ps1
```

### USB Development Bridge (ADB)
```powershell
.\scripts\adb-forward.ps1
```

## Documentation
- [Architecture](docs/architecture.md)
- [Security Model](docs/security.md)
- [API Protocol v1](docs/api-protocol.md)
- [Development Roadmap & Status](docs/development-phases.md)
- [Windows Companion Setup](docs/windows-setup.md)
- [Android Setup](docs/android-setup.md)
- [Physical Android Device Testing Guide](docs/physical-device-testing.md)
