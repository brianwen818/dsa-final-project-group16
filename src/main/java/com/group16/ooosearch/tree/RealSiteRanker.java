package com.group16.ooosearch.tree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import com.group16.ooosearch.model.KeywordList;

/**
 * 把每個候選網站爬成一棵 WebTree，依整棵樹的總分排名。
 * 用 Supplier 建立時會同時爬好幾個網站（每個網站一個新的爬蟲，計分器不共用），搜尋新詞時快很多；
 * 只給一個 SiteCrawler 時照舊一個一個爬。
 */
public class RealSiteRanker implements SiteRanker {
    /** 預設同時爬幾個網站。 */
    public static final int DEFAULT_THREADS = 6;

    private final Supplier<SiteCrawler> crawlers;
    private final int threads;

    public RealSiteRanker(int maxDepth, int maxPagesPerTree) {
        this(new SiteCrawler(maxDepth, maxPagesPerTree));
    }

    /** 一個一個爬（命令列工具用）。 */
    public RealSiteRanker(SiteCrawler crawler) {
        this(() -> crawler, 1);
    }

    /** 同時爬 threads 個網站；crawlers 每次都要回傳新的 SiteCrawler（含新的計分器）。 */
    public RealSiteRanker(Supplier<SiteCrawler> crawlers, int threads) {
        this.crawlers = crawlers;
        this.threads = Math.max(1, threads);
    }

    @Override
    public List<SiteResult> rank(List<String> rootUrls, KeywordList keywords) {
        List<SiteResult> results = threads == 1 || rootUrls.size() <= 1
                ? rankSequentially(rootUrls, keywords)
                : rankInParallel(rootUrls, keywords);
        // 依總分由高到低排序（穩定排序：同分時保持候選網址的原本順序）
        results.sort(Comparator.comparingDouble((SiteResult r) -> r.getTotalScore()).reversed());
        return results;
    }

    private List<SiteResult> rankSequentially(List<String> rootUrls, KeywordList keywords) {
        List<SiteResult> results = new ArrayList<>();
        for (String rootUrl : rootUrls) {
            SiteResult result = crawlOne(crawlers.get(), rootUrl, keywords);
            if (result == null) {
                break; // 超過時間上限：還沒爬的網站不列入（不標成「無法評分」，因為它們沒有被試過）
            }
            results.add(result);
        }
        return results;
    }

    private List<SiteResult> rankInParallel(List<String> rootUrls, KeywordList keywords) {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(threads, rootUrls.size()), runnable -> {
            Thread t = new Thread(runnable, "ooo-crawler");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Future<SiteResult>> futures = new ArrayList<>();
            for (String rootUrl : rootUrls) {
                futures.add(pool.submit(() -> crawlOne(crawlers.get(), rootUrl, keywords)));
            }
            List<SiteResult> results = new ArrayList<>();
            for (Future<SiteResult> future : futures) {
                SiteResult result = future.get();
                if (result != null) { // null：輪到它時已超過時間上限，沒有爬
                    results.add(result);
                }
            }
            return results;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("爬取網站時被中斷", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("爬取網站失敗", e.getCause());
        } finally {
            pool.shutdownNow();
        }
    }

    /** 爬一個網站並計算總分；已超過時間上限時回傳 null。 */
    private static SiteResult crawlOne(SiteCrawler crawler, String rootUrl, KeywordList keywords) {
        if (crawler.shouldStop()) {
            return null;
        }
        // 1. 自動透過 BFS 爬蟲建立 WebTree
        WebTree tree = crawler.crawl(rootUrl, keywords);
        // 2. 透過後序走訪計算整棵樹的總分（套用 0.5 的深度衰減）
        double totalScore = tree.calculateTotalScores(0.5);
        // 3. 封裝成 SiteResult
        return new SiteResult(rootUrl, totalScore, tree);
    }
}
