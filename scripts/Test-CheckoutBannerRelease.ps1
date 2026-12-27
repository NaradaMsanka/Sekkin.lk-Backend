param([string] $ApiBaseUrl = 'https://api.sekkin.lk')

$ErrorActionPreference = 'Stop'
$apiOrigin = $ApiBaseUrl.TrimEnd('/')
$failedChecks = 0

function Read-Route([string] $Path, [string] $Method = 'Get') {
    try {
        $response = Invoke-WebRequest -Uri "$apiOrigin$Path" -Method $Method -UseBasicParsing -TimeoutSec 30
        return @{ Status = [int]$response.StatusCode; Allow = $response.Headers['Allow']; Content = [string]$response.Content }
    } catch {
        if ($_.Exception.Response) {
            return @{ Status = [int]$_.Exception.Response.StatusCode; Allow = ''; Content = '' }
        }
        return @{ Status = 0; Allow = ''; Content = '' }
    }
}

# GET and OPTIONS only: never place orders, upload files or change server data.
$delivery = Read-Route '/api/store/delivery-fee'
Write-Output "GET /api/store/delivery-fee -> HTTP $($delivery.Status)"
if ($delivery.Status -ne 200) { $failedChecks++ }

$bankAvailability = Read-Route '/api/payments/bank-transfer/availability'
$bankAvailable = $false
try { $bankAvailable = ($bankAvailability.Content | ConvertFrom-Json).available -eq $true } catch { }
Write-Output "GET /api/payments/bank-transfer/availability -> HTTP $($bankAvailability.Status), available: $bankAvailable"
if ($bankAvailability.Status -ne 200 -or -not $bankAvailable) { $failedChecks++ }

$banners = Read-Route '/api/store/banners'
Write-Output "GET /api/store/banners -> HTTP $($banners.Status)"
if ($banners.Status -ne 200 -or -not $banners.Content.TrimStart().StartsWith('[')) { $failedChecks++ }

foreach ($route in @('/api/orders/direct/bank-transfer', '/api/orders/bank-transfer', '/api/admin/banners/upload')) {
    $result = Read-Route $route 'Options'
    Write-Output "OPTIONS $route -> HTTP $($result.Status), Allow: $($result.Allow)"
    if ($result.Status -ne 200 -or 'POST' -notin @($result.Allow -split ',' | ForEach-Object { $_.Trim() })) { $failedChecks++ }
}

if ($failedChecks -gt 0) {
    Write-Output 'Release check failed. Confirm the API destination, deployed backend revision and startup/migration logs. See docs/CHECKOUT_BANNERS_RELEASE.md.'
    exit 1
}
Write-Output 'Public banner access and route discovery passed. Authenticated checkout, database writes and image storage still require verification after release.'
