# API Radar diagnostics. Run while IDEA and the target app are both running.
# Usage: powershell -ExecutionPolicy Bypass -File scripts\diagnose-api-radar.ps1

$ErrorActionPreference = 'SilentlyContinue'
$logCandidates = @(
    "C:\portapps\intellij-idea-community-portable\data\log\idea.log",
    "$env:APPDATA\JetBrains\IntelliJIdea2023.3\log\idea.log",
    "$env:LOCALAPPDATA\JetBrains\IntelliJIdea2023.3\log\idea.log",
    "$env:APPDATA\JetBrains\IntelliJIdea2023.2\log\idea.log"
)

Write-Host "===== 1. IDEA process ====="
Get-CimInstance Win32_Process -Filter "Name='idea64.exe'" | ForEach-Object {
    if ($_.CommandLine -notmatch '--type=') { "  IDEA pid=$($_.ProcessId)  $($_.CommandLine)" }
}

Write-Host "`n===== 2. Installed API Radar plugin ====="
$pluginDirs = @(
    "C:\portapps\intellij-idea-community-portable\data\plugins",
    "$env:APPDATA\JetBrains\IntelliJIdea2023.3\plugins",
    "$env:LOCALAPPDATA\JetBrains\IntelliJIdea2023.3\plugins"
)
$found = $false
foreach ($d in $pluginDirs) {
    $p = Join-Path $d "api-radar"
    if (Test-Path $p) {
        $found = $true
        Get-ChildItem $p -Recurse -File | ForEach-Object {
            "  $($_.FullName)  $([math]::Round($_.Length/1MB,2))MB  $($_.LastWriteTime)"
        }
    }
}
if (-not $found) { "  [X] api-radar plugin directory not found" }

Write-Host "`n===== 3. Port 7777 (plugin TCP server) ====="
$listeners = Get-NetTCPConnection -LocalPort 7777 -State Listen
if (-not $listeners) {
    "  [X] nobody is listening on 7777: tool window not opened, or plugin not started"
} else {
    foreach ($l in $listeners) {
        $proc = Get-Process -Id $l.OwningProcess
        "  [OK] listening 127.0.0.1:7777 owner=$($proc.ProcessName) pid=$($l.OwningProcess)"
    }
}

Write-Host "`n===== 4. Connected agents ====="
$conns = Get-NetTCPConnection -LocalPort 7777 -State Established
if (-not $conns) {
    "  [X] no agent connected to 7777: attach not done, or agent failed to start"
} else {
    foreach ($c in $conns) {
        "  [OK] connected remote=$($c.RemoteAddress):$($c.RemotePort) localport=$($c.LocalPort)"
    }
}

Write-Host "`n===== 5. Java processes ====="
$javas = Get-CimInstance Win32_Process -Filter "Name='java.exe' or Name='javaw.exe'"
if (-not $javas) { "  [X] no java process running" }
foreach ($j in $javas) {
    $cmd = $j.CommandLine
    $mark = ""
    if ($cmd -match 'radar-demo') { $mark = "  <== test app" }
    "  pid=$($j.ProcessId)  $($cmd.Substring(0, [Math]::Min(160, $cmd.Length)))$mark"
}

Write-Host "`n===== 6. idea.log lines about this plugin ====="
$log = $logCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $log) {
    "  [X] idea.log not found"
} else {
    "  log: $log"
    Get-Content $log | Select-String -Pattern "apiradar|API Radar|EventBus|attaching agent|agent attached|agent connected" |
        Select-Object -Last 20 | ForEach-Object { "  $($_.Line)" }
}

Write-Host "`n===== 7. What the target app console should show ====="
Write-Host "  [API Radar] agent starting ..."
Write-Host "  [API Radar] connected to plugin at port 7777"
Write-Host "  [API Radar] interceptor injected into RestTemplate@..."
Write-Host "  [API Radar] agent started"
Write-Host "  Only 'agent starting' without 'connected': plugin port not listening."
Write-Host "  No '[API Radar]' line at all: attach failed or wrong process selected."
