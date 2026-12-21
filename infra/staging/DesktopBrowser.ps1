# Called by the desktop staging sender only. The caller cannot set a browser destination.
param([Parameter(Mandatory)][ValidateSet('Wearer','Caregiver')][string]$Role)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\..\local\TrialBrowser.ps1"
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$caller = Get-CimInstance Win32_Process -Filter "ProcessId=$PID"
$sender = Get-CimInstance Win32_Process -Filter "ProcessId=$($caller.ParentProcessId)"
if (!$sender -or $sender.Name -ne 'javaw.exe' -or !$sender.CommandLine -or
    !$sender.CommandLine.Contains("$root\backend\publisher\build\install\staging\classes;") -or
    !$sender.CommandLine.Contains('dev.safekin.publisher.TrialPublisher')) {
    throw 'Open this action in the staging sender.'
}
if ($Role -eq 'Wearer') {
    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort 18882)
    if ($listeners.Count -ne 1 -or $listeners[0].LocalAddress -ne '127.0.0.1' -or
        $listeners[0].OwningProcess -ne $sender.ProcessId) {throw 'No sender sign-in is waiting.'}
    $url = 'http://127.0.0.1:18882/start'
} else {
    $url = 'https://safekin-staging.vercel.app/family'
}
$folder = Join-Path $env:LOCALAPPDATA 'SafeKin'
foreach ($child in @('', 'browsers', 'staging', $Role)) {
    if ($child) { $folder = Join-Path $folder $child }
    $check = [IO.Directory]::CreateDirectory($folder)
    if ($check.Attributes -band [IO.FileAttributes]::ReparsePoint) {throw 'Use a browser folder without links.'}
}
if ($folder -match '["\r\n]') {throw 'Invalid browser directory.'}
# Separate interactive profiles keep the two sign-ins apart. No secrets go in arguments.
Start-Process -FilePath (Get-SafeKinChrome) -WindowStyle Normal -ArgumentList @(
    ('--user-data-dir="' + $folder + '"'), '--incognito', '--disable-sync', '--disable-extensions',
    '--no-first-run', '--no-default-browser-check', '--new-window', $url
)
