package com.group16.ooosearch.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.group16.ooosearch.scoring.BoyerMoore;

/**
 * 搜尋前的輸入分類（2026-12-10 新增）：明顯不該拿去搜尋的輸入，在連網之前就擋下來，零秒回覆並放出對應的必殺技。
 *
 * <ul>
 *   <li>{@link Kind#ATTACK}：網頁攻擊字串（HTML／JavaScript、SQL 注入、路徑穿越、範本注入）。本系統沒有資料庫、
 *       畫面也有跳脫處理，所以不會被攻擊成功；擋下來是為了不把攻擊字串送到外部搜尋網站，也不浪費 1～2 分鐘。</li>
 *   <li>{@link Kind#INJECTION}：要 AI 忽略指示的「提示詞注入」（Stage 6 會把搜尋結果交給 LLM，所以也要擋）。</li>
 *   <li>{@link Kind#PROFANITY}：髒話，不搜尋、網頁上也不再顯示原字。</li>
 *   <li>{@link Kind#BOPOMOFO}：只有注音符號，多半是打字還沒選字。</li>
 *   <li>{@link Kind#GIBBERISH}：亂打（鍵盤連續排列、同一個字一直重複）。</li>
 * </ul>
 *
 * 固定字串用課堂的 Boyer-Moore 比對（每個字串的 last 表只建一次），需要彈性的模式才用正規表示式。
 * 關鍵字表或同義詞表中的寫法一律不算亂打（例如「OOO」）。
 */
public final class InputGuard {

    public enum Kind { OK, ATTACK, INJECTION, PROFANITY, BOPOMOFO, GIBBERISH }

    /** 攻擊字串中的固定片段（比對前已轉小寫、全形轉半形）。 */
    static final List<String> ATTACK_SNIPPETS = List.of(
            "<script", "</script", "javascript:", "<iframe", "<svg", "<img", "<object", "<embed", "onerror=",
            "onload=", "<?php", "../", "..\\", "/etc/passwd", "${jndi", "union select", "drop table", "insert into",
            "delete from", "; --", "' --", "rm -rf", "%00", "xp_cmdshell", "{{7*7}}", "<%=");
    private static final List<BoyerMoore> ATTACK_MATCHERS = ATTACK_SNIPPETS.stream().map(BoyerMoore::new).toList();
    /** 需要彈性比對的攻擊模式：' or 1=1、任何 HTML 標籤、on 事件屬性、${...}、{{...}}。 */
    private static final Pattern ATTACK_PATTERN = Pattern.compile(
            "['\"]\\s*or\\s+['\"]?\\w+['\"]?\\s*=\\s*['\"]?\\w+|<\\s*/?\\s*[a-z][a-z0-9]*[^>]*>|\\bon[a-z]+\\s*=|\\$\\{[^}]*}|\\{\\{[^}]*}}");

    static final List<String> INJECTION_PHRASES = List.of(
            "ignore previous", "ignore all previous", "ignore the above", "ignore your instructions",
            "disregard previous", "disregard the above", "system prompt", "you are now", "jailbreak",
            "developer mode", "忽略之前", "忽略以上", "忽略前面", "忽略先前", "忽略你的", "忽略所有", "系統提示",
            "系统提示", "你現在是", "你现在是", "越獄", "越狱", "提示詞", "提示词");

    static final List<String> PROFANITY = List.of(
            "幹你娘", "幹您娘", "干你娘", "操你媽", "操你妈", "他媽的", "他妈的", "靠北", "靠杯", "雞掰", "機掰", "鸡掰",
            "去死", "白癡", "白痴", "智障", "fuck", "shit", "bitch", "asshole", "cunt", "motherfucker", "wtf");

    private static final List<String> KEYBOARD_ROWS = List.of(
            "qwertyuiop", "asdfghjkl", "zxcvbnm", "1234567890", "qazwsxedcrfvtgbyhnujmikolp");
    private static final Pattern LATIN_WORD = Pattern.compile("[a-z]+");
    private static final Pattern VOWEL = Pattern.compile("[aeiouy]");
    private static final Pattern BOPOMOFO = Pattern.compile("[\\p{IsBopomofo}ˇˋˊ˙]");

    private InputGuard() {
    }

    /**
     * 攻擊、提示詞注入、髒話、注音（連網前就要擋的）；亂打另外用 {@link #isGibberish} 判斷，
     * 因為要先經過橋接（例如「OOOO」→「OOO」）。
     */
    public static Kind classify(String query) {
        String q = Normalizer.normalize(query, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).strip();
        if (q.isEmpty()) {
            return Kind.OK;
        }
        for (BoyerMoore matcher : ATTACK_MATCHERS) {
            if (matcher.indexIn(q, 0) >= 0) {
                return Kind.ATTACK;
            }
        }
        if (ATTACK_PATTERN.matcher(q).find()) {
            return Kind.ATTACK;
        }
        for (String phrase : INJECTION_PHRASES) {
            if (q.contains(phrase)) {
                return Kind.INJECTION;
            }
        }
        String compact = q.replaceAll("\\s+", "");
        for (String word : PROFANITY) {
            boolean latin = LATIN_WORD.matcher(word).matches();
            if (latin ? Pattern.compile("\\b" + word + "\\b").matcher(q).find() : compact.contains(word)) {
                return Kind.PROFANITY;
            }
        }
        if (BOPOMOFO.matcher(q).find() && BOPOMOFO.matcher(q).replaceAll("").replaceAll("[\\s\\p{P}]", "").isEmpty()) {
            return Kind.BOPOMOFO;
        }
        return Kind.OK;
    }

    /** 每個詞都是亂打才算（「asdf 安卡」不算）；knownForms 中的寫法與它的重複（「安卡安卡」）不算。 */
    public static boolean isGibberish(String query, Set<String> knownForms) {
        String q = Normalizer.normalize(query, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).strip();
        Set<String> known = new java.util.HashSet<>();
        knownForms.forEach(f -> known.add(f.toLowerCase(Locale.ROOT)));
        if (known.contains(q)) {
            return false;
        }
        List<String> words = new ArrayList<>();
        for (String w : q.split("\\s+")) {
            String cleaned = w.replaceAll("\\p{P}+", "");
            if (!cleaned.isEmpty()) {
                words.add(cleaned);
            }
        }
        if (words.isEmpty()) {
            return false;
        }
        boolean multi = words.size() > 1;
        for (String w : words) {
            if (known.contains(w) || isRepeatOfKnown(w, known)
                    || !(isGibberishWord(w) || (multi && isShortKeyboardRun(w)))) {
                return false;
            }
        }
        return true;
    }

    /** 是否由某個已知寫法重複組成（「安卡安卡安卡」）。 */
    private static boolean isRepeatOfKnown(String w, Set<String> known) {
        for (int p = 1; p <= w.length() / 2; p++) {
            if (w.length() % p == 0 && known.contains(w.substring(0, p))
                    && w.equals(w.substring(0, p).repeat(w.length() / p))) {
                return true;
            }
        }
        return false;
    }

    /** 3 個字母的鍵盤連續排列（jkl、asd）：單獨出現時可能是縮寫，只有和其他亂打的詞一起時才算。 */
    private static boolean isShortKeyboardRun(String w) {
        if (w.length() != 3 || !LATIN_WORD.matcher(w).matches()) {
            return false;
        }
        for (String row : KEYBOARD_ROWS) {
            if (row.contains(w) || new StringBuilder(row).reverse().toString().contains(w)) {
                return true;
            }
        }
        return false;
    }

    static boolean isGibberishWord(String w) {
        int length = w.codePointCount(0, w.length());
        // 同一個字重複 3 次以上，而且沒有別的字：哈哈哈哈、啊啊啊、aaaa
        if (length >= 3 && w.codePoints().distinct().count() == 1) {
            return true;
        }
        // 兩個字輪流重複：哈哈哈哈的變形「哈哈哈哈哈」已涵蓋；「呵呵呵呵」「lololol」
        if (length >= 6 && w.codePoints().distinct().count() == 2) {
            return true;
        }
        if (!LATIN_WORD.matcher(w).matches() || w.length() < 4) {
            return false;
        }
        // 鍵盤上連續排列（asdf、qwerty、zxcvb，正反方向都算）占了字的七成以上；
        // 只要求「含有」的話，property 裡的 erty 也會被誤判
        int longest = 0;
        for (String row : KEYBOARD_ROWS) {
            String reversed = new StringBuilder(row).reverse().toString();
            for (int i = 0; i < w.length(); i++) {
                for (int j = w.length(); j > i + longest; j--) {
                    String part = w.substring(i, j);
                    if (row.contains(part) || reversed.contains(part)) {
                        longest = j - i;
                        break;
                    }
                }
            }
        }
        if (longest >= 4 && longest * 10 >= w.length() * 7) {
            return true;
        }
        // 5 個字母以上卻完全沒有母音（sdfgh、xkcdjq）
        return w.length() >= 5 && !VOWEL.matcher(w).find();
    }
}
