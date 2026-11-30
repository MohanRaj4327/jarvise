# Android Setup

1. Open `android/` in Android Studio (or run via CLI with `JAVA_HOME` set to Android Studio JBR).
2. Ensure `android/local.properties` points to your Android SDK (`sdk.dir=...`). It is gitignored.
3. Minimum SDK is API 29; Compile SDK is API 37 (`android-37.0`); Target SDK is 36.
4. For USB debugging against the Windows companion bound to `127.0.0.1:8765`:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\scripts\adb-forward.ps1
   ```
5. Run unit tests & build APK:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\scripts\test-android.ps1
   ```
