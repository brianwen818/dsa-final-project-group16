package com.group16.ooosearch.web;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.engine.SearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.web.dto.SearchApiModels.SearchResponseDto;
import com.group16.ooosearch.web.service.SearchService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SearchServiceTest {

    @Test
    void searchWithFakeEngineReturnsResultsPassagesAndCachesSecondCall() {
        SearchService service = new SearchService(new FakeSearchEngine());

        SearchResponseDto first = service.search("貓咪");
        assertEquals("貓咪", first.query());
        assertFalse(first.fromCache());
        assertFalse(first.results().isEmpty());
        assertFalse(first.expandedKeywords().isEmpty());
        assertFalse(first.results().get(0).passages().isEmpty());

        SearchResponseDto second = service.search("貓咪");
        assertTrue(second.fromCache());
        assertEquals(first.results().size(), second.results().size());
    }

    @Test
    void franchiseFallbackIsCarriedInTheDtoAndSurvivesTheCache() {
        SearchEngine engine = q -> new SearchResponse(q, new KeywordList(List.of()), List.of(), List.of())
                .withFailure("NO_RESULTS")
                .withFranchise("找不到和假面騎士OOO相關的網站，但「" + q + "」和假面騎士有關的網站如下。",
                        new FakeSearchEngine().search(q));
        SearchService service = new SearchService(engine);

        SearchResponseDto first = service.search("火車");
        assertEquals("NO_RESULTS", first.failure());
        assertTrue(first.franchiseNote().contains("和假面騎士有關的網站如下"));
        assertFalse(first.franchiseResults().isEmpty());
        assertFalse(first.franchiseAnswers().isEmpty());
        assertTrue(first.results().isEmpty());

        SearchResponseDto second = service.search("火車");
        assertTrue(second.fromCache());
        assertEquals(first.franchiseNote(), second.franchiseNote());
        assertEquals(first.franchiseResults().size(), second.franchiseResults().size());
    }

    @Test
    void inputLanguageIsWhitelistedAndPartOfTheCacheKey() {
        assertNull(SearchService.normalizeLanguage(null));
        assertNull(SearchService.normalizeLanguage("auto"));
        assertNull(SearchService.normalizeLanguage("zh")); // 中文就是自動判斷
        assertNull(SearchService.normalizeLanguage("xx"));
        assertNull(SearchService.normalizeLanguage("../ko"));
        assertEquals("ko", SearchService.normalizeLanguage(" KO "));

        SearchService service = new SearchService(new FakeSearchEngine());
        java.time.Duration wait = java.time.Duration.ofSeconds(10);
        assertFalse(service.searchOrWait("chat", wait, null, null, "fr").result().fromCache());
        // 同一個詞換成另一個語言，是另一次搜尋（意思可能不同）
        assertFalse(service.searchOrWait("chat", wait, null, null, "en").result().fromCache());
        assertTrue(service.searchOrWait("chat", wait, null, null, "fr").result().fromCache());
        // auto、zh、沒給都是同一份快取
        assertFalse(service.searchOrWait("chat", wait, null, null, "auto").result().fromCache());
        assertTrue(service.searchOrWait("chat", wait, null, null, "zh").result().fromCache());
        assertTrue(service.searchOrWait("chat", wait).result().fromCache());
    }

    @Test
    void userChosenBudgetIsKeptWithinLimits() {
        assertEquals(SearchService.MIN_BUDGET_SECONDS, SearchService.clampBudget(1));
        assertEquals(60, SearchService.clampBudget(60));
        assertEquals(SearchService.MAX_BUDGET_SECONDS, SearchService.clampBudget(100_000));
        // 2026-12-14：最多 60 秒，改網址的 budget=300 也會被限制（多人同時使用時不讓單一查詢佔太久）
        assertEquals(60, SearchService.MAX_BUDGET_SECONDS);
        assertEquals(60, SearchService.clampBudget(300));
        // 帶 budget 的搜尋照常回傳結果
        SearchService service = new SearchService(new FakeSearchEngine());
        assertTrue(service.searchOrWait("貓咪", java.time.Duration.ofSeconds(5), 30).isDone());
    }

    @Test
    void blankQueryThrowsIllegalArgumentException() {
        SearchService service = new SearchService(new FakeSearchEngine());
        assertThrows(IllegalArgumentException.class, () -> service.search("   "));
    }
}