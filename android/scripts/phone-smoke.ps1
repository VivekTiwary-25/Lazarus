<#
.SYNOPSIS
    Installs/launches com.lazarus.app on a connected phone, captures screenshot + logcat, and scans for crashes.
    Adapted from CPR-Coach/tools/phone-smoke.ps1.
#>
#Requires -Version 5.1
[CmdletBinding()]
param(
    [string]$Serial,
    [switch]$GrantCamera
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Continue'
$PackageName = 'com.lazarus.app'
$script:Failed = $false

function Write-Result {
    param([bool]$Passed, [string]$Step, [string]$Detail = '')
    if ($Passed) {
        Write-Host "PASS: $Step $Detail" -ForegroundColor Green
    } else {
        $script:Failed = $true
        Write-Host "FAIL: $Step $Detail" -ForegroundColor Red
    }
}

$adb = Get-Command adb -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if ($null -eq $adb) {
    Write-Result $false 'locate adb' 'adb not found on PATH'
    exit 1
}

$rawDevices = @(& $adb.Source devices)
$devices = @(
    foreach ($line in $rawDevices) {
        if ([string]::IsNullOrWhiteSpace($line) -or $line -match '^\s*List of devices attached') { continue }
        if ($line -match '^\s*(\S+)\s+(\S+)') {
            [pscustomobject]@{ Serial = $Matches[1]; State = $Matches[2] }
        }
    }
)
if ([string]::IsNullOrWhiteSpace($Serial)) {
    if ($devices.Count -ne 1) {
        Write-Result $false 'select device' "Found $($devices.Count) devices; connect one phone or pass -Serial"
        exit 1
    }
    $Serial = $devices[0].Serial
    $state = $devices[0].State
} else {
    $match = @($devices | Where-Object { $_.Serial -ceq $Serial })
    if ($match.Count -ne 1) {
        Write-Result $false 'select device' "Device $Serial not attached"
        exit 1
    }
    $state = $match[0].State
}
if ($state -ne 'device') {
    Write-Result $false 'device ready' "$Serial is $state"
    exit 1
}
Write-Result $true "device ready" $Serial

$devArgs = @('-s', $Serial)
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$outDir = Join-Path ([IO.Path]::GetTempPath()) "lazarus-phone-smoke\$stamp"
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

& $adb.Source @devArgs shell am force-stop $PackageName | Out-Null
& $adb.Source @devArgs logcat -c | Out-Null

if ($GrantCamera) {
    & $adb.Source @devArgs shell pm grant $PackageName android.permission.CAMERA 2>$null | Out-Null
}

$startOut = @(& $adb.Source @devArgs shell am start -W -n "$PackageName/.MainActivity")
$startOk = ($LASTEXITCODE -eq 0) -and (($startOut -join "`n") -match 'Status:\s*ok')
Write-Result $startOk 'launch activity' (($startOut | Select-Object -Last 2) -join ' ')

Start-Sleep -Seconds 4

$pidOut = @(& $adb.Source @devArgs shell pidof $PackageName)
$pidText = ($pidOut -join ' ').Trim()
Write-Result ($pidText -match '^\d+') 'process alive' "pid=$pidText"

$remotePng = "/data/local/tmp/lazarus-smoke-$stamp.png"
$localPng = Join-Path $outDir "screen.png"
& $adb.Source @devArgs shell screencap -p $remotePng | Out-Null
& $adb.Source @devArgs pull $remotePng $localPng | Out-Null
& $adb.Source @devArgs shell rm -f $remotePng | Out-Null
Write-Result ((Test-Path $localPng) -and ((Get-Item $localPng).Length -gt 0)) 'screenshot saved' $localPng

$logLines = @(& $adb.Source @devArgs logcat -d)
$logPath = Join-Path $outDir "logcat.txt"
$logLines | Set-Content -LiteralPath $logPath -Encoding UTF8
Write-Result $true 'logcat saved' $logPath

$ttsLines = @($logLines | Where-Object { $_ -match 'LAZARUS_' })
if ($ttsLines.Count -gt 0) {
    Write-Host '--- Lazarus diagnostics ---' -ForegroundColor Cyan
    $ttsLines | Select-Object -Last 25 | ForEach-Object { Write-Host $_ }
}

$pkgEsc = [regex]::Escape($PackageName)
$crashes = @($logLines | Where-Object {
    ($_ -match '(?i)FATAL EXCEPTION|SIGSEGV|SIGABRT') -and
    ($_ -match $pkgEsc -or $_ -match 'FATAL EXCEPTION')
})
Write-Result ($crashes.Count -eq 0) 'crash scan' ($crashes -join "`n")

if ($script:Failed) {
    Write-Host 'FAIL: Lazarus phone smoke test' -ForegroundColor Red
    exit 1
}
Write-Host 'PASS: Lazarus phone smoke test' -ForegroundColor Green
exit 0
