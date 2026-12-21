param([switch]$Check)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\TestAccounts.ps1"
$wearer = 'wearer'
do {
    $rows = @($wearer,'caregiver') | ForEach-Object {Get-SafeKinStagingIdentity $_}
    if ($Check) {
        if ($rows.Count -ne 2 -or @($rows | Where-Object {$_.code -notmatch '^[0-9]{6}$'}).Count) {
            throw 'Test credentials are unavailable.'
        }
        Write-Host 'Staging test account check passed.'
        return
    }
    Clear-Host
    Write-Host 'SafeKin fictional test accounts. Both factors are visible on this computer.'
    Write-Host 'Only enter them at https://gateway-staging-3eaea18d.up.railway.app' -ForegroundColor Cyan
    Write-Host 'Keep this window out of screenshots and close it when done.'
    foreach ($row in $rows) {
        Write-Host ''
        Write-Host $row.name -ForegroundColor Cyan
        Write-Host "Password  $($row.secret)"
        Write-Host "Code      $($row.code)"
    }
    $left = 30 - ([DateTimeOffset]::UtcNow.ToUnixTimeSeconds() % 30)
    Write-Host ""
    Write-Host "Codes expire in $left seconds."
    Write-Host 'Each new sender needs a fresh fictional wearer. Keep the same account within a run.'
    $next = Read-Host 'Enter refreshes codes. Type 1, 2, 3 or 4 to select a test run, or q to close'
    if ($next -match '^[1-4]$') {
        $wearer = if ($next -eq '1') {'wearer'} else {"wearer-$next"}
    }
} while ($next -ne 'q')
Clear-Host
