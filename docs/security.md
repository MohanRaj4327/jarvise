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
5. **Encrypted LAN & Localhost Transport:** Windows binds `127.0.0.1:8765` by default for USB ADB forwarding. LAN Wi-Fi mode (`scripts/dev-windows-lan.ps1`) enables HTTPS with a local SAN X.509 certificate and SHA-256 leaf-certificate fingerprint pinning on Android (`network_security_config.xml` keeps cleartext traffic disabled globally except `127.0.0.1`, `localhost`, and `10.0.2.2`).
6. **Memory & Prompt-Injection Protection:** `MemoryStore` blocks secret/password/API-key storage, redacts sensitive tokens, caps entries/lengths, and isolates preferences inside `<user_preferences_data>` tags in Gemini prompts.
7. **Sensitive Action Confirmation:** Calls, workstation lock, destructive file operations, or unconfirmed multi-step actions require explicit user confirmation.
8. **Android OS Boundaries:** JARVIS never attempts to bypass PIN/biometric locks, MediaProjection consent, DND policy access, or Accessibility settings.
9. **Redacted Logging:** Authorization headers, signatures, pairing secrets, and API keys (`AIza...`, `GEMINI_API_KEY`) are masked in logs.
