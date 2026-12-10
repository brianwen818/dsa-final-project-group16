package com.group16.ooosearch.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.semantic.SemanticKeywordExpander;

/** 第 3、4 項：動物分類樹 → 硬幣、類別橋接表、「慾望」保底回答。Wikidata 回應預先放進快取，不連網。 */
class BridgeFallbackTest {
    @TempDir
    Path dir;

    private PageCache cache;
    private TaxonBridge bridge;

    @BeforeEach
    void setUp() {
        cache = new PageCache(dir.resolve("cache"));
        bridge = new TaxonBridge(new PageFetcher(cache, 0, 100));
    }

    private void search(String term, String lang, String... ids) throws IOException {
        StringBuilder results = new StringBuilder();
        for (String id : ids) {
            results.append(results.length() == 0 ? "" : ",").append("{\"id\":\"").append(id)
                    .append("\",\"match\":{\"text\":\"").append(term).append("\"}}");
        }
        cache.put(TaxonBridge.API + "?action=wbsearchentities&format=json&type=item&limit=" + TaxonBridge.CANDIDATES
                + "&language=" + lang + "&uselang=" + lang + "&search=" + URLEncoder.encode(term, StandardCharsets.UTF_8),
                "{\"search\":[" + results + "]}");
    }

    private void parents(String id, String... parents) throws IOException {
        StringBuilder claims = new StringBuilder();
        for (String p : parents) {
            claims.append(claims.length() == 0 ? "" : ",")
                    .append("{\"rank\":\"normal\",\"mainsnak\":{\"datavalue\":{\"value\":{\"id\":\"").append(p).append("\"}}}}");
        }
        cache.put(TaxonBridge.API + "?action=wbgetclaims&format=json&property=P171&entity=" + id,
                "{\"claims\":{\"P171\":[" + claims + "]}}");
    }

    /** 起點沒有上層分類時會改查「子類別」（P279）；測試中給空的回應，避免連網。 */
    private void noSubclass(String id) throws IOException {
        cache.put(TaxonBridge.API + "?action=wbgetclaims&format=json&property=P279&entity=" + id, "{\"claims\":{}}");
    }

    private void labels(String json, String... ids) throws IOException {
        cache.put(TaxonBridge.API + "?action=wbgetentities&format=json&props=labels&languages="
                + URLEncoder.encode("zh-tw|zh-hant|zh|en", StandardCharsets.UTF_8) + "&ids="
                + URLEncoder.encode(String.join("|", ids), StandardCharsets.UTF_8), json);
    }

    @Test
    void dogClimbsToCarnivoraAndGetsTheCatCombo() throws IOException {
        search("狗", "zh", "Q144");
        parents("Q144", "Q26972265");      // 狗 → 犬（灰狼亞種）
        parents("Q26972265", "Q149892");   // → 犬屬
        parents("Q149892", "Q25324");      // → 犬科
        parents("Q25324", "Q25306");       // → 食肉目（有硬幣）
        labels("{\"entities\":{\"Q144\":{\"labels\":{\"zh-tw\":{\"value\":\"狗\"}}},\"Q25306\":{\"labels\":{\"zh\":{\"value\":\"食肉目\"}}}}}",
                "Q144", "Q26972265", "Q149892", "Q25324", "Q25306");

        Optional<TaxonBridge.Result> result = bridge.lookup("狗");
        assertTrue(result.isPresent());
        assertEquals("獅虎豹組合", result.get().combo());
        assertEquals("狗", result.get().path().get(0));
        assertEquals("食肉目", result.get().path().get(result.get().path().size() - 1));
    }

    @Test
    void nearestAncestorWinsSoBirdsAreNotDinosaurs() throws IOException {
        // 麻雀 → 麻雀屬 → 鳥綱（第 2 層）；另一條路 → 獸腳亞目 → 恐龍（第 3 層）。BFS 先碰到鳥綱
        search("sparrow", "en", "Q1");
        parents("Q1", "Q2", "Q9");
        parents("Q2", "Q5113");
        parents("Q9", "Q10");
        parents("Q10", "Q430");
        labels("{\"entities\":{}}", "Q1", "Q2", "Q5113");

        assertEquals("鷹雀鷲組合", bridge.lookup("sparrow").orElseThrow().combo());
    }

    @Test
    void chineseConceptWithoutTaxonRetriesWithItsEnglishName() throws IOException {
        // 「狗」先找到 Q144（家畜的概念，沒有上層分類）→ 用它的英文名 dog 再查 → 找到動物學上的 Q26972265
        search("狗", "zh", "Q144");
        parents("Q144");
        noSubclass("Q144");
        labels("{\"entities\":{\"Q144\":{\"labels\":{\"en\":{\"value\":\"dog\"}}}}}", "Q144");
        cache.put(TaxonBridge.API + "?action=wbgetentities&format=json&props=labels&languages=en&ids=Q144",
                "{\"entities\":{\"Q144\":{\"labels\":{\"en\":{\"value\":\"dog\"}}}}}");
        search("dog", "en", "Q144", "Q26972265");
        parents("Q26972265", "Q25306");
        labels("{\"entities\":{}}", "Q26972265", "Q25306");

        assertEquals("獅虎豹組合", bridge.lookup("狗").orElseThrow().combo());
    }

    @Test
    void commonNameItemsFollowSubclassToTheTaxon() throws IOException {
        // 「蟑螂」是俗名項目：沒有上層分類，但子類別指向蜚蠊目 → … → 昆蟲綱
        search("蟑螂", "zh", "Q1");
        parents("Q1");
        cache.put(TaxonBridge.API + "?action=wbgetclaims&format=json&property=P279&entity=Q1",
                "{\"claims\":{\"P279\":[{\"rank\":\"normal\",\"mainsnak\":{\"datavalue\":{\"value\":{\"id\":\"Q2\"}}}}]}}");
        parents("Q2", "Q1390");
        labels("{\"entities\":{}}", "Q1", "Q2", "Q1390");

        assertEquals("鍬螳蝗組合", bridge.lookup("蟑螂").orElseThrow().combo());
    }

    @Test
    void fuzzySearchMatchesAreIgnored() throws IOException {
        // 搜尋「furniture」時 Wikidata 會模糊比對到昆蟲「furniture beetle」，不能因此把家具接到昆蟲系
        cache.put(TaxonBridge.API + "?action=wbsearchentities&format=json&type=item&limit=" + TaxonBridge.CANDIDATES
                + "&language=en&uselang=en&search=furniture",
                "{\"search\":[{\"id\":\"Q7\",\"match\":{\"text\":\"furniture beetle\"}}]}");
        parents("Q7", "Q1390");
        assertFalse(bridge.lookup("furniture").isPresent());
    }

    @Test
    void nonAnimalsAndFailuresGiveNothing() throws IOException {
        search("股票", "zh", "Q169489");
        parents("Q169489");                 // 沒有上層分類：不是生物
        noSubclass("Q169489");
        assertFalse(bridge.lookup("股票").isPresent());
        assertFalse(bridge.lookup("沒有快取也沒有網路").isPresent()); // 連線失敗不丟例外
    }

    @Test
    void categoryTableBridgesEverydayWordsHonestly() {
        QueryBridge.Result money = QueryBridge.category("台積電").orElseThrow();
        assertEquals("一般硬幣", money.query());
        assertTrue(money.note().contains("沒有直接關係"));
        assertEquals("罐頭小機械", QueryBridge.category("Smartphone").orElseThrow().query());
        assertEquals("第13話", QueryBridge.category("外科醫生").orElseThrow().query());
        assertFalse(QueryBridge.category("Taylor Swift").isPresent());
    }

    @Test
    void unrelatedQueriesFallBackToDesire() throws IOException {
        String site = "https://site.test/";
        cache.put(site + "desire", "<html><head><title>假面騎士OOO</title></head><body>"
                + "<h2 id=\"d\">慾望</h2><p>假面騎士OOO 的貪婪是從人的慾望誕生的，Yummy 也以慾望為食。</p></body></html>");
        cache.put(site + "train", "<html><head><title>火車</title></head><body><p>火車時刻表。</p></body></html>");
        KeywordList keywords = new KeywordList(List.of(new Keyword("假面騎士OOO", 5, List.of("OOO")),
                new Keyword("貪婪", 4.3), new Keyword("Yummy", 4.2), new Keyword("慾望", 3.8, List.of("欲望"))));
        Path synonyms = dir.resolve("syn.txt");
        Files.writeString(synonyms, "", StandardCharsets.UTF_8);
        RealSearchEngine engine = new RealSearchEngine(new PageFetcher(cache, 0, 100),
                (q, limit) -> List.of(site + "train"), List.of((q, limit) -> List.of(site + "desire")),
                keywords, synonyms, new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords),
                q -> List.of());

        SearchResponse response = engine.search("火車");
        assertEquals("NO_RESULTS", response.getFailure());
        assertTrue(response.getBridgeNote().contains("慾望"), response.getBridgeNote());
        assertFalse(response.getBridgePassages().isEmpty());
        assertTrue(response.getBridgePassages().get(0).text().contains("慾望"));
    }
}
