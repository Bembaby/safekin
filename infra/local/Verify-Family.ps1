param([switch]$Reset,[switch]$Android,[switch]$Build,[switch]$HealthSender)
$ErrorActionPreference = 'Stop'
if (!$Reset) {throw 'This check replaces the disposable accounts, database and sender. Close the sender and run again with -Reset.'}
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
Set-Location -LiteralPath $root
$base = Join-Path $env:LOCALAPPDATA 'SafeKin'
$state = Join-Path $base 'run'
if (Test-Path -LiteralPath "$base\tools\jdk-25.0.5.1+2\bin\java.exe") {
    $env:JAVA_HOME = "$base\tools\jdk-25.0.5.1+2"
}
if (Test-Path -LiteralPath "$base\tools\android-sdk") {
    $env:ANDROID_HOME = "$base\tools\android-sdk"
}
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
if (Test-Path -LiteralPath "$state\sender.pid") {
    $senderId = [int](Get-Content -LiteralPath "$state\sender.pid" -Raw)
    $sender = Get-CimInstance Win32_Process -Filter "ProcessId=$senderId"
    if ($sender -and $sender.CommandLine.Contains('dev.safekin.publisher.TrialPublisher')) {
        throw 'Close the interactive sender before running this verification.'
    }
}
$startedPhone = $false
$removeHealthSender = $false
$prepared = $false
function Invoke-FamilyBrowser([string]$File) {
    Push-Location "$root\web"
    try {
        node.exe $File
        if ($LASTEXITCODE) {throw "Family check failed in $File."}
    } finally {Pop-Location}
}
function Invoke-SenderCheck([string]$Ui) {
    $env:SAFEKIN_UI_TRIAL = $Ui
    & "$root\backend\gradlew.bat" -p backend :publisher:verifySender --console=plain
    if ($LASTEXITCODE) {throw 'The sender and browser could not finish their scenario.'}
}
try {
    if ($Build) {
        & "$root\SafeKin.ps1" -Stop
        & "$root\backend\gradlew.bat" -p backend check :trial:bootJar :publisher:installDist --console=plain
        if ($LASTEXITCODE) {throw 'Family build failed.'}
        if ($Android) {
            & "$root\android\gradlew.bat" -p android :publisher:assembleDebug :publisher:lintDebug --console=plain
            if ($LASTEXITCODE) {throw 'Emulator build failed.'}
        }
        if ($HealthSender) {
            & "$root\android\gradlew.bat" -p android :publisher:assembleHealth :publisher:lintHealth :test-writer:assembleDebug --console=plain
            if ($LASTEXITCODE) {throw 'Health Connect sender build failed.'}
        }
        & "$root\SafeKin.ps1" -Build
        Push-Location "$root\web"
        try {
            npm.cmd run verify
            if ($LASTEXITCODE) {throw 'Web verification failed.'}
            npm.cmd run e2e
            if ($LASTEXITCODE) {throw 'Web lab tests failed.'}
        } finally {Pop-Location}
    }
    $env:SAFEKIN_ISOLATED_TRIAL = '1'
    $env:SAFEKIN_UI_REVIEW = $null
    $env:SAFEKIN_CONTINUE_INVITE = $null
    Write-Host '1. Checking requests against separate synthetic accounts.'
    & "$PSScriptRoot\Open-Family.ps1" -PrepareOnly -Reset
    $prepared = $true
    Invoke-FamilyBrowser 'trial/verify-api.mjs'

    Write-Host '2. Checking unrelated families, opposite directions and browser recovery.'
    & "$PSScriptRoot\Open-Family.ps1" -PrepareOnly -Reset
    Invoke-FamilyBrowser 'trial/verify-roles.mjs'

    Write-Host '3. Checking independent Java and browser cryptography.'
    & "$PSScriptRoot\Open-Family.ps1" -PrepareOnly -Reset
    Invoke-SenderCheck '0'

    Write-Host '4. Checking the caregiver interface, updates, accessibility and sign-out.'
    & "$PSScriptRoot\Open-Family.ps1" -PrepareOnly -Reset
    Invoke-SenderCheck '1'

    if ($Android) {
        Write-Host '5. Checking the Android sender on SafeKinPhone and Chrome on this computer.'
        $startedPhone = !(Get-NetTCPConnection -State Listen -LocalPort 5562 -ErrorAction SilentlyContinue)
        foreach ($withdrawal in @('standard', 'retry', 'erase')) {
            if ($withdrawal -eq 'retry') {
                Write-Host '6. Interrupting the phone API connection, checking pending access and retrying.'
            } elseif ($withdrawal -eq 'erase') {
                Write-Host '7. Checking withdrawal and live record removal together.'
            }
            $env:SAFEKIN_WITHDRAWAL_TEST = $withdrawal
            & "$PSScriptRoot\Open-Family.ps1" -PrepareOnly -Android -Headless -Reset
            Invoke-FamilyBrowser 'trial/verify-emulator.mjs'
        }
    }
    if ($HealthSender) {
        Write-Host '8. Checking reviewed emulator Health Connect days on SafeKinPhone and Chrome on this computer.'
        if (!$Android) {$startedPhone = !(Get-NetTCPConnection -State Listen -LocalPort 5562 -ErrorAction SilentlyContinue)}
        $removeHealthSender = $true
        & "$PSScriptRoot\Open-Family.ps1" -PrepareOnly -Android -Headless -Reset -HealthSender
        Invoke-FamilyBrowser 'trial/verify-health.mjs'
    }
    Write-Host 'Family scenarios passed.'
} finally {
    $env:SAFEKIN_ISOLATED_TRIAL = $null
    $env:SAFEKIN_UI_TRIAL = $null
    $env:SAFEKIN_WITHDRAWAL_TEST = $null
    if ($prepared) {
        Write-Host 'Preparing an empty desktop trial.'
        try {
            & "$PSScriptRoot\Open-Family.ps1" -PrepareOnly -Reset
        } finally {
            # Both senders answer one sign-in return address. Leave the emulator without the second one.
            if ($removeHealthSender -and (adb.exe devices | Select-String '^emulator-5562\s+device$') -and
                (adb.exe -s emulator-5562 emu avd name)[0].Trim() -eq 'SafeKinPhone') {
                adb.exe -s emulator-5562 uninstall dev.safekin.publisher.health | Out-Null
            }
            if ($startedPhone -and (adb.exe devices | Select-String '^emulator-5562\s+device$') -and
                (adb.exe -s emulator-5562 emu avd name)[0].Trim() -eq 'SafeKinPhone') {
                adb.exe -s emulator-5562 emu kill | Out-Null
            }
        }
    }
}
Write-Host 'Ready. Use Test-Family.cmd to begin with fresh fictional accounts.'
