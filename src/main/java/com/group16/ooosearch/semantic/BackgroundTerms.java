package com.group16.ooosearch.semantic;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 背景詞頻：其他假面騎士作品條目中每個詞出現的比例，用來計算擴充詞的「專屬程度」（Proposal 2.1 的 spec）。
 *
 * <pre>
 * spec(x) = f_OOO(x) / ( f_OOO(x) + f_bg(x) )
 * </pre>
 * f 是「次數 ÷ 總詞數」。f_OOO 由這次搜尋爬到的網頁計算，f_bg 來自 {@code data/background-terms.tsv}
 * （{@code cli/BackgroundTermsBuilder} 離線產生）。「聲稱」「登場」這類在任何作品條目都常見的詞 spec 約 0.5 以下；
 * 「暹羅貓」這類只在 OOO 出現的詞 spec 接近 1；其他作品的角色名（例如「左翔太郎」）spec 接近 0。
 * 檔案不存在時 {@link #isAvailable()} 為 false，擴充器不做這項篩選。
 */
public class BackgroundTerms {
    public static final Path DEFAULT_FILE = Path.of("data", "background-terms.tsv");
    public static final String TOTAL_KEY = "__TOTAL__";

    private final Map<String, Integer> counts = new HashMap<>();
    private final long total;

    public BackgroundTerms(Path file) {
        long t = 0;
        if (file != null && Files.exists(file)) {
            try {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (String line : lines) {
                    if (line.isBlank() || line.startsWith("#")) {
                        continue;
                    }
                    int tab = line.lastIndexOf('\t');
                    if (tab <= 0) {
                        continue;
                    }
                    String word = line.substring(0, tab);
                    long n = Long.parseLong(line.substring(tab + 1).strip());
                    if (word.equals(TOTAL_KEY)) {
                        t = n;
                    } else {
                        counts.put(word, (int) n);
                    }
                }
            } catch (IOException | NumberFormatException e) {
                System.err.println("無法載入背景詞頻 " + file + "：" + e.getMessage());
                counts.clear();
                t = 0;
            }
        }
        this.total = t;
    }

    /** 測試用：直接給次數與總詞數。 */
    public BackgroundTerms(Map<String, Integer> counts, long total) {
        this.counts.putAll(counts);
        this.total = total;
    }

    public boolean isAvailable() {
        return total > 0;
    }

    /** 背景中的次數。 */
    public int count(String word) {
        return counts.getOrDefault(word, 0);
    }

    /** 背景中的比例 f_bg(x)。 */
    public double rate(String word) {
        return total == 0 ? 0 : (double) counts.getOrDefault(word, 0) / total;
    }

    /** spec(x)；localRate 是這次搜尋的 f_OOO(x)。兩者都是 0 時回傳 1（沒有證據說它不專屬）。 */
    public double specificity(String word, double localRate) {
        double bg = rate(word);
        return localRate + bg == 0 ? 1 : localRate / (localRate + bg);
    }
}
