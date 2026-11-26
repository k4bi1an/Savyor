<#
.SYNOPSIS
    Launches SavyorPixel_API34 on Windows PC for manual interactive testing of Savyor.
.PARAMETER FreshInstall
    Clears app data (pm clear com.savyor.app) so you can test first-launch onboarding from scratch.
.PARAMETER Build
    Rebuilds and installs app-x86_64-debug.apk onto the running emulator before launching.
.PARAMETER Logs
    Streams live filtered Savyor + AndroidRuntime logcat in this PowerShell window after launching.
.EXAMPLE
    .\scripts\run_savyor_emulator.ps1 -Build -FreshInstall -Logs
#>
param(
    [switch]$FreshInstall,
    [switch]$Build,
    [switch]$Logs
)

$ErrorActionPreference = "Stop"

$SdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$AdbExe = Join-Path $SdkRoot "platform-tools\adb.exe"
$EmulatorExe = Join-Path $SdkRoot "emulator\emulator.exe"
$AvdName = "SavyorPixel_API34"
$PackageName = "com.savyor.app"
$MainActivity = "com.savyor.app/.ui.MainActivity"

if (-not (Test-Path $AdbExe)) {
    throw "adb.exe not found at $AdbExe. Set ANDROID_HOME or install Android SDK platform-tools."
}
if (-not (Test-Path $EmulatorExe)) {
    throw "emulator.exe not found at $EmulatorExe. Install Android Emulator in Android Studio."
}

$RepoRoot = Split-Path -Parent $PSScriptRoot
$AndroidDir = Join-Path $RepoRoot "android"
$Gradlew = Join-Path $AndroidDir "gradlew.bat"
$DebugApk = Join-Path $AndroidDir "app\build\outputs\apk\debug\app-x86_64-debug.apk"
$UniversalDebugApk = Join-Path $AndroidDir "app\build\outputs\apk\debug\app-universal-debug.apk"

function Get-RunningEmulatorSerial {
    $lines = & $AdbExe devices | Select-String -Pattern "^(emulator-\d+)\s+device"
    if ($lines) {
        return ($lines[0].Matches[0].Groups[1].Value)
    }
    return $null
}

$serial = Get-RunningEmulatorSerial
if (-not $serial) {
    Write-Host "Starting $AvdName in an interactive window..." -ForegroundColor Cyan
    Start-Process -FilePath $EmulatorExe -ArgumentList @("-avd", $AvdName, "-netdelay", "none", "-netspeed", "full", "-no-snapshot-load") | Out-Null

    Write-Host "Waiting for emulator device connection..." -ForegroundColor DarkGray
    & $AdbExe wait-for-device | Out-Null
    $serial = Get-RunningEmulatorSerial
    while (-not $serial) {
        Start-Sleep -Seconds 2
        $serial = Get-RunningEmulatorSerial
    }
} else {
    Write-Host "Reusing running emulator: $serial" -ForegroundColor Green
}

Write-Host "Waiting for Android sys.boot_completed=1 on $serial..." -ForegroundColor DarkGray
$booted = $false
for ($i = 0; $i -lt 90; $i++) {
    $val = (& $AdbExe -s $serial shell getprop sys.boot_completed 2>$null).Trim()
    if ($val -eq "1") {
        $booted = $true
        break
    }
    Start-Sleep -Seconds 2
}
if (-not $booted) {
    throw "Timed out waiting for $AvdName ($serial) to finish booting."
}
Write-Host "Emulator booted ($serial)." -ForegroundColor Green

if ($Build) {
    Write-Host "Building x86_64 debug APK..." -ForegroundColor Cyan
    Push-Location $AndroidDir
    try {
        & $Gradlew assembleDebug
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle assembleDebug failed with exit code $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }
    $apkToInstall = if (Test-Path $DebugApk) { $DebugApk } elseif (Test-Path $UniversalDebugApk) { $UniversalDebugApk } else {
        throw "Built debug APK not found at $DebugApk or $UniversalDebugApk"
    }
    Write-Host "Installing $apkToInstall..." -ForegroundColor Cyan
    & $AdbExe -s $serial install -r $apkToInstall
}

if ($FreshInstall) {
    Write-Host "Clearing app data for fresh onboarding test..." -ForegroundColor Yellow
    & $AdbExe -s $serial shell pm clear $PackageName | Out-Null
}

Write-Host "Launching $PackageName..." -ForegroundColor Cyan
& $AdbExe -s $serial shell am start -n $MainActivity | Out-Null

if ($Logs) {
    Write-Host "Streaming live Savyor + AndroidRuntime logs (Ctrl+C to stop)..." -ForegroundColor Yellow
    & $AdbExe -s $serial logcat -c
    & $AdbExe -s $serial logcat -v time "AndroidRuntime:E" "GeminiClient:I" "YtDlpEngine:I" "ProcessReelWorker:I" "SavyorApp:I" "BulkImportWorker:I" "*:S"
}
