# Class Diagram

依照 2026-12-14 的程式碼繪製。GitHub 會直接把下面的 Mermaid 畫成圖。只列出一次搜尋會用到的主要類別。命令列工具（`cli/`）、Stage 6 的 `llm/`、各種查詢前處理（`InputGuard`、`QueryScope`、`TaxonBridge`…）沒有畫進來。

搜尋的流程（先後順序）見 [search-flow.html](search-flow.html)。

## 1. Package 之間的依賴

箭頭的意思是「會用到」。`model/` 不依賴任何 package；只有 `web/` 用到 Spring。

```mermaid
flowchart TD
    web["web<br/>Spring Boot 網站"] --> engine
    llm["llm<br/>Stage 6 Prompt"] --> engine
    engine["engine<br/>RealSearchEngine"] --> search & tree & semantic & snippet
    search["search<br/>Stage 3 找候選網址"] --> fetch
    tree["tree<br/>Stage 2 網站樹排名"] --> scoring & fetch
    semantic["semantic<br/>Stage 4 關鍵字擴充"] --> fetch
    snippet["snippet<br/>段落摘要與圖片"] --> tree & scoring & fetch
    scoring["scoring<br/>Stage 1 單頁計分"] --> fetch
    fetch["fetch<br/>抓網頁、快取、抽正文"] --> model
    scoring & tree & search & semantic & snippet & engine --> model["model<br/>共用資料類別"]
```

## 2. 主要類別

`<|..` 是實作介面，`*--` 是擁有（建立後一直持有），`o--` 是包含多個，`-->` 是使用，`..>` 是產生或回傳。

```mermaid
classDiagram
    direction TB

    %% ===== web =====
    class SearchController {
        -SearchService searchService
        +search(q) ResponseEntity
        +health() Map
    }
    class SearchService {
        -SearchEngine searchEngine
        -Map responseCache  LRU 快取
        -ThreadPoolExecutor worker  單一工作執行緒排隊
        +search(rawQuery) SearchResponseDto
    }
    SearchController --> SearchService
    SearchService --> SearchEngine

    %% ===== engine =====
    class SearchEngine {
        <<interface>>
        +search(query) SearchResponse
    }
    class RealSearchEngine {
        -PageFetcher fetcher
        -CandidateFinder finder
        -KeywordList baseKeywords
        -SemanticKeywordExpander expander
        -ImageFinder imageFinder
        -QueryTranslator translator
        +search(query) SearchResponse
    }
    class FakeSearchEngine
    class SearchResponse {
        -String query
        -KeywordList keywords
        -List~SiteResult~ results
        -List~Keyword~ expandedKeywords
        -Map~String, List~Passage~~ passages
        +getResults() List~SiteResult~
        +getPassages(rootUrl) List~Passage~
    }
    SearchEngine <|.. RealSearchEngine
    SearchEngine <|.. FakeSearchEngine
    SearchEngine ..> SearchResponse
    SearchResponse o-- SiteResult
    SearchResponse o-- Passage

    RealSearchEngine *-- CandidateFinder
    RealSearchEngine *-- SemanticKeywordExpander
    RealSearchEngine *-- ImageFinder
    RealSearchEngine *-- QueryTranslator
    RealSearchEngine *-- PageFetcher
    RealSearchEngine ..> RealSiteRanker : 每輪建立
    RealSearchEngine ..> PassageRanker : 每次查詢建立

    %% ===== search（Stage 3）=====
    class CandidateFinder {
        -SearchProvider google
        -SearchAggregator scopedAggregator
        +find(query, scopedQueries) List~String~
    }
    class SearchAggregator {
        -List~SearchProvider~ providers
        +search(query, limit) List~String~  LinkedHashSet 去重
    }
    class SearchProvider {
        <<interface>>
        +search(query, limit) List~String~
    }
    class CachedGoogleProvider
    class DuckDuckGoProvider
    class MediaWikiProvider
    class QueryTranslator {
        <<interface>>
    }
    class WikidataTranslator
    CandidateFinder --> SearchAggregator
    SearchAggregator o-- SearchProvider
    SearchProvider <|.. CachedGoogleProvider
    SearchProvider <|.. DuckDuckGoProvider
    SearchProvider <|.. MediaWikiProvider
    QueryTranslator <|.. WikidataTranslator

    %% ===== tree（Stage 2）=====
    class SiteRanker {
        <<interface>>
        +rank(rootUrls, keywords) List~SiteResult~
    }
    class RealSiteRanker
    class SiteCrawler {
        -PageScorer scorer
        -PageFetcher pageFetcher
        +crawl(rootUrl, keywords) WebTree  BFS + HashSet
    }
    class SiteResult {
        -String rootUrl
        -WebTree tree
        +getTotalScore() double
    }
    class WebTree {
        -WebNode root
        +calculateTotalScores(decay) double  後序走訪
        +printTree()
    }
    class WebNode {
        -WebPage webPage
        -List~WebNode~ children
        -WebNode parent
        -PageResult pageResult
        +getDepth() int
        +getNodeScore() double
    }
    SiteRanker <|.. RealSiteRanker
    RealSiteRanker --> SiteCrawler
    SiteCrawler ..> WebTree
    RealSiteRanker ..> SiteResult
    SiteResult *-- WebTree
    WebTree *-- WebNode : root
    WebNode o-- WebNode : children
    WebNode --> WebPage
    WebNode --> PageResult
    SiteCrawler --> PageScorer
    SiteCrawler --> PageFetcher

    %% ===== scoring（Stage 1）=====
    class PageScorer {
        <<interface>>
        +score(page, keywords) PageResult
    }
    class KeywordPageScorer {
        +score(page, keywords) PageResult  Σ 權重×正文次數÷N ＋ 10×權重×標題次數
    }
    class QueryAwarePageScorer {
        -QueryCounter queryCounter
        -KeywordPageScorer base
    }
    class WordCounter {
        -SynonymTable synonyms
        -List~BoyerMoore~ matchers
        +count(text) Map~String, Integer~
    }
    class SynonymTable
    class BoyerMoore
    class QueryCounter
    PageScorer <|.. KeywordPageScorer
    PageScorer <|.. QueryAwarePageScorer
    QueryAwarePageScorer --> KeywordPageScorer
    QueryAwarePageScorer --> QueryCounter
    KeywordPageScorer --> WordCounter
    KeywordPageScorer --> TextExtractor
    WordCounter --> SynonymTable
    WordCounter --> BoyerMoore

    %% ===== semantic（Stage 4）=====
    class KeywordExpander {
        <<interface>>
        +expand(pages, original) KeywordList
    }
    class SemanticKeywordExpander {
        -TfIdfAnalyzer analyzer
        +expand(pages, original) KeywordList
    }
    class TfIdfAnalyzer {
        -Tokenizer tokenizer
        -BackgroundTerms backgroundTerms
        +extractTopK(pages, known, k) List  共現 Graph + PriorityQueue
    }
    class Tokenizer
    class BackgroundTerms
    KeywordExpander <|.. SemanticKeywordExpander
    SemanticKeywordExpander --> TfIdfAnalyzer
    TfIdfAnalyzer --> Tokenizer
    TfIdfAnalyzer --> BackgroundTerms
    TfIdfAnalyzer --> TextExtractor

    %% ===== snippet（段落摘要）=====
    class PassageRanker {
        -PassageExtractor extractor
        -QueryCounter queryCounter
        +topPassages(site, keywords, top) List~Passage~  PriorityQueue
    }
    class PassageExtractor {
        +extract(page) List  Stack 記錄章節路徑
    }
    class ImageFinder {
        -PageFetcher fetcher
        +addImage(passage, keywords) Passage
    }
    PassageRanker --> PassageExtractor
    PassageRanker --> QueryCounter
    PassageRanker --> WordCounter
    PassageRanker ..> Passage
    ImageFinder --> PageFetcher

    %% ===== fetch =====
    class PageFetcher {
        -PageCache cache
        +fetch(url) WebPage
    }
    class PageCache {
        -Path directory
        -Map~String, String~ memory
        +get(url) Optional~String~
        +put(url, html)
    }
    class TextExtractor {
        +extract(html) String  Stack 跳過 script/style/nav
    }
    PageFetcher --> PageCache
    PageFetcher ..> WebPage

    %% ===== model =====
    class Keyword {
        -String name
        -double weight
        -List~String~ aliases
    }
    class KeywordList {
        -List~Keyword~ keywords
        +fromFile(path)$ KeywordList
    }
    class WebPage {
        -String url
        -String title
        -String html
    }
    class PageResult {
        -WebPage page
        -double score
        -Map~String, Integer~ keywordCounts
    }
    class Passage {
        <<record>>
        text
        headingPath
        anchorUrl
        score
        tags
        imageUrl
    }
    KeywordList o-- Keyword
    PageResult --> WebPage
```

## 3. 用到的資料結構

| 資料結構 | 類別 | 用途 |
|---|---|---|
| Tree（後序走訪） | `WebTree`、`WebNode` | 網站樹，子頁分數乘上 `0.5^深度` 後加總到根節點 |
| Queue（BFS） | `SiteCrawler` | 從根網址一層一層建樹 |
| Stack | `TextExtractor`、`PassageExtractor` | 跳過 `<script>` 等標籤；記錄目前所在的章節標題路徑 |
| HashMap | `PageCache`、`SynonymTable`、`WordCounter` | 網址對應快取；各種寫法對應到關鍵字；計數 |
| HashSet、LinkedHashSet | `SiteCrawler`、`SearchAggregator` | 記錄已造訪網址；合併各搜尋來源並保留順序 |
| PriorityQueue | `TfIdfAnalyzer`、`PassageRanker` | 取前 K 個擴充詞、前 3 段段落 |
| Graph（鄰接表） | `TfIdfAnalyzer` | 詞的共現關係 |
| Boyer-Moore 字串比對 | `BoyerMoore`、`WordCounter` | 在正文中找每個關鍵字寫法 |
