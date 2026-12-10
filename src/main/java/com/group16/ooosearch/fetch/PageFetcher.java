package com.group16.ooosearch.fetch;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import com.group16.ooosearch.model.WebPage;

/**
 * 抓取網頁。先查 PageCache，沒有快取才連線下載，下載後存入快取。
 * 同一個網站兩次連線之間至少間隔 minIntervalMillis，避免被封鎖；不同網站互不等待，可以同時抓（多執行緒安全）。
 * 下載失敗的網址記住 FAILURE_MEMORY_MILLIS，期間內再要求直接失敗，不再花一次連線逾時的時間；
 * 限速（429）與伺服器暫時忙碌（5xx）不記，呼叫端（例如 TaxonBridge）稍等重試仍然有用。
 */
public class PageFetcher {
    /** 依 Wikimedia 的 User-Agent 規範，附上專案網址作為聯絡方式。 */
    private static final String USER_AGENT =
            "Group16-OOO-Search/0.1 (https://github.com/brianwen818/Data-Structure-Final-Project---Group-16; course project)";
    /** 下載失敗的網址記住多久（毫秒）。 */
    static final long FAILURE_MEMORY_MILLIS = 10 * 60 * 1000L;

    private final PageCache cache;
    private final long minIntervalMillis;
    private final int timeoutMillis;
    /** 每個網站下一次可以連線的時間。 */
    private final Map<String, Long> nextSlot = new ConcurrentHashMap<>();
    /** 下載失敗的網址 → 失敗的時間。 */
    private final Map<String, Long> failedAt = new ConcurrentHashMap<>();

    public PageFetcher(PageCache cache) {
        this(cache, 500, 6000);
    }

    public PageFetcher(PageCache cache, long minIntervalMillis, int timeoutMillis) {
        this.cache = cache;
        this.minIntervalMillis = minIntervalMillis;
        this.timeoutMillis = timeoutMillis;
    }

    public WebPage fetch(String url) throws IOException {
        String html = fetchText(url);
        Document doc = Jsoup.parse(html, url);
        return new WebPage(url, doc.title(), html);
    }

    /** 取得網址回傳的原始內容（HTML、JSON 等），一樣會使用快取。 */
    public String fetchText(String url) throws IOException {
        Optional<String> cached = cache.get(url);
        return cached.isPresent() ? cached.get() : download(url);
    }

    private String download(String url) throws IOException {
        Long failed = failedAt.get(url);
        if (failed != null) {
            if (System.currentTimeMillis() - failed < FAILURE_MEMORY_MILLIS) {
                throw new IOException("最近抓取失敗過，暫時略過：" + url);
            }
            failedAt.remove(url, failed);
        }
        waitForSlot(hostOf(url));
        String body;
        try {
            body = Jsoup.connect(url)
                    .userAgent(USER_AGENT)
                    .timeout(timeoutMillis)
                    .ignoreContentType(true)
                    .maxBodySize(0)
                    .execute()
                    .body();
        } catch (IOException | RuntimeException e) {
            if (!isTemporary(e)) {
                failedAt.put(url, System.currentTimeMillis());
            }
            throw e;
        }
        cache.put(url, body);
        return body;
    }

    /** 預約這個網站的下一個連線時段（不同執行緒不會拿到同一個時段），再等到那個時間。 */
    private void waitForSlot(String host) throws IOException {
        if (minIntervalMillis <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long slot = nextSlot.compute(host, (h, next) -> Math.max(now, next == null ? now : next) + minIntervalMillis)
                - minIntervalMillis;
        long wait = slot - now;
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("等待下一次連線時被中斷", e);
            }
        }
    }

    /** 限速或伺服器暫時忙碌：稍後重試可能成功，不記成失敗。 */
    private static boolean isTemporary(Exception e) {
        return e instanceof HttpStatusException status
                && (status.getStatusCode() == 429 || status.getStatusCode() >= 500);
    }

    private static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? "" : host;
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
