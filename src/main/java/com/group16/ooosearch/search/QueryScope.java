package com.group16.ooosearch.search;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;

/**
 * 把使用者的查詢限定在《假面騎士OOO》的範圍內（Stage 3）。
 *
 * <p>使用者可能輸入和 OOO 無關的詞（例如「貓咪」）。直接拿去搜尋只會找到一般講貓的網頁，
 * 所以送給外部搜尋來源前，先在查詢後面加上主題名稱「假面騎士OOO」；查詢本身已經提到 OOO 時不再加。
 * 查詢詞的其他寫法與排除詞（例如「貓咪」的「貓」「猫」，以及要排除的「熊貓」）來自 {@code data/query-synonyms.txt}。
 */
public final class QueryScope {
    /** 加在查詢後面的主題名稱。 */
    public static final String TOPIC = "假面騎士OOO";
    /** OOO 裡找不到時，改找整個假面騎士系列的網站（RealSearchEngine 的假面騎士備援）。 */
    public static final String FRANCHISE = "假面騎士";

    private QueryScope() {
    }

    /**
     * 把查詢包成一個 Keyword：名稱是查詢本身，其他寫法來自同義詞表。
     * 同義詞表每行格式為「寫法1 | 寫法2, 寫法3, ... | !排除1, !排除2」，查詢等於該行任一寫法（不分大小寫）時，整行都算進來。
     * 檔案不存在時只用查詢本身。
     */
    public static Keyword queryKeyword(String query, Path synonymsFile) throws IOException {
        return queryKeyword(query, synonymsFile, new KeywordList());
    }

    /**
     * 同上；查詢剛好是 OOO 關鍵字的某種寫法時（例如「核心硬幣」），也沿用關鍵字表中的所有寫法
     * （「核心硬币」「コアメダル」），否則簡體或日文網頁會被當成沒提到查詢詞。
     */
    public static Keyword queryKeyword(String query, Path synonymsFile, KeywordList keywords) throws IOException {
        return queryKeyword(query, List.of(), synonymsFile, keywords);
    }

    /**
     * 同上，再加上翻譯結果（{@link QueryTranslator}，例如法文「chat」→「貓」「ネコ」）。
     * 名稱仍是原查詢；別名依序為翻譯結果，以及原查詢與每個翻譯在關鍵字表、同義詞表中的其他寫法
     * （「chat」→「貓」→ 同義詞表「貓咪」那一行）。
     */
    public static Keyword queryKeyword(String query, List<String> translations, Path synonymsFile,
                                       KeywordList keywords) throws IOException {
        return analyze(query, translations, synonymsFile, keywords).combined();
    }

    /** 只用關鍵字表、同義詞表（含翻譯）比對到的寫法；不做部分比對與錯字更正。 */
    private static Keyword exactKeyword(String query, List<String> translations, Path synonymsFile,
                                        KeywordList keywords) throws IOException {
        String q = query.strip();
        List<String> terms = terms(q, translations);
        Set<String> aliases = new LinkedHashSet<>(terms.subList(1, terms.size()));
        for (String term : terms) {
            for (Keyword keyword : keywords) {
                if (keyword.getWeight() > 0 && keyword.getForms().stream().anyMatch(f -> f.equalsIgnoreCase(term))) {
                    aliases.addAll(keyword.getForms());
                }
            }
            for (List<String> line : matchingLines(term, synonymsFile)) {
                line.stream().filter(f -> !isExclusion(f)).forEach(aliases::add);
            }
        }
        aliases.removeIf(f -> f.equalsIgnoreCase(q));
        return new Keyword(q, 1.0, new ArrayList<>(aliases));
    }

    // ------------------------------------------------------------------
    // 任意輸入：清理、多詞查詢、部分比對、錯字更正（2026-12-10 新增）
    // ------------------------------------------------------------------

    /** 查詢最多幾個字（以字元計，emoji 算一個字）；更長的部分捨去。 */
    public static final int MAX_QUERY_LENGTH = 100;
    /** 多詞查詢最多取幾個詞。 */
    public static final int MAX_TERMS = 6;
    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}\\p{Cs}\\p{Co}\\p{Cn}]");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cc}");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern CJK_CHAR = Pattern.compile("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}]");

    /** 每個詞怎麼被認出來的。 */
    public enum MatchKind {
        /** 等於關鍵字表或同義詞表中的某個寫法 */
        EXACT,
        /** 只靠翻譯（{@link QueryTranslator}）找到其他寫法 */
        TRANSLATED,
        /** 是某個寫法的一部分，例如「塔托巴」是「塔托巴組合」的一部分 */
        PARTIAL,
        /** 和某個寫法非常接近（錯字），例如「火野英司」→「火野映司」 */
        CORRECTED,
        /** 都比對不到，只用原詞搜尋 */
        NONE
    }

    /** 一個詞的比對結果：matchedNames 是比對到的關鍵字（或同義詞表那一行的第一個寫法）。 */
    public record TermMatch(String term, MatchKind kind, List<String> matchedNames) {
    }

    /**
     * 查詢的分析結果。
     *
     * @param combined    整個查詢當成一個 Keyword：名稱是查詢本身，其他寫法是所有詞的所有寫法（搜尋與段落摘要用）
     * @param terms       每個詞各自的 Keyword（計算「涵蓋幾個詞」用）；單詞查詢時只有 combined 一個
     * @param matches     每個詞怎麼被認出來的（網頁上說明給使用者看）
     * @param suggestions 「你是不是要找」：把比對不到的詞換成最相近的關鍵字後的完整查詢，最多 3 個
     */
    public record Analysis(Keyword combined, List<Keyword> terms, List<TermMatch> matches, List<String> suggestions) {
    }

    /**
     * 清理使用者輸入：全形轉半形（NFKC）、控制字元換成空白、移除看不見的字元（零寬空白、單獨的代理字元等）、
     * 合併空白，最後只保留前 {@link #MAX_QUERY_LENGTH} 個字（不會把 emoji 切成兩半）。null 視為空字串。
     */
    public static String clean(String raw) {
        String s = cleanWithoutLimit(raw);
        if (s.codePointCount(0, s.length()) > MAX_QUERY_LENGTH) {
            s = s.substring(0, s.offsetByCodePoints(0, MAX_QUERY_LENGTH)).strip();
        }
        return s;
    }

    /** 清理後是否超過 {@link #MAX_QUERY_LENGTH} 個字（網站用來提醒使用者，而不是默默截斷）。 */
    public static boolean isTooLong(String raw) {
        String s = cleanWithoutLimit(raw);
        return s.codePointCount(0, s.length()) > MAX_QUERY_LENGTH;
    }

    private static String cleanWithoutLimit(String raw) {
        if (raw == null) {
            return "";
        }
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        s = CONTROL.matcher(s).replaceAll(" ");
        s = INVISIBLE.matcher(s).replaceAll("");
        return SPACES.matcher(s).replaceAll(" ").strip();
    }

    /** 以空白切成多個詞（不分大小寫去除重複），最多 {@link #MAX_TERMS} 個。 */
    public static List<String> splitTerms(String query) {
        Map<String, String> unique = new LinkedHashMap<>();
        for (String word : SPACES.split(query.strip())) {
            if (!word.isEmpty() && unique.size() < MAX_TERMS) {
                unique.putIfAbsent(word.toLowerCase(Locale.ROOT), word);
            }
        }
        return new ArrayList<>(unique.values());
    }

    /**
     * 分析查詢：單詞查詢沿用原本的比對（加上翻譯）；多詞查詢（例如「安卡 結局」）每個詞各自比對。
     * 每個詞依序嘗試：完全相同 → 是某個寫法的一部分 → 錯字更正（LCS 相似度，見 {@link SpellingSuggester}）。
     */
    public static Analysis analyze(String query, List<String> translations, Path synonymsFile, KeywordList keywords)
            throws IOException {
        String q = query.strip();
        Map<String, List<String>> groups = groups(synonymsFile, keywords);
        List<String> words = splitTerms(q);
        if (words.size() <= 1 || !translations.isEmpty()) {
            Term term = term(q, translations, synonymsFile, keywords, groups);
            return new Analysis(term.keyword(), List.of(term.keyword()), List.of(term.match()),
                    suggestions(q, List.of(term.match()), groups));
        }
        List<Keyword> terms = new ArrayList<>();
        List<TermMatch> matches = new ArrayList<>();
        Set<String> aliases = new LinkedHashSet<>();
        for (String word : words) {
            Term term = term(word, List.of(), synonymsFile, keywords, groups);
            terms.add(term.keyword());
            matches.add(term.match());
            aliases.addAll(term.keyword().getForms());
        }
        aliases.removeIf(f -> f.equalsIgnoreCase(q));
        return new Analysis(new Keyword(q, 1.0, new ArrayList<>(aliases)), List.copyOf(terms), List.copyOf(matches),
                suggestions(q, matches, groups));
    }

    private record Term(Keyword keyword, TermMatch match) {
    }

    private static final Pattern EPISODE = Pattern.compile("^第(\\d{1,2})[集話话回]$");

    private static Term term(String word, List<String> translations, Path synonymsFile, KeywordList keywords,
                             Map<String, List<String>> groups) throws IOException {
        java.util.regex.Matcher episode = EPISODE.matcher(word);
        if (episode.matches()) { // 集數：網頁上「第13話」「第13集」兩種寫法都有
            String n = episode.group(1);
            List<String> aliases = new ArrayList<>(List.of("第" + n + "話", "第" + n + "集", "第" + n + "话", "第" + n + "回"));
            aliases.removeIf(a -> a.equals(word));
            return new Term(new Keyword(word, 1.0, aliases), new TermMatch(word, MatchKind.EXACT, List.of()));
        }
        Keyword exact = exactKeyword(word, translations, synonymsFile, keywords);
        if (!exact.getAliases().isEmpty() || isKnownForm(word, groups)) {
            List<String> names = namesContaining(exact.getForms(), groups);
            MatchKind kind = isKnownForm(word, groups) ? MatchKind.EXACT : MatchKind.TRANSLATED;
            return new Term(exact, new TermMatch(word, kind, names));
        }
        List<String> partial = partialMatches(word, groups);
        if (!partial.isEmpty()) {
            return new Term(withGroups(word, partial, groups), new TermMatch(word, MatchKind.PARTIAL, partial));
        }
        List<SpellingSuggester.Match> close = SpellingSuggester.closest(word, candidates(groups), 1,
                SpellingSuggester.AUTO_THRESHOLD);
        if (!close.isEmpty() && SpellingSuggester.isAutoCorrection(word, close.get(0))) {
            List<String> names = List.of(close.get(0).candidate().canonical());
            return new Term(withGroups(word, names, groups), new TermMatch(word, MatchKind.CORRECTED, names));
        }
        return new Term(exact, new TermMatch(word, MatchKind.NONE, List.of()));
    }

    /**
     * 「寫法 → 同一組的所有寫法」：關鍵字表（權重 &gt; 0）每個關鍵字一組，同義詞表每行一組（排除詞不算）。
     * key 是組名（關鍵字名稱，或同義詞表那一行的第一個寫法）。
     */
    private static Map<String, List<String>> groups(Path synonymsFile, KeywordList keywords) throws IOException {
        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (Keyword keyword : keywords) {
            if (keyword.getWeight() > 0) {
                groups.put(keyword.getName(), keyword.getForms());
            }
        }
        for (List<String> line : allLines(synonymsFile)) {
            List<String> forms = line.stream().filter(f -> !isExclusion(f)).toList();
            if (!forms.isEmpty()) {
                groups.putIfAbsent(forms.get(0), forms);
            }
        }
        return groups;
    }

    private static List<SpellingSuggester.Candidate> candidates(Map<String, List<String>> groups) {
        List<SpellingSuggester.Candidate> result = new ArrayList<>();
        groups.forEach((name, forms) -> forms.forEach(f -> result.add(new SpellingSuggester.Candidate(f, name))));
        return result;
    }

    private static boolean isKnownForm(String word, Map<String, List<String>> groups) {
        String w = fold(word);
        return groups.values().stream().flatMap(List::stream).anyMatch(f -> fold(f).equals(w));
    }

    /** 含有 forms 中任一寫法的組名。 */
    private static List<String> namesContaining(List<String> forms, Map<String, List<String>> groups) {
        Set<String> folded = new HashSet<>();
        forms.forEach(f -> folded.add(fold(f)));
        List<String> names = new ArrayList<>();
        groups.forEach((name, groupForms) -> {
            if (groupForms.stream().anyMatch(f -> folded.contains(fold(f)))) {
                names.add(name);
            }
        });
        return names;
    }

    /**
     * 詞是某個寫法的一部分，而且至少占那個寫法一半的長度（「塔托巴」占「塔托巴組合」3/5）。
     * 漢字、假名、韓文至少 2 個字，其他文字至少 3 個字，避免「安」「OO」這類太短的詞比對到一堆寫法。
     */
    private static List<String> partialMatches(String word, Map<String, List<String>> groups) {
        String w = fold(word);
        int length = w.codePointCount(0, w.length());
        if (length < (CJK_CHAR.matcher(w).find() ? 2 : 3)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        groups.forEach((name, forms) -> {
            for (String form : forms) {
                String f = fold(form);
                if (f.contains(w) && 2 * length >= f.codePointCount(0, f.length())) {
                    names.add(name);
                    return;
                }
            }
        });
        return names;
    }

    /** 名稱是原詞、其他寫法是 names 這幾組的所有寫法。 */
    private static Keyword withGroups(String word, List<String> names, Map<String, List<String>> groups) {
        Set<String> aliases = new LinkedHashSet<>();
        for (String name : names) {
            aliases.addAll(groups.getOrDefault(name, List.of()));
        }
        aliases.removeIf(f -> f.equalsIgnoreCase(word));
        return new Keyword(word, 1.0, new ArrayList<>(aliases));
    }

    /** 比對不到的詞換成最相近的組名，組成「你是不是要找」的完整查詢。 */
    private static List<String> suggestions(String query, List<TermMatch> matches, Map<String, List<String>> groups) {
        List<SpellingSuggester.Candidate> candidates = candidates(groups);
        Set<String> result = new LinkedHashSet<>();
        for (TermMatch match : matches) {
            if (match.kind() != MatchKind.NONE) {
                continue;
            }
            for (SpellingSuggester.Match close : SpellingSuggester.closest(match.term(), candidates, 3,
                    SpellingSuggester.SUGGEST_THRESHOLD)) {
                if (!plausibleLatinTypo(match.term(), close.candidate().form())
                        || (isLatin(match.term()) && close.similarity() < LATIN_SUGGEST_THRESHOLD)) {
                    continue;
                }
                String replaced = matches.size() == 1 ? close.candidate().canonical()
                        : query.replace(match.term(), close.candidate().canonical());
                if (!replaced.equalsIgnoreCase(query) && result.size() < 3) {
                    result.add(replaced);
                }
            }
        }
        return new ArrayList<>(result);
    }

    /** 查詢使用的文字。 */
    public enum Language {
        /** 中文或英文（含數字、標點），以及關鍵字表／同義詞表中的任何寫法（例如日文「アンク」） */
        SUPPORTED,
        /** 含有中英文以外的文字（日文假名、韓文、俄文…），而且不是已知寫法 */
        OTHER,
        /** 沒有任何文字，只有符號、emoji 或數字 */
        NO_LETTERS
    }

    /**
     * 判斷查詢的文字（2026-12-10 新增）。網站只支援中文與英文；其他語言與純符號直接回覆「回答不出來」，不送去搜尋。
     * 先把句中出現的已知寫法（長的優先）挖掉，再檢查剩下的字母：漢字與拉丁字母可以，其他文字系統就是 OTHER。
     */
    public static Language language(String query, Path synonymsFile, KeywordList keywords) throws IOException {
        String text = fold(query);
        boolean hasKnown = false;
        List<String> forms = new ArrayList<>(knownForms(synonymsFile, keywords));
        forms.sort(java.util.Comparator.comparingInt(String::length).reversed());
        for (String form : forms) {
            String f = fold(form);
            if (f.codePointCount(0, f.length()) >= 2 && text.contains(f)) {
                text = text.replace(f, " ");
                hasKnown = true;
            }
        }
        boolean hasLetters = hasKnown;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetter(cp)) {
                continue;
            }
            hasLetters = true;
            Character.UnicodeScript script = Character.UnicodeScript.of(cp);
            if (script != Character.UnicodeScript.HAN && script != Character.UnicodeScript.LATIN) {
                return Language.OTHER;
            }
        }
        return hasLetters ? Language.SUPPORTED : Language.NO_LETTERS;
    }

    /** 關鍵字表（權重 &gt; 0）與同義詞表中的所有寫法（問句拆詞與語言判斷用）。 */
    public static Set<String> knownForms(Path synonymsFile, KeywordList keywords) throws IOException {
        Set<String> forms = new LinkedHashSet<>();
        groups(synonymsFile, keywords).values().forEach(forms::addAll);
        return forms;
    }

    /**
     * 英文的錯字通常開頭字母是對的，長度也差不多；不檢查的話「ignore」會因為和「dinosaur」有 4 個字母依序相同
     * 而被建議成「恐龍」。中文 3 個字以內的詞也要開頭相同（否則「資結」會因為「結」被建議成「結局」）。
     */
    /** 英文建議的相似度門檻（中文用 {@link SpellingSuggester#SUGGEST_THRESHOLD} 0.5）。 */
    static final double LATIN_SUGGEST_THRESHOLD = 0.65;

    private static boolean isLatin(String term) {
        String t = fold(term);
        return !t.isEmpty() && Character.UnicodeScript.of(t.codePointAt(0)) == Character.UnicodeScript.LATIN;
    }

    private static boolean plausibleLatinTypo(String term, String form) {
        String t = fold(term);
        String f = fold(form);
        if (t.isEmpty() || f.isEmpty()) {
            return true;
        }
        if (!Character.isLetter(t.charAt(0))
                || Character.UnicodeScript.of(t.codePointAt(0)) != Character.UnicodeScript.LATIN) {
            // 中文：短詞只有一個字相同時，那個字要在開頭（烏伐 → 烏霸 可以；資結 → 結局 不行）
            return t.codePointCount(0, t.length()) > 3 || t.codePointAt(0) == f.codePointAt(0);
        }
        int lt = t.length();
        int lf = f.length();
        return t.charAt(0) == f.charAt(0) && Math.abs(lt - lf) <= Math.max(2, Math.min(lt, lf) / 2);
    }

    /** 比對用：全形轉半形、轉小寫。 */
    private static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).strip();
    }

    /** 查詢詞自己的排除詞（同義詞表中以 ! 開頭的寫法），權重為 0。 */
    public static List<Keyword> queryExclusions(String query, Path synonymsFile) throws IOException {
        return queryExclusions(query, List.of(), synonymsFile);
    }

    /** 同上，原查詢與每個翻譯結果的排除詞合併（「chat」翻成「貓」後，也排除「熊貓」）。 */
    public static List<Keyword> queryExclusions(String query, List<String> translations, Path synonymsFile)
            throws IOException {
        Set<String> names = new LinkedHashSet<>();
        List<String> all = new ArrayList<>(terms(query.strip(), translations));
        List<String> words = splitTerms(query);
        if (words.size() > 1) {
            all.addAll(words); // 多詞查詢：每個詞的排除詞也算（「貓咪 結局」也排除「熊貓」）
        }
        for (String term : all) {
            for (List<String> line : matchingLines(term, synonymsFile)) {
                line.stream().filter(QueryScope::isExclusion).map(f -> f.substring(1).strip()).forEach(names::add);
            }
        }
        List<Keyword> result = new ArrayList<>();
        for (String name : names) {
            if (!name.isEmpty()) {
                result.add(new Keyword(name, 0));
            }
        }
        return result;
    }

    /**
     * 送給外部搜尋來源的查詢字串：取查詢的前 maxVariants 個寫法，各自加上主題名稱。
     * 寫法本身已含主題的任一寫法（例如「OOO 結局」）時，原樣送出。
     */
    public static List<String> scopedQueries(Keyword query, Keyword topic, int maxVariants) {
        return scopedQueries(query, topic, maxVariants, TOPIC);
    }

    /** 同上，加在後面的主題名稱由 suffix 指定（例如 {@link #FRANCHISE}）。 */
    public static List<String> scopedQueries(Keyword query, Keyword topic, int maxVariants, String suffix) {
        Set<String> result = new LinkedHashSet<>();
        for (String form : searchOrder(query)) {
            if (result.size() >= maxVariants) {
                break;
            }
            result.add(scoped(form, topic, suffix));
        }
        return new ArrayList<>(result);
    }

    /**
     * 同上，但多詞查詢會整句一起送出：第 1 個是原查詢，第 2 個把每個詞換成它的第一個其他寫法
     * （「安卡 結局」→「安酷 結局」），而不是只拿某一個詞去搜尋。
     */
    public static List<String> scopedQueries(Analysis analysis, Keyword topic, int maxVariants) {
        return scopedQueries(analysis, topic, maxVariants, TOPIC);
    }

    /** 同上，加在後面的主題名稱由 suffix 指定（例如 {@link #FRANCHISE}）。 */
    public static List<String> scopedQueries(Analysis analysis, Keyword topic, int maxVariants, String suffix) {
        if (analysis.terms().size() <= 1) {
            return scopedQueries(analysis.combined(), topic, maxVariants, suffix);
        }
        Set<String> result = new LinkedHashSet<>();
        result.add(scoped(analysis.combined().getName(), topic, suffix));
        List<String> alternative = new ArrayList<>();
        for (Keyword term : analysis.terms()) {
            List<String> order = searchOrder(term);
            alternative.add(order.size() > 1 ? order.get(1) : order.get(0));
        }
        result.add(scoped(String.join(" ", alternative), topic, suffix));
        return new ArrayList<>(result).subList(0, Math.min(maxVariants, result.size()));
    }

    /** 單一詞加上主題名稱；已提到主題時原樣回傳。 */
    public static String scoped(String term, Keyword topic) {
        return scoped(term, topic, TOPIC);
    }

    /** 單一詞加上 suffix（主題名稱）；已提到 topic 的任一寫法時原樣回傳。 */
    public static String scoped(String term, Keyword topic, String suffix) {
        return mentionsTopic(term, topic) ? term : term + " " + suffix;
    }

    /** 查詢是否已經提到主題（不分大小寫比對主題的所有寫法）。 */
    public static boolean mentionsTopic(String text, Keyword topic) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String form : topic.getForms()) {
            if (lower.contains(form.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /** 關鍵字表中的主題關鍵字（假面騎士OOO）；找不到時用第一個關鍵字。 */
    public static Keyword findTopic(KeywordList keywords) {
        for (Keyword keyword : keywords) {
            if (keyword.getName().equals(TOPIC)) {
                return keyword;
            }
        }
        return keywords.get(0);
    }

    /**
     * 拿去搜尋的寫法順序：查詢本身不含漢字或假名時（例如「chat」「cat」），含漢字或假名的寫法排前面，
     * 因為搜尋來源（中文維基等）以中日文為主；其餘維持原順序。
     */
    private static List<String> searchOrder(Keyword query) {
        List<String> forms = query.getForms();
        if (WikidataTranslator.containsCjk(query.getName())) {
            return forms;
        }
        List<String> ordered = new ArrayList<>();
        forms.stream().filter(WikidataTranslator::containsCjk).forEach(ordered::add);
        forms.stream().filter(f -> !WikidataTranslator.containsCjk(f)).forEach(ordered::add);
        return ordered;
    }

    /** 原查詢加上翻譯結果（去除空白與重複，原查詢在第一個）。 */
    private static List<String> terms(String query, List<String> translations) {
        Set<String> terms = new LinkedHashSet<>();
        terms.add(query);
        for (String t : translations) {
            String s = t.strip();
            if (!s.isEmpty() && !s.equalsIgnoreCase(query)) {
                terms.add(s);
            }
        }
        return new ArrayList<>(terms);
    }

    private static boolean isExclusion(String form) {
        return form.startsWith("!");
    }

    /** 同義詞表中，任一個非排除寫法等於查詢的行（每行拆成寫法清單）。 */
    private static List<List<String>> matchingLines(String q, Path synonymsFile) throws IOException {
        List<List<String>> result = new ArrayList<>();
        for (List<String> forms : allLines(synonymsFile)) {
            if (forms.stream().anyMatch(f -> !isExclusion(f) && f.equalsIgnoreCase(q))) {
                result.add(forms);
            }
        }
        return result;
    }

    /** 同義詞表的每一行拆成寫法清單（含 ! 開頭的排除詞）；檔案不存在時為空。 */
    private static List<List<String>> allLines(Path synonymsFile) throws IOException {
        List<List<String>> result = new ArrayList<>();
        if (synonymsFile == null || !Files.exists(synonymsFile)) {
            return result;
        }
        for (String line : Files.readAllLines(synonymsFile, StandardCharsets.UTF_8)) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            result.add(KeywordList.splitForms(line.replace('|', ',')));
        }
        return result;
    }
}
