# Verify a candidate or recheck previously signed builds using only the public certificate pin.
[CmdletBinding()]
param(
    [Parameter(Mandatory,ParameterSetName='Candidate')][string]$Apk,
    [Parameter(Mandatory,ParameterSetName='Candidate')][ValidatePattern('^[A-Fa-f0-9]{64}$')][string]$ExpectedSigner,
    [Parameter(ParameterSetName='Candidate')][ValidateSet('Standalone','PairedPhone','PairedWatch')][string]$Kind = 'Standalone',
    [Parameter(Mandatory,ParameterSetName='Installed')][switch]$LocalFile,
    [Parameter(ParameterSetName='Installed')][switch]$Pair,
    [Parameter(ParameterSetName='Installed')][switch]$PassThru
)
$ErrorActionPreference = 'Stop'
$base = Join-Path $env:LOCALAPPDATA 'SafeKin'
if ($LocalFile) {
    if (Test-Path -LiteralPath "$base\tools\jdk-25.0.5.1+2\bin\java.exe") {
        $env:JAVA_HOME = "$base\tools\jdk-25.0.5.1+2"
    }
    if (Test-Path -LiteralPath "$base\tools\android-sdk\build-tools\37.0.0") {
        $env:ANDROID_HOME = "$base\tools\android-sdk"
    }
}
$tools = Join-Path $env:ANDROID_HOME 'build-tools\37.0.0'

function Assert-PrivatePath([string]$Path) {
    if ((Get-Item -Force -LiteralPath $Path).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw 'Unexpected link in the private verification path.'
    }
}
function Read-PrivateMetadata([string]$Path) {
    Assert-PrivatePath $Path
    if ((Get-Item -LiteralPath $Path).Length -gt 128) {throw 'Unexpected private build metadata.'}
    [IO.File]::ReadAllText($Path).Trim()
}
function Test-PrivateBinary([string]$File, [string]$Role, [string]$Pin) {
    $file = (Resolve-Path -LiteralPath $File).Path
    $certs = & "$env:JAVA_HOME\bin\java.exe" --enable-native-access=ALL-UNNAMED -jar "$tools\lib\apksigner.jar" verify --verbose --print-certs $file
    $digests = @($certs -match 'certificate SHA-256 digest:' -replace '^.*certificate SHA-256 digest: ', '')
    if ($LASTEXITCODE -ne 0 -or !($certs -match '^Verified using v3 scheme .*: true$') -or
        !($certs -contains 'Number of signers: 1') -or !$digests.Count -or ($digests -ne $Pin)) {
        throw 'APK signature or pinned private signer did not verify.'
    }
    & "$tools\zipalign.exe" -c -P 16 4 $file
    if ($LASTEXITCODE -ne 0) {throw 'APK alignment failed.'}
    $badge = & "$tools\aapt2.exe" dump badging $file
    if ($LASTEXITCODE -ne 0 -or !($badge -cmatch "^application-label:'SafeKin Private'$") -or
        !($badge -cmatch "^native-code: .*'arm64-v8a'")) {throw 'Wrong app label or missing ARM64 support.'}
    $option = switch ($Role) {
        'PairedPhone' {'--paired-phone'}
        'PairedWatch' {'--paired-watch'}
        'Standalone' {'--pilot'}
        default {throw 'Unknown private build role.'}
    }
    # Only a previously saved, pinned phone may use the earlier five-read manifest.
    $compatibility = @()
    if ($LocalFile -and $Role -ne 'PairedWatch') { $compatibility += '--allow-previous-phone' }
    & python.exe -B "$PSScriptRoot\..\tools\verify_android.py" $option $file @compatibility | Out-Host
    if ($LASTEXITCODE -ne 0) {throw 'Signed APK boundary checks failed.'}
    Write-Host "$Role signature, alignment, permissions, components, backup and packaged code checks passed."
}

if (!$LocalFile) {
    Test-PrivateBinary $Apk $Kind $ExpectedSigner
    return
}
Assert-PrivatePath $base
Assert-PrivatePath "$base\private-phone-signing"
$pin = Read-PrivateMetadata "$base\private-phone-signing\certificate.sha256"
if ($pin -cnotmatch '^[A-Fa-f0-9]{64}$') {throw 'Invalid private signer fingerprint.'}
if ($Pair) {
    Assert-PrivatePath "$base\private-pair"
    # Read one pointer for the entire pair, even during a concurrent rebuild.
    $build = Read-PrivateMetadata "$base\private-pair\current.txt"
    if ($build -cnotmatch '^[a-f0-9]{32}$') {throw 'Invalid private pair directory.'}
    $folder = Join-Path "$base\private-pair" $build
    $packages = [ordered]@{ PairedPhone='SafeKin-Private-Phone.apk'; PairedWatch='SafeKin-Private-Watch.apk' }
} else {
    $folder = Join-Path $base 'private-phone'
    $packages = [ordered]@{ Standalone='SafeKin-Private.apk' }
}
Assert-PrivatePath $folder
$files = [ordered]@{}
foreach ($role in $packages.Keys) {
    $filename = $packages[$role]
    $path = Join-Path $folder $filename
    Assert-PrivatePath $path
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash
    if ((Read-PrivateMetadata "$path.sha256") -cne "$hash  $filename") {
        throw 'Private APK checksum mismatch.'
    }
    Test-PrivateBinary $path $role $pin
    $files[$role] = $path
}
if ($Pair) {Write-Host "Verified private pair folder $folder"}
if ($PassThru) { [pscustomobject]$files }
