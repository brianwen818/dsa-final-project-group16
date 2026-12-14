package com.group16.ooosearch.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.TextExtractor;

/**
 * 產生 {@link com.group16.ooosearch.search.InputGuard} 判斷亂打用的「常見相鄰兩字母」表（2026-12-14，離線執行一次即可）。
 *
 * <p>語料是網頁快取（{@code data/cache}）的正文：英文維基、Kamen Rider Wiki 等，所以也包含 OOO 的日文羅馬拼音
 * （Gatakiriba、Kougami）。步驟：
 * <ol>
 *   <li>用 {@link TextExtractor} 抽正文，取出 3～25 個字母的英文詞（轉小寫）。</li>
 *   <li>只留至少出現在 {@value #MIN_PAGES} 個不同網頁的詞：去掉網址片段、亂數 ID、使用者搜過的亂打字串。</li>
 *   <li>每個不同的詞算一次，數相鄰兩字母（bigram）的次數（用出現次數加權的話會被 the、and 主導）。</li>
 *   <li>依次數由多到少取，直到涵蓋 {@value #COVERAGE} 的 bigram 次數；取到的就是「常見」，其餘都算罕見。</li>
 * </ol>
 *
 * <p>執行：.\mvnw.cmd -q compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.CommonBigramsBuilder"
 * 輸出的那一行貼到 InputGuard.COMMON_BIGRAMS。
 */
public class CommonBigramsBuilder {
    static final int MIN_PAGES = 3;
    static final double COVERAGE = 0.99;
    private static final Pattern WORD = Pattern.compile("[A-Za-z]{3,25}");

    public static void main(String[] args) throws IOException {
        Path dir = args.length > 0 ? Path.of(args[0]) : PageCache.DEFAULT_DIRECTORY;
        TextExtractor extractor = new TextExtractor();
        Map<String, Integer> pages = new HashMap<>(); // 詞 → 出現在幾個網頁
        int pageCount = 0;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".html"))::iterator) {
                String text = extractor.extract(Files.readString(file, StandardCharsets.UTF_8));
                Set<String> seen = new HashSet<>();
                Matcher m = WORD.matcher(text);
                while (m.find()) {
                    seen.add(m.group().toLowerCase(Locale.ROOT));
                }
                seen.forEach(w -> pages.merge(w, 1, Integer::sum));
                pageCount++;
            }
        }
        Map<String, Integer> counts = new HashMap<>();
        long total = 0;
        int vocab = 0;
        for (Map.Entry<String, Integer> e : pages.entrySet()) {
            if (e.getValue() < MIN_PAGES) {
                continue;
            }
            vocab++;
            String w = e.getKey();
            for (int i = 0; i + 2 <= w.length(); i++) {
                counts.merge(w.substring(i, i + 2), 1, Integer::sum);
                total++;
            }
        }
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        Set<String> common = new TreeSet<>();
        long covered = 0;
        for (Map.Entry<String, Integer> e : sorted) {
            if (covered >= COVERAGE * total) {
                break;
            }
            common.add(e.getKey());
            covered += e.getValue();
        }
        System.out.printf("網頁 %d 個；至少出現在 %d 個網頁的詞 %d 個；bigram 種類 %d，常見 %d 種（涵蓋 %.1f%%）%n",
                pageCount, MIN_PAGES, vocab, counts.size(), common.size(), 100.0 * covered / total);
        System.out.println(String.join(" ", common));
    }
}
