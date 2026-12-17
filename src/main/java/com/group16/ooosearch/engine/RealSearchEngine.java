package com.group16.ooosearch.engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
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
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.model.WebPage;
import com.group16.ooosearch.scoring.QueryAwarePageScorer;
import com.group16.ooosearch.search.CachedGoogleProvider;
import com.group16.ooosearch.search.CandidateFinder;
import com.group16.ooosearch.search.DuckDuckGoProvider;
import com.group16.ooosearch.search.MediaWikiProvider;
import com.group16.ooosearch.search.InputGuard;
import com.group16.ooosearch.search.QueryBridge;
import com.group16.ooosearch.model.SourceQuality;
import com.group16.ooosearch.search.RelatedTerms;
import com.group16.ooosearch.search.TaxonBridge;
import com.group16.ooosearch.search.QueryScope;
import com.group16.ooosearch.search.QuestionParser;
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

/**
 * 正式版搜尋引擎：把 Stage 1–4 與段落摘要串成一次完整的搜尋。Stage 5 的網站只呼叫這個類別。
 *
 * <ol>
 *   <li>查詢限定在 OOO 範圍內，找候選網址（{@link CandidateFinder}）。</li>
 *   <li>爬子頁面建樹，單頁分數 = OOO 分數 × 查詢詞相關度（{@link QueryAwarePageScorer}），依網站總分排名。</li>
 *   <li>從前幾名網站挑出相關段落（{@link PassageRanker}），交給 Stage 4 找擴充詞（{@link SemanticKeywordExpander}）。</li>
 *   <li>用前 2 個新擴充詞再搜尋，新網址加入候選；以「OOO 關鍵字 + 擴充詞」重新計分排名。最多 2 輪。</li>
 *   <li>最終結果：去除重新導向的重複網站，前 10 名附上相關段落，前 5 名的段落再找圖片（{@link ImageFinder}）。</li>
 * </ol>
 * 已抓過的網頁都在快取中，重新計分時不必重新連線；只有新網址需要連網。
 */
public class RealSearchEngine implements SearchEngine {
    public static final Path KEYWORDS_FILE = Path.of("data", "keywords.txt");
    public static final Path QUERY_SYNONYMS_FILE = Path.of("data", "query-synonyms.txt");
    public static final Path STOPWORDS_FILE = Path.of("data", "stopwords.txt");
    public static final Path EXPANSION_EXCLUDES_FILE = Path.of("data", "expansion-excludes.txt");

    public static final int MAX_DEPTH = 2;
    public static final int MAX_PAGES_PER_TREE = 15;
    public static final int MAX_CHILDREN_PER_NODE = 5;
    /** 前幾名網站要附上段落；也是擴充詞的來源。 */
    public static final int PASSAGE_SITES = 10;
    /** 前幾名網站的段落要找圖片（每張圖都可能要連到 Fandom）。 */
    public static final int IMAGE_SITES = 5;
    /** 每輪擴充後，用前幾個新擴充詞再搜尋。 */
    public static final int NEW_TERMS_PER_ROUND = 2;
    public static final int MORE_RESULTS_PER_PROVIDER = 3;
    /** 攻擊字串、注入、髒話不再顯示原字，回應中的查詢改成這個。 */
    public static final String HIDDEN_QUERY = "（已隱藏）";

    /** 一輪擴充的紀錄：新擴充詞（含權重）、相關度、再搜尋找到的新網址。 */
    public record ExpansionRound(int round, List<Keyword> terms, Map<String, Double> relevance, List<String> newUrls) {
    }

    private final PageFetcher fetcher;
    private final CandidateFinder finder;
    private final KeywordList baseKeywords;
    private final Path synonymsFile;
    private final SemanticKeywordExpander expander;
    private final ImageFinder imageFinder;
    private final QueryTranslator translator;
    /** 動物 → 核心硬幣（連 Wikidata）；null 表示不用（測試不連網）。 */
    private TaxonBridge taxonBridge = null;
    /** 聯想詞（連 Wikidata）；null 表示不用（測試不連網）。 */
    private RelatedTerms relatedTerms = null;
    /** 下一次內部搜尋要額外比對的寫法（用完即清空）。 */
    private List<String> extraAliases = List.of();
    /**
     * 使用者在網站上選的輸入語言（Wikidata 語言代碼，例如 ko、ja、fr）；null 表示自動判斷（2026-12-17）。
     * 只影響使用者原本的查詢：聯想詞重搜等內部的再搜尋都是中文，不套用。
     */
    private String inputLanguage = null;
    /** 正在跑聯想或保底用的內部搜尋（內部搜尋不再觸發聯想與保底）。 */
    private boolean inFallback = false;
    /** 正在做假面騎士備援搜尋（範圍是整個假面騎士系列，不是 OOO），見 franchiseSearch()。 */
    private boolean franchiseMode = false;
    /** 「慾望」保底回答（所有無關查詢共用，算一次就記住）。 */
    private List<Passage> desireAnswers = null;
    private Consumer<String> progress = message -> { };
    private List<ExpansionRound> lastRounds = List.of();
    private Duration timeBudget = null;
    // 爬蟲執行緒（RealSiteRanker 同時爬好幾個網站）也會讀寫這兩個欄位，見 timeIsUp()
    private volatile long deadline = Long.MAX_VALUE;
    private volatile boolean timeUp = false;
    /** 使用者取消了嗎（網站用，見 cancelWhen）；爬蟲執行緒也會讀。 */
    private volatile java.util.function.BooleanSupplier cancelled = () -> false;

    public RealSearchEngine(PageFetcher fetcher, SearchProvider google, List<SearchProvider> scopedProviders,
                            KeywordList keywords, Path synonymsFile, SemanticKeywordExpander expander) {
        this(fetcher, google, scopedProviders, keywords, synonymsFile, expander, QueryTranslator.NONE);
    }

    /** translator：關鍵字表與同義詞表都查不到查詢詞時，用來把外語查詢翻成中日文。 */
    public RealSearchEngine(PageFetcher fetcher, SearchProvider google, List<SearchProvider> scopedProviders,
                            KeywordList keywords, Path synonymsFile, SemanticKeywordExpander expander,
                            QueryTranslator translator) {
        this.translator = translator;
        this.fetcher = fetcher;
        this.finder = new CandidateFinder(google, scopedProviders);
        this.baseKeywords = keywords;
        this.synonymsFile = synonymsFile;
        this.expander = expander;
        this.imageFinder = new ImageFinder(fetcher);
    }

    /** 使用 data/ 下的檔案、網頁快取 data/cache，以及 Google 快取、中文維基、DuckDuckGo 三個來源。 */
    public static RealSearchEngine createDefault() throws IOException {
        PageFetcher fetcher = new PageFetcher(new PageCache());
        KeywordList keywords = KeywordList.fromFile(KEYWORDS_FILE);
        return new RealSearchEngine(fetcher, new CachedGoogleProvider(),
                List.of(new MediaWikiProvider(fetcher), new DuckDuckGoProvider(fetcher)),
                keywords, QUERY_SYNONYMS_FILE,
                new SemanticKeywordExpander(STOPWORDS_FILE, EXPANSION_EXCLUDES_FILE, keywords),
                new WikidataTranslator(fetcher)).withTaxonBridge(new TaxonBridge(fetcher))
                .withRelatedTerms(new RelatedTerms(fetcher));
    }

    /** 設定進度訊息的輸出（例如 System.out::println）；預設不輸出。 */
    public RealSearchEngine onProgress(Consumer<String> progress) {
        this.progress = progress;
        return this;
    }

    /**
     * 設定「使用者取消了嗎」的檢查（網站用；null 表示不會取消）。取消後爬蟲不再抓新網頁（同時間到），
     * 搜尋在下一個檢查點丟出 {@link java.util.concurrent.CancellationException}，不再擴充、找圖片或做備援搜尋。
     */
    public RealSearchEngine cancelWhen(java.util.function.BooleanSupplier check) {
        this.cancelled = check == null ? () -> false : check;
        return this;
    }

    /**
     * 設定一次搜尋的時間上限（網站用；命令列預設不限制）。超過後不再抓新網頁、不再擴充與找圖片，
     * 直接用已抓到的網頁排名並回傳，回應的 {@link SearchResponse#isPartial()} 為 true。
     */
    public RealSearchEngine withTimeBudget(Duration budget) {
        this.timeBudget = budget;
        return this;
    }

    /**
     * 輸入語言：null 或 zh 為自動判斷；en 時外語翻譯只查英文；其他語言（ja、ko、fr…）時，查詢中不是中文、
     * 也不是已知寫法的詞，都先用那個語言查 Wikidata 翻成中文（例如法文 chat 只當「貓」，不會變成「線上聊天」）。
     */
    public RealSearchEngine withInputLanguage(String language) {
        this.inputLanguage = language == null || language.isBlank() || language.equals("zh") ? null : language;
        return this;
    }

    /** 這一次搜尋實際套用的輸入語言（內部的再搜尋一律自動判斷）。 */
    private String language() {
        return inFallback ? null : inputLanguage;
    }

    /** 設定動物 → 核心硬幣的橋接（createDefault 會設定；測試可不設以免連網）。 */
    public RealSearchEngine withTaxonBridge(TaxonBridge bridge) {
        this.taxonBridge = bridge;
        return this;
    }

    /** 設定聯想詞查詢（createDefault 會設定；測試可傳入假的）。 */
    public RealSearchEngine withRelatedTerms(RelatedTerms related) {
        this.relatedTerms = related;
        return this;
    }

    /** 最近一次搜尋的擴充紀錄（命令列 Demo 與報告用）。 */
    public List<ExpansionRound> getLastRounds() {
        return lastRounds;
    }

    @Override
    public SearchResponse search(String query) {
        String q = QueryScope.clean(query);
        if (q.isEmpty()) {
            return new SearchResponse("", baseKeywords, List.of(), List.of())
                    .withDetails(List.of("查詢是空的，請輸入關鍵字"), List.of(), List.of(), false).withFailure("EMPTY");
        }
        try {
            return run(q);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private SearchResponse run(String original) throws IOException {
        if (!inFallback) {
            searchStart = System.currentTimeMillis();
        }
        deadline = timeBudget == null ? Long.MAX_VALUE : System.currentTimeMillis() + timeBudget.toMillis();
        timeUp = false;
        checkCancelled();

        // 0a. 攻擊字串、提示詞注入、髒話、只有注音：連網前就擋下（不送到外部搜尋網站）
        InputGuard.Kind guard = InputGuard.classify(original);
        if (guard != InputGuard.Kind.OK) {
            boolean hide = guard == InputGuard.Kind.ATTACK || guard == InputGuard.Kind.INJECTION
                    || guard == InputGuard.Kind.PROFANITY;
            String note = switch (guard) {
                case ATTACK -> "偵測到網頁攻擊字串，沒有送出搜尋";
                case INJECTION -> "偵測到要求忽略指示的文字（提示詞注入），沒有送出搜尋";
                case PROFANITY -> "這個詞不會拿去搜尋，換個關鍵字吧";
                case BOPOMOFO -> "只有注音符號，看起來還沒選字";
                default -> "";
            };
            progress.accept(note);
            return new SearchResponse(hide ? HIDDEN_QUERY : original, baseKeywords, List.of(), List.of())
                    .withDetails(List.of(note), List.of(), List.of(), false).withFailure(guard.name());
        }

        // 0b. 橋接：emoji、集數、長得像 OOO 的字先換成文字
        List<String> bridgeNotes = new ArrayList<>();
        QueryBridge.Result bridged = QueryBridge.bridge(original);
        String working = original;
        if (bridged.changed()) {
            working = QueryScope.clean(bridged.query());
            bridgeNotes.add(bridged.note());
            progress.accept(bridged.note());
        }

        // 0c. 中英文以外的語言（韓文、俄文、日文假名…）：先用 Wikidata 翻成中文再搜尋（2026-12-17）；
        //     翻不出來、或只有符號，才直接回覆回答不出來
        QueryScope.Language language = QueryScope.language(working, synonymsFile, baseKeywords);
        String chosen = language();
        boolean chosenNeedsTranslation = chosen != null && !chosen.equals("en");
        if (language == QueryScope.Language.OTHER
                || (chosenNeedsTranslation && language == QueryScope.Language.SUPPORTED)) {
            String translated = translateForeignTerms(working, chosen);
            if (translated != null && !translated.equals(working)) {
                String note = "翻譯：「" + working + "」→「" + translated + "」（Wikidata"
                        + (chosen != null ? "，輸入語言 " + chosen : "") + "）";
                bridgeNotes.add(note);
                progress.accept(note);
                working = translated;
                language = QueryScope.language(working, synonymsFile, baseKeywords);
            }
        }
        if (language != QueryScope.Language.SUPPORTED) {
            String failure = language == QueryScope.Language.OTHER ? "UNSUPPORTED_LANGUAGE" : "NO_LETTERS";
            String note = language == QueryScope.Language.OTHER
                    ? "翻不出「" + working + "」：Wikidata 找不到對應的中文，換成中文或英文試試"
                    : "查詢裡沒有文字，只有符號、表情符號或數字";
            progress.accept(note);
            return new SearchResponse(original, baseKeywords, List.of(), List.of())
                    .withDetails(List.of(note), List.of(), List.of(), false).withFailure(failure);
        }

        // 0d. 亂打（asdfghjkl、哈哈哈哈）：不浪費 1～2 分鐘去搜尋
        java.util.Set<String> known = QueryScope.knownForms(synonymsFile, baseKeywords);
        if (InputGuard.isGibberish(working, known)) {
            String note = "看起來是亂打的字，沒有送出搜尋";
            progress.accept(note);
            return new SearchResponse(original, baseKeywords, List.of(), List.of())
                    .withDetails(List.of(note), List.of(), List.of(), false).withFailure("GIBBERISH");
        }

        // 問句先拆成關鍵詞（「安卡最後怎麼了？」→「安卡 最後」）
        String query = working;
        String questionNote = null;
        if (QuestionParser.looksLikeQuestion(working)) {
            List<String> keyTerms = QuestionParser.keyTerms(working, known);
            query = QueryScope.clean(String.join(" ", keyTerms));
            if (!query.equals(working)) {
                questionNote = "問句理解為關鍵詞：「" + query + "」";
                progress.accept(questionNote);
            }
        }

        Keyword topic = franchiseMode ? FRANCHISE_TOPIC : QueryScope.findTopic(baseKeywords);
        // 單一個比對不到的詞：先查類別橋接表，再查生物分類樹（動物 → 核心硬幣）；假面騎士備援搜尋不換成 OOO 的詞
        if (!franchiseMode && QueryScope.splitTerms(query).size() == 1 && QueryScope.analyze(query, List.of(), synonymsFile, baseKeywords)
                .matches().get(0).kind() == QueryScope.MatchKind.NONE) {
            java.util.Optional<QueryBridge.Result> category = QueryBridge.category(query);
            if (category.isPresent()) {
                bridgeNotes.add(category.get().note());
                progress.accept(category.get().note());
                query = category.get().query();
            } else if (taxonBridge != null) {
                java.util.Optional<TaxonBridge.Result> taxon = taxonBridge.lookup(query);
                if (taxon.isPresent()) {
                    String note = "「" + query + "」在生物分類上往上找：" + taxon.get().shortPath()
                            + "。它" + taxon.get().reason() + "，改為搜尋「" + taxon.get().combo() + "」";
                    bridgeNotes.add(note);
                    progress.accept(note);
                    query = taxon.get().combo();
                }
            }
        }

        List<String> translations = translate(query);
        QueryScope.Analysis analysis = QueryScope.analyze(query, translations, synonymsFile, baseKeywords);
        Keyword queryKeyword = analysis.combined();
        List<Keyword> terms = analysis.terms();
        if (!extraAliases.isEmpty() && terms.size() == 1) {
            // 聯想詞重搜：帶上它在 Wikidata 的所有寫法（「美國」也比對簡體網頁的「美国」與英文的 United States）
            List<String> aliases = new ArrayList<>(queryKeyword.getAliases());
            for (String alias : extraAliases) {
                if (!alias.equalsIgnoreCase(queryKeyword.getName()) && !aliases.contains(alias)) {
                    aliases.add(alias);
                }
            }
            queryKeyword = new Keyword(queryKeyword.getName(), 1.0, aliases);
            terms = List.of(queryKeyword);
            analysis = new QueryScope.Analysis(queryKeyword, terms, analysis.matches(), analysis.suggestions());
        }
        extraAliases = List.of();
        List<Keyword> exclusions = QueryScope.queryExclusions(query, translations, synonymsFile);
        PassageRanker passageRanker = new PassageRanker(queryKeyword, terms, exclusions, topic);

        // 1. 候選網址
        Set<String> urls = new LinkedHashSet<>(finder.find(query, QueryScope.scopedQueries(analysis, topic,
                CandidateFinder.MAX_QUERY_VARIANTS, franchiseMode ? QueryScope.FRANCHISE : QueryScope.TOPIC)));
        progress.accept("候選網址 " + urls.size() + " 個（查詢寫法：" + queryKeyword.getForms() + "）");
        checkCancelled();

        // 2. 建樹排名
        // 假面騎士備援搜尋：網頁只要提到假面騎士就算相關（不用 OOO 的關鍵字表）
        KeywordList keywords = franchiseMode ? new KeywordList(List.of(FRANCHISE_TOPIC)) : baseKeywords;
        List<SiteResult> results = rank(urls, keywords, queryKeyword, terms, exclusions);

        // 3–4. 從段落找擴充詞，再搜尋、重新排名（最多 2 輪）
        List<Keyword> expanded = new ArrayList<>();
        List<ExpansionRound> rounds = new ArrayList<>();
        // 假面騎士備援搜尋不擴充（擴充詞與再搜尋都以 OOO 為範圍），也比較快
        int maxRounds = franchiseMode ? 0 : SemanticKeywordExpander.MAX_ITERATIONS;
        for (int round = 1; round <= maxRounds; round++) {
            checkCancelled();
            if (timeIsUp()) {
                break;
            }
            List<WebPage> passagePages = passagePages(results, keywords, passageRanker);
            if (passagePages.isEmpty()) {
                break;
            }
            KeywordList input = new KeywordList(keywords.toList());
            input.add(queryKeyword); // 查詢詞也算已知詞：不會被擴充，也能當共現圖的起點
            expander.expand(passagePages, input, crawledPages(results)); // DF 以所有爬到的網頁計算
            progress.accept("第 " + round + " 輪候選詞：" + expander.getLastCandidates());
            List<Keyword> newTerms = new ArrayList<>(expander.getLastExpandedKeywords());
            if (newTerms.isEmpty()) {
                break;
            }
            KeywordList previousKeywords = keywords;
            expanded.addAll(newTerms);
            List<Keyword> merged = new ArrayList<>(keywords.toList());
            merged.addAll(newTerms);
            keywords = new KeywordList(merged);

            List<String> searchTerms = new ArrayList<>();
            for (int i = 0; i < Math.min(NEW_TERMS_PER_ROUND, newTerms.size()); i++) {
                searchTerms.add(newTerms.get(i).getName());
            }
            List<String> newUrls = new ArrayList<>();
            for (String url : finder.findMore(searchTerms, topic, MORE_RESULTS_PER_PROVIDER)) {
                if (urls.add(url)) {
                    newUrls.add(url);
                }
            }
            rounds.add(new ExpansionRound(round, newTerms, expander.getLastRelevance(), newUrls));
            progress.accept("第 " + round + " 輪擴充：" + names(newTerms) + "，再搜尋找到 " + newUrls.size() + " 個新網址");
            List<SiteResult> reranked = rank(urls, keywords, queryKeyword, terms, exclusions);
            if (timeIsUp() && reranked.size() < results.size()) {
                // 時間在重新排名途中用完：還沒輪到的網站沒有爬（RealSiteRanker 直接略過），新排名缺了一部分網站，
                // 甚至是空的。保留上一輪完整的排名與關鍵字，這一輪的擴充不算數（2026-12-14 修正）
                checkCancelled();
                progress.accept("時間上限內來不及重新排名，保留上一輪的結果");
                keywords = previousKeywords;
                expanded.removeAll(newTerms);
                rounds.remove(rounds.size() - 1);
                break;
            }
            results = reranked;
        }
        lastRounds = List.copyOf(rounds);
        checkCancelled();

        // 5. 最終結果、段落與圖片
        results = SiteResults.sortScorableFirst(SiteResults.dropRedirectDuplicates(results));
        Map<String, List<Passage>> passages = new LinkedHashMap<>();
        Set<String> shown = new HashSet<>(); // 跨網站去重：前面網站已顯示的段落，後面不再重複
        int rank = 0;
        for (SiteResult site : results) {
            if (!hasScore(site) || rank >= PASSAGE_SITES) {
                break;
            }
            List<Passage> top = passageRanker.topPassages(site, keywords, PassageRanker.DEFAULT_TOP, shown);
            if (rank < IMAGE_SITES && !franchiseMode && !timeIsUp()) { // 圖片來自 OOO 的 Fandom
                List<Passage> withImages = new ArrayList<>();
                for (Passage passage : top) {
                    withImages.add(imageFinder.addImage(passage, keywords));
                }
                top = withImages;
            }
            passages.put(site.getRootUrl(), top);
            rank++;
        }
        progress.accept("完成：" + results.size() + " 個網站，擴充詞 " + names(expanded));
        List<String> notes = new ArrayList<>(bridgeNotes);
        if (questionNote != null) {
            notes.add(questionNote);
        }
        notes.addAll(notes(analysis, translations));
        SearchResponse response = new SearchResponse(original, keywords, results, expanded, passages)
                .withDetails(notes, analysis.suggestions(), highlightTerms(queryKeyword), timeUp);
        if (franchiseMode) {
            response.allowOtherSeries(); // 本來就是在找其他假面騎士作品的內容
        }
        // 段落全部來自商品或影音頁（「書包沉重的學生」）：等於沒找到，改走聯想
        List<Passage> best = response.getBestPassages(RELATED_PASSAGES);
        boolean onlyCommerce = !best.isEmpty() && best.stream().allMatch(com.group16.ooosearch.model.SourceQuality::isCommerce);
        if (best.isEmpty() || (onlyCommerce && !inFallback)) {
            checkCancelled(); // 接下來的聯想與備援搜尋都要再連網，取消了就不做
            if (onlyCommerce && !inFallback) {
                response.withoutBestAnswers();
            }
            response.withFailure(analysis.suggestions().isEmpty() ? "NO_RESULTS" : "TYPO");
            List<SearchResponse.RelatedGroup> related = analysis.suggestions().isEmpty() && !timeUp && !inFallback
                    ? relatedAnswers(query, results, keywords, topic) : List.of();
            if (!related.isEmpty()) {
                // 搜不到這個詞，但找到大家會聯想到的詞在 OOO 裡的內容：算是有回答，不放必殺技
                List<String> split = new ArrayList<>();
                List<String> associated = new ArrayList<>();
                for (SearchResponse.RelatedGroup g : related) {
                    (g.reason().startsWith("拆開") ? split : associated).add("「" + g.term() + "」");
                }
                List<String> ways = new ArrayList<>();
                if (!split.isEmpty()) {
                    ways.add("拆開來找 " + String.join("、", split));
                }
                if (!associated.isEmpty()) {
                    ways.add("改找大家會聯想到的詞 " + String.join("、", associated));
                }
                response.withRelated("「" + original + "」在 OOO 的資料裡搜不到，所以" + String.join("，並", ways)
                        + "。以下是 OOO 裡和這些詞有關的內容。", related);
                response.withFailure(null);
            } else if (analysis.suggestions().isEmpty() && !timeUp && !inFallback) {
                // 聯想詞也接不上 OOO：改找和假面騎士（整個系列）有關的網站；仍算 OOO 裡找不到（播爆炸影片）
                progress.accept("OOO 裡找不到，改找和假面騎士有關的網站…");
                SearchResponse franchise = franchiseSearch(query);
                if (!franchise.getBestPassages(RELATED_PASSAGES).isEmpty()) {
                    response.withFranchise("找不到和假面騎士OOO相關的網站，但「" + original + "」和假面騎士有關的網站如下。",
                            franchise);
                } else if (!DESIRE.equals(query)) {
                    // 最後一招：連假面騎士都接不上時，想要任何東西都是「慾望」，而慾望正是 OOO 的主題
                    List<Passage> desire = desireAnswers();
                    if (!desire.isEmpty()) {
                        response.withBridge("你搜的「" + original + "」和 OOO 沒有直接關係。不過，想要「" + original
                                + "」也是一種慾望，而慾望正是 OOO 的主題：貪婪與 Yummy 都是從人的慾望誕生的。", desire);
                    }
                }
            }
        }
        return response;
    }

    /** 保底回答用的查詢。 */
    static final String DESIRE = "慾望";
    /** 假面騎士備援搜尋的主題與計分關鍵字；權重不低於 PassageRanker.ORIGINAL_MIN_WEIGHT，提到它的段落才算數。 */
    static final Keyword FRANCHISE_TOPIC = new Keyword(QueryScope.FRANCHISE, 3.0,
            List.of("假面骑士", "仮面ライダー", "Kamen Rider", "幪面超人", "蒙面超人"));
    /** 假面騎士備援搜尋的時間上限。 */
    static final Duration FRANCHISE_BUDGET = Duration.ofSeconds(30);

    /** 「慾望」的最相關段落，第一次需要時搜尋一次並記住（data/cache 有網頁時約 30 秒）。 */
    /** 聯想詞最多顯示幾組。 */
    static final int RELATED_GROUPS = 3;
    /** 每組聯想詞最多幾段。 */
    static final int RELATED_PASSAGES = 3;
    /**
     * 已爬到的網頁沒有聯想詞時，最多拿幾個聯想詞重新搜尋（每次約 30～80 秒）。
     * 2026-12-14 由 2 改為 1：重搜不受使用者選的時間上限限制，多人同時使用時一個查詢會佔住工作執行緒太久。
     */
    static final int NESTED_SEARCHES = 1;
    /** 整次搜尋超過這個時間就不再重搜聯想詞（2026-12-14 由 90 秒改為 60 秒，理由同上）。 */
    static final long NESTED_DEADLINE_MILLIS = 60_000;
    /** 這次（最外層）搜尋開始的時間。 */
    private long searchStart = 0;

    /**
     * 搜不到時的聯想（2026-12-10）：用 {@link RelatedTerms} 找出大家會聯想到的詞（Taylor Swift → 歌手、美國），
     * 先在這次已經爬到的 OOO 網頁裡找同時提到聯想詞與 OOO 的段落（不必再連網）；都沒有時，
     * 拿最重要的聯想詞完整搜尋一次。
     */
    private List<SearchResponse.RelatedGroup> relatedAnswers(String query, List<SiteResult> results, KeywordList keywords,
                                                             Keyword topic) throws IOException {
        // 1. 拆字：整個詞搜不到時，把它拆開各自找（便利商店 → 便利、商店；桌子 → 桌）
        List<RelatedTerms.Term> splitTerms = new ArrayList<>();
        for (String part : RelatedTerms.parts(query)) {
            List<String> forms = QueryScope.analyze(part, List.of(), synonymsFile, baseKeywords).combined().getForms();
            splitTerms.add(new RelatedTerms.Term(part, forms, "拆開「" + query + "」裡的「" + part + "」"));
        }
        // 2. 聯想詞（Wikidata）
        List<RelatedTerms.Term> terms = new ArrayList<>(relatedTerms == null ? List.of() : relatedTerms.lookup(query));
        if (terms.isEmpty() && splitTerms.isEmpty()) {
            return List.of();
        }
        // 聯想詞也查類別橋接表：雞肉 → 聯想到「食物」→ 表中「食物」對到多國料理店（劇中的對應比聯想詞本身更準）
        for (int i = terms.size() - 1; i >= 0; i--) {
            RelatedTerms.Term term = terms.get(i);
            for (String form : term.forms()) {
                java.util.Optional<QueryBridge.Result> category = QueryBridge.category(form);
                if (category.isPresent()) {
                    String target = category.get().query();
                    List<String> forms = new ArrayList<>(QueryScope.analyze(target, List.of(), synonymsFile, baseKeywords)
                            .combined().getForms());
                    terms.add(0, new RelatedTerms.Term(target, forms,
                            term.reason() + "；" + QueryBridge.categoryReason(form)));
                    break;
                }
            }
        }
        List<String> labels = new ArrayList<>();
        terms.forEach(t -> labels.add(t.label()));
        List<String> partLabels = new ArrayList<>();
        splitTerms.forEach(t -> partLabels.add(t.label()));
        progress.accept("搜不到「" + query + "」，拆開來找 " + partLabels + "，以及聯想詞 " + labels);
        // 順序：2 個字以上的拆字結果 → 聯想詞 → 單字。實測單字約一半是雜訊（「資」→ 資格、「包」→ 包括），
        // 所以單字最多一組，而且只在其他方法（含重搜）都沒有結果時才顯示
        List<RelatedTerms.Term> associations = terms;
        terms = new ArrayList<>();
        splitTerms.stream().filter(t -> !isSingleChar(t.label())).forEach(terms::add);
        terms.addAll(associations);
        // 單字依原本的順序試（實測「從最後一個字開始」反而更常命中雜訊：書包的「包」→ 包圍、資管的「管」→ 儘管）
        splitTerms.stream().filter(t -> isSingleChar(t.label())).forEach(terms::add);

        List<SearchResponse.RelatedGroup> groups = new ArrayList<>();
        SearchResponse.RelatedGroup bestSingle = null;
        Set<String> shown = new HashSet<>();
        for (RelatedTerms.Term term : terms) {
            List<String> aliases = new ArrayList<>(term.forms());
            aliases.remove(term.label());
            Keyword keyword = new Keyword(term.label(), 1.0, aliases);
            PassageRanker ranker = new PassageRanker(keyword, List.of(keyword), List.of(), topic);
            List<Passage> found = new ArrayList<>();
            for (SiteResult site : SiteResults.dropRedirectDuplicates(results)) {
                if (SiteResults.isScorable(site)) {
                    found.addAll(ranker.topPassages(site, keywords, RELATED_PASSAGES, shown));
                }
            }
            found.sort(java.util.Comparator.comparingDouble(com.group16.ooosearch.model.SourceQuality::weighted).reversed());
            if (isSingleChar(term.label())) {
                // 單字最多一組，取第一個「有意義」的命中
                found.removeIf(p -> !meaningfulSingleCharHit(p.text(), term.label()));
                if (!found.isEmpty() && bestSingle == null) {
                    bestSingle = new SearchResponse.RelatedGroup(term.label(), term.reason(), term.forms(),
                            List.copyOf(found.subList(0, Math.min(RELATED_PASSAGES, found.size()))));
                }
                continue;
            }
            if (!found.isEmpty()) {
                groups.add(new SearchResponse.RelatedGroup(term.label(), term.reason(), term.forms(),
                        List.copyOf(found.subList(0, Math.min(RELATED_PASSAGES, found.size())))));
                if (groups.size() >= RELATED_GROUPS) {
                    break;
                }
            }
        }
        if (groups.isEmpty()) {
            // 已爬到的網頁都沒有：拿聯想詞重新搜尋。名稱短的通常比較通用、大眾也比較常想到
            // （「歌手」比「創作歌手」、「美國」比「鄉村音樂」更可能出現在 OOO 的網頁），最多試 NESTED_SEARCHES 個
            // 單字不拿去重搜（太容易比對到無關的地方），只用 2 個字以上的拆字結果與聯想詞
            List<RelatedTerms.Term> byGenerality = new ArrayList<>(terms);
            byGenerality.removeIf(t -> t.label().codePointCount(0, t.label().length()) < 2);
            byGenerality.sort(java.util.Comparator.comparingInt(t -> t.label().codePointCount(0, t.label().length())));
            for (RelatedTerms.Term term : byGenerality.subList(0, Math.min(NESTED_SEARCHES, byGenerality.size()))) {
                if (System.currentTimeMillis() - searchStart > NESTED_DEADLINE_MILLIS) {
                    progress.accept("已經搜尋超過 " + NESTED_DEADLINE_MILLIS / 1000 + " 秒，不再重搜聯想詞");
                    break;
                }
                progress.accept("已爬到的網頁沒有聯想詞，改搜尋「" + term.label() + "」…");
                List<Passage> best = new ArrayList<>(
                        nestedSearch(term.label(), term.forms()).getBestPassages(RELATED_PASSAGES));
                best.removeIf(p -> !containsAny(p.text(), term.forms())); // 段落一定要真的提到聯想詞
                if (!best.isEmpty()) {
                    groups.add(new SearchResponse.RelatedGroup(term.label(), term.reason(), term.forms(), best));
                    break;
                }
            }
        }
        // 單字拆字只在真的完全查不到時才用（其他方法都沒有結果；組員決定，2026-12-10）
        if (groups.isEmpty() && bestSingle != null) {
            progress.accept("其他方法都找不到，改用拆成單字的結果「" + bestSingle.term() + "」");
            groups.add(bestSingle);
        }
        return groups;
    }

    /** 背景詞頻（其他假面騎士作品條目）：判斷單字命中的那個詞是不是隨處可見的常用詞。 */
    private static final com.group16.ooosearch.semantic.BackgroundTerms BACKGROUND =
            new com.group16.ooosearch.semantic.BackgroundTerms(com.group16.ooosearch.semantic.BackgroundTerms.DEFAULT_FILE);
    private static final com.huaban.analysis.jieba.JiebaSegmenter JIEBA = new com.huaban.analysis.jieba.JiebaSegmenter();
    /** 命中的詞在背景出現至少這麼多次，就是常用詞（實測：資料 105、包括 40、資格 15、凍結 15；管理者 4、政治家 2、說明書 0）。 */
    static final int COMMON_WORD_COUNT = 10;

    /**
     * 單字的命中是否有意義：用 jieba 找出包含這個字的詞，那個詞至少 2 個字、而且在背景中不常見才算
     * （「書」在「說明書」裡算；「包」在「包括」、「資」在「資料」裡不算）。
     * 限制：jieba 有時把人名切成兩個字的詞（配音員「喬資淯」→「喬資」），這種情況分不出來。
     */
    static boolean meaningfulSingleCharHit(String text, String ch) {
        for (String token : JIEBA.sentenceProcess(text)) {
            if (token.contains(ch) && token.codePointCount(0, token.length()) >= 2
                    && BACKGROUND.count(token) < COMMON_WORD_COUNT) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSingleChar(String s) {
        return s.codePointCount(0, s.length()) == 1;
    }

    private static boolean containsAny(String text, List<String> forms) {
        String t = text.toLowerCase(java.util.Locale.ROOT);
        return forms.stream().anyMatch(f -> t.contains(f.toLowerCase(java.util.Locale.ROOT)));
    }

    /** 搜尋保底或聯想用的查詢：不再觸發聯想與保底（避免無限遞迴），也不受這次查詢剩餘時間影響。 */
    private SearchResponse nestedSearch(String query) throws IOException {
        return nestedSearch(query, List.of());
    }

    /** 同上，aliases 是查詢詞的其他寫法（聯想詞在 Wikidata 的中英文名稱與別名）。 */
    private SearchResponse nestedSearch(String query, List<String> aliases) throws IOException {
        extraAliases = List.copyOf(aliases);
        boolean wasInFallback = inFallback;
        Duration budget = timeBudget;
        long outerDeadline = deadline;
        boolean outerTimeUp = timeUp;
        inFallback = true;
        timeBudget = null;
        try {
            return run(query);
        } finally {
            inFallback = wasInFallback;
            timeBudget = budget;
            // run() 會重設時間上限；還原外層搜尋的，外層後續步驟仍受原本的時間上限約束
            deadline = outerDeadline;
            timeUp = outerTimeUp;
        }
    }

    /**
     * 假面騎士備援搜尋：同一個查詢改加「假面騎士」去搜尋，網頁只要提到假面騎士（任何作品）就算相關。
     * 不擴充、不找圖片，時間上限 FRANCHISE_BUDGET；結束後還原外層搜尋的狀態。
     */
    private SearchResponse franchiseSearch(String query) throws IOException {
        boolean wasInFallback = inFallback;
        boolean wasFranchise = franchiseMode;
        Duration budget = timeBudget;
        long outerDeadline = deadline;
        boolean outerTimeUp = timeUp;
        inFallback = true;
        franchiseMode = true;
        timeBudget = FRANCHISE_BUDGET;
        try {
            return run(query);
        } finally {
            inFallback = wasInFallback;
            franchiseMode = wasFranchise;
            timeBudget = budget;
            deadline = outerDeadline;
            timeUp = outerTimeUp;
        }
    }

    private List<Passage> desireAnswers() throws IOException {
        if (desireAnswers == null) {
            progress.accept("準備保底回答：搜尋「" + DESIRE + "」…");
            // 挑「慾望」出現最多次的段落（同次數再看分數），而不是 OOO 關鍵字最密的段落
            List<Passage> all = new ArrayList<>();
            nestedSearch(DESIRE).getAllPassages().values().forEach(all::addAll);
            all.sort(java.util.Comparator.comparingInt(Passage::queryCount).reversed()
                    .thenComparing(java.util.Comparator.comparingDouble(Passage::score).reversed()));
            desireAnswers = List.copyOf(all.subList(0, Math.min(3, all.size())));
        }
        return desireAnswers;
    }

    /** 超過時間上限了嗎（第一次超過時記錄下來，回應會標成不完整）。多個爬蟲執行緒會同時呼叫。 */
    private synchronized boolean timeIsUp() {
        if (cancelled.getAsBoolean()) {
            return true; // 使用者取消：爬蟲和時間到一樣停下，搜尋在下一個 checkCancelled() 結束
        }
        if (!timeUp && System.currentTimeMillis() > deadline) {
            timeUp = true;
            progress.accept("已達時間上限，改用目前抓到的網頁排名");
        }
        return timeUp;
    }

    /** 使用者取消了就丟出 CancellationException（放在搜尋的各個步驟之間）。 */
    private void checkCancelled() {
        if (cancelled.getAsBoolean()) {
            throw new java.util.concurrent.CancellationException("使用者取消了搜尋");
        }
    }

    /** 查詢怎麼被理解的說明（只說明使用者可能意外的部分：多詞、部分比對、錯字、翻譯、時間上限）。 */
    private List<String> notes(QueryScope.Analysis analysis, List<String> translations) {
        List<String> notes = new ArrayList<>();
        if (analysis.terms().size() > 1) {
            List<String> words = new ArrayList<>();
            analysis.terms().forEach(t -> words.add("「" + t.getName() + "」"));
            notes.add("多詞查詢：同時提到 " + String.join("", words) + " 的網頁與段落排在前面");
        }
        for (QueryScope.TermMatch match : analysis.matches()) {
            String names = String.join("、", match.matchedNames());
            switch (match.kind()) {
                case PARTIAL -> notes.add("「" + match.term() + "」視為「" + names + "」的一部分，一併搜尋它的其他寫法");
                case CORRECTED -> notes.add("「" + match.term() + "」可能是「" + names + "」的錯字，已一併搜尋");
                default -> { }
            }
        }
        if (!translations.isEmpty()) {
            notes.add("「" + analysis.combined().getName() + "」翻譯為「" + String.join("、", translations) + "」後搜尋");
        }
        if (timeUp) {
            notes.add("搜尋超過 " + timeBudget.toSeconds() + " 秒的時間上限，先顯示目前抓到的網頁（結果可能不完整）");
        }
        return notes;
    }

    /** 網頁上要螢光標示的寫法：查詢詞的所有寫法（不含只有 1 個英數字的寫法，避免整頁都被標示）。 */
    private static List<String> highlightTerms(Keyword query) {
        List<String> terms = new ArrayList<>();
        for (String form : query.getForms()) {
            String f = form.strip();
            if (!f.isEmpty() && !(f.length() == 1 && Character.isLetterOrDigit(f.charAt(0)) && f.charAt(0) < 128)) {
                terms.add(f);
            }
        }
        return terms;
    }

    /**
     * 把查詢中「中英文以外的詞」逐一翻成中文（以空白分詞；中文、英文、已知寫法的詞原樣保留）。
     * 每個詞取翻譯結果中第一個含漢字的寫法（台灣繁中優先，見 WikidataTranslator.TARGET_LANGUAGES）。
     * 有任何一個「中英文以外文字」的詞翻不出來（或沒有網路）就回傳 null，交給呼叫端回覆不支援。
     *
     * <p>language 是使用者選的輸入語言（null 為自動判斷）。選了 ja、ko、fr 等語言時，不是中文、也不是已知寫法的詞
     * 都用那個語言翻譯（選 ja 時漢字詞也翻，例如日文的「猫」）；這類拉丁字母或漢字的詞翻不出來時保留原文。
     */
    private String translateForeignTerms(String text, String language) throws IOException {
        java.util.Set<String> known = new HashSet<>();
        QueryScope.knownForms(synonymsFile, baseKeywords).forEach(f -> known.add(f.toLowerCase(java.util.Locale.ROOT)));
        List<String> out = new ArrayList<>();
        for (String term : text.strip().split("\\s+")) {
            QueryScope.Language script = term.isEmpty() ? QueryScope.Language.NO_LETTERS
                    : QueryScope.language(term, synonymsFile, baseKeywords);
            boolean other = script == QueryScope.Language.OTHER;
            boolean hasHan = term.codePoints().anyMatch(
                    cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
            boolean translate = other || (language != null && !language.equals("en")
                    && script == QueryScope.Language.SUPPORTED
                    && !known.contains(term.toLowerCase(java.util.Locale.ROOT))
                    && (!hasHan || language.equals("ja")));
            if (!translate) {
                out.add(term);
                continue;
            }
            checkCancelled();
            List<String> translations;
            try {
                translations = language == null ? translator.translate(term) : translator.translate(term, language);
            } catch (IOException | RuntimeException e) {
                progress.accept("翻譯失敗：" + e.getMessage());
                if (other) {
                    return null;
                }
                out.add(term);
                continue;
            }
            // 優先選關鍵字表、同義詞表裡有的寫法（例如「貓」），其次是第一個含漢字的寫法
            String chosen = translations.stream().filter(t -> known.contains(t.toLowerCase(java.util.Locale.ROOT)))
                    .findFirst()
                    .or(() -> translations.stream().filter(t -> t.codePoints().anyMatch(
                            cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN)).findFirst())
                    .orElse(translations.isEmpty() ? null : translations.get(0));
            if (chosen == null) {
                if (other) {
                    return null;
                }
                out.add(term); // 選了語言但翻不出來的拉丁字母、漢字詞：照原文搜尋
                continue;
            }
            out.add(chosen);
        }
        return QueryScope.clean(String.join(" ", out));
    }

    /**
     * 關鍵字表與同義詞表都查不到查詢詞時（沒有其他寫法），才用 translator 翻譯。
     * 翻譯失敗（例如沒有網路）不中斷搜尋，只用原查詢。
     */
    private List<String> translate(String query) throws IOException {
        if (!QueryScope.queryKeyword(query, synonymsFile, baseKeywords).getAliases().isEmpty()) {
            return List.of();
        }
        try {
            // 選了英文：外語翻譯只查英文。其他語言在第 0c 步已經逐詞翻過，這裡沿用自動判斷
            List<String> translations = "en".equals(language()) ? translator.translate(query, "en")
                    : translator.translate(query);
            if (!translations.isEmpty()) {
                progress.accept("翻譯：" + query + " → " + translations);
            }
            return translations;
        } catch (IOException | RuntimeException e) {
            progress.accept("翻譯失敗，改用原查詢：" + e.getMessage());
            return List.of();
        }
    }

    private List<SiteResult> rank(Set<String> urls, KeywordList keywords, Keyword queryKeyword, List<Keyword> terms,
                                  List<Keyword> exclusions) {
        progress.accept("爬取與計分 " + urls.size() + " 個網站…");
        // 同時爬好幾個網站；每個網站用新的爬蟲與計分器，執行緒之間只共用 PageFetcher（多執行緒安全）
        return new RealSiteRanker(() -> new SiteCrawler(MAX_DEPTH, MAX_PAGES_PER_TREE, MAX_CHILDREN_PER_NODE, fetcher,
                        new QueryAwarePageScorer(queryKeyword, terms, exclusions)).stopWhen(this::timeIsUp),
                RealSiteRanker.DEFAULT_THREADS)
                .rank(new ArrayList<>(urls), keywords);
    }

    /** 前幾名網站的相關段落，各包成一個小網頁交給 Stage 4（擴充器的介面吃 WebPage）。 */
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

    /** 所有爬到的網頁（同一網址只算一次），當作 Stage 4 計算 DF 的背景語料。 */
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

    /** 0 分的網站（例如只講貓、沒提到 OOO）沒有值得說明的段落。 */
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
