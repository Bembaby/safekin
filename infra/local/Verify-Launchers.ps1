# No processes or connections are created. Exercise the same predicates as the Windows launchers.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\LabRuntime.ps1"
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$web = [pscustomobject]@{
    Name = 'node.exe'
    CommandLine = 'node.exe "' + $root + '\web\node_modules\vite\bin\vite.js" preview --host 127.0.0.1 --port 4173 --strictPort'
}
if (!(Test-SafeKinProcess 'web' $web)) {throw 'The expected Vite command was refused.'}
foreach ($other in @(
    $web.CommandLine.Replace($root, "$root-copy"),
    $web.CommandLine.Replace('127.0.0.1','0.0.0.0'),
    $web.CommandLine.Replace('4173','4174'),
    ($web.CommandLine + ' --host localhost')
)) {
    $candidate = [pscustomobject]@{Name='node.exe';CommandLine=$other}
    if (Test-SafeKinProcess 'web' $candidate) {throw 'An unrelated web process was accepted.'}
}
$web.Name = 'java.exe'
if (Test-SafeKinProcess 'web' $web) {throw 'Wrong web executable accepted.'}
$api = [pscustomobject]@{Name='java.exe';CommandLine='java.exe -jar "' + $root + '\backend\trial\build\libs\safekin-family.jar"'}
if (!(Test-SafeKinProcess 'family' $api) -or (Test-SafeKinProcess 'backend' $api) -or
    (Test-SafeKinProcess 'identity' $api)) {throw 'Java processes must be distinct.'}

function New-TestListener([int]$Port, [int]$Owner = 42, [string]$Address = '127.0.0.1') {
    return [pscustomobject]@{LocalPort=$Port;LocalAddress=$Address;OwningProcess=$Owner}
}
$app = New-TestListener 18766
$management = New-TestListener 18767
if (!(Test-SafeKinBindings 'family' 42 @($app,$management))) {throw 'Expected family ports refused.'}
if ((Test-SafeKinBindings 'family' 42 @($app)) -or
    (Test-SafeKinBindings 'family' 42 @($app,$app)) -or
    (Test-SafeKinBindings 'family' 42 @($app,(New-TestListener 18767 9))) -or
    (Test-SafeKinBindings 'family' 42 @($app,(New-TestListener 18767 42 '0.0.0.0'))) -or
    (Test-SafeKinBindings 'web' 42 @((New-TestListener 4173),(New-TestListener 4173 42 '::')))) {
    throw 'Unverified port, process or binding accepted.'
}
Write-Host 'Windows launcher identity and port checks passed.'

. "$PSScriptRoot\TrialBrowser.ps1"
$person = Get-TrialWindow Wearer
$reader = Get-TrialWindow Caregiver
if ($person.Directory -eq $reader.Directory -or
    $person.Arguments[-1] -cne 'http://127.0.0.1:18882/start' -or
    $reader.Arguments[-1] -cne 'http://127.0.0.1:4173/family') {
    throw 'Expected separate browser profiles with fixed local addresses.'
}
foreach ($plan in @($person, $reader)) {
    if ($plan.Arguments[0] -cne ('--user-data-dir="' + $plan.Directory + '"') -or
        '--incognito' -notin $plan.Arguments -or '--disable-extensions' -notin $plan.Arguments -or
        '--disable-sync' -notin $plan.Arguments -or $plan.Arguments.Count -ne 8) {
        throw 'Unexpected test browser arguments.'
    }
}
$accepted = $false
try { Get-TrialWindow 'unknown' | Out-Null; $accepted = $true } catch {}
if ($accepted) {throw 'An unknown role was accepted.'}
Write-Host 'Checked fixed destinations and separate wearer and caregiver windows.'
