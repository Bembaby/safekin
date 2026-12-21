# The two test identities need different browser sessions, even on a single PC.
function Get-SafeKinChrome {
    foreach ($base in @($env:ProgramFiles, ${env:ProgramFiles(x86)}, $env:LOCALAPPDATA)) {
        if (!$base) { continue }
        $app = Join-Path $base 'Google\Chrome\Application\chrome.exe'
        if (Test-Path -LiteralPath $app -PathType Leaf) { return $app }
    }
    throw 'Google Chrome is required for the two separate SafeKin test windows.'
}

function Get-TrialWindow([ValidateSet('Wearer','Caregiver')][string]$Role) {
    if (!$Role) {throw 'A test identity is required.'}
    $folder = if ($Role -eq 'Wearer') {'wearer'} else {'caregiver'}
    $url = if ($Role -eq 'Wearer') {'http://127.0.0.1:18882/start'} else {'http://127.0.0.1:4173/family'}
    $directory = [IO.Path]::GetFullPath((Join-Path $env:LOCALAPPDATA "SafeKin\browsers\$folder"))
    if ($directory -match '["\r\n]') {throw 'Invalid local browser directory.'}
    # The initial URL contains no state, verifier, password, invitation or sign-in code.
    return [pscustomobject]@{
        Directory = $directory
        Arguments = @(
            ('--user-data-dir="' + $directory + '"'),
            '--incognito', '--disable-sync', '--disable-extensions', '--no-first-run',
            '--no-default-browser-check', '--new-window', $url
        )
    }
}

function Open-TrialWindow([ValidateSet('Wearer','Caregiver')][string]$Role) {
    foreach ($service in @('web','family','identity')) { Assert-SafeKinListener $service }
    $chrome = Get-SafeKinChrome
    $plan = Get-TrialWindow $Role
    foreach ($part in @("$env:LOCALAPPDATA\SafeKin", "$env:LOCALAPPDATA\SafeKin\browsers", $plan.Directory)) {
        $dir = [IO.Directory]::CreateDirectory($part)
        if ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'Use a local SafeKin browser folder without links.'
        }
    }
    # This window is for the person who explicitly chose a trial action.
    Start-Process -FilePath $chrome -ArgumentList $plan.Arguments -WindowStyle Normal
}
