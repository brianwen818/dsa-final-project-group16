package com.group16.ooosearch.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.fetch.UrlCanonicalizer;
import com.group16.ooosearch.search.CachedGoogleProvider;
import com.group16.ooosearch.tree.SiteResult;
import com.group16.ooosearch.tree.SiteResults;

/**
 * 判定是否贏過 Google（Proposal 2.6）：盲評 + NDCG@10。
 *
 * <pre>
 * DCG@10  = Σ[i = 1..10] ( 2^rel_i − 1 ) / log2( i + 1 )
 * NDCG@10 = DCG@10 / IDCG@10      IDCG：兩邊合併後的所有頁面依 rel 理想排序時的 DCG
 * </pre>
 *
 * 兩個步驟：
 * <ol>
 *   <li>{@code sheet}：對 data/google_results.json 的每個查詢，取 Google 與我們的前 10 名，合併、去重、
 *       以固定亂數打亂順序，輸出評分表 {@code evaluation/ndcg-rating-sheet.csv}（評分者看不到來源），
 *       名次對照另存 {@code evaluation/ndcg-sources.csv}。</li>
 *   <li>{@code score}：兩位組員在評分表的 rel_rater1、rel_rater2 欄填 0–3 後執行，取平均當 rel，
 *       輸出 {@code evaluation/ndcg-results.md}。</li>
 * </ol>
 * 執行：mvn compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.NdcgEvaluator -Dexec.args="sheet"（或 score）
 */
public class NdcgEvaluator {
    public static final int K = 10;
    static final Path SHEET = Path.of("evaluation", "ndcg-rating-sheet.csv");
    static final Path SOURCES = Path.of("evaluation", "ndcg-sources.csv");
    static final Path RESULTS = Path.of("evaluation", "ndcg-results.md");
    private static final long SHUFFLE_SEED = 16;

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "score";
        if (mode.equals("sheet")) {
            writeSheet();
        } else {
            System.out.println(score(SHEET, SOURCES, RESULTS));
        }
    }

    // ---------- 公式 ----------

    /** DCG@k：rels 是依名次排列的 rel（第 1 名在前）。 */
    public static double dcg(List<Double> rels, int k) {
        double sum = 0;
        for (int i = 0; i < Math.min(k, rels.size()); i++) {
            sum += (Math.pow(2, rels.get(i)) - 1) / (Math.log(i + 2) / Math.log(2));
        }
        return sum;
    }

    /** NDCG@k：ranked 是系統的排名；judged 是所有評過的頁面（理想排序從這裡取前 k 名）。IDCG 為 0 時回傳 0。 */
    public static double ndcg(List<Double> ranked, List<Double> judged, int k) {
        List<Double> ideal = new ArrayList<>(judged);
        ideal.sort(Comparator.reverseOrder());
        double idcg = dcg(ideal, k);
        return idcg == 0 ? 0 : dcg(ranked, k) / idcg;
    }

    // ---------- 步驟 1：評分表 ----------

    /**
     * 評分表裡已經評過的分數：(查詢, 網址) → "rel1,rel2"。網頁的相關程度和它排第幾名無關，
     * 所以改了排名公式後重新產生評分表時沿用舊分數，只有新進前 10 名的網頁要再評（2026-12-14）。
     */
    private static Map<String, String> existingRatings() throws IOException {
        Map<String, String> ratings = new LinkedHashMap<>();
        if (!Files.exists(SHEET)) {
            return ratings;
        }
        for (List<String> cols : readCsv(SHEET)) {
            if (cols.size() >= 5 && !(cols.get(3).isBlank() && cols.get(4).isBlank())) {
                ratings.put(cols.get(0) + "\t" + cols.get(2), cols.get(3) + "," + cols.get(4));
            }
        }
        return ratings;
    }

    private static void writeSheet() throws IOException {
        Map<String, String> previous = existingRatings();
        int reused = 0;
        int blank = 0;
        List<String> queries = googleQueries();
        RealSearchEngine engine = RealSearchEngine.createDefault().onProgress(m -> System.err.println("    " + m));
        CachedGoogleProvider google = new CachedGoogleProvider();
        List<String> sheet = new ArrayList<>(List.of("query,item,url,rel_rater1,rel_rater2"));
        List<String> sources = new ArrayList<>(List.of("query,url,google_rank,our_rank"));
        Random random = new Random(SHUFFLE_SEED);
        for (String query : queries) {
            System.out.println("查詢：" + query);
            List<String> googleTop = canonical(google.search(query, K));
            List<String> ourTop = new ArrayList<>();
            SearchResponse response = engine.search(query);
            for (SiteResult site : response.getResults()) {
                if (ourTop.size() < K && SiteResults.isScorable(site)) {
                    ourTop.add(UrlCanonicalizer.canonicalize(site.getRootUrl()));
                }
            }
            Set<String> union = new LinkedHashSet<>(googleTop);
            union.addAll(ourTop);
            List<String> shuffled = new ArrayList<>(union);
            Collections.shuffle(shuffled, random);
            int item = 1;
            for (String url : shuffled) {
                String rated = previous.get(query + "\t" + url);
                if (rated != null) {
                    reused++;
                } else {
                    blank++;
                }
                sheet.add(csv(query) + "," + item++ + "," + csv(url) + "," + (rated == null ? "," : rated));
                sources.add(csv(query) + "," + csv(url) + "," + rankOf(googleTop, url) + "," + rankOf(ourTop, url));
            }
        }
        Files.write(SHEET, sheet, StandardCharsets.UTF_8);
        Files.write(SOURCES, sources, StandardCharsets.UTF_8);
        System.out.println("已輸出 " + SHEET + "（給評分者）與 " + SOURCES + "（名次對照，評分前不要打開）");
        System.out.println("沿用舊分數 " + reused + " 頁，需要評分 " + blank + " 頁");
    }

    private static List<String> googleQueries() throws IOException {
        String json = Files.readString(Path.of("data", "google_results.json"), StandardCharsets.UTF_8);
        tools.jackson.databind.JsonNode root = tools.jackson.databind.json.JsonMapper.builder().build().readTree(json);
        List<String> queries = new ArrayList<>();
        for (String name : root.propertyNames()) {
            if (!name.startsWith("_")) {
                queries.add(name);
            }
        }
        return queries;
    }

    private static List<String> canonical(List<String> urls) {
        List<String> result = new ArrayList<>();
        for (String url : urls) {
            String c = UrlCanonicalizer.canonicalize(url);
            if (!result.contains(c)) {
                result.add(c);
            }
        }
        return result;
    }

    private static String rankOf(List<String> list, String url) {
        int i = list.indexOf(url);
        return i < 0 ? "" : String.valueOf(i + 1);
    }

    // ---------- 步驟 2：計算 NDCG ----------

    /** 讀評分表與名次對照，計算每個查詢兩邊的 NDCG@10，回傳 Markdown 表格（也寫入 results）。 */
    static String score(Path sheetFile, Path sourcesFile, Path resultsFile) throws IOException {
        Map<String, Map<String, Double>> rel = new LinkedHashMap<>(); // 查詢 → 網址 → 平均 rel
        int unrated = 0;
        for (List<String> row : readCsv(sheetFile)) {
            List<Double> scores = new ArrayList<>();
            for (int c = 3; c < row.size(); c++) {
                String v = row.get(c).strip();
                if (!v.isEmpty()) {
                    scores.add(Double.parseDouble(v));
                }
            }
            if (scores.isEmpty()) {
                unrated++;
                continue;
            }
            double avg = scores.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            rel.computeIfAbsent(row.get(0), k -> new LinkedHashMap<>()).put(row.get(2), avg);
        }
        Map<String, List<String[]>> sources = new LinkedHashMap<>();
        for (List<String> row : readCsv(sourcesFile)) {
            sources.computeIfAbsent(row.get(0), k -> new ArrayList<>())
                    .add(new String[] {row.get(1), row.get(2), row.get(3)});
        }

        StringBuilder md = new StringBuilder("| 查詢 | Google NDCG@10 | 我們 NDCG@10 |\n|---|---|---|\n");
        double googleSum = 0;
        double oursSum = 0;
        int n = 0;
        for (Map.Entry<String, List<String[]>> entry : sources.entrySet()) {
            Map<String, Double> r = rel.getOrDefault(entry.getKey(), Map.of());
            double g = ndcg(ranked(entry.getValue(), 1, r), new ArrayList<>(r.values()), K);
            double o = ndcg(ranked(entry.getValue(), 2, r), new ArrayList<>(r.values()), K);
            md.append(String.format("| %s | %.3f | %.3f |%n", entry.getKey(), g, o));
            googleSum += g;
            oursSum += o;
            n++;
        }
        if (n > 0) {
            md.append(String.format("| **平均** | **%.3f** | **%.3f** |%n", googleSum / n, oursSum / n));
        }
        if (unrated > 0) {
            md.append("\n尚有 ").append(unrated).append(" 個頁面沒有評分（視為不在評分範圍，未列入計算）。\n");
        }
        Files.writeString(resultsFile, "# NDCG@10：Google 與我們的排名比較\n\n" + md, StandardCharsets.UTF_8);
        return md.toString();
    }

    /** 依某一邊的名次（column 1 = Google、2 = 我們）排出 rel 清單；沒評分的頁面當 0。 */
    private static List<Double> ranked(List<String[]> rows, int column, Map<String, Double> rel) {
        List<String[]> withRank = new ArrayList<>();
        for (String[] row : rows) {
            if (!row[column].isEmpty()) {
                withRank.add(row);
            }
        }
        withRank.sort(Comparator.comparingInt(row -> Integer.parseInt(row[column])));
        List<Double> rels = new ArrayList<>();
        for (String[] row : withRank) {
            rels.add(rel.getOrDefault(row[0], 0.0));
        }
        return rels;
    }

    // ---------- CSV ----------

    static String csv(String value) {
        return value.contains(",") || value.contains("\"") ? "\"" + value.replace("\"", "\"\"") + "\"" : value;
    }

    /** 讀 CSV（略過標題列），支援以雙引號包住含逗號的欄位。 */
    static List<List<String>> readCsv(Path file) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) {
                continue;
            }
            List<String> cells = new ArrayList<>();
            StringBuilder cell = new StringBuilder();
            boolean quoted = false;
            String line = lines.get(i);
            for (int c = 0; c < line.length(); c++) {
                char ch = line.charAt(c);
                if (quoted) {
                    if (ch == '"' && c + 1 < line.length() && line.charAt(c + 1) == '"') {
                        cell.append('"');
                        c++;
                    } else if (ch == '"') {
                        quoted = false;
                    } else {
                        cell.append(ch);
                    }
                } else if (ch == '"') {
                    quoted = true;
                } else if (ch == ',') {
                    cells.add(cell.toString());
                    cell.setLength(0);
                } else {
                    cell.append(ch);
                }
            }
            cells.add(cell.toString());
            rows.add(cells);
        }
        return rows;
    }

    private NdcgEvaluator() {
    }
}
