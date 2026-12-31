<#
.SYNOPSIS
    Downloads EchoFlow's offline sherpa-onnx Android AAR and ONNX speech models.
.DESCRIPTION
    Populates:
      - app/libs/sherpa-onnx-2.0.4.aar
      - app/src/main/assets/models/vad/silero_vad.onnx
      - app/src/main/assets/models/kws/ (sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01)
      - app/src/main/assets/models/speaker/wespeaker_en_voxceleb_resnet34.onnx
    All downloaded binary weights are gitignored.
#>
[CmdletBinding()]
param(
    [switch]$AarOnly,
    [switch]$Force
)

$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$RepoRoot = Split-Path -Parent $PSScriptRoot
$LibsDir = Join-Path $RepoRoot "app\libs"
$ModelsDir = Join-Path $RepoRoot "app\src\main\assets\models"
$VadDir = Join-Path $ModelsDir "vad"
$KwsDir = Join-Path $ModelsDir "kws"
$SpeakerDir = Join-Path $ModelsDir "speaker"
$TempDir = Join-Path $RepoRoot "build\model-downloads"

New-Item -ItemType Directory -Force -Path $LibsDir, $VadDir, $KwsDir, $SpeakerDir, $TempDir | Out-Null

function Download-IfMissing {
    param(
        [string]$Url,
        [string]$Destination,
        [string]$Label
    )
    if ((Test-Path $Destination) -and -not $Force) {
        $sizeMb = [Math]::Round((Get-Item $Destination).Length / 1MB, 2)
        Write-Host "[SKIP] $Label already present ($sizeMb MB): $Destination" -ForegroundColor DarkGray
        return
    }
    Write-Host "[FETCH] $Label..." -ForegroundColor Cyan
    $tmp = "$Destination.part"
    $maxAttempts = 3
    for ($attempt = 1; $attempt -le $maxAttempts; $attempt++) {
        try {
            if (Test-Path $tmp) { Remove-Item -Force $tmp }
            if (Get-Command curl.exe -ErrorAction SilentlyContinue) {
                & curl.exe -fL --retry 3 --retry-delay 2 -o $tmp $Url
                if ($LASTEXITCODE -ne 0) { throw "curl exited with code $LASTEXITCODE" }
            } else {
                Invoke-WebRequest -Uri $Url -OutFile $tmp -UseBasicParsing
            }
            Move-Item -Force $tmp $Destination
            $sizeMb = [Math]::Round((Get-Item $Destination).Length / 1MB, 2)
            Write-Host "[OK]    $Label ($sizeMb MB)" -ForegroundColor Green
            return
        } catch {
            if ($attempt -eq $maxAttempts) { throw }
            Write-Host "[RETRY] $Label attempt $attempt failed ($($_.Exception.Message)); retrying..." -ForegroundColor Yellow
            Start-Sleep -Seconds 2
        }
    }
}

# 1. sherpa-onnx Android AAR (v2.0.4)
$AarUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
$AarPath = Join-Path $LibsDir "sherpa-onnx-2.0.4.aar"
Download-IfMissing -Url $AarUrl -Destination $AarPath -Label "sherpa-onnx-2.0.4.aar"

if ($AarOnly) {
    Write-Host "AarOnly specified; skipping ONNX weights." -ForegroundColor Yellow
    exit 0
}

# 2. Silero VAD (~1.8 MB)
$VadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"
$VadPath = Join-Path $VadDir "silero_vad.onnx"
Download-IfMissing -Url $VadUrl -Destination $VadPath -Label "Silero VAD (silero_vad.onnx)"

# 3. Open-Vocabulary KWS Zipformer GigaSpeech (~3.3M params)
$KwsArchiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2"
$KwsArchivePath = Join-Path $TempDir "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2"
$KwsMarker = Join-Path $KwsDir "tokens.txt"

if (-not (Test-Path $KwsMarker) -or $Force) {
    Download-IfMissing -Url $KwsArchiveUrl -Destination $KwsArchivePath -Label "KWS Zipformer GigaSpeech 3.3M"
    Write-Host "[EXTRACT] Unpacking KWS Zipformer archive..." -ForegroundColor Cyan
    $ExtractRoot = Join-Path $TempDir "kws-extract"
    if (Test-Path $ExtractRoot) { Remove-Item -Recurse -Force $ExtractRoot }
    New-Item -ItemType Directory -Force -Path $ExtractRoot | Out-Null

    tar -xjf $KwsArchivePath -C $ExtractRoot
    if ($LASTEXITCODE -ne 0) {
        throw "tar extraction failed for $KwsArchivePath"
    }

    $InnerDir = Join-Path $ExtractRoot "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01"
    # Keep lean int8 encoder + int8 joiner + fp32 decoder + tokens.txt (~5.8 MB total)
    $KeepFiles = @(
        "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
        "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
        "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
        "tokens.txt"
    )
    foreach ($fileName in $KeepFiles) {
        $src = Join-Path $InnerDir $fileName
        if (Test-Path $src) {
            Copy-Item -Force $src (Join-Path $KwsDir $fileName)
        }
    }
    Write-Host "[OK]    KWS model files placed in $KwsDir" -ForegroundColor Green
} else {
    Write-Host "[SKIP] KWS Zipformer already extracted in $KwsDir" -ForegroundColor DarkGray
}

# 4. WeSpeaker VoxCeleb ResNet34 (~26 MB)
# Note: k2-fsa/sherpa-onnx release tag is intentionally spelled "speaker-recongition-models".
$SpeakerUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/wespeaker_en_voxceleb_resnet34.onnx"
$SpeakerPath = Join-Path $SpeakerDir "wespeaker_en_voxceleb_resnet34.onnx"
Download-IfMissing -Url $SpeakerUrl -Destination $SpeakerPath -Label "WeSpeaker VoxCeleb ResNet34"

Write-Host ""
Write-Host "All EchoFlow offline speech assets are ready!" -ForegroundColor Green
Get-ChildItem -Recurse $ModelsDir -File | Select-Object FullName, @{Name="MB";Expression={[Math]::Round($_.Length/1MB,2)}} | Format-Table -AutoSize
