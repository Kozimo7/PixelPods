param(
    [string]$Serial,
    [string]$OutDir = ".impeccable\review"
)

$ErrorActionPreference = "Stop"
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) {
    throw "adb.exe not found at $adb"
}

if ([string]::IsNullOrWhiteSpace($Serial)) {
    $devices = & $adb devices | Select-String "^\S+\s+device$" | ForEach-Object { ($_ -split "\s+")[0] }
    if (-not $devices) {
        throw "No online adb device found."
    }
    $Serial = $devices | Select-Object -First 1
}

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Capture-Screen([string]$FileName) {
    $remote = "/sdcard/pixelpods_$FileName"
    $local = Join-Path $OutDir $FileName
    & $adb -s $Serial shell screencap -p $remote | Out-Null
    & $adb -s $Serial pull $remote $local | Out-Null
    & $adb -s $Serial shell rm $remote | Out-Null
    Write-Output "Saved $local ($((Get-Item $local).Length) bytes)"
}

$initialNight = (& $adb -s $Serial shell cmd uimode night) -join " "
$initialFont = (& $adb -s $Serial shell settings get system font_scale).Trim()

try {
    & $adb -s $Serial shell cmd uimode night no | Out-Null
    & $adb -s $Serial shell settings put system font_scale 1.0 | Out-Null
    Start-Sleep -Seconds 1
    Capture-Screen "home_light.png"

    & $adb -s $Serial shell cmd uimode night yes | Out-Null
    Start-Sleep -Seconds 1
    Capture-Screen "home_dark.png"

    & $adb -s $Serial shell settings put system font_scale 1.3 | Out-Null
    Start-Sleep -Seconds 1
    Capture-Screen "home_font13.png"
} finally {
    if ($initialNight -match "yes") {
        & $adb -s $Serial shell cmd uimode night yes | Out-Null
    } else {
        & $adb -s $Serial shell cmd uimode night no | Out-Null
    }
    if (-not [string]::IsNullOrWhiteSpace($initialFont) -and $initialFont -ne "null") {
        & $adb -s $Serial shell settings put system font_scale $initialFont | Out-Null
    } else {
        & $adb -s $Serial shell settings put system font_scale 1.0 | Out-Null
    }
}
