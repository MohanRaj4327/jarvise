plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Keep Gradle build outputs outside OneDrive to prevent file-locking during compilation.
val buildRoot = File(System.getProperty("user.home"), ".jarvis-android-build")
allprojects {
    layout.buildDirectory.set(File(buildRoot, path.replace(":", "_").ifEmpty { "root" }))
}
