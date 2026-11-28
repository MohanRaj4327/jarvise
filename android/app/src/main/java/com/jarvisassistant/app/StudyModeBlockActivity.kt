package com.jarvisassistant.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jarvisassistant.data.actions.JarvisStudyGuardService
import com.jarvisassistant.data.actions.StudyModePreferences
import com.jarvisassistant.ui.components.HudCard
import com.jarvisassistant.ui.theme.JarvisAmber
import com.jarvisassistant.ui.theme.JarvisCyan
import com.jarvisassistant.ui.theme.JarvisTextMuted
import com.jarvisassistant.ui.theme.JarvisTheme
import com.jarvisassistant.ui.theme.JarvisVoid

/**
 * Full-screen JARVIS Study Mode interception screen with timer status and user-controlled emergency exit.
 */
class StudyModeBlockActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val blockedPkg = intent.getStringExtra(JarvisStudyGuardService.EXTRA_BLOCKED_PACKAGE) ?: "Restricted App"
        val attempts = intent.getIntExtra(JarvisStudyGuardService.EXTRA_ATTEMPTS, 1)
        val remaining = intent.getIntExtra(JarvisStudyGuardService.EXTRA_REMAINING_MINUTES, 0)
        val prefs = StudyModePreferences(this)

        setContent {
            JarvisTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = JarvisVoid,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        HudCard {
                            Text(
                                text = "J.A.R.V.I.S. STUDY GUARD ACTIVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = JarvisAmber,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Access paused for $blockedPkg",
                                style = MaterialTheme.typography.headlineSmall,
                                color = JarvisCyan,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = buildString {
                                    append("Study Mode is protecting your focus session.")
                                    if (remaining > 0) append(" Remaining time: $remaining min.")
                                    append(" Blocked attempts this session: $attempts.")
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = JarvisTextMuted,
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Button(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val home = Intent(Intent.ACTION_MAIN).apply {
                                        addCategory(Intent.CATEGORY_HOME)
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    }
                                    startActivity(home)
                                    finish()
                                },
                            ) {
                                Text("Return to Study")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    prefs.setStudySession(active = false, durationMinutes = 0)
                                    finish()
                                },
                            ) {
                                Text("Emergency Exit Study Mode")
                            }
                        }
                    }
                }
            }
        }
    }
}
