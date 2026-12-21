# Point-to-point developer transport. Limit all operations to the two dedicated emulators.
param([switch]$Disconnect,[switch]$Checks)
$ErrorActionPreference = 'Stop'
$sdk = Join-Path $env:LOCALAPPDATA 'SafeKin\tools\android-sdk'
if (!(Test-Path -LiteralPath $sdk)) { $sdk = $env:ANDROID_HOME }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$phone = if ($Checks) {'emulator-5572'} else {'emulator-5562'}
$watch = if ($Checks) {'emulator-5574'} else {'emulator-5564'}
$socket = 'localabstract:safekin.trial.checkin.v1'
$pattern = [regex]::Escape($socket)
foreach ($serial in @($phone,$watch)) {
    $target = if ($serial -eq $phone) {'SafeKinPhone'} else {'SafeKinWear6'}
    if ($Checks) {$target = if ($serial -eq $phone) {'SafeKinCheckPhone'} else {'SafeKinCheckWear'}}
    $avd = & $adb -s $serial emu avd name
    if ($LASTEXITCODE -or $avd[0].Trim() -ne $target -or
        (& $adb -s $serial shell getprop ro.kernel.qemu) -ne '1') {
        throw "Expected $target on $serial."
    }
}
$forward = @(& $adb -s $phone forward --list | Where-Object { $_ -match "^$phone\s+tcp:\d+\s+$pattern\s*$" })
$reverse = @(& $adb -s $watch reverse --list | Where-Object { $_ -match "\s+$pattern\s+tcp:\d+\s*$" })
if ($forward.Count -gt 1 -or $reverse.Count -gt 1) {throw 'Conflicting emulator links.'}
if ($Disconnect) {
    if ($reverse) { & $adb -s $watch reverse --remove $socket }
    if ($forward) { & $adb -s $phone forward --remove (($forward[0] -split '\s+')[1]) }
    Write-Host 'Lab watch cable disconnected. Waiting marks stay on the watch.'
    return
}
if ($forward) {
    $local = ($forward[0] -split '\s+')[1]
} else {
    if ($reverse) { & $adb -s $watch reverse --remove $socket; $reverse = @() }
    $port = & $adb -s $phone forward --no-rebind tcp:0 $socket
    if ($LASTEXITCODE -or $port -notmatch '^\d+$') {throw 'Cannot open a local phone channel.'}
    $local = "tcp:$port"
}
if ($reverse -and (($reverse[0] -split '\s+')[2] -ne $local)) {
    & $adb -s $watch reverse --remove $socket
    $reverse = @()
}
if (!$reverse) {
    & $adb -s $watch reverse --no-rebind $socket $local
    if ($LASTEXITCODE) {throw 'Cannot connect the virtual watch. See TESTING.md.'}
}
Write-Host 'Lab cable ready. Pair in phone Settings and on the watch. Both confirmations are required.'
