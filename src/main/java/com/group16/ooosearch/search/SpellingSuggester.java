package com.group16.ooosearch.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * 錯字與相近寫法的比對（「你是不是要找…」）。
 *
 * <p>兩個詞的相似度用課堂的 LCS（最長共同子序列）動態規劃計算：
 * <pre>
 * L[i][j] = L[i−1][j−1] + 1              （a[i] = b[j]）
 *         = max( L[i−1][j], L[i][j−1] )   （a[i] ≠ b[j]）
 * similarity(a, b) = L[n][m] / max(n, m)
 * </pre>
 * 例如「火野英司」與「火野映司」的 LCS 是「火野司」，相似度 3/4 = 0.75；「烏伐」與「烏霸」是 1/2 = 0.5。
 * 時間 O(nm)。候選寫法約 200 個、每個不超過 20 字，一次比對全部也只要幾十萬步。
 *
 * <p>前 k 個最相近的候選用 PriorityQueue（大小 k 的最小堆積）挑出，O(N log k)。
 */
public final class SpellingSuggester {
    /** 相似度至少這麼高才當成「你是不是要找」的建議。 */
    public static final double SUGGEST_THRESHOLD = 0.5;
    /** 相似度至少這麼高、而且兩個詞都至少 {@link #AUTO_MIN_LENGTH} 個字，才直接當成同一個詞（自動更正）。 */
    public static final double AUTO_THRESHOLD = 0.75;
    public static final int AUTO_MIN_LENGTH = 4;

    /** 一個候選寫法與它代表的詞（例如寫法「Uva」代表「烏霸」）。 */
    public record Candidate(String form, String canonical) {
    }

    /** 比對結果：候選、相似度。 */
    public record Match(Candidate candidate, double similarity) {
    }

    private SpellingSuggester() {
    }

    /** LCS 的長度（不分大小寫），O(nm) 動態規劃；只保留兩列，空間 O(m)。 */
    public static int lcsLength(String a, String b) {
        int[] x = codePoints(a);
        int[] y = codePoints(b);
        int[] prev = new int[y.length + 1];
        int[] cur = new int[y.length + 1];
        for (int i = 1; i <= x.length; i++) {
            for (int j = 1; j <= y.length; j++) {
                cur[j] = x[i - 1] == y[j - 1] ? prev[j - 1] + 1 : Math.max(prev[j], cur[j - 1]);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[y.length];
    }

    /** LCS 長度 ÷ 較長者的長度（以字元計，emoji 等算一個字）；有任一個是空字串時為 0。 */
    public static double similarity(String a, String b) {
        int n = codePoints(a).length;
        int m = codePoints(b).length;
        if (n == 0 || m == 0) {
            return 0;
        }
        return (double) lcsLength(a, b) / Math.max(n, m);
    }

    /** 相似度 ≥ minSimilarity 的前 k 個候選，由高到低；同一個 canonical 只留最相近的寫法。 */
    public static List<Match> closest(String term, List<Candidate> candidates, int k, double minSimilarity) {
        Map<String, Match> bestPerCanonical = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            double s = similarity(term, candidate.form());
            if (s < minSimilarity) {
                continue;
            }
            Match old = bestPerCanonical.get(candidate.canonical());
            if (old == null || s > old.similarity()) {
                bestPerCanonical.put(candidate.canonical(), new Match(candidate, s));
            }
        }
        Comparator<Match> order = Comparator.comparingDouble(Match::similarity)
                .thenComparing(m -> m.candidate().canonical(), Comparator.reverseOrder());
        PriorityQueue<Match> heap = new PriorityQueue<>(order); // 最小堆積：堆頂是目前最不像的
        for (Match match : bestPerCanonical.values()) {
            heap.offer(match);
            if (heap.size() > k) {
                heap.poll();
            }
        }
        List<Match> result = new ArrayList<>();
        while (!heap.isEmpty()) {
            result.add(0, heap.poll());
        }
        return result;
    }

    /** 是否相近到可以直接當成同一個詞（不必問使用者）。 */
    public static boolean isAutoCorrection(String term, Match match) {
        return match.similarity() >= AUTO_THRESHOLD
                && codePoints(term).length >= AUTO_MIN_LENGTH
                && codePoints(match.candidate().form()).length >= AUTO_MIN_LENGTH;
    }

    private static int[] codePoints(String s) {
        return s.toLowerCase(Locale.ROOT).codePoints().toArray();
    }
}
