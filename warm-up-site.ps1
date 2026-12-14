# 預熱網站：把首頁「試試看」、組合卡片與 data/demo-queries.txt 的查詢，透過網站的 API 依序搜一次。
# 搜完的結果留在網站的記憶體快取（SearchService 的 LRU，100 筆），Demo 時點卡片就馬上有結果；
# 抓過的網頁也會存進 data/cache。伺服器重開會清掉記憶體快取，所以每次重開網站後都要再跑一次。
#
# 用法（在專案根目錄，網站要先啟動：.\mvnw.cmd spring-boot:run）：
#   powershell -ExecutionPolicy Bypass -File .\warm-up-site.ps1              # 全部（約 40 個查詢，新詞每個最多 1 分鐘）
#   powershell -ExecutionPolicy Bypass -File .\warm-up-site.ps1 -CardsOnly   # 只預熱首頁卡片（比較快）
# 參數：-BaseUrl（預設 http://localhost:8080）、-Budget（每個查詢的時間上限秒數，預設 60，伺服器最多 60）
# 一次只送一個查詢、等它搜完才送下一個，不會塞滿排隊（最多 8 個）；網站忙碌（503）時會等一下再試。
param(
    [string]$BaseUrl = "http://localhost:8080",
    [int]$Budget = 60,
    [switch]$CardsOnly
)
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

function Read-Utf8([string]$path) {
    return [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8)
}

# 1. 查詢清單：首頁卡片（index.html 的 data-q）在前，再來是 data/demo-queries.txt；不分大小寫去重
$queries = New-Object System.Collections.Generic.List[string]
$seen = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)
$html = Read-Utf8 (Join-Path $PSScriptRoot "src\main\resources\static\index.html")
foreach ($m in [regex]::Matches($html, 'data-q="([^"]+)"')) {
    $q = [System.Net.WebUtility]::HtmlDecode($m.Groups[1].Value).Trim()
    if ($q -and $seen.Add($q)) { $queries.Add($q) }
}
$cardCount = $queries.Count
if (-not $CardsOnly) {
    $lines = (Read-Utf8 (Join-Path $PSScriptRoot "data\demo-queries.txt")) -split "`r?`n"
    foreach ($line in $lines) {
        $q = $line.Trim()
        if ($q -and -not $q.StartsWith("#") -and $seen.Add($q)) { $queries.Add($q) }
    }
}

# 2. 網站要先開著
try {
    Invoke-WebRequest -UseBasicParsing -TimeoutSec 5 "$BaseUrl/api/health" | Out-Null
} catch {
    Write-Error "$BaseUrl 沒有回應。請先在另一個視窗執行 .\mvnw.cmd spring-boot:run，等它啟動完成再跑這支腳本。"
}

$cid = "warmup-" + [guid]::NewGuid().ToString("N").Substring(0, 12)
Write-Host ("預熱 {0} 個查詢（首頁卡片 {1} 個），每個最多 {2} 秒" -f $queries.Count, $cardCount, $Budget)

function Get-Status($err) {
    if ($err.Exception.Response) { return [int]$err.Exception.Response.StatusCode }
    return 0
}

# 3. 依序搜尋：200 = 搜完（或本來就在快取）；202 = 還在搜（伺服器每次最多等 2 秒），同一個網址再問一次
$all = [System.Diagnostics.Stopwatch]::StartNew()
$ok = 0; $failed = @()
for ($i = 0; $i -lt $queries.Count; $i++) {
    $q = $queries[$i]
    $url = "{0}/api/search?q={1}&budget={2}&cid={3}" -f $BaseUrl, [uri]::EscapeDataString($q), $Budget, $cid
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $status = "逾時"
    while ($sw.Elapsed.TotalSeconds -lt ($Budget + 120)) {
        try {
            $r = Invoke-WebRequest -UseBasicParsing -TimeoutSec 30 $url
            if ($r.StatusCode -eq 200) {
                $body = [System.Text.Encoding]::UTF8.GetString($r.RawContentStream.ToArray()) | ConvertFrom-Json
                $sites = @($body.results).Count
                if ($body.failure) { $status = "完成（輸入被攔下或找不到：$($body.failure)）" }
                elseif ($body.fromCache -and $sw.Elapsed.TotalSeconds -lt 3) { $status = "已在快取（$sites 個網站）" }
                else { $status = "完成（$sites 個網站）" }
                $ok++
                break
            }
            Start-Sleep -Milliseconds 500 # 202：還在搜
        } catch {
            $code = Get-Status $_
            if ($code -eq 503) { Start-Sleep -Seconds 5; continue }  # 網站忙碌（排隊滿了）：等一下再試
            $status = if ($code) { "失敗（HTTP $code）" } else { "失敗（$($_.Exception.Message)）" }
            break
        }
    }
    if (-not $status.StartsWith("完成") -and -not $status.StartsWith("已在")) { $failed += $q }
    Write-Host ("[{0,2}/{1}] {2}　{3}，{4:N0} 秒" -f ($i + 1), $queries.Count, $q, $status, $sw.Elapsed.TotalSeconds)
}

Write-Host ""
Write-Host ("完成 {0}/{1} 個，共 {2:N1} 分鐘" -f $ok, $queries.Count, $all.Elapsed.TotalMinutes)
if ($failed.Count) { Write-Host ("沒成功的查詢：" + ($failed -join "、") + "（可以再跑一次這支腳本）") }
