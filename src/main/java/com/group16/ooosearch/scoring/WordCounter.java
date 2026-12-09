package com.group16.ooosearch.scoring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;

/**
 * 計算每個關鍵字（含所有寫法）在文字中出現的次數（由 HW3 的 WordCounter 延伸）。
 *
 * 規則：
 * 1. 文字與寫法都先經過 TextNormalizer.forMatching（全形轉半形、忽略大小寫）。
 * 2. 長的寫法先比對，比對到的位置用 boolean[] 標記；之後較短的寫法不能使用已標記的位置。
 *    因此「假面騎士OOO」不會再被算成一次「OOO」，排除詞「安卡拉」也不會被算成「安卡」。
 * 3. 寫法開頭（結尾）是拼音文字的字母（拉丁、希臘、西里爾字母，含 é、ü 等重音字母）或數字時，
 *    前一個（後一個）字元不能也是這類字元，避免「Birth」比對到「Birthday」、「café」比對到「cafés」。
 *    漢字、假名、韓文沒有空白分詞，不檢查字界。
 * 4. 尋找寫法的位置用課堂的 Boyer-Moore（{@link BoyerMoore}），每個寫法的 last 表只建一次。
 */
public class WordCounter {
    private final KeywordList keywords;
    private final SynonymTable synonyms;
    private final List<BoyerMoore> matchers = new ArrayList<>();

    public WordCounter(KeywordList keywords) {
        this.keywords = keywords;
        this.synonyms = new SynonymTable(keywords);
        for (String form : synonyms.formsLongestFirst()) {
            matchers.add(new BoyerMoore(form));
        }
    }

    /** 回傳「關鍵字名稱 → 次數」，依關鍵字的順序，包含次數為 0 的關鍵字。 */
    public Map<String, Integer> count(String text) {
        String t = TextNormalizer.forMatching(text);
        boolean[] used = new boolean[t.length()];

        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Keyword keyword : keywords) {
            counts.put(keyword.getName(), 0);
        }
        for (BoyerMoore matcher : matchers) {
            String form = matcher.pattern();
            String keyword = synonyms.keywordOf(form);
            for (int i = matcher.indexIn(t, 0); i >= 0; i = matcher.indexIn(t, i + 1)) {
                int end = i + form.length();
                if (isUsed(used, i, end) || !hasWordBoundary(t, form, i, end)) {
                    continue;
                }
                for (int j = i; j < end; j++) {
                    used[j] = true;
                }
                counts.merge(keyword, 1, Integer::sum);
            }
        }
        return counts;
    }

    private static boolean isUsed(boolean[] used, int start, int end) {
        for (int i = start; i < end; i++) {
            if (used[i]) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasWordBoundary(String text, String form, int start, int end) {
        if (isWordChar(form.charAt(0)) && start > 0 && isWordChar(text.charAt(start - 1))) {
            return false;
        }
        return !(isWordChar(form.charAt(form.length() - 1))
                && end < text.length() && isWordChar(text.charAt(end)));
    }

    /** 以空白分詞的文字：數字，以及拉丁、希臘、西里爾字母（含重音字母與組合附加符號）。 */
    static boolean isWordChar(char c) {
        if (Character.isDigit(c)) {
            return true;
        }
        if (Character.getType(c) == Character.NON_SPACING_MARK) {
            return true; // 例如 e + ◌́
        }
        if (!Character.isLetter(c)) {
            return false;
        }
        Character.UnicodeScript script = Character.UnicodeScript.of(c);
        return script == Character.UnicodeScript.LATIN || script == Character.UnicodeScript.GREEK
                || script == Character.UnicodeScript.CYRILLIC;
    }
}
