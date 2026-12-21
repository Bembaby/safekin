param([switch]$Android,[switch]$Reset,[switch]$PrepareOnly,[switch]$Headless,[switch]$HealthSender)
$ErrorActionPreference='Stop'
if ($HealthSender -and !$Android) {throw 'The Health Connect sender runs only on the emulator. Add -Android.'}
$root=(Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
Set-Location -LiteralPath $root
. "$PSScriptRoot\TrialBrowser.ps1"
if (!$PrepareOnly) {Get-SafeKinChrome | Out-Null}
$state=Join-Path $env:LOCALAPPDATA 'SafeKin\run'
$toolbox=Join-Path $env:LOCALAPPDATA 'SafeKin\tools'
if(Test-Path -LiteralPath "$toolbox\jdk-25.0.5.1+2\bin\javaw.exe") {$env:JAVA_HOME="$toolbox\jdk-25.0.5.1+2"}
$env:Path="$env:JAVA_HOME\bin;$toolbox\android-sdk\platform-tools;$env:Path"
$desktop = Join-Path $state 'sender.pid'
$libs = Join-Path $root 'backend\publisher\build\install\publisher\lib'
$sender = $null
if (Test-Path -LiteralPath $desktop) {
    $id = [int](Get-Content -LiteralPath $desktop -Raw)
    $owned = Get-CimInstance Win32_Process -Filter "ProcessId=$id"
    if ($owned -and $owned.Name -eq 'javaw.exe' -and $owned.CommandLine.Contains($libs) -and
        $owned.CommandLine.Contains('dev.safekin.publisher.TrialPublisher')) {
        $sender = $owned
    }
}
if ($sender -and ($Reset -or $Android)) {throw "Close the test sender window before resetting or switching phones."}
if ($Reset) {
    if (Test-Path -LiteralPath "$state\publisher-cable") {
        if (adb.exe devices | Select-String '^emulator-5562\s+device$') {
            if ((adb.exe -s emulator-5562 emu avd name)[0].Trim() -ne 'SafeKinPhone') {throw 'Unexpected emulator.'}
            adb.exe -s emulator-5562 shell am force-stop dev.safekin.publisher
            adb.exe -s emulator-5562 shell am force-stop dev.safekin.publisher.health
        }
        & "$root\android\Connect-Family.ps1" -Disconnect
    }
    & "$PSScriptRoot\Family.ps1" -Stop
}
if (!$Android -and (Test-Path -LiteralPath "$state\publisher-cable")) {
    throw 'Use Reset-Family.cmd to switch from the emulator to the desktop sender.'
}
& "$root\SafeKin.ps1"
$modeFile=Join-Path $state 'family-mode'
$requestedMode=if ($Android) {'phone'} else {'desktop'}
if (!$Reset -and (Test-Path -LiteralPath "$state\family.pid") -and (Test-Path -LiteralPath $modeFile)) {
    $mode=(Get-Content -LiteralPath $modeFile -Raw).Trim()
    if ($mode -ne $requestedMode) {
        $resetCommand=if ($Android) {'Reset-Android-Family.cmd'} else {'Reset-Family.cmd'}
        throw "Close any previous sender and use $resetCommand before switching senders."
    }
}
& "$PSScriptRoot\Family.ps1"
Set-Content -LiteralPath $modeFile -Value $requestedMode -Encoding ascii
if ($Android) {
    & "$root\SafeKin.ps1" -Publisher -Headless:$Headless -ResetPublisher:$Reset -HealthSender:$HealthSender
} elseif (!$sender) {
    if (!(Test-Path -LiteralPath "$libs\publisher-0.1.0.jar")) {
        & "$root\backend\gradlew.bat" -p backend :publisher:installDist --console=plain
        if ($LASTEXITCODE) {throw 'Could not build the desktop sender.'}
    }
    if (!$PrepareOnly) {
        $sender=Start-Process -FilePath "$env:JAVA_HOME\bin\javaw.exe" -ArgumentList ('-cp "'+$libs+'\*" dev.safekin.publisher.TrialPublisher') -WorkingDirectory $root -WindowStyle Normal -PassThru
        Set-Content -LiteralPath $desktop -Value $sender.Id -Encoding ascii
    }
}
if (!$PrepareOnly) {
    Start-Process -FilePath "$root\Test-Accounts.cmd" -WorkingDirectory $root -WindowStyle Normal
    if ($Android) {
        . "$PSScriptRoot\LabRuntime.ps1"
        Open-TrialWindow 'Caregiver'
    }
}
Write-Host 'Caregiver view ready. Use Open caregiver view or Test-Caregiver.cmd.'
