#Requires -Version 5.1
[CmdletBinding()]
param(
    [string]$Serial = 'EILZRCFQLZIZ6H6P',
    [string]$User = 'vivek',
    [string]$OnnxPath,
    [string]$OutDir = (Join-Path $env:TEMP ("lazarus-eval-{0}" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))),
    [switch]$RunMagnetEval
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..')).TrimEnd('\', '/')
$out = [IO.Path]::GetFullPath($OutDir).TrimEnd('\', '/')
if ($out.Equals($repo, [StringComparison]::OrdinalIgnoreCase) -or
    $out.StartsWith($repo + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'OutDir must be outside the git repository.'
}
if ($User -notmatch '^[A-Za-z0-9_-]+$') {
    throw 'User must contain only letters, digits, underscores, or hyphens.'
}
# Reject reparse points in existing ancestors before creating any directories.
$existing = $out
while (-not (Test-Path -LiteralPath $existing)) {
    $existing = Split-Path -Parent $existing
    if ([string]::IsNullOrEmpty($existing)) { throw 'Cannot resolve OutDir parent.' }
}
$ancestor = Get-Item -LiteralPath $existing
while ($null -ne $ancestor) {
    if (($ancestor.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) {
        throw "OutDir must not traverse a reparse point: $($ancestor.FullName)"
    }
    $ancestor = $ancestor.Parent
}
$reportNames = @('audit.json', 'eval_report.json', 'sentence_lm_eval.json', 'sentence_lm_eval.md')
if ($RunMagnetEval) { $reportNames += @('magnet_eval.json', 'magnet_eval.md') }
foreach ($name in $reportNames) {
    if (Test-Path -LiteralPath (Join-Path $out $name)) {
        throw "Report destination already exists: $(Join-Path $out $name)"
    }
}
New-Item -ItemType Directory -Path $out -Force | Out-Null
$destination = Join-Path $out $User
if (Test-Path -LiteralPath $destination) {
    throw "Destination already exists: $destination"
}
$remote = "/sdcard/Android/data/com.lazarus.app/files/recordings/$User"
& adb -s $Serial pull $remote $destination
if ($LASTEXITCODE -ne 0) { throw "adb pull failed with exit code $LASTEXITCODE" }
$auditArgs = @((Join-Path $repo 'ml-python/recording_audit.py'), '--recordings', $out, '--user', $User,
    '--out-json', (Join-Path $out 'audit.json'))
& python @auditArgs
if ($LASTEXITCODE -ne 0) { Write-Warning "Recording audit reported issues (exit code $LASTEXITCODE); continuing evaluation." }
$evalScript = Join-Path $repo 'ml-python/eval_suite.py'
$evalArgs = @($evalScript, '--recordings', $out, '--user', $User, '--out', (Join-Path $out 'eval_report.json'))
if (-not [string]::IsNullOrWhiteSpace($OnnxPath)) { $evalArgs += @('--onnx', $OnnxPath) }
& python @evalArgs
if ($LASTEXITCODE -ne 0) { throw "Evaluation failed with exit code $LASTEXITCODE" }
$sentenceArgs = @((Join-Path $repo 'ml-python/sentence_lm_eval.py'), '--recordings', $out, '--user', $User,
    '--out-json', (Join-Path $out 'sentence_lm_eval.json'), '--out-md', (Join-Path $out 'sentence_lm_eval.md'))
if (-not [string]::IsNullOrWhiteSpace($OnnxPath)) { $sentenceArgs += @('--onnx', $OnnxPath) }
& python @sentenceArgs
if ($LASTEXITCODE -ne 0) { throw "Sentence evaluation failed with exit code $LASTEXITCODE" }
if ($RunMagnetEval) {
    $magnetScript = Join-Path $repo 'ml-python/magnet_word_eval.py'
    if (Test-Path -LiteralPath $magnetScript -PathType Leaf) {
        $magnetArgs = @($magnetScript, '--recordings', $out, '--user', $User,
            '--out-json', (Join-Path $out 'magnet_eval.json'), '--out-md', (Join-Path $out 'magnet_eval.md'))
        if (-not [string]::IsNullOrWhiteSpace($OnnxPath)) { $magnetArgs += @('--onnx', $OnnxPath) }
        & python @magnetArgs
        if ($LASTEXITCODE -ne 0) { throw "Magnet evaluation failed with exit code $LASTEXITCODE" }
    } else {
        Write-Warning "Magnet evaluation requested but script not found: $magnetScript"
    }
}
Write-Host "Report: $(Join-Path $out 'eval_report.json')"
