# Requires the user's synthetic exercise permissions before running. Never requests or grants them.
. "$PSScriptRoot\Lab-Controls.ps1"
function Use-TestWriter([string]$Button, [string]$Result) {
    Select-LabDevice phone dev.safekin.testwriter
    Start-LabActivity
    Press-LabButton $Button
    Wait-LabLabel $Result
}
function Refresh-TestRecords([string]$Expected) {
    Select-LabDevice phone dev.safekin.local
    Start-LabActivity
    Assert-LabLabel 'Your overview'
    Press-LabButton 'Refresh enabled categories' 5
    Start-Sleep -Seconds 3
    Read-LabControls
    if (Get-LabElement 'Refresh incomplete*') {throw 'Check read permissions on the virtual phone.'}
    Start-LabActivity
    Assert-LabLabel $Expected
}
Use-TestWriter 'Insert examples' 'Inserted 3 examples'
Refresh-TestRecords '3,210 steps'
Press-LabButton 'Measurement *'
Press-LabButton 'Sleep sessions'
Assert-LabLabel '7h 0m'
Assert-LabLabel 'Estimated sleep stages'
Assert-LabLabel 'REM*1h 0m' 2
Assert-LabLabel 'Unclassified*1h 50m' 2
Start-LabActivity
Press-LabButton 'Measurement *'
Press-LabButton 'Heart rate'
Assert-LabLabel 'Median 76 bpm *3 samples'
Press-LabButton 'Prepare visit report'
Press-LabButton 'Save preview on phone' 2
Wait-LabLabel 'Enter Visit Mode'
Use-TestWriter 'Correct example' 'Corrected test records'
Refresh-TestRecords '4,570 steps'
if (Get-LabElement 'Reopen saved preview') {throw 'The old visit was not invalidated.'}
Use-TestWriter 'Remove test step record' 'Removed one test step record'
Refresh-TestRecords 'No record'
Assert-LabLabel 'Latest observed end *No observations' 2
Use-TestWriter 'Insert examples' 'Inserted 3 examples'
Refresh-TestRecords '3,210 steps'
Write-Host 'Health Connect passed. Read three categories, corrected and removed a step record, and restored the examples.'
