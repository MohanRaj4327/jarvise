package com.jarvisassistant.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.jarvisassistant.data.voice.AndroidTextToSpeechEngine
import com.jarvisassistant.data.voice.JarvisWakeWordForegroundService
import com.jarvisassistant.data.voice.VoiceDictationManager
import com.jarvisassistant.features.dashboard.TtsBackend
import com.jarvisassistant.features.main.JarvisMainViewModel
import com.jarvisassistant.features.main.VoiceBridge
import com.jarvisassistant.ui.JarvisAppRoot
import com.jarvisassistant.ui.theme.JarvisTheme

class MainActivity : ComponentActivity(), VoiceBridge {
    private val mainViewModel: JarvisMainViewModel by viewModels()

    private lateinit var ttsEngine: AndroidTextToSpeechEngine
    private lateinit var dictationManager: VoiceDictationManager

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
    }

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                JarvisWakeWordForegroundService.ACTION_WAKE_DETECTED -> {
                    val trailing = intent.getStringExtra(JarvisWakeWordForegroundService.EXTRA_TRAILING_COMMAND)
                    mainViewModel.onWakeWordDetected(trailing)
                }
                JarvisWakeWordForegroundService.ACTION_STATUS_BROADCAST -> {
                    val status = intent.getStringExtra(JarvisWakeWordForegroundService.EXTRA_STATUS)
                    if (!status.isNullOrBlank()) {
                        mainViewModel.onVoiceError(status)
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
        dictationManager = VoiceDictationManager(
            context = this,
            onTranscript = { text, isFinal -> mainViewModel.onSpeechTranscript(text, isFinal) },
            onFailure = { reason -> mainViewModel.onVoiceError(reason) },
        )

        mainViewModel.attachVoiceBridge(this)
        syncRuntimePermissions()
        registerWakeReceiver()

        setContent {
            JarvisTheme {
                JarvisAppRoot(viewModel = mainViewModel)
            }
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(wakeReceiver) }
        mainViewModel.detachVoiceBridge()
        dictationManager.release()
        ttsEngine.release()
        super.onDestroy()
    }

    override fun hasMicrophonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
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

    override fun stopWakeWordService() {
        val intent = Intent(this, JarvisWakeWordForegroundService::class.java).apply {
            action = JarvisWakeWordForegroundService.ACTION_STOP
        }
        startService(intent)
    }

    override fun speak(text: String, backend: TtsBackend) {
        // Remote Gemini/Piper WAV playback activates in Phase 8 transport bridge;
        // Android TextToSpeech provides immediate local audio output and fallback.
        ttsEngine.speak(text)
    }

    private fun syncRuntimePermissions() {
        mainViewModel.updatePermissionStatus("Microphone", hasMicrophonePermission())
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
