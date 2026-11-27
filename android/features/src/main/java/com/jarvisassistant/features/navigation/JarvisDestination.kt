package com.jarvisassistant.features.navigation

enum class JarvisDestination(
    val route: String,
    val label: String,
) {
    DASHBOARD("dashboard", "HUD"),
    ASSISTANT("assistant", "JARVIS"),
    DEVICES("devices", "Devices"),
    FOCUS("focus", "Focus"),
    SETTINGS("settings", "Settings"),
}
