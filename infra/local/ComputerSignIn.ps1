$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\LabRuntime.ps1"
foreach ($service in @('web','family','identity')) { Assert-SafeKinListener $service }
$state = "$env:LOCALAPPDATA\SafeKin\run"
if (!(Test-Path -LiteralPath "$state\publisher-cable")) {throw "Open Test-Android-Family.cmd first."}
$listener = Get-NetTCPConnection -State Listen -LocalPort 18882
if (!$listener -or ($listener | Where-Object {$_.LocalAddress -notin @('127.0.0.1','::1') -or
        (Get-Process -Id $_.OwningProcess).ProcessName -ne 'adb'})) {throw 'Unexpected test callback listener.'}
$adb = "$env:LOCALAPPDATA\SafeKin\tools\android-sdk\platform-tools\adb.exe"
if (!(Test-Path -LiteralPath $adb)) {$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"}
if ((& $adb -s emulator-5562 emu avd name)[0].Trim() -ne 'SafeKinPhone' -or
    !(& $adb -s emulator-5562 forward --list | Select-String '^emulator-5562\s+tcp:18882\s+tcp:18882\s*$')) {
    throw 'No SafeKinPhone callback configured.'
}
try {
    $ready=Invoke-WebRequest -UseBasicParsing -Uri 'http://127.0.0.1:18882/ready' -MaximumRedirection 0 -TimeoutSec 3
    if ($ready.Content -ne 'Ready') {throw 'Missing test callback.'}
} catch {throw 'Choose Sign in on computer inside the SafeKin Sender emulator first.'}
. "$PSScriptRoot\TrialBrowser.ps1"
Open-TrialWindow 'Wearer'
