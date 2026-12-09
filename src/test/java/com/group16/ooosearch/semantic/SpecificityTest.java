package com.group16.ooosearch.semantic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.WebPage;

/** 擴充詞的專屬程度 spec(x) = f_OOO / (f_OOO + f_bg)（Proposal 2.1 用在擴充詞上）。 */
class SpecificityTest {

    @Test
    void specificityFollowsTheProposalFormula() {
        BackgroundTerms bg = new BackgroundTerms(Map.of("登場", 100), 10_000); // f_bg = 0.01
        assertEquals(0.5, bg.specificity("登場", 0.01), 1e-9);
        assertEquals(1.0, bg.specificity("暹羅貓", 0.002), 1e-9); // 背景沒出現
        assertEquals(1.0, bg.specificity("沒出現", 0), 1e-9);
        assertFalse(new BackgroundTerms(Path.of("no-such-file.tsv")).isAvailable());
    }

    @Test
    void wordsMoreCommonInOtherSeriesAreDropped() {
        KeywordList dictionary = new KeywordList(List.of(new Keyword("核心硬幣", 4.5), new Keyword("紫色硬幣", 1),
                new Keyword("滿裝瓶", 1)));
        Tokenizer tokenizer = new Tokenizer(Path.of("data", "stopwords.txt"), dictionary);
        String body = "<p>核心硬幣 紫色硬幣 滿裝瓶 。核心硬幣 紫色硬幣 滿裝瓶 。</p>";
        List<WebPage> pages = List.of(new WebPage("https://a.test/1", "", body),
                new WebPage("https://a.test/2", "", body));
        // 滿裝瓶（假面騎士 Build 的道具）在背景中很常見
        BackgroundTerms bg = new BackgroundTerms(Map.of("滿裝瓶", 5_000), 10_000);

        List<String> withSpec = words(new TfIdfAnalyzer(tokenizer, bg).extractTopK(pages, Set.of("核心硬幣"), 5));
        List<String> without = words(new TfIdfAnalyzer(tokenizer).extractTopK(pages, Set.of("核心硬幣"), 5));
        assertTrue(without.contains("滿裝瓶"), without.toString());
        assertFalse(withSpec.contains("滿裝瓶"), withSpec.toString());
        assertTrue(withSpec.contains("紫色硬幣"), withSpec.toString());
    }

    @Test
    void measureWordsAndSegmentationFragmentsAreNotExpansions() {
        SemanticKeywordExpander expander = new SemanticKeywordExpander(Path.of("data", "stopwords.txt"));
        for (String bad : List.of("一枚", "兩枚", "三個", "所開發", "碎成", "體內成")) {
            assertFalse(expander.isUseful(bad, Set.of()), bad);
        }
        for (String good : List.of("暹羅貓", "外科", "人造", "結篇", "成員")) {
            assertTrue(expander.isUseful(good, Set.of()), good);
        }
    }

    private static List<String> words(List<TfIdfAnalyzer.CandidateWord> candidates) {
        return candidates.stream().map(TfIdfAnalyzer.CandidateWord::getWord).toList();
    }
}
