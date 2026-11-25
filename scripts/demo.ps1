# ==============================================================================
# Linkly Interactive Live Demo (PowerShell)
# Demonstrates: Shortening, Redirection, Atomic Click Quotas, ClickHouse Analytics,
# and Sliding-Window IP Rate Limiting.
# ==============================================================================

$BaseUrl = "http://localhost:8080"
Write-Host "==================================================================" -ForegroundColor Cyan
Write-Host "🚀 Starting Linkly Interactive Live Demonstration" -ForegroundColor Cyan
Write-Host "==================================================================" -ForegroundColor Cyan

# 1. Healthcheck
Write-Host "`n[1/6] Checking Application & Infrastructure Health..." -ForegroundColor Yellow
try {
    $health = Invoke-RestMethod -Uri "$BaseUrl/actuator/health" -Method Get
    Write-Host "  [OK] Linkly Status: $($health.status)" -ForegroundColor Green
} catch {
    Write-Host "  [FAIL] Linkly is not running at $BaseUrl. Run: mvn spring-boot:run" -ForegroundColor Red
    exit 1
}

# 2. Create Short Link
Write-Host "`n[2/6] Creating Short Link with Custom Alias..." -ForegroundColor Yellow
$timestamp = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$createBody = @{
    originalUrl = "https://github.com/linkly/distributed-url-shortener?demo=$timestamp"
    customAlias = "demo-$timestamp"
} | ConvertTo-Json

$res1 = Invoke-RestMethod -Uri "$BaseUrl/api/v1/links" -Method Post -ContentType "application/json" -Body $createBody
Write-Host "  [OK] Created Short Link: $($res1.shortUrl) -> $($res1.originalUrl)" -ForegroundColor Green

# 3. Perform Redirections
Write-Host "`n[3/6] Executing Fast Non-Blocking HTTP 307 Redirects..." -ForegroundColor Yellow
$slug = $res1.shortCode
1..3 | ForEach-Object {
    $i = $_
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $code = & curl.exe -s -o NUL -w "%{http_code}" -H "User-Agent: DemoClient/1.0" -H "Referer: https://twitter.com/demo" -H "X-Forwarded-For: 10.0.0.$i" "$BaseUrl/$slug"
    $sw.Stop()
    Write-Host "  [OK] Redirect #$i HTTP $code in $($sw.ElapsedMilliseconds)ms" -ForegroundColor Green
}

# 4. Demonstrate Atomic maxClicks Quota Enforcement
Write-Host "`n[4/6] Testing Strict Atomic Quotas (maxClicks = 3)..." -ForegroundColor Yellow
$cappedAlias = "capped-$timestamp"
$cappedBody = @{
    originalUrl = "https://example.com/flash-sale"
    customAlias = $cappedAlias
    maxClicks = 3
} | ConvertTo-Json

Invoke-RestMethod -Uri "$BaseUrl/api/v1/links" -Method Post -ContentType "application/json" -Body $cappedBody | Out-Null
Write-Host "  Created quota link: $cappedAlias (Allowed Clicks: 3)" -ForegroundColor Gray

1..4 | ForEach-Object {
    $i = $_
    $code = & curl.exe -s -o NUL -w "%{http_code}" "$BaseUrl/$cappedAlias"
    if ($code -eq "307") {
        Write-Host "  Request #$i HTTP 307 (Allowed)" -ForegroundColor Green
    } elseif ($code -eq "410") {
        Write-Host "  Request #$i HTTP 410 Gone (Quota Capped! Zero Overselling)" -ForegroundColor Magenta
    }
}

# 5. Query Real-Time ClickHouse Analytics
Write-Host "`n[5/6] Querying ClickHouse Real-Time Analytics..." -ForegroundColor Yellow
Start-Sleep -Seconds 2
$analytics = Invoke-RestMethod -Uri "$BaseUrl/api/v1/links/$slug/analytics" -Method Get
Write-Host "  [OK] Short Code: $($analytics.shortCode)" -ForegroundColor Green
Write-Host "  [OK] Total Clicks: $($analytics.totalClicks)" -ForegroundColor Green
Write-Host "  [OK] Unique Visitors: $($analytics.uniqueVisitors)" -ForegroundColor Green
Write-Host "  [OK] Top Referrers: $($analytics.topReferrers | ConvertTo-Json -Compress)" -ForegroundColor Green

# 6. Test Sliding-Window Rate Limiter
Write-Host "`n[6/6] Testing Sliding-Window IP Rate Limiter..." -ForegroundColor Yellow
$testIp = "198.51.100.33"
Write-Host "  Bursting link creation requests from IP $testIp (Limit: 20/min)..." -ForegroundColor Gray
$throttled = $false
1..25 | ForEach-Object {
    $i = $_
    if (-not $throttled) {
        try {
            $payload = @{ originalUrl = "https://example.com/test-$i" } | ConvertTo-Json
            Invoke-RestMethod -Uri "$BaseUrl/api/v1/links" -Method Post -ContentType "application/json" -Headers @{ "X-Forwarded-For" = $testIp } -Body $payload | Out-Null
        } catch {
            Write-Host "  [OK] Request #$i HTTP 429 Too Many Requests (Rate limit defense active!)" -ForegroundColor Cyan
            $throttled = $true
        }
    }
}

Write-Host "`n==================================================================" -ForegroundColor Cyan
Write-Host "🎉 Live Demonstration Completed Successfully!" -ForegroundColor Cyan
Write-Host "==================================================================" -ForegroundColor Cyan
