param(
    [switch]$Initialize,
    [ValidatePattern('^attenda_presentation(_[0-9]+)?$')]
    [string]$Database = 'attenda_presentation',
    [string]$DbHost = 'localhost',
    [ValidateRange(1, 65535)][int]$DbPort = 5432,
    [string]$DbUser = 'attenda_app'
)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
$env:DB_URL = "jdbc:postgresql://${DbHost}:${DbPort}/$Database"
$env:DB_USER = $DbUser
Write-Host "DB: $DbHost / $DbPort / $Database ($DbUser)"
$secret = Read-Host 'PostgreSQL password' -AsSecureString
$env:DB_PASSWORD = [Net.NetworkCredential]::new('', $secret).Password
if ($Initialize) {
    Remove-Item Env:ATTENDA_DEV_PASSWORD -ErrorAction SilentlyContinue
    & .\scripts\dev.ps1
    exit $LASTEXITCODE
}
$env:SPRING_PROFILES_ACTIVE = 'presentation'
& .\mvnw.cmd spring-boot:run
exit $LASTEXITCODE
