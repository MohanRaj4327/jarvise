# JARVIS 2.0 Physical Device Testing Guide — Lava LXX528

This guide covers end-to-end physical-device testing on your **Lava LXX528** paired with your Windows 11 PC.

## 1. Prerequisites & Debug APK

1. Build or locate the debug APK:
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
   cd android
   .\gradlew.bat :domain:test testDebugUnitTest assembleDebug --no-daemon
   ```
   Exact APK output path:
   `C:\Users\mohan\.jarvis-android-build\_app\outputs\apk\debug\app-debug.apk`

2. Configure Gemini locally on Windows (never commit `.env` or paste keys into Android):
   - Copy `windows\.env.example` to `windows\.env` and set `GEMINI_API_KEY=<your-key>`.
   - Optional offline Piper TTS: set `JARVIS_PIPER_BIN` and `JARVIS_PIPER_MODEL` in `windows\.env`.

## 2. USB Debugging & ADB Installation on Lava LXX528

1. On the Lava LXX528, open **Settings > About phone** and tap **Build number** 7 times.
2. Open **Settings > System > Developer options** and enable **USB debugging**.
3. Connect via USB (File Transfer mode) and accept **Allow USB debugging**.
4. Verify connection and install the APK:
   ```powershell
   $Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
   & $Adb devices -l
   & $Adb install -r "$env:USERPROFILE\.jarvis-android-build\_app\outputs\apk\debug\app-debug.apk"
   ```

## 3. Connecting Lava LXX528 to Windows 11 PC

### Option A — USB / ADB Tunnel (Fastest for Development)
1. Start Windows companion:
   ```powershell
   .\scripts\dev-windows.ps1
   ```
2. Forward phone localhost to Windows localhost:
   ```powershell
   .\scripts\adb-forward.ps1
   ```
3. On Lava LXX528 > **Devices** tab:
   - Leave **Windows Companion URL** as `http://127.0.0.1:8765`.
   - Tap **Diagnostics** -> verify `Companion reachable (Gemini key configured)`.
   - Tap **Start Pairing**, read the 6-digit PIN from the Windows console, enter it, and tap **Verify PIN & Pair**.
   - Confirm **PAIRED** and **WS LIVE** chips turn active.

### Option B — Encrypted Wi-Fi LAN (HTTPS + Certificate Pinning)
1. Ensure Lava LXX528 and your Windows PC are on the same private Wi-Fi network.
2. Allow TCP port `8765` on Windows Private Firewall (run PowerShell as Administrator once):
   ```powershell
   New-NetFirewallRule -DisplayName "JARVIS 2.0 LAN Companion" -Direction Inbound -Protocol TCP -LocalPort 8765 -Profile Private -Action Allow
   ```
3. Launch Windows companion in LAN TLS mode:
   ```powershell
   .\scripts\dev-windows-lan.ps1
   ```
   Note the printed:
   - **Android Companion URL** (e.g., `https://10.245.49.198:8765`)
   - **TLS SHA-256 Pin** (64-hex fingerprint)
4. On Lava LXX528 > **Devices** tab:
   - Enter the `https://<pc-ip>:8765` URL and paste the **TLS SHA-256 Pin**.
   - Tap **Diagnostics** to verify reachability and certificate pinning before pairing.
   - Tap **Start Pairing** -> enter 6-digit PIN -> **Verify PIN & Pair**.

## 4. Vosk Offline Model & Continuous Voice Loop Test

1. Download `vosk-model-small-en-us-0.15` on your PC and extract it so the inner folder is named `vosk-model`.
2. Push it to your Lava LXX528 app storage:
   ```powershell
   & $Adb push vosk-model /data/local/tmp/vosk-model
   & $Adb shell run-as com.jarvisassistant.app cp -r /data/local/tmp/vosk-model files/vosk-model
   ```
3. In JARVIS **Settings**, toggle **Vosk Wake Word ('Jarvis')** ON and grant **Microphone** + **Notifications** permissions.
4. Test continuous hands-free conversation:
   - Say `"Jarvis"` -> confirm JARVIS speaks `"Yes, I'm listening."` and opens command listening without you tapping anything.
   - Say `"Turn on my flashlight"` -> flashlight LED turns on, JARVIS speaks result, then automatically returns to wake-word listening.
   - Say `"Jarvis, what is artificial intelligence?"` -> Gemini answers conversationally, speaks the reply, and returns to wake-word listening.

## 5. Study Mode Mechanisms & Capabilities on Lava LXX528

JARVIS uses two legitimate Android mechanisms and documents their exact boundaries:
1. **Accessibility-based App Guard (`JarvisStudyGuardService`)**:
   - Enabled explicitly by the user in **Android Settings > Accessibility > JARVIS 2.0**.
   - Watches `TYPE_WINDOW_STATE_CHANGED` / `TYPE_WINDOWS_CHANGED`, counts blocked attempts, enforces your Study Duration timer, and opens `StudyModeBlockActivity` with **Return to Study** and **Emergency Exit Study Mode**.
   - *Limitation:* On non-managed phones, a user can always turn off an Accessibility service in Android Settings; Accessibility is a focus guard, not an unbreakable kiosk lock.
2. **UsageStats Detection (`PACKAGE_USAGE_STATS`)**:
   - Enabled in **Settings > Apps > Special app access > Usage access > JARVIS 2.0**.
   - Reports app-usage telemetry and checks recent foreground transitions; it cannot forcefully close other apps by itself.
3. **Device Owner / Managed-Device Restrictions (Enterprise/DPC)**:
   - Unbreakable app suspension (`DevicePolicyManager.setPackagesSuspended` / lock-task mode) requires **Device Owner** provisioning on a factory-reset device (`adb shell dpm set-device-owner ...`) and is intentionally NOT forced on personal phones.

## 6. Full Lava LXX528 Hardware Checklist
- **Gemini Chat & Memory:** `"My project folder is in Documents/JARVIS"` -> `"Open my project folder"` -> `"What is quantum computing?"`
- **Multi-Step Phone + PC:** `"Jarvis, start my study session. Turn on Do Not Disturb, activate Study Mode, and set a 45-minute timer."`
- **Flashlight & Camera LED:** `"Jarvis, turn on my phone flashlight"` / `"turn off"`
- **MediaProjection Screenshot:** `"Jarvis, capture phone screenshot"` -> accept system consent -> re-run -> verify PNG in `files/screenshots/`.
- **Calling:** `"Jarvis, call <contact>"` -> approve confirmation dialog -> verify contact lookup & dial/call.
- **Study Mode:** Select apps + 15m/45m duration in **Focus**, enable Accessibility Guard, try opening YouTube, verify `StudyModeBlockActivity` appears and attempt counter increments.
