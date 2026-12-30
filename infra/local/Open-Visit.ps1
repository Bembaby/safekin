param([switch]$PrepareOnly)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..\..").Path
Set-Location -LiteralPath $root
$base = Join-Path $env:LOCALAPPDATA 'SafeKin'
$examples = Join-Path $base 'examples'
foreach ($path in @($base, $examples)) {
    $dir = [IO.Directory]::CreateDirectory($path)
    if ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'Choose a local SafeKin examples directory without links.'
    }
}
if (Test-Path -LiteralPath "$base\tools\jdk-25.0.5.1+2\bin\java.exe") {
    $env:JAVA_HOME = "$base\tools\jdk-25.0.5.1+2"
}
if (Test-Path -LiteralPath "$base\tools\android-sdk") {
    $env:ANDROID_HOME = "$base\tools\android-sdk"
}

# Use only the new folder named by this invocation. Never select an old or unrelated report.
Write-Host 'Preparing a fictional visit from the packaged example. No phone or sign-in is needed.'
$prefix = 'Fictional visit files written to '
$output = @(& "$root\android\gradlew.bat" -p android --quiet --console=plain :feature:reports:renderVisit)
if ($LASTEXITCODE) {throw 'The example generator failed. See the rebuild steps in TESTING.md.'}
$paths = @($output | Where-Object { $_.StartsWith($prefix, [StringComparison]::Ordinal) })
if ($paths.Count -ne 1) {throw 'The generator did not identify exactly one example folder.'}
$folder = $paths[0].Substring($prefix.Length)
if ($folder -cnotmatch ('^' + [regex]::Escape($examples) + '\\synthetic-visit-[0-9]{1,20}$')) {
    throw 'Unexpected example folder. No file was opened.'
}
$dir = Get-Item -LiteralPath $folder
if (!$dir.PSIsContainer -or $dir.Attributes -band [IO.FileAttributes]::ReparsePoint) {
    throw 'Use an ordinary directory for the generated examples.'
}
$names = @(
    'summary-LETTER.pdf', 'summary-A4.pdf', 'full-LETTER.pdf', 'full-A4.pdf',
    'sleep-LETTER.pdf', 'sleep-A4.pdf', 'wearable.csv',
    'daily.csv', 'activity.csv', 'blood_pressure.csv', 'heart_rate.csv',
    'sleep_sessions.csv', 'sleep_stages.csv'
)
$files = @(Get-ChildItem -LiteralPath $folder -Force)
if ($files.Count -ne $names.Count) {throw 'The visit file set is incomplete or unexpected.'}
$rows = 0
foreach ($name in $names) {
    $file = Get-Item -LiteralPath (Join-Path $folder $name)
    if ($file.PSIsContainer -or $file.Attributes -band [IO.FileAttributes]::ReparsePoint -or
        !$file.Length -or $file.Length -gt 10MB) {throw 'Unexpected example file.'}
    if ($file.Extension -eq '.csv') {
        $entries = @(Import-Csv -LiteralPath $file.FullName -Encoding UTF8)
        if (!$entries.Count -or @($entries | Where-Object { $_.data_kind -cne 'EXAMPLE' }).Count) {
            throw 'The synthetic record marker is missing.'
        }
        if ($name -eq 'daily.csv' -and $entries.Count -ne 105) {throw 'Missing daily example rows.'}
        if ($name -eq 'wearable.csv' -and ($entries.Count -ne 16 -or
            @($entries | Where-Object { $_.metric -notin @('OXYGEN','RESPIRATION') }).Count)) {
            throw 'Unexpected sleep example readings.'
        }
        $rows += $entries.Count
    }
}
if ($rows -ne 128) {throw 'The example row count changed. Review the fixture before opening.'}
Write-Host 'Verified six PDF files and seven CSV files with 128 fictional rows.'
Write-Host "Visit examples ready in $folder"
Write-Host 'Start with summary-LETTER.pdf. Compare the full report with daily.csv.'
Write-Host 'Review the separate seven-day sleep example in sleep-LETTER.pdf and wearable.csv.'
if (!$PrepareOnly) {
    # The user chose the visit launcher. Select the summary without launching a file handler.
    $summary = Join-Path $folder 'summary-LETTER.pdf'
    Start-Process -FilePath "$env:SystemRoot\explorer.exe" -ArgumentList ('/select,"' + $summary + '"') -WindowStyle Normal
}
