# Build, inspect and sign the Google Play phone bundle with its own upload key. Never uploads.
[CmdletBinding()]
param([switch]$Offline)
$ErrorActionPreference = 'Stop'
$root = Join-Path $env:LOCALAPPDATA 'SafeKin'
if (Test-Path -LiteralPath "$root\tools\jdk-25.0.5.1+2\bin\java.exe") {
    $env:JAVA_HOME = "$root\tools\jdk-25.0.5.1+2"
}
if (Test-Path -LiteralPath "$root\tools\android-sdk\build-tools\37.0.0") {
    $env:ANDROID_HOME = "$root\tools\android-sdk"
}
$jdk = Join-Path $env:JAVA_HOME 'bin'
$bundletool = Join-Path $root 'tools\bundletool-all-1.18.3.jar'
# The upload key is separate from the private test signer, so neither can stand in for the other.
$keyDir = Join-Path $root 'play-upload-signing'
$output = Join-Path $root 'play-release'
$keystore = Join-Path $keyDir 'upload.p12'
$protected = Join-Path $keyDir 'passphrase.dpapi'
$pin = Join-Path $keyDir 'certificate.sha256'
$cert = Join-Path $keyDir 'upload-certificate.pem'
$package = 'dev.safekin.app'
$health = 'android.permission.health.'
$allowed = @("${health}READ_STEPS", "${health}READ_HEART_RATE", "${health}READ_SLEEP",
    'android.permission.WAKE_LOCK', 'android.permission.RECEIVE_BOOT_COMPLETED',
    "$package.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
$attempt = [Guid]::NewGuid().ToString('N')
foreach ($tool in @("$jdk\java.exe", "$jdk\keytool.exe", "$jdk\jarsigner.exe", $bundletool)) {
    if (!(Test-Path -LiteralPath $tool -PathType Leaf)) { throw "Missing build tool $tool" }
}
foreach ($path in @($root, $keyDir, $output, $keystore, $protected, $pin, $cert)) {
    if ((Test-Path -LiteralPath $path) -and
        (Get-Item -Force -LiteralPath $path).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "Unexpected link at $path"
    }
}
$checkout = (Resolve-Path "$PSScriptRoot\..").Path
if ([IO.Path]::GetFullPath($root) -eq $checkout -or [IO.Path]::GetFullPath($root).StartsWith($checkout + '\',
        [StringComparison]::OrdinalIgnoreCase)) { throw 'Keep the upload key outside the checkout.' }

$tasks = @('-p', $PSScriptRoot, '--console=plain', 'verifyModuleBoundaries', ':phone:testDeviceDebugUnitTest',
    ':phone:lintDeviceRelease', ':phone:bundleDeviceRelease')
if ($Offline) { $tasks += '--offline' }
& "$PSScriptRoot\gradlew.bat" @tasks
if ($LASTEXITCODE -ne 0) { throw 'Release build failed. Nothing was signed.' }
$unsigned = "$PSScriptRoot\phone\build\outputs\bundle\deviceRelease\phone-device-release.aab"
if (!(Test-Path -LiteralPath $unsigned -PathType Leaf)) { throw 'Missing release bundle.' }
$digest = (Get-FileHash -Algorithm SHA256 -LiteralPath $unsigned).Hash

& "$jdk\java.exe" --sun-misc-unsafe-memory-access=allow -jar $bundletool validate "--bundle=$unsigned" | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Bundletool rejected the bundle.' }
[xml]$manifest = & "$jdk\java.exe" --sun-misc-unsafe-memory-access=allow -jar $bundletool dump manifest "--bundle=$unsigned"
if ($LASTEXITCODE -ne 0) { throw 'Could not read the bundle manifest.' }
$ns = 'http://schemas.android.com/apk/res/android'
$node = $manifest.manifest
if ($node.package -cne $package) { throw "Unexpected application ID $($node.package)" }
$application = $node.application
if ($application.GetAttribute('debuggable', $ns) -eq 'true') { throw 'Refusing to sign a debuggable build.' }
if ($application.GetAttribute('allowBackup', $ns) -ne 'false') { throw 'Backup must stay disabled.' }
if ($application.GetAttribute('usesCleartextTraffic', $ns) -ne 'false') { throw 'Cleartext must stay disabled.' }
$permissions = @($node.SelectNodes('uses-permission') | ForEach-Object { $_.GetAttribute('name', $ns) })
$unexpected = @($permissions | Where-Object { $_ -cnotin $allowed })
if ($unexpected) { throw "Unexpected permissions: $($unexpected -join ', ')" }
foreach ($required in $allowed[0..2]) {
    if ($required -cnotin $permissions) { throw "Missing $required" }
}
$components = @($application.SelectNodes('*') | ForEach-Object { $_.GetAttribute('name', $ns) })
foreach ($absent in @('dev.safekin.security.VisitProvider', 'dev.safekin.phone.WatchMessages')) {
    if ($absent -cin $components) { throw "Unexpected component $absent" }
}
$version = $node.GetAttribute('versionCode', $ns)
if ($version -notmatch '^[1-9][0-9]*$') { throw 'Missing version code.' }
Write-Host "Inspected $package version $($node.GetAttribute('versionName', $ns)) ($version). Permissions: $($permissions -join ', ')"

# Create the upload key once. Play App Signing holds the app signing key, and Play Console can reset a lost upload key.
Add-Type -AssemblyName System.Security
$scope = [Security.Cryptography.DataProtectionScope]::CurrentUser
$create = !(Test-Path -LiteralPath $keyDir)
if ($create) {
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
    throw 'Incomplete upload key. Restore it or reset the upload key in Play Console.'
}
$candidate = Join-Path $root "$attempt-play.aab"
$secret = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($protected), $null, $scope)
try {
    try {
        $env:SAFEKIN_UPLOAD_KEY_PASS = [Convert]::ToBase64String($secret)
        if ($create) {
            & "$jdk\keytool.exe" -genkeypair -alias upload -storetype PKCS12 -keystore $keystore -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 10000 -dname 'CN=SafeKin Upload' -storepass:env SAFEKIN_UPLOAD_KEY_PASS -noprompt
            if ($LASTEXITCODE -ne 0) { throw 'Upload key generation failed.' }
            & "$jdk\keytool.exe" -exportcert -rfc -alias upload -keystore $keystore -storepass:env SAFEKIN_UPLOAD_KEY_PASS -file $cert
            if ($LASTEXITCODE -ne 0) { throw 'Unable to export the upload certificate.' }
            $der = [Convert]::FromBase64String(((Get-Content -LiteralPath $cert) -notmatch '-----' -join ''))
            $sha = [Security.Cryptography.SHA256]::Create()
            try { $hex = -join ($sha.ComputeHash($der) | ForEach-Object { $_.ToString('X2') }) } finally { $sha.Dispose() }
            [IO.File]::WriteAllText($pin, $hex)
        }
        Copy-Item -LiteralPath $unsigned -Destination $candidate
        if ((Get-FileHash -Algorithm SHA256 -LiteralPath $candidate).Hash -cne $digest) {
            throw 'The inspected bundle changed before signing.'
        }
        & "$jdk\jarsigner.exe" -keystore $keystore -storetype PKCS12 -storepass:env SAFEKIN_UPLOAD_KEY_PASS -sigalg SHA256withRSA -digestalg SHA-256 $candidate upload | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Signing failed.' }
    } finally {
        $env:SAFEKIN_UPLOAD_KEY_PASS = $null
        [Array]::Clear($secret, 0, $secret.Length)
    }
    # Upload certificates are self-signed, so strict mode always fails. Pin the certificate below instead.
    $verified = & "$jdk\jarsigner.exe" -verify $candidate
    if ($LASTEXITCODE -ne 0 -or !($verified -match '^jar verified\.') -or
        ($verified -match 'unsigned entries')) { throw 'Signature verification failed.' }
    $printed = (& "$jdk\keytool.exe" -printcert -jarfile $candidate) -join "`n"
    $expected = [IO.File]::ReadAllText($pin).Trim()
    $match = [regex]::Match($printed, 'SHA256:\s*([0-9A-F:]+)')
    if (!$match.Success -or ($match.Groups[1].Value -replace ':', '') -cne $expected) {
        throw 'The bundle is not signed by the pinned upload key.'
    }
    & "$jdk\java.exe" --sun-misc-unsafe-memory-access=allow -jar $bundletool validate "--bundle=$candidate" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Bundletool rejected the signed bundle.' }
    [void][IO.Directory]::CreateDirectory($output)
    $name = "SafeKin-$version.aab"
    $destination = Join-Path $output $name
    if (Test-Path -LiteralPath $destination) { Remove-Item -LiteralPath $destination }
    [IO.File]::Move($candidate, $destination)
    $hash = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash
    [IO.File]::WriteAllText("$destination.sha256", "$hash  $name" + [Environment]::NewLine)
    Write-Host "Signed Play bundle at $destination"
    Write-Host "Bundle SHA-256 $hash"
    Write-Host "Upload certificate SHA-256 $expected ($cert)"
} finally {
    if (Test-Path -LiteralPath $candidate -PathType Leaf) { Remove-Item -LiteralPath $candidate -Force }
}
