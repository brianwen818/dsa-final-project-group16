package com.group16.ooosearch.web;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.web.dto.SearchApiModels.SearchResponseDto;
import com.group16.ooosearch.web.service.SearchService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SearchServiceTest {

    @Test
    void searchWithFakeEngineReturnsResultsPassagesAndCachesSecondCall() {
        SearchService service = new SearchService(new FakeSearchEngine());

        SearchResponseDto first = service.search("貓咪");
        assertEquals("貓咪", first.query());
        assertFalse(first.fromCache());
        assertFalse(first.results().isEmpty());
        assertFalse(first.expandedKeywords().isEmpty());
        assertFalse(first.results().get(0).passages().isEmpty());

        SearchResponseDto second = service.search("貓咪");
        assertTrue(second.fromCache());
        assertEquals(first.results().size(), second.results().size());
    }

    @Test
    void blankQueryThrowsIllegalArgumentException() {
        SearchService service = new SearchService(new FakeSearchEngine());
        assertThrows(IllegalArgumentException.class, () -> service.search("   "));
    }
}