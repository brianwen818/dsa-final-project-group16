package com.group16.ooosearch.web;

import com.group16.ooosearch.engine.FakeSearchEngine;
import com.group16.ooosearch.web.controller.SearchController;
import com.group16.ooosearch.web.service.SearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SearchControllerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        SearchService service = new SearchService(new FakeSearchEngine());
        mockMvc = MockMvcBuilders.standaloneSetup(new SearchController(service)).build();
    }

    @Test
    void healthEndpointReturnsOk() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void searchEndpointReturnsValidJson() throws Exception {
        mockMvc.perform(get("/api/search").param("q", "貓咪"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("貓咪"))
                .andExpect(jsonPath("$.results").isArray())
                .andExpect(jsonPath("$.results[0].rank").value(1))
                .andExpect(jsonPath("$.results[0].passages[0].tags[0]").value("卡佳里"))
                .andExpect(jsonPath("$.expandedKeywords").isArray());
    }

    @Test
    void emptyQueryReturns400() throws Exception {
        mockMvc.perform(get("/api/search").param("q", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_QUERY"));
    }
}