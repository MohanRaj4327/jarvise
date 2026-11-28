package com.jarvisassistant.features.dashboard

import com.jarvisassistant.domain.voice.VoiceState

enum class AssistantMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR,
}

enum class ConnectionTransport {
    DISCONNECTED,
    USB_ADB,
    LAN_WIFI,
}

enum class TtsBackend {
    GEMINI_ONLINE,
    PIPER_OFFLINE,
    ANDROID_TTS,
}

data class ChatEntry(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val timestampLabel: String,
    val statusBadge: String? = null,
)

data class PendingConfirmation(
    val id: String,
    val title: String,
    val description: String,
    val targetDevice: String,
    val action: String,
)

data class RoutineSummary(
    val id: String,
    val name: String,
    val scheduleLabel: String,
    val enabled: Boolean,
)

data class PermissionStatus(
    val name: String,
    val granted: Boolean,
    val purpose: String,
)

data class JarvisUiState(
    val currentDestination: String = "dashboard",
    val assistantName: String = "J.A.R.V.I.S. 2.0",
    val assistantMode: AssistantMode = AssistantMode.IDLE,
    val voiceState: VoiceState = VoiceState.IDLE,
    val statusHeadline: String = "Systems Nominal",
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhrase: String = "Jarvis",
    val connectionTransport: ConnectionTransport = ConnectionTransport.DISCONNECTED,
    val pcEndpointUrl: String = "http://127.0.0.1:8765",
    val pinnedCertSha256: String = "",
    val pcPaired: Boolean = false,
    val pcDeviceName: String = "Windows 11 Workstation",
    val pairingId: String? = null,
    val pairingPinInput: String = "",
    val pairingStatusMessage: String? = null,
    val pcTelemetrySummary: String? = null,
    val diagnosticsReport: String? = null,
    val wsConnected: Boolean = false,
    val batteryPercent: Int? = null,
    val studyModeActive: Boolean = false,
    val studyDurationMinutes: Int = 45,
    val studyRemainingMinutes: Int? = null,
    val studyBlockedAttempts: Int = 0,
    val studyAccessibilityEnabled: Boolean = false,
    val studyUsageAccessEnabled: Boolean = false,
    val availableRestrictionApps: List<String> = listOf("YouTube", "Instagram", "Discord", "TikTok", "Reddit", "WhatsApp", "Netflix", "Chrome"),
    val restrictedApps: List<String> = listOf("YouTube", "Instagram", "Discord", "TikTok", "Reddit"),
    val routines: List<RoutineSummary> = listOf(
        RoutineSummary("morning_brief", "Morning Briefing", "Daily 07:30", true),
        RoutineSummary("study_lock", "Deep Study Block", "Weekdays 19:00", false),
    ),
    val chatEntries: List<ChatEntry> = listOf(
        ChatEntry(
            id = "welcome",
            isUser = false,
            text = "J.A.R.V.I.S. 2.0 online. Pair your Windows companion or issue a phone command to begin.",
            timestampLabel = "Ready",
            statusBadge = "NOMINAL",
        ),
    ),
    val draftInput: String = "",
    val pendingConfirmation: PendingConfirmation? = null,
    val selectedTtsBackend: TtsBackend = TtsBackend.ANDROID_TTS,
    val permissions: List<PermissionStatus> = listOf(
        PermissionStatus("Microphone", false, "Wake word & voice commands"),
        PermissionStatus("Contacts & Phone", false, "Confirmed voice calling"),
        PermissionStatus("Usage Access", false, "App usage telemetry & Study Mode"),
        PermissionStatus("Notifications", false, "Foreground assistant & routines"),
    ),
)
