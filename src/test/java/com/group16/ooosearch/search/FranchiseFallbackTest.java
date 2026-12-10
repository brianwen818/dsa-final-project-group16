package com.group16.ooosearch.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.semantic.SemanticKeywordExpander;

/** OOO 裡找不到（聯想詞也接不上）時，改找和假面騎士（整個系列）有關的網站。網頁預先放進快取，不連網。 */
class FranchiseFallbackTest {
    private static final String SITE = "https://site.test/";

    @TempDir
    Path dir;

    private PageCache cache;
    private final List<String> scopedQueries = new ArrayList<>();

    @BeforeEach
    void setUp() throws IOException {
        cache = new PageCache(dir.resolve("cache"));
        cache.put(SITE + "train", "<html><head><title>火車</title></head><body><p>火車時刻表。</p></body></html>");
        cache.put(SITE + "deno", "<html><head><title>假面騎士電王</title></head><body>"
                + "<h2 id=\"l\">時之列車</h2><p>假面騎士電王 搭乘的火車叫做時之列車 DenLiner。</p></body></html>");
        cache.put(SITE + "desire", "<html><head><title>假面騎士OOO</title></head><body>"
                + "<h2 id=\"d\">慾望</h2><p>假面騎士OOO 的貪婪是從人的慾望誕生的。</p>"
                + "<h2 id=\"s\">商店</h2><p>假面騎士OOO 裡，映司常去商店街買東西。</p></body></html>");
    }

    /** 加「假面騎士OOO」的查詢只找到 OOO 的頁面；加「假面騎士」的查詢另外找到電王的頁面。 */
    private RealSearchEngine engine(boolean franchisePageExists) throws IOException {
        KeywordList keywords = new KeywordList(List.of(new Keyword("假面騎士OOO", 5, List.of("OOO")),
                new Keyword("貪婪", 4.3), new Keyword("慾望", 3.8)));
        Path synonyms = dir.resolve("syn.txt");
        Files.writeString(synonyms, "", StandardCharsets.UTF_8);
        return new RealSearchEngine(new PageFetcher(cache, 0, 100), (q, limit) -> List.of(SITE + "train"),
                List.of((q, limit) -> {
                    scopedQueries.add(q);
                    return q.endsWith(" " + QueryScope.FRANCHISE) && franchisePageExists
                            ? List.of(SITE + "deno") : List.of(SITE + "desire");
                }),
                keywords, synonyms, new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords),
                q -> List.of());
    }

    @Test
    void fallsBackToKamenRiderSitesAndStillCountsAsNoOooResult() throws IOException {
        SearchResponse response = engine(true).search("火車");

        assertEquals("NO_RESULTS", response.getFailure()); // OOO 裡仍然找不到：網站播爆炸影片
        assertTrue(scopedQueries.contains("火車 假面騎士"), scopedQueries.toString());
        assertTrue(response.getFranchiseNote().contains("找不到和假面騎士OOO相關的網站"), response.getFranchiseNote());
        assertTrue(response.getFranchiseNote().contains("「火車」和假面騎士有關的網站如下"), response.getFranchiseNote());
        SearchResponse franchise = response.getFranchise();
        assertNotNull(franchise);
        List<Passage> best = franchise.getBestPassages(3);
        assertFalse(best.isEmpty());
        assertTrue(best.get(0).text().contains("電王"), best.get(0).text()); // 只講其他作品的段落也保留
        assertEquals(SITE + "deno", franchise.getResults().get(0).getRootUrl());
        assertNull(response.getBridgeNote()); // 找到假面騎士的網站就不再落到「慾望」
    }

    @Test
    void desireBridgeStillAnswersWhenKamenRiderSitesHaveNothingEither() throws IOException {
        SearchResponse response = engine(false).search("火車");

        assertEquals("NO_RESULTS", response.getFailure());
        assertNull(response.getFranchise());
        assertNull(response.getFranchiseNote());
        assertTrue(response.getBridgeNote().contains("慾望"), response.getBridgeNote());
    }

    @Test
    void relatedTermsInOooComeFirstAndSkipTheKamenRiderSearch() throws IOException {
        SearchResponse response = engine(true).search("便利商店"); // 拆字「商店」在 OOO 的頁面找得到

        assertNull(response.getFailure());
        assertFalse(response.getRelatedGroups().isEmpty());
        assertNull(response.getFranchise());
        assertTrue(scopedQueries.stream().noneMatch(q -> q.endsWith(" " + QueryScope.FRANCHISE)), scopedQueries.toString());
    }
}
