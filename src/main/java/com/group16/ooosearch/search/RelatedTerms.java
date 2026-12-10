package com.group16.ooosearch.search;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.group16.ooosearch.fetch.PageFetcher;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 聯想詞（2026-12-10 新增）：一個詞在 OOO 裡搜不到時，找出「大家看到這個詞會想到的詞」，再拿去 OOO 搜尋。
 *
 * <p>資料來自 Wikidata（免費、可查證）：查到詞對應的項目後，依序取這些屬性的值當聯想詞——
 * 職業（P106）、領域（P101）、類型（P136）、是一種（P31）、屬於（P279）、國籍（P27）、國家（P17、P495）、
 * 屬於…的一部分（P361）、用途（P366）、產業（P452）。例如 Taylor Swift → 歌手、創作歌手、流行音樂、美國；
 * 台北 101 → 摩天大樓、臺灣；披薩 → 食物、義大利。
 * 每個聯想詞附上它的中文、英文名稱與別名（「歌手」也比對「歌星」「singer」），以及「為什麼想到它」。
 *
 * <p>太籠統的值（人類、物件、概念、維基分類頁…）不算聯想詞。失敗（沒有網路、查不到）時回傳空清單，不影響搜尋。
 */
public class RelatedTerms {
    static final String API = "https://www.wikidata.org/w/api.php";
    /** 最多回傳幾個聯想詞。 */
    public static final int MAX_TERMS = 8;
    /** 每個屬性最多取幾個值（職業常常有十幾個）。 */
    static final int PER_PROPERTY = 3;

    /** 屬性與它在說明中的說法，依重要性排序。 */
    static final Map<String, String> PROPERTIES = new LinkedHashMap<>();

    static {
        PROPERTIES.put("P106", "職業");
        PROPERTIES.put("P101", "領域");
        PROPERTIES.put("P136", "類型");
        PROPERTIES.put("P31", "是一種");
        PROPERTIES.put("P279", "屬於");
        PROPERTIES.put("P27", "國籍");
        PROPERTIES.put("P17", "國家");
        PROPERTIES.put("P495", "來自");
        PROPERTIES.put("P361", "屬於…的一部分");
        PROPERTIES.put("P366", "用途");
        PROPERTIES.put("P452", "產業");
    }

    /** 太籠統、不適合當聯想詞的項目：人類、個人、實體、物件、概念、維基頁面類型等。 */
    static final Set<String> TOO_GENERIC = Set.of("Q5", "Q215627", "Q35120", "Q488383", "Q151885", "Q4167410",
            "Q4167836", "Q11266439", "Q13442814", "Q17442446", "Q1047113", "Q16889133", "Q223557", "Q7184903",
            "Q99527517", "Q24017414", "Q15621286", "Q1190554",
            "Q55983715"); // 生物特定俗名（蟑螂「是一種」）
    /**
     * 網頁上的常用寫法，但 Wikidata 沒有或只是 2 個字的別名（別名至少 3 個字的規則會把它們濾掉）：
     * 臺灣的名稱是「中華民國」，網頁上卻多半寫「台灣」；職業在演職員表上寫成動作（演唱、飾演）。
     * 編號皆於 2026-12-10 查證。
     */
    static final Map<String, List<String>> EXTRA_FORMS = Map.ofEntries(
            Map.entry("Q865", List.of("台灣", "臺灣")),
            Map.entry("Q148", List.of("中國", "大陸")),
            Map.entry("Q17", List.of("日本", "日本國")),
            // 職業在網頁的演職員表上多半寫成動作：歌手 →「演唱」、演員 →「飾演」（實測 OOO 主條目「演唱」出現 15 次、「歌手」0 次）
            Map.entry("Q177220", List.of("演唱", "主唱")),          // 歌手
            Map.entry("Q488205", List.of("演唱", "作詞", "作曲")),  // 創作歌手
            Map.entry("Q822146", List.of("作詞")),                  // 作詞家
            Map.entry("Q36834", List.of("作曲")),                   // 作曲家
            Map.entry("Q639669", List.of("演奏", "演唱")),          // 音樂家
            Map.entry("Q33999", List.of("飾演", "演出")),           // 演員
            Map.entry("Q10800557", List.of("飾演", "演出")),        // 電影演員
            Map.entry("Q2259451", List.of("飾演", "演出")));        // 舞台演員

    /** 這些「是一種」代表項目本身沒有可聯想的內容（消歧義頁、維基分類、學術文章）。 */
    static final Set<String> SKIP_ENTITY = Set.of("Q4167410", "Q4167836", "Q13442814", "Q11266439");

    /**
     * 一個聯想詞。
     *
     * @param label   顯示名稱（繁中優先）
     * @param forms   比對用的所有寫法（中文、英文、別名）
     * @param reason  為什麼想到它，例如「Taylor Swift 的職業」
     */
    public record Term(String label, List<String> forms, String reason) {
    }

    private final PageFetcher fetcher;
    private final JsonMapper json = JsonMapper.builder().build();

    public RelatedTerms(PageFetcher fetcher) {
        this.fetcher = fetcher;
    }

    /**
     * 台灣常見的縮寫（Wikidata 查不到縮寫）：先換成全名再查。只收意思明確的，
     * 「政大」「資管」Wikidata 本身查得到，不必列。
     */
    static final Map<String, String> ABBREVIATIONS = Map.ofEntries(
            Map.entry("資結", "資料結構"), Map.entry("資工", "資訊工程"), Map.entry("資科", "資訊科學"),
            Map.entry("離散", "離散數學"), Map.entry("線代", "線性代數"), Map.entry("微積", "微積分"),
            Map.entry("計概", "計算機概論"), Map.entry("超商", "便利商店"), Map.entry("手搖", "手搖飲"));

    private static final com.huaban.analysis.jieba.JiebaSegmenter JIEBA = new com.huaban.analysis.jieba.JiebaSegmenter();

    /**
     * 查詢詞的聯想詞，依重要性排序；查不到時回傳空清單。
     * 整個詞查不到時（「雞肉本家」「氣墊粉餅」），用 jieba 切開，由後往前試每個 2 個字以上的部分
     * （中文的複合詞通常最後一個詞是主體：氣墊「粉餅」、上「廁所」；店名「雞肉本家」則靠前面的「雞肉」）。
     */
    public List<Term> lookup(String query) {
        String q = ABBREVIATIONS.getOrDefault(query.strip(), query.strip());
        List<Term> terms = lookupWhole(q, query.strip());
        if (!terms.isEmpty() || !WikidataTranslator.containsCjk(q)) {
            return terms;
        }
        List<String> parts = new ArrayList<>();
        for (String token : JIEBA.sentenceProcess(q)) {
            String t = token.strip();
            if (t.codePointCount(0, t.length()) >= 2 && !t.equals(q)) {
                parts.add(t);
            }
        }
        // 每個部分都試，合併結果（「氣墊粉餅」的主體在後面；店名「雞肉本家」有意義的部分在前面），由搜尋引擎在 OOO 網頁中挑得到的
        java.util.Collections.reverse(parts);
        List<Term> merged = new ArrayList<>();
        Set<String> labels = new LinkedHashSet<>();
        for (String part : parts) {
            for (Term t : lookupWhole(part, query.strip())) {
                if (merged.size() < MAX_TERMS && labels.add(t.label())) {
                    merged.add(t);
                }
            }
        }
        return merged;
    }

    /** 查一個詞；subjectName 是說明中顯示的主詞（使用者原本輸入的詞）。 */
    private List<Term> lookupWhole(String query, String subjectName) {
        try {
            String language = WikidataTranslator.containsCjk(query) ? "zh" : "en";
            for (String id : search(query, language)) {
                JsonNode claims = request(API + "?action=wbgetentities&format=json&props=claims|labels&languages="
                        + encode("zh-tw|zh-hant|zh|en") + "&ids=" + id).path("entities").path(id);
                List<String[]> values = values(claims.path("claims")); // [屬性, 項目]
                if (values == null) {
                    continue; // 消歧義頁等，試下一個結果
                }
                if (values.isEmpty()) {
                    return List.of();
                }
                String subject = label(claims.path("labels"), query);
                if (!subjectName.equals(query)) {
                    subject = subjectName + "（" + subject + "）"; // 例如「雞肉本家（雞肉）」
                }
                return terms(values, subject, query);
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("RelatedTerms 查詢失敗：" + e.getMessage());
        }
        return List.of();
    }

    /** 依屬性順序取值；項目本身是消歧義頁等時回傳 null。 */
    private static List<String[]> values(JsonNode claims) {
        for (JsonNode c : claims.path("P31")) {
            if (SKIP_ENTITY.contains(id(c))) {
                return null;
            }
        }
        List<String[]> values = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String property : PROPERTIES.keySet()) {
            int taken = 0;
            for (JsonNode c : claims.path(property)) {
                String target = id(c);
                if (target.isEmpty() || TOO_GENERIC.contains(target) || "deprecated".equals(c.path("rank").asString(""))
                        || !seen.add(target)) {
                    continue;
                }
                values.add(new String[] {property, target});
                if (++taken >= PER_PROPERTY) {
                    break;
                }
            }
        }
        return values;
    }

    private List<Term> terms(List<String[]> values, String subject, String query) throws IOException {
        List<String> ids = new ArrayList<>();
        for (String[] v : values) {
            ids.add(v[1]);
        }
        JsonNode entities = request(API + "?action=wbgetentities&format=json&props=labels|aliases&languages="
                + encode("zh-tw|zh-hant|zh|zh-hans|en") + "&ids=" + encode(String.join("|", ids))).path("entities");
        List<Term> terms = new ArrayList<>();
        Set<String> labels = new LinkedHashSet<>();
        for (String[] v : values) {
            JsonNode e = entities.path(v[1]);
            Set<String> forms = new LinkedHashSet<>();
            for (String lang : List.of("zh-tw", "zh-hant", "zh", "zh-hans", "en")) {
                String l = e.path("labels").path(lang).path("value").asString("").strip();
                if (!l.isEmpty()) {
                    forms.add(l);
                }
            }
            for (String lang : List.of("zh-tw", "zh", "en")) {
                int n = 0;
                for (JsonNode a : e.path("aliases").path(lang)) {
                    String alias = a.path("value").asString("").strip();
                    if (usefulAlias(alias) && n++ < 3) {
                        forms.add(alias);
                    }
                }
            }
            forms.addAll(EXTRA_FORMS.getOrDefault(v[1], List.of()));
            forms.removeIf(f -> f.codePointCount(0, f.length()) < 2);
            // 網頁以中日文為主：沒有中文名稱的項目（finished good、throwing game）不當聯想詞
            if (forms.isEmpty() || forms.stream().noneMatch(WikidataTranslator::containsCjk)) {
                continue;
            }
            String label = forms.stream().filter(WikidataTranslator::containsCjk).findFirst().orElseThrow();
            if (META.matcher(label).find()) {
                continue; // 「食品種類」「運動類型」只是分類方式，不是大家會想到的詞
            }
            if (forms.stream().anyMatch(f -> f.equalsIgnoreCase(query))) {
                continue; // 查詢詞自己的另一種寫法（「書包」→「书包」）不是聯想
            }
            String head = headNoun(label);
            if (head != null) {
                forms.add(head); // 「國立大學」也比對「大學」、「資訊科技」也比對「科技」
            }
            if (labels.add(label)) {
                terms.add(new Term(label, new ArrayList<>(forms), subject + " " + PROPERTIES.get(v[0]) + "「" + label + "」"));
            }
            if (terms.size() >= MAX_TERMS) {
                break;
            }
        }
        return terms;
    }

    /**
     * 長的中文名稱的主體詞：jieba 切開後的最後一個 2 個字以上的詞（國立大學 → 大學、研究型大學 → 大學）。
     * 名稱本身不到 4 個字、或切不出來時回傳 null。
     */
    static String headNoun(String label) {
        if (!WikidataTranslator.containsCjk(label) || label.codePointCount(0, label.length()) < 4) {
            return null;
        }
        List<String> tokens = JIEBA.sentenceProcess(label);
        for (int i = tokens.size() - 1; i >= 0; i--) {
            String t = tokens.get(i).strip();
            if (t.codePointCount(0, t.length()) >= 2 && WikidataTranslator.containsCjk(t)) {
                return t.equals(label) ? null : t;
            }
        }
        return null;
    }

    /** 「○○類型」「○○種類」這類只描述分類方式的項目。 */
    private static final java.util.regex.Pattern META = java.util.regex.Pattern.compile("(類型|类型|種類|种类|類別|类别)$");

    /**
     * 別名太短會比對到無關的地方（「流行」「pop」「country」）：中文至少 3 個字，英文至少 5 個字母。
     * 名稱本身（例如「美國」）不受這個限制。
     */
    static boolean usefulAlias(String alias) {
        int n = alias.codePointCount(0, alias.length());
        return WikidataTranslator.containsCjk(alias) ? n >= 3 : n >= 5;
    }

    /**
     * Wikidata 的搜尋會模糊比對（「雞肉本家」會找到漫畫「本家之嫁」、「氣墊粉餅」會找到「氣墊船」），
     * 所以只收名稱或別名和查詢詞完全相同（不分大小寫、全形半形）的結果。
     */
    private List<String> search(String query, String language) throws IOException {
        JsonNode results = request(API + "?action=wbsearchentities&format=json&type=item&limit=3&language=" + language
                + "&uselang=" + language + "&search=" + encode(query)).path("search");
        List<String> ids = new ArrayList<>();
        String q = fold(query);
        for (JsonNode r : results) {
            String id = r.path("id").asString("");
            String matched = fold(r.path("match").path("text").asString(r.path("label").asString("")));
            if (!id.isEmpty() && matched.equals(q)) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static String fold(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).toLowerCase(java.util.Locale.ROOT).strip();
    }

    private static String label(JsonNode labels, String fallback) {
        for (String lang : List.of("zh-tw", "zh-hant", "zh", "en")) {
            String v = labels.path(lang).path("value").asString("");
            if (!v.isEmpty()) {
                return v;
            }
        }
        return fallback;
    }

    private static String id(JsonNode claim) {
        return claim.path("mainsnak").path("datavalue").path("value").path("id").asString("");
    }

    private JsonNode request(String url) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                JsonNode root = json.readTree(fetcher.fetchText(url));
                if (root.has("error")) {
                    throw new IOException(root.path("error").path("info").asString(""));
                }
                return root;
            } catch (IOException e) {
                last = e;
                try {
                    Thread.sleep(1500L * (attempt + 1)); // Wikidata 限速時稍等再試
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw last;
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
