# Read only synthetic controls on dedicated SafeKin AVDs. Do not write UI trees to storage.
$ErrorActionPreference = 'Stop'
$sdk = Join-Path $env:LOCALAPPDATA 'SafeKin\tools\android-sdk'
if (!(Test-Path -LiteralPath $sdk)) { $sdk = $env:ANDROID_HOME }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

function Select-LabDevice([string]$Kind, [string]$App = 'dev.safekin.trial') {
    if ($Kind -notin @('phone', 'wear') -or $App -notin @('dev.safekin.trial','dev.safekin.testwriter','dev.safekin.local')) {
        throw 'Invalid test target.'
    }
    $script:serial = if ($Kind -eq 'phone') {'emulator-5562'} else {'emulator-5564'}
    $script:isWatch = $Kind -eq 'wear'
    $script:package = $App
    $expected = if ($isWatch) {'SafeKinWear6'} else {'SafeKinPhone'}
    $name = & $adb -s $serial emu avd name
    if ($LASTEXITCODE -or $name[0].Trim() -ne $expected) {throw "Expected $expected on $serial."}
    $script:component = if ($App -eq 'dev.safekin.testwriter') {"$App/.WriterActivity"} else {"$App/dev.safekin.$Kind.MainActivity"}
}

# The verification runner launches these separately with -read-only and rejects occupied ports.
function Select-CheckDevice([ValidateSet('phone','wear')][string]$Kind, [switch]$Private) {
    $script:isWatch = $Kind -eq 'wear'
    $script:serial = if ($isWatch) {'emulator-5574'} else {'emulator-5572'}
    $expected = if ($isWatch) {'SafeKinCheckWear'} else {'SafeKinCheckPhone'}
    $name = @(& $adb -s $serial emu avd name)
    if ($LASTEXITCODE -or !$name -or $name[0].Trim() -ne $expected -or
        (& $adb -s $serial shell getprop ro.kernel.qemu) -ne '1') {
        throw "Expected the isolated $expected AVD."
    }
    $script:package = if ($Private) {'dev.safekin.local.pilot'} else {'dev.safekin.trial'}
    $script:component = "$package/dev.safekin.$Kind.MainActivity"
}

function Read-LabControls([switch]$Launching) {
    $checkWear = $Launching -and $serial -eq 'emulator-5574' -and $isWatch
    # A new verification phone must materialize all 35 fictional days on the first launch.
    $limit = if ($Launching -and $serial -eq 'emulator-5572') {18} elseif ($checkWear) {15} else {5}
    $retryAt = 1
    for ($attempt = 0; $attempt -lt $limit; $attempt++) {
        Start-Sleep -Milliseconds 420
        $raw = (& $adb -s $serial shell -tt uiautomator dump /dev/tty) -join ''
        $xmlText = [regex]::Match($raw,'<hierarchy.*</hierarchy>').Value
        if (!$xmlText) {continue}
        $doc = [xml]$xmlText
        $script:screen = @($doc.SelectNodes("//node[@package='$package' and @text!='']"))
        if ($screen.Count -gt 0 -and !($screen | Where-Object {$_.text -match '^Opening|^Working'})) {return}
        # On a cold boot the Wear face can take focus after Android reports a successful start.
        # Relaunch only our verified test activity. Never tap a system window.
        if ($checkWear -and $attempt -ge $retryAt -and $screen.Count -eq 0 -and
            $doc.SelectSingleNode("//node[@package='com.google.android.wearable.sysui']")) {
            Write-Host 'The Wear face appeared during startup. Refocusing the isolated test app.'
            $retryAt = $attempt + 4
            & $adb -s $serial shell input keyevent KEYCODE_WAKEUP
            & $adb -s $serial shell am start -S -W -n $component | Out-Null
            if ($LASTEXITCODE) {throw 'Could not bring the verification app to the foreground.'}
        }
    }
    if ($checkWear) {
        $running = [bool](& $adb -s $serial shell pidof $package)
        $unlocked = (& $adb -s $serial shell am get-started-user-state 0) -eq 'RUNNING_UNLOCKED'
        $focused = [bool](& $adb -s $serial shell dumpsys window displays |
            Select-String 'mCurrentFocus=.*dev\.safekin\.')
        Write-Host "Isolated Wear launch. Running $running, unlocked $unlocked, focused $focused."
    }
    throw "No ready SafeKin controls on $serial. Check the AVD and its lock screen."
}

function Start-LabActivity {
    & $adb -s $serial shell input keyevent KEYCODE_WAKEUP
    & $adb -s $serial shell am start -S -W -n $component | Out-Null
    if ($LASTEXITCODE) {throw "Could not open $package."}
    Read-LabControls -Launching
}

function Get-LabElement([string]$Label) {
    return $screen | Where-Object {$_.GetAttribute('text') -like $Label} | Select-Object -First 1
}

function Find-LabElement([string]$Label, [int]$Scrolls = 0) {
    for ($i = 0; $i -le $Scrolls; $i++) {
        $item = Get-LabElement $Label
        if ($item) {return $item}
        if ($i -ge $Scrolls) {break}
        if ($isWatch) { & $adb -s $serial shell input swipe 240 349 240 160 390 }
        else { & $adb -s $serial shell input swipe 525 1680 525 700 495 }
        Read-LabControls
    }
    throw "Expected '$Label' in $package on $serial."
}

function Press-LabButton([string]$Label, [int]$Scrolls = 0) {
    $item = Find-LabElement $Label $Scrolls
    if ($item.GetAttribute('bounds') -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') {throw 'Missing bounds.'}
    $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
    $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
    & $adb -s $serial shell input tap $x $y
    if ($LASTEXITCODE) {throw "Tap failed on $serial."}
    Read-LabControls
}

function Assert-LabLabel([string]$Label, [int]$Scrolls = 0) {
    Find-LabElement $Label $Scrolls | Out-Null
}

function Wait-LabLabel([string]$Label) {
    for ($attempt=1; $attempt -le 5; $attempt++) {
        if (Get-LabElement $Label) {return}
        Read-LabControls
    }
    throw "Timed out waiting for $Label."
}
