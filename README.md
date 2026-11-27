# JARVIS 2.0

A cross-device personal AI assistant spanning **Android (Kotlin + Jetpack Compose)** and **Windows 11 (Python + FastAPI)**, powered by the **Google Gemini API** with offline/online speech pipelines and HMAC-authenticated phone-to-PC communication.

## Architecture Overview

- **`android/`** — Clean Architecture + MVVM Jetpack Compose app (`com.jarvisassistant.app`, Min SDK 29)
  - `:app` — Application entrypoint, DI wiring, foreground service bindings, permissions
  - `:core` — Crypto/HMAC utilities, secure config, redacted logging, permission & OS helpers
  - `:domain` — Pure Kotlin models, use cases, multi-step planner contracts, repository interfaces
  - `:data` — Room database, encrypted preferences, Gemini REST client, PC companion client, Android device controllers
  - `:features` — ViewModels & screen state machines
  - `:ui` — Futuristic blue/cyan JARVIS Compose theme, animated HUD orb, navigation, screens
- **`windows/`** — Modular Python 3.12 + FastAPI companion service (`127.0.0.1` by default)
  - `jarvis/api/` — Versioned `/api/v1` REST & WebSocket endpoints
  - `jarvis/core/` — Configuration, Pydantic contracts, Gemini AI brain & conversation manager, automation engine
  - `jarvis/actions/` — Allowlisted Windows controls (apps, folders/files, volume, screenshot, lock, sysinfo, media)
  - `jarvis/security/` — HMAC-SHA256 request verification, nonce replay cache, timestamp skew window, DPAPI/credential storage, pairing
  - `jarvis/services/` — Voice/TTS adapters (Gemini TTS + Piper offline TTS + Vosk STT)
- **`shared/api-contracts/`** — Versioned JSON schemas & protocol specifications shared across Android and Windows
- **`docs/`** — Architecture, security model, protocol specification, setup guides, and phase tracking
- **`scripts/`** — Local dev, test, and ADB USB-forwarding helper scripts

## Quick Start

### Windows Companion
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
