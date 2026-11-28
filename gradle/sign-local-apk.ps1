param(
    [Parameter(Mandatory)][string]$Java,
    [Parameter(Mandatory)][string]$ApkSigner,
    [Parameter(Mandatory)][string]$KeyStore,
    [Parameter(Mandatory)][string]$PasswordFile,
    [Parameter(Mandatory)][string]$InputApk,
    [Parameter(Mandatory)][string]$OutputApk
)

$ErrorActionPreference = 'Stop'
$secret = ConvertTo-SecureString ([IO.File]::ReadAllText($PasswordFile).Trim())
try {
    $env:OPENGITLITE_LOCAL_SIGN_PASSWORD = [Net.NetworkCredential]::new('', $secret).Password
    & $Java -jar $ApkSigner sign --ks $KeyStore --ks-type PKCS12 `
        --ks-pass env:OPENGITLITE_LOCAL_SIGN_PASSWORD --key-pass env:OPENGITLITE_LOCAL_SIGN_PASSWORD `
        --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true `
        --v4-signing-enabled false --out $OutputApk $InputApk
    if ($LASTEXITCODE -ne 0) { throw "APK signing failed (exit $LASTEXITCODE)." }
} finally {
    Remove-Item Env:OPENGITLITE_LOCAL_SIGN_PASSWORD -ErrorAction SilentlyContinue
    $secret.Dispose()
}

& $Java -jar $ApkSigner verify $OutputApk
if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed (exit $LASTEXITCODE)." }
