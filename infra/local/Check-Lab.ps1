# Read-only local diagnostics. Never start services, decrypt an account or print HTTP response bodies.
param([switch]$RequireReady, [switch]$DuringVerification)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\LabRuntime.ps1"
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$base = Join-Path $env:LOCALAPPDATA 'SafeKin'
$run = Join-Path $base 'run'

function Test-SafeKinResponse([string]$Path, [int]$Expected, [scriptblock]$Validate) {
    $request = [Net.HttpWebRequest]::Create("http://127.0.0.1:$Path")
    $request.Proxy = $null
    $request.AllowAutoRedirect = $false
    $request.Timeout = 4000
    $request.ReadWriteTimeout = 4000
    $request.KeepAlive = $false
    $reply = $null
    try {
        try {$reply = $request.GetResponse()}
        catch [Net.WebException] {$reply = $_.Exception.Response}
        if (!$reply -or [int]$reply.StatusCode -ne $Expected -or
            $reply.Headers['Cache-Control'] -notmatch '(?:^|,\s*)no-store(?:,|$)') {return $false}
        if (!$Validate) {return $true}
        $reader = [IO.StreamReader]::new($reply.GetResponseStream())
        try {
            # Keep a hard limit even when a local listener returns an unexpected body.
            $capacity = if ($Path -eq '18767/actuator/prometheus') {524288} else {65536}
            $buffer = [char[]]::new($capacity)
            $n = $reader.ReadBlock($buffer,0,$buffer.Length)
            if ($n -eq $buffer.Length) {return $false}
            return (& $Validate ([string]::new($buffer,0,$n)))
        } finally {$reader.Dispose()}
    } catch {return $false}
    finally {if ($reply) {$reply.Dispose()}}
}

Write-Host 'SafeKin | Synthetic Windows lab'
Write-Host 'No settings, accounts or saved examples will be changed.'
$running = @{}
$issues = @()
foreach ($name in @('backend','web','identity','family')) {
    $ports = @(Get-SafeKinPorts $name)
    $bindings = @(Get-NetTCPConnection -State Listen -LocalPort $ports -ErrorAction SilentlyContinue)
    $worker = Get-SafeKinProcess $name
    $ok = $worker -and (Test-SafeKinBindings $name $worker.ProcessId $bindings)
    $label = switch ($name) {
        'backend' {'Browser lab API'}
        'web' {'Browser pages'}
        'identity' {'Temporary sign-in'}
        'family' {'Family API and readiness'}
    }
    $running[$name] = $ok
    if ($ok) {
        Write-Host "[OK] $label on loopback ($($ports -join ', '))"
    } elseif (!$worker -and !$bindings) {
        Write-Host "[Off] $label"
    } else {
        $issues += "Cannot verify $label on port(s) $($ports -join ', '). Do not enter a code or stop unrelated processes."
    }
}

if ($running.web -xor $running.backend) {
    $issues += 'Only part of the browser lab is running. Restart the browser lab together.'
}
if (($running.family -or $running.identity) -and !($running.web -and $running.backend -and $running.family -and $running.identity)) {
    $issues += 'Only part of the family trial is running. Close the sender and restart the trial.'
}
if (!$issues.Count -and $running.web) {
    if (!(Test-SafeKinResponse '4173/' 200 {param($html) $html.Contains('SafeKin')}) -or
        !(Test-SafeKinResponse '4173/family' 200 {param($html) $html.Contains('SafeKin | Family view')})) {
        $issues += 'The local pages are unavailable or missing their no-store response.'
    } else {Write-Host '[OK] Both browser pages respond without caching'}
}
$family = $running.family -and $running.identity -and $running.web -and $running.backend
if (!$issues.Count -and $family) {
    if (!(Test-SafeKinResponse '18880/realms/safekin/.well-known/openid-configuration' 200 {
        param($body) ($body | ConvertFrom-Json).issuer -ceq 'http://localhost:18880/realms/safekin'
    }) -or !(Test-Path -LiteralPath "$run\identity.dat" -PathType Leaf)) {
        $issues += 'The temporary identity service or account file needs attention.'
    }
    if (!(Test-SafeKinResponse '18767/actuator/health/readiness' 200 {
        param($body) ($body | ConvertFrom-Json).status -ceq 'UP'
    }) -or !(Test-SafeKinResponse '4173/dashboard/api/v1/me' 401)) {
        $issues += 'The family readiness or signed-out access check failed.'
    }
    if (!$issues.Count) {Write-Host '[OK] Issuer, family readiness and refused signed-out request'}
    if (!(Test-SafeKinResponse '18766/actuator/prometheus' 404) -or
        !(Test-SafeKinResponse '18767/actuator/prometheus' 200 {
            param($metrics)
            $metrics -match '(?m)^safekin_requests_seconds_count\{[^}]*outcome="denied"[^}]*\} [1-9]' -and
            $metrics -match '(?m)^safekin_telemetry_dropped_total ' -and
            $metrics -notmatch '(/(api|dashboard)/|requestId|[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12})'
        })) {
        $issues += 'The local operational metrics or the separation between listeners needs attention.'
    } else {Write-Host '[OK] Private aggregate counters and no scrape on the application port'}
}
$mode = 'desktop'
if ($running.family) {
    if (Test-Path -LiteralPath "$run\family-mode" -PathType Leaf) {
        $mode = (Get-Content -LiteralPath "$run\family-mode" -Raw).Trim()
    } else {$mode = ''}
    if ($mode -notin @('phone','desktop')) {$issues += 'The trial needs a known sender type.'}
}

$packages = @(
    'android\phone\build\outputs\apk\lab\debug\phone-lab-debug.apk',
    'android\phone\build\outputs\apk\device\debug\phone-device-debug.apk',
    'android\test-writer\build\outputs\apk\debug\test-writer-debug.apk',
    'android\publisher\build\outputs\apk\debug\publisher-debug.apk',
    'android\wear\build\outputs\apk\debug\wear-debug.apk'
)
. "$PSScriptRoot\TrialBrowser.ps1"
try {
    Get-SafeKinChrome | Out-Null
    Write-Host '[OK] Chrome installed for separate wearer and caregiver profiles'
} catch {
    $issues += 'The family walkthrough needs Google Chrome in a standard Windows installation folder.'
}
$missing = @($packages | Where-Object {!(Test-Path -LiteralPath "$root\$_" -PathType Leaf)})
$profiles = @('SafeKinPhone','SafeKinWear6') | Where-Object {Test-Path -LiteralPath "$base\avd\$_.ini" -PathType Leaf}
Write-Host "[Files] $(5 - $missing.Count)/5 debug APKs and $(@($profiles).Count)/2 walkthrough profiles present."
if (!$DuringVerification -and (Test-Path -LiteralPath "$base\private-phone")) {
    try {
        & "$root\android\Verify-PrivateApk.ps1" -LocalFile
        Write-Host '[OK] SafeKin Private APK and checksum verified separately from the emulator packages.'
    } catch {
        $issues += 'Private phone verification failed. Do not install this copy. Check the tools and original signer, then use Build-PrivatePhone.cmd.'
    }
}
if (!$DuringVerification -and (Test-Path -LiteralPath "$base\private-pair\current.txt")) {
    try {
        & "$root\android\Verify-PrivateApk.ps1" -LocalFile -Pair
        Write-Host '[OK] Both private companion packages match the pinned private signer.'
    } catch {
        $issues += 'The private companion pair could not be verified. Keep both files off devices until Check-PrivatePair.cmd passes.'
    }
}
if ($RequireReady -and (!$family -or $mode -ne 'desktop' -or $missing.Count -or @($profiles).Count -ne 2)) {
    $issues += 'The complete desktop trial with five debug packages and two walkthrough profiles was expected.'
}
if ($issues.Count) {
    foreach ($issue in $issues) {Write-Host "[Check] $issue"}
    throw 'Check the recovery table in TESTING.md. The check made no changes.'
}
if (!$DuringVerification) {
    if (Get-Command python.exe -ErrorAction SilentlyContinue) {
        # Keep diagnostics read-only, including when importing the source inventory helper.
        python.exe -B "$root\tools\verification_state.py" status
        if ($LASTEXITCODE) {Write-Host '[Check] No current full-check result could be confirmed.'}
    } else {Write-Host '[Info] Install Python 3.11 or later to compare the last full check.'}
}
if ($mode -eq 'phone') {Write-Host 'Continue with Test-Android-Family.cmd.'}
else {Write-Host 'Use Test-Family.cmd for the sender, accounts and caregiver browser.'}
Write-Host 'Use Test-Android.cmd for the phone and watch, or Test-Health-Connect.cmd for local import.'
Write-Host 'Use Test-Visit.cmd for example PDFs and CSV files without an emulator.'
