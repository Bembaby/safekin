# Build a standalone phone or a matched private pair. Never install, upload or use a Play signing key.
[CmdletBinding()]
param([switch]$Offline,[switch]$Pair)
$ErrorActionPreference = 'Stop'
$root = Join-Path $env:LOCALAPPDATA 'SafeKin'
if (Test-Path -LiteralPath "$root\tools\jdk-25.0.5.1+2\bin\java.exe") {
    $env:JAVA_HOME = "$root\tools\jdk-25.0.5.1+2"
}
if (Test-Path -LiteralPath "$root\tools\android-sdk\build-tools\37.0.0") {
    $env:ANDROID_HOME = "$root\tools\android-sdk"
}
$jdk = Join-Path $env:JAVA_HOME 'bin'
$buildTools = Join-Path $env:ANDROID_HOME 'build-tools\37.0.0'
$signer = "$buildTools\lib\apksigner.jar"
$keyDir = Join-Path $root 'private-phone-signing'
$phoneOnly = Join-Path $root 'private-phone'
$pairRoot = Join-Path $root 'private-pair'
$keystore = Join-Path $keyDir 'phone.p12'
$protected = Join-Path $keyDir 'passphrase.dpapi'
$pin = Join-Path $keyDir 'certificate.sha256'
$target = Join-Path $phoneOnly 'SafeKin-Private.apk'
$cert = Join-Path $keyDir 'public.cer'
$attempt = [Guid]::NewGuid().ToString('N')
foreach ($tool in @("$jdk\java.exe", "$jdk\keytool.exe", $signer, "$buildTools\aapt2.exe",
        "$buildTools\zipalign.exe", "$env:ANDROID_HOME\cmdline-tools\latest\bin\apkanalyzer.bat")) {
    if (!(Test-Path -LiteralPath $tool -PathType Leaf)) { throw "Missing build tool $tool" }
}
foreach ($path in @($root, $keyDir, $phoneOnly, $pairRoot, "$pairRoot\current.txt", $keystore, $protected, $pin, $cert,
        $target, "$target.sha256")) {
    if ((Test-Path -LiteralPath $path) -and
        (Get-Item -Force -LiteralPath $path).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "Unexpected link at $path"
    }
}
$checkout = (Resolve-Path "$PSScriptRoot\..").Path
if ([IO.Path]::GetFullPath($root) -eq $checkout -or [IO.Path]::GetFullPath($root).StartsWith($checkout + '\',
        [StringComparison]::OrdinalIgnoreCase)) { throw 'Keep the private signer outside the checkout.' }

$tasks = @('-p', $PSScriptRoot, '--console=plain', 'verifyModuleBoundaries', ':phone:testDeviceDebugUnitTest')
if ($Pair) {
    $tasks += @(':phone:assemblePairedPilot', ':phone:lintPairedPilot', ':phone:testPairedDebugUnitTest',
        ':wear:assemblePilot', ':wear:lintPilot', ':wear:testPilotUnitTest',
        ':core:link:testDebugUnitTest', ':checkin-contract:test')
    $builds = @(
        [pscustomobject]@{ Kind='PairedPhone'; Option='--paired-phone'; Name='SafeKin-Private-Phone.apk'
            Source="$PSScriptRoot\phone\build\outputs\apk\paired\pilot\phone-paired-pilot-unsigned.apk" },
        [pscustomobject]@{ Kind='PairedWatch'; Option='--paired-watch'; Name='SafeKin-Private-Watch.apk'
            Source="$PSScriptRoot\wear\build\outputs\apk\pilot\wear-pilot-unsigned.apk" }
    )
} else {
    $tasks += @(':phone:lintDevicePilot', ':phone:assembleDevicePilot')
    $builds = @(
        [pscustomobject]@{ Kind='Standalone'; Option='--pilot'; Name='SafeKin-Private.apk'
            Source="$PSScriptRoot\phone\build\outputs\apk\device\pilot\phone-device-pilot-unsigned.apk" }
    )
}
if ($Offline) { $tasks += '--offline' }
& "$PSScriptRoot\gradlew.bat" @tasks
if ($LASTEXITCODE -ne 0) {throw 'Private build failed. No APK was published.'}
foreach ($build in $builds) {
    $unsigned = $build.Source
    if (!(Test-Path -LiteralPath $unsigned -PathType Leaf)) {throw 'Missing unsigned private APK.'}
    $badge = & "$buildTools\aapt2.exe" dump badging $unsigned
    if ($LASTEXITCODE -ne 0 -or !($badge -cmatch "^package: name='dev\.safekin\.local\.pilot' ") -or
        $badge -match '^application-debuggable') {throw 'Refusing to sign an unexpected build.'}
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $unsigned).Hash
    & python.exe -B "$PSScriptRoot\..\tools\verify_android.py" $build.Option $unsigned
    if ($LASTEXITCODE -ne 0) {throw 'Unsigned APK boundary checks failed. No key was opened.'}
    $build | Add-Member -NotePropertyName Digest -NotePropertyValue $hash
    $build | Add-Member -NotePropertyName Candidate -NotePropertyValue (Join-Path $root "$attempt-$($build.Kind).apk")
}

# Only create an identity on a fresh installation. Losing it would prevent an in-place update.
Add-Type -AssemblyName System.Security
$scope = [Security.Cryptography.DataProtectionScope]::CurrentUser
$create = !(Test-Path -LiteralPath $keyDir)
if ($create) {
    if ((Test-Path -LiteralPath $phoneOnly) -or (Test-Path -LiteralPath $pairRoot)) { throw 'Restore the existing private test signer first.' }
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl = [Security.AccessControl.DirectorySecurity]::new()
    $acl.SetAccessRuleProtection($true, $false)
    $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
        $sid, 'FullControl', 'ContainerInherit,ObjectInherit', 'None', 'Allow'))
    [void][IO.Directory]::CreateDirectory($keyDir, $acl)
    $random = [byte[]]::new(32)
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($random)
        [IO.File]::WriteAllBytes($protected, [Security.Cryptography.ProtectedData]::Protect($random, $null, $scope))
    } finally {
        [Array]::Clear($random, 0, $random.Length)
        $rng.Dispose()
    }
} elseif (!(Test-Path -LiteralPath $keystore -PathType Leaf) -or
    !(Test-Path -LiteralPath $pin -PathType Leaf) -or !(Test-Path -LiteralPath $protected -PathType Leaf)) {
    throw 'Incomplete signing identity. Restore it before building an update.'
}
$secret = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($protected), $null, $scope)
$pointer = Join-Path $root "$attempt.txt"
try {
    try {
        $env:SAFEKIN_PILOT_KEY_PASS = [Convert]::ToBase64String($secret)
        if ($create) {
            & "$jdk\keytool.exe" -genkeypair -alias phone-pilot -storetype PKCS12 -keystore $keystore -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 10000 -dname 'CN=SafeKin Private Phone' -storepass:env SAFEKIN_PILOT_KEY_PASS -noprompt
            if ($LASTEXITCODE -ne 0) { throw 'Private test key generation failed.' }
            & "$jdk\keytool.exe" -exportcert -alias phone-pilot -keystore $keystore -storepass:env SAFEKIN_PILOT_KEY_PASS -file $cert
            if ($LASTEXITCODE -ne 0) { throw 'Unable to pin the private test certificate.' }
            [IO.File]::WriteAllText($pin, (Get-FileHash -Algorithm SHA256 -LiteralPath $cert).Hash)
        }
        foreach ($build in $builds) {
            if ((Get-FileHash -Algorithm SHA256 -LiteralPath $build.Source).Hash -cne $build.Digest) {
                throw 'The inspected build changed before signing.'
            }
            & "$jdk\java.exe" --enable-native-access=ALL-UNNAMED -jar $signer sign --ks $keystore --ks-key-alias phone-pilot --ks-pass env:SAFEKIN_PILOT_KEY_PASS --v4-signing-enabled false --out $build.Candidate $build.Source
            if ($LASTEXITCODE -ne 0) {throw 'Signing failed.'}
        }
    } finally {
        $env:SAFEKIN_PILOT_KEY_PASS = $null
        [Array]::Clear($secret, 0, $secret.Length)
    }
    $expected = [IO.File]::ReadAllText($pin).Trim()
    foreach ($build in $builds) {
        & "$PSScriptRoot\Verify-PrivateApk.ps1" -Apk $build.Candidate -ExpectedSigner $expected -Kind $build.Kind
    }
    # Make the new pair discoverable only after both files and checksums are complete.
    $output = if ($Pair) {Join-Path $pairRoot $attempt} else {$phoneOnly}
    [void][IO.Directory]::CreateDirectory($output)
    foreach ($build in $builds) {
        $destination = Join-Path $output $build.Name
        $hash = (Get-FileHash -LiteralPath $build.Candidate -Algorithm SHA256).Hash
        if (!$Pair -and (Test-Path -LiteralPath $destination)) {
            $backup = Join-Path $root "$attempt.previous.apk"
            [IO.File]::Replace($build.Candidate, $destination, $backup)
            Remove-Item -LiteralPath $backup
        } else {
            [IO.File]::Move($build.Candidate, $destination)
        }
        [IO.File]::WriteAllText("$destination.sha256", "$hash  $($build.Name)" + [Environment]::NewLine)
        Write-Host "Verified private package at $destination"
        Write-Host "APK SHA-256 $hash"
    }
    if ($Pair) {
        [IO.File]::WriteAllText($pointer, $attempt)
        $current = Join-Path $pairRoot 'current.txt'
        if (Test-Path -LiteralPath $current) {
            $backup = Join-Path $root "$attempt.previous.txt"
            [IO.File]::Replace($pointer, $current, $backup)
            Remove-Item -LiteralPath $backup
        } else {
            [IO.File]::Move($pointer, $current)
        }
    }
    Write-Host "Signer SHA-256 $expected"
} finally {
    foreach ($temporary in @($builds.Candidate) + @($pointer)) {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {Remove-Item -LiteralPath $temporary -Force}
    }
}
