package com.group16.ooosearch.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.engine.SearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.web.controller.SearchController;
import com.group16.ooosearch.web.dto.SearchApiModels.SearchResponseDto;
import com.group16.ooosearch.web.service.SearchService;

/** 網站在任意輸入、多人同時搜尋、搜尋很慢或失敗時的行為。 */
class SearchServiceRobustnessTest {

    /** 每次搜尋都要等 gate 打開的假引擎，並記錄被呼叫幾次。 */
    private static final class SlowEngine implements SearchEngine {
        final CountDownLatch gate = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public SearchResponse search(String query) {
            calls.incrementAndGet();
            try {
                gate.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new FakeSearchEngine().search(query);
        }
    }

    @Test
    void tooLongOrInvisibleQueriesAreRejectedWithAClearMessage() {
        SearchService service = new SearchService(new FakeSearchEngine());
        IllegalArgumentException tooLong = assertThrows(IllegalArgumentException.class,
                () -> service.search("貓".repeat(500)));
        assertTrue(tooLong.getMessage().contains("太長"));
        assertThrows(IllegalArgumentException.class, () -> service.search("​​"));
        assertThrows(IllegalArgumentException.class, () -> service.search(null));
    }

    @Test
    void sameQueryWithDifferentSpacingOrCaseIsSearchedOnlyOnce() throws Exception {
        SlowEngine engine = new SlowEngine();
        SearchService service = new SearchService(engine);
        ExecutorService users = Executors.newFixedThreadPool(4);
        List<Future<SearchResponseDto>> answers = new ArrayList<>();
        for (String q : List.of("OOO 結局", " ooo  結局 ", "ＯＯＯ 結局", "OOO\t結局")) {
            answers.add(users.submit(() -> service.search(q)));
        }
        Thread.sleep(300);
        engine.gate.countDown();
        for (Future<SearchResponseDto> answer : answers) {
            assertNotNull(answer.get(10, TimeUnit.SECONDS));
        }
        users.shutdown();
        assertEquals(1, engine.calls.get());
        assertTrue(service.search("ooo 結局").fromCache());
    }

    @Test
    void slowSearchReturnsProgressInsteadOfBlocking() {
        SlowEngine engine = new SlowEngine();
        SearchService service = new SearchService(engine);
        SearchService.Outcome first = service.searchOrWait("貓咪", Duration.ofMillis(100));
        assertFalse(first.isDone());
        assertEquals("貓咪", first.pending().query());

        SearchService.Outcome queued = service.searchOrWait("核心硬幣", Duration.ofMillis(50));
        assertEquals("queued", queued.pending().status());
        assertEquals(1, queued.pending().position());

        engine.gate.countDown();
        assertTrue(service.searchOrWait("貓咪", Duration.ofSeconds(10)).isDone());
    }

    @Test
    void fullQueueAnswers503AndFailuresDoNotLeakDetails() throws Exception {
        SlowEngine engine = new SlowEngine();
        SearchService service = new SearchService(engine);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SearchController(service, 1)).build();
        for (int i = 0; i <= SearchService.MAX_WAITING; i++) {
            service.searchOrWait("查詢" + i, Duration.ofMillis(1)); // 1 個在跑 + MAX_WAITING 個排隊
        }
        mvc.perform(get("/api/search").param("q", "再一個"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("BUSY"));
        engine.gate.countDown();

        SearchEngine broken = q -> {
            throw new IllegalStateException("secret internal path /Users/x");
        };
        MockMvc failing = MockMvcBuilders.standaloneSetup(new SearchController(new SearchService(broken), 5)).build();
        String body = failing.perform(get("/api/search").param("q", "貓咪"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("SEARCH_FAILED"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("secret"));
    }

    @Test
    void pendingSearchAnswers202WithProgress() throws Exception {
        SlowEngine engine = new SlowEngine();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SearchController(new SearchService(engine), 1)).build();
        mvc.perform(get("/api/search").param("q", "冰棒"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.query").value("冰棒"))
                .andExpect(jsonPath("$.progress").isArray());
        engine.gate.countDown();
    }

    @Test
    void cancellingAQueuedSearchRemovesItFromTheQueue() {
        SlowEngine engine = new SlowEngine();
        SearchService service = new SearchService(engine);
        service.searchOrWait("貓咪", Duration.ofMillis(50), null, "user-a"); // 正在跑
        service.searchOrWait("核心硬幣", Duration.ofMillis(50), null, "user-b"); // 排隊中

        assertTrue(service.cancel("核心硬幣", "user-b"));
        assertEquals(1, service.activeJobs());
        assertFalse(service.cancel("核心硬幣", "user-b")); // 已經取消過了

        engine.gate.countDown();
        assertTrue(service.searchOrWait("貓咪", Duration.ofSeconds(10)).isDone());
        assertEquals(1, engine.calls.get()); // 被取消的查詢沒有交給引擎
    }

    @Test
    void cancellingARunningSearchWakesTheWaiterAndSkipsTheCache() throws Exception {
        SlowEngine engine = new SlowEngine();
        SearchService service = new SearchService(engine);
        service.searchOrWait("貓咪", Duration.ofMillis(50), null, "user-a");
        ExecutorService waiting = Executors.newSingleThreadExecutor();
        Future<SearchService.Outcome> stillWaiting =
                waiting.submit(() -> service.searchOrWait("貓咪", Duration.ofSeconds(10), null, "user-a"));
        Thread.sleep(200);

        assertTrue(service.cancel("貓咪", "user-a"));
        java.util.concurrent.ExecutionException e = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> stillWaiting.get(5, TimeUnit.SECONDS));
        assertTrue(e.getCause() instanceof SearchService.CancelledException);
        waiting.shutdown();

        engine.gate.countDown();
        // 再搜一次是新的搜尋（不是快取，也不是被取消的那一次）
        SearchResponseDto again = service.search("貓咪");
        assertFalse(again.fromCache());
        assertEquals(2, engine.calls.get());
    }

    @Test
    void cancelDoesNotStopASearchSomeoneElseIsWaitingFor() {
        SlowEngine engine = new SlowEngine();
        SearchService service = new SearchService(engine);
        service.searchOrWait("安卡", Duration.ofMillis(50), null, "user-a");
        service.searchOrWait(" 安卡 ", Duration.ofMillis(50), null, "user-b"); // 同一個查詢，合併成一次搜尋

        assertFalse(service.cancel("安卡", "user-a"));
        engine.gate.countDown();
        assertTrue(service.searchOrWait("安卡", Duration.ofSeconds(10), null, "user-b").isDone());
    }

    @Test
    void cancelEndpointAnswersWhetherSomethingWasCancelled() throws Exception {
        SlowEngine engine = new SlowEngine();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SearchController(new SearchService(engine), 1)).build();
        mvc.perform(get("/api/search").param("q", "冰棒").param("cid", "tab-1"))
                .andExpect(status().isAccepted());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/search")
                        .param("q", "冰棒").param("cid", "tab-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelled").value(true));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/search")
                        .param("q", "沒有在搜的詞"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelled").value(false));
        engine.gate.countDown();
    }

    @Test
    void hiddenQueriesAreNeverEchoedBack() {
        SearchEngine guarded = q -> new SearchResponse(com.group16.ooosearch.engine.RealSearchEngine.HIDDEN_QUERY,
                new com.group16.ooosearch.model.KeywordList(), List.of(), List.of()).withFailure("ATTACK");
        SearchResponseDto dto = new SearchService(guarded).search("<script>alert(1)</script>");
        assertEquals(com.group16.ooosearch.engine.RealSearchEngine.HIDDEN_QUERY, dto.query());
        assertEquals("ATTACK", dto.failure());
    }
}
