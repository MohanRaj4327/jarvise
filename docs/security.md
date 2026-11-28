# JARVIS 2.0 Security Model

## Core Principles

1. **No Hardcoded Secrets:** API keys (`GEMINI_API_KEY`) and pairing secrets live in local environment variables, Android Keystore-backed `EncryptedSharedPreferences`, or Windows DPAPI/protected local storage — never in git.
2. **No Arbitrary Shell Execution:** Windows actions use strict allowlists (`apps`, `approved_folders`, `file_operations`) and safe APIs (`ctypes`, `subprocess` without `shell=True` using verified paths).
3. **Authenticated Device Pairing:** Phone-to-PC trust requires an explicit time-limited pairing handshake (6-digit one-time PIN displayed on PC, locked after 5 failed attempts) to exchange a 256-bit shared secret stored in Android Keystore AES-256-GCM and Windows DPAPI.
4. **HMAC-SHA256 + Anti-Replay + Rate Limiting:** Every authenticated request carries `X-Jarvis-Device-Id`, `X-Jarvis-Timestamp`, `X-Jarvis-Nonce`, and `X-Jarvis-Signature` computed over:
   `{METHOD}\n{PATH}\n{TIMESTAMP}\n{NONCE}\n{SHA256_HEX_OF_RAW_BODY}`
   - Timestamp skew outside +/-60 seconds is rejected (`401`).
   - Reused nonces within the TTL window are rejected (`401`).
   - Sliding-window rate limiting guards pairing and assistant query endpoints (`429`).
5. **Sensitive Action Confirmation:** Calls, workstation lock, destructive file operations, or unconfirmed multi-step actions require explicit user confirmation.
6. **Android OS Boundaries:** JARVIS never attempts to bypass PIN/biometric locks or abuse restricted permissions.
7. **Redacted Logging:** Authorization headers, signatures, pairing secrets, and API keys are masked in logs.
