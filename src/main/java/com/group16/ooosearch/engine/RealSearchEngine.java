package com.group16.ooosearch.engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.group16.ooosearch.fetch.PageCache;
import com.group16.ooosearch.fetch.PageFetcher;
import com.group16.ooosearch.fetch.TextExtractor;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.model.WebPage;
import com.group16.ooosearch.scoring.QueryAwarePageScorer;
import com.group16.ooosearch.search.CachedGoogleProvider;
import com.group16.ooosearch.search.CandidateFinder;
import com.group16.ooosearch.search.DuckDuckGoProvider;
import com.group16.ooosearch.search.MediaWikiProvider;
import com.group16.ooosearch.search.QueryScope;
import com.group16.ooosearch.search.QueryTranslator;
import com.group16.ooosearch.search.WikidataTranslator;
import com.group16.ooosearch.search.SearchProvider;
import com.group16.ooosearch.semantic.SemanticKeywordExpander;
import com.group16.ooosearch.snippet.ImageFinder;
import com.group16.ooosearch.snippet.PassageRanker;
import com.group16.ooosearch.tree.RealSiteRanker;
import com.group16.ooosearch.tree.SiteCrawler;
import com.group16.ooosearch.tree.SiteResult;
import com.group16.ooosearch.tree.SiteResults;
import com.group16.ooosearch.tree.WebNode;
import com.group16.ooosearch.tree.WebTree;

public class RealSearchEngine implements SearchEngine {
    public static final Path KEYWORDS_FILE = Path.of("data", "keywords.txt");
    public static final Path QUERY_SYNONYMS_FILE = Path.of("data", "query-synonyms.txt");
    public static final Path STOPWORDS_FILE = Path.of("data", "stopwords.txt");
    public static final Path EXPANSION_EXCLUDES_FILE = Path.of("data", "expansion-excludes.txt");

    public static final int MAX_DEPTH = 2;
    public static final int MAX_PAGES_PER_TREE = 15;
    public static final int MAX_CHILDREN_PER_NODE = 5;
    public static final int PASSAGE_SITES = 10;
    public static final int IMAGE_SITES = 5;
    public static final int NEW_TERMS_PER_ROUND = 2;
    public static final int MORE_RESULTS_PER_PROVIDER = 3;
    public static final int FALLBACK_LIMIT = 10;

    public record ExpansionRound(int round, List<Keyword> terms, Map<String, Double> relevance, List<String> newUrls) {
    }

    private final PageFetcher fetcher;
    private final SearchProvider googleProvider;
    private final List<SearchProvider> rawProviders;
    private final CandidateFinder finder;
    private final KeywordList baseKeywords;
    private final Path synonymsFile;
    private final SemanticKeywordExpander expander;
    private final ImageFinder imageFinder;
    private final QueryTranslator translator;
    private Consumer<String> progress = message -> { };
    private List<ExpansionRound> lastRounds = List.of();

    public RealSearchEngine(PageFetcher fetcher, SearchProvider google, List<SearchProvider> scopedProviders,
                            KeywordList keywords, Path synonymsFile, SemanticKeywordExpander expander) {
        this(fetcher, google, scopedProviders, keywords, synonymsFile, expander, QueryTranslator.NONE);
    }

    public RealSearchEngine(PageFetcher fetcher, SearchProvider google, List<SearchProvider> scopedProviders,
                            KeywordList keywords, Path synonymsFile, SemanticKeywordExpander expander,
                            QueryTranslator translator) {
        this.translator = translator;
        this.fetcher = fetcher;
        this.googleProvider = google;
        this.rawProviders = scopedProviders == null ? List.of() : List.copyOf(scopedProviders);
        this.finder = new CandidateFinder(google, scopedProviders);
        this.baseKeywords = keywords;
        this.synonymsFile = synonymsFile;
        this.expander = expander;
        this.imageFinder = new ImageFinder(fetcher);
    }

    public static RealSearchEngine createDefault() throws IOException {
        PageFetcher fetcher = new PageFetcher(new PageCache());
        KeywordList keywords = KeywordList.fromFile(KEYWORDS_FILE);
        return new RealSearchEngine(fetcher, new CachedGoogleProvider(),
                List.of(new MediaWikiProvider(fetcher), new DuckDuckGoProvider(fetcher)),
                keywords, QUERY_SYNONYMS_FILE,
                new SemanticKeywordExpander(STOPWORDS_FILE, EXPANSION_EXCLUDES_FILE, keywords),
                new WikidataTranslator(fetcher));
    }

    public RealSearchEngine onProgress(Consumer<String> progress) {
        this.progress = progress;
        return this;
    }

    public List<ExpansionRound> getLastRounds() {
        return lastRounds;
    }

    @Override
    public SearchResponse search(String query) {
        try {
            return run(query.strip());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private SearchResponse run(String query) throws IOException {
        Keyword topic = QueryScope.findTopic(baseKeywords);
        List<String> translations = translate(query);
        Keyword queryKeyword = QueryScope.queryKeyword(query, translations, synonymsFile, baseKeywords);
        List<Keyword> exclusions = QueryScope.queryExclusions(query, translations, synonymsFile);
        PassageRanker passageRanker = new PassageRanker(queryKeyword, exclusions, topic);

        // 1. 候選網址
        Set<String> urls = new LinkedHashSet<>(finder.find(query, queryKeyword, topic));
        progress.accept("候選網址 " + urls.size() + " 個（查詢寫法：" + queryKeyword.getForms() + "）");

        // 2. 建樹排名
        KeywordList keywords = baseKeywords;
        List<SiteResult> results = rank(urls, keywords, queryKeyword, exclusions);

        // 3–4. 從段落找擴充詞，再搜尋、重新排名（最多 2 輪）
        List<Keyword> expanded = new ArrayList<>();
        List<ExpansionRound> rounds = new ArrayList<>();
        for (int round = 1; round <= SemanticKeywordExpander.MAX_ITERATIONS; round++) {
            List<WebPage> passagePages = passagePages(results, keywords, passageRanker);
            if (passagePages.isEmpty()) {
                break;
            }
            KeywordList input = new KeywordList(keywords.toList());
            input.add(queryKeyword);
            expander.expand(passagePages, input, crawledPages(results));
            List<Keyword> newTerms = new ArrayList<>(expander.getLastExpandedKeywords());
            if (newTerms.isEmpty()) {
                break;
            }
            expanded.addAll(newTerms);
            List<Keyword> merged = new ArrayList<>(keywords.toList());
            merged.addAll(newTerms);
            keywords = new KeywordList(merged);

            List<String> terms = new ArrayList<>();
            for (int i = 0; i < Math.min(NEW_TERMS_PER_ROUND, newTerms.size()); i++) {
                terms.add(newTerms.get(i).getName());
            }
            List<String> newUrls = new ArrayList<>();
            for (String url : finder.findMore(terms, topic, MORE_RESULTS_PER_PROVIDER)) {
                if (urls.add(url)) {
                    newUrls.add(url);
                }
            }
            rounds.add(new ExpansionRound(round, newTerms, expander.getLastRelevance(), newUrls));
            progress.accept("第 " + round + " 輪擴充：" + names(newTerms) + "，再搜尋找到 " + newUrls.size() + " 個新網址");
            results = rank(urls, keywords, queryKeyword, exclusions);
        }
        lastRounds = List.copyOf(rounds);

        // 5. 最終結果、段落與圖片
        results = SiteResults.sortScorableFirst(SiteResults.dropRedirectDuplicates(results));
        Map<String, List<Passage>> passages = new LinkedHashMap<>();
        Set<String> shown = new HashSet<>();
        int rank = 0;
        for (SiteResult site : results) {
            if (!hasScore(site) || rank >= PASSAGE_SITES) {
                break;
            }
            List<Passage> top = passageRanker.topPassages(site, keywords, PassageRanker.DEFAULT_TOP, shown);
            if (rank < IMAGE_SITES) {
                List<Passage> withImages = new ArrayList<>();
                for (Passage passage : top) {
                    withImages.add(imageFinder.addImage(passage, keywords));
                }
                top = withImages;
            }
            passages.put(site.getRootUrl(), top);
            rank++;
        }

        // 6. 若完全搜不到 OOO 相關結果（無可評分網站或完全沒有出現查詢詞的段落），改回傳原始瀏覽器搜尋結果
        boolean noScorableSite = results.stream().noneMatch(RealSearchEngine::hasScore);
        boolean noMatchingPassage = passages.values().stream().allMatch(List::isEmpty);
        if (noScorableSite || noMatchingPassage) {
            progress.accept("OOO 資料中查無「" + query + "」，改用一般搜尋引擎原始結果…");
            return fallbackRawSearch(query, keywords, expanded);
        }

        progress.accept("完成：" + results.size() + " 個網站，擴充詞 " + names(expanded));
        return new SearchResponse(query, keywords, results, expanded, passages, false);
    }

    /** 搜不到 OOO 相關內容時，改用不加「假面騎士OOO」的原始查詢取回一般搜尋結果。 */
    private SearchResponse fallbackRawSearch(String query, KeywordList keywords, List<Keyword> expanded) {
        Set<String> rawUrls = new LinkedHashSet<>();
        if (googleProvider != null) {
            rawUrls.addAll(googleProvider.search(query, FALLBACK_LIMIT));
        }
        if (rawUrls.size() < FALLBACK_LIMIT) {
            for (SearchProvider provider : rawProviders) {
                if (provider instanceof DuckDuckGoProvider) {
                    rawUrls.addAll(provider.search(query, FALLBACK_LIMIT - rawUrls.size()));
                }
            }
        }

        List<SiteResult> fallbackResults = new ArrayList<>();
        Map<String, List<Passage>> fallbackPassages = new LinkedHashMap<>();

        for (String url : rawUrls) {
            WebPage page;
            try {
                page = fetcher.fetch(url);
            } catch (IOException | RuntimeException e) {
                page = new WebPage(url, url, "");
            }
            WebTree tree = new WebTree(page);
            fallbackResults.add(new SiteResult(url, 0.0, tree));

            String plain = new TextExtractor().extract(page.getHtml()).strip();
            if (!plain.isEmpty()) {
                String snippet = plain.length() > 160 ? plain.substring(0, 160) + "…" : plain;
                fallbackPassages.put(url, List.of(new Passage(
                        snippet,
                        List.of("一般網頁搜尋結果"),
                        url,
                        url,
                        page.getTitle(),
                        0.0,
                        0,
                        List.of("一般搜尋"),
                        null, null, null, null
                )));
            }
        }
        progress.accept("一般搜尋完成：共 " + fallbackResults.size() + " 個原始網頁結果");
        return new SearchResponse(query, keywords, fallbackResults, expanded, fallbackPassages, true);
    }

    private List<String> translate(String query) throws IOException {
        if (!QueryScope.queryKeyword(query, synonymsFile, baseKeywords).getAliases().isEmpty()) {
            return List.of();
        }
        try {
            List<String> translations = translator.translate(query);
            if (!translations.isEmpty()) {
                progress.accept("翻譯：" + query + " → " + translations);
            }
            return translations;
        } catch (IOException | RuntimeException e) {
            progress.accept("翻譯失敗，改用原查詢：" + e.getMessage());
            return List.of();
        }
    }

    private List<SiteResult> rank(Set<String> urls, KeywordList keywords, Keyword queryKeyword, List<Keyword> exclusions) {
        progress.accept("爬取與計分 " + urls.size() + " 個網站…");
        QueryAwarePageScorer scorer = new QueryAwarePageScorer(queryKeyword, exclusions);
        SiteCrawler crawler = new SiteCrawler(MAX_DEPTH, MAX_PAGES_PER_TREE, MAX_CHILDREN_PER_NODE, fetcher, scorer);
        return new RealSiteRanker(crawler).rank(new ArrayList<>(urls), keywords);
    }

    private static List<WebPage> passagePages(List<SiteResult> results, KeywordList keywords, PassageRanker ranker) {
        List<WebPage> pages = new ArrayList<>();
        Set<String> shown = new HashSet<>();
        int count = 0;
        for (SiteResult site : SiteResults.dropRedirectDuplicates(results)) {
            if (!hasScore(site) || count >= PASSAGE_SITES) {
                continue;
            }
            count++;
            for (Passage passage : ranker.topPassages(site, keywords, PassageRanker.DEFAULT_TOP, shown)) {
                pages.add(new WebPage(passage.anchorUrl(), passage.pageTitle(), "<p>" + escape(passage.text()) + "</p>"));
            }
        }
        return pages;
    }

    private static List<WebPage> crawledPages(List<SiteResult> results) {
        Map<String, WebPage> pages = new LinkedHashMap<>();
        for (SiteResult site : results) {
            collectPages(site.getTree().getRoot(), pages);
        }
        return new ArrayList<>(pages.values());
    }

    private static void collectPages(WebNode node, Map<String, WebPage> pages) {
        if (node.getPageResult() != null) {
            pages.putIfAbsent(node.getWebPage().getUrl(), node.getWebPage());
        }
        for (WebNode child : node.getChildren()) {
            collectPages(child, pages);
        }
    }

    private static boolean hasScore(SiteResult site) {
        return SiteResults.isScorable(site) && site.getTotalScore() > 0;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static List<String> names(List<Keyword> keywords) {
        List<String> names = new ArrayList<>();
        for (Keyword keyword : keywords) {
            names.add(keyword.getName());
        }
        return names;
    }
}