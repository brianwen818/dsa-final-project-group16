package com.group16.ooosearch.web.service;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.engine.RealSearchEngine;
import com.group16.ooosearch.engine.SearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.model.Keyword;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.model.WebPage;
import com.group16.ooosearch.tree.SiteResult;
import com.group16.ooosearch.tree.SiteResults;
import com.group16.ooosearch.tree.WebNode;
import com.group16.ooosearch.tree.WebTree;
import com.group16.ooosearch.web.dto.SearchApiModels.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SearchService {

    private final SearchEngine searchEngine;
    private final Map<String, SearchResponseDto> responseCache = new ConcurrentHashMap<>();

    @Autowired
    public SearchService(@Value("${ooo.search.use-fake:false}") boolean useFake) throws IOException {
        this.searchEngine = useFake ? new FakeSearchEngine() : RealSearchEngine.createDefault();
    }

    public SearchService(SearchEngine searchEngine) {
        this.searchEngine = Objects.requireNonNull(searchEngine, "searchEngine must not be null");
    }

    public SearchResponseDto search(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.strip();
        if (query.isEmpty()) {
            throw new IllegalArgumentException("請輸入搜尋關鍵字");
        }

        SearchResponseDto cached = responseCache.get(query);
        if (cached != null) {
            return new SearchResponseDto(
                    cached.query(),
                    0L,
                    true,
                    cached.fallback(),
                    cached.expandedKeywords(),
                    cached.results()
            );
        }

        long start = System.currentTimeMillis();
        SearchResponse response = searchEngine.search(query);
        long elapsed = System.currentTimeMillis() - start;

        SearchResponseDto dto = mapToDto(query, response, elapsed);
        responseCache.put(query, dto);
        return dto;
    }

    public void clearCache() {
        responseCache.clear();
    }

    private SearchResponseDto mapToDto(String query, SearchResponse response, long elapsedMs) {
        List<ExpandedKeywordDto> expandedDtos = new ArrayList<>();
        List<Keyword> expanded = response.getExpandedKeywords();
        if (expanded != null) {
            for (Keyword kw : expanded) {
                expandedDtos.add(new ExpandedKeywordDto(kw.getName(), roundTwoDecimals(kw.getWeight())));
            }
        }

        List<SiteResultDto> siteDtos = new ArrayList<>();
        List<SiteResult> sites = response.getResults();
        if (sites != null) {
            int rank = 1;
            for (SiteResult site : sites) {
                siteDtos.add(mapSiteResult(rank++, site, response));
            }
        }

        return new SearchResponseDto(query, elapsedMs, false, response.isFallback(), expandedDtos, siteDtos);
    }

    private SiteResultDto mapSiteResult(int rank, SiteResult site, SearchResponse response) {
        String rootUrl = site.getRootUrl();
        double totalScore = site.getTotalScore();
        boolean scorable = SiteResults.isScorable(site);
        WebTree tree = site.getTree();

        String title = rootUrl;
        Map<String, Integer> aggregatedCounts = new LinkedHashMap<>();
        TreeNodeDto treeDto = null;

        if (tree != null && tree.getRoot() != null) {
            WebNode root = tree.getRoot();
            if (root.getWebPage() != null && !root.getWebPage().getTitle().isBlank()) {
                title = root.getWebPage().getTitle();
            }
            treeDto = mapTreeNode(root, aggregatedCounts);
        }

        List<Passage> rawPassages = response.getPassages(rootUrl);
        List<PassageDto> passageDtos = new ArrayList<>();
        if (rawPassages != null) {
            for (Passage p : rawPassages) {
                String imageUrl = p.hasImage() ? p.imageUrl() : safeString(p.sectionImageUrl());
                passageDtos.add(new PassageDto(
                        safeString(p.text()),
                        safeString(p.headingText()),
                        safeString(p.anchorUrl()),
                        safeString(p.pageTitle()),
                        roundTwoDecimals(p.score()),
                        p.queryCount(),
                        p.tags(),
                        imageUrl,
                        safeString(p.imageSource()),
                        safeString(p.imageSourceUrl())
                ));
            }
        }

        return new SiteResultDto(
                rank,
                title,
                rootUrl,
                roundTwoDecimals(totalScore),
                scorable,
                aggregatedCounts,
                passageDtos,
                treeDto
        );
    }

    private TreeNodeDto mapTreeNode(WebNode node, Map<String, Integer> siteTotals) {
        WebPage page = node.getWebPage();
        String url = page != null ? safeString(page.getUrl()) : "";
        String title = (page != null && !page.getTitle().isBlank()) ? page.getTitle() : url;

        double pageScore = 0.0;
        Map<String, Integer> nodeCounts = new LinkedHashMap<>();
        if (node.getPageResult() != null) {
            pageScore = node.getPageResult().getScore();
            Map<String, Integer> rawCounts = node.getPageResult().getKeywordCounts();
            if (rawCounts != null) {
                rawCounts.forEach((k, v) -> {
                    if (v != null && v > 0) {
                        nodeCounts.put(k, v);
                        siteTotals.merge(k, v, Integer::sum);
                    }
                });
            }
        }

        List<TreeNodeDto> childDtos = new ArrayList<>();
        for (WebNode child : node.getChildren()) {
            childDtos.add(mapTreeNode(child, siteTotals));
        }

        return new TreeNodeDto(
                title,
                url,
                roundTwoDecimals(pageScore),
                roundTwoDecimals(node.getNodeScore()),
                node.getDepth(),
                nodeCounts,
                childDtos
        );
    }

    private static String safeString(String s) {
        return s == null ? "" : s;
    }

    private static double roundTwoDecimals(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}