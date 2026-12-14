package com.group16.ooosearch.scoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.PageResult;
import com.group16.ooosearch.model.WebPage;

class KeywordPageScorerTest {

    private final KeywordList keywords = new KeywordList(List.of(
            new Keyword("假面騎士OOO", 5, List.of("OOO")),
            new Keyword("安酷", 4, List.of("安卡")),
            new Keyword("安卡拉", 0)));
    private final KeywordPageScorer scorer = new KeywordPageScorer();

    @Test
    void scoreIsWeightTimesCountOfBodyText() {
        String html = "<html><head><title>OOO OOO OOO</title><script>var s = '安酷';</script></head>"
                + "<body><nav>OOO</nav><p>假面騎士OOO 的主角之一是安酷，又譯安卡。</p></body></html>";
        PageResult result = scorer.score(new WebPage("https://example.com", "", html), keywords);

        assertEquals(1, result.getCount("假面騎士OOO"));
        assertEquals(2, result.getCount("安酷"));
        assertEquals(5 * 1 + 4 * 2, result.getScore());
    }

    /** 正文是平均長度 4 倍的頁面：N = 0.25 + 0.75 × 4 = 3.25。 */
    @Test
    void longPagesAreNormalizedByLength() {
        String filler = "填".repeat(4 * KeywordPageScorer.AVG_TEXT_LENGTH - "假面騎士OOO 安卡".length());
        PageResult result = scorer.score(new WebPage("https://example.com", "", "<p>假面騎士OOO 安卡" + filler + "</p>"),
                keywords);

        assertEquals(4 * KeywordPageScorer.AVG_TEXT_LENGTH, result.getTextLength());
        assertEquals(3.25, result.getLengthNorm(), 1e-9);
        assertEquals((5 + 4) / 3.25, result.getScore(), 1e-9);
        // 原公式（b = 0、β = 0）不受長度影響
        assertEquals(5 + 4, new KeywordPageScorer(0, 0).score(
                new WebPage("https://example.com", "", "<p>假面騎士OOO 安卡" + filler + "</p>"), keywords).getScore());
    }

    @Test
    void shortPagesAreNotBoosted() {
        PageResult result = scorer.score(new WebPage("https://example.com", "", "<p>OOO</p>"), keywords);

        assertEquals(1.0, result.getLengthNorm());
        assertEquals(5.0, result.getScore());
    }

    @Test
    void keywordsInTheTitleCountTitleWeightTimes() {
        PageResult result = scorer.score(new WebPage("https://example.com", "假面騎士OOO - 維基百科", "<p>安卡</p>"),
                keywords);

        assertEquals(5.0, result.getTitleScore());
        assertEquals(4 + KeywordPageScorer.TITLE_WEIGHT * 5.0, result.getScore());
        assertEquals(0, result.getCount("假面騎士OOO")); // 次數表只列正文
    }

    @Test
    void exclusionWordsInTheTitleStillDoNotCount() {
        PageResult result = scorer.score(new WebPage("https://example.com", "安卡拉 - 維基百科", "<p>土耳其首都</p>"),
                keywords);

        assertEquals(0.0, result.getScore());
    }

    @Test
    void exclusionWordsAreNotListedAndAddNothing() {
        PageResult result = scorer.score(new WebPage("https://example.com", "", "<p>安卡拉</p>"), keywords);

        assertEquals(0.0, result.getScore());
        assertFalse(result.getKeywordCounts().containsKey("安卡拉"));
        assertEquals(0, result.getCount("安酷"));
    }
}
