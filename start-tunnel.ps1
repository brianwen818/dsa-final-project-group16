# 開啟 Cloudflare Tunnel，讓 https://ooo-search.com 指到這台電腦的 localhost:8080。
# token 從專案根目錄的 .env 讀取（TUNNEL_TOKEN=...，.env 不進 git），不會印在畫面上。
# 用法（在專案根目錄）：先在另一個視窗啟動網站（.\mvnw.cmd spring-boot:run），再執行
#   powershell -ExecutionPolicy Bypass -File .\start-tunnel.ps1
# 按 Ctrl+C 關閉通道。說明見 README 第 7 節「對外公開」。
$ErrorActionPreference = "Stop"

$envFile = Join-Path $PSScriptRoot ".env"
if (-not (Test-Path $envFile)) {
    Write-Error "找不到 .env。請在專案根目錄建立 .env，內容一行：TUNNEL_TOKEN=<Cloudflare 後台 Tunnels → ooo-search 的 Tunnel 令牌>"
}
$line = Get-Content $envFile -Encoding UTF8 | Where-Object { $_ -match '^\s*TUNNEL_TOKEN\s*=' } | Select-Object -First 1
$token = if ($line) { ($line -split '=', 2)[1].Trim().Trim('"') } else { "" }
if (-not $token) { Write-Error ".env 裡沒有 TUNNEL_TOKEN。" }

$cloudflared = (Get-Command cloudflared -ErrorAction SilentlyContinue).Source
if (-not $cloudflared) { $cloudflared = "C:\Program Files (x86)\cloudflared\cloudflared.exe" }
if (-not (Test-Path $cloudflared)) {
    Write-Error "找不到 cloudflared。請先執行：winget install --id Cloudflare.cloudflared"
}

try {
    Invoke-WebRequest -UseBasicParsing -TimeoutSec 5 http://localhost:8080/ | Out-Null
} catch {
    Write-Warning "localhost:8080 沒有回應：網站還沒啟動的話，訪客會看到錯誤頁。請在另一個視窗執行 .\mvnw.cmd spring-boot:run"
}

Write-Host "開啟通道中… 看到 Registered tunnel connection 後，https://ooo-search.com 就連得到了。按 Ctrl+C 關閉。"
$env:TUNNEL_TOKEN = $token   # cloudflared 會讀這個環境變數，token 不會出現在指令列或畫面上
& $cloudflared tunnel --no-autoupdate run
