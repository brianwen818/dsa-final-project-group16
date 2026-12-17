package com.group16.ooosearch.web.service;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.model.WebPage;
import com.group16.ooosearch.search.QueryScope;
import com.group16.ooosearch.tree.SiteResult;
import com.group16.ooosearch.tree.SiteResults;
import com.group16.ooosearch.tree.WebNode;
import com.group16.ooosearch.tree.WebTree;
import com.group16.ooosearch.web.dto.SearchApiModels.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 網站的搜尋服務：在搜尋引擎外面加上排隊、合併重複查詢、結果快取與進度回報，讓網站經得起任意輸入與多人同時使用。
 *
 * <ul>
 *   <li><b>排隊（Queue，先進先出）</b>：搜尋引擎內部有狀態（網頁快取、連線間隔、上一輪擴充詞），不能兩個查詢同時跑，
 *       所以只用一個工作執行緒依序處理；最多 {@value #MAX_WAITING} 個查詢排隊，再多就請使用者稍後再試。</li>
 *   <li><b>合併重複查詢</b>：同一個查詢（清理後、不分大小寫）正在排隊或搜尋時，後來的請求直接等同一份結果。</li>
 *   <li><b>LRU 快取</b>：最近 {@value #CACHE_SIZE} 個查詢的結果留在記憶體（LinkedHashMap 依存取順序，滿了丟掉最久沒用的）。
 *       因時間上限而不完整的結果不快取，下次會用已存的網頁重新搜尋。</li>
 *   <li><b>不讓瀏覽器空等</b>：{@link #searchOrWait} 最多等一小段時間；還沒好就回傳進度，前端再問一次。</li>
 *   <li><b>取消</b>（2026-12-14）：使用者反悔時呼叫 {@link #cancel}。排隊中的查詢直接從佇列拿掉；正在搜尋的
 *       讓引擎提早收尾（不快取），工作執行緒馬上空出來給下一個查詢。同一個查詢還有其他人在等時不取消。</li>
 * </ul>
 */
@Service
public class SearchService {
    public static final int MAX_WAITING = 8;
    public static final int CACHE_SIZE = 100;
    /**
     * 首頁卡片的存檔多久算過期（2026-12-17）：網站啟動時，存檔超過這個時間（或還沒存過）的卡片會在背景重搜。
     * 重搜完成前照常回傳舊的結果。
     */
    public static final Duration CARD_MAX_AGE = Duration.ofDays(3);
    private static final int PROGRESS_LINES = 6;
    /** 網頁最上方「最相關的回答」顯示幾段。 */
    private static final int BEST_ANSWERS = 3;
    /**
     * 使用者可以選的搜尋時間上限範圍（秒）。最多 60 秒（2026-12-14，原本 300）：只有一個工作執行緒，
     * 一個人選 5 分鐘，排在後面的人就要多等 5 分鐘；Demo 時多人同時使用，不讓單一查詢佔太久。
     * 伺服器這裡也要限制，不能只靠網頁選單（網址的 budget 參數可以自己改）。
     */
    public static final int MIN_BUDGET_SECONDS = 15;
    public static final int MAX_BUDGET_SECONDS = 60;
    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    /** 搜尋結果或「還在處理」的其中一個。 */
    public record Outcome(SearchResponseDto result, PendingDto pending) {
        public boolean isDone() {
            return result != null;
        }
    }

    /** 查詢太長（網頁會放出對應的必殺技）。 */
    public static class TooLongException extends IllegalArgumentException {
        public TooLongException(String message) {
            super(message);
        }
    }

    /** 排隊人數已滿。 */
    public static class BusyException extends RuntimeException {
        public BusyException(String message) {
            super(message);
        }
    }

    /** 正在等的那一次搜尋已經被取消（前端收到後重新問一次，就會開始新的搜尋）。 */
    public static class CancelledException extends RuntimeException {
        public CancelledException(String message) {
            super(message);
        }
    }

    /** 前端每 2～3 秒問一次進度；超過這個時間沒再問的使用者視為已經離開，不再擋住取消。 */
    static final long WAITER_TIMEOUT_MILLIS = 15_000;
    /**
     * 網站「輸入語言」選單可選的語言（Wikidata 語言代碼，2026-12-17）。不在清單裡、auto、zh 都當作自動判斷（null）。
     * 選了語言時，快取與合併相同查詢的 key 會帶上語言：同一個詞在不同語言可能是不同意思。
     */
    public static final java.util.Set<String> INPUT_LANGUAGES = java.util.Set.of("en", "ja", "ko", "ru", "fr", "de", "es");

    /** 把網址參數換成引擎用的輸入語言；自動判斷時回傳 null。 */
    public static String normalizeLanguage(String raw) {
        if (raw == null) {
            return null;
        }
        String lang = raw.strip().toLowerCase(Locale.ROOT);
        return INPUT_LANGUAGES.contains(lang) ? lang : null;
    }

    private static String key(String query, String language) {
        String key = query.toLowerCase(Locale.ROOT);
        return language == null ? key : key + "\u0001" + language;
    }

    private final class Job {
        final String query;
        final long seq;
        /** 這次搜尋的時間上限；null 表示用引擎原本的設定。 */
        final Duration budget;
        /** 使用者選的輸入語言；null 表示自動判斷。 */
        final String language;
        final CompletableFuture<SearchResponseDto> future = new CompletableFuture<>();
        final Deque<String> progress = new ConcurrentLinkedDeque<>();
        volatile long startedAt = 0;
        /** 正在等這個查詢的瀏覽器（前端產生的隨機 id）→ 最後一次來問進度的時間。 */
        final Map<String, Long> waiters = new ConcurrentHashMap<>();
        volatile boolean cancelled = false;
        /** 放進工作佇列的那個 Runnable（排隊中取消時用來從佇列拿掉）。 */
        volatile Runnable task;

        /** 除了 except 之外，最近還有來問進度的使用者嗎。 */
        boolean hasOtherWaiters(String except) {
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Long> e : waiters.entrySet()) {
                if (!e.getKey().equals(except) && now - e.getValue() <= WAITER_TIMEOUT_MILLIS) {
                    return true;
                }
            }
            return false;
        }

        Job(String query, long seq, Duration budget, String language) {
            this.query = query;
            this.seq = seq;
            this.budget = budget;
            this.language = language;
        }

        void addProgress(String message) {
            progress.addLast(message);
            while (progress.size() > PROGRESS_LINES) {
                progress.pollFirst();
            }
        }

        PendingDto pending() {
            boolean running = startedAt > 0;
            int position = 0;
            if (!running) {
                for (Job other : jobs.values()) {
                    if (other.seq < seq) { // 前面的查詢（包含正在跑的那一個）
                        position++;
                    }
                }
            }
            long elapsed = running ? System.currentTimeMillis() - startedAt : 0;
            return new PendingDto(running ? "running" : "queued", query, position, elapsed, List.copyOf(progress));
        }
    }

    private final SearchEngine searchEngine;
    /** 使用者沒有指定時的時間上限（application.properties 的 ooo.search.time-budget-seconds）；測試用建構子為 null。 */
    private final Duration defaultBudget;
    private final Map<String, SearchResponseDto> responseCache =
            Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, SearchResponseDto> eldest) {
                    return size() > CACHE_SIZE;
                }
            });
    /** 首頁卡片搜尋結果的硬碟存檔（網站重開後讀回 responseCache）；測試用建構子預設為 null（不存檔）。 */
    private final ResultStore store;
    /** 首頁卡片的查詢（「試試看」與組合卡片，index.html 的 data-q），只有這些會存檔。 */
    private final List<String> cardQueries;
    private final Set<String> cardKeys = new HashSet<>();
    private final Clock clock;
    /** 啟動時背景重搜過期卡片的進度；沒有要重搜時是已完成的 future（測試用來等它結束）。 */
    private volatile CompletableFuture<Void> cardRefresh = CompletableFuture.completedFuture(null);
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(MAX_WAITING), runnable -> {
                Thread t = new Thread(runnable, "ooo-search-worker");
                t.setDaemon(true);
                return t;
            });

    @Autowired
    public SearchService(@Value("${ooo.search.use-fake:false}") boolean useFake,
                         @Value("${ooo.search.time-budget-seconds:60}") long timeBudgetSeconds,
                         @Value("${ooo.search.result-cache-dir:data/result-cache}") String resultCacheDir)
            throws IOException {
        this.defaultBudget = Duration.ofSeconds(clampBudget((int) Math.min(Integer.MAX_VALUE, timeBudgetSeconds)));
        this.searchEngine = useFake ? new FakeSearchEngine()
                : RealSearchEngine.createDefault().withTimeBudget(defaultBudget);
        // 用假引擎開發前端時不讀寫存檔，免得假結果混進正式的存檔
        this.store = useFake || resultCacheDir == null || resultCacheDir.isBlank() ? null
                : new ResultStore(Path.of(resultCacheDir));
        this.cardQueries = store == null ? List.of() : homepageCardQueries();
        this.clock = Clock.systemDefaultZone();
        cardQueries.forEach(q -> cardKeys.add(key(QueryScope.clean(q), null)));
        loadStoredCards();
    }

    public SearchService(SearchEngine searchEngine) {
        this(searchEngine, null, List.of(), Clock.systemDefaultZone());
    }

    /**
     * 測試用：store 不為 null 時，cards 裡的查詢搜完會存檔；建立時讀回存檔，過期（{@link #CARD_MAX_AGE}）
     * 或沒存過的卡片在背景重搜。clock 用來控制「現在幾點」。
     */
    public SearchService(SearchEngine searchEngine, ResultStore store, List<String> cards, Clock clock) {
        this.searchEngine = Objects.requireNonNull(searchEngine, "searchEngine must not be null");
        this.defaultBudget = null;
        this.store = store;
        this.cardQueries = store == null ? List.of() : List.copyOf(cards);
        this.clock = clock;
        cardQueries.forEach(q -> cardKeys.add(key(QueryScope.clean(q), null)));
        loadStoredCards();
    }

    /** 首頁 index.html 裡所有 data-q（「試試看」與組合卡片）；讀不到時回傳空清單（只是不存檔）。 */
    static List<String> homepageCardQueries() {
        try (java.io.InputStream in = SearchService.class.getResourceAsStream("/static/index.html")) {
            if (in == null) {
                return List.of();
            }
            String html = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            Set<String> queries = new LinkedHashSet<>();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("data-q=\"([^\"]+)\"").matcher(html);
            while (m.find()) {
                String q = m.group(1).replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<")
                        .replace("&gt;", ">").replace("&amp;", "&").strip();
                if (!q.isEmpty()) {
                    queries.add(q);
                }
            }
            return List.copyOf(queries);
        } catch (IOException e) {
            log.warn("讀不到首頁卡片清單：{}", e.toString());
            return List.of();
        }
    }

    /**
     * 網站啟動時：讀回首頁卡片的存檔放進記憶體快取；不是卡片的舊存檔刪掉。
     * 存檔超過 {@link #CARD_MAX_AGE}（或還沒存過）的卡片，在背景一張一張重搜（重搜完成前照常回傳舊結果）。
     */
    private void loadStoredCards() {
        if (store == null || cardQueries.isEmpty()) {
            return;
        }
        Map<String, ResultStore.Stored> stored = store.load(cardKeys::contains);
        Instant now = clock.instant();
        List<String> refresh = new ArrayList<>();
        for (String query : cardQueries) {
            ResultStore.Stored s = stored.get(key(QueryScope.clean(query), null));
            if (s != null) {
                responseCache.put(key(QueryScope.clean(query), null), s.response());
            }
            if (s == null || Duration.between(s.savedAt(), now).compareTo(CARD_MAX_AGE) > 0) {
                refresh.add(query);
            }
        }
        log.info("首頁卡片：讀回 {} 張存檔，{} 張過期或沒存過，背景重搜", stored.size(), refresh.size());
        if (!refresh.isEmpty()) {
            CompletableFuture<Void> done = new CompletableFuture<>();
            cardRefresh = done;
            Thread t = new Thread(() -> {
                try {
                    refresh.forEach(this::refreshCard);
                } finally {
                    done.complete(null);
                }
            }, "ooo-card-refresh");
            t.setDaemon(true);
            t.start();
        }
    }

    /**
     * 重搜一張卡片（不看記憶體快取，舊結果照常給使用者用）。一次只排一個，所以最多只佔排隊 1 個位置；
     * 排隊滿了就等一下再試。這張卡片剛好有人在搜時，直接等那一次的結果。
     */
    private void refreshCard(String query) {
        String clean = QueryScope.clean(query);
        String key = key(clean, null);
        for (int attempt = 0; attempt < 30; attempt++) {
            try {
                Job job = jobs.computeIfAbsent(key, k -> submit(k, clean, defaultBudget, null));
                job.future.get(); // 搜完時 run() 會更新記憶體快取與存檔（時間到的部分結果不存，下次啟動再重搜）
                return;
            } catch (BusyException e) {
                sleepQuietly(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException | CancellationException e) {
                log.warn("重搜首頁卡片「{}」失敗：{}", clean, e.toString());
                return;
            }
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 測試用：等啟動時的背景重搜結束。 */
    public CompletableFuture<Void> cardRefresh() {
        return cardRefresh;
    }

    /** 把使用者指定的時間上限限制在 MIN_BUDGET_SECONDS～MAX_BUDGET_SECONDS 秒。 */
    public static int clampBudget(int seconds) {
        return Math.max(MIN_BUDGET_SECONDS, Math.min(MAX_BUDGET_SECONDS, seconds));
    }

    /** 同步搜尋：一直等到結果出來（命令列與測試用）。 */
    public SearchResponseDto search(String rawQuery) {
        Outcome outcome = searchOrWait(rawQuery, null);
        return outcome.result();
    }

    /**
     * 搜尋；結果在 wait 之內出來就回傳結果，否則回傳目前進度（wait 為 null 表示一直等）。
     *
     * @throws IllegalArgumentException 查詢是空的或太長
     * @throws BusyException            排隊人數已滿
     */
    public Outcome searchOrWait(String rawQuery, Duration wait) {
        return searchOrWait(rawQuery, wait, null);
    }

    /**
     * 同上，budgetSeconds 是使用者在首頁選的搜尋時間上限（秒，超出範圍會被限制；null 用預設值）。
     * 同一個查詢已經在跑時沿用那一次的上限。
     */
    public Outcome searchOrWait(String rawQuery, Duration wait, Integer budgetSeconds) {
        return searchOrWait(rawQuery, wait, budgetSeconds, null);
    }

    /**
     * 同上，clientId 是瀏覽器產生的隨機 id：記下誰在等這個查詢，取消時才知道是否還有別人在等
     * （null 表示不記錄，例如命令列與測試）。
     *
     * @throws CancelledException 等的這一次搜尋在等待中被取消
     */
    public Outcome searchOrWait(String rawQuery, Duration wait, Integer budgetSeconds, String clientId) {
        return searchOrWait(rawQuery, wait, budgetSeconds, clientId, null);
    }

    /** 同上，language 是網站「輸入語言」選單的值（見 {@link #normalizeLanguage}；null 為自動判斷）。 */
    public Outcome searchOrWait(String rawQuery, Duration wait, Integer budgetSeconds, String clientId,
                                String language) {
        String lang = normalizeLanguage(language);
        if (QueryScope.isTooLong(rawQuery)) {
            throw new TooLongException("查詢太長了，請縮短到 " + QueryScope.MAX_QUERY_LENGTH + " 個字以內");
        }
        String query = QueryScope.clean(rawQuery);
        if (query.isEmpty()) {
            throw new IllegalArgumentException("請輸入搜尋關鍵字");
        }
        String key = key(query, lang);

        SearchResponseDto cached = responseCache.get(key);
        if (cached != null) {
            return new Outcome(cached.fromCacheCopy(), null);
        }

        Duration budget = budgetSeconds == null ? defaultBudget : Duration.ofSeconds(clampBudget(budgetSeconds));
        Job job = jobs.computeIfAbsent(key, k -> submit(k, query, budget, lang));
        if (clientId != null && !clientId.isBlank()) {
            job.waiters.put(clientId, System.currentTimeMillis());
        }
        try {
            SearchResponseDto result = wait == null ? job.future.get()
                    : job.future.get(Math.max(1, wait.toMillis()), TimeUnit.MILLISECONDS);
            return new Outcome(result, null);
        } catch (TimeoutException e) {
            return new Outcome(null, job.pending());
        } catch (CancellationException e) {
            throw new CancelledException("這個搜尋已經取消");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("搜尋被中斷", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("搜尋失敗", e.getCause());
        }
    }

    private Job submit(String key, String query, Duration budget, String language) {
        Job job = new Job(query, sequence.incrementAndGet(), budget, language);
        job.addProgress("排隊中…");
        job.task = () -> run(key, job);
        try {
            worker.execute(job.task);
        } catch (RejectedExecutionException e) {
            throw new BusyException("目前搜尋的人太多了，請稍後再試");
        }
        return job;
    }

    /**
     * 使用者反悔，不要這個查詢了。clientId 是 {@link #searchOrWait} 收過的同一個 id。
     * 同一個查詢最近還有其他人在等時不取消（只把這個人從等待名單拿掉）。
     *
     * @return true：真的取消了（排隊中的已移出佇列，正在搜尋的會在下一個檢查點停下）；
     *         false：查詢不存在、已經搜完，或還有別人在等
     */
    public boolean cancel(String rawQuery, String clientId) {
        return cancel(rawQuery, clientId, null);
    }

    /** 同上，language 要和搜尋時送的一樣（輸入語言是 key 的一部分）。 */
    public boolean cancel(String rawQuery, String clientId, String language) {
        if (rawQuery == null || QueryScope.isTooLong(rawQuery)) {
            return false;
        }
        String key = key(QueryScope.clean(rawQuery), normalizeLanguage(language));
        Job job = jobs.get(key);
        if (job == null) {
            return false;
        }
        if (clientId != null) {
            job.waiters.remove(clientId);
        }
        if (job.hasOtherWaiters(clientId)) {
            return false;
        }
        job.cancelled = true;
        jobs.remove(key, job); // 之後同一個查詢會開新的搜尋，不會接到這個被取消的
        boolean wasQueued = job.task != null && worker.remove(job.task);
        job.future.cancel(false);
        log.info("取消搜尋「{}」（{}）", job.query, wasQueued ? "排隊中" : "搜尋中");
        return true;
    }

    private void run(String key, Job job) {
        if (job.cancelled) { // 從佇列拿掉之前就輪到它了
            jobs.remove(key, job);
            return;
        }
        job.startedAt = System.currentTimeMillis();
        job.addProgress("開始搜尋「" + job.query + "」");
        try {
            if (searchEngine instanceof RealSearchEngine real) {
                real.onProgress(job::addProgress);
                real.cancelWhen(() -> job.cancelled); // 被取消時，引擎在下一個檢查點（爬網、擴充之間）停下
                if (job.budget != null) {
                    real.withTimeBudget(job.budget); // 搜尋一次只跑一個（單一 worker），直接換掉引擎的上限
                }
                real.withInputLanguage(job.language); // 每次都設定（null = 自動判斷），不沿用上一個人的選擇
            }
            SearchResponse response = searchEngine.search(job.query);
            if (job.cancelled) {
                return; // 提早收尾的結果不完整，不快取，也沒有人在等
            }
            SearchResponseDto dto = mapToDto(job.query, response, System.currentTimeMillis() - job.startedAt);
            if (!dto.partial()) {
                responseCache.put(key, dto);
                if (store != null && cardKeys.contains(key)) {
                    store.save(key, dto); // 首頁卡片：網站重開後也還在（ResultStore）
                }
            }
            job.future.complete(dto);
        } catch (CancellationException e) {
            log.info("搜尋「{}」已停止（使用者取消）", job.query);
            job.future.cancel(false);
        } catch (Throwable t) {
            if (job.cancelled) {
                log.info("搜尋「{}」取消後結束：{}", job.query, t.toString());
            } else {
                log.error("搜尋「{}」失敗", job.query, t);
            }
            job.future.completeExceptionally(t);
        } finally {
            if (searchEngine instanceof RealSearchEngine real) {
                real.onProgress(message -> { });
                real.cancelWhen(null);
            }
            jobs.remove(key, job);
        }
    }

    private volatile List<String> keywordOptions;

    /**
     * 搜尋框的輸入建議：關鍵字表（權重 &gt; 0）的名稱與同義詞表每行的第一個寫法（只讀一次）。
     * 讀檔失敗時回傳空清單，不影響搜尋。
     */
    public List<String> keywordOptions() {
        if (keywordOptions == null) {
            List<String> options = new ArrayList<>();
            try {
                for (Keyword k : com.group16.ooosearch.model.KeywordList.fromFile(RealSearchEngine.KEYWORDS_FILE)) {
                    if (k.getWeight() > 0) {
                        options.add(k.getName());
                    }
                }
                for (String line : java.nio.file.Files.readAllLines(RealSearchEngine.QUERY_SYNONYMS_FILE)) {
                    String t = line.strip();
                    if (!t.isEmpty() && !t.startsWith("#")) {
                        options.add(t.split("[|,，]")[0].strip());
                    }
                }
            } catch (IOException | RuntimeException e) {
                log.warn("無法載入搜尋建議：{}", e.getMessage());
            }
            keywordOptions = List.copyOf(new LinkedHashSet<>(options));
        }
        return keywordOptions;
    }

    /** 排隊中加上搜尋中的查詢數（health 檢查用）。 */
    public int activeJobs() {
        return jobs.size();
    }

    public void clearCache() {
        responseCache.clear();
    }

    @PreDestroy
    public void shutdown() {
        worker.shutdownNow();
    }

    private SearchResponseDto mapToDto(String query, SearchResponse response, long elapsedMs) {
        List<ExpandedKeywordDto> expandedDtos = new ArrayList<>();
        List<Keyword> expanded = response.getExpandedKeywords();
        if (expanded != null) {
            for (Keyword kw : expanded) {
                expandedDtos.add(new ExpandedKeywordDto(kw.getName(), roundTwoDecimals(kw.getWeight())));
            }
        }

        List<SiteResultDto> siteDtos = new ArrayList<>();
        List<SiteResult> sites = response.getResults();
        if (sites != null) {
            int rank = 1;
            for (SiteResult site : sites) {
                siteDtos.add(mapSiteResult(rank++, site, response));
            }
        }

        List<PassageDto> best = new ArrayList<>();
        for (Passage p : response.getBestPassages(BEST_ANSWERS)) {
            best.add(toDto(p));
        }
        List<PassageDto> bridge = new ArrayList<>();
        for (Passage p : response.getBridgePassages()) {
            bridge.add(toDto(p));
        }
        List<RelatedGroupDto> related = new ArrayList<>();
        for (SearchResponse.RelatedGroup g : response.getRelatedGroups()) {
            List<PassageDto> ps = new ArrayList<>();
            g.passages().forEach(p -> ps.add(toDto(p)));
            List<String> marks = new ArrayList<>(g.forms());
            related.add(new RelatedGroupDto(g.term(), g.reason(), marks, ps));
        }
        // 假面騎士備援：OOO 裡找不到時，和假面騎士（整個系列）有關的網站與段落
        List<PassageDto> franchiseBest = new ArrayList<>();
        List<SiteResultDto> franchiseSites = new ArrayList<>();
        SearchResponse franchise = response.getFranchise();
        if (franchise != null) {
            franchise.getBestPassages(BEST_ANSWERS).forEach(p -> franchiseBest.add(toDto(p)));
            int rank = 1;
            for (SiteResult site : franchise.getResults()) {
                if (SiteResults.isScorable(site) && site.getTotalScore() > 0) {
                    franchiseSites.add(mapSiteResult(rank++, site, franchise));
                }
            }
        }
        // 攻擊字串、注入、髒話：引擎已把查詢換成「（已隱藏）」，網頁上不再顯示原字
        String shownQuery = RealSearchEngine.HIDDEN_QUERY.equals(response.getQuery()) ? response.getQuery() : query;
        return new SearchResponseDto(shownQuery, elapsedMs, false, expandedDtos, siteDtos,
                response.getNotes(), response.getSuggestions(), response.getHighlightTerms(), response.isPartial(),
                best, response.getFailure(), response.getBridgeNote(), bridge, response.getRelatedNote(), related,
                franchise == null ? null : response.getFranchiseNote(), franchiseBest, franchiseSites);
    }

    private SiteResultDto mapSiteResult(int rank, SiteResult site, SearchResponse response) {
        String rootUrl = site.getRootUrl();
        double totalScore = site.getTotalScore();
        boolean scorable = SiteResults.isScorable(site);
        WebTree tree = site.getTree();

        String title = rootUrl;
        Map<String, Integer> aggregatedCounts = new LinkedHashMap<>();
        TreeNodeDto treeDto = null;

        if (tree != null && tree.getRoot() != null) {
            WebNode root = tree.getRoot();
            if (root.getWebPage() != null && !root.getWebPage().getTitle().isBlank()) {
                title = root.getWebPage().getTitle();
            }
            treeDto = mapTreeNode(root, aggregatedCounts);
        }

        List<Passage> rawPassages = response.getPassages(rootUrl);
        List<PassageDto> passageDtos = new ArrayList<>();
        if (rawPassages != null) {
            for (Passage p : rawPassages) {
                passageDtos.add(toDto(p));
            }
        }

        return new SiteResultDto(
                rank,
                title,
                rootUrl,
                roundTwoDecimals(totalScore),
                scorable,
                aggregatedCounts,
                passageDtos,
                treeDto
        );
    }

    private PassageDto toDto(Passage p) {
        String imageUrl = p.hasImage() ? p.imageUrl() : safeString(p.sectionImageUrl());
        return new PassageDto(
                safeString(p.text()),
                safeString(p.headingText()),
                safeString(p.anchorUrl()),
                safeString(p.pageTitle()),
                roundTwoDecimals(p.score()),
                p.queryCount(),
                p.tags(),
                imageUrl,
                safeString(p.imageSource()),
                safeString(p.imageSourceUrl()));
    }

    private TreeNodeDto mapTreeNode(WebNode node, Map<String, Integer> siteTotals) {
        WebPage page = node.getWebPage();
        String url = page != null ? safeString(page.getUrl()) : "";
        String title = (page != null && !page.getTitle().isBlank()) ? page.getTitle() : url;

        double pageScore = 0.0;
        Map<String, Integer> nodeCounts = new LinkedHashMap<>();
        if (node.getPageResult() != null) {
            pageScore = node.getPageResult().getScore();
            Map<String, Integer> rawCounts = node.getPageResult().getKeywordCounts();
            if (rawCounts != null) {
                rawCounts.forEach((k, v) -> {
                    if (v != null && v > 0) {
                        nodeCounts.put(k, v);
                        siteTotals.merge(k, v, Integer::sum);
                    }
                });
            }
        }

        List<TreeNodeDto> childDtos = new ArrayList<>();
        for (WebNode child : node.getChildren()) {
            childDtos.add(mapTreeNode(child, siteTotals));
        }

        return new TreeNodeDto(
                title,
                url,
                roundTwoDecimals(pageScore),
                roundTwoDecimals(node.getNodeScore()),
                node.getDepth(),
                nodeCounts,
                childDtos
        );
    }

    private static String safeString(String s) {
        return s == null ? "" : s;
    }

    private static double roundTwoDecimals(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}