# Verified, user-local review tools. No installation into a global tools directory.
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
$toolsDir = Join-Path $env:LOCALAPPDATA 'SafeKin\tools'
[void](New-Item -Path $toolsDir -ItemType Directory -Force)
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Get-ReviewTool([string]$Name,[string]$Version,[string]$Project,[string]$Architecture,
                        [string]$ZipDigest,[string]$ProgramDigest) {
    $filename = "$($Name)_$($Version)_windows_$($Architecture).zip"
    $archive = Join-Path $toolsDir $filename
    $dest = Join-Path $toolsDir "$Name-$Version"
    $program = Join-Path $dest "$Name.exe"
    if (!(Test-Path -LiteralPath $program)) {
        if (!(Test-Path -LiteralPath $archive)) {
            $url = "https://github.com/$Project/releases/download/v$Version/$filename"
            & curl.exe --location --silent --show-error --fail --retry 3 --proto '=https' --proto-redir '=https' --output $archive $url
            if ($LASTEXITCODE) {throw 'Could not download a review tool.'}
        }
        if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $ZipDigest) {
            throw "Checksum mismatch in $filename."
        }
        [void](New-Item -Path $dest -ItemType Directory -Force)
        $zip = [IO.Compression.ZipFile]::OpenRead($archive)
        try {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry("$Name.exe"), $program)
        } finally { $zip.Dispose() }
    }
    if ((Get-FileHash -LiteralPath $program -Algorithm SHA256).Hash -ne $ProgramDigest) {
        throw "Unexpected $Name binary. Review the local tools folder."
    }
    return $program
}
$lint = Get-ReviewTool 'actionlint' '1.7.12' 'rhysd/actionlint' 'amd64' '6e7241b51e6817ea6a047693d8e6fed13b31819c9a0dd6c5a726e1592d22f6e9' '54ca21be3de4c7cfa26914aa8b61bd76bf573ef3caac5f80d110558cdf241718'
$scanner = Get-ReviewTool 'gitleaks' '8.30.1' 'gitleaks/gitleaks' 'x64' 'd29144deff3a68aa93ced33dddf84b7fdc26070add4aa0f4513094c8332afc4e' '17157e2ee8b76fc8b1d8bee607a250e34b8a8023c8bc81822d4b5ee4d78fcb7c'
Push-Location -LiteralPath $root
try {
    & $lint -no-color
    if ($LASTEXITCODE) { throw 'Workflow validation failed.' }
    git ls-files --others --exclude-standard --cached -- '*.ps1' | ForEach-Object {
        $issues = $null
        [void][System.Management.Automation.Language.Parser]::ParseFile((Resolve-Path -LiteralPath $_), [ref]$null, [ref]$issues)
        if ($issues.Count) { throw "PowerShell syntax error in $_." }
    }
    if ($LASTEXITCODE) {throw 'Could not inventory PowerShell files.'}
    & "$PSScriptRoot\Verify-Launchers.ps1"
    python.exe -B -m unittest discover -s tools -p 'test_*.py'
    if ($LASTEXITCODE) { throw 'Source inventory or local verification record tests failed.' }
    python.exe tools\verify_repository.py --gitleaks $scanner
    if ($LASTEXITCODE) {throw 'Source verification failed.'}
} finally { Pop-Location }
