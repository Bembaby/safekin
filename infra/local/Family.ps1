param([switch]$Stop,[switch]$Build,[switch]$KeepIdentity)
$ErrorActionPreference='Stop'
. "$PSScriptRoot\TestAccounts.ps1"
. "$PSScriptRoot\LabRuntime.ps1"
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$folder = Join-Path $env:LOCALAPPDATA 'SafeKin\run'
$jar = Join-Path $root 'backend\trial\build\libs\safekin-family.jar'
$pidFile = Join-Path $folder 'family.pid'
if (Test-Path -LiteralPath "$env:LOCALAPPDATA\SafeKin\tools\jdk-25.0.5.1+2\bin\java.exe") {
    $env:JAVA_HOME = "$env:LOCALAPPDATA\SafeKin\tools\jdk-25.0.5.1+2"
}
if (Test-Path -LiteralPath $pidFile) {
    $owned = Get-SafeKinProcess 'family'
    if ($owned) {
        $id = $owned.ProcessId
        if (!$Build -and !$Stop) {
            Assert-SafeKinListener 'family'
            $status=Invoke-RestMethod -MaximumRedirection 0 -Uri 'http://127.0.0.1:18767/actuator/health/readiness' -TimeoutSec 2
            if ($status.status -ne 'UP' -or !(Test-Path -LiteralPath "$folder\identity.dat")) {throw 'Reset the local family trial before testing.'}
            & "$PSScriptRoot\Identity.ps1" -Check
            Write-Host 'The family API is already running.'
            return
        }
        $process = Get-Process -Id $id
        $signal = Join-Path $folder "stop-$id"
        Set-Content -LiteralPath $signal -Value 'stop' -Encoding ascii
        if (!$process.WaitForExit(45000)) {throw 'The family server did not stop.'}
        Remove-Item -LiteralPath $signal
    }
    Remove-Item -LiteralPath $pidFile
}
if ($Stop) {
    if (!$KeepIdentity) {
        & "$PSScriptRoot\Identity.ps1" -Stop
        if (Test-Path -LiteralPath "$folder\family-mode") {Remove-Item -LiteralPath "$folder\family-mode"}
    }
    return
}
if (Get-NetTCPConnection -State Listen -LocalPort 18766,18767 -ErrorAction SilentlyContinue) {
    throw 'Another process uses a family port. No unrelated process changed.'
}
if ($Build -or !(Test-Path -LiteralPath $jar)) {
    & "$root\backend\gradlew.bat" -p "$root\backend" :trial:bootJar --console=plain
    if ($LASTEXITCODE) {throw 'Family build failed.'}
}
& "$PSScriptRoot\Identity.ps1"
try {
    $env:SAFEKIN_TRIAL_SECRET = (Get-TrialSettings "$folder\identity.dat").webSecret
    $env:SAFEKIN_LAB_CONTROL = $folder
    $proc = Start-Process -FilePath "$env:JAVA_HOME\bin\java.exe" -ArgumentList ('-Xms64m -Xmx512m -jar "' + $jar + '"') -WorkingDirectory $root -WindowStyle Hidden -PassThru -RedirectStandardOutput "$folder\family.log" -RedirectStandardError "$folder\family-err.log"
    Set-Content -LiteralPath $pidFile -Value $proc.Id -Encoding ascii
} finally {
    $env:SAFEKIN_TRIAL_SECRET = $null
    $env:SAFEKIN_LAB_CONTROL = $null
}
for ($i=0; $i -lt 90; $i++) {
    if ($proc.HasExited) {throw 'Family trial exited. Check family.log in the local run folder.'}
    try {
        $status=Invoke-RestMethod -MaximumRedirection 0 -Uri 'http://127.0.0.1:18767/actuator/health/readiness' -TimeoutSec 2
        if ($status.status -eq 'UP') {
            Assert-SafeKinListener 'family'
            Write-Host 'Family trial ready on loopback with a new disposable database.'
            return
        }
    } catch {Start-Sleep -Milliseconds 600}
}
throw 'The family trial did not pass its startup check.'
