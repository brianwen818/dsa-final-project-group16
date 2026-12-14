package com.group16.ooosearch.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 單一網頁的計分結果（Stage 1 的輸出）：分數與各關鍵字在正文出現的次數，
 * 以及計分的細節（正文長度、長度正規化的除數、標題分數），見 KeywordPageScorer。
 */
public class PageResult {
    private final WebPage page;
    private final double score;
    private final Map<String, Integer> keywordCounts;
    private final int textLength;
    private final double lengthNorm;
    private final double titleScore;

    /** keywordCounts 的 key 是關鍵字名稱，順序會被保留。 */
    public PageResult(WebPage page, double score, Map<String, Integer> keywordCounts) {
        this(page, score, keywordCounts, 0, 1, 0);
    }

    /**
     * @param textLength 正文字元數
     * @param lengthNorm 正文分數除以的數（N(p) ≥ 1；1 表示沒有被壓低）
     * @param titleScore 標題的 Σ 權重 × 次數（還沒乘上標題權重）
     */
    public PageResult(WebPage page, double score, Map<String, Integer> keywordCounts,
                      int textLength, double lengthNorm, double titleScore) {
        this.page = page;
        this.score = score;
        this.keywordCounts = Collections.unmodifiableMap(new LinkedHashMap<>(keywordCounts));
        this.textLength = textLength;
        this.lengthNorm = lengthNorm;
        this.titleScore = titleScore;
    }

    public int getTextLength() {
        return textLength;
    }

    public double getLengthNorm() {
        return lengthNorm;
    }

    public double getTitleScore() {
        return titleScore;
    }

    public WebPage getPage() {
        return page;
    }

    public double getScore() {
        return score;
    }

    public Map<String, Integer> getKeywordCounts() {
        return keywordCounts;
    }

    /** 回傳某個關鍵字的出現次數；沒有統計到的關鍵字回傳 0。 */
    public int getCount(String keywordName) {
        return keywordCounts.getOrDefault(keywordName, 0);
    }
}
