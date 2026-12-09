package com.group16.ooosearch.llm;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.engine.SearchResponse;
import com.group16.ooosearch.model.KeywordList;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PromptBuilderTest {

    private final PromptBuilder builder = new PromptBuilder();

    @Test
    void buildRagPromptIncludesPassagesSourceUrlAndQuestion() {
        SearchResponse response = new FakeSearchEngine().search("貓咪");
        String prompt = builder.buildRagPrompt("卡佳里是什麼系統的幹部？", response);

        assertTrue(prompt.contains("卡佳里是什麼系統的幹部？"));
        assertTrue(prompt.contains("[來源 1]"));
        assertTrue(prompt.contains("主要角色 › 貪婪 › 卡佳里"));
        assertTrue(prompt.contains("https://example.com/ooo/1#示範"));
        assertTrue(prompt.contains("標籤：卡佳里"));
    }

    @Test
    void buildRagPromptHandlesEmptyPassagesGracefully() {
        SearchResponse empty = new SearchResponse("測試", new KeywordList(), List.of(), List.of(), Map.of());
        String prompt = builder.buildRagPrompt("沒有資料的問題", empty);

        assertTrue(prompt.contains("共 0 段"));
        assertTrue(prompt.contains("資料不足"));
    }

    @Test
    void buildBaselinePromptContainsQuestionOnly() {
        String prompt = builder.buildBaselinePrompt("塔托巴聯組由哪三枚硬幣組成？");

        assertTrue(prompt.contains("塔托巴聯組由哪三枚硬幣組成？"));
        assertFalse(prompt.contains("[來源 1]"));
    }

    @Test
    void blankQuestionThrowsException() {
        SearchResponse response = new FakeSearchEngine().search("貓咪");
        assertThrows(IllegalArgumentException.class, () -> builder.buildBaselinePrompt("   "));
        assertThrows(IllegalArgumentException.class, () -> builder.buildRagPrompt("", response));
    }
}