# Only for the volatile SafeKin test realm. Never use a real identity in this exercise.
function New-LabRandom {
    $bytes = [byte[]]::new(24)
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    return [Convert]::ToBase64String($bytes).Replace('+','-').Replace('/','_')
}
function Get-TrialSettings([string]$Path) {
    $protected = (Get-Content -LiteralPath $Path -Raw).Trim() | ConvertTo-SecureString
    $credential = [System.Management.Automation.PSCredential]::new("synthetic", $protected)
    return ($credential.GetNetworkCredential().Password | ConvertFrom-Json)
}
function Get-TrialCode([string]$Seed) {
    $hmac = [Security.Cryptography.HMACSHA256]::new([Text.Encoding]::UTF8.GetBytes($Seed))
    $tick = [long][Math]::Floor([DateTimeOffset]::UtcNow.ToUnixTimeSeconds()/30)
    $bytes = [BitConverter]::GetBytes($tick)
    if ([BitConverter]::IsLittleEndian) { [array]::Reverse($bytes) }
    try { $mac = $hmac.ComputeHash($bytes) } finally { $hmac.Dispose() }
    $offset = $mac[-1] -band 15
    [byte[]]$four = $mac[$offset..($offset + 3)]
    if ([BitConverter]::IsLittleEndian) { [array]::Reverse($four) }
    return (([BitConverter]::ToInt32($four,0) -band 2147483647) % 1000000).ToString('000000')
}
