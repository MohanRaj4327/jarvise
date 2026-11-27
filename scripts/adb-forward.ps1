$ErrorActionPreference = "Stop"
$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $Adb)) { $Adb = "adb" }

Write-Host "Configuring ADB reverse tunnel: Android tcp:8765 -> Windows localhost:8765"
& $Adb reverse tcp:8765 tcp:8765
& $Adb reverse --list
