# Only the dedicated fictional identities are in this Windows user protected file.
. "$PSScriptRoot\..\local\TestAccounts.ps1"
function Get-SafeKinStagingIdentity {
    param([Parameter(Mandatory)][ValidatePattern('^(wearer(-[2-4])?|caregiver|neighbor|relative|qa-demo-[2-7])$')][string]$Name)
    $round = $Name.Contains('-')
    $source = if ($round) {'trial-rounds.xml'} else {'test-identities.xml'}
    $file = Join-Path $env:LOCALAPPDATA "SafeKin\staging\$source"
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) {throw 'No staging accounts for this Windows user.'}
    $secure = Import-Clixml -LiteralPath $file
    $settings = [Net.NetworkCredential]::new('', $secure).Password | ConvertFrom-Json
    if ($settings.project -cne 'a6428115-b7eb-422c-8980-6f050d58d5cc' -or
        $settings.issuer -cne 'gateway-staging-3eaea18d.up.railway.app') {throw 'Unrecognized staging environment.'}
    $account = if ($round) { $settings.accounts | Where-Object name -CEQ $Name } else { $settings.accounts.$Name }
    if (!$account -or $account.secret -cnotmatch '^[a-f0-9]{64}$' -or $account.seed -cnotmatch '^[a-f0-9]{32}$') {
        throw 'The test account is unavailable.'
    }
    return @{name=$Name; secret=$account.secret; code=(Get-TrialCode $account.seed)}
}
