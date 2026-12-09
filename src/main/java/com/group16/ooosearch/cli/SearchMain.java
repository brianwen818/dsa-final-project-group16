package com.group16.ooosearch.cli;

import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.tree.SiteResult;

import java.util.List;

/**
 * 完整搜尋的命令列 Demo，也用於在 Stage 5 上線 Demo 前預先建立網頁快取。
 * 執行：.\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.SearchMain" "-Dexec.args=貓咪"
 */
public class SearchMain {

    public static void main(String[] args) throws Exception {
        String query = args.length > 0 ? String.join(" ", args) : "貓咪";
        System.out.println("===== 開始搜尋：" + query + " =====");

        RealSearchEngine engine = RealSearchEngine.createDefault().onProgress(System.out::println);
        SearchResponse response = engine.search(query);

        System.out.println("\n===== 系統自動擴充的關鍵字 =====");
        List<Keyword> expanded = response.getExpandedKeywords();
        if (expanded == null || expanded.isEmpty()) {
            System.out.println("（無）");
        } else {
            for (Keyword kw : expanded) {
                System.out.printf("- %s (權重 %.2f)%n", kw.getName(), kw.getWeight());
            }
        }

        System.out.println("\n===== 排名與相關段落 =====");
        List<SiteResult> results = response.getResults();
        int rank = 1;
        for (SiteResult site : results) {
            String title = (site.getTree() != null && site.getTree().getRoot() != null
                    && site.getTree().getRoot().getWebPage() != null
                    && !site.getTree().getRoot().getWebPage().getTitle().isBlank())
                    ? site.getTree().getRoot().getWebPage().getTitle()
                    : site.getRootUrl();
            System.out.printf("%d. %s (網站總分 %.2f) %s%n", rank++, title, site.getTotalScore(), site.getRootUrl());
            List<Passage> passages = response.getPassages(site.getRootUrl());
            if (passages != null) {
                for (Passage p : passages) {
                    System.out.printf("   [%s] %s%n", p.headingText(), p.text());
                }
            }
        }
    }

    /** CSV 欄位格式化工具（供 Stage4Main 等 CLI 共用） */
    public static String cell(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replace("\r", " ").replace("\n", " ");
        if (cleaned.contains(",") || cleaned.contains("\"")) {
            return "\"" + cleaned.replace("\"", "\"\"") + "\"";
        }
        return cleaned;
    }
}