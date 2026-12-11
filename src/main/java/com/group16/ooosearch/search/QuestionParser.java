package com.group16.ooosearch.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.huaban.analysis.jieba.JiebaSegmenter;

/**
 * 把問句改寫成關鍵詞（2026-12-10 新增）：使用者常直接問問題，例如「安卡最後怎麼了？」「Who is Ankh?」，
 * 整句拿去比對幾乎不會出現在網頁中，所以先拆出關鍵詞，再當成多詞查詢搜尋（「安卡 最後」）。
 *
 * <ol>
 *   <li>先找出句子中已知的寫法（關鍵字表與同義詞表，長的優先），整個當成一個詞，不會被切碎（「Core Medal」「獅虎豹組合」）。</li>
 *   <li>剩下的文字以標點、空白與疑問詞／虛詞（什麼、為什麼、是、的、what、is…）切開。</li>
 *   <li>中文片段 3 個字以上再用 jieba 斷詞，只留 2 個字以上的詞；英文去掉停用詞。</li>
 * </ol>
 * 只有「看起來像問句」時才改寫（有問號、疑問詞，或是沒有空白的長句），一般的「安卡 結局」維持原樣。
 */
public final class QuestionParser {
    private static final Pattern PUNCT = Pattern.compile("[\\p{P}\\p{S}&&[^ー・#]]+");
    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");

    /** 中文疑問詞與虛詞（長的放前面，先切長的）。 */
    static final List<String> ZH_FUNCTION_WORDS = sortedLongestFirst(List.of(
            "請問", "请问", "請說明", "請介紹", "告訴我", "介紹一下", "說明一下", "一下",
            "為什麼", "为什么", "為何", "怎麼樣", "怎么样", "怎麼了", "怎么了", "怎麼", "怎么", "如何",
            "是什麼", "是什么", "什麼", "甚麼", "什么", "是誰", "是谁", "哪一個", "哪一个", "哪個", "哪个", "哪些",
            "哪裡", "哪里", "哪一", "多少", "幾個", "几个", "有沒有", "有没有", "是不是", "到底", "關於", "关于",
            "嗎", "吗", "呢", "吧", "啊", "了", "的", "是", "在", "和", "與", "与", "跟", "及", "或", "有", "被",
            "誰", "谁", "哪", "會", "会", "要", "能", "可以", "我", "你", "他", "她", "它", "們", "们", "這", "这", "那",
            "中", "裡", "里", "對", "对", "把", "讓", "让", "都", "也", "還", "还", "就", "又", "很"));

    /** 英文停用詞。 */
    static final Set<String> EN_STOPWORDS = Set.of(
            "what", "whats", "who", "whos", "whom", "which", "when", "where", "why", "how", "is", "are", "was", "were",
            "be", "been", "do", "does", "did", "the", "a", "an", "of", "in", "on", "at", "to", "for", "with", "and",
            "or", "about", "tell", "me", "please", "explain", "describe", "can", "could", "you", "i", "his", "her",
            "their", "its", "it", "he", "she", "they", "this", "that", "these", "those", "there", "has", "have", "had",
            "from", "by", "as", "into", "s", "kind", "type", "show", "find", "search", "info", "information");

    private static final JiebaSegmenter JIEBA = new JiebaSegmenter();

    private QuestionParser() {
    }

    /** 是否像問句：有問號、疑問詞、英文疑問詞開頭，或是沒有空白的長中文句子。 */
    public static boolean looksLikeQuestion(String query) {
        String q = query.strip();
        if (q.contains("?") || q.contains("？")) {
            return true;
        }
        String lower = q.toLowerCase(Locale.ROOT);
        for (String w : List.of("什麼", "什么", "甚麼", "為什麼", "为什么", "怎麼", "怎么", "如何", "是誰", "是谁",
                "哪個", "哪些", "哪裡", "多少", "嗎", "吗", "請問", "告訴我")) {
            if (q.contains(w)) {
                return true;
            }
        }
        String first = lower.split("\\s+")[0];
        if (Set.of("what", "who", "which", "when", "where", "why", "how", "is", "are", "does", "do", "tell")
                .contains(first) && lower.split("\\s+").length >= 2) {
            return true;
        }
        return !q.contains(" ") && HAN.matcher(q).find() && q.codePointCount(0, q.length()) >= 8;
    }

    /**
     * 拆出關鍵詞。knownForms：關鍵字表與同義詞表中的所有寫法。拆不出任何詞時回傳 [原查詢]。
     */
    public static List<String> keyTerms(String query, Set<String> knownForms) {
        String text = Normalizer.normalize(query, Normalizer.Form.NFKC);
        Set<String> terms = new LinkedHashSet<>();

        // 1. 已知寫法（長的優先）整個保留，原位置換成空白
        List<String> forms = sortedLongestFirst(new ArrayList<>(knownForms));
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder rest = new StringBuilder(text);
        List<int[]> found = new ArrayList<>();
        for (String form : forms) {
            String f = form.toLowerCase(Locale.ROOT);
            if (f.codePointCount(0, f.length()) < 2) {
                continue;
            }
            for (int i = lower.indexOf(f); i >= 0; i = lower.indexOf(f, i + 1)) {
                int end = i + f.length();
                if (overlaps(found, i, end) || !latinBoundary(lower, i, end)) {
                    continue;
                }
                found.add(new int[] {i, end});
                for (int k = i; k < end; k++) {
                    rest.setCharAt(k, ' ');
                }
            }
        }
        found.sort(Comparator.comparingInt(a -> a[0]));
        for (int[] span : found) {
            terms.add(text.substring(span[0], span[1]));
        }

        // 2. 剩下的文字：標點與疑問詞切開
        String remaining = PUNCT.matcher(rest.toString()).replaceAll(" ");
        for (String w : ZH_FUNCTION_WORDS) {
            if (w.length() >= 2) { // 單字的虛詞（是、中、有…）可能是詞的一部分（「劇中」），斷詞後再丟
                remaining = remaining.replace(w, " ");
            }
        }
        for (String chunk : remaining.strip().split("\\s+")) {
            if (chunk.isEmpty()) {
                continue;
            }
            if (HAN.matcher(chunk).find()) {
                addChinese(chunk, terms);
            } else {
                String w = chunk.toLowerCase(Locale.ROOT);
                if (!EN_STOPWORDS.contains(w) && w.length() >= 2) {
                    terms.add(chunk);
                }
            }
        }
        List<String> result = new ArrayList<>(terms);
        if (result.isEmpty()) {
            return List.of(query.strip());
        }
        return result.subList(0, Math.min(QueryScope.MAX_TERMS, result.size()));
    }

    /** 中文片段用 jieba 斷詞，只留 2 個字以上、不是虛詞的詞。 */
    private static void addChinese(String chunk, Set<String> terms) {
        for (String token : JIEBA.sentenceProcess(chunk)) {
            String t = token.strip();
            if (t.codePointCount(0, t.length()) >= 2 && !ZH_FUNCTION_WORDS.contains(t)) {
                terms.add(t);
            }
        }
    }

    private static boolean overlaps(List<int[]> spans, int start, int end) {
        for (int[] s : spans) {
            if (start < s[1] && s[0] < end) {
                return true;
            }
        }
        return false;
    }

    /** 英文寫法前後不能緊接英文字母（「Uva」不能比對到「Uvalde」）。 */
    private static boolean latinBoundary(String text, int start, int end) {
        boolean startOk = start == 0 || !Character.isLetterOrDigit(text.charAt(start - 1))
                || !isLatin(text.charAt(start)) || !isLatin(text.charAt(start - 1));
        boolean endOk = end >= text.length() || !Character.isLetterOrDigit(text.charAt(end))
                || !isLatin(text.charAt(end - 1)) || !isLatin(text.charAt(end));
        return startOk && endOk;
    }

    private static boolean isLatin(char c) {
        return Character.isLetterOrDigit(c) && Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN
                || Character.isDigit(c);
    }

    private static List<String> sortedLongestFirst(List<String> words) {
        List<String> sorted = new ArrayList<>(words);
        sorted.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        return sorted;
    }
}
