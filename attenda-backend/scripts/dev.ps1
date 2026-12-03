$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
if (-not $env:DB_URL) { $env:DB_URL = 'jdbc:postgresql://localhost:5432/attenda_dev' }
if (-not $env:DB_USER) { $env:DB_USER = 'attenda_app' }
if (-not $env:DB_PASSWORD) {
    $dbSecret = Read-Host '自分のPCのattenda_app用DBパスワード' -AsSecureString
    $env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', $dbSecret).Password
}
if (-not $env:ATTENDA_DEV_PASSWORD) {
    $devSecret = Read-Host '架空アカウントに設定する検証用パスワード（12文字以上）' -AsSecureString
    $env:ATTENDA_DEV_PASSWORD = [System.Net.NetworkCredential]::new('', $devSecret).Password
}
if ($env:ATTENDA_DEV_PASSWORD.Length -lt 12 -or [Text.Encoding]::UTF8.GetByteCount($env:ATTENDA_DEV_PASSWORD) -gt 72) { throw '検証用パスワードは12文字以上・UTF-8で72バイト以内で設定してください。' }
$env:SPRING_PROFILES_ACTIVE = 'dev'
& .\mvnw.cmd spring-boot:run
exit $LASTEXITCODE
