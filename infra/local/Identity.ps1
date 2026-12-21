param([switch]$Stop,[switch]$Check)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\TestAccounts.ps1"
. "$PSScriptRoot\LabRuntime.ps1"
$state = Join-Path $env:LOCALAPPDATA 'SafeKin\run'
New-Item -ItemType Directory -Force -Path $state | Out-Null
$processFile = Join-Path $state 'identity.pid'
$credentialFile = Join-Path $state 'identity.dat'
$listener = Get-NetTCPConnection -State Listen -LocalPort 18880 -ErrorAction SilentlyContinue
if ($listener) {
    if (!(Test-Path -LiteralPath $processFile)) {throw 'Port 18880 is already occupied. No process changed.'}
    Assert-SafeKinListener 'identity'
    $owned = $listener.OwningProcess
    if (!$Stop) {
        if (!(Test-Path -LiteralPath $credentialFile -PathType Leaf)) {throw 'Missing account settings. Use a trial reset.'}
        Write-Host 'Local Keycloak already running.'
        return
    }
    # This isolated development process has an in-memory realm. It owns no persistent database.
    Stop-Process -Id $owned
    Wait-Process -Id $owned -Timeout 15 -ErrorAction SilentlyContinue
}
if ($Check) {throw 'The local test identity is unavailable. Use a family reset launcher.'}
if ($Stop) {
    foreach ($path in @($processFile,$credentialFile)) {
        if (Test-Path -LiteralPath $path) {Remove-Item -LiteralPath $path}
    }
    return
}
if (Test-Path -LiteralPath "$env:LOCALAPPDATA\SafeKin\tools\jdk-25.0.5.1+2\bin\java.exe") {
    $env:JAVA_HOME = "$env:LOCALAPPDATA\SafeKin\tools\jdk-25.0.5.1+2"
}
$toolsDir = Join-Path $env:LOCALAPPDATA 'SafeKin\tools'
[void](New-Item -Path $toolsDir -ItemType Directory -Force)
$archive = Join-Path $toolsDir 'keycloak-26.8.2.zip'
$keycloak = Join-Path $toolsDir 'keycloak-26.8.2'
if (!(Test-Path -LiteralPath $archive)) {
    & curl.exe --fail --silent --show-error --location --retry 3 --proto "=https" --proto-redir "=https" --output $archive 'https://repo.maven.apache.org/maven2/org/keycloak/keycloak-quarkus-dist/26.8.2/keycloak-quarkus-dist-26.8.2.zip'
    if ($LASTEXITCODE) {throw "Keycloak download failed."}
}
if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne '321ffee62ec28fab18fe885d8cd62cc814edce72a35cd062dc81b504c1a406b3') {
    throw 'Unexpected Keycloak archive digest.'
}
if (!(Test-Path -LiteralPath "$keycloak\bin\kc.bat")) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [System.IO.Compression.ZipFile]::ExtractToDirectory($archive, $toolsDir)
}
$testAccounts = @('wearer','caregiver','neighbor','relative') | ForEach-Object {
    @{name=$_;secret=(New-LabRandom);seed=(New-LabRandom)}
}
$settings = @{accounts=$testAccounts;webSecret=(New-LabRandom)}
$protected = ($settings | ConvertTo-Json -Depth 6 -Compress) | ConvertTo-SecureString -AsPlainText -Force | ConvertFrom-SecureString
[IO.File]::WriteAllText($credentialFile, $protected)
$users = foreach ($account in $testAccounts) {
    @{
        username=$account.name; enabled=$true; emailVerified=$true
        email=($account.name+'@example.invalid'); firstName='Demo'; lastName=$account.name
        credentials=@(
            @{type='password';temporary=$false;value=$account.secret},
            @{type='otp';userLabel='Trial code';secretData=(@{value=$account.seed}|ConvertTo-Json -Compress)
              credentialData='{"subType":"totp","digits":6,"counter":0,"period":30,"algorithm":"HmacSHA256"}'}
        )
    }
}
$amr = @{name='verified methods';protocol='openid-connect';protocolMapper='oidc-amr-mapper'
         config=@{'id.token.claim'='true';'access.token.claim'='true'}}
$audience = @{name='SafeKin API';protocol='openid-connect';protocolMapper='oidc-audience-mapper'
              config=@{'included.custom.audience'='safekin-api';'access.token.claim'='true';'id.token.claim'='false'}}
$realm = @{
    realm='safekin'; enabled=$true; sslRequired='external'; registrationAllowed=$false; resetPasswordAllowed=$false
    rememberMe=$false; bruteForceProtected=$true; eventsEnabled=$false; adminEventsEnabled=$false
    duplicateEmailsAllowed=$false; loginWithEmailAllowed=$false; revokeRefreshToken=$true; refreshTokenMaxReuse=0
    accessTokenLifespan=300; ssoSessionIdleTimeout=900; ssoSessionMaxLifespan=28800
    otpPolicyType='totp'; otpPolicyAlgorithm='HmacSHA256'; otpPolicyDigits=6; otpPolicyPeriod=30; otpPolicyLookAheadWindow=1
    authenticatorConfig=@(
        @{alias='password-evidence';config=@{'default.reference.value'='pwd';'default.reference.maxAge'='900'}},
        @{alias='code-evidence';config=@{'default.reference.value'='otp';'default.reference.maxAge'='900'}}
    )
    authenticationFlows=@(
        @{alias='SafeKin local MFA';description='Required password and one time code';providerId='basic-flow'
          topLevel=$true;builtIn=$false;authenticationExecutions=@(
            @{authenticator='auth-username-password-form';authenticatorConfig='password-evidence';requirement='REQUIRED';priority=10;authenticatorFlow=$false},
            @{authenticator='auth-otp-form';authenticatorConfig='code-evidence';requirement='REQUIRED';priority=20;authenticatorFlow=$false}
          )}
    )
    browserFlow='SafeKin local MFA'
    clientScopes=@(
        @{name='basic';protocol='openid-connect';attributes=@{'include.in.token.scope'='false'}
          protocolMappers=@(
            @{name='sub';protocol='openid-connect';protocolMapper='oidc-sub-mapper';config=@{'access.token.claim'='true'}},
            @{name='auth_time';protocol='openid-connect';protocolMapper='oidc-usersessionmodel-note-mapper'
              config=@{'user.session.note'='AUTH_TIME';'claim.name'='auth_time';'jsonType.label'='long';'id.token.claim'='true';'access.token.claim'='true'}}
          )},
        @{name='acr';protocol='openid-connect';attributes=@{'include.in.token.scope'='false'}
          protocolMappers=@(
            @{name='acr';protocol='openid-connect';protocolMapper='oidc-acr-mapper'
              config=@{'id.token.claim'='true';'access.token.claim'='true'}}
          )},
        @{name='safekin.publish';protocol='openid-connect';attributes=@{'include.in.token.scope'='true'}}
    )
    clients=@(
        @{clientId='safekin-web';name='SafeKin viewer';enabled=$true;protocol='openid-connect'
          publicClient=$false;secret=$settings.webSecret;standardFlowEnabled=$true
          directAccessGrantsEnabled=$false;implicitFlowEnabled=$false;serviceAccountsEnabled=$false
          redirectUris=@('http://127.0.0.1:4173/dashboard/oidc/callback')
          attributes=@{'pkce.code.challenge.method'='S256'}
          defaultClientScopes=@('basic','acr');protocolMappers=@($amr)},
        @{clientId='safekin-android';name='SafeKin synthetic publisher';enabled=$true;protocol='openid-connect'
          publicClient=$true;standardFlowEnabled=$true;directAccessGrantsEnabled=$false;implicitFlowEnabled=$false
          redirectUris=@('dev.safekin.publisher:/authorize','http://127.0.0.1:18882/authorize')
          defaultClientScopes=@('safekin.publish','acr','basic');attributes=@{'pkce.code.challenge.method'='S256'}
          protocolMappers=@($amr,$audience)}
    )
    users=@($users)
}
$dir = "$keycloak\data\import"
New-Item -Path $dir -ItemType Directory -Force | Out-Null
$file = "$dir\safekin-realm.json"
if (Get-ChildItem -LiteralPath $dir -File | Where-Object {$_.Name -ne 'safekin-realm.json'}) {
    throw 'Unexpected imports in the isolated test installation.'
}
[IO.File]::WriteAllText($file, ($realm | ConvertTo-Json -Depth 14 -Compress), [Text.UTF8Encoding]::new($false))
try {
    $env:KC_BOOTSTRAP_ADMIN_USERNAME = 'bootstrap-' + (New-LabRandom)
    $env:KC_BOOTSTRAP_ADMIN_PASSWORD = New-LabRandom
    $env:JAVA_OPTS_KC_HEAP = '-Xms96m -Xmx512m'
    $flags = 'start-dev --db=dev-mem --http-host=127.0.0.1 --http-port=18880 --hostname=http://localhost:18880 --import-realm --cache=local --log-level=warn --http-access-log-enabled=false'
    $job = Start-Process -FilePath "$keycloak\bin\kc.bat" -WorkingDirectory $keycloak -ArgumentList $flags -WindowStyle Hidden -PassThru -RedirectStandardOutput "$state\identity.log" -RedirectStandardError "$state\identity-err.log"
    for ($try = 0; $try -lt 100; $try++) {
        if ($job.HasExited) {throw 'Keycloak startup failed. Check the local identity logs.'}
        try {
            $info = Invoke-RestMethod -MaximumRedirection 0 -Uri 'http://127.0.0.1:18880/realms/safekin/.well-known/openid-configuration' -TimeoutSec 2
            if ($info.issuer -eq 'http://localhost:18880/realms/safekin') {break}
        } catch { Start-Sleep -Milliseconds 700 }
    }
    if ($try -ge 100) {throw 'Timed out waiting for the trial issuer.'}
    $binding = Get-NetTCPConnection -State Listen -LocalPort 18880
    $process = Get-CimInstance Win32_Process -Filter "ProcessId=$($binding.OwningProcess)"
    if (!(Test-SafeKinProcess 'identity' $process) -or !(Test-SafeKinBindings 'identity' $process.ProcessId @($binding))) {
        throw 'Could not verify isolated identity service.'
    }
    Set-Content -LiteralPath $processFile -Value $process.ProcessId -Encoding ascii
    Write-Host 'Local Keycloak ready. Test accounts are temporary and limited to this workstation.'
} finally {
    if (Test-Path -LiteralPath $file) {Remove-Item -LiteralPath $file}
    $env:KC_BOOTSTRAP_ADMIN_USERNAME = $null
    $env:KC_BOOTSTRAP_ADMIN_PASSWORD = $null
    $env:JAVA_OPTS_KC_HEAP = $null
}
