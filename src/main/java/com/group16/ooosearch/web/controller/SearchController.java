package com.group16.ooosearch.web.controller;

import com.group16.ooosearch.web.dto.SearchApiModels.ErrorDto;
import com.group16.ooosearch.web.service.SearchService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;

/**
 * 搜尋 API。
 * <ul>
 *   <li>200：搜尋結果。</li>
 *   <li>202：還在排隊或搜尋中，回傳進度；前端每隔幾秒用同一個查詢再問一次（會等同一份搜尋，不會重跑）。</li>
 *   <li>400：查詢是空的或太長。503：排隊人數已滿。500：搜尋失敗（細節只寫在伺服器紀錄，不回傳給使用者）。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api")
public class SearchController {

    private final SearchService searchService;
    private final Duration wait;

    @Autowired
    public SearchController(SearchService searchService,
                            @Value("${ooo.search.wait-seconds:20}") long waitSeconds) {
        this.searchService = searchService;
        this.wait = Duration.ofSeconds(Math.max(1, waitSeconds));
    }

    public SearchController(SearchService searchService) {
        this(searchService, 20);
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "ok", "service", "OOO 資料搜尋器", "activeSearches", searchService.activeJobs());
    }

    /** 搜尋框的輸入建議（關鍵字與常用詞）。 */
    @GetMapping("/keywords")
    public java.util.List<String> keywords() {
        return searchService.keywordOptions();
    }

    @GetMapping("/search")
    public ResponseEntity<?> search(@RequestParam(name = "q", required = false) String query,
                                    @RequestParam(name = "budget", required = false) Integer budgetSeconds) {
        try {
            // budget：首頁選的搜尋時間上限（秒）；沒給時用 application.properties 的預設值
            SearchService.Outcome outcome = searchService.searchOrWait(query, wait, budgetSeconds);
            if (outcome.isDone()) {
                return ResponseEntity.ok(outcome.result());
            }
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(outcome.pending());
        } catch (SearchService.TooLongException e) {
            return ResponseEntity.badRequest().body(new ErrorDto("TOO_LONG", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorDto("INVALID_QUERY",
                    e.getMessage() + "（例如：貓咪、核心硬幣、安卡 結局）"));
        } catch (SearchService.BusyException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ErrorDto("BUSY", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorDto("SEARCH_FAILED", "搜尋時發生錯誤，請換個關鍵字或稍後再試"));
        }
    }
}
