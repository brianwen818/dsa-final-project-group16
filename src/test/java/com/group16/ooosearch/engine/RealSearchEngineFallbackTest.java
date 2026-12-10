package com.group16.ooosearch.engine;

import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.WebPage;
import com.group16.ooosearch.search.SearchProvider;
import com.group16.ooosearch.semantic.SemanticKeywordExpander;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RealSearchEngineFallbackTest {

    private static class StubPageFetcher extends PageFetcher {
        private final Map<String, WebPage> pages;

        StubPageFetcher(Path cacheDir, Map<String, WebPage> pages) {
            super(new PageCache(cacheDir));
            this.pages = pages;
        }

        @Override
        public WebPage fetch(String url) {
            WebPage page = pages.get(url);
            if (page == null) {
                throw new RuntimeException("404: " + url);
            }
            return page;
        }
    }

    private SemanticKeywordExpander emptyExpander(Path dir) throws Exception {
        Path stop = dir.resolve("stop.txt");
        Path excl = dir.resolve("excl.txt");
        Files.writeString(stop, "");
        Files.writeString(excl, "");
        return new SemanticKeywordExpander(stop, excl, new KeywordList());
    }

    @Test
    void fallsBackToRawBrowserResultsWhenNoOooPageMatches(@TempDir Path tempDir) throws Exception {
        String rawUrl = "https://example.org/calculus";
        StubPageFetcher fetcher = new StubPageFetcher(tempDir, Map.of(
                rawUrl, new WebPage(rawUrl, "微積分基本定理 - 維基百科", "<html><body><p>微積分是數學的一個分支，研究極限與微分。</p></body></html>")
        ));

        KeywordList keywords = new KeywordList(List.of(new Keyword("假面騎士OOO", 5.0)));
        SearchProvider fakeGoogle = (q, limit) -> q.equals("微積分") ? List.of(rawUrl) : List.of();
        SearchProvider emptyScoped = (q, limit) -> List.of();

        RealSearchEngine engine = new RealSearchEngine(
                fetcher, fakeGoogle, List.of(emptyScoped), keywords, tempDir.resolve("syn.txt"), emptyExpander(tempDir));

        SearchResponse response = engine.search("微積分");

        assertTrue(response.isFallback());
        assertEquals(1, response.getResults().size());
        assertEquals(rawUrl, response.getResults().get(0).getRootUrl());
        assertFalse(response.getPassages(rawUrl).isEmpty());
        assertTrue(response.getPassages(rawUrl).get(0).text().contains("微積分是數學的一個分支"));
    }

    @Test
    void fallsBackWhenPageHasOooScoreButZeroQueryTermOccurrences(@TempDir Path tempDir) throws Exception {
        String oooOnlyUrl = "https://example.org/ooo-main";
        String rawUrl = "https://example.org/quantum";
        StubPageFetcher fetcher = new StubPageFetcher(tempDir, Map.of(
                oooOnlyUrl, new WebPage(oooOnlyUrl, "假面騎士OOO", "<html><body><p>假面騎士OOO使用核心硬幣變身。</p></body></html>"),
                rawUrl, new WebPage(rawUrl, "量子力學導論", "<html><body><p>量子力學描述微觀粒子的物理行為。</p></body></html>")
        ));

        KeywordList keywords = new KeywordList(List.of(new Keyword("假面騎士OOO", 5.0)));
        SearchProvider fakeGoogle = (q, limit) -> q.equals("量子力學") ? List.of(rawUrl) : List.of();
        SearchProvider scopedReturnsOooOnly = (q, limit) -> List.of(oooOnlyUrl);

        RealSearchEngine engine = new RealSearchEngine(
                fetcher, fakeGoogle, List.of(scopedReturnsOooOnly), keywords, tempDir.resolve("syn.txt"), emptyExpander(tempDir));

        SearchResponse response = engine.search("量子力學");

        assertTrue(response.isFallback());
        assertEquals(1, response.getResults().size());
        assertEquals(rawUrl, response.getResults().get(0).getRootUrl());
    }
}