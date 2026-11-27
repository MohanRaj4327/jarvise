$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$WinDir = Join-Path $Root "windows"
$VenvPy = Join-Path $WinDir ".venv\Scripts\python.exe"

if (-not (Test-Path $VenvPy)) {
    $SysPy = "$env:LOCALAPPDATA\Programs\Python\Python312\python.exe"
    if (-not (Test-Path $SysPy)) { $SysPy = "python" }
    & $SysPy -m venv (Join-Path $WinDir ".venv")
    & $VenvPy -m pip install --upgrade pip
    & $VenvPy -m pip install -r (Join-Path $WinDir "requirements.txt")
}

Push-Location $WinDir
try {
    & $VenvPy -m uvicorn jarvis.main:app --host 127.0.0.1 --port 8765
} finally {
    Pop-Location
}
