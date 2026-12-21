# A read-only verification phone and a temporary watch disk. Never persist codes or UI trees.
param([Parameter(Mandatory)][ValidateSet('Queue','Deliver')][string]$Stage)
. "$PSScriptRoot\Lab-Controls.ps1"

function Read-CheckCodes {
    $found = @()
    for ($i = 0; $i -lt 7; $i++) {
        Read-LabControls
        foreach ($node in $screen) {
            $value = $node.GetAttribute('text')
            if ($value -cmatch '^[A-F0-9]{5}( [A-F0-9]{5}){3}$' -and $found -cnotcontains $value) {
                $found += $value
            }
        }
        if ($found.Count -eq 2) {return $found}
        if ($isWatch) { & $adb -s $serial shell input swipe 240 349 240 183 440 }
        else { & $adb -s $serial shell input swipe 525 1660 525 1000 450 }
    }
    throw 'Both codes must be readable before continuing.'
}

function Test-TwoMarks {
    Select-CheckDevice phone
    Start-LabActivity
    Wait-LabLabel 'Your overview'
    Press-LabButton 'Journal'
    Assert-LabLabel 'Watch moments' 4
    Assert-LabLabel '2 marks *Page 1' 2
    Assert-LabLabel 'Marked *Original offset*' 2
    Assert-LabLabel 'Received *' 2
}

if ($Stage -eq 'Queue') {
    Select-CheckDevice phone
    Start-LabActivity
    Wait-LabLabel 'Your overview'
    Press-LabButton 'Settings'
    Press-LabButton 'Pair a watch' 3
    Press-LabButton 'Start setup'
    Select-CheckDevice wear
    Start-LabActivity
    Assert-LabLabel 'Connect phone'
    try {
        & "$PSScriptRoot\Connect-Lab.ps1" -Checks
        Press-LabButton 'Connect phone'
        Press-LabButton 'Lab phone'
        Wait-LabLabel 'Compare both codes'
        $watchCodes = @(Read-CheckCodes)
        Select-CheckDevice phone
        $phoneCodes = @(Read-CheckCodes)
        if ($phoneCodes.Count -ne 2 -or $watchCodes.Count -ne 2 -or
            $phoneCodes[0] -cne $watchCodes[0] -or $phoneCodes[1] -cne $watchCodes[1]) {
            throw 'The devices did not display matching phone and watch codes.'
        }
        $watchCodes = $phoneCodes = $null
        Press-LabButton 'Codes match on emulator' 3
        Select-CheckDevice wear
        Read-LabControls
        Press-LabButton 'Codes match' 5
        Wait-LabLabel 'Mark this moment'
        Write-Host 'Both code comparisons and the two emulator confirmations passed.'

        & "$PSScriptRoot\Connect-Lab.ps1" -Disconnect -Checks
        Press-LabButton 'Mark this moment' 1
        Wait-LabLabel '1 pending'
        Press-LabButton 'Mark this moment' 1
        Wait-LabLabel '2 pending'
        Start-LabActivity
        Wait-LabLabel '2 pending'
        Select-CheckDevice phone
        Start-LabActivity
        Wait-LabLabel 'Your overview'
        Press-LabButton 'Settings'
        Assert-LabLabel 'One approved watch*' 3
        Write-Host 'Two offline marks and the approved binding survived process restarts.'
    } finally {
        & "$PSScriptRoot\Connect-Lab.ps1" -Checks -Disconnect
    }
    return
}

# A new emulator process boots the same disposable disk without a snapshot or a reinstall.
Select-CheckDevice wear
Start-LabActivity
Wait-LabLabel '2 pending'
Write-Host 'The pending queue survived a cold Wear OS boot.'
try {
    & "$PSScriptRoot\Connect-Lab.ps1" -Checks
    Select-CheckDevice wear
    Read-LabControls
    if (Get-LabElement '*pending') {Press-LabButton 'Retry' 3}
    Wait-LabLabel 'Saved on phone'
    Test-TwoMarks
    Write-Host 'Reconnection delivered exactly two journal marks. Marked and received times are shown.'

    Press-LabButton 'Settings'
    Press-LabButton 'Unlink watch' 3
    Press-LabButton 'Unlink'
    Wait-LabLabel 'Pair a watch'
    Select-CheckDevice wear
    Start-LabActivity
    Press-LabButton 'Mark this moment' 1
    Wait-LabLabel '1 pending'
    Press-LabButton 'Retry' 3
    Wait-LabLabel '1 pending'
    Test-TwoMarks
    Select-CheckDevice wear
    Start-LabActivity
    Wait-LabLabel '1 pending'
    Press-LabButton 'Unlink watch' 5
    Press-LabButton 'Clear and unlink' 4
    Wait-LabLabel 'Connect phone'
    Start-LabActivity
    Wait-LabLabel 'Connect phone'
    Write-Host 'Revoked delivery stayed pending until watch unlink. Existing phone history was preserved.'
} finally {
    & "$PSScriptRoot\Connect-Lab.ps1" -Checks -Disconnect
}
