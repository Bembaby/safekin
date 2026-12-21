# Called only by the interactive desktop sender. No browser destinations are supplied by the caller.
param([Parameter(Mandatory)][ValidateSet('Wearer','Caregiver')][string]$Role)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\LabRuntime.ps1"
. "$PSScriptRoot\TrialBrowser.ps1"
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$senderId = [int](Get-Content -LiteralPath "$env:LOCALAPPDATA\SafeKin\run\sender.pid" -Raw)
$caller = Get-CimInstance Win32_Process -Filter "ProcessId=$PID"
$sender = Get-CimInstance Win32_Process -Filter "ProcessId=$senderId"
if (!$caller -or !$sender -or $caller.ParentProcessId -ne $senderId -or $sender.Name -ne 'javaw.exe' -or
    !$sender.CommandLine.Contains("$root\backend\publisher\build\install\publisher\lib\") -or
    !$sender.CommandLine.Contains('dev.safekin.publisher.TrialPublisher')) {
    throw 'Open the trial from the SafeKin sender.'
}
if ($Role -eq 'Wearer') {
    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort 18882)
    if ($listeners.Count -ne 1 -or $listeners[0].LocalAddress -ne '127.0.0.1' -or
        $listeners[0].OwningProcess -ne $senderId) {throw 'No verified sender sign-in is waiting.'}
}
Open-TrialWindow $Role
