package com.group16.ooosearch.scoring;

import java.util.HashMap;
import java.util.Map;

/**
 * 課堂的 Boyer-Moore 字串比對（Lec 8）：從型樣 P 的尾端往回比，不相符時查 last-occurrence 表決定跳多遠。
 *
 * <pre>
 * last(c) = c 在 P 中最後出現的位置；沒出現為 −1
 * 不相符時：i ← i + m − min(j, 1 + last(T[i]))，j ← m − 1
 * </pre>
 * 例：P = abacab → last(a) = 4、last(b) = 5、last(c) = 3、last(d) = −1。
 *
 * <p>中文字的字母表很大，所以 last 表用 HashMap 而不是陣列。最壞 O(nm + s)，但一般文字通常能一次跳過好幾個字，
 * 每個寫法的 last 表只在建立時算一次（WordCounter 對每一頁重複使用）。
 */
public final class BoyerMoore {
    private final String pattern;
    private final Map<Character, Integer> last = new HashMap<>();

    public BoyerMoore(String pattern) {
        if (pattern.isEmpty()) {
            throw new IllegalArgumentException("型樣不能是空字串");
        }
        this.pattern = pattern;
        for (int k = 0; k < pattern.length(); k++) {
            last.put(pattern.charAt(k), k); // 後面的覆蓋前面的，留下最後出現的位置
        }
    }

    public String pattern() {
        return pattern;
    }

    /** last-occurrence 函數；沒出現的字元為 −1。 */
    public int last(char c) {
        return last.getOrDefault(c, -1);
    }

    /** 從 text 的 from 位置開始，第一次出現的位置；找不到回傳 −1（和 String.indexOf 相同）。 */
    public int indexIn(String text, int from) {
        int n = text.length();
        int m = pattern.length();
        int start = Math.max(0, from);
        if (m > n - start) {
            return -1;
        }
        int i = start + m - 1;
        int j = m - 1;
        while (i < n) {
            if (text.charAt(i) == pattern.charAt(j)) {
                if (j == 0) {
                    return i; // 整個型樣都相符
                }
                i--;
                j--;
            } else {
                i += m - Math.min(j, 1 + last(text.charAt(i)));
                j = m - 1;
            }
        }
        return -1;
    }
}
