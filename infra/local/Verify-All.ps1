# Rebuild, verify all local components and restore an empty synthetic family trial.
param([switch]$Reset)
$ErrorActionPreference = 'Stop'
if (!$Reset) {throw 'This run replaces the trial accounts and database. Close the sender and use -Reset.'}
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
Set-Location -LiteralPath $root
$tools = Join-Path $env:LOCALAPPDATA 'SafeKin\tools'
if (Test-Path -LiteralPath "$tools\jdk-25.0.5.1+2\bin\java.exe") { $env:JAVA_HOME = "$tools\jdk-25.0.5.1+2" }
if (Test-Path -LiteralPath "$tools\android-sdk") { $env:ANDROID_HOME = "$tools\android-sdk" }
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
$startTime = Get-Date
Write-Host 'Checking source files and workflow boundaries.'
$sourceDigest = python.exe -B tools\verification_state.py start
if ($LASTEXITCODE -or $sourceDigest -cnotmatch '^[0-9a-f]{64}$') {throw 'Could not inventory the source files.'}
& "$PSScriptRoot\Verify-Source.ps1"
Write-Host 'Compiling seven debug packages and three unsigned private packages. Checking tests, coverage, lint and boundaries.'
$tasks = @(
    ':spotlessCheck', ':verifyModuleBoundaries', ':core:link:testDebugUnitTest',
    ':core:domain:check', ':core:healthconnect:testDebugUnitTest', ':feature:reports:test', ':checkin-contract:test',
    ':phone:assembleLabDebug', ':phone:assembleDeviceDebug', ':wear:assembleDebug',
    ':phone:assembleDevicePilot', ':phone:lintDevicePilot', ':phone:test', ':core:security:assembleDebugAndroidTest',
    ':phone:assemblePairedDebug', ':phone:assemblePairedDebugAndroidTest', ':phone:lintPairedDebug',
    ':phone:assemblePairedPilot', ':phone:lintPairedPilot', ':wear:assemblePilot', ':wear:lintPilot', ':wear:testPilotUnitTest',
    ':test-writer:assembleDebug', ':publisher:assembleDebug', ':publisher:assembleHealth',
    ':phone:lintLabDebug', ':phone:lintDeviceDebug', ':wear:lintDebug',
    ':publisher:lintDebug', ':publisher:lintHealth', ':test-writer:lintDebug',
    ':phone:assembleLabDebugAndroidTest', ':phone:assembleDeviceDebugAndroidTest', ':wear:assembleDebugAndroidTest',
    ':publisher:assembleDebugAndroidTest', ':core:link:assembleDebugAndroidTest',
    ':core:database:assembleDebugAndroidTest', ':core:data:assembleDebugAndroidTest'
)
& "$root\android\gradlew.bat" -p android --console=plain @tasks
if ($LASTEXITCODE) {throw 'Android build or test failure.'}
# The sender tests cover one build type per invocation.
& "$root\android\gradlew.bat" -p android --console=plain '-Psafekin.senderTests=health' ':publisher:assembleHealthAndroidTest'
if ($LASTEXITCODE) {throw 'Health Connect sender test build failure.'}
python.exe tools\verify_results.py android
if ($LASTEXITCODE) {throw 'Missing or incomplete Android tests.'}
python.exe tools\verify_android.py
if ($LASTEXITCODE) {throw 'Unexpected Android package permissions or entry points.'}
& "$PSScriptRoot\Open-Visit.ps1" -PrepareOnly
& "$root\android\Verify-Instrumentation.ps1" -SkipBuild
Write-Host 'Rebuilding Spring, PostgreSQL, the web client and the synthetic family trial.'
& "$PSScriptRoot\Verify-Family.ps1" -Reset -Build -Android -HealthSender
python.exe tools\verify_results.py backend web
if ($LASTEXITCODE) {throw 'Missing or incomplete JVM or browser tests.'}
Push-Location -LiteralPath "$root\web"
try {
    npm.cmd audit --audit-level=high
    if ($LASTEXITCODE) {throw 'Check the web dependency audit or registry availability.'}
} finally { Pop-Location }
& "$PSScriptRoot\Check-Lab.ps1" -RequireReady -DuringVerification
python.exe -B tools\verification_state.py finish $sourceDigest
if ($LASTEXITCODE) {throw 'The checkout changed during verification or the final packages were incomplete. No new result was recorded.'}
$minutes = [math]::Round(((Get-Date) - $startTime).TotalMinutes, 1)
Write-Host "All local verification suites passed in $minutes minutes."
Write-Host 'Use Test-Family.cmd for a fresh trial. Paired delivery and Health Connect have separate checks in TESTING.md.'
