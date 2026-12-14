package com.group16.ooosearch.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.search.QueryScope.Analysis;
import com.group16.ooosearch.search.QueryScope.MatchKind;

/** 用真正的 data/keywords.txt 與 data/query-synonyms.txt 測試任意輸入的理解方式。 */
class QueryAnalysisTest {
    private static final Path SYNONYMS = Path.of("data", "query-synonyms.txt");
    private static KeywordList keywords;

    @BeforeAll
    static void load() throws IOException {
        keywords = KeywordList.fromFile(Path.of("data", "keywords.txt"));
    }

    private static Analysis analyze(String query) throws IOException {
        return QueryScope.analyze(query, List.of(), SYNONYMS, keywords);
    }

    @Test
    void cleanRemovesInvisibleAndControlCharactersAndLimitsLength() {
        assertEquals("OOO 結局", QueryScope.clean("​ＯＯＯ\t\n 結局\u0000"));
        assertEquals("", QueryScope.clean(null));
        assertEquals("", QueryScope.clean(" ​﻿ "));
        assertEquals("a", QueryScope.clean("a\uD83D")); // 單獨的代理字元（壞掉的 emoji）
        String cats = "🐱".repeat(QueryScope.MAX_QUERY_LENGTH + 5);
        String cleaned = QueryScope.clean(cats);
        assertEquals(QueryScope.MAX_QUERY_LENGTH, cleaned.codePointCount(0, cleaned.length())); // 不會把 emoji 切半
    }

    @Test
    void splitTermsDropsDuplicatesAndLimitsCount() {
        assertEquals(List.of("安卡", "結局"), QueryScope.splitTerms("安卡  結局 安卡"));
        assertEquals(List.of("OOO"), QueryScope.splitTerms("OOO ooo"));
        assertEquals(QueryScope.MAX_TERMS, QueryScope.splitTerms("a b c d e f g h").size());
    }

    @Test
    void multiWordQueryIsSplitAndEachWordKeepsItsOwnForms() throws IOException {
        Analysis a = analyze("安卡 結局");
        assertEquals(2, a.terms().size());
        assertTrue(a.terms().get(0).getForms().contains("Ankh")); // 安卡 → 安酷 的所有寫法
        assertEquals("結局", a.terms().get(1).getName());
        assertTrue(a.terms().get(1).getForms().contains("最後")); // 同義詞表：問句常說「最後」
        assertEquals(MatchKind.EXACT, a.matches().get(0).kind());
        assertEquals("安卡 結局", a.combined().getName());
        assertTrue(a.combined().getForms().containsAll(List.of("安酷", "結局")));
    }

    @Test
    void multiWordQueryIsSearchedAsAWholeSentence() throws IOException {
        Keyword topic = QueryScope.findTopic(keywords);
        List<String> scoped = QueryScope.scopedQueries(analyze("安卡 結局"), topic, 2);
        assertEquals("安卡 結局 假面騎士OOO", scoped.get(0));
        assertTrue(scoped.get(1).startsWith("安酷 "), scoped.toString()); // 每個詞換成第一個其他寫法，整句一起搜
    }

    @Test
    void partOfAKeywordFormPullsInThatKeyword() throws IOException {
        Analysis a = analyze("塔托巴");
        assertEquals(MatchKind.PARTIAL, a.matches().get(0).kind());
        assertEquals(List.of("TaToBa COMBO"), a.matches().get(0).matchedNames());
        assertTrue(a.combined().getForms().contains("タトバコンボ"));
    }

    /** 首頁圖卡送出的電影限定組合名稱（2026-12-14 修正：超級塔托巴組合被當成錯字）。 */
    @Test
    void movieComboCardsAreFoundUnderTheNamesWebPagesUse() throws IOException {
        Analysis superTatoba = analyze("超級塔托巴組合");
        assertEquals(MatchKind.EXACT, superTatoba.matches().get(0).kind());
        assertTrue(superTatoba.combined().getForms().contains("超級鷹虎蝗"));
        assertTrue(superTatoba.suggestions().isEmpty());
        assertEquals("超級鷹虎蝗 假面騎士OOO", // 第二種搜尋寫法是網頁最常用的名稱
                QueryScope.scopedQueries(superTatoba, QueryScope.findTopic(keywords), 2).get(1));

        assertTrue(analyze("蛇龜鱷組合").combined().getForms().contains("蛇龜鱷"));

        // 一般的塔托巴不能被拉到超級塔托巴
        for (String tatoba : List.of("塔托巴", "TaToBa", "鷹虎蝗", "タトバコンボ")) {
            Keyword k = analyze(tatoba).combined();
            assertFalse(k.getForms().contains("超級鷹虎蝗"), tatoba + " → " + k.getForms());
        }
        assertFalse(analyze("組合").combined().getForms().contains("蛇龜鱷"));
    }

    @Test
    void tooShortFragmentsAreNotPartialMatches() throws IOException {
        assertEquals(MatchKind.NONE, analyze("安").matches().get(0).kind());
        assertEquals(MatchKind.NONE, analyze("騎士").matches().get(0).kind()); // 只占「假面騎士OOO」2/7
    }

    @Test
    void closeTyposAreCorrectedAutomatically() throws IOException {
        Analysis a = analyze("火野英司");
        assertEquals(MatchKind.CORRECTED, a.matches().get(0).kind());
        assertEquals(List.of("火野映司"), a.matches().get(0).matchedNames());
        assertTrue(a.combined().getForms().contains("Eiji Hino"));

        assertEquals(MatchKind.CORRECTED, analyze("Kazary").matches().get(0).kind());
    }

    @Test
    void shortUnknownWordsOnlyGetSuggestionsNotSilentCorrections() throws IOException {
        Analysis a = analyze("烏伐");
        assertEquals(MatchKind.NONE, a.matches().get(0).kind());
        assertEquals(List.of("烏伐"), a.combined().getForms()); // 不會自作主張換成烏霸
        assertTrue(a.suggestions().contains("烏霸"));

        Analysis multi = analyze("烏伐 結局");
        assertTrue(multi.suggestions().contains("烏霸 結局"));
    }

    @Test
    void everydayWordsKeepWorkingAndGetNoStrangeSuggestions() throws IOException {
        Analysis cat = analyze("貓咪");
        assertEquals(MatchKind.EXACT, cat.matches().get(0).kind());
        assertTrue(cat.suggestions().isEmpty());

        Analysis unknown = analyze("冰淇淋");
        assertEquals(MatchKind.NONE, unknown.matches().get(0).kind());
        assertEquals(List.of("冰淇淋"), unknown.combined().getForms());
    }

    @Test
    void exclusionKeywordItselfStaysAsTyped() throws IOException {
        assertEquals(List.of("安卡拉"), analyze("安卡拉").combined().getForms());
    }

    @Test
    void multiWordExclusionsIncludeEachWordsExclusions() throws IOException {
        List<String> names = QueryScope.queryExclusions("貓咪 結局", SYNONYMS).stream().map(Keyword::getName).toList();
        assertTrue(names.contains("熊貓"));
    }

    @Test
    void nonWebUrlsFromProvidersAreDropped() {
        assertTrue(SearchAggregator.isWebUrl("https://zh.wikipedia.org/wiki/假面騎士OOO"));
        assertTrue(SearchAggregator.isWebUrl("https://example.com/a b"));
        assertFalse(SearchAggregator.isWebUrl("javascript:alert(1)"));
        assertFalse(SearchAggregator.isWebUrl("not a url"));
        assertFalse(SearchAggregator.isWebUrl(""));
        assertFalse(SearchAggregator.isWebUrl("/relative/path"));
    }
}
