package com.group16.ooosearch.web.dto;

import java.util.List;
import java.util.Map;

public final class SearchApiModels {

    private SearchApiModels() {
    }

    public record SearchResponseDto(
            String query,
            long elapsedMs,
            boolean fromCache,
            boolean fallback,
            List<ExpandedKeywordDto> expandedKeywords,
            List<SiteResultDto> results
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