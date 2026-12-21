# Operate only on an explicitly selected, already authorized ADB connection.
# Never enable debugging, grant permissions, downgrade, uninstall or clear storage.
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)][ValidatePattern('^[a-zA-Z0-9][a-zA-Z0-9_.:-]{0,149}$')][string]$Device
)
$ErrorActionPreference = 'Stop'
$base = Join-Path $env:LOCALAPPDATA 'SafeKin'
$adb = Join-Path $base 'tools\android-sdk\platform-tools\adb.exe'
if (!(Test-Path -LiteralPath $adb -PathType Leaf)) {
    $adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
}
$pair = & "$PSScriptRoot\Verify-PrivateApk.ps1" -LocalFile -Pair -PassThru
$apk = $pair.PairedWatch
$package = 'dev.safekin.local.pilot'

# Pin the transport ID for this invocation. A reconnected endpoint needs a new check.
$peers = & $adb devices -l
$selected = @($peers | Where-Object {$_ -cmatch ('^' + [regex]::Escape($Device) + '\s+device\s+')})
if ($LASTEXITCODE -or $selected.Count -ne 1 -or $selected[0] -notmatch '\btransport_id:(\d+)\s*$') {
    throw 'Select exactly one already connected, authorized watch. Check the current debugging connection.'
}
$transport = $Matches[1]
$features = & $adb -t $transport shell pm list features
if ($LASTEXITCODE -or 'feature:android.hardware.type.watch' -notin $features) {
    throw 'The selected device did not report watch hardware. No installation was attempted.'
}
$api = & $adb -t $transport shell getprop ro.build.version.sdk
if ($LASTEXITCODE -or $api -notmatch '^\d+$' -or [int]$api -lt 30) {
    throw 'The watch must report API 30 or later.'
}
$found = & $adb -t $transport shell pm list packages $package
if ($LASTEXITCODE) {throw 'Could not inspect the installed package.'}
if ("package:$package" -in $found) {
    $details = (& $adb -t $transport shell dumpsys -t 30 package $package) -join [Environment]::NewLine
    if ($LASTEXITCODE -or !$details.Contains('dev.safekin.wear.MainActivity') -or
        $details -notmatch '\bversionCode=(\d+) ' -or [int]$Matches[1] -gt 5) {
        throw 'Unexpected or newer installation. Keep existing storage and verify the build.'
    }
}
$hash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash
if ([IO.File]::ReadAllText("$apk.sha256").Trim() -cne "$hash  SafeKin-Private-Watch.apk") {
    throw 'The verified watch file changed. No installation was attempted.'
}
if (!$PSCmdlet.ShouldProcess('Selected Wear OS device', 'Install the verified SafeKin Private watch app')) {
    return
}
$result = & $adb -t $transport install -r $apk
if ($LASTEXITCODE -or 'Success' -notin $result) {
    throw 'Watch installation failed. Respect device restrictions. Do not uninstall or force a downgrade.'
}
$path = & $adb -t $transport shell pm path $package
if ($LASTEXITCODE -or @($path).Count -ne 1 -or $path -notmatch '^package:(/data/app/[a-zA-Z0-9.~/_+=-]+/base\.apk)$') {
    throw 'Watch installation returned an unexpected path. Check the device before use.'
}
$installed = & $adb -t $transport shell sha256sum $Matches[1]
if ($LASTEXITCODE -or ($installed -split ' ')[0] -ne $hash) {
    throw 'The installed watch package could not be verified. Stop before pairing.'
}
Write-Host 'SafeKin Private watch installation verified. Disconnect the debugging session and disable wireless debugging.'
