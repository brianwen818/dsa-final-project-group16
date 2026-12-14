package com.group16.ooosearch.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.WebPage;
import com.group16.ooosearch.scoring.KeywordPageScorer;

/**
 * 計分公式的敏感度分析（2026-12-14 報告用）：Stage 1 的 10 個網頁，在不同的長度正規化力道 b 與標題權重 β 下的排名。
 * 每一列印出名次順序（網頁編號依 data/stage1-urls.txt 的順序），以及日版／台版維基的分數比。
 *
 * <p>執行：mvn compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.ScoringCompare
 */
public class ScoringCompare {
    private static final double[] B_VALUES = {0, 0.5, 0.75, 1};
    private static final int[] TITLE_WEIGHTS = {0, 5, 10, 20};

    public static void main(String[] args) throws IOException {
        KeywordList keywords = KeywordList.fromFile(Path.of("data", "keywords.txt"));
        PageFetcher fetcher = new PageFetcher(new PageCache());
        List<WebPage> pages = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("data", "stage1-urls.txt"), StandardCharsets.UTF_8)) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s+", 2);
            pages.add(fetcher.fetch(parts[0]));
            labels.add(parts.length > 1 ? parts[1] : parts[0]);
        }
        System.out.println("網頁編號：");
        for (int i = 0; i < labels.size(); i++) {
            System.out.println("  " + (char) ('A' + i) + " = " + labels.get(i));
        }
        System.out.println();
        System.out.println("| b | β | 名次（第 1 → 第 " + pages.size() + "） | 日版 ÷ 台版 |");
        System.out.println("|---|---|---|---|");
        for (double b : B_VALUES) {
            for (int beta : TITLE_WEIGHTS) {
                KeywordPageScorer scorer = new KeywordPageScorer(b, beta);
                double[] scores = new double[pages.size()];
                for (int i = 0; i < pages.size(); i++) {
                    scores[i] = scorer.score(pages.get(i), keywords).getScore();
                }
                List<Integer> order = new ArrayList<>();
                for (int i = 0; i < pages.size(); i++) {
                    order.add(i);
                }
                order.sort(Comparator.comparingDouble((Integer i) -> scores[i]).reversed());
                StringBuilder ranking = new StringBuilder();
                for (int i : order) {
                    ranking.append((char) ('A' + i));
                }
                String mark = b == KeywordPageScorer.LENGTH_B && beta == KeywordPageScorer.TITLE_WEIGHT ? " **（採用）**" : "";
                System.out.printf("| %s | %d | %s | %.2f%s |%n", b, beta, ranking, scores[0] / scores[1], mark);
            }
        }
    }
}
