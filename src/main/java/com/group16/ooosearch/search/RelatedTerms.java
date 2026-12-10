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
            "Q99527517", "Q24017414", "Q15621286", "Q1190554");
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

    /** 查詢詞的聯想詞，依重要性排序；查不到時回傳空清單。 */
    public List<Term> lookup(String query) {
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
                return terms(values, label(claims.path("labels"), query));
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

    private List<Term> terms(List<String[]> values, String subject) throws IOException {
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
            if (labels.add(label)) {
                terms.add(new Term(label, new ArrayList<>(forms), subject + " " + PROPERTIES.get(v[0]) + "「" + label + "」"));
            }
            if (terms.size() >= MAX_TERMS) {
                break;
            }
        }
        return terms;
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

    private List<String> search(String query, String language) throws IOException {
        JsonNode results = request(API + "?action=wbsearchentities&format=json&type=item&limit=3&language=" + language
                + "&uselang=" + language + "&search=" + encode(query)).path("search");
        List<String> ids = new ArrayList<>();
        for (JsonNode r : results) {
            String id = r.path("id").asString("");
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }
        return ids;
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
