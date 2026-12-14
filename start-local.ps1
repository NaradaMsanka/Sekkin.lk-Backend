# Loads .env fresh into this process and runs Spring Boot with file logging at target/backend.log.
$ErrorActionPreference = 'Stop'

Push-Location $PSScriptRoot
try {
    $envFile = Join-Path $PSScriptRoot '.env'
    if (-not (Test-Path $envFile)) {
        throw "Missing .env file at $envFile"
    }
    Get-Content $envFile | ForEach-Object {
        if ($_ -match '^\s*([^#\s=]+)\s*=\s*(.*)$') {
            [Environment]::SetEnvironmentVariable($matches[1], $matches[2].Trim(), 'Process')
        }
    }
    if (-not $env:PAYZY_RECONCILIATION_ENABLED) {
        [Environment]::SetEnvironmentVariable('PAYZY_RECONCILIATION_ENABLED', 'false', 'Process')
    }
    Write-Host "PAYZY_ENABLED=$env:PAYZY_ENABLED  PAYZY_ADMIN_ONLY=$env:PAYZY_ADMIN_ONLY  PAYZY_TEST_MODE=$env:PAYZY_TEST_MODE  PAYZY_RECONCILIATION_ENABLED=$env:PAYZY_RECONCILIATION_ENABLED"
    Write-Host "PAYZY_CHECKOUT_URL=$env:PAYZY_CHECKOUT_URL"
    Write-Host "PAYZY_CHECKOUT_ALLOWED_HOSTS=$env:PAYZY_CHECKOUT_ALLOWED_HOSTS"
    Write-Host "PAYZY_STATUS_TEST_BASE_URL=$env:PAYZY_STATUS_TEST_BASE_URL"
    Write-Host "Log file: $(Join-Path $PSScriptRoot 'target\backend.log')"

    & .\mvnw.cmd spring-boot:run '-Dspring-boot.run.jvmArguments=-Duser.timezone=UTC' '-Dspring-boot.run.arguments=--logging.file.name=target/backend.log'
    if ($LASTEXITCODE -ne 0) { throw 'Backend did not exit successfully.' }
} finally {
    Pop-Location
}
