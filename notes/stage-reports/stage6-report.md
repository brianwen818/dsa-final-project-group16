# Stage 6 Report：與 LLM 比較（RAG Prompt 與評測）

## 基本資訊

| 項目 | 內容 |
|---|---|
| Stage | 6 |
| 負責項目 | RAG Prompt 建構、問題集設計與 LLM 回答比較 |
| 負責人 | 劉又綺、鄭年芮 |
| 原定期限 | 11/26 |
| 實際完成日期 | 待人工評測完成（程式實作日期：2026-12-10） |
| 相關 PR／分支 | `stage6/llm-evaluation` |

---

## 1. 這個 Stage 做了什麼

本階段將本組搜尋引擎（`RealSearchEngine`）挑出的相關段落摘要（`Passage`）與來源網址組合成 RAG Prompt，並設計 15 題《假面騎士OOO》評測題庫，在「不花錢」的原則下，於 ChatGPT、Gemini、DeepSeek 網頁介面比較「純 LLM（對照組）」與「加上本組檢索結果（實驗組）」的回答品質。

- **RAG Prompt 建構（`llm/PromptBuilder`）**：嚴格遵守單向依賴規範（純 Java，不使用 Spring），直接讀取 `SearchResponse` 中的 `Passage`（摘要文字、章節路徑、標籤與錨點網址），組出要求 LLM「嚴格依檢索結果作答、標註來源網址、資料不足不編造」的 Prompt；同時提供純提問的對照組 Prompt。
- **批次產檔工具（`cli/Stage6Main`）**：讀取 `evaluation/questions.csv`，呼叫搜尋引擎自動將每題的對照組與 RAG Prompt 輸出為 `evaluation/prompts/QXX-baseline.txt`、`QXX-rag.txt` 與彙整檔 `all-prompts.md`，可直接複製貼上至各家 LLM 網頁介面測試。
- **15 題評測題庫與人工評分表（`evaluation/`）**：涵蓋核心硬幣種類與顏色、聯組組成、貪婪幹部、角色關係與結局、分集 Yummy，以及日常詞（如「貓咪」、「冰棒」）等 LLM 容易產生幻覺的冷門細節，並針對「正確性（0–2）」、「有無附來源（0–1）」、「中文譯名正確性（0–1）」三項指標建立評分表（滿分 4 分）。

---

## 2. 如何完成

### 新增或修改的類別與檔案

| 檔案 | 說明 |
|---|---|
| `llm/PromptBuilder.java` | 將 `SearchResponse` 內的 `Passage` 與來源網址組成 RAG Prompt（預設取前 8 段），並提供對照組 `buildBaselinePrompt` |
| `cli/Stage6Main.java` | 讀取 `evaluation/questions.csv`，呼叫 `RealSearchEngine`（支援 `--fake` 離線乾跑與指定單題如 `Q02`），輸出所有 Prompt 至 `evaluation/prompts/` |
| `evaluation/questions.csv` | 15 題《假面騎士OOO》評測問題集與參考答案 |
| `evaluation/scoring-sheet.csv` | 人工評分表（15 題 × 3 個 LLM × 2 種模式 = 90 列） |
| `evaluation/README.md` | Prompt 產生指令、實驗操作步驟與人工評分標準說明 |
| `test/.../llm/PromptBuilderTest.java` | JUnit 5 單元測試（4 個測試），驗證 RAG Prompt 內容、空段落處理、對照組格式與空白問題防呆 |

### 使用的套件與資源

- 純 Java（`java.nio.file`、`java.util`），不額外引入付費 LLM API 套件
- JUnit 5（`PromptBuilderTest`）
- 對照與實驗組測試環境：ChatGPT、Gemini、DeepSeek 網頁介面（免費／組員既有帳號）

---

## 3. 與原始計畫的比較

原始計畫見 [README 第 4.6 節](../../README.md#46-stage-6100與-llm-比較)。

**是否與原始計畫相同：** 相同

### 改動紀錄

| 改動日期 | 原始計畫 | 實際做法 | 改動原因 | 是否影響其他 Stage |
|---|---|---|---|---|
| 2026-12-10 | `PromptBuilder` 組成 prompt 並人工評分 | 額外新增 `cli/Stage6Main` 自動批次輸出每題的 `baseline.txt`、`rag.txt` 與 `all-prompts.md` | 減少手動複製貼上檢索結果的時間，並保留完整實驗紀錄供簡報與期末報告引用 | 否 |

---

## 4. 執行結果與測試

### 如何執行

1. **執行 Stage 6 單元測試**：
   ```powershell
   .\mvnw.cmd test "-Dtest=PromptBuilderTest"
   ```
2. **執行全專案測試（確認 Stage 0–6 全部通過）**：
   ```powershell
   .\mvnw.cmd test
   ```
3. **產生評測 Prompt（單題或全部 15 題）**：
   ```powershell
   # 單題（例如 Q02「貓咪」）
   .\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.Stage6Main" "-Dexec.args=Q02"

   # 全部 15 題
   .\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.Stage6Main"
   ```

### 自動化測試結果

- `PromptBuilderTest`（4 個測試）：通過
- 全專案測試（`.\mvnw.cmd test`）：全部通過（0 Failures, 0 Errors）

### 實際檢索結果（2026-12-10）

依固定資料 commit [`3ef417c`](https://github.com/brianwen818/dsa-final-project-group16/commit/3ef417c5f318adc79535c7e6b34cf3b65641232e)，共產出 15 題 Baseline、15 題 RAG 與彙整檔。

| 檢索段落數 | 題數 | 比例 |
|---|---:|---:|
| 8 | 11 | 73.33% |
| 6 | 1（Q07） | 6.67% |
| 0 | 3（Q01、Q03、Q05） | 20.00% |

- 非空檢索率：12/15 = 80%；總段落 94，平均每題 6.27 段。非空率不等於相關性或回答準確率。
- 零段落題目保留於全部 15 題的端到端評估，不人工補入資料；另可分層分析 12 題非空與 3 題空檢索的結果。零段落的原因尚未定位。
- 記錄模型實際版本、測試日期及網路搜尋設定；原設計各 Prompt 使用獨立對話；ChatGPT 實際採每模式一批 15 題、兩個分開的對話（使用者依暫時對話流程提交回答），不等同逐題獨立盲測。精確模型版本及介面設定未獨立核實；兩組回答均聲明未使用網路搜尋。正式評分仍按既有三項標準。
- RAG 組與 Baseline 組的回答指令也有差異，因此本實驗衡量的是整體 RAG Prompt 流程，而非單獨隔離檢索資料的因果效果。

### LLM 比較評分彙整（完成 `evaluation/scoring-sheet.csv` 後填入）

目前 15 題 Baseline 與 15 題 RAG Prompt 均已產生；已依使用者提供的 ChatGPT 實際批次回答完成 30/90 筆評分；Gemini、DeepSeek 尚待取得實測回答，不以 0 或預估值代替。

| 模型 | 模式 | 正確性平均 (0–2) | 附來源比例 (0–1) | 中文譯名平均 (0–1) | 總分平均 (0–4) |
|---|---|---|---|---|---|
| ChatGPT | Pure LLM（對照組） | 1.80 | 0.00 | 1.00 | 2.80 |
| ChatGPT | OOO RAG（實驗組） | 1.00 | 0.73 | 0.73 | 2.47 |
| Gemini | Pure LLM（對照組） | 待填 | 待填 | 待填 | 待填 |
| Gemini | OOO RAG（實驗組） | 待填 | 待填 | 待填 | 待填 |
| DeepSeek | Pure LLM（對照組） | 待填 | 待填 | 待填 | 待填 |
| DeepSeek | OOO RAG（實驗組） | 待填 | 待填 | 待填 | 待填 |

**ChatGPT 批次評測分析（2026-12-10，15 題 × 2 模式）：**

- Baseline 合計 42/60（正確性 27/30、來源 0/15、譯名 15/15）；RAG 合計 37/60（正確性 15/30、來源 11/15、譯名 11/15）。RAG 平均差 −5/15 = −0.33 分，相對總分變化 −11.90%。
- RAG 在 Q01、Q03、Q05 的零檢索情境均表示資料不足，未編造答案。Q09 雖有基金會背景及引用，但未回答鴻上光生的三項人物設定，正確性 0、來源 1、譯名 0。Q14 答出三枚硬幣，但引用正文目前無法直接查閱，來源暫給 0（不代表網址捏造）。
- Q08 Baseline 答出宿主日文姓名；RAG 只能確認 Yummy 種類並指出宿主資料不足。Q06、Q12、Q13 兩組皆完整答對，RAG 因附來源而得 4 分。
- 評分採原題庫參考答案及既定 4 分制，合理同義譯名接受，無實質答案不給譯名分。此為 ChatGPT 輔助評分，尚未由第二評分者複核；來源分依此次可核對的引用給分，並非逐句事實查核。Q14 保留待複核註記。
- 非空檢索的 12 題：Baseline 34/48（2.83/4），RAG 37/48（3.08/4）。此為補充分層描述，不排除零檢索題，也不代表 RAG 對所有題目有因果改善。
- 本結果反映兩組完整 Prompt 流程及本次批次回答；不能分離檢索、指令差異及批次上下文的影響，也不能推論其他模型結果。保留 30 筆實測分數，先前已知答案的預試不納入。

---

## 5. 遇到的問題與解法

| 問題 | 解法 |
|---|---|
| 15 題若全部即時爬取需耗時較久 | 支援單題參數（如 `Q02`）分批執行，並沿用 `data/cache/` 的本機網頁快取，重複題目可快速產出 Prompt |
| LLM 即使拿到檢索資料，有時仍會自行腦補未提及的細節 | 在 `PromptBuilder` 的系統規則中明確要求「嚴格根據檢索結果回答、標註來源編號與網址、資料不足請直接說明」 |

---

## 6. 未完成事項與後續工作

- ChatGPT 已完成 30 筆實際回答的輔助評分；Gemini、DeepSeek 共 60 筆待測。完成後複核來源與評分、補全本報告第 4 節及期末簡報（PPT）。
- 執行 Stage 5 網站的公開部署（Render 免費方案或 Cloudflare Tunnel），並於 Demo 前預熱常用查詢的快取。