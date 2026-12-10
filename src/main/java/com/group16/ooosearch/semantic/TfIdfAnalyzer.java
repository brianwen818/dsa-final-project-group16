package com.group16.ooosearch.semantic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import com.group16.ooosearch.fetch.TextExtractor;
import com.group16.ooosearch.model.WebPage;

public class TfIdfAnalyzer {
    /** 專屬程度低於這個值（在其他作品條目中比在 OOO 網頁中還常見）的詞不當擴充詞。 */
    public static final double MIN_SPECIFICITY = 0.5;

    private final Tokenizer tokenizer;
    private final TextExtractor textExtractor; // 建立 TextExtractor 實例
    private final BackgroundTerms backgroundTerms;

    public TfIdfAnalyzer(Tokenizer tokenizer) {
        this(tokenizer, new BackgroundTerms(Map.of(), 0));
    }

    /**
     * backgroundTerms：其他作品條目的詞頻（Proposal 2.1 的 f_bg）。有提供時，候選詞分數再乘上專屬程度 spec(x)，
     * 專屬程度低於 {@link #MIN_SPECIFICITY} 的詞直接剔除。
     */
    public TfIdfAnalyzer(Tokenizer tokenizer, BackgroundTerms backgroundTerms) {
        this.tokenizer = tokenizer;
        this.textExtractor = new TextExtractor(); // 初始化
        this.backgroundTerms = backgroundTerms;
    }

    public static class CandidateWord {
        private final String word;
        private final double score;
        private final int pages;

        public CandidateWord(String word, double score) {
            this(word, score, 0);
        }

        /** pages：和原關鍵字一起出現在幾個不同的網頁（段落）中。 */
        public CandidateWord(String word, double score, int pages) {
            this.word = word;
            this.score = score;
            this.pages = pages;
        }

        public String getWord() { return word; }
        public double getScore() { return score; }
        public int getPages() { return pages; }

        @Override
        public String toString() {
            return word + String.format("(%.1f, %d頁)", score, pages);
        }
    }

    /**
     * 建構共現關係 Graph（鄰接表），並計算分數取出 Top-K 擴充詞（DF 以 pages 本身計算）。
     */
    public List<CandidateWord> extractTopK(List<WebPage> pages, Set<String> originalKeywords, int topK) {
        return extractTopK(pages, originalKeywords, topK, List.of());
    }

    /**
     * 同上，但 DF（文件頻率）改用 background 這批網頁計算（例如所有爬到的網頁）。
     * pages 只是少數相關段落時，「使用」「發出」這類泛用詞在段落中的 DF 很低、壓不下來；
     * 改用整批網頁當背景，泛用詞的 DF 高、IDF 低，只在少數網頁出現的專有名詞才會勝出。
     */
    public List<CandidateWord> extractTopK(List<WebPage> pages, Set<String> originalKeywords, int topK,
                                           List<WebPage> background) {
        // 1. 建立鄰接表 Graph：Map<WordA, Map<WordB, 共現次數>>
        Map<String, Map<String, Integer>> adjacencyList = new HashMap<>();
        Map<String, Integer> documentFrequency = new HashMap<>();
        Map<String, Integer> termCount = new HashMap<>(); // 這次搜尋的詞頻（spec 的 f_OOO）
        long totalTokens = 0;
        boolean useBackground = !background.isEmpty();
        int totalDocs = useBackground ? background.size() : pages.size();
        if (useBackground) {
            for (WebPage page : background) {
                if (page.getHtml() == null) continue;
                List<String> tokens = tokenizer.tokenize(textExtractor.extract(page.getHtml()), originalKeywords);
                for (String token : tokens) {
                    termCount.merge(token, 1, Integer::sum);
                }
                totalTokens += tokens.size();
                for (String token : new HashSet<>(tokens)) {
                    documentFrequency.merge(token, 1, Integer::sum);
                }
            }
        }

        Map<String, Integer> pagesWith = new HashMap<>(); // 詞 → 和原關鍵字一起出現的網頁數
        for (WebPage page : pages) {
            if (page.getHtml() == null) continue;
            
            // 使用實例方法 extract() 萃取正文
            String cleanText = textExtractor.extract(page.getHtml());
            List<String> tokens = tokenizer.tokenize(cleanText, originalKeywords); // 單字的原關鍵字（例如查詢詞「貓」）也保留
            if (!useBackground) {
                for (String token : tokens) {
                    termCount.merge(token, 1, Integer::sum);
                }
                totalTokens += tokens.size();
            }

            Set<String> uniqueTokensInDoc = new HashSet<>(tokens);
            boolean containsOriginal = uniqueTokensInDoc.stream().anyMatch(originalKeywords::contains);

            // 計算 DF (Document Frequency)；有背景網頁時已在上面算好
            if (!useBackground) {
                for (String token : uniqueTokensInDoc) {
                    documentFrequency.put(token, documentFrequency.getOrDefault(token, 0) + 1);
                }
            }

            // 若網頁包含原關鍵字，建立詞與詞之間的共現鄰接表邊（Edge）
            if (containsOriginal) {
                Set<String> seenHere = new HashSet<>();
                for (int i = 0; i < tokens.size(); i++) {
                    String wordA = tokens.get(i);
                    if (wordA.length() <= 1 && !originalKeywords.contains(wordA)) continue;

                    adjacencyList.putIfAbsent(wordA, new HashMap<>());
                    Map<String, Integer> neighbors = adjacencyList.get(wordA);

                    // 以前後視窗 (Window size = 5) 內的詞建立共現關係邊
                    int windowEnd = Math.min(i + 5, tokens.size());
                    for (int j = i + 1; j < windowEnd; j++) {
                        String wordB = tokens.get(j);
                        if (!wordB.equals(wordA) && (wordB.length() > 1 || originalKeywords.contains(wordB))) {
                            if (originalKeywords.contains(wordA)) seenHere.add(wordB);
                            if (originalKeywords.contains(wordB)) seenHere.add(wordA);
                            neighbors.put(wordB, neighbors.getOrDefault(wordB, 0) + 1);
                            
                            // 無向圖雙向記錄
                            adjacencyList.putIfAbsent(wordB, new HashMap<>());
                            adjacencyList.get(wordB).put(wordA, adjacencyList.get(wordB).getOrDefault(wordA, 0) + 1);
                        }
                    }
                }
                for (String word : seenHere) {
                    pagesWith.merge(word, 1, Integer::sum);
                }
            }
        }

        // 2. 評估圖中的節點分數（結合原關鍵字的連線權重與 TF-IDF）
        Map<String, Double> wordScores = new HashMap<>();
        for (String origKw : originalKeywords) {
            Map<String, Integer> neighbors = adjacencyList.get(origKw);
            if (neighbors != null) {
                for (Map.Entry<String, Integer> edge : neighbors.entrySet()) {
                    String candidate = edge.getKey();
                    if (originalKeywords.contains(candidate)) continue;

                    int coFreq = edge.getValue();
                    int df = Math.max(1, documentFrequency.getOrDefault(candidate, 1));
                    double tfIdfWeight = coFreq * Math.log((double) totalDocs / df + 1.0);

                    wordScores.put(candidate, wordScores.getOrDefault(candidate, 0.0) + tfIdfWeight);
                }
            }
        }

        // 2.5 專屬程度：score × spec(x)；在其他作品條目中比在 OOO 網頁中還常見的詞剔除
        if (backgroundTerms.isAvailable() && totalTokens > 0) {
            final long total = totalTokens;
            wordScores.entrySet().removeIf(entry -> {
                double spec = backgroundTerms.specificity(entry.getKey(),
                        (double) termCount.getOrDefault(entry.getKey(), 0) / total);
                if (spec < MIN_SPECIFICITY) {
                    return true;
                }
                entry.setValue(entry.getValue() * spec);
                return false;
            });
        }

        // 3. 使用 PriorityQueue 取出分數最高的前 K 個擴充詞
        PriorityQueue<CandidateWord> pq = new PriorityQueue<>(Comparator.comparingDouble(CandidateWord::getScore));
        for (Map.Entry<String, Double> entry : wordScores.entrySet()) {
            pq.offer(new CandidateWord(entry.getKey(), entry.getValue(), pagesWith.getOrDefault(entry.getKey(), 0)));
            if (pq.size() > topK) {
                pq.poll();
            }
        }

        List<CandidateWord> result = new ArrayList<>();
        while (!pq.isEmpty()) {
            result.add(0, pq.poll()); // 轉為由大到小排序
        }
        return result;
    }
}