# PairSmoke uses a read-only phone instance and a disposable watch disk.
param(
    [Parameter(Mandatory)][ValidateSet('phone','wear')][string]$Role,
    [Parameter(Mandatory)][string]$Apk,
    [switch]$Upgrade
)
. "$PSScriptRoot\Lab-Controls.ps1"
Select-CheckDevice $Role -Private
$sample = 'SyntheticPhaseTwoVisit'

function Save-CheckNote {
    Press-LabButton 'Start without permissions' 2
    Wait-LabLabel 'Your overview'
    Press-LabButton 'Journal'
    Press-LabButton 'Note or symptom' 2
    & $adb -s $serial shell input text $sample
    if ($LASTEXITCODE) {throw 'Could not enter the synthetic note.'}
    if (& $adb -s $serial shell dumpsys input_method | Select-String 'mInputShown=true') {
        & $adb -s $serial shell input keyevent KEYCODE_BACK
    }
    Read-LabControls
    Assert-LabLabel $sample 1
    Press-LabButton 'Save entry' 3
    Assert-LabLabel '1 entry *Page 1' 4
    Assert-LabLabel $sample 2
    Write-Host 'Saved a synthetic journal entry without granting health access.'
}

if ($Upgrade) {
    if ($isWatch) {throw 'The phone-only package cannot be used on Wear OS.'}
    Start-LabActivity
    Save-CheckNote
}

$expected = (Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash
if ([IO.File]::ReadAllText("$Apk.sha256").Trim() -cne "$expected  $([IO.Path]::GetFileName($Apk))") {
    throw 'The signed file changed before installation.'
}
if ($isWatch) {
    & "$PSScriptRoot\Install-PrivateWatch.ps1" -Device $serial
    # Recheck the existing-install path without rewriting the package or its private storage.
    & "$PSScriptRoot\Install-PrivateWatch.ps1" -Device $serial -WhatIf
} else {
    $install = @('install')
    if ($Upgrade) {$install += '-r'}
    $installed = & $adb -s $serial @install $Apk
    if ($LASTEXITCODE -or 'Success' -notin $installed) {throw 'Signed phone install failed.'}
}
$path = & $adb -s $serial shell pm path $package
if ($LASTEXITCODE -or $path -notmatch '^package:(/data/app/[a-zA-Z0-9.~/_+=-]+/base\.apk)$') {
    throw 'Unexpected package path.'
}
$hash = & $adb -s $serial shell sha256sum $Matches[1]
if ($LASTEXITCODE -or ($hash -split ' ')[0] -ne $expected) {throw "Installed $Role digest mismatch."}

$variant = if ($isWatch) {'PairedWatch'} else {'PairedPhone'}
& "$PSScriptRoot\Test-PrivatePolicy.ps1" -Variant $variant
Start-LabActivity
if ($isWatch) {
    Assert-LabLabel 'Connect phone'
    if (Get-LabElement 'Mark this moment') {throw 'No mark is allowed before pairing.'}
    Press-LabButton 'Connect phone'
    for ($attempt = 0; $attempt -lt 7; $attempt++) {
        if ((Get-LabElement 'No phone found') -or (Get-LabElement 'Check phone connection')) {break}
        if (Get-LabElement 'Lab phone') {throw 'Emulator shortcut found in signed watch.'}
        Read-LabControls
    }
    if ($attempt -eq 7) {throw 'A signed watch without a paired phone should remain unlinked.'}
    Start-LabActivity
    Assert-LabLabel 'Connect phone'
    Write-Host 'Signed watch digest, no sensor access, no lab route and unpaired restart passed.'
    return
}
if (!$Upgrade) {
    Save-CheckNote
    Start-LabActivity
}
Wait-LabLabel 'Your overview'
Press-LabButton 'Journal'
Assert-LabLabel '1 entry *Page 1' 4
Assert-LabLabel $sample 2
if ($Upgrade) {
    Write-Host 'In-place upgrade retained the existing journal and did not restart onboarding.'
} else {
    Write-Host 'Fresh paired phone restart retained the journal. No previous signed build was available.'
}
Press-LabButton 'Settings'
Press-LabButton 'Pair a watch' 3
Assert-LabLabel '*Google servers*'
Press-LabButton 'Cancel'
Assert-LabLabel 'Pair a watch'
Press-LabButton 'Pair a watch'
Press-LabButton 'Start setup'
Assert-LabLabel '*secure phone screen lock*' 1
if (Get-LabElement 'Cancel setup') {throw 'An unsecured emulator was allowed to start pairing.'}
Write-Host 'Signed phone digest, disclosure, cancellation, screen lock requirement and five denied reads passed.'
