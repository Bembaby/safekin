# Local process records are hints. Validate the program and its specific arguments before use.
function Get-SafeKinPorts([string]$Service) {
    switch ($Service) {
        'backend' {18765}
        'web' {4173}
        'family' {18766; 18767}
        'identity' {18880}
        default {throw 'Unknown local service.'}
    }
}

function Test-SafeKinProcess([string]$Service, $Process) {
    if (!$Process -or !$Process.CommandLine) {return $false}
    $root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
    $line = $Process.CommandLine.TrimEnd()
    switch ($Service) {
        'backend' {$suffix = ' -jar "' + $root + '\backend\build\libs\safekin-local.jar"'}
        'family' {$suffix = ' -jar "' + $root + '\backend\trial\build\libs\safekin-family.jar"'}
        'web' {
            $suffix = ' "' + $root + '\web\node_modules\vite\bin\vite.js" preview --host 127.0.0.1 --port 4173 --strictPort'
            return $Process.Name -eq 'node.exe' -and $line.EndsWith($suffix, [StringComparison]::OrdinalIgnoreCase)
        }
        'identity' {
            $installation = "$env:LOCALAPPDATA\SafeKin\tools\keycloak-26.8.2\"
            return $Process.Name -eq 'java.exe' -and
                $line.IndexOf($installation, [StringComparison]::OrdinalIgnoreCase) -ge 0 -and
                $line.Contains('io.quarkus.bootstrap.runner.QuarkusEntryPoint') -and
                $line.Contains('start-dev') -and $line.Contains('18880')
        }
        default {return $false}
    }
    return $Process.Name -eq 'java.exe' -and $line.EndsWith($suffix, [StringComparison]::OrdinalIgnoreCase)
}

function Get-SafeKinProcess([string]$Service) {
    $file = Join-Path $env:LOCALAPPDATA "SafeKin\run\$Service.pid"
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) {return}
    $record = (Get-Content -LiteralPath $file -Raw)
    if ($record -notmatch '^\s*[1-9][0-9]{0,9}\s*$') {throw "Invalid $Service process file. Check the SafeKin run folder."}
    $id = [uint32]$record.Trim()
    $worker = Get-CimInstance Win32_Process -Filter "ProcessId=$id"
    if (Test-SafeKinProcess $Service $worker) {return $worker}
}

function Test-SafeKinBindings([string]$Service, [uint32]$Owner, [array]$Bindings) {
    $expected = @(Get-SafeKinPorts $Service)
    if (!$Owner -or $Bindings.Count -ne $expected.Count) {return $false}
    foreach ($port in $expected) {
        $found = @($Bindings | Where-Object {$_.LocalPort -eq $port})
        if ($found.Count -ne 1 -or $found[0].LocalAddress -ne '127.0.0.1' -or
            $found[0].OwningProcess -ne $Owner) {return $false}
    }
    return $true
}

function Assert-SafeKinListener([string]$Service) {
    $ports = @(Get-SafeKinPorts $Service)
    $worker = Get-SafeKinProcess $Service
    $bindings = @(Get-NetTCPConnection -State Listen -LocalPort $ports -ErrorAction SilentlyContinue)
    if (!$worker -or !(Test-SafeKinBindings $Service $worker.ProcessId $bindings)) {
        throw "Could not verify the local $Service on port(s) $($ports -join ', '). Leave other processes alone and run Check-SafeKin.cmd."
    }
}
