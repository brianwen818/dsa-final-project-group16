package com.group16.ooosearch.search;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;

import com.group16.ooosearch.fetch.PageFetcher;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 動物 → 核心硬幣（2026-12-10 新增）：OOO 的核心硬幣都是動物，所以任何動物都能在生物分類樹上往上找，
 * 找到最近的「有硬幣的類別」就接得上（狗 → 犬科 → 食肉目，和貓系硬幣同一目 → 獅虎豹組合）。
 *
 * <p>生物分類是一棵樹：Wikidata 的 P171（parent taxon）指向上一層。從查詢詞對應的物種出發，
 * 用課堂的 Queue 做 BFS 一層一層往上走，HashMap 記錄已走過的節點（有些物種有兩個上層分類）與「從哪裡來」，
 * 第一個碰到的硬幣類別就是最近的祖先：鳥類在分類上也屬於恐龍，但「鳥綱」比「恐龍總目」近，所以麻雀對到鳥系而不是恐龍系。
 *
 * <p>所有類別編號都在 Wikidata 查證過（2026-12-10）。請求透過 PageFetcher，所以有快取與連線間隔；
 * 失敗（沒有網路、查不到）時回傳 empty，不影響搜尋。
 */
public class TaxonBridge {
    static final String API = "https://www.wikidata.org/w/api.php";
    /** 最多往上走幾層（實測：狗到食肉目 9 層、麻雀到鳥綱 20 層）。 */
    static final int MAX_DEPTH = 30;
    /** 最多查幾個節點，避免異常的資料讓請求變多。 */
    static final int MAX_NODES = 60;
    /** 連線失敗（例如 Wikidata 限速）時最多重試幾次。 */
    static final int RETRIES = 2;
    /** 查詢詞最多試幾個 Wikidata 項目（第一個常常不是生物，例如「虎」可能先找到姓氏）。 */
    static final int CANDIDATES = 3;

    /** 有硬幣的類別：Wikidata 編號 → （聯組名稱、說明）。 */
    record Group(String combo, String reason) {
    }

    static final Map<String, Group> GROUPS = new HashMap<>();

    static {
        GROUPS.put("Q25265", new Group("獅虎豹組合", "屬於貓科，和貓系硬幣（獅子、老虎、獵豹）同一科"));
        GROUPS.put("Q25306", new Group("獅虎豹組合", "屬於食肉目，和貓系硬幣（獅子、老虎、獵豹）同一目"));
        GROUPS.put("Q5113", new Group("鷹雀鷲組合", "屬於鳥類，和鳥系硬幣（鷹、孔雀、禿鷹）同一綱"));
        GROUPS.put("Q1390", new Group("鍬螳蝗組合", "屬於昆蟲，和昆蟲系硬幣（鍬形蟲、螳螂、蝗蟲）同一綱"));
        GROUPS.put("Q430", new Group("翼角暴組合", "屬於恐龍，和恐龍系硬幣（翼龍、三角龍、暴龍）同類"));
        GROUPS.put("Q179204", new Group("翼角暴組合", "屬於翼龍，和恐龍系硬幣（翼龍、三角龍、暴龍）同類"));
        GROUPS.put("Q160", new Group("鯨鰻章組合", "屬於鯨類，和水棲系硬幣（虎鯨、電鰻、章魚）同類"));
        GROUPS.put("Q128257", new Group("鯨鰻章組合", "屬於頭足類，和水棲系硬幣的章魚同一綱"));
        GROUPS.put("Q128685", new Group("鯨鰻章組合", "屬於鰻形目，和水棲系硬幣的電鰻同類"));
        GROUPS.put("Q127282", new Group("鯨鰻章組合", "是魚類，最接近水棲系硬幣（虎鯨、電鰻、章魚）"));
        GROUPS.put("Q25371", new Group("鯨鰻章組合", "是軟骨魚，最接近水棲系硬幣（虎鯨、電鰻、章魚）"));
        GROUPS.put("Q34718", new Group("犀猩象組合", "屬於犀牛科，和重量系硬幣的犀牛同一科"));
        GROUPS.put("Q2372824", new Group("犀猩象組合", "屬於象科，和重量系硬幣的大象同一科"));
        GROUPS.put("Q26308", new Group("犀猩象組合", "屬於長鼻目，和重量系硬幣的大象同一目"));
        GROUPS.put("Q635162", new Group("犀猩象組合", "屬於人科，和重量系硬幣的大猩猩同一科"));
        GROUPS.put("Q7380", new Group("犀猩象組合", "屬於靈長目，和重量系硬幣的大猩猩同一目"));
    }

    /** 橋接結果：要搜尋的聯組、說明、分類路徑（由物種往上，含名稱）。 */
    public record Result(String combo, String reason, List<String> path) {
        /** 給人看的路徑：超過 5 層時只留頭兩層和最後兩層（麻雀到鳥綱有 20 層）。 */
        public String shortPath() {
            if (path.size() <= 5) {
                return String.join(" → ", path);
            }
            return path.get(0) + " → " + path.get(1) + " → …（" + (path.size() - 4) + " 層）… → "
                    + path.get(path.size() - 2) + " → " + path.get(path.size() - 1);
        }
    }

    private final PageFetcher fetcher;
    private final JsonMapper json = JsonMapper.builder().build();

    public TaxonBridge(PageFetcher fetcher) {
        this.fetcher = fetcher;
    }

    /** 查詢詞是動物時，回傳最近的硬幣類別；不是動物、查不到或連線失敗時回傳 empty。 */
    public Optional<Result> lookup(String term) {
        try {
            boolean cjk = WikidataTranslator.containsCjk(term);
            List<String> ids = search(term, cjk ? "zh" : "en");
            for (String id : ids) {
                Optional<Result> found = climb(id);
                if (found.isPresent()) {
                    return found;
                }
            }
            // 中文常先找到「概念」而不是生物分類：「狗」→ Q144「犬」是家畜的概念，沒有上層分類。
            // 改用第一個結果的英文名稱（dog）再查一次，英文搜尋會一併找到動物學上的項目
            if (cjk && !ids.isEmpty()) {
                String english = labels(List.of(ids.get(0)), List.of("en")).get(ids.get(0));
                if (english != null && !english.equalsIgnoreCase(term)) {
                    for (String id : search(english, "en")) {
                        if (!ids.contains(id)) {
                            Optional<Result> found = climb(id);
                            if (found.isPresent()) {
                                return found;
                            }
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("TaxonBridge 查詢失敗：" + e.getMessage());
        }
        return Optional.empty();
    }

    /** BFS：從 start 沿著 P171 往上，第一個碰到的硬幣類別就是最近的祖先。 */
    Optional<Result> climb(String start) throws IOException {
        Queue<String> queue = new ArrayDeque<>();
        Map<String, String> cameFrom = new LinkedHashMap<>(); // 節點 → 它的下一層（用來還原路徑）；也當「已走過」
        Map<String, Integer> depth = new HashMap<>();
        queue.add(start);
        cameFrom.put(start, null);
        depth.put(start, 0);
        while (!queue.isEmpty() && cameFrom.size() <= MAX_NODES) {
            String id = queue.poll();
            Group group = GROUPS.get(id);
            if (group != null && !id.equals(start)) {
                return Optional.of(new Result(group.combo(), group.reason(), path(id, cameFrom)));
            }
            if (depth.get(id) >= MAX_DEPTH) {
                continue;
            }
            List<String> parents = parents(id, "P171");
            if (id.equals(start) && parents.isEmpty()) {
                // 俗名項目（「蟑螂」）沒有上層分類，但「子類別」（P279）指向分類（蜚蠊目）；不是生物的詞這裡也是空的
                parents = parents(id, "P279");
            }
            if (id.equals(start) && parents.isEmpty()) {
                return Optional.empty(); // 不是生物分類（例如「股票」）
            }
            for (String parent : parents) {
                if (!cameFrom.containsKey(parent)) {
                    cameFrom.put(parent, id);
                    depth.put(parent, depth.get(id) + 1);
                    queue.add(parent);
                }
            }
        }
        return Optional.empty();
    }

    /** 由物種往上的名稱路徑，例如 [狗, 犬屬, 犬科, 食肉目]。 */
    private List<String> path(String end, Map<String, String> cameFrom) throws IOException {
        List<String> ids = new ArrayList<>();
        for (String id = end; id != null; id = cameFrom.get(id)) {
            ids.add(0, id);
        }
        Map<String, String> labels = labels(ids, LABEL_LANGUAGES);
        List<String> names = new ArrayList<>();
        for (String id : ids) {
            names.add(labels.getOrDefault(id, id));
        }
        return names;
    }

    private List<String> search(String term, String language) throws IOException {
        JsonNode results = request(API + "?action=wbsearchentities&format=json&type=item&limit=" + CANDIDATES
                + "&language=" + language + "&uselang=" + language + "&search=" + encode(term)).path("search");
        // 只收名稱或別名完全相同的結果：搜尋會模糊比對，「furniture」會找到昆蟲「furniture beetle」
        List<String> ids = new ArrayList<>();
        String t = fold(term);
        for (JsonNode r : results) {
            String id = r.path("id").asString("");
            String matched = fold(r.path("match").path("text").asString(r.path("label").asString("")));
            if (!id.isEmpty() && matched.equals(t)) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static String fold(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).toLowerCase(java.util.Locale.ROOT).strip();
    }

    private List<String> parents(String id, String property) throws IOException {
        JsonNode claims = request(API + "?action=wbgetclaims&format=json&property=" + property + "&entity=" + encode(id))
                .path("claims").path(property);
        List<String> parents = new ArrayList<>();
        for (JsonNode claim : claims) {
            String parent = claim.path("mainsnak").path("datavalue").path("value").path("id").asString("");
            if (!parent.isEmpty() && !"deprecated".equals(claim.path("rank").asString(""))) {
                parents.add(parent);
            }
        }
        return parents;
    }

    static final List<String> LABEL_LANGUAGES = List.of("zh-tw", "zh-hant", "zh", "en");

    private Map<String, String> labels(List<String> ids, List<String> languages) throws IOException {
        JsonNode entities = request(API + "?action=wbgetentities&format=json&props=labels&languages="
                + encode(String.join("|", languages)) + "&ids=" + encode(String.join("|", ids))).path("entities");
        Map<String, String> labels = new HashMap<>();
        for (String id : ids) {
            JsonNode l = entities.path(id).path("labels");
            for (String lang : languages) {
                String v = l.path(lang).path("value").asString("");
                if (!v.isEmpty()) {
                    labels.put(id, v);
                    break;
                }
            }
        }
        return labels;
    }

    private JsonNode request(String url) throws IOException {
        String text = null;
        for (int attempt = 0; text == null; attempt++) {
            try {
                text = fetcher.fetchText(url);
            } catch (IOException e) {
                if (attempt >= RETRIES) {
                    throw e;
                }
                try {
                    Thread.sleep(1500L * (attempt + 1)); // 限速時稍等再試
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
        JsonNode root = json.readTree(text);
        if (root.has("error")) {
            throw new IOException(root.path("error").path("info").asString(""));
        }
        return root;
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
