package com.group16.ooosearch.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.group16.ooosearch.search.SpellingSuggester.Candidate;

class SpellingSuggesterTest {

    @Test
    void lcsMatchesTheLectureExamples() {
        assertEquals(4, SpellingSuggester.lcsLength("ABCBDAB", "BDCABA")); // 課本例：BCBA
        assertEquals(0, SpellingSuggester.lcsLength("", "abc"));
        assertEquals(3, SpellingSuggester.lcsLength("火野英司", "火野映司"));
        assertEquals(4, SpellingSuggester.lcsLength("ANKH", "ankh")); // 不分大小寫
    }

    @Test
    void emojiCountsAsOneCharacter() {
        assertEquals(1.0, SpellingSuggester.similarity("🐱", "🐱"));
        assertEquals(0.5, SpellingSuggester.similarity("🐱a", "🐱b"));
        assertEquals(0.0, SpellingSuggester.similarity("", ""));
    }

    @Test
    void closestKeepsTheBestFormPerKeywordAndSortsBySimilarity() {
        List<Candidate> candidates = List.of(
                new Candidate("烏霸", "烏霸"), new Candidate("Uva", "烏霸"),
                new Candidate("安卡", "安酷"), new Candidate("火野映司", "火野映司"));
        List<SpellingSuggester.Match> result = SpellingSuggester.closest("烏伐", candidates, 3, 0.5);
        assertEquals(1, result.size());
        assertEquals("烏霸", result.get(0).candidate().canonical());

        List<SpellingSuggester.Match> two = SpellingSuggester.closest("火野英", candidates, 2, 0.1);
        assertEquals("火野映司", two.get(0).candidate().canonical());
    }

    @Test
    void autoCorrectionNeedsLongWordsAndHighSimilarity() {
        Candidate eiji = new Candidate("火野映司", "火野映司");
        assertTrue(SpellingSuggester.isAutoCorrection("火野英司", new SpellingSuggester.Match(eiji, 0.75)));
        Candidate uva = new Candidate("烏霸", "烏霸");
        assertFalse(SpellingSuggester.isAutoCorrection("烏伐", new SpellingSuggester.Match(uva, 0.5)));
        assertFalse(SpellingSuggester.isAutoCorrection("安全", new SpellingSuggester.Match(new Candidate("安卡", "安酷"), 0.5)));
    }
}
