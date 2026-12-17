package com.group16.ooosearch.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.engine.SearchEngine;
import com.group16.ooosearch.web.dto.SearchApiModels.SearchResponseDto;
import com.group16.ooosearch.web.service.ResultStore;
import com.group16.ooosearch.web.service.SearchService;

/** 首頁卡片的搜尋結果存到硬碟、網站重開後讀回，超過 3 天自動重搜（2026-12-17）。 */
class ResultStoreTest {
    private static final List<String> CARDS = List.of("貓咪", "核心硬幣");

    @TempDir
    Path dir;

    private final List<String> searched = new CopyOnWriteArrayList<>();
    private final SearchEngine counting = q -> {
        searched.add(q);
        return new FakeSearchEngine().search(q);
    };

    private SearchService start(Instant now) throws Exception {
        SearchService service = new SearchService(counting, new ResultStore(dir), CARDS,
                Clock.fixed(now, ZoneId.systemDefault()));
        service.cardRefresh().get(10, TimeUnit.SECONDS);
        return service;
    }

    @Test
    void cardsAreSearchedOnFirstStartAndReadBackAfterARestart() throws Exception {
        Instant day0 = Instant.parse("2026-12-17T00:00:00Z");
        start(day0); // 第一次啟動：兩張卡片都還沒存過，背景各搜一次
        assertEquals(CARDS, searched);

        searched.clear();
        SearchService restarted = start(day0.plus(Duration.ofDays(1))); // 1 天後重開：存檔還新
        assertEquals(List.of(), searched);
        SearchResponseDto cat = restarted.search("貓咪");
        assertTrue(cat.fromCache());
        assertEquals(List.of(), searched);
        // 內容完整讀回
        SearchResponseDto fresh = new SearchService(new FakeSearchEngine()).search("貓咪");
        assertEquals(fresh.results().size(), cat.results().size());
        assertEquals(fresh.results().get(0).passages(), cat.results().get(0).passages());
        assertEquals(fresh.results().get(0).tree(), cat.results().get(0).tree());
        assertEquals(fresh.bestAnswers(), cat.bestAnswers());
    }

    @Test
    void cardsOlderThanThreeDaysAreSearchedAgainOnStart() throws Exception {
        start(Instant.now()); // 存檔時間是真的「現在」，所以用往後推的啟動時間模擬幾天後重開
        searched.clear();

        start(Instant.now().plus(Duration.ofDays(3)).minus(Duration.ofHours(1))); // 還不到 3 天
        assertEquals(List.of(), searched);

        start(Instant.now().plus(Duration.ofDays(3)).plus(Duration.ofHours(1))); // 超過 3 天：重搜
        assertEquals(CARDS, searched);
    }

    @Test
    void staleCardIsStillServedWhileItIsBeingRefreshed() throws Exception {
        start(Instant.now());
        searched.clear();

        // 4 天後啟動，但不等背景重搜：使用者點卡片時直接拿到舊結果
        SearchService later = new SearchService(counting, new ResultStore(dir), CARDS,
                Clock.fixed(Instant.now().plus(Duration.ofDays(4)), ZoneId.systemDefault()));
        assertTrue(later.search("核心硬幣").fromCache());
        later.cardRefresh().get(10, TimeUnit.SECONDS);
        assertEquals(CARDS, searched);
    }

    @Test
    void onlyCardsAreStoredAndOldNonCardFilesAreDeleted() throws Exception {
        SearchService service = start(Instant.now());
        service.search("火野映司"); // 不是卡片：不存
        service.searchOrWait("貓咪", Duration.ofSeconds(10), null, null, "fr"); // 卡片但選了語言：不存

        Map<String, ResultStore.Stored> stored = new ResultStore(dir).load(k -> true);
        assertEquals(java.util.Set.of("貓咪", "核心硬幣"), stored.keySet());

        // 舊版本的存檔（例如之前存所有查詢時留下的）在啟動時被刪掉
        new ResultStore(dir).save("鴻上基金會", service.search("貓咪"));
        start(Instant.now());
        assertFalse(new ResultStore(dir).load(k -> true).containsKey("鴻上基金會"));
    }

    @Test
    void partialResultsAreNotStored() throws Exception {
        SearchEngine partial = q -> new FakeSearchEngine().search(q)
                .withDetails(List.of(), List.of(), List.of(), true); // 時間到的部分結果
        SearchService service = new SearchService(partial, new ResultStore(dir), CARDS,
                Clock.systemDefaultZone());
        service.cardRefresh().get(10, TimeUnit.SECONDS);

        assertTrue(new ResultStore(dir).load(k -> true).isEmpty());
    }

    @Test
    void brokenOrOldVersionFilesAreDroppedAndMissingFolderIsFine() throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("broken.json"), "{not json", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("old.json"),
                "{\"version\":0,\"key\":\"貓咪\",\"response\":{}}", StandardCharsets.UTF_8);

        assertTrue(new ResultStore(dir).load(k -> true).isEmpty());
        assertFalse(Files.exists(dir.resolve("broken.json")));
        assertFalse(Files.exists(dir.resolve("old.json")));
        assertTrue(new ResultStore(dir.resolve("none")).load(k -> true).isEmpty());
    }
}
