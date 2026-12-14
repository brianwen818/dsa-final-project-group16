package com.group16.ooosearch.scoring;

import java.util.LinkedHashMap;
import java.util.Map;

import com.group16.ooosearch.fetch.TextExtractor;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.PageResult;
import com.group16.ooosearch.model.WebPage;

/**
 * PageScorer 的正式實作（Stage 1）：抽取正文 → 計算每個關鍵字（含同義詞）的次數 → 加權加總。
 *
 * <pre>
 * S(p) = Σ_k w(k) × [ c_body(k, p) / N(p)  +  β × c_title(k, p) ]
 * N(p) = max(1, (1 − b) + b × L(p) / L̄)
 * </pre>
 *
 * <ul>
 *   <li><b>長度正規化</b>（2026-12-14）：L(p) 是正文字元數，L̄ 是平均長度。頁面是平均的 x 倍長，正文分數約除以
 *       0.25 + 0.75x（b = 0.75，BM25 的慣用值）。原本日版維基（13 萬字）只因為長就比台版維基高 3.4 倍。
 *       {@code max(1, …)}：只壓低比平均長的頁面，不放大短頁（短頁多半是影片、商品頁，關鍵字少不代表內容精）。</li>
 *   <li><b>標題加權</b>：標題（WebPage.getTitle()）裡的關鍵字，一次算 β = 10 次，不做長度正規化。
 *       標題寫著「假面騎士OOO」的專門頁面，會比只在正文客串的頁面高。</li>
 * </ul>
 * 權重為 0 的關鍵字是排除詞，只用來佔住比對位置，不列入 PageResult。標題與正文用同一個 WordCounter，
 * 長寫法優先、排除詞等規則相同。b = 0、β = 0 時就是原本的 Σ(權重 × 次數)。
 */
public class KeywordPageScorer implements PageScorer {
    /** 長度正規化的力道 b（0 = 不正規化，1 = 完全依長度比例）。 */
    public static final double LENGTH_B = 0.75;
    /** 標題權重 β：標題出現一次等於正文出現幾次。 */
    public static final int TITLE_WEIGHT = 10;
    /**
     * 平均正文長度 L̄（字元）：2026-12-14 用 TextExtractor 量 data/cache 中 2,097 個網頁的正文長度取平均
     * （中位數 2,985、第 90 百分位 23,118、最長 377,840）。寫成常數，排名才不會因為快取多了幾頁而變動。
     */
    public static final int AVG_TEXT_LENGTH = 9596;

    private final TextExtractor extractor = new TextExtractor();
    private final double lengthB;
    private final int titleWeight;
    private KeywordList cachedKeywords;
    private WordCounter cachedCounter;

    public KeywordPageScorer() {
        this(LENGTH_B, TITLE_WEIGHT);
    }

    /** 指定參數（比較用，例如 b = 0、β = 0 就是 2026-12-14 之前的公式）。 */
    public KeywordPageScorer(double lengthB, int titleWeight) {
        this.lengthB = lengthB;
        this.titleWeight = titleWeight;
    }

    public double getLengthB() {
        return lengthB;
    }

    public int getTitleWeight() {
        return titleWeight;
    }

    /** N(p)：正文分數要除以的數。 */
    public static double lengthNorm(int textLength, double b) {
        return Math.max(1, (1 - b) + b * textLength / (double) AVG_TEXT_LENGTH);
    }

    @Override
    public PageResult score(WebPage page, KeywordList keywords) {
        return score(page, extractor.extract(page.getHtml()), keywords);
    }

    /** 正文已經抽好時用（QueryAwarePageScorer 不必再抽一次）。 */
    PageResult score(WebPage page, String text, KeywordList keywords) {
        WordCounter counter = counterFor(keywords);
        Map<String, Integer> body = counter.count(text);
        Map<String, Integer> title = titleWeight > 0 && !page.getTitle().isBlank()
                ? counter.count(page.getTitle()) : Map.of();
        double bodyScore = 0;
        double titleScore = 0;
        Map<String, Integer> shown = new LinkedHashMap<>();
        for (Keyword keyword : keywords) {
            int count = body.get(keyword.getName());
            bodyScore += keyword.getWeight() * count;
            titleScore += keyword.getWeight() * title.getOrDefault(keyword.getName(), 0);
            if (keyword.getWeight() > 0) {
                shown.put(keyword.getName(), count);
            }
        }
        double norm = lengthNorm(text.length(), lengthB);
        double score = bodyScore / norm + titleWeight * titleScore;
        return new PageResult(page, score, shown, text.length(), norm, titleScore);
    }

    /** 同一組關鍵字重複使用同一個 WordCounter，不必每頁都重建同義詞表。 */
    private WordCounter counterFor(KeywordList keywords) {
        if (keywords != cachedKeywords) {
            cachedKeywords = keywords;
            cachedCounter = new WordCounter(keywords);
        }
        return cachedCounter;
    }
}
