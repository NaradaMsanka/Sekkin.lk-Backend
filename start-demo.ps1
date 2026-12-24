# Run from PowerShell. Demo data disappears when the backend process stops.
$ErrorActionPreference = 'Stop'
# A previous normal run in this terminal may have loaded hosted-service settings.
# Override them only for the demo, then restore the terminal's original values.
$demoOverrides = @{
    SPRING_DATASOURCE_URL = 'jdbc:h2:mem:sekkin_demo;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE'
    SPRING_DATASOURCE_USERNAME = 'sa'
    SPRING_DATASOURCE_PASSWORD = ''
    SPRING_DATASOURCE_DRIVER_CLASS_NAME = 'org.h2.Driver'
    SPRING_JPA_HIBERNATE_DDL_AUTO = 'create-drop'
    SPRING_JPA_DATABASE_PLATFORM = 'org.hibernate.dialect.H2Dialect'
    SPRING_JPA_PROPERTIES_HIBERNATE_DIALECT = 'org.hibernate.dialect.H2Dialect'
    JPA_DDL_AUTO = 'create-drop'
    SPRING_PROFILES_ACTIVE = 'demo,local-admin-bootstrap'
    SPRING_PROFILES_INCLUDE = $null
    SPRING_CONFIG_LOCATION = $null
    SPRING_CONFIG_ADDITIONAL_LOCATION = $null
    SPRING_CONFIG_IMPORT = $null
    SPRING_APPLICATION_JSON = $null
    SERVER_ADDRESS = '127.0.0.1'
    SERVER_PORT = '8080'
    PORT = '8080'
    CHECKOUT_ENABLED = 'true'
    PAYZY_ENABLED = 'false'
    PAYZY_RECONCILIATION_ENABLED = 'false'
    PAYZY_SHOP_SECRET = ''
    PAYHERE_ENABLED = 'false'
    PAYHERE_MERCHANT_SECRET = ''
    PASSWORD_RESET_ENABLED = 'false'
    SMTP_HOST = '127.0.0.1'
    SMTP_PORT = '1'
    SMTP_USERNAME = ''
    SMTP_PASSWORD = ''
    CLOUDINARY_CLOUD_NAME = ''
    CLOUDINARY_API_KEY = ''
    CLOUDINARY_API_SECRET = ''
}
$demoEnvironmentKeys = @('JWT_SECRET', 'BOOTSTRAP_ADMIN_EMAIL', 'BOOTSTRAP_ADMIN_PASSWORD', 'MAVEN_OPTS') + @($demoOverrides.Keys)
$previousDemoEnvironment = @{}
foreach ($demoKey in $demoEnvironmentKeys) {
    $previousDemoEnvironment[$demoKey] = [Environment]::GetEnvironmentVariable($demoKey, 'Process')
}

function New-DemoSecret {
    $demoBytes = New-Object byte[] 48
    $demoRandom = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $demoRandom.GetBytes($demoBytes) } finally { $demoRandom.Dispose() }
    return [Convert]::ToBase64String($demoBytes)
}

Push-Location $PSScriptRoot
try {
    foreach ($demoKey in $demoOverrides.Keys) {
        [Environment]::SetEnvironmentVariable($demoKey, $demoOverrides[$demoKey], 'Process')
    }
    $env:JWT_SECRET = New-DemoSecret
    $env:BOOTSTRAP_ADMIN_EMAIL = 'admin@sekkin.local'
    $env:BOOTSTRAP_ADMIN_PASSWORD = New-DemoSecret
    $env:MAVEN_OPTS = "$($previousDemoEnvironment['MAVEN_OPTS']) -Xmx512m -XX:ActiveProcessorCount=2".Trim()
    Write-Host 'Local demo API: http://localhost:8080'
    Write-Host "Demo admin email: $env:BOOTSTRAP_ADMIN_EMAIL"
    Write-Host "Temporary demo admin password: $env:BOOTSTRAP_ADMIN_PASSWORD"
    Write-Host 'Use this account at http://localhost:5173/login, then open /admin. Ctrl+C stops the backend.'
    # Command-line properties also beat relaxed environment aliases such as APP_PAYZY_ENABLED.
    $demoApplicationArguments = @(
        '--spring.profiles.active=demo,local-admin-bootstrap'
        '--spring.profiles.include='
        "--spring.datasource.url=$($demoOverrides['SPRING_DATASOURCE_URL'])"
        '--spring.datasource.username=sa'
        '--spring.datasource.password='
        '--spring.datasource.driver-class-name=org.h2.Driver'
        '--spring.jpa.hibernate.ddl-auto=create-drop'
        '--spring.jpa.database-platform=org.hibernate.dialect.H2Dialect'
        '--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect'
        '--server.address=127.0.0.1'
        '--server.port=8080'
        '--app.checkout.enabled=true'
        '--app.payzy.enabled=false'
        '--app.payzy.reconciliation-enabled=false'
        '--app.payhere.enabled=false'
        '--app.password-reset.enabled=false'
        '--spring.mail.host=127.0.0.1'
        '--spring.mail.port=1'
        '--cloudinary.cloud-name='
        '--cloudinary.api-key='
        '--cloudinary.api-secret='
    ) -join ' '
    & .\mvnw.cmd -Pdemo spring-boot:run '-Dspring-boot.run.profiles=demo,local-admin-bootstrap' '-Dspring-boot.run.jvmArguments=-Xmx512m -XX:ActiveProcessorCount=2' "-Dspring-boot.run.arguments=$demoApplicationArguments"
    if ($LASTEXITCODE -ne 0) { throw 'Demo backend did not exit successfully. Check the startup error above.' }
} finally {
    foreach ($demoKey in $demoEnvironmentKeys) {
        [Environment]::SetEnvironmentVariable($demoKey, $previousDemoEnvironment[$demoKey], 'Process')
    }
    Pop-Location
}
