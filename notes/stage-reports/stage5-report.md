# Stage 5 Report：網站上線（OOO 資料搜尋器）

## 基本資訊

| 項目 | 內容 |
|---|---|
| Stage | 5 |
| 負責項目 | Spring Boot 網站後端、前端介面與上線部署 |
| 負責人 | 劉又綺、鄭年芮（程式組支援） |
| 原定期限 | 11/19 |
| 實際完成日期 | 2026-12-09 |
| 相關 PR／分支 | `stage5/web-app`（請依實際分支名稱調整） |

---

## 1. 這個 Stage 做了什麼

本階段將 Stage 1–4 與段落摘要（`RealSearchEngine`）整合成網頁搜尋引擎「OOO 資料搜尋器」，讓使用者透過瀏覽器輸入任意關鍵字，即可瀏覽重新排名後的網站清單，並直觀看到「為什麼這個網站與《假面騎士OOO》相關」。

- **後端 REST API**：以 Spring Boot 建立 Controller／Service 分層架構，嚴格遵守專案單向依賴規範（`web/` 僅透過 `engine/SearchEngine` 介面呼叫，不直接依賴底層 `fetch/`、`scoring/`、`tree/`、`search/`、`semantic/`、`snippet/`）。
- **前端搜尋介面**：
  - 支援輸入任意關鍵字（如「貓咪」、「安卡 結局」、「核心硬幣」）與快捷查詢按鈕。
  - **「為什麼相關」結果卡片**：每個網站顯示排名、網站總分（抓不到的網站標示為「無法評分」）、前 3 段相關段落（以黃色螢光標示查詢詞與 OOO 關鍵字）、綠色章節路徑與跳轉錨點連結、每段標籤，以及右側外部圖片與來源標註（不下載圖檔，載入失敗自動隱藏）。
  - **可展開的網站樹狀結構**：以遞迴清單呈現根網頁與子網頁的單頁分、累積總分與各節點關鍵字次數。
  - **系統自動擴充的關鍵字區塊**：顯示 Stage 4 挖掘出的擴充詞與權重，點擊可直接發起新搜尋。
- **效能與 Demo 保險**：於 `SearchService` 加入記憶體快取（`ConcurrentHashMap`），搭配底層 `data/cache/` 網頁快取與 `cli/SearchMain` 預熱工具，讓重複查詢可即時回應。

---

## 2. 如何完成

### 新增或修改的類別與檔案

| 檔案 | 說明 |
|---|---|
| `web/dto/SearchApiModels.java` | 定義前後端 JSON 傳輸用的 Java Record（`SearchResponseDto`、`SiteResultDto`、`PassageDto`、`TreeNodeDto`、`ExpandedKeywordDto`、`ErrorDto`） |
| `web/service/SearchService.java` | 呼叫 `SearchEngine` 並將 `SearchResponse` 轉換為前端 DTO；支援透過 `ooo.search.use-fake` 切換 `FakeSearchEngine` 與 `RealSearchEngine`，並實作查詢結果快取 |
| `web/controller/SearchController.java` | 提供 `GET /api/search?q=...` 與 `GET /api/health` 端點，處理空白查詢（400）與系統例外（500） |
| `cli/SearchMain.java` | 補齊完整搜尋的命令列 Demo 與快取預熱工具，並提供 `cell(String)` 供 `Stage4Main` 共用 |
| `resources/application.properties` | 設定 `server.port=8080`、強制 UTF-8 編碼與引擎切換參數 |
| `resources/static/index.html` | 「OOO 資料搜尋器」主頁面結構 |
| `resources/static/style.css` | 依 Proposal 卡片設計實作版面、塔托巴配色條、螢光標示與響應式排版 |
| `resources/static/app.js` | 呼叫 `/api/search`、動態渲染結果卡片／段落／標籤／圖片／可展開樹狀結構，並進行 HTML 跳脫與 URL 驗證以防 XSS |
| `test/.../web/SearchServiceTest.java` | 驗證 `SearchService` 正常回傳結果、段落映射、快取命中與空白查詢防呆 |
| `test/.../web/SearchControllerTest.java` | 使用 MockMvc 驗證 `/api/health`、`/api/search` 正常回應與 400 錯誤處理 |

### 用到的資料結構與設計模式

- **`ConcurrentHashMap`**：在 `SearchService` 中快取不同查詢詞的搜尋結果，支援多人同時瀏覽且重複查詢可即時回傳。
- **樹狀遞迴走訪（DFS）**：後端將 `WebTree`／`WebNode` 轉換為 `TreeNodeDto` 並彙總全站關鍵字出現次數；前端再遞迴渲染成可折疊的 `<details>`／`<ul>` 樹狀結構。
- **依賴反轉（Dependency Injection）**：`SearchService` 僅依賴 `SearchEngine` 介面，讓單元測試與前端開發可注入 `FakeSearchEngine`，上線時切換為 `RealSearchEngine`。

### 使用的套件

- Spring Boot WebMVC（`spring-boot-starter-webmvc`）
- Spring Boot Test / JUnit 5 / MockMvc（`spring-boot-starter-test`）
- 前端採原生 HTML / CSS / JavaScript（無額外建置工具，打包成單一 JAR 即可部署）

---

## 3. 與原始計畫的比較

原始計畫見 [README 第 4.5 節](../../README.md#45-stage-590上線)。

**是否與原始計畫相同：** 相同（另依實際開發需求補充 DTO 層與快取機制）

### 改動紀錄

| 改動日期 | 原始計畫 | 實際做法 | 改動原因 | 是否影響其他 Stage |
|---|---|---|---|---|
| 2026-12-09 | Controller 直接回傳或透過 Service 呼叫 `SearchEngine` | 新增 `web/dto/SearchApiModels.java` 轉換資料，並在 `SearchService` 加入 `ConcurrentHashMap` 結果快取 | 避免直接序列化含父節點參考的 `WebNode` 造成 JSON 無窮遞迴，並讓重複查詢秒開 | 否，未修改任何共用介面或底層 package |

---

## 4. 執行結果與測試

### 如何執行

1. **執行 Stage 5 單元與 API 測試**：
   ```powershell
   .\mvnw.cmd test "-Dtest=SearchServiceTest,SearchControllerTest"
   ```
2. **Demo 前預熱快取**（建議先跑過常用查詢）：
   ```powershell
   .\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.SearchMain" "-Dexec.args=貓咪"
   ```
3. **啟動網站**：
   ```powershell
   .\mvnw.cmd spring-boot:run
   ```
   開啟瀏覽器前往 `http://localhost:8080`。

### 實際執行驗證（查詢：「貓咪」）

- 成功串接 `RealSearchEngine`，共回傳 **22 筆**結果，並正確呈現「為什麼相關」卡片、黃色螢光標示、章節路徑連結、標籤與 `Kamen Rider Wiki` 圖片。
- **前段排名**：包含中文維基「假面騎士OOO角色列表」（網站總分 `5543.58`）、「OOO 10th」（`4649.64`）、動漫分集劇情（`3323.75`）、萌娘百科（`1822.27`）等高度相關網站。
- **低相關與反爬蟲處理**：YouTube 影片頁降為第 21 名（網站總分 `0.00`）；遭遇 HTTP 429 反爬蟲阻擋的萌娘百科鏡像頁排在第 22 名並標示為「無法評分」，不影響整體流程。
- **網站樹狀結構**：點擊「展開網站樹狀結構」可正常展開各層子網頁的單頁分、累積總分與關鍵字出現次數。
- **自動化測試**：`SearchServiceTest`（2 個測試）與 `SearchControllerTest`（3 個測試）全部通過。
- **上線公開網址**：`（部署至 Render 或 Cloudflare Tunnel 後填入）`

---

## 5. 遇到的問題與解法

| 問題 | 解法 |
|---|---|
| `WebNode` 同時持有 `parent` 與 `children` 雙向參考，直接轉 JSON 會發生無限遞迴 | 新增單向的 `TreeNodeDto` Record，由 `SearchService` 遞迴轉換後再輸出給前端 |
| 萌娘百科部分網址回傳 HTTP 429（Too Many Requests） | 沿用底層例外處理與 `SiteResults.isScorable`，在前端將無法爬取的網站排在最後並標示「無法評分」 |
| 首次使用 `RealSearchEngine` 進行 2 輪擴充與爬取需要數分鐘 | 保留 `data/cache/` 網頁快取、在 `SearchService` 加入記憶體快取，並於 Demo 前以 `cli/SearchMain` 預熱指定查詢 |
| 外部圖片來源偶有失效或防盜連導致破圖 | 前端 `<img>` 加上 `onerror="this.closest('figure').remove()"`，載入失敗時自動隱藏 |

---

## 6. 未完成事項與交接

- **上線部署**：於 Demo 前完成 Render 免費方案部署（或本機搭配 Cloudflare Tunnel 產生公開網址），並補填至本報告第 4 節。
- **給 Stage 6（與 LLM 比較）的說明**：
  - 網站已能完整展示查詢結果與相關段落；Stage 6 可直接使用 `RealSearchEngine` 產出的 `Passage`（含段落文字與來源網址）透過 `llm/PromptBuilder` 組成 RAG prompt，與純 LLM 回答進行正確性比較。