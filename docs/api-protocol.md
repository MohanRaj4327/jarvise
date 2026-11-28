# JARVIS 2.0 API Protocol (v1)

Base path: `/api/v1`

## Endpoints (Planned & Implemented Across Phases)

- `GET /api/v1/health` — Unauthenticated liveness & capability metadata (no sensitive host details).
- `GET /api/v1/capabilities` — Unauthenticated list of supported v1 Windows actions and confirmation flags.
- `POST /api/v1/pair/init` — Initiates local pairing challenge (localhost/LAN onboarding).
- `POST /api/v1/pair/complete` — Verifies one-time PIN and issues paired device credentials.
- `GET /api/v1/devices` — Authenticated list of paired devices (secrets omitted).
- `DELETE /api/v1/devices/{device_id}` — Authenticated device revocation.
- `POST /api/v1/assistant/query` — Natural-language understanding (Gemini `gemini-4-hydrogen` + deterministic offline fallback), multi-turn context, multi-step planning, confirmation gating, and truthful Windows execution (`pending_client_steps` returned for Android).
- `POST /api/v1/assistant/step-results` — Closed-loop reporting of Android-executed `pending_client_steps` back into Windows conversation memory.
- `GET /api/v1/automation/routines` — Authenticated list of cross-device automation routines.
- `POST /api/v1/automation/trigger` — Triggers an allowlisted cross-device routine (`deep_study_sync`, `morning_briefing_sync`, `lockdown_sync`).
- `GET /api/v1/conversations/{conversation_id}` — Authenticated conversation turn history and pending confirmations.
- `DELETE /api/v1/conversations/{conversation_id}` — Authenticated deletion of a stored conversation thread.
- `GET /api/v1/memory` — Authenticated list of long-term SQLite user preferences and facts.
- `PUT /api/v1/memory/{key}` — Authenticated upsert of a long-term memory entry (secret-redacted).
- `DELETE /api/v1/memory/{key}` — Authenticated deletion of a long-term memory entry.
- `POST /api/v1/commands/execute` — Direct typed execution of an allowlisted Windows action.
- `GET /api/v1/system/info` — Authenticated system metrics & capabilities.
- `GET /api/v1/audit/logs` — Authenticated recent command audit trail (redacted).
- `GET /api/v1/voice/status` — Authenticated availability check for Gemini TTS (`gemini-3.8-flash-tts`) and Piper offline TTS.
- `POST /api/v1/voice/tts` — Synthesizes speech via Gemini TTS (online) or Piper TTS (offline), signaling `fallback_to_client_tts` when Android `TextToSpeech` should speak locally.
- `WS /api/v1/ws/events` — Authenticated real-time status & bidirectional notification channel.

See `shared/api-contracts/v1/contracts.json` for JSON schemas.
