# Use only the dedicated SafeKin AVD directory. Existing devices and SDK licenses stay untouched.
param([switch]$Checks,[switch]$PhoneOnly,[ValidatePattern('^[a-f0-9]{32}$')][string]$WearRun)
$ErrorActionPreference = 'Stop'
$base = Join-Path $env:LOCALAPPDATA 'SafeKin'
$homeDir = Join-Path $base 'avd'
if ($WearRun) {
    if (!$Checks -or $PhoneOnly) {throw 'A temporary watch is only for isolated verification.'}
    $homeDir = Join-Path $base "run\wear-$WearRun"
    if (Test-Path -LiteralPath $homeDir) {throw 'The temporary Wear directory already exists.'}
}
$sdk = Join-Path $base 'tools\android-sdk'
if (!(Test-Path -LiteralPath $sdk)) { $sdk = $env:ANDROID_HOME }
if (!$sdk -or !(Test-Path -LiteralPath "$sdk\emulator\emulator.exe") -or
    !(Test-Path -LiteralPath "$sdk\platform-tools\adb.exe")) {
    throw 'Install Android Emulator and Platform Tools and set ANDROID_HOME. See TESTING.md.'
}
[void](New-Item -Path $homeDir -ItemType Directory -Force)
function New-SafeKinProfile([bool]$Watch) {
    $name = if ($Checks) {
        if ($Watch) { 'SafeKinCheckWear' } else { 'SafeKinCheckPhone' }
    } elseif ($Watch) { 'SafeKinWear6' } else { 'SafeKinPhone' }
    $image = if ($Watch) { 'android-wear-signed' } else { 'google_apis' }
    $tag = if ($Watch) { 'android-wear' } else { $image }
    $path = "system-images\android-36\$image\x86_64\"
    if (!(Test-Path -LiteralPath "$sdk\$path\system.img")) {
        throw "Install system-images;android-36;$image;x86_64 in Android SDK Manager. See TESTING.md."
    }
    $index = Join-Path $homeDir "$name.ini"
    $folder = Join-Path $homeDir "$name.avd"
    $config = Join-Path $folder 'config.ini'
    if ((Test-Path -LiteralPath $index) -or (Test-Path -LiteralPath $folder)) {
        if (!(Test-Path -LiteralPath $index -PathType Leaf) -or !(Test-Path -LiteralPath $config -PathType Leaf) -or
            (Get-Content -LiteralPath $index) -notcontains "path=$folder" -or
            (Get-Item -LiteralPath $folder).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
            throw "Unexpected or incomplete $name profile. No changes were made to it."
        }
        return
    }

    $width, $height, $dpi, $round = if ($Watch) {480, 480, 320, 'yes'} else {1080, 2220, 420, 'no'}
    $settings = @(
        "AvdId = $name", "avd.ini.displayname = $name", 'abi.type = x86_64', 'hw.cpu.arch = x86_64',
        'hw.cpu.ncore = 2', 'hw.keyboard = yes', 'hw.ramSize = 2048',
        "hw.lcd.height = $height", "hw.lcd.width = $width", "hw.lcd.density = $dpi",
        "hw.lcd.circular = $round", 'hw.gpu.enabled = yes', 'hw.gpu.mode = software',
        'hw.camera.back = none', 'hw.camera.front = none', 'hw.audioInput = no',
        'hw.audioOutput = no', 'hw.sdCard = no', 'disk.dataPartition.size = 6442450944',
        "image.sysdir.1 = $path", "tag.id = $tag", "tag.display = $tag",
        'skin.dynamic = yes', 'showDeviceFrame = no', 'runtime.network.speed = full',
        'runtime.network.latency = none'
    )
    if ($Watch) { $settings += 'hw.sensors.wrist_tilt = yes' }
    [void](New-Item -Path $folder -ItemType Directory)
    $utf8 = [System.Text.UTF8Encoding]::new($false)
    [IO.File]::WriteAllLines($config, [string[]]$settings, $utf8)
    [IO.File]::WriteAllLines($index, [string[]]@('avd.ini.encoding=UTF-8', "path=$folder", 'target=android-36'), $utf8)
    Write-Host "Created the dedicated $name profile."
}
if (!$WearRun) {New-SafeKinProfile $false}
if (!$PhoneOnly) { New-SafeKinProfile $true }
