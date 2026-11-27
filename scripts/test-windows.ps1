$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$WinDir = Join-Path $Root "windows"
$VenvPy = Join-Path $WinDir ".venv\Scripts\python.exe"

if (-not (Test-Path $VenvPy)) {
    throw "Virtual environment not found at $VenvPy. Run setup first."
}

Push-Location $WinDir
try {
    & $VenvPy -m compileall -q jarvis tests
    & $VenvPy -m pytest -v
} finally {
    Pop-Location
}
