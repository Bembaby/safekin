# Read only a fresh verification emulator. Never grant, revoke or reset a permission.
param([Parameter(Mandatory)][ValidateSet('Standalone','PairedPhone','PairedWatch')][string]$Variant)
. "$PSScriptRoot\Lab-Controls.ps1"
$role = if ($Variant -eq 'PairedWatch') {'wear'} else {'phone'}
Select-CheckDevice $role -Private
$version = @{Standalone=3;PairedPhone=4;PairedWatch=5}[$Variant]
$expected = @('READ_HEART_RATE','READ_SLEEP','READ_STEPS','READ_HEALTH_DATA_HISTORY','READ_HEALTH_DATA_IN_BACKGROUND')
for ($attempt = 0; $attempt -lt 16; $attempt++) {
    $details = (& $adb -s $serial shell dumpsys -t 30 package $package) -join [Environment]::NewLine
    if ($LASTEXITCODE -or $details -match 'DUMP TIMEOUT|DUMP OF SERVICE TIMED OUT' -or
        !$details.Contains("Package [$package]") -or !$details.Contains("versionCode=$version ")) {
        throw "Incomplete or unexpected installed package for $Variant."
    }
    if ($details -match ' DEBUGGABLE|android\.permission\.INTERNET|health\.WRITE_|health\.READ_\w+:\s*granted=true') {
        throw "Unexpected debugging, network access, health write or granted health read on $Variant."
    }
    if ($isWatch) {
        if ($details -match 'android\.permission\.health\.|BODY_SENSORS|ACTIVITY_RECOGNITION') {
            throw 'The private watch must work without sensor or health permissions.'
        }
        return
    }
    $declared = @([regex]::Matches($details, 'android\.permission\.health\.(READ_\w+)') |
        ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
    $denied = @([regex]::Matches($details, 'health\.(READ_\w+):\s*granted=false') |
        ForEach-Object { $_.Groups[1].Value })
    if ($declared.Count -ne $expected.Count -or
        (Compare-Object -CaseSensitive -ReferenceObject $expected -DifferenceObject $declared)) {
        throw 'Expected exactly the five Health Connect reads in the installed phone package.'
    }
    if ($denied.Count -eq $expected.Count -and
        !(Compare-Object -CaseSensitive -ReferenceObject $expected -DifferenceObject $denied)) {
        return
    }
    # A cold boot can report requested permissions before listing per-user runtime states.
    # Missing rows are not evidence of denial. Re-read the same installation or fail closed.
    if ($attempt -eq 0) {
        Write-Host "Waiting for Android permission state on $Variant. Confirmed $($denied.Count) of five denials."
    }
    Start-Sleep -Seconds 2
}
throw "Android did not confirm all five denied Health Connect reads for $Variant."
