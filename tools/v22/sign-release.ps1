# PowerShell 7, Windows. Run after :app:assembleRelease. Only -Initialize can create a key.
param([switch]$Initialize)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$inDir = Join-Path $root 'app/build/outputs/apk/release'
$metadata = Get-Content (Join-Path $inDir 'output-metadata.json') -Raw | ConvertFrom-Json
if ($metadata.applicationId -ne 'com.shilei.gym' -or $metadata.variantName -ne 'release') { throw 'Unexpected APK' }
$version = $metadata.elements[0].versionName
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Unexpected version' }
$file = Join-Path $inDir 'app-release-unsigned.apk'
if (!(Test-Path -LiteralPath $file)) { throw 'Missing release build' }
$signer = Join-Path $env:ANDROID_HOME 'build-tools/35.0.0/apksigner.bat'
$vault = Join-Path $env:USERPROFILE '.android/gym-agent-signing'
$key = Join-Path $vault 'release.p12'
$secret = Join-Path $vault 'pass.dpapi'
$dest = New-Item -ItemType Directory -Path (Join-Path $root 'build/delivery-v22') -Force
$apk = Join-Path $dest.FullName "Gym-Agent-$version.apk"
try {
    if ($Initialize) {
        if (Test-Path -LiteralPath $vault) { throw 'Signing directory exists. Do not regenerate the signing key.' }
        New-Item -ItemType Directory -Path $vault | Out-Null
        $identity = [Security.Principal.WindowsIdentity]::GetCurrent().User
        $acl = Get-Acl -LiteralPath $vault
        $acl.SetAccessRuleProtection($true,$false)
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($identity,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
        Set-Acl -LiteralPath $vault -AclObject $acl
        $env:GYM_LOCAL_SIGN_PASS = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
        ConvertTo-SecureString $env:GYM_LOCAL_SIGN_PASS -AsPlainText -Force | ConvertFrom-SecureString | Set-Content -LiteralPath $secret
        & keytool.exe -genkeypair -alias gym-agent -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 15000 -storetype PKCS12 -keystore $key -storepass:env GYM_LOCAL_SIGN_PASS -dname 'CN=Gym Agent'
        if ($LASTEXITCODE) { throw 'Signing key creation failed' }
    } else {
        $protected = Get-Content -LiteralPath $secret | ConvertTo-SecureString
        $env:GYM_LOCAL_SIGN_PASS = [System.Net.NetworkCredential]::new('', $protected).Password
    }
    & $signer sign --ks $key --ks-key-alias gym-agent --ks-pass env:GYM_LOCAL_SIGN_PASS --out $apk $file
    if ($LASTEXITCODE) { throw 'Signing failed' }
} finally {
    $env:GYM_LOCAL_SIGN_PASS = $null
}
& $signer verify --verbose --print-certs $apk
if ($LASTEXITCODE) { throw 'Signature verification failed' }
Get-FileHash -LiteralPath $apk -Algorithm SHA256
