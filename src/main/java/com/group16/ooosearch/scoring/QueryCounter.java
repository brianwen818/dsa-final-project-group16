package com.group16.ooosearch.scoring;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;

/**
 * 計算查詢詞（含所有寫法）在一段文字中出現的次數。
 *
 * <p>計數規則與 Stage 1 相同（長的寫法優先、英文字界），並沿用兩種排除詞：
 * 關鍵字表中權重為 0 的詞（例如查「安卡」時不算「安卡拉」），
 * 以及查詢詞自己的排除詞（例如查「貓」時不算「熊貓」「貓頭鷹」，來自 data/query-synonyms.txt）。
 * 排除詞只佔住比對位置，不計次數。
 *
 * <p>多詞查詢（例如「安卡 結局」）的每個詞分開計數：{@link #match} 另外回傳「涵蓋了幾個詞」，
 * 讓同時提到「安卡」與「結局」的段落排在只提到其中一個的前面。
 * 同一個寫法只會算給第一個擁有它的詞；和排除詞相同的寫法以查詢詞為準（使用者明確要查的詞不會被排除）。
 */
public class QueryCounter {
    private final Keyword query;
    private final List<Keyword> terms;
    private final List<Keyword> queryExclusions;
    private KeywordList cachedKeywords;
    private WordCounter cachedCounter;

    /** 一段文字的比對結果：所有詞的總次數、出現了幾個詞、共有幾個詞。 */
    public record Match(int total, int matchedTerms, int termCount) {
        /** 出現的詞數 ÷ 詞數（0–1）。 */
        public double coverage() {
            return termCount == 0 ? 0 : (double) matchedTerms / termCount;
        }
    }

    public QueryCounter(Keyword query, List<Keyword> queryExclusions) {
        this(query, List.of(query), queryExclusions);
    }

    /**
     * @param query 整個查詢（名稱與所有寫法；段落摘要找第一個命中位置時使用）
     * @param terms 多詞查詢的每個詞；單詞查詢時為 [query]
     */
    public QueryCounter(Keyword query, List<Keyword> terms, List<Keyword> queryExclusions) {
        this.query = query;
        this.terms = terms.isEmpty() ? List.of(query) : List.copyOf(terms);
        this.queryExclusions = List.copyOf(queryExclusions);
    }

    public Keyword getQuery() {
        return query;
    }

    /** text 必須是已抽取的正文（不是原始 HTML）。keywords 只用來取出其中的排除詞。 */
    public int count(String text, KeywordList keywords) {
        return match(text, keywords).total();
    }

    /** 同 {@link #count}，另外回傳涵蓋了幾個詞。 */
    public Match match(String text, KeywordList keywords) {
        return match(text, "", 0, keywords);
    }

    /**
     * 正文加上標題：標題裡的每次出現算 titleWeight 次（標題加權，見 KeywordPageScorer）。
     * 一個詞只要出現在正文或標題，就算涵蓋到。
     */
    public Match match(String text, String title, int titleWeight, KeywordList keywords) {
        Map<String, Integer> counts = counterFor(keywords).count(text);
        Map<String, Integer> titleCounts = titleWeight > 0 && title != null && !title.isBlank()
                ? counterFor(keywords).count(title) : Map.of();
        int total = 0;
        int matched = 0;
        for (int i = 0; i < terms.size(); i++) {
            int c = counts.getOrDefault(termLabel(i), 0) + titleWeight * titleCounts.getOrDefault(termLabel(i), 0);
            total += c;
            if (c > 0) {
                matched++;
            }
        }
        return new Match(total, matched, terms.size());
    }

    /** 每個詞在 WordCounter 中的名稱（加上編號，避免和排除詞同名）。 */
    private static String termLabel(int i) {
        return "\u0000term" + i;
    }

    private WordCounter counterFor(KeywordList keywords) {
        if (keywords != cachedKeywords || cachedCounter == null) {
            Set<String> used = new HashSet<>();
            List<Keyword> list = new ArrayList<>();
            for (int i = 0; i < terms.size(); i++) {
                List<String> forms = unusedForms(terms.get(i).getForms(), used);
                if (!forms.isEmpty()) {
                    list.add(new Keyword(termLabel(i), 1, forms));
                }
            }
            List<Keyword> exclusions = new ArrayList<>();
            for (Keyword keyword : keywords) {
                if (keyword.getWeight() == 0) {
                    exclusions.add(keyword);
                }
            }
            exclusions.addAll(queryExclusions);
            for (int i = 0; i < exclusions.size(); i++) {
                List<String> forms = unusedForms(exclusions.get(i).getForms(), used);
                if (!forms.isEmpty()) {
                    list.add(new Keyword("\u0000exclude" + i, 0, forms));
                }
            }
            cachedKeywords = keywords;
            cachedCounter = new WordCounter(new KeywordList(list));
        }
        return cachedCounter;
    }

    /** forms 中正規化後還沒被用過的寫法（並把它們記為已用）；保留第一個寫法當名稱。 */
    private static List<String> unusedForms(List<String> forms, Set<String> used) {
        List<String> result = new ArrayList<>();
        for (String form : forms) {
            String normalized = TextNormalizer.forMatching(form);
            if (!normalized.isEmpty() && used.add(normalized)) {
                result.add(form);
            }
        }
        return result;
    }
}
