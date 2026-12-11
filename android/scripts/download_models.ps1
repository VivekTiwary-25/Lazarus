# Downloads runtime model binaries for Lazarus Android (never committed to git).
# Usage:
#   .\download_models.ps1
#   .\download_models.ps1 -CopyLocalOnnxDir "C:\path\to\models"
[CmdletBinding()]
param(
    [string]$CopyLocalOnnxDir = ""
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$androidDir = Split-Path -Parent $scriptDir
$modelsDir = Join-Path $androidDir "app\src\main\assets\models"
New-Item -ItemType Directory -Path $modelsDir -Force | Out-Null

$faceUrl = "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/face_landmarker.task"
$faceDest = Join-Path $modelsDir "face_landmarker.task"

if (-not (Test-Path $faceDest) -or ((Get-Item $faceDest).Length -lt 1000000)) {
    Write-Host "Downloading MediaPipe face_landmarker.task..."
    & curl.exe -fSL $faceUrl -o $faceDest
    if ($LASTEXITCODE -ne 0) { throw "curl.exe failed downloading face_landmarker.task" }
}
$faceSize = (Get-Item $faceDest).Length
Write-Host "OK: $faceDest ($faceSize bytes)"

if (-not [string]::IsNullOrWhiteSpace($CopyLocalOnnxDir)) {
    foreach ($name in @("vsr_encoder_int8.onnx", "vsr_encoder_fp32.onnx")) {
        $src = Join-Path $CopyLocalOnnxDir $name
        if (Test-Path $src) {
            $dst = Join-Path $modelsDir $name
            Copy-Item $src $dst -Force
            Write-Host "Copied: $dst ($((Get-Item $dst).Length) bytes)"
        }
    }
}
