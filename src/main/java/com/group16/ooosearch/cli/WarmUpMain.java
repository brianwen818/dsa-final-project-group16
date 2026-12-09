package com.group16.ooosearch.cli;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.tree.SiteResult;
import com.group16.ooosearch.tree.SiteResults;

/**
 * Demo 前預熱：依序搜尋 {@code data/demo-queries.txt} 的每個查詢，把用到的網頁存進 data/cache，
 * 上台時同樣的查詢就不必重新連網。每個查詢印出一行摘要，方便檢查哪些查詢沒有段落、需要換寫法。
 *
 * <p>執行：mvn compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.WarmUpMain [-Dexec.args=查詢檔]
 */
public class WarmUpMain {
    public static final Path DEFAULT_QUERIES = Path.of("data", "demo-queries.txt");

    public static void main(String[] args) throws Exception {
        Path file = args.length > 0 ? Path.of(args[0]) : DEFAULT_QUERIES;
        List<String> queries = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String q = line.strip();
            if (!q.isEmpty() && !q.startsWith("#")) {
                queries.add(q);
            }
        }
        RealSearchEngine engine = RealSearchEngine.createDefault().onProgress(m -> System.err.println("    " + m));
        System.out.println("查詢\t秒數\t相關網站\t有段落的網站\t段落數\t擴充詞\t說明\t建議");
        for (String query : queries) {
            long start = System.currentTimeMillis();
            SearchResponse response = engine.search(query);
            double seconds = (System.currentTimeMillis() - start) / 1000.0;
            int relevant = 0;
            int withPassages = 0;
            int passages = 0;
            for (SiteResult site : response.getResults()) {
                if (SiteResults.isScorable(site) && site.getTotalScore() > 0) {
                    relevant++;
                }
                List<Passage> p = response.getPassages(site.getRootUrl());
                if (!p.isEmpty()) {
                    withPassages++;
                    passages += p.size();
                }
            }
            List<String> expanded = response.getExpandedKeywords().stream().map(k -> k.getName()).toList();
            System.out.printf("%s\t%.1f\t%d\t%d\t%d\t%s\t%s\t%s%n", query, seconds, relevant, withPassages, passages,
                    expanded, response.getNotes(), response.getSuggestions());
        }
    }

    private WarmUpMain() {
    }
}
