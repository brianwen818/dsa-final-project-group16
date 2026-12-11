package com.group16.ooosearch.llm;

import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.model.Passage;
import com.group16.ooosearch.tree.SiteResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Stage 6：將搜尋引擎挑出的相關段落（Passage）與來源網址組成 RAG Prompt，
 * 用於與純 LLM（無檢索資料）的回答進行比較。
 */
public class PromptBuilder {

    public static final int DEFAULT_MAX_PASSAGES = 8;

    public String buildBaselinePrompt(String question) {
        String cleaned = requireQuestion(question);
        return """
                請用台灣繁體中文回答以下關於《假面騎士OOO》的問題。
                請盡量提供準確細節（例如核心硬幣名稱與顏色、角色關係、台灣常用譯名），若有參考來源請一併附上網址。

                問題：%s
                """.formatted(cleaned);
    }

    public String buildRagPrompt(String question, SearchResponse response) {
        return buildRagPrompt(question, response, DEFAULT_MAX_PASSAGES);
    }

    public String buildRagPrompt(String question, SearchResponse response, int maxPassages) {
        String cleaned = requireQuestion(question);
        if (maxPassages <= 0) {
            throw new IllegalArgumentException("maxPassages 必須大於 0");
        }

        List<Passage> selected = collectPassages(response, maxPassages);
        StringBuilder sb = new StringBuilder();
        sb.append("你是一位熟悉《假面騎士OOO》的資料整理助手。請嚴格根據以下檢索結果回答使用者的問題。\n");
        sb.append("回答規則：\n");
        sb.append("1. 使用台灣繁體中文與檢索資料中的正確專有名詞譯名（如核心硬幣、貪婪、安卡／安酷、烏霸等）。\n");
        sb.append("2. 每個關鍵事實後方請標註對應來源編號，並在回答最後列出所引用來源的完整網址，例如「（來源 1）」。\n");
        sb.append("3. 若檢索結果未提及某些細節，請明確說明資料不足，切勿自行編造或混入其他作品的設定。\n\n");

        sb.append("=== 檢索結果（共 ").append(selected.size()).append(" 段）===\n");
        if (selected.isEmpty()) {
            sb.append("（本次檢索未找到直接相關段落，請告知使用者目前資料不足。）\n");
        } else {
            for (int i = 0; i < selected.size(); i++) {
                Passage p = selected.get(i);
                sb.append("[來源 ").append(i + 1).append("] ");
                sb.append(nonBlank(p.pageTitle(), "未命名網頁"));
                if (!p.headingText().isBlank()) {
                    sb.append("｜").append(p.headingText());
                }
                sb.append("\n");
                sb.append("網址：").append(nonBlank(p.anchorUrl(), p.pageUrl())).append("\n");
                if (!p.tags().isEmpty()) {
                    sb.append("標籤：").append(String.join("、", p.tags())).append("\n");
                }
                sb.append("內容：").append(nonBlank(p.text(), "")).append("\n\n");
            }
        }

        sb.append("=== 使用者問題 ===\n");
        sb.append(cleaned).append("\n");
        return sb.toString();
    }

    private List<Passage> collectPassages(SearchResponse response, int maxPassages) {
        List<Passage> collected = new ArrayList<>();
        if (response == null) {
            return collected;
        }
        Set<String> seen = new HashSet<>();


        if (response.getResults() == null) {
            return collected;
        }
        for (SiteResult site : response.getResults()) {
            List<Passage> sitePassages = response.getPassages(site.getRootUrl());
            if (sitePassages == null) {
                continue;
            }
            for (Passage p : sitePassages) {
                if (addUnique(collected, seen, p, maxPassages)) {
                    return collected;
                }
            }
        }
        return collected;
    }

    private static boolean addUnique(List<Passage> collected, Set<String> seen, Passage p, int maxPassages) {
        if (p == null) {
            return false;
        }
        String key = nonBlank(p.anchorUrl(), p.pageUrl()) + "\0" + nonBlank(p.text(), "");
        if (seen.add(key)) {
            collected.add(p);
        }
        return collected.size() >= maxPassages;
    }

    private static String requireQuestion(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("問題不可為空");
        }
        return question.strip();
    }

    private static String nonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.strip();
        }
        return fallback == null ? "" : fallback.strip();
    }
}