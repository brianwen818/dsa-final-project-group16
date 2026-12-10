package com.group16.ooosearch.engine;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.KeywordList;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.tree.SiteResult;

/**
 * 一次搜尋的完整結果：使用的關鍵字、網站排名（含樹）、系統自動擴充的關鍵字，
 * 以及每個網站「為什麼相關」的段落摘要（2026-11-05 新增）。
 */
public class SearchResponse {
    private final String query;
    private final KeywordList keywords;
    private final List<SiteResult> results;
    private final List<Keyword> expandedKeywords;
    private final Map<String, List<Passage>> passages;
    private List<String> notes = List.of();
    private List<String> suggestions = List.of();
    private List<String> highlightTerms = List.of();
    private boolean partial = false;
    private String failure = null;
    private boolean hideBest = false;
    private boolean allowOtherSeries = false;

    /** 「最相關的回答」可以是只講其他假面騎士作品的段落（假面騎士備援搜尋用）。 */
    public SearchResponse allowOtherSeries() {
        this.allowOtherSeries = true;
        return this;
    }

    /** 不顯示「最相關的回答」（段落全部來自商品或影音頁時）。 */
    public SearchResponse withoutBestAnswers() {
        this.hideBest = true;
        return this;
    }

    public SearchResponse(String query, KeywordList keywords, List<SiteResult> results, List<Keyword> expandedKeywords) {
        this(query, keywords, results, expandedKeywords, Map.of());
    }

    /** passages 的 key 是網站的根網址（{@link SiteResult#getRootUrl()}）。 */
    public SearchResponse(String query, KeywordList keywords, List<SiteResult> results, List<Keyword> expandedKeywords,
                          Map<String, List<Passage>> passages) {
        this.query = query;
        this.keywords = keywords;
        this.results = Collections.unmodifiableList(results);
        this.expandedKeywords = Collections.unmodifiableList(expandedKeywords);
        this.passages = Collections.unmodifiableMap(new LinkedHashMap<>(passages));
    }

    public String getQuery() {
        return query;
    }

    /** 計分用的關鍵字（OOO 關鍵字 + 擴充詞）。 */
    public KeywordList getKeywords() {
        return keywords;
    }

    /** 依總分由高到低排序的網站；無法評分的網站排在最後。 */
    public List<SiteResult> getResults() {
        return results;
    }

    /** Stage 4 自動擴充出的關鍵字（不含原關鍵字）。 */
    public List<Keyword> getExpandedKeywords() {
        return expandedKeywords;
    }

    /** 某個網站的相關段落（最多 3 段，由高到低）；沒有時回傳空清單。 */
    public List<Passage> getPassages(String rootUrl) {
        return passages.getOrDefault(rootUrl, List.of());
    }

    /** 所有網站的相關段落：根網址 → 段落。 */
    public Map<String, List<Passage>> getAllPassages() {
        return passages;
    }

    /**
     * 給使用者看的補充資訊（2026-12-10 新增），由搜尋引擎在建立回應後設定。
     *
     * @param notes          查詢怎麼被理解的說明，例如「「塔托巴」視為「TaToBa COMBO」的一部分」
     * @param suggestions    「你是不是要找」的建議查詢
     * @param highlightTerms 網頁上要螢光標示的寫法（查詢詞的所有寫法）
     * @param partial        是否因為超過時間上限而提早結束（結果可能不完整）
     */
    public SearchResponse withDetails(List<String> notes, List<String> suggestions, List<String> highlightTerms,
                                      boolean partial) {
        this.notes = List.copyOf(notes);
        this.suggestions = List.copyOf(suggestions);
        this.highlightTerms = List.copyOf(highlightTerms);
        this.partial = partial;
        return this;
    }

    public List<String> getNotes() {
        return notes;
    }

    public List<String> getSuggestions() {
        return suggestions;
    }

    public List<String> getHighlightTerms() {
        return highlightTerms;
    }

    public boolean isPartial() {
        return partial;
    }

    /**
     * 回答不出來的原因（網站會依原因放出不同的必殺技動畫）；有正常結果時為 null。
     * UNSUPPORTED_LANGUAGE：中英文以外的語言；NO_LETTERS：只有符號、emoji 或數字；
     * TYPO：找不到結果但有「你是不是要找」；NO_RESULTS：找不到同時和查詢與 OOO 相關的段落
     * （可能附上假面騎士備援搜尋的結果，見 {@link #getFranchise()}）；EMPTY：查詢是空的。
     */
    public String getFailure() {
        return failure;
    }

    public SearchResponse withFailure(String failure) {
        this.failure = failure;
        return this;
    }

    /** 所有網站中分數最高的 n 個段落（網頁上「最相關的回答」），由高到低。 */
    public List<Passage> getBestPassages(int n) {
        if (hideBest) {
            return List.of();
        }
        List<Passage> all = new java.util.ArrayList<>();
        passages.values().forEach(all::addAll);
        if (!allowOtherSeries) {
            all.removeIf(p -> com.group16.ooosearch.model.SourceQuality.aboutOtherSeriesOnly(p.text()));
        }
        // 百科類來源優先，商品與影音頁降權（見 SourceQuality）
        all.sort(java.util.Comparator.comparingDouble(com.group16.ooosearch.model.SourceQuality::weighted).reversed());
        return all.subList(0, Math.min(n, all.size()));
    }

    private String bridgeNote = null;
    private List<Passage> bridgePassages = List.of();

    /** 找不到直接相關的內容時，改從 OOO 的主題（慾望）接過去的說明與段落。 */
    public SearchResponse withBridge(String note, List<Passage> passages) {
        this.bridgeNote = note;
        this.bridgePassages = List.copyOf(passages);
        return this;
    }

    public String getBridgeNote() {
        return bridgeNote;
    }

    public List<Passage> getBridgePassages() {
        return bridgePassages;
    }

    /** 一組聯想結果：聯想詞、為什麼想到它（例如「泰勒絲 職業「歌手」」）、所有寫法、OOO 裡的相關段落。 */
    public record RelatedGroup(String term, String reason, List<String> forms, List<Passage> passages) {
    }

    private String relatedNote = null;
    private List<RelatedGroup> relatedGroups = List.of();

    /** 搜不到時，改從聯想詞找到的內容。 */
    public SearchResponse withRelated(String note, List<RelatedGroup> groups) {
        this.relatedNote = note;
        this.relatedGroups = List.copyOf(groups);
        return this;
    }

    public String getRelatedNote() {
        return relatedNote;
    }

    public List<RelatedGroup> getRelatedGroups() {
        return relatedGroups;
    }

    private String franchiseNote = null;
    private SearchResponse franchise = null;

    /** OOO 裡找不到時，改找到的「和假面騎士（整個系列）有關」的網站：說明與那次搜尋的結果。 */
    public SearchResponse withFranchise(String note, SearchResponse franchise) {
        this.franchiseNote = note;
        this.franchise = franchise;
        return this;
    }

    public String getFranchiseNote() {
        return franchiseNote;
    }

    /** 假面騎士備援搜尋的結果；沒有做或沒找到時為 null。 */
    public SearchResponse getFranchise() {
        return franchise;
    }
}
