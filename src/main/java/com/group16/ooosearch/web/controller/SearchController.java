package com.group16.ooosearch.web.controller;

import com.group16.ooosearch.web.dto.SearchApiModels.ErrorDto;
import com.group16.ooosearch.web.dto.SearchApiModels.SearchResponseDto;
import com.group16.ooosearch.web.service.SearchService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "service", "OOO 資料搜尋器");
    }

    @GetMapping("/search")
    public ResponseEntity<?> search(@RequestParam(name = "q", required = false) String query) {
        if (query == null || query.strip().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(new ErrorDto("INVALID_QUERY", "請輸入要搜尋的關鍵字，例如：貓咪、核心硬幣、安卡"));
        }
        try {
            SearchResponseDto result = searchService.search(query);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(new ErrorDto("INVALID_QUERY", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorDto("SEARCH_FAILED", "搜尋時發生錯誤：" + e.getMessage()));
        }
    }
}