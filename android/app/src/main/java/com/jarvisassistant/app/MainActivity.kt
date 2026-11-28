package com.jarvisassistant.app

import android.Manifest
import android.app.AppOpsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.jarvisassistant.data.actions.AndroidActionDispatcher
import com.jarvisassistant.data.actions.AndroidScreenshotManager
import com.jarvisassistant.data.actions.StudyModePreferences
import com.jarvisassistant.data.companion.JarvisWebSocketClient
import com.jarvisassistant.data.companion.OkHttpCompanionClient
import com.jarvisassistant.data.companion.WebSocketStatus
import com.jarvisassistant.data.memory.LocalConversationStore
import com.jarvisassistant.data.memory.SavedChatMessage
import com.jarvisassistant.data.security.AndroidCredentialStore
import com.jarvisassistant.data.voice.AndroidTextToSpeechEngine
import com.jarvisassistant.data.voice.JarvisWakeWordForegroundService
import com.jarvisassistant.data.voice.RemoteAudioPlayer
import com.jarvisassistant.data.voice.VoiceDictationManager
import com.jarvisassistant.domain.companion.CompanionCredentials
import com.jarvisassistant.features.dashboard.ChatEntry
import com.jarvisassistant.features.dashboard.TtsBackend
import com.jarvisassistant.features.main.ConversationStorageBridge
import com.jarvisassistant.features.main.CredentialStorageBridge
import com.jarvisassistant.features.main.JarvisMainViewModel
import com.jarvisassistant.features.main.StudyModeBridge
import com.jarvisassistant.features.main.VoiceBridge
import com.jarvisassistant.features.main.WebSocketBridge
import com.jarvisassistant.ui.JarvisAppRoot
import com.jarvisassistant.ui.theme.JarvisTheme

class MainActivity : ComponentActivity(), VoiceBridge {
    private val mainViewModel: JarvisMainViewModel by viewModels()

    private lateinit var ttsEngine: AndroidTextToSpeechEngine
    private lateinit var remoteAudioPlayer: RemoteAudioPlayer
    private lateinit var dictationManager: VoiceDictationManager
    private lateinit var screenshotManager: AndroidScreenshotManager
    private lateinit var actionDispatcher: AndroidActionDispatcher
    private lateinit var credentialStore: AndroidCredentialStore
    private lateinit var webSocketClient: JarvisWebSocketClient

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        grants[Manifest.permission.RECORD_AUDIO]?.let { granted ->
            mainViewModel.updatePermissionStatus("Microphone", granted)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            grants[Manifest.permission.POST_NOTIFICATIONS]?.let { granted ->
                mainViewModel.updatePermissionStatus("Notifications", granted)
            }
        }
        if (grants.containsKey(Manifest.permission.READ_CONTACTS) || grants.containsKey(Manifest.permission.CALL_PHONE)) {
            mainViewModel.updatePermissionStatus("Contacts & Phone", hasContactsAndPhonePermission())
        }
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        screenshotManager.storeConsentResult(res.resultCode, res.data)
    }

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                JarvisWakeWordForegroundService.ACTION_WAKE_DETECTED -> {
                    val trailing = intent.getStringExtra(JarvisWakeWordForegroundService.EXTRA_TRAILING_COMMAND)
                    mainViewModel.onWakeWordDetected(trailing)
                }
                JarvisWakeWordForegroundService.ACTION_STATUS_BROADCAST -> {
                    val available = intent.getBooleanExtra(JarvisWakeWordForegroundService.EXTRA_AVAILABLE, false)
                    val status = intent.getStringExtra(JarvisWakeWordForegroundService.EXTRA_STATUS)
                    if (!status.isNullOrBlank()) {
                        mainViewModel.onWakeWordServiceStatus(available, status)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        ttsEngine = AndroidTextToSpeechEngine(
            context = this,
            onSpeakingStateChanged = { speaking -> mainViewModel.onSpeakingChanged(speaking) },
            onError = { err -> mainViewModel.onVoiceError(err) },
        )
        remoteAudioPlayer = RemoteAudioPlayer(
            context = this,
            onStateChanged = { speaking -> mainViewModel.onSpeakingChanged(speaking) },
            onError = { err -> mainViewModel.onVoiceError(err) },
        )
        dictationManager = VoiceDictationManager(
            context = this,
            onTranscript = { text, isFinal -> mainViewModel.onSpeechTranscript(text, isFinal) },
            onFailure = { reason, isTimeout -> mainViewModel.onVoiceError(reason, isTimeout) },
        )
        screenshotManager = AndroidScreenshotManager(this)
        actionDispatcher = AndroidActionDispatcher(
            context = this,
            screenshotManager = screenshotManager,
            onRequestScreenCaptureConsent = {
                screenCaptureLauncher.launch(screenshotManager.createConsentIntent())
            },
            onRequestCallPermissions = {
                permissionLauncher.launch(
                    arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE),
                )
            },
        )
        credentialStore = AndroidCredentialStore(this)
        val conversationStore = LocalConversationStore(this)
        webSocketClient = JarvisWebSocketClient(
            onStatusChanged = { status, detail ->
                runOnUiThread {
                    mainViewModel.onWebSocketStateChanged(status == WebSocketStatus.CONNECTED, detail)
                }
            },
        )

        mainViewModel.attachVoiceBridge(this)
        mainViewModel.attachAndroidExecutor(actionDispatcher)
        mainViewModel.attachConversationStorage(
            object : ConversationStorageBridge {
                override fun loadConversationId(): String? = conversationStore.loadConversationId()
                override fun saveConversationId(id: String) = conversationStore.saveConversationId(id)
                override fun loadHistory(): List<ChatEntry> = conversationStore.loadMessages().map {
                    ChatEntry(it.id, it.isUser, it.text, it.timestampLabel, it.statusBadge)
                }
                override fun saveHistory(entries: List<ChatEntry>) = conversationStore.saveMessages(
                    entries.map { SavedChatMessage(it.id, it.isUser, it.text, it.timestampLabel, it.statusBadge) }
                )
            }
        )
        mainViewModel.attachCompanionBridge(
            client = OkHttpCompanionClient(),
            storage = object : CredentialStorageBridge {
                override fun getOrCreateDeviceId(): String = credentialStore.getOrCreateDeviceId()
                override fun loadCredentials(): CompanionCredentials? = credentialStore.loadCredentials()
                override fun saveCredentials(credentials: CompanionCredentials) = credentialStore.saveCredentials(credentials)
                override fun clearCredentials() = credentialStore.clearCredentials()
            },
            wsBridge = object : WebSocketBridge {
                override fun connect(credentials: CompanionCredentials) = webSocketClient.connect(credentials)
                override fun disconnect() = webSocketClient.disconnect()
            },
        )
        val studyPrefs = StudyModePreferences(this)
        mainViewModel.attachStudyModeBridge(
            object : StudyModeBridge {
                override fun isStudyModeActive(): Boolean = studyPrefs.isStudyModeActive()
                override fun getRemainingMinutes(): Int? = studyPrefs.getRemainingMinutes()
                override fun getBlockedAttempts(): Int = studyPrefs.getBlockedAttemptsCount()
                override fun getRestrictedApps(): List<String> = studyPrefs.getRestrictedApps()
                override fun setRestrictedApps(apps: List<String>) = studyPrefs.setRestrictedApps(apps)
                override fun setDurationMinutes(minutes: Int) = studyPrefs.setDurationMinutes(minutes)
                override fun isAccessibilityGuardEnabled(): Boolean = studyPrefs.isAccessibilityGuardEnabled()
                override fun isUsageAccessGranted(): Boolean = studyPrefs.isUsageAccessGranted()
                override fun openAccessibilitySettings() {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                override fun openUsageAccessSettings() {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
            }
        )
        syncRuntimePermissions()
        registerWakeReceiver()

        setContent {
            JarvisTheme {
                JarvisAppRoot(viewModel = mainViewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncRuntimePermissions()
        mainViewModel.syncStudyModeState()
        mainViewModel.refreshBatteryTelemetry()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(wakeReceiver) }
        mainViewModel.detachAndroidExecutor()
        mainViewModel.detachVoiceBridge()
        dictationManager.release()
        remoteAudioPlayer.stop()
        ttsEngine.release()
        webSocketClient.shutdown()
        super.onDestroy()
    }

    override fun hasMicrophonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasContactsAndPhonePermission(): Boolean {
        val contacts = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        val call = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED
        return contacts && call
    }

    private fun hasUsageAccessPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    override fun requestMicrophonePermission() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    override fun startDictation() {
        dictationManager.startListening()
    }

    override fun stopDictation() {
        dictationManager.stopListening()
    }

    override fun startWakeWordService() {
        val intent = Intent(this, JarvisWakeWordForegroundService::class.java).apply {
            action = JarvisWakeWordForegroundService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    override fun pauseWakeWordMic() {
        val intent = Intent(this, JarvisWakeWordForegroundService::class.java).apply {
            action = JarvisWakeWordForegroundService.ACTION_PAUSE
        }
        startService(intent)
    }

    override fun resumeWakeWordMic() {
        val intent = Intent(this, JarvisWakeWordForegroundService::class.java).apply {
            action = JarvisWakeWordForegroundService.ACTION_RESUME
        }
        startService(intent)
    }

    override fun stopWakeWordService() {
        val intent = Intent(this, JarvisWakeWordForegroundService::class.java).apply {
            action = JarvisWakeWordForegroundService.ACTION_STOP
        }
        startService(intent)
    }

    override fun stopSpeech() {
        ttsEngine.stop()
        remoteAudioPlayer.stop()
    }

    override fun speak(text: String, backend: TtsBackend, onFinished: (Boolean) -> Unit) {
        ttsEngine.speak(text, onFinished)
    }

    override fun playRemoteAudio(wavBytes: ByteArray, onFinished: (Boolean) -> Unit): Boolean =
        remoteAudioPlayer.playWavBytes(wavBytes, onFinished)

    private fun syncRuntimePermissions() {
        mainViewModel.updatePermissionStatus("Microphone", hasMicrophonePermission())
        mainViewModel.updatePermissionStatus("Contacts & Phone", hasContactsAndPhonePermission())
        mainViewModel.updatePermissionStatus("Usage Access", hasUsageAccessPermission())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            mainViewModel.updatePermissionStatus("Notifications", notifGranted)
        } else {
            mainViewModel.updatePermissionStatus("Notifications", true)
        }
    }

    private fun registerWakeReceiver() {
        val filter = IntentFilter().apply {
            addAction(JarvisWakeWordForegroundService.ACTION_WAKE_DETECTED)
            addAction(JarvisWakeWordForegroundService.ACTION_STATUS_BROADCAST)
        }
        ContextCompat.registerReceiver(this, wakeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}
