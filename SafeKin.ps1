param([switch]$Stop,[switch]$Build,[switch]$Android,[switch]$Headless,[switch]$HealthConnect,[switch]$Publisher,[switch]$ResetPublisher,[switch]$HealthSender)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
. "$PSScriptRoot\infra\local\LabRuntime.ps1"
$base = Join-Path $env:LOCALAPPDATA 'SafeKin'
$state = Join-Path $base 'run'
New-Item -Path $state -ItemType Directory -Force | Out-Null
if (Test-Path -LiteralPath "$base\tools\jdk-25.0.5.1+2\bin\java.exe") {
    $env:JAVA_HOME = "$base\tools\jdk-25.0.5.1+2"
}
if (Test-Path -LiteralPath "$base\tools\android-sdk") {
    $env:ANDROID_HOME = "$base\tools\android-sdk"
}
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"

function Test-LabServer([string]$Name) {
    $server = Get-SafeKinProcess $Name
    if (!$server) {return $false}
    $procId = $server.ProcessId
    if ($Stop -or $Build) {
        if ($Name -eq 'backend') {
            $java = Get-Process -Id $procId
            $signal = Join-Path $state "stop-$procId"
            Set-Content -LiteralPath $signal -Value 'stop' -Encoding ascii
            if (!$java.WaitForExit(45000)) {throw "Waiting for Spring shutdown timed out. Check $state\backend.log."}
            Remove-Item -LiteralPath $signal
        } else {
            $node = Get-Process -Id $procId
            if ([Math]::Abs(($node.StartTime - $server.CreationDate).TotalMilliseconds) -gt 1) {throw 'The web process changed during shutdown.'}
            Stop-Process -InputObject $node
            if (!$node.WaitForExit(15000)) {throw 'The web server did not stop.'}
        }

        Remove-Item -LiteralPath "$state\$Name.pid"
        return $false
    }
    Assert-SafeKinListener $Name
    return $true
}
function Start-LabServer([string]$Name,[string]$Exe,[string]$Arguments,[int]$Port) {
    if (Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue) {
        throw "Port $Port is in use. No existing process was changed."
    }
    $p = Start-Process -FilePath $Exe -ArgumentList $Arguments -WindowStyle Hidden -PassThru -RedirectStandardOutput "$state\$Name.log" -RedirectStandardError "$state\$Name-err.log"
    Set-Content -LiteralPath "$state\$Name.pid" -Value $p.Id -Encoding ascii
}
function Wait-LabServer([string]$Uri) {
    for ($i=0; $i -lt 60; $i++) {
        try {
            if ((Invoke-WebRequest -Uri $Uri -UseBasicParsing -MaximumRedirection 0 -TimeoutSec 2).StatusCode -eq 200) {return}
        } catch {Start-Sleep -Seconds 1}
    }
    throw "Startup failed for $Uri. Check the local logs in $state."
}
if ($Android -or $HealthConnect -or $Publisher) {
    $env:ANDROID_AVD_HOME = "$base\avd"
    & "$PSScriptRoot\android\Prepare-Emulators.ps1" -PhoneOnly:($HealthConnect -or $Publisher)
    $variant = if ($HealthConnect) {'device'} else {'lab'}
    $package = if ($HealthConnect) {'dev.safekin.local'} else {'dev.safekin.trial'}
    $phoneApk = "android\phone\build\outputs\apk\$variant\debug\phone-$variant-debug.apk"
    $wearApk = 'android\wear\build\outputs\apk\debug\wear-debug.apk'
    $writerApk = 'android\test-writer\build\outputs\apk\debug\test-writer-debug.apk'
    $modules = @('phone')
    $tasks = @(':phone:assembleDeviceDebug', ':test-writer:assembleDebug')
    $additional = $writerApk
    # Two emulator senders exist. The Health Connect one reads that emulator's synthetic records.
    $sender = if ($HealthSender) {'dev.safekin.publisher.health'} else {'dev.safekin.publisher'}
    $otherSender = if ($HealthSender) {'dev.safekin.publisher'} else {'dev.safekin.publisher.health'}
    if ($HealthSender -and !$Publisher) {throw 'Use -HealthSender together with -Publisher.'}
    if ($Publisher) {
        $package=$sender
        $phoneApk='android\publisher\build\outputs\apk\debug\publisher-debug.apk'
        $additional=$phoneApk
        $tasks=@(':publisher:assembleDebug')
        if ($HealthSender) {
            $phoneApk='android\publisher\build\outputs\apk\health\publisher-health.apk'
            $additional=$writerApk
            $tasks=@(':publisher:assembleHealth', ':test-writer:assembleDebug')
        }
    } elseif (!$HealthConnect) {
        $modules += 'wear'
        $tasks = @(':phone:assembleLabDebug', ':wear:assembleDebug')
        $additional = $wearApk
    }
    if ($Build -or !(Test-Path -LiteralPath $phoneApk) -or !(Test-Path -LiteralPath $additional)) {
        & .\android\gradlew.bat -p android @tasks
        if ($LASTEXITCODE) {throw 'Android build failed.'}
    }
    adb.exe start-server
    foreach ($module in $modules) {
        $port,$name = if ($module -eq 'phone') {5562,'SafeKinPhone'} else {5564,'SafeKinWear6'}
        $serial = "emulator-$port"
        if (!(Test-Path -LiteralPath "$env:ANDROID_AVD_HOME\$name.ini")) {throw "Missing local virtual device $name. See TESTING.md."}
        if (!(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue)) {
            $flags = @('-avd',$name,'-port',$port,'-no-audio','-no-snapshot','-no-boot-anim','-gpu','software','-no-metrics')
            if ($Headless) {$flags += '-no-window'}
            $style = if ($Headless) {'Hidden'} else {'Normal'}
            Start-Process -FilePath "$env:ANDROID_HOME\emulator\emulator.exe" -ArgumentList $flags -WindowStyle $style -RedirectStandardOutput "$state\$name.out" -RedirectStandardError "$state\$name.err"
        }
        Write-Host "Waiting for $name"
        for ($i=0; $i -lt 150; $i++) {
            if ((adb.exe devices | Select-String "^$serial\s+device$") -and ((adb.exe -s $serial shell getprop sys.boot_completed) -eq '1')) {break}
            Start-Sleep -Seconds 2
        }
        if ($i -ge 150 -or ((adb.exe -s $serial emu avd name)[0].Trim() -ne $name)) {throw "Could not verify $name."}
        # Keep the two dedicated emulators out of the charging overlay during a walkthrough.
        adb.exe -s $serial shell svc power stayon true
        adb.exe -s $serial shell input keyevent KEYCODE_WAKEUP
        if (($HealthConnect -and !$Publisher) -or $HealthSender) {
            adb.exe -s $serial install -t -r $writerApk
            if ($LASTEXITCODE) {throw 'Could not install the dedicated synthetic writer.'}
        }
        $apk = if ($module -eq 'phone') {$phoneApk} else {$wearApk}
        # Updating a running APK ends its in-memory invitation. Bring an active sender
        # to the front without reinstalling it when the launcher is opened twice.
        $resume = $Publisher -and !$ResetPublisher -and !$Build -and
            (adb.exe -s $serial shell pidof $sender) -match '^\d+$'
        if ($Publisher -and (adb.exe -s $serial shell pm list packages $otherSender) -contains "package:$otherSender") {
            # Both senders answer the same sign-in return address. Keep one installed.
            if (!$ResetPublisher) {throw 'Another SafeKin sender is installed on SafeKinPhone. Use the reset launcher for the sender you want.'}
            if ($serial -ne 'emulator-5562' -or (adb.exe -s $serial emu avd name)[0].Trim() -ne 'SafeKinPhone') {
                throw 'A sender reset is restricted to SafeKinPhone.'
            }
            $result = adb.exe -s $serial uninstall $otherSender
            if ($LASTEXITCODE -or 'Success' -notin $result) {throw 'Could not remove the other sender.'}
        }
        if (!$resume) {
            adb.exe -s $serial install -t -r $apk
            if ($LASTEXITCODE) {throw "Could not install $module."}
        }
        if ($Publisher) {
            if ($ResetPublisher) {
                # A fresh realm cannot honor a pending withdrawal from an earlier trial.
                if ($serial -ne 'emulator-5562' -or (adb.exe -s $serial emu avd name)[0].Trim() -ne 'SafeKinPhone') {
                    throw 'A sender reset is restricted to SafeKinPhone.'
                }
                $result = adb.exe -s $serial shell pm clear $sender
                if ($LASTEXITCODE -or 'Success' -notin $result) {throw 'Could not reset the sender.'}
            }
            & "$PSScriptRoot\android\Connect-Family.ps1"
            adb.exe -s $serial shell am start -W -n "$sender/dev.safekin.publisher.MainActivity"
        } else {
            adb.exe -s $serial shell am start -W -n "$package/dev.safekin.$module.MainActivity"
        }
        if ($LASTEXITCODE) {throw "Could not open $module."}
    }
    if (!$HealthConnect -and !$Publisher) {
        & "$PSScriptRoot\android\Connect-Lab.ps1"
    }
    return
}

$backend = Test-LabServer 'backend'
$web = Test-LabServer 'web'
if ($Stop) {
    if ((Test-Path -LiteralPath "$state\family.pid") -or (Test-Path -LiteralPath "$state\identity.pid")) {
        & "$PSScriptRoot\infra\local\Family.ps1" -Stop
    }
    if (Test-Path -LiteralPath "$state\publisher-cable") {
        & "$PSScriptRoot\android\Connect-Family.ps1" -Disconnect
    }
    Write-Host 'SafeKin lab services stopped.'
    return
}
if ($Build -or !(Test-Path 'backend\build\libs\safekin-local.jar')) {
    & .\backend\gradlew.bat -p backend :test :integrationTest :bootJar
    if ($LASTEXITCODE) {throw 'Backend build failed.'}
}
if (!$backend) {
    $env:SAFEKIN_LAB_CONTROL = $state
    try {
        Start-LabServer 'backend' "$env:JAVA_HOME\bin\java.exe" ('-jar "' + $PSScriptRoot + '\backend\build\libs\safekin-local.jar"') 18765
    } finally { $env:SAFEKIN_LAB_CONTROL = $null }
}
Wait-LabServer 'http://127.0.0.1:18765/lab/v1/session'
Assert-SafeKinListener 'backend'
Push-Location web
try {
    if ($Build -or !(Test-Path 'node_modules\vite\bin\vite.js')) {
        npm.cmd ci --ignore-scripts --no-audit --no-fund
        if ($LASTEXITCODE) {throw 'Installing web dependencies failed.'}
    }
    if ($Build -or !(Test-Path 'dist\index.html') -or !(Test-Path 'dist\family.html')) {
        npm.cmd run build
        if ($LASTEXITCODE) {throw 'Web build failed.'}
    }
    if (!$web) {
        $argsWeb = '"' + $PSScriptRoot + '\web\node_modules\vite\bin\vite.js" preview --host 127.0.0.1 --port 4173 --strictPort'
        Start-LabServer 'web' (Get-Command node.exe).Source $argsWeb 4173
    }
} finally {Pop-Location}
Wait-LabServer 'http://127.0.0.1:4173/'
Assert-SafeKinListener 'web'
Wait-LabServer 'http://127.0.0.1:4173/lab/v1/session'
Write-Host 'SafeKin is ready at http://127.0.0.1:4173/'
