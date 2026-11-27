package com.jarvisassistant.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.jarvisassistant.features.main.JarvisMainViewModel
import com.jarvisassistant.ui.JarvisAppRoot
import com.jarvisassistant.ui.theme.JarvisTheme

class MainActivity : ComponentActivity() {
    private val mainViewModel: JarvisMainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JarvisTheme {
                JarvisAppRoot(viewModel = mainViewModel)
            }
        }
    }
}
