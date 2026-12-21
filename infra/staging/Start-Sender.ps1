param([switch]$Check)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$distribution = Join-Path $root 'backend\publisher\build\install\staging'
$jdk = Join-Path $env:LOCALAPPDATA 'SafeKin\tools\jdk-25.0.5.1+2'
if (!(Test-Path -LiteralPath "$jdk\bin\javaw.exe")) { $jdk = $env:JAVA_HOME }
if (!$jdk -or !(Test-Path -LiteralPath "$jdk\bin\javaw.exe")) { throw 'Install JDK 25 before opening the desktop sender.' }
if (!(Test-Path -LiteralPath "$distribution\classes\dev\safekin\publisher\TrialPublisher.class") -or
    !(Test-Path -LiteralPath "$distribution\classes\dev\safekin\client\TrialTargets.class") -or
    !(Test-Path -LiteralPath "$distribution\classes\visit.json") -or
    !(Test-Path -Path "$distribution\lib\gson-*.jar") -or
    (Test-Path -Path "$distribution\lib\family-client*.jar")) {
    throw 'Build the desktop staging distribution with :publisher:installStaging first.'
}
& "$PSScriptRoot\Show-Accounts.ps1" -Check
if ($Check) {return}
$main = 'dev.safekin.publisher.TrialPublisher'
$existing = Get-CimInstance Win32_Process -Filter "Name='javaw.exe'" |
    Where-Object { $_.CommandLine -and $_.CommandLine.Contains($main) }
if ($existing -or (Get-NetTCPConnection -LocalPort 18882 -State Listen -ErrorAction SilentlyContinue)) {
    throw 'A sender or sign-in window is already running. Finish that session before starting another.'
}
$classpath = "$distribution\classes;$distribution\lib\*"
# The sender is the interactive window requested by launching Test-Staging.cmd.
Start-Process -FilePath "$jdk\bin\javaw.exe" -WindowStyle Normal -WorkingDirectory $root -ArgumentList @(
    '-cp', ('"' + $classpath + '"'), $main
)
