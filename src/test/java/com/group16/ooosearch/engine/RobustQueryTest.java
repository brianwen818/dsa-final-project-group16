package com.group16.ooosearch.engine;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.search.SearchProvider;
import com.group16.ooosearch.semantic.SemanticKeywordExpander;

/**
 * 「隨便輸入」測試：使用者可能輸入任何字串，搜尋引擎都不能丟出例外。
 * 使用真正的 data/keywords.txt 與 data/query-synonyms.txt（排除詞、同義詞都是真的），網頁放在快取中、不連網路。
 */
class RobustQueryTest {
    private static final String SITE = "https://site.test/";

    @TempDir
    Path dir;

    private RealSearchEngine engine;

    @BeforeEach
    void setUp() throws IOException {
        PageCache cache = new PageCache(dir.resolve("cache"));
        cache.put(SITE + "ooo", "<html><head><title>OOO</title></head><body>"
                + "<h2 id=\"a\">安克</h2><p>假面騎士OOO 的安克是貪婪之一，火野映司用核心硬幣變身。</p>"
                + "<h2 id=\"c\">貓</h2><p>OOO 的獅虎豹組合是貓系聯組，卡佳里是貓系貪婪。</p></body></html>");
        cache.put(SITE + "empty", "<html><head><title></title></head><body></body></html>");
        Files.writeString(dir.resolve("blank-synonyms.txt"), "", StandardCharsets.UTF_8);

        KeywordList keywords = KeywordList.fromFile(RealSearchEngine.KEYWORDS_FILE);
        SearchProvider google = (q, limit) -> List.of(SITE + "empty", "not a url", "");
        SearchProvider scoped = (q, limit) -> List.of(SITE + "ooo", "javascript:alert(1)");
        engine = new RealSearchEngine(new PageFetcher(cache, 0, 200), google, List.of(scoped), keywords,
                RealSearchEngine.QUERY_SYNONYMS_FILE,
                new SemanticKeywordExpander(RealSearchEngine.STOPWORDS_FILE, RealSearchEngine.EXPANSION_EXCLUDES_FILE,
                        keywords),
                q -> List.of());
    }

    static Stream<String> nastyQueries() throws IOException {
        Stream<String> fixed = Stream.of(
                "貓咪", "核心硬幣", "安卡", "安卡拉", "熊貓", "OOO", "ooo", "ＯＯＯ", "假面騎士OOO",
                "a", "1", "!", "!熊貓", "|", ",", "||,,!!", "#", "# 註解", "\"", "'", "\\", "%", "%%20", "+",
                "<script>alert(1)</script>", "' OR 1=1 --", "../../etc/passwd", "${jndi:ldap://x}",
                "🐱", "🐱🐱🐱", "👨‍👩‍👧", "​", "​OOO", "ｃａｔ", "ネコ", "고양이", "кошка", "قطة",
                "café", "naïve", "é", "\uD83D", "a\u0000b", "tab\there", "line\nbreak", "　全形空白　",
                "貓 咪", "貓咪 貓咪 貓咪", "OOO OOO", "a".repeat(5000), "貓".repeat(3000),
                "!".repeat(200), "安卡 安卡拉 熊貓 貓");
        // 關鍵字表、同義詞表中的每一個寫法（含排除詞）也都拿來當查詢
        Stream<String> fromKeywords = Files.readAllLines(RealSearchEngine.KEYWORDS_FILE, StandardCharsets.UTF_8)
                .stream().filter(l -> !l.isBlank() && !l.startsWith("#"))
                .flatMap(l -> Stream.of(l.split("[|,\\t]")))
                .map(String::strip).filter(s -> !s.isEmpty() && !s.matches("-?[0-9.]+"));
        Stream<String> fromSynonyms = Files.readAllLines(RealSearchEngine.QUERY_SYNONYMS_FILE, StandardCharsets.UTF_8)
                .stream().filter(l -> !l.isBlank() && !l.startsWith("#"))
                .flatMap(l -> Stream.of(l.split("[|,]")))
                .map(String::strip).filter(s -> !s.isEmpty());
        return Stream.concat(fixed, Stream.concat(fromKeywords, fromSynonyms)).distinct();
    }

    @ParameterizedTest
    @MethodSource("nastyQueries")
    void anyQueryReturnsAResponseWithoutThrowing(String query) {
        SearchResponse response = assertDoesNotThrow(() -> engine.search(query), () -> "查詢：" + query);
        assertNotNull(response.getResults());
    }
}
