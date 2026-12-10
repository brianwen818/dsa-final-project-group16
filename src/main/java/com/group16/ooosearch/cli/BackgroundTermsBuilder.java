package com.group16.ooosearch.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.fetch.MediaWikiClient;
import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.fetch.TextExtractor;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.WebPage;
import com.group16.ooosearch.semantic.BackgroundTerms;
import com.group16.ooosearch.semantic.Tokenizer;

/**
 * 產生 Stage 4 判斷「專屬程度」用的背景詞頻表 {@code data/background-terms.tsv}（離線執行一次即可）。
 *
 * <p>背景語料和 Proposal 2.1 計算關鍵字權重時相同：其他 6 部假面騎士作品的台版維基條目（加上角色列表）。
 * 斷詞方式和 SemanticKeywordExpander 相同（jieba + 關鍵字詞典 + 停用詞），只保留出現至少 2 次的詞。
 *
 * <p>執行：mvn compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.BackgroundTermsBuilder
 */
public class BackgroundTermsBuilder {
    /** 台版標題（日版：電王、Decade、W、Fourze、Wizard、Build）。 */
    static final List<String> ZH_BACKGROUND = List.of(
            "假面騎士電王", "假面騎士Decade", "假面騎士W", "假面騎士Fourze", "假面騎士Wizard", "假面騎士Build");
    private static final String CHARACTER_LIST_SUFFIX = "角色列表";
    private static final int MIN_COUNT = 2;
    private static final List<String> VARIANTS = List.of("zh-tw", "zh-cn");

    public static void main(String[] args) throws IOException {
        PageFetcher fetcher = new PageFetcher(new PageCache());
        MediaWikiClient zh = new MediaWikiClient("zh.wikipedia.org", fetcher);
        KeywordList keywords = KeywordList.fromFile(RealSearchEngine.KEYWORDS_FILE);
        Tokenizer tokenizer = new Tokenizer(RealSearchEngine.STOPWORDS_FILE, keywords);
        TextExtractor extractor = new TextExtractor();

        List<WebPage> pages = new ArrayList<>();
        for (String title : ZH_BACKGROUND) {
            for (String t : List.of(title, title + CHARACTER_LIST_SUFFIX)) {
                // 繁體與簡體各抓一次：網頁有繁有簡（萌娘百科是簡體），泛用詞兩種寫法都要在背景中
                for (String variant : VARIANTS) {
                    try {
                        pages.add(zh.parse(t, variant));
                        System.out.println("已抓取：" + t + "（" + variant + "）");
                    } catch (IOException e) {
                        System.out.println("略過（不存在或抓取失敗）：" + t + "（" + variant + "）");
                    }
                }
            }
        }
        Map<String, Integer> counts = new HashMap<>();
        long total = 0;
        for (WebPage page : pages) {
            for (String token : tokenizer.tokenize(extractor.extract(page.getHtml()))) {
                counts.merge(token, 1, Integer::sum);
                total++;
            }
        }

        List<Map.Entry<String, Integer>> rows = new ArrayList<>(counts.entrySet());
        rows.removeIf(e -> e.getValue() < MIN_COUNT || e.getKey().contains("\t"));
        rows.sort(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));

        List<String> lines = new ArrayList<>();
        lines.add("# 背景詞頻表：其他 6 部假面騎士作品的台版維基條目（含角色列表），由 cli/BackgroundTermsBuilder 產生，請勿手動修改");
        lines.add("# 來源條目：" + String.join("、", ZH_BACKGROUND) + "（各加上角色列表；繁體 zh-tw 與簡體 zh-cn 各一份）");
        lines.add("# 格式：詞<TAB>次數；只列出至少 " + MIN_COUNT + " 次的詞");
        lines.add(BackgroundTerms.TOTAL_KEY + "\t" + total);
        for (Map.Entry<String, Integer> row : rows) {
            lines.add(row.getKey() + "\t" + row.getValue());
        }
        Files.write(BackgroundTerms.DEFAULT_FILE, lines, StandardCharsets.UTF_8);
        System.out.println("共 " + pages.size() + " 個條目、" + total + " 個詞，輸出 " + rows.size() + " 種詞到 "
                + BackgroundTerms.DEFAULT_FILE);
    }

    private BackgroundTermsBuilder() {
    }
}
