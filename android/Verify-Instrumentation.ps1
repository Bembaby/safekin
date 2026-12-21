# Run tests against two isolated emulators. No connected-device discovery, wipe or permission grant.
param([switch]$SkipBuild,[ValidateSet('All','Publisher','Wear','Imports','Journal','Phone','Local','Private','Pair','PairSmoke','Delivery')][string]$Scope = 'All')
$ErrorActionPreference = 'Stop'
$base = Join-Path $env:LOCALAPPDATA 'SafeKin'
$run = Join-Path $base 'run'
[void](New-Item -Path $run -ItemType Directory -Force)
if (Test-Path -LiteralPath "$base\tools\jdk-25.0.5.1+2\bin\java.exe") {
    $env:JAVA_HOME = "$base\tools\jdk-25.0.5.1+2"
}
if (Test-Path -LiteralPath "$base\tools\android-sdk") { $env:ANDROID_HOME = "$base\tools\android-sdk" }
$env:ANDROID_AVD_HOME = Join-Path $base 'avd'
& "$PSScriptRoot\Prepare-Emulators.ps1" -Checks
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
if ($Scope -eq 'Private') {
    & "$PSScriptRoot\Verify-PrivateApk.ps1" -LocalFile
} elseif ($Scope -eq 'PairSmoke') {
    $pair = & "$PSScriptRoot\Verify-PrivateApk.ps1" -LocalFile -Pair -PassThru
    $upgrade = Test-Path -LiteralPath "$base\private-phone\SafeKin-Private.apk" -PathType Leaf
    if ($upgrade) { & "$PSScriptRoot\Verify-PrivateApk.ps1" -LocalFile }
} elseif (!$SkipBuild) {
    & "$PSScriptRoot\gradlew.bat" -p $PSScriptRoot --console=plain :phone:assembleLabDebug :phone:assembleDeviceDebug :phone:assemblePairedDebug :wear:assembleDebug :phone:assembleLabDebugAndroidTest :phone:assembleDeviceDebugAndroidTest :phone:assemblePairedDebugAndroidTest :wear:assembleDebugAndroidTest :core:database:assembleDebugAndroidTest :core:data:assembleDebugAndroidTest :core:security:assembleDebugAndroidTest :core:link:assembleDebugAndroidTest :publisher:assembleDebug :publisher:assembleDebugAndroidTest :publisher:assembleHealth
    if ($LASTEXITCODE) {throw 'Instrumentation build failed.'}
    # The sender tests cover one build type per invocation.
    & "$PSScriptRoot\gradlew.bat" -p $PSScriptRoot --console=plain '-Psafekin.senderTests=health' :publisher:assembleHealthAndroidTest
    if ($LASTEXITCODE) {throw 'Instrumentation build failed.'}
}
& $adb start-server
if ($LASTEXITCODE) {throw 'Could not start adb.'}

function Install-CheckArtifact([string]$Apk) {
    $file = Join-Path $PSScriptRoot $Apk
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) {throw "Build the missing $Apk first."}
    $result = & $adb -s $serial install -t -r $file
    if ($LASTEXITCODE -or 'Success' -notin $result) {throw "Could not install $Apk on $name."}
}

function Test-PrivateInstall {
    # An explicit local check only. CI never needs access to a personal signing identity.
    $package = 'dev.safekin.local.pilot'
    if ($name -ne 'SafeKinCheckPhone' -or $serial -ne 'emulator-5572' -or
        @(& $adb -s $serial emu avd name)[0].Trim() -ne $name -or
        (& $adb -s $serial shell getprop ro.kernel.qemu).Trim() -ne '1') {
        throw 'The private installation check requires the isolated phone.'
    }
    $file = Join-Path $base 'private-phone\SafeKin-Private.apk'
    $result = & $adb -s $serial install $file
    if ($LASTEXITCODE -or 'Success' -notin $result) {throw 'Fresh private installation failed.'}
    $path = & $adb -s $serial shell pm path $package
    if ($LASTEXITCODE -or $path -notmatch '^package:(/data/app/[a-zA-Z0-9.~/_+=-]+/base\.apk)$') {
        throw 'Unexpected package path.'
    }
    $installed = & $adb -s $serial shell sha256sum $Matches[1]
    if ($LASTEXITCODE -or ($installed -split ' ')[0] -ne (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash) {
        throw 'The installed APK does not match the verified file.'
    }
    $start = & $adb -s $serial shell am start -W -n "$package/dev.safekin.phone.MainActivity"
    if ($LASTEXITCODE -or 'Status: ok' -notin $start) {throw 'The private build did not open.'}
    for ($attempt = 0; $attempt -lt 6; $attempt++) {
        $screen = (& $adb -s $serial shell -tt uiautomator dump /dev/tty) -join ''
        $tree = [regex]::Match($screen, '<hierarchy.*</hierarchy>').Value
        if ($tree -and ([xml]$tree).SelectSingleNode("//node[@package='$package' and @text='Start without permissions' and @enabled='true']")) {break}
    }
    if ($attempt -eq 6) {throw 'The permission-free start action was not available.'}
    & "$PSScriptRoot\Test-PrivatePolicy.ps1" -Variant Standalone
    Write-Host "$name private APK digest, first launch and five ungranted Health Connect permissions passed."
}

function Test-SafeKinPackage([string]$App, [int]$Minimum) {
    $class = "$App.test/androidx.test.runner.AndroidJUnitRunner"
    $result = & $adb -s $serial shell am instrument -w -r $class
    $status = $LASTEXITCODE
    $summary = $result -join [Environment]::NewLine
    $total = [regex]::Match($summary, 'OK \((\d+) tests?\)')
    if ($status -or !$total.Success -or [int]$total.Groups[1].Value -lt $Minimum -or
        $summary -match 'INSTRUMENTATION_(?:FAILED|ABORTED)|INSTRUMENTATION_STATUS_CODE: -[1-4]|FAILURES!!!' -or
        $summary -notmatch 'INSTRUMENTATION_CODE: -1') {
        $result | Where-Object { $_ -match '^INSTRUMENTATION_STATUS: stack=' } | Select-Object -First 3 | ForEach-Object {
            Write-Host $_.Substring(0, [Math]::Min(220, $_.Length))
        }
        $result | Where-Object { $_ -match '^INSTRUMENTATION_STATUS: (class|test)=|^Tests run:|^INSTRUMENTATION_(FAILED|CODE)|^\s*at dev\.safekin\.' } | Select-Object -Last 32 | ForEach-Object {Write-Host $_}
        throw "Missing, skipped or failed instrumentation on $name for $App."
    }
    Write-Host "$name $App $($total.Value)"
}

function Stop-CheckInstance([System.Diagnostics.Process]$Instance) {
    if ($Instance.HasExited) {return}
    # The emulator console is independent of a guest adb connection that may still be offline.
    $owner = @(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue |
        Select-Object -ExpandProperty OwningProcess -Unique)
    if ($owner.Count -ne 1) {throw "Could not verify the console owner of $name."}
    $guest = Get-CimInstance Win32_Process -Filter "ProcessId=$($owner[0])"
    if (!$guest -or ($guest.ParentProcessId -ne $Instance.Id -and $guest.ProcessId -ne $Instance.Id) -or
        @(& $adb -s $serial emu avd name)[0].Trim() -ne $name) {
        throw "Unexpected emulator on $serial. No stop was sent."
    }
    & $adb -s $serial emu kill | Out-Null
    if ($LASTEXITCODE -or !$Instance.WaitForExit(30000)) {throw "Could not close $name."}
}

function Test-CheckBoot {
    # ADB can switch to offline between the devices listing and the property read.
    # Treat a failed probe as unready, without relaxing errors for later installs.
    $ErrorActionPreference = 'Continue'
    $ready = @(& $adb -s $serial shell getprop sys.boot_completed 2>$null)
    return ($LASTEXITCODE -eq 0 -and $ready.Count -eq 1 -and $ready[0] -ceq '1')
}

function Start-CheckInstance {
    for ($attempt = 1; $attempt -le 2; $attempt++) {
        Write-Host "Starting $name for instrumentation (attempt $attempt)."
        $instance = Start-Process -FilePath "$env:ANDROID_HOME\emulator\emulator.exe" -ArgumentList $flags -WindowStyle Hidden -PassThru -RedirectStandardOutput "$run\$name.out" -RedirectStandardError "$run\$name.err"
        $verified = $false
        try {
            for ($i = 0; $i -lt 150; $i++) {
                if ($instance.HasExited) {throw "AVD launch failed. Inspect $run\$name.err."}
                $device = & $adb devices | Select-String "^$serial\s"
                if ($device -match '\sdevice$' -and (Test-CheckBoot)) {
                    if (@(& $adb -s $serial emu avd name)[0].Trim() -ne $name) {
                        throw "Unexpected emulator on $serial."
                    }
                    $verified = $true
                    return $instance
                }
                if ($attempt -eq 1 -and $i -ge 52 -and $device -match '\soffline$' -and
                    (Select-String -LiteralPath "$run\$name.out" -SimpleMatch 'Boot completed in' -Quiet)) {
                    Write-Host "The guest booted but adb stayed offline. Restarting only $name."
                    break
                }
                Start-Sleep -Seconds 2
            }
        } finally {
            if (!$verified) {Stop-CheckInstance $instance}
        }
    }
    throw "Could not verify $name on $serial."
}

function Invoke-DisposableWatch {
    # Signed installs need a fresh disk. Only delivery reuses it for a second boot.
    if ($Scope -notin @('PairSmoke','Delivery')) {throw 'Unexpected disposable watch scope.'}
    $id = [Guid]::NewGuid().ToString('N')
    $previous = $env:ANDROID_AVD_HOME
    $temporary = Join-Path $run "wear-$id"
    foreach ($dir in @($base,$run)) {
        if ((Get-Item -Force -LiteralPath $dir).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
            throw 'Unexpected link in the verification directory.'
        }
    }
    & "$PSScriptRoot\Prepare-Emulators.ps1" -Checks -WearRun $id
    try {
        $env:ANDROID_AVD_HOME = $temporary
        if ($Scope -eq 'PairSmoke') {
            Invoke-CheckEmulator $true 'Install'
        } else {
            Invoke-CheckEmulator $true 'Queue'
            Invoke-CheckEmulator $true 'Deliver'
        }
    } finally {
        $env:ANDROID_AVD_HOME = $previous
        $path = (Resolve-Path -LiteralPath $temporary).Path
        $parent = (Resolve-Path -LiteralPath $run).Path
        if ($path -ne (Join-Path $parent "wear-$id") -or
            (Get-Item -LiteralPath $path -Force).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint) -or
            (Get-ChildItem -LiteralPath $path -Force -Recurse -Attributes ReparsePoint) -or
            (Get-NetTCPConnection -State Listen -LocalPort 5574 -ErrorAction SilentlyContinue)) {
            throw 'Temporary Wear disk could not be safely removed.'
        }
        Remove-Item -LiteralPath $path -Recurse -Force
    }
}

function Invoke-CheckEmulator([bool]$Watch, [string]$Stage = '') {
    $name, $port = if ($Watch) {'SafeKinCheckWear', 5574} else {'SafeKinCheckPhone', 5572}
    $serial = "emulator-$port"
    if ((Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) -or
        (& $adb devices | Select-String "^$serial\s")) {
        throw "The test port $port is occupied. An existing device will not be used."
    }
    $flags = @('-avd', $name, '-port', $port, '-no-audio', '-no-snapshot', '-no-boot-anim',
        '-gpu', 'software', '-no-metrics', '-no-window')
    if ($Watch -and $Scope -in @('PairSmoke','Delivery')) {
        if (($Scope -eq 'PairSmoke' -and $Stage -ne 'Install') -or
            ($Scope -eq 'Delivery' -and $Stage -notin @('Queue','Deliver')) -or !$temporary -or
            $env:ANDROID_AVD_HOME -ne $temporary -or $temporary -ne (Join-Path $run "wear-$id")) {
            throw 'Cold boots require an isolated Wear directory.'
        }
    } else {$flags += '-read-only'}
    $process = Start-CheckInstance
    try {
        if ($Watch) {
            # The charging screen can cover the resumed activity after a Wear cold boot.
            # Simulate taking this verification watch off the charger. No host power changes.
            $power = @(& $adb -s $serial emu power ac off)
            if ($LASTEXITCODE -or 'OK' -notin $power) {throw 'Cannot set the test watch power state.'}
        }
        & $adb -s $serial shell svc power stayon true
        & $adb -s $serial shell input keyevent KEYCODE_WAKEUP
        & $adb -s $serial shell wm dismiss-keyguard
        if ($Scope -eq 'PairSmoke') {
            if ($Watch) {
                & "$PSScriptRoot\Test-PrivatePair.ps1" -Role wear -Apk $pair.PairedWatch
            } else {
                if ($upgrade) {Test-PrivateInstall}
                & "$PSScriptRoot\Test-PrivatePair.ps1" -Role phone -Apk $pair.PairedPhone -Upgrade:$upgrade
            }
        } elseif ($Scope -eq 'Delivery') {
            if ($Watch) {
                if ($Stage -eq 'Queue') {Install-CheckArtifact 'wear\build\outputs\apk\debug\wear-debug.apk'}
                & "$PSScriptRoot\Test-CheckDelivery.ps1" -Stage $Stage
            } else {
                Install-CheckArtifact 'phone\build\outputs\apk\lab\debug\phone-lab-debug.apk'
                Invoke-DisposableWatch
            }
        } elseif ($Watch) {
            Install-CheckArtifact 'wear\build\outputs\apk\debug\wear-debug.apk'
            Install-CheckArtifact 'wear\build\outputs\apk\androidTest\debug\wear-debug-androidTest.apk'
            Test-SafeKinPackage 'dev.safekin.trial' 10
        } elseif ($Scope -eq 'Private') {
            Test-PrivateInstall
        } else {
            if ($Scope -in @('All','Imports')) {
                Install-CheckArtifact 'core\data\build\outputs\apk\androidTest\debug\data-debug-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.data' 13
            }
            if ($Scope -in @('All','Journal')) {
                Install-CheckArtifact 'core\database\build\outputs\apk\androidTest\debug\database-debug-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.database' 9
                Install-CheckArtifact 'core\link\build\outputs\apk\androidTest\debug\link-debug-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.link' 2
            }
            if ($Scope -in @('All','Journal','Phone')) {
                Install-CheckArtifact 'core\security\build\outputs\apk\androidTest\debug\security-debug-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.security' 3
                Install-CheckArtifact 'phone\build\outputs\apk\lab\debug\phone-lab-debug.apk'
                Install-CheckArtifact 'phone\build\outputs\apk\androidTest\lab\debug\phone-lab-debug-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.trial' 8
            }
            if ($Scope -in @('All','Phone','Local')) {
                Install-CheckArtifact 'phone\build\outputs\apk\device\debug\phone-device-debug.apk'
                Install-CheckArtifact 'phone\build\outputs\apk\androidTest\device\debug\phone-device-debug-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.local' 1
            }
            if ($Scope -in @('All','Phone','Pair')) {
                Install-CheckArtifact 'phone\build\outputs\apk\paired\debug\phone-paired-debug.apk'
                Install-CheckArtifact 'phone\build\outputs\apk\androidTest\paired\debug\phone-paired-debug-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.local.paircheck' 4
            }
            if ($Scope -in @('All','Publisher')) {
                Install-CheckArtifact 'publisher\build\outputs\apk\debug\publisher-debug.apk'
                Install-CheckArtifact 'publisher\build\outputs\apk\androidTest\debug\publisher-debug-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.publisher' 10
                Install-CheckArtifact 'publisher\build\outputs\apk\health\publisher-health.apk'
                Install-CheckArtifact 'publisher\build\outputs\apk\androidTest\health\publisher-health-androidTest.apk'
                Test-SafeKinPackage 'dev.safekin.publisher.health' 16
            }
        }
    } finally {
        Stop-CheckInstance $process
    }
}
if ($Scope -ne 'Wear') {Invoke-CheckEmulator $false}
if ($Scope -eq 'PairSmoke') {Invoke-DisposableWatch}
if ($Scope -in @('All','Wear','Pair')) {Invoke-CheckEmulator $true}
