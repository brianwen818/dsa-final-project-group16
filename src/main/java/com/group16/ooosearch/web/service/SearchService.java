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
 * </ul>
 */
@Service
public class SearchService {
    public static final int MAX_WAITING = 8;
    public static final int CACHE_SIZE = 100;
    private static final int PROGRESS_LINES = 6;
    /** 網頁最上方「最相關的回答」顯示幾段。 */
    private static final int BEST_ANSWERS = 3;
    /** 使用者可以選的搜尋時間上限範圍（秒）。 */
    public static final int MIN_BUDGET_SECONDS = 15;
    public static final int MAX_BUDGET_SECONDS = 300;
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

    private final class Job {
        final String query;
        final long seq;
        /** 這次搜尋的時間上限；null 表示用引擎原本的設定。 */
        final Duration budget;
        final CompletableFuture<SearchResponseDto> future = new CompletableFuture<>();
        final Deque<String> progress = new ConcurrentLinkedDeque<>();
        volatile long startedAt = 0;

        Job(String query, long seq, Duration budget) {
            this.query = query;
            this.seq = seq;
            this.budget = budget;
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
                         @Value("${ooo.search.time-budget-seconds:60}") long timeBudgetSeconds) throws IOException {
        this.defaultBudget = Duration.ofSeconds(clampBudget((int) Math.min(Integer.MAX_VALUE, timeBudgetSeconds)));
        this.searchEngine = useFake ? new FakeSearchEngine()
                : RealSearchEngine.createDefault().withTimeBudget(defaultBudget);
    }

    public SearchService(SearchEngine searchEngine) {
        this.searchEngine = Objects.requireNonNull(searchEngine, "searchEngine must not be null");
        this.defaultBudget = null;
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
        if (QueryScope.isTooLong(rawQuery)) {
            throw new TooLongException("查詢太長了，請縮短到 " + QueryScope.MAX_QUERY_LENGTH + " 個字以內");
        }
        String query = QueryScope.clean(rawQuery);
        if (query.isEmpty()) {
            throw new IllegalArgumentException("請輸入搜尋關鍵字");
        }
        String key = query.toLowerCase(Locale.ROOT);

        SearchResponseDto cached = responseCache.get(key);
        if (cached != null) {
            return new Outcome(cached.fromCacheCopy(), null);
        }

        Duration budget = budgetSeconds == null ? defaultBudget : Duration.ofSeconds(clampBudget(budgetSeconds));
        Job job = jobs.computeIfAbsent(key, k -> submit(k, query, budget));
        try {
            SearchResponseDto result = wait == null ? job.future.get()
                    : job.future.get(Math.max(1, wait.toMillis()), TimeUnit.MILLISECONDS);
            return new Outcome(result, null);
        } catch (TimeoutException e) {
            return new Outcome(null, job.pending());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("搜尋被中斷", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("搜尋失敗", e.getCause());
        }
    }

    private Job submit(String key, String query, Duration budget) {
        Job job = new Job(query, sequence.incrementAndGet(), budget);
        job.addProgress("排隊中…");
        try {
            worker.execute(() -> run(key, job));
        } catch (RejectedExecutionException e) {
            throw new BusyException("目前搜尋的人太多了，請稍後再試");
        }
        return job;
    }

    private void run(String key, Job job) {
        job.startedAt = System.currentTimeMillis();
        job.addProgress("開始搜尋「" + job.query + "」");
        try {
            if (searchEngine instanceof RealSearchEngine real) {
                real.onProgress(job::addProgress);
                if (job.budget != null) {
                    real.withTimeBudget(job.budget); // 搜尋一次只跑一個（單一 worker），直接換掉引擎的上限
                }
            }
            SearchResponse response = searchEngine.search(job.query);
            SearchResponseDto dto = mapToDto(job.query, response, System.currentTimeMillis() - job.startedAt);
            if (!dto.partial()) {
                responseCache.put(key, dto);
            }
            job.future.complete(dto);
        } catch (Throwable t) {
            log.error("搜尋「{}」失敗", job.query, t);
            job.future.completeExceptionally(t);
        } finally {
            if (searchEngine instanceof RealSearchEngine real) {
                real.onProgress(message -> { });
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