# JARVIS 2.0 API Protocol (v1)

Base path: `/api/v1`

## Endpoints (Planned & Implemented Across Phases)

- `GET /api/v1/health` — Unauthenticated liveness & capability metadata (no sensitive host details).
- `GET /api/v1/capabilities` — Unauthenticated list of supported v1 Windows actions and confirmation flags.
- `POST /api/v1/pair/init` — Initiates local pairing challenge (localhost/LAN onboarding).
- `POST /api/v1/pair/complete` — Verifies one-time PIN and issues paired device credentials.
- `GET /api/v1/devices` — Authenticated list of paired devices (secrets omitted).
- `DELETE /api/v1/devices/{device_id}` — Authenticated device revocation.
- `POST /api/v1/assistant/query` — Natural-language understanding + multi-step plan + Windows-side execution.
- `POST /api/v1/commands/execute` — Direct typed execution of an allowlisted Windows action.
- `GET /api/v1/system/info` — Authenticated system metrics & capabilities.
- `GET /api/v1/audit/logs` — Authenticated recent command audit trail (redacted).
- `POST /api/v1/voice/tts` — Synthesizes speech via Gemini TTS (online) or Piper TTS (offline).
- `WS /api/v1/ws/events` — Authenticated real-time status & bidirectional notification channel.

See `shared/api-contracts/v1/contracts.json` for JSON schemas.
