# Loads .env fresh into this process and runs Spring Boot with file logging at target/backend.log.
$ErrorActionPreference = 'Stop'
$previousLocalEnvironment = @{}

function Set-LocalEnvironmentValue([string] $Name, [AllowNull()][string] $Value) {
    if (-not $previousLocalEnvironment.ContainsKey($Name)) {
        $previousLocalEnvironment[$Name] = [Environment]::GetEnvironmentVariable($Name, 'Process')
    }
    [Environment]::SetEnvironmentVariable($Name, $Value, 'Process')
}

Push-Location $PSScriptRoot
try {
    $envFile = Join-Path $PSScriptRoot '.env'
    if (-not (Test-Path $envFile)) {
        throw "Missing .env file at $envFile"
    }
    Get-Content $envFile | ForEach-Object {
        if ($_ -match '^\s*(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$') {
            $localKey = $matches[1]
            $localValue = $matches[2].Trim()
            if ($localValue.Length -ge 2 -and (
                    ($localValue.StartsWith('"') -and $localValue.EndsWith('"')) -or
                    ($localValue.StartsWith("'") -and $localValue.EndsWith("'")))) {
                $localValue = $localValue.Substring(1, $localValue.Length - 2)
            }
            Set-LocalEnvironmentValue $localKey $localValue
        }
    }
    if (-not $env:PAYZY_RECONCILIATION_ENABLED) {
        Set-LocalEnvironmentValue 'PAYZY_RECONCILIATION_ENABLED' 'false'
    }
    Set-LocalEnvironmentValue 'MAVEN_OPTS' "$env:MAVEN_OPTS -Xmx512m -XX:ActiveProcessorCount=2".Trim()
    Write-Host "PAYZY_ENABLED=$env:PAYZY_ENABLED  PAYZY_ADMIN_ONLY=$env:PAYZY_ADMIN_ONLY  PAYZY_TEST_MODE=$env:PAYZY_TEST_MODE  PAYZY_RECONCILIATION_ENABLED=$env:PAYZY_RECONCILIATION_ENABLED"
    Write-Host "PAYZY_CHECKOUT_URL=$env:PAYZY_CHECKOUT_URL"
    Write-Host "PAYZY_CHECKOUT_ALLOWED_HOSTS=$env:PAYZY_CHECKOUT_ALLOWED_HOSTS"
    Write-Host "PAYZY_STATUS_TEST_BASE_URL=$env:PAYZY_STATUS_TEST_BASE_URL"
    Write-Host "Log file: $(Join-Path $PSScriptRoot 'target\backend.log')"

    & .\mvnw.cmd spring-boot:run '-Dspring-boot.run.jvmArguments=-Xmx512m -XX:ActiveProcessorCount=2 -Duser.timezone=UTC' '-Dspring-boot.run.arguments=--logging.file.name=target/backend.log'
    if ($LASTEXITCODE -ne 0) { throw 'Backend did not exit successfully.' }
} finally {
    foreach ($localKey in $previousLocalEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($localKey, $previousLocalEnvironment[$localKey], 'Process')
    }
    Pop-Location
}
