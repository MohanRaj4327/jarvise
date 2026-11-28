param(
    [string]$BindIp = "",
    [int]$Port = 8765,
    [switch]$BindAll
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$WinDir = Join-Path $Root "windows"
$VenvPy = Join-Path $WinDir ".venv\Scripts\python.exe"

if (-not (Test-Path $VenvPy)) {
    throw "Windows virtual environment not found at $VenvPy. Run .\scripts\dev-windows.ps1 once first."
}

if (-not $BindIp) {
    $candidate = Get-NetIPAddress -AddressFamily IPv4 |
        Where-Object {
            $_.IPAddress -notlike "127.*" -and
            $_.IPAddress -notlike "169.254.*" -and
            $_.InterfaceAlias -notlike "*vEthernet*" -and
            $_.InterfaceAlias -notlike "*WSL*"
        } |
        Select-Object -First 1 -ExpandProperty IPAddress
    if (-not $candidate) {
        throw "No active Wi-Fi/Ethernet IPv4 address detected. Pass -BindIp explicitly or use USB ADB (.\scripts\dev-windows.ps1)."
    }
    $BindIp = $candidate
}

Push-Location $WinDir
try {
    $tlsDir = Join-Path $WinDir ".jarvis_data\tls"
    $tlsInfo = & $VenvPy -m jarvis.security.tls $tlsDir $BindIp
    $certPath = ($tlsInfo | Where-Object { $_ -like "CERT=*" }) -replace "^CERT=", ""
    $keyPath = ($tlsInfo | Where-Object { $_ -like "KEY=*" }) -replace "^KEY=", ""
    $fingerprint = ($tlsInfo | Where-Object { $_ -like "FINGERPRINT=*" }) -replace "^FINGERPRINT=", ""

    $listenHost = if ($BindAll) { "0.0.0.0" } else { $BindIp }
    $env:JARVIS_HOST = $listenHost
    $env:JARVIS_PORT = "$Port"
    $env:JARVIS_TLS_CERT = $certPath
    $env:JARVIS_TLS_KEY = $keyPath

    Write-Host ""
    Write-Host "=== JARVIS 2.0 Encrypted LAN Companion ===" -ForegroundColor Cyan
    Write-Host "Android Companion URL : https://${BindIp}:${Port}"
    Write-Host "TLS SHA-256 Pin       : $fingerprint"
    Write-Host "Windows Firewall Rule (run once as Administrator if phone cannot reach PC):"
    Write-Host "  New-NetFirewallRule -DisplayName 'JARVIS 2.0 LAN Companion' -Direction Inbound -Protocol TCP -LocalPort $Port -Profile Private -Action Allow"
    Write-Host ""

    & $VenvPy -m jarvis.main
} finally {
    Pop-Location
}
