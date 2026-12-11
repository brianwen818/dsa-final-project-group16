package com.group16.ooosearch.web.dto;

import java.util.List;
import java.util.Map;

public final class SearchApiModels {

    private SearchApiModels() {
    }

    /**
     * 搜尋結果。notes：查詢怎麼被理解（多詞、部分比對、錯字、翻譯）；suggestions：「你是不是要找」；
     * highlightTerms：要螢光標示的寫法；partial：是否因時間上限而提早結束。
     * franchiseNote / franchiseAnswers / franchiseResults：OOO 裡找不到時，改找到的和假面騎士（整個系列）有關的網站。
     */
    public record SearchResponseDto(
            String query,
            long elapsedMs,
            boolean fromCache,
            List<ExpandedKeywordDto> expandedKeywords,
            List<SiteResultDto> results,
            List<String> notes,
            List<String> suggestions,
            List<String> highlightTerms,
            boolean partial,
            List<PassageDto> bestAnswers,
            String failure,
            String bridgeNote,
            List<PassageDto> bridgeAnswers,
            String relatedNote,
            List<RelatedGroupDto> relatedGroups,
            String franchiseNote,
            List<PassageDto> franchiseAnswers,
            List<SiteResultDto> franchiseResults
    ) {
        public SearchResponseDto(String query, long elapsedMs, boolean fromCache,
                                 List<ExpandedKeywordDto> expandedKeywords, List<SiteResultDto> results,
                                 List<String> notes, List<String> suggestions, List<String> highlightTerms,
                                 boolean partial, List<PassageDto> bestAnswers, String failure,
                                 String bridgeNote, List<PassageDto> bridgeAnswers,
                                 String relatedNote, List<RelatedGroupDto> relatedGroups) {
            this(query, elapsedMs, fromCache, expandedKeywords, results, notes, suggestions, highlightTerms, partial,
                    bestAnswers, failure, bridgeNote, bridgeAnswers, relatedNote, relatedGroups, null, List.of(),
                    List.of());
        }

        public SearchResponseDto(String query, long elapsedMs, boolean fromCache,
                                 List<ExpandedKeywordDto> expandedKeywords, List<SiteResultDto> results,
                                 List<String> notes, List<String> suggestions, List<String> highlightTerms,
                                 boolean partial, List<PassageDto> bestAnswers, String failure,
                                 String bridgeNote, List<PassageDto> bridgeAnswers) {
            this(query, elapsedMs, fromCache, expandedKeywords, results, notes, suggestions, highlightTerms, partial,
                    bestAnswers, failure, bridgeNote, bridgeAnswers, null, List.of());
        }

        public SearchResponseDto(String query, long elapsedMs, boolean fromCache,
                                 List<ExpandedKeywordDto> expandedKeywords, List<SiteResultDto> results,
                                 List<String> notes, List<String> suggestions, List<String> highlightTerms,
                                 boolean partial, List<PassageDto> bestAnswers, String failure) {
            this(query, elapsedMs, fromCache, expandedKeywords, results, notes, suggestions, highlightTerms, partial,
                    bestAnswers, failure, null, List.of(), null, List.of());
        }

        public SearchResponseDto(String query, long elapsedMs, boolean fromCache,
                                 List<ExpandedKeywordDto> expandedKeywords, List<SiteResultDto> results) {
            this(query, elapsedMs, fromCache, expandedKeywords, results, List.of(), List.of(), List.of(), false,
                    List.of(), null);
        }

        /** 同一份結果，標成來自快取。 */
        public SearchResponseDto fromCacheCopy() {
            return new SearchResponseDto(query, 0L, true, expandedKeywords, results, notes, suggestions,
                    highlightTerms, partial, bestAnswers, failure, bridgeNote, bridgeAnswers, relatedNote, relatedGroups,
                    franchiseNote, franchiseAnswers, franchiseResults);
        }
    }

    /**
     * 還在排隊或搜尋中（HTTP 202）：前端每隔幾秒用同一個查詢再問一次。
     *
     * @param status   queued（排隊中）或 running（搜尋中）
     * @param position 前面還有幾個查詢（包含正在搜尋的那一個；running 時為 0）
     * @param progress 最近的進度訊息
     */
    public record PendingDto(
            String status,
            String query,
            int position,
            long elapsedMs,
            List<String> progress
    ) {}

    /** 一組聯想結果：聯想詞、為什麼想到它、要標示的寫法、OOO 裡的段落。 */
    public record RelatedGroupDto(
            String term,
            String reason,
            List<String> highlightTerms,
            List<PassageDto> passages
    ) {}

    public record ExpandedKeywordDto(
            String term,
            double weight
    ) {}

    public record SiteResultDto(
            int rank,
            String title,
            String rootUrl,
            double totalScore,
            boolean scorable,
            Map<String, Integer> keywordCounts,
            List<PassageDto> passages,
            TreeNodeDto tree
    ) {}

    public record PassageDto(
            String text,
            String sectionPath,
            String anchorUrl,
            String pageTitle,
            double score,
            int queryCount,
            List<String> tags,
            String imageUrl,
            String imageSource,
            String imageSourceUrl
    ) {}

    public record TreeNodeDto(
            String title,
            String url,
            double pageScore,
            double nodeScore,
            int depth,
            Map<String, Integer> keywordCounts,
            List<TreeNodeDto> children
    ) {}

    public record ErrorDto(
            String error,
            String message
    ) {}
}