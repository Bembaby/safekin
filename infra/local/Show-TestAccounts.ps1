$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\TestAccounts.ps1"
. "$PSScriptRoot\LabRuntime.ps1"
$state = "$env:LOCALAPPDATA\SafeKin\run\identity.dat"
if (!(Test-Path -LiteralPath $state)) {throw 'Start the family test environment first.'}
Write-Host 'SafeKin test sign-ins. Use only on the local Keycloak page at localhost:18880.'
Write-Host 'These are temporary synthetic accounts. This terminal holds both factors for convenience.'
do {
    Assert-SafeKinListener 'web'
    Assert-SafeKinListener 'family'
    & "$PSScriptRoot\Identity.ps1" -Check
    $settings = Get-TrialSettings $state
    $left = 30 - ([DateTimeOffset]::UtcNow.ToUnixTimeSeconds() % 30)
    Write-Host "Codes change in $left seconds."
    foreach ($account in $settings.accounts) {
        $code = Get-TrialCode $account.seed
        Write-Host ('{0,-12} {1}   {2}' -f $account.name, $account.secret, $code)
    }
    $next = Read-Host 'Press Enter for new codes or type q to close'
} while ($next -ne 'q')
