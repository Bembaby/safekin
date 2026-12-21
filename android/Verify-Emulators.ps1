# This script changes only the dedicated synthetic lab profile.
param([switch]$Delivery)
. "$PSScriptRoot\Lab-Controls.ps1"
Select-LabDevice phone
Start-LabActivity
Assert-LabLabel 'Your overview'
Press-LabButton 'Prepare visit report'
Press-LabButton 'Save preview on phone' 2
Wait-LabLabel 'Enter Visit Mode'
Press-LabButton 'Preview PDF or CSV'
Press-LabButton 'Build exact preview' 2
Wait-LabLabel 'Page 1 of *'
Assert-LabLabel 'Read page as text'
Start-LabActivity
Press-LabButton 'Reopen saved preview'
Assert-LabLabel 'Visit Mode'
Press-LabButton 'Exit Visit Mode'
Assert-LabLabel '3,900 steps' 4
Assert-LabLabel '5,200 steps' 2
Start-LabActivity
Write-Host 'Phone passed. Verified both medians, a rendered PDF and reopening a selection after force-stop.'
Select-LabDevice wear
Start-LabActivity
if (Get-LabElement 'Connect phone') {
    if ($Delivery) {throw 'Pair the two lab installations before the delivery exercise. See TESTING.md.'}
    Write-Host 'Watch is at setup. No pairing was assumed.'
    return
}
Assert-LabLabel 'Mark this moment'
if (!$Delivery) {
    Write-Host 'Paired watch is ready. Use -Delivery to create an offline test mark.'
    return
}
if (Get-LabElement '*pending') {throw 'Resolve existing waiting marks before this check.'}
& "$PSScriptRoot\Connect-Lab.ps1" -Disconnect
try {
    Press-LabButton 'Mark this moment'
    Wait-LabLabel '1 pending'
    Start-LabActivity
    Wait-LabLabel '1 pending'
} finally {
    & "$PSScriptRoot\Connect-Lab.ps1"
}
Press-LabButton 'Retry' 2
Wait-LabLabel 'Saved on phone'
Select-LabDevice phone
Start-LabActivity
Press-LabButton 'Journal'
Assert-LabLabel 'Watch moments' 3
Assert-LabLabel 'Marked *Original offset*' 2
Assert-LabLabel 'Received *' 2
Press-LabButton 'Home'
Write-Host 'Mark passed. Disconnected save, process restart, reconnect, receipt and journal verified.'
