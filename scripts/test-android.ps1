$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$AndroidDir = Join-Path $Root "android"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"

Push-Location $AndroidDir
try {
    & .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
} finally {
    Pop-Location
}
