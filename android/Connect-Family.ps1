param([switch]$Disconnect)
$ErrorActionPreference='Stop'
$serial='emulator-5562'
$marker=Join-Path $env:LOCALAPPDATA 'SafeKin\run\publisher-cable'
$env:Path="$env:LOCALAPPDATA\SafeKin\tools\android-sdk\platform-tools;$env:Path"
if (!(adb.exe devices | Select-String "^$serial\s+device$")) {
    if ($Disconnect) {
        if(Test-Path -LiteralPath $marker){Remove-Item -LiteralPath $marker}
        return
    }
    throw 'SafeKinPhone must be running.'
}
if ((adb.exe -s $serial emu avd name)[0].Trim() -ne 'SafeKinPhone') {throw 'Unexpected emulator on 5562.'}
$reverse=@(adb.exe -s $serial reverse --list)
$forward=@(adb.exe -s $serial forward --list)
foreach($port in @(18766,18880)) {
    $target="tcp:$port"
    $matchesPort=$reverse | Where-Object {$_ -match "\s$target\s+$target\s*$"}
    if($Disconnect) {
        if ($matchesPort) {adb.exe -s $serial reverse --remove $target | Out-Null}
    } elseif(!$matchesPort) {
        adb.exe -s $serial reverse --no-rebind $target $target | Out-Null
        if ($LASTEXITCODE) {throw 'Could not configure the emulator API channel.'}
    }
}
$callback=$forward | Where-Object {$_ -match "^$serial\s+tcp:18882\s+tcp:18882\s*$"}
if ($Disconnect) {
    if ($callback) {adb.exe -s $serial forward --remove tcp:18882 | Out-Null}
    if(Test-Path -LiteralPath $marker){Remove-Item -LiteralPath $marker}
    return
}
if (!$callback) {
    if (Get-NetTCPConnection -State Listen -LocalPort 18882 -ErrorAction SilentlyContinue) {
        throw 'Finish desktop sign-in before starting the emulator sender.'
    }
    adb.exe -s $serial forward --no-rebind tcp:18882 tcp:18882 | Out-Null
    if ($LASTEXITCODE) {throw 'Cannot forward the computer sign-in callback.'}
}
$listener=Get-NetTCPConnection -State Listen -LocalPort 18882
if (!$listener -or ($listener | Where-Object {$_.LocalAddress -notin @('127.0.0.1','::1') -or
        (Get-Process -Id $_.OwningProcess).ProcessName -ne 'adb'})) {
    adb.exe -s $serial forward --remove tcp:18882 | Out-Null
    throw 'The emulator callback must listen on loopback through adb.'
}
Set-Content -LiteralPath $marker -Value $serial -Encoding ascii
Write-Host 'Local family test channel is ready for SafeKinPhone.'
