# Windows 11 Companion Setup

1. Ensure Python 3.11+ (tested with Python 3.12.10) is installed.
2. Copy `windows/.env.example` to `windows/.env` and set `GEMINI_API_KEY` locally (never commit `.env`).
3. Start the companion bound to `127.0.0.1:8765`:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\scripts\dev-windows.ps1
   ```
4. Run tests:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\scripts\test-windows.ps1
   ```
