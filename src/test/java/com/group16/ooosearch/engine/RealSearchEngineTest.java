package com.group16.ooosearch.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.search.QueryTranslator;
import com.group16.ooosearch.search.SearchProvider;
import com.group16.ooosearch.semantic.SemanticKeywordExpander;
import com.group16.ooosearch.tree.SiteResult;

/** 網頁都預先放進快取、搜尋來源是假的，因此測試不連網路。 */
class RealSearchEngineTest {
    private static final String SITE = "https://site.test/";

    @TempDir
    Path dir;

    private PageCache cache;
    private RealSearchEngine engine;
    private final List<String> scopedQueries = new ArrayList<>();

    // 卡佳里沒有英文寫法，ImageFinder 不會連到 Fandom
    private final KeywordList keywords = new KeywordList(List.of(
            new Keyword("假面騎士OOO", 5, List.of("OOO")),
            new Keyword("卡佳里", 3.7, List.of()),
            new Keyword("獅虎豹組合", 2.9, List.of("獅虎豹", "貓系聯組"))));

    @BeforeEach
    void setUp() throws IOException {
        cache = new PageCache(dir.resolve("cache"));
        page("ooo", "<h2 id=\"k\">卡佳里</h2><p>卡佳里是 OOO 的貓系幹部，代表色是黃色。</p>"
                + "<h2 id=\"c\">聯組</h2><p>OOO 的獅虎豹是貓系聯組，頭部能放出強光。</p>");
        page("pets", "<p>貓咪很可愛，貓喜歡睡覺，貓咪也喜歡玩。</p>");
        page("plain", "<p>OOO 是 2010 年播出的特攝作品，主角是火野映司。</p>");

        Path synonyms = dir.resolve("query-synonyms.txt");
        Files.writeString(synonyms, "貓咪 | 貓 | !熊貓\n", StandardCharsets.UTF_8);

        SearchProvider google = (q, limit) -> List.of(SITE + "pets");
        SearchProvider scoped = (q, limit) -> {
            scopedQueries.add(q);
            return List.of(SITE + "ooo", SITE + "plain");
        };
        engine = new RealSearchEngine(new PageFetcher(cache, 0, 200), google, List.of(scoped), keywords, synonyms,
                new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords));
    }

    private void page(String path, String body) throws IOException {
        cache.put(SITE + path, "<html><head><title>" + path + "</title></head><body>" + body + "</body></html>");
    }

    @Test
    void ranksPagesAboutBothOooAndTheQueryFirstAndExplainsWhy() {
        SearchResponse response = engine.search("貓咪");

        List<SiteResult> results = response.getResults();
        assertEquals(SITE + "ooo", results.get(0).getRootUrl());
        SiteResult pets = results.stream().filter(r -> r.getRootUrl().equals(SITE + "pets")).findFirst().orElseThrow();
        assertEquals(0.0, pets.getTotalScore()); // 只講貓、沒提到 OOO

        List<Passage> passages = response.getPassages(SITE + "ooo");
        assertFalse(passages.isEmpty());
        assertTrue(passages.stream().allMatch(p -> p.text().contains("貓")));
        assertTrue(passages.stream().anyMatch(p -> p.tags().contains("卡佳里")));
        assertTrue(response.getPassages(SITE + "pets").isEmpty());

        // 送給外部來源的查詢都加上了主題名稱
        assertTrue(scopedQueries.contains("貓咪 假面騎士OOO"));
        assertTrue(engine.getLastRounds().size() <= SemanticKeywordExpander.MAX_ITERATIONS);
    }

    @Test
    void foreignQueryIsTranslatedBeforeSearching() {
        List<String> translated = new ArrayList<>();
        QueryTranslator translator = q -> {
            translated.add(q);
            return q.equals("chat") ? List.of("貓") : List.of();
        };
        RealSearchEngine withTranslator = new RealSearchEngine(new PageFetcher(cache, 0, 200),
                (q, limit) -> List.of(SITE + "pets"),
                List.of((q, limit) -> {
                    scopedQueries.add(q);
                    return List.of(SITE + "ooo", SITE + "plain");
                }),
                keywords, dir.resolve("query-synonyms.txt"),
                new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords), translator);

        SearchResponse response = withTranslator.search("chat");

        assertEquals(List.of("chat"), translated);
        assertEquals(SITE + "ooo", response.getResults().get(0).getRootUrl());
        assertTrue(response.getPassages(SITE + "ooo").stream().allMatch(p -> p.text().contains("貓")));
        assertTrue(scopedQueries.contains("貓 假面騎士OOO"));
        assertFalse(scopedQueries.contains("chat 假面騎士OOO"));

        // 同義詞表已經查得到的查詢（貓咪）不必翻譯
        withTranslator.search("貓咪");
        assertEquals(List.of("chat"), translated);
    }

    private RealSearchEngine withTranslator(QueryTranslator translator) {
        return new RealSearchEngine(new PageFetcher(cache, 0, 200),
                (q, limit) -> List.of(SITE + "pets"),
                List.of((q, limit) -> {
                    scopedQueries.add(q);
                    return List.of(SITE + "ooo", SITE + "plain");
                }),
                keywords, dir.resolve("query-synonyms.txt"),
                new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords), translator);
    }

    @Test
    void otherLanguagesAreTranslatedInsteadOfRejected() {
        // 2026-12-17 起：韓文、俄文、日文假名等不再直接擋下，先翻成中文；有漢字的翻譯優先（ネコ 之前的 貓）
        List<String> translated = new ArrayList<>();
        RealSearchEngine engine = withTranslator(q -> {
            translated.add(q);
            return q.equals("고양이") ? List.of("ネコ", "貓") : List.of();
        });

        SearchResponse response = engine.search("고양이");

        assertEquals(List.of("고양이"), translated);
        assertEquals(null, response.getFailure());
        assertEquals("고양이", response.getQuery()); // 畫面上仍顯示使用者輸入的原文
        assertTrue(response.getNotes().stream().anyMatch(n -> n.contains("고양이") && n.contains("貓")));
        assertEquals(SITE + "ooo", response.getResults().get(0).getRootUrl());
        assertTrue(scopedQueries.stream().anyMatch(q -> q.contains("貓") && q.endsWith("假面騎士OOO")));
        assertTrue(scopedQueries.stream().noneMatch(q -> q.contains("고양이")));
    }

    @Test
    void mixedQueryTranslatesOnlyTheForeignWord() {
        RealSearchEngine engine = withTranslator(q -> q.equals("고양이") ? List.of("貓") : List.of());

        SearchResponse response = engine.search("卡佳里 고양이");

        assertEquals(null, response.getFailure());
        assertTrue(response.getNotes().stream().anyMatch(n -> n.contains("「卡佳里 貓」")));
    }

    /** 記錄每次翻譯用的語言（null 為自動判斷）。 */
    private static final class RecordingTranslator implements QueryTranslator {
        final List<String> calls = new ArrayList<>();
        final java.util.Map<String, List<String>> answers;

        RecordingTranslator(java.util.Map<String, List<String>> answers) {
            this.answers = answers;
        }

        @Override
        public List<String> translate(String query) {
            calls.add(query + "@auto");
            return answers.getOrDefault(query + "@auto", List.of());
        }

        @Override
        public List<String> translate(String query, String language) {
            calls.add(query + "@" + language);
            return answers.getOrDefault(query + "@" + language, List.of());
        }
    }

    @Test
    void chosenInputLanguageTranslatesLatinWordsWithThatLanguageOnly() {
        // 法文 chat 是貓；選了法文就不會被當成英文的「線上聊天」
        RecordingTranslator translator = new RecordingTranslator(java.util.Map.of(
                "chat@fr", List.of("貓"), "chat@auto", List.of("線上聊天", "貓")));
        RealSearchEngine engine = withTranslator(translator).withInputLanguage("fr");

        SearchResponse response = engine.search("OOO chat");

        assertEquals(List.of("chat@fr"), translator.calls); // OOO 是已知寫法，不翻譯
        assertEquals(null, response.getFailure());
        assertTrue(response.getNotes().stream().anyMatch(n -> n.contains("「OOO 貓」") && n.contains("fr")));
        assertTrue(scopedQueries.stream().noneMatch(q -> q.contains("線上聊天")));
    }

    @Test
    void japaneseInputLanguageAlsoTranslatesKanjiButOtherLanguagesKeepChinese() {
        RecordingTranslator translator = new RecordingTranslator(java.util.Map.of("猫@ja", List.of("貓", "ネコ")));

        withTranslator(translator).withInputLanguage("ja").search("猫");
        assertEquals(List.of("猫@ja"), translator.calls);

        translator.calls.clear();
        withTranslator(translator).withInputLanguage("ko").search("卡佳里"); // 中文詞：選韓文也不用韓文查
        assertTrue(translator.calls.stream().noneMatch(c -> c.endsWith("@ko")));
    }

    @Test
    void autoAndChineseMeanAutoDetectAndUnknownLatinWordsAreKept() {
        RecordingTranslator translator = new RecordingTranslator(java.util.Map.of("고양이@auto", List.of("貓")));

        // 選了法文但翻不出來的拉丁字母詞：照原文搜尋，不當成不支援的語言擋下
        SearchResponse kept = withTranslator(translator).withInputLanguage("fr").search("xyzzy");
        assertTrue(translator.calls.contains("xyzzy@fr"));
        assertTrue(!"UNSUPPORTED_LANGUAGE".equals(kept.getFailure()));
        assertFalse(scopedQueries.isEmpty()); // 有真的去搜尋

        // zh、null 都是自動判斷：韓文仍會用自動判斷翻譯
        for (String lang : java.util.Arrays.asList("zh", null)) {
            translator.calls.clear();
            SearchResponse response = withTranslator(translator).withInputLanguage(lang).search("고양이");
            assertEquals(List.of("고양이@auto"), translator.calls);
            assertEquals(null, response.getFailure());
        }
    }

    @Test
    void untranslatableOrOfflineForeignQueryIsStillExplained() {
        RealSearchEngine noMatch = withTranslator(q -> List.of());
        RealSearchEngine offline = withTranslator(q -> {
            throw new IOException("沒有網路");
        });

        for (RealSearchEngine engine : List.of(noMatch, offline)) {
            SearchResponse response = engine.search("кошка");
            assertEquals("UNSUPPORTED_LANGUAGE", response.getFailure());
            assertTrue(response.getResults().isEmpty());
        }
        assertTrue(scopedQueries.isEmpty()); // 翻不出來就不連到搜尋來源
    }

    @Test
    void cancelledSearchStopsBeforeCrawlingAndCanRunAgainAfterwards() {
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
        engine.cancelWhen(cancelled::get);
        // 找完候選網址、還沒開始爬網時取消
        RealSearchEngine cancelling = new RealSearchEngine(new PageFetcher(cache, 0, 200),
                (q, limit) -> {
                    cancelled.set(true);
                    return List.of(SITE + "pets");
                },
                List.of(), keywords, dir.resolve("query-synonyms.txt"),
                new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords)).cancelWhen(cancelled::get);
        org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.CancellationException.class,
                () -> cancelling.search("貓咪"));

        // 取消檢查拿掉後，同一個引擎照常搜尋
        engine.cancelWhen(null);
        assertEquals(SITE + "ooo", engine.search("貓咪").getResults().get(0).getRootUrl());
    }

    /** 每一輪都擴充出同一個詞的擴充器（讓測試一定會走到「擴充後重新排名」）。 */
    private SemanticKeywordExpander alwaysExpands(String term) {
        return new SemanticKeywordExpander(Path.of("data", "stopwords.txt"), null, keywords) {
            @Override
            public KeywordList expand(List<com.group16.ooosearch.model.WebPage> pages, KeywordList original,
                                      List<com.group16.ooosearch.model.WebPage> background) {
                return original;
            }

            @Override
            public List<Keyword> getLastExpandedKeywords() {
                return List.of(new Keyword(term, 1.0));
            }
        };
    }

    /** 2026-12-14 修正：時間在擴充後的重新排名途中用完時，原本會把上一輪完整的排名換成空的。 */
    @Test
    void runningOutOfTimeDuringARerankKeepsThePreviousRanking() {
        List<String> progress = new ArrayList<>();
        java.util.concurrent.atomic.AtomicInteger scopedCalls = new java.util.concurrent.atomic.AtomicInteger();
        RealSearchEngine slowExpansion = new RealSearchEngine(new PageFetcher(cache, 0, 200),
                (q, limit) -> List.of(SITE + "pets"),
                List.of((q, limit) -> {
                    if (scopedCalls.incrementAndGet() > 2) { // 第一次找候選網址之後的呼叫：擴充詞再搜尋
                        try {
                            Thread.sleep(1500); // 超過時間上限
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    return List.of(SITE + "ooo", SITE + "plain");
                }),
                keywords, dir.resolve("query-synonyms.txt"), alwaysExpands("貓系"))
                .withTimeBudget(java.time.Duration.ofMillis(1000)).onProgress(progress::add);

        SearchResponse response = slowExpansion.search("貓咪");

        assertTrue(progress.contains("時間上限內來不及重新排名，保留上一輪的結果"), progress.toString());
        assertTrue(slowExpansion.getLastRounds().isEmpty()); // 被放棄的那一輪不算
        assertEquals(SITE + "ooo", response.getResults().get(0).getRootUrl());
        assertFalse(response.getPassages(SITE + "ooo").isEmpty());
    }

    @Test
    void fakeEngineStillWorksForStage5() {
        SearchResponse fake = new FakeSearchEngine().search("貓咪");
        String first = fake.getResults().get(0).getRootUrl();
        assertEquals(1, fake.getPassages(first).size());
    }
}
