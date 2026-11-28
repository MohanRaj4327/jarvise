# JARVIS 2.0 Physical Android Device Testing Guide

This guide covers end-to-end verification on a physical Android smartphone (Android 10 / API 29+) paired with a Windows 11 host.

## 1. Prerequisites & APK Build

1. Build the latest debug APK from `android/`:
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
   cd android
   .\gradlew.bat :domain:test testDebugUnitTest assembleDebug --no-daemon
   ```
   The generated APK is written to:
   `%USERPROFILE%\.jarvis-android-build\_app\outputs\apk\debug\app-debug.apk`

2. On your Windows PC, verify Android SDK Platform-Tools (`adb.exe`):
   ```powershell
   $Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
   & $Adb version
   ```
   *(If missing, install **Android SDK Platform-Tools** via Android Studio SDK Manager.)*

## 2. USB Debugging & ADB Connection

1. On your Android phone, open **Settings > About phone** and tap **Build number** 7 times to unlock Developer Options.
2. Open **Settings > System > Developer options** and enable **USB debugging**.
3. Connect the phone via USB, select **File Transfer / MTP**, and tap **Allow** on the **Allow USB debugging?** RSA fingerprint dialog.
4. Verify the device is authorized:
   ```powershell
   & $Adb devices
   ```
   Ensure it shows `<serial>    device` (not `unauthorized`).

## 3. APK Installation

Install the debug APK onto the connected phone:
```powershell
& $Adb install -r "$env:USERPROFILE\.jarvis-android-build\_app\outputs\apk\debug\app-debug.apk"
```

## 4. Windows Companion & USB/ADB Forwarding

1. Set `GEMINI_API_KEY` in `windows/.env` (optional for AI brain + Gemini TTS; never commit `.env`), or in PowerShell:
   ```powershell
   $env:GEMINI_API_KEY = "<your-gemini-api-key>"
   ```
2. Start the Windows companion (binds to `127.0.0.1:8765`):
   ```powershell
   .\scripts\dev-windows.ps1
   ```
3. In a second terminal, establish the USB ADB reverse tunnel:
   ```powershell
   .\scripts\adb-forward.ps1
   ```
   Confirm `usb:127.0.0.1:8765 -> tcp:8765` appears in `adb reverse --list`.

## 5. Phone-to-PC Pairing Verification

### A. Over USB / ADB (Default Secure Path)
1. Open **JARVIS 2.0** on Android and go to the **Devices** tab.
2. Confirm **Windows Companion URL** is `http://127.0.0.1:8765`.
3. Tap **USB / ADB**, then tap **Start Pairing**.
4. Read the 6-digit one-time PIN printed in the Windows companion console (`[JARVIS PAIRING] Enter this 6-digit PIN...`).
5. Enter the 6-digit PIN in Android and tap **Verify PIN & Pair**.
6. Confirm status switches to **PAIRED**, `Check Health` displays Windows host CPU/RAM telemetry, and test restarting the app to verify Android Keystore credential persistence.

### B. Over Local Wi-Fi (Security Notice)
- `android/app/src/main/res/xml/network_security_config.xml` intentionally sets `<base-config cleartextTrafficPermitted="false" />` and allows plain HTTP only for `127.0.0.1`, `localhost`, and `10.0.2.2`.
- To pair over Wi-Fi without weakening cleartext protection, place a local TLS reverse proxy (e.g., Caddy or `uvicorn` with a locally trusted HTTPS certificate) in front of `127.0.0.1:8765`, bind LAN access only after reviewing your Windows Defender Firewall private-network rules, and enter `https://<windows-lan-ip>:<port>` in the Devices tab.

## 6. Permissions, Foreground Service & Vosk Model Setup

1. **Microphone & Notifications**:
   - Tap the central **Orb** or **Voice Input** mic icon on the Dashboard, or toggle **Vosk Wake Word** in **Settings**.
   - Grant **Allow while using the app** for Microphone (`RECORD_AUDIO`) and **Allow** for Notifications (`POST_NOTIFICATIONS` on Android 13+).
2. **Vosk Offline Model Installation**:
   - Download a small English Vosk model (e.g., `vosk-model-small-en-us-0.15`) on your PC and unpack it so `am/`, `conf/`, `graph/`, etc. sit inside a folder named `vosk-model`.
   - Push it into the app's private files directory using `adb`:
     ```powershell
     & $Adb shell run-as com.jarvisassistant.app mkdir -p files/vosk-model
     # Or push to /data/local/tmp/vosk-model first, then copy via run-as into files/vosk-model
     ```
   - Without `filesDir/vosk-model`, toggling Wake Word safely stops the foreground service and reports `Offline Vosk model not found...` instead of crashing.
3. **Contacts & Phone (`READ_CONTACTS`, `CALL_PHONE`)**:
   - Trigger `"Jarvis, call <contact>"` and approve the confirmation dialog; Android prompts for Contacts/Phone runtime permissions and opens either direct call (`CALL_PHONE` granted) or pre-filled dialer (`ACTION_DIAL` fallback).
4. **Usage Access (`PACKAGE_USAGE_STATS`)**:
   - Grant via **Android Settings > Apps > Special app access > Usage access > JARVIS 2.0**.
5. **Study Mode Accessibility Guard (Optional)**:
   - Grant via **Android Settings > Accessibility > JARVIS 2.0** if you want OS-level app redirection when Study Mode is active.

## 7. Hardware Feature Checklist (Execute on Device)

- **Wake word**: Enable **Vosk Wake Word** in Settings, verify the persistent foreground microphone notification appears, and speak `"Jarvis, turn on my phone flashlight"`.
- **Speech recognition & TTS**: Tap the mic icon, speak a command, verify transcript accuracy and spoken reply via selected TTS backend (Gemini / Piper / Android TTS fallback).
- **Flashlight**: Run `"Jarvis, turn on my phone flashlight"` then `"Jarvis, turn off my phone flashlight"` and inspect camera LED.
- **Screenshot consent**: Run `"Jarvis, capture phone screenshot"`, approve Android's **MediaProjection** system dialog, re-run capture, and verify PNG saved in `files/screenshots/`.
- **Calling**: Run `"Jarvis, call <test contact>"`, confirm the dialog, and verify confirmation gate + dial/call behavior.
- **Study Mode**: Enable **Study Mode** in **Focus**, open a restricted app (e.g., YouTube), and verify redirection back to JARVIS when Study Guard Accessibility is enabled.
- **Multi-Device Commands**: Run `"Jarvis, open YouTube and search for Hukum by Anirudh"` and `"Deep Study Sync"` from Focus, verifying Windows browser launch, Windows volume change, and Android Study Mode activation.
