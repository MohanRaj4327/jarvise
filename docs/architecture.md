# JARVIS 2.0 Architecture

## System Topology

JARVIS 2.0 is a dual-device assistant system composed of:

1. **Android Client (`android/`)**
   - Built with Kotlin, Jetpack Compose, Coroutines/Flow, Room, and Clean Architecture (`:app`, `:core`, `:domain`, `:data`, `:features`, `:ui`).
   - Acts as the portable voice/touch HUD, local phone-control executor, and authenticated controller for the Windows companion.
2. **Windows 11 Companion (`windows/`)**
   - Built with Python 3.12, FastAPI, Pydantic v2, and Uvicorn.
   - Binds to `127.0.0.1:8765` by default for localhost/ADB-bridge development and can be switched to trusted LAN Wi-Fi binding only after device pairing is completed.
   - Hosts the Google Gemini orchestration engine, structured multi-step planner, allowlisted Windows action executors, and optional Gemini/Piper TTS endpoints.
3. **Shared Contracts (`shared/api-contracts/`)**
   - Versioned `/api/v1` schemas ensuring Android and Windows agree on intents, parameters, execution statuses, and HMAC signing rules.

## Execution Truthfulness Principle

Every command returns a typed `CommandResult` with an explicit `status` (`success`, `failed`, `clarification_required`, `confirmation_required`, `blocked`, `unsupported`). Neither the AI planner nor the UI ever fabricates completion (e.g. opening YouTube search returns `"Opened YouTube search results for ..."` and never claims `"Playing ..."`).
