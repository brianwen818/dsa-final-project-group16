# 假面騎士OOO 搜尋引擎 — Data Structure Final Project Group 16

2026 Fall 資料結構期末專案（第 16 組）

<p align="center">
  <img src="docs/images/ooo.png" alt="假面騎士OOO 塔托巴組合" width="360">
</p>
<p align="center"><sub>圖片來源：<a href="https://www.amazon.co.jp/dp/4798623571">《DETAIL OF HEROES EX 仮面ライダーオーズ》封面</a>，版權屬 Toei / Ishimori Pro 所有</sub></p>

> 本文件原本整理第一週以來的討論結果，作為全組的開發依據（原始討論見 [notes/first-week-discussion.md](notes/first-week-discussion.md)）。各節保留原始計畫，並標註實際做法與完成日期。
>
> **目前進度（2026-12-15）：** Stage 0–5 全部完成，網站公開於 https://ooo-search.com（Demo 時開啟）；Stage 6 完成 ChatGPT、Gemini 的比較，DeepSeek 未測。期末簡報與[報告準備手冊](docs/presentation/期末報告準備手冊.pdf)已完成，12/17 上台報告與 Demo。最新狀態見[第 9 節](#目前狀態2026-12-15)。

---

## 目錄

1. [專案主題與目標](#1-專案主題與目標)
2. [技術選擇與原則](#2-技術選擇與原則)
3. [組員分工與時程](#3-組員分工與時程)
4. [各 Stage 目標、做法與負責人](#4-各-stage-目標做法與負責人)
5. [協作方式](#5-協作方式)
6. [Repo 架構](#6-repo-架構)
7. [開發環境與執行方式](#7-開發環境與執行方式)
8. [風險與注意事項](#8-風險與注意事項)
9. [進度追蹤](#9-進度追蹤)

---

## 1. 專案主題與目標

### 題目：Let's Beat Google!

課程要求每組自己實作一個簡化版搜尋引擎，分成 6 個 Stage 逐步升級，完成的 Stage 越多，成績門檻越高（Stage 1 30%+ … Stage 6 100%+）。

### 本組主題：假面騎士OOO

**目標：無論使用者輸入什麼關鍵字，都跳出和「該關鍵字」以及「假面騎士OOO」最相關的內容。** 例如搜尋「貓咪」時，Google 給的是一般的貓咪資訊；我們要給的是 OOO 裡和貓有關的內容（貓系核心硬幣組成的獅虎豹組合、貓系幹部卡佳里）。系統會：

1. 在查詢後面加上「假面騎士OOO」，從網路上找出候選網站
2. 爬取網站及其子頁面計分：分數 = OOO 關鍵字分數 × 查詢詞相關度，兩者缺一不可
3. 重新排名，比 Google 的原始排名更貼近「資料完整度」，並說明**為什麼相關**：附上網頁中同時提到查詢詞與 OOO 的段落、這段在講誰（例如「卡佳里」）與圖片（見 [4.5](#45-stage-590上線)）
4. 自動擴充相關關鍵字（如「塔托巴組合」、「鴻上集團」）再次搜尋
5. 以網站形式公開提供服務（https://ooo-search.com），並與 LLM 的回答比較（計畫比較 ChatGPT、Gemini、DeepSeek；實際完成 ChatGPT、Gemini）

### 為什麼選這個主題

- **童年回憶!!!**
- ~~**其他不重要理由:**~~
  - **資料來源多**：有中文維基、Kamen Rider Wiki（Fandom）、萌娘百科、巴哈姆特等專門內容可爬。
  - **名稱中日英混用**：如「OOO／歐茲／オーズ」、「安卡／Ankh／アンク」，適合在 Stage 1 做同義詞合併，在 Stage 4 展示語意擴充。
  - **LLM 容易答錯**：特攝作品的冷門細節（核心硬幣種類與顏色、中文譯名）常被 LLM 亂答，Stage 6 可以凸顯檢索結果的價值。（實測結果不同：直接問 ChatGPT、Gemini，15 題的正確性都是滿分，但都不附來源；我們的價值在於附上可查證的出處，見 [4.6](#46-stage-6100與-llm-比較)。）

### 整體流程

```
網頁爬取 → 關鍵字計分 → 排序 → 網站樹狀結構 → 自主搜尋網址 → 關鍵字擴充 → 上線 → 與 LLM 比較
 Stage 1     Stage 1     Stage 1    Stage 2        Stage 3        Stage 4     Stage 5   Stage 6
```

### 本專案的兩個目標

1. **用到課堂所學**：HW2–HW6 的繼承、字串搜尋、有序串列、Stack、樹都要在專案中用到（對照見 [4.8](#48-課堂作業對照)）。
2. **在課堂所學上延伸**：例如用 BFS 自動建樹取代手動 `addChild`、自己實作 TF-IDF 與共現圖、用 Wikidata 分類樹的 BFS 把任意詞接回 OOO。原本也想用 Aho-Corasick 一次比對多個關鍵字，沒有做。

---

## 2. 技術選擇與原則

### 程式語言：全部使用 Java

- 課堂使用 Java，作業的類別（`Keyword`、`WordCounter`、`WebPage`、`WebNode`、`WebTree`）可以直接延用。
- Stage 4 的中文處理 Java 也有現成工具（HanLP、jieba-analysis），**不需要另外使用 Python**。
- TF-IDF、共現次數等**自己用 `HashMap`、`PriorityQueue` 實作**，比呼叫 Python 套件更能展示資料結構。
- 例外：Stage 6 的評估分析（畫圖、統計）可以用 Python 腳本，因為不屬於系統本身。
- 延伸選項：若 Stage 4 完成後還有時間，可以把 Word Embedding 做成獨立的 Python 服務，讓 Java 透過 HTTP 呼叫。列為加分項目，不是必做。

### 主要套件

| 用途 | 套件 |
|---|---|
| 專案建置、套件管理 | Maven |
| 抓網頁、解析 HTML | Jsoup |
| 中文斷詞 | jieba-analysis（加自訂詞典；HanLP、日文斷詞的 Kuromoji 最後沒有用到） |
| JSON 解析（MediaWiki、Wikidata API） | Gson、Jackson |
| 抓 Google 對照組（僅離線使用） | Selenium（Java 版） |
| 網站後端 | Spring Boot |
| 測試 | JUnit 5 |

### 原則：不花錢

除了組員個人已有的 AI 訂閱外，**不購買任何付費 API 或服務**。

| 需求 | ❌ 不採用（付費或已停止服務） | ✅ 採用（免費） |
|---|---|---|
| 搜尋網址 | Google Custom Search API（已不接受新用戶，2027/1/1 關閉）、Bing Search API（已退役）、SerpAPI／Brave（免費額度太少或須綁卡） | DuckDuckGo HTML 版、MediaWiki 搜尋 API、Selenium 離線抓 Google 結果 |
| 部署 | Railway（無長期免費方案）、GCP（須綁卡） | 本機執行加 Cloudflare Tunnel（實際採用，2026-12-13；Render 免費方案是原本的備案） |
| LLM 比較 | 付費 API | 在已訂閱的網頁介面手動提問（實際做法）；需要自動化時用 Gemini API 免費額度 |

---

## 3. 組員分工與時程

### 分工

| 組別 | 成員 | 負責 |
|---|---|---|
| 程式組 | 温亮達 | Stage 0、Stage 1 |
| 程式組 | 廖若羽 | Stage 2 |
| 程式組 | 蔡妙青 | Stage 4 |
| 測試、前後端與其他工作組 | 劉又綺、鄭年芮 | Proposal、Stage 3、Stage 5、Stage 6（兩人自行協調） |
| 簡報與上台 | 全員 | 簡報初稿由温亮達製作（12/14），組員修改成英文最終版；上台分五段：温亮達負責 01 主題與動機、06 分工與時程與 Demo，Part A–D 由其他四位組員認領（見[報告準備手冊](docs/presentation/期末報告準備手冊.pdf)） |

工作組的順序：
1. **11/1 前**：先寫 Proposal。
2. **11/1 後**（或程式組完成 Stage 0–2 後）：一起做 Stage 3，再接 Stage 5、6。

> 程式組完成自己的 Stage 後，請支援 Stage 5、6 與 PPT（見 [8.4](#84-時程與分工)）。
>
> **實際情況：** 12 月起全組一起做網站強化與收尾。各人實際補充的工作整理在簡報第 16 頁與報告準備手冊，是依 git 紀錄整理的（GitHub 帳號與組員的對應請組員確認）。

### 時程

| 項目 | 期限 | 實際完成 |
|---|---|---|
| Stage 0 & 1 | 10/22 | 10/20 |
| Proposal 主題介紹 | 10/22 | 10/22 |
| Stage 2 | 10/27 | 10/24（10/31 修正計分） |
| Stage 3 | 11/01 | 10/28（10/31 修正計分、加入 Google 對照組） |
| **Proposal 最終版繳交** | **11/05** | 11/05 |
| Stage 4 | 11/12 | 11/01（11/05 修正） |
| Stage 5 | 11/19 | 12/10 網站完成；12/13 公開於 ooo-search.com |
| Stage 6 | 11/26 | 12/11 ChatGPT、Gemini 評分完成（DeepSeek 未測） |
| PPT 完稿 | 12/10 | 12/14 PPTX 初稿，之後修改成英文最終版；12/15 報告準備手冊 |
| **最終上台 Demo** | **12/17** | — |

> 完成當前 Stage 後請直接接著做下一個，不要拖延。

### Proposal 內容要求

1. Introduction：主題與動機
2. Search tricks：計分公式
3. System design：Class Diagram
4. Schedule：各 Stage 如何、何時完成
5. Challenges：需要用到、但不容易自學的技術

本文件的第 1、4、6 節可以直接當作 Proposal 的素材。

---

## 4. 各 Stage 目標、做法與負責人

### 4.0 Stage 0：專案骨架

| | |
|---|---|
| **負責人** | 温亮達 |
| **期限** | 10/22 |
| **目標** | 建好所有人共用的基礎，讓後續各 Stage 能同時開工 |
| **狀態** | ✅ 已完成（2026-10-20），報告見 [stage0-report.md](notes/stage-reports/stage0-report.md) |

**要做的事：**

1. [x] 建立 Maven 專案、`pom.xml`、`.gitignore`，以及第 6 節的 package 結構。
2. [x] 把 HW4、HW6 的 `Keyword`、`KeywordList`、`WebPage` 整理進 `model/`。
3. [x] **定好各層對外的介面**（見 [5.1](#51-介面先行)），並為每個介面寫一個回傳假資料的實作。
4. [x] 實作 `fetch/`：抓網頁（`PageFetcher`）與本機快取（`PageCache`）。
5. [x] 在 `data/` 放好關鍵字表、同義詞表的初版（Stage 1 已改為 `concepts.txt`＋自動產生的 `keywords.txt`）。
6. [x] 更新本 README 的執行方式。

與原計畫不同的地方：`SiteResult` 改放 `tree/`、`SearchResponse` 改放 `engine/`；`WebNode`／`WebTree` 的資料結構與 `SearchProvider` 介面在 Stage 0 先建立；先建立最小的 `web/OooSearchApplication`。原因見 Stage 0 報告。

### 4.1 Stage 1（30%+）：單一網頁排名

| | |
|---|---|
| **負責人** | 温亮達 |
| **期限** | 10/22 |
| **輸入** | 一組關鍵字（含權重）與一組網址 |
| **輸出** | 每個網址的名次、分數、各關鍵字出現次數 |
| **主要 package** | `fetch/`、`scoring/`、`cli/Stage1Main`、`cli/KeywordSeedAnalyzer` |
| **狀態** | ✅ 已完成（2026-10-20），報告見 [stage1-report.md](notes/stage-reports/stage1-report.md) |

**做法：**

1. 用 `PageFetcher` 抓取每個網址（自動使用快取）。
2. `TextExtractor` **用 Stack（HW5）跳過 `<script>`、`<style>`、`<nav>`、`<footer>` 等區塊**，只保留正文。
3. `WordCounter` 計算每個關鍵字（含所有同義詞）的出現次數：
   - `SynonymTable` 用 `HashMap` 把每種寫法對應到關鍵字（多對一）
   - **長的寫法先比對**，比對到的位置用 `boolean[]` 標記，避免「假面騎士OOO」裡的「OOO」被重複計算
   - 忽略大小寫、全形半形；英文寫法要求前後是字界（避免 Birth 比對到 Birthday）
4. `KeywordPageScorer` 計分，再依分數排序（2026-12-14 起加上長度正規化與標題加權）：
   ```
   S(p) = Σ 權重 × [ 正文次數 ÷ N(p) + 10 × 標題次數 ]
   N(p) = max(1, 0.25 + 0.75 × 正文字數 ÷ 9596)
   ```
   - **長度正規化**：比平均（9596 字，data/cache 2,097 頁的平均）長幾倍，正文分數就約略除以幾倍；比平均短的頁面不放大
   - **標題加權**：標題（`<title>` 或維基條目名）裡的關鍵字，一次算 10 次
   - 參數怎麼選、新舊對照與敏感度：[2026-12-14-scoring-report.md](notes/stage-reports/2026-12-14-scoring-report.md)

**關鍵字與權重：用維基百科統計，不憑感覺決定**

| 檔案 | 誰維護 | 內容 |
|---|---|---|
| `data/concepts.txt` | **人工** | 要收哪些關鍵字、每個關鍵字有哪些寫法（台版用語為主，日文、英文、簡體為其他寫法）、依據 |
| `data/keywords.txt` | **程式產生** | `權重 \| 關鍵字 \| 其他寫法`，由 `KeywordSeedAnalyzer` 計算，請勿手改 |

權重計算（明細見 `data/keyword-candidates/concept-weights.md`）：

1. 資料來源：日版維基「仮面ライダーオーズ/OOO」、台版維基「假面騎士OOO」＋「假面騎士OOO角色列表」；背景為其他 6 部作品的條目
2. 每個語言：`專屬程度 = OOO 頻率 / (OOO 頻率 + 背景平均頻率)`、`分數 = (1 + ln 次數) × 專屬程度 × 導言加權`
3. 兩語言分數各除以該語言最高分後取平均得 `s`，**`權重 = 1 + 4s`**

其他規則：
- アンク的顯示名稱用台版維基的「**安酷**」，「安卡」列為其他寫法
- **排除詞**（權重 0）：例如「安卡拉」，佔住比對位置但不加分
- 不收容易誤判的寫法：單獨的「Birth」、「變身」

**測試網址：** `data/stage1-urls.txt`，混合維基（參考）、萌娘百科、巴哈姆特、PTT、Fandom，以及兩個對照組（台版維基「假面騎士W」「安卡拉」）。

**實際結果（2026-12-14，新公式；括號是原公式 Σ(權重 × 次數) 的分數與名次）：**

| 名次 | 網頁 | 分數 |
|---|---|---|
| 1 | 台版維基（參考） | 989.8（2275.4，第 2） |
| 2 | 日版維基（13 萬字，正文分數 ÷ 10.7） | 818.3（7661.4，第 1） |
| 3 | Kamen Rider Wiki | 778.7（1669.0，第 3） |
| 4 | 萌娘百科（簡體） | 595.8（545.8，第 4） |
| 5 | 巴哈姆特心得文 | 552.5（464.5，第 5） |
| 6 | PTT 特攝板心得文 | 191.9（141.9，第 6） |
| 7 | 巴哈姆特動畫瘋資料庫 | 159.2（109.2，第 7） |
| 8 | 巴哈姆特心得文（內容很短，標題是「假面騎士OOO心得」） | 63.8（13.8，第 10） |
| 9 | 對照組：假面騎士W（只在正文客串） | 17.5（94.2，第 8） |
| 10 | 對照組：安卡拉 | 3.9（17.6，第 9） |

日版÷台版從 3.4 倍變成 0.83 倍；只在正文客串的「假面騎士W」被標題寫著 OOO 的短文超過。

**延伸（尚未完成）：**

- **多關鍵字比對**：從 HW3 的 Boyer-Moore 延伸到 **Aho-Corasick**（Trie 加 failure link），掃一次就能數完所有關鍵字與同義詞，並比較兩者效能。
- ~~**改良公式**：依頁面長度正規化、標題加權~~（2026-12-14 完成，見上方公式）。
- **比較**：HW6 是直接數原始 HTML（網址、標籤都會被算到），本專案改成只數正文。前後差異可以寫進報告。

### 4.2 Stage 2（50%+）：網站排名（多層搜尋）

| | |
|---|---|
| **負責人** | 廖若羽 |
| **期限** | 10/27 |
| **輸入** | 一組網站根網址與關鍵字 |
| **輸出** | 每個網站的名次、總分，以及子網頁樹狀結構（每個節點附關鍵字次數） |
| **主要 package** | `tree/`、`cli/Stage2Main` |
| **狀態** | ✅ 已完成（2026-10-24；10/31 修正計分，PR #1），報告見 [stage2-report.md](notes/stage-reports/stage2-report.md) |

**做法：**

1. 從根網址開始，**用 BFS（Queue）自動往下爬**，建出 `WebTree`。HW6 是手動 `addChild`，這裡改成自動。
2. 用 `HashSet` 記錄已造訪的網址，避免重複爬取或繞圈。
3. 限制深度（例如 2 層）與每層節點數。
4. 用 `LinkFilter` 過濾連結：**只保留同網域、和主題相關的頁面**，排除「登入」、「隨機頁面」、廣告等連結，不然樹會爆炸。
5. 每個節點用 Stage 1 的 `PageScorer` 計分，再**用後序走訪（HW6）**加總。
6. **深度衰減**：越深的節點權重越低，例如節點分數乘上 `0.5^深度`。

**根網址範例：** Kamen Rider Wiki 的 OOO 主頁、萌娘百科的 OOO 主頁、粉絲部落格首頁。

**輸出範例：**

```
萌娘百科：假面騎士OOO  (OOO:18, 映司:25, 安卡:20)
├── 火野映司  (OOO:10, 映司:40, 安卡:8)
├── 安卡  (OOO:6, 映司:12, 安卡:35)
├── 貪婪（怪人列表）
│   ├── 烏伐  (…)
│   └── 卡薩利  (…)
├── 核心硬幣  (…)
└── 劇場版：MOVIE大戰…  (…)
```

預期結果：專門的角色百科，整體分數會勝過只有一篇文章的部落格。

### 4.3 Stage 3（70%+）：只給關鍵字，自己找網站（Refine the Rank of Google）

| | |
|---|---|
| **負責人** | 劉又綺、鄭年芮（`SearchProvider` 介面已在 Stage 0 定好） |
| **期限** | 11/01 |
| **輸入** | 任何關鍵字，例如「假面騎士OOO」、「火野映司」、「安卡」，也包括「貓咪」這類和 OOO 沒有直接關係的詞 |
| **輸出** | 用 Stage 2 演算法重新排名的網站清單，並與 Google 原始排名比較 |
| **主要 package** | `search/`、`cli/Stage3Main` |
| **狀態** | ✅ 已完成（2026-10-28；10/31 修正計分並加入 Google 對照組，PR #1），報告見 [stage3-report.md](notes/stage-reports/stage3-report.md) |

> **2026-11-05 更新：查詢限定與查詢詞計分。** 為了讓任何查詢都回傳和 OOO 相關的內容：
> - `search/QueryScope`：送給維基與 DuckDuckGo 的查詢會加上「假面騎士OOO」（查詢已提到 OOO 時不加）；查詢詞的其他寫法來自 `data/query-synonyms.txt`（例如「貓咪｜貓、猫、ネコ」），每個查詢取前 2 種寫法搜尋。Google 快取仍用原始查詢，因為它是對照組。
> - `scoring/QueryAwarePageScorer`：單頁分數 `S_q(p) = S(p) × (0.1 + ln(1 + q(p)))`，S 是 OOO 分數，q 是查詢詞次數（2026-12-14 起 q 也算標題，標題一次算 10 次）。沒提到 OOO 的頁面為 0；沒提到查詢詞的 OOO 頁面只保留 10%（不設 0，爬蟲才會展開它的子頁面）。
> - 執行：`./mvnw compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.Stage3Main -Dexec.args="貓咪"`

**做法：分成「離線」與「線上」兩部分**

```
【離線、開發階段】Selenium + Chrome（非 headless，每次查詢之間隔幾秒）
   → 抓 Google 前 20～30 筆網址 → 存成 data/google_results.json
   → 用途：當作與 Google 原始排名比較的對照組

【線上、系統本身】SearchProvider 介面
   ├── DuckDuckGoProvider（不需要 key，用 Jsoup 就能解析）
   ├── MediaWikiProvider（維基、Fandom 的搜尋 API）
   └── CachedGoogleProvider（讀取上面存好的 json）
   → 合併結果、去除重複網址 → Stage 2 爬取並建樹 → 重新排名
```

**離線部分（Selenium 抓 Google）：**

- 只在開發期間手動執行幾次（挑 5～10 組關鍵字），之後都使用存好的檔案。
- **不使用 headless 模式**，比較不會被判定為機器人；跳出驗證碼時可以手動處理。
- 每次查詢之間 `Thread.sleep` 幾秒。Google 一頁只有 10 筆，需要翻頁（`start=10`、`start=20`…）。
- **不把 Selenium 放進線上系統**，原因：容易被驗證碼擋住、違反 Google 使用條款、網頁結構常變、速度慢，而且免費雲端平台跑不動 Chrome。

**線上部分（`SearchProvider` 介面）：**

```java
public interface SearchProvider {
    List<String> search(String query, int limit);
}
```

| 實作類別 | 從哪裡拿網址 | 說明 |
|---|---|---|
| `DuckDuckGoProvider` | `https://html.duckduckgo.com/html/?q=關鍵字` | DuckDuckGo 的純 HTML 版本，不需要 JS，用 Jsoup 就能解析。這是我們自己寫的 Java 類別，**不是瀏覽器** |
| `MediaWikiProvider` | 維基、Fandom 的官方搜尋 API，例如 `https://zh.wikipedia.org/w/api.php?action=query&list=search&srsearch=火野映司&format=json` | 免費、回傳 JSON、最穩定。只搜得到該網站自己的頁面 |
| `CachedGoogleProvider` | 讀取 `data/google_results.json` | 不會連到 Google，所以不會被擋 |

- `SearchAggregator` 呼叫所有 Provider，用 `LinkedHashSet` 合併結果並去除重複（同時保留順序）。
- 主程式只認得 `SearchProvider`，要新增來源只要寫一個新的類別即可（HW2 的介面與多型）。

**`DuckDuckGoProvider` 實作提醒：**

- 結果連結可能是轉址形式（`//duckduckgo.com/l/?uddg=...`），要取出 `uddg=` 後面的部分並做 URL decode。
- 結果的 CSS class（目前常見的是 `a.result__a`）請先用 F12 確認。
- 每次查詢間隔一兩秒，並搭配快取。

**比較重點（報告與 Demo 的核心）：**

| 網站 | Google 排名 | 我們的排名 | 我們的分數 |
|---|---|---|---|
| YouTube 影片 | 1 | 18 | 12 |
| 中文維基 OOO 條目 | 2 | 1 | 486 |
| 變身腰帶購物頁 | 3 | 25 | 3 |
| Kamen Rider Wiki 安卡 | 7 | 2 | 401 |

（數字為示意。）Google 排在前面的可能是影片或購物頁，但它們文字內容少，在我們的評分中會往下掉，資料完整的百科則會往上升。實際結果見 [stage3 報告](notes/stage-reports/stage3-report.md) 與 `data/results/stage3-results.csv`；和 Google 的 NDCG@10 盲評見 [evaluation/ndcg-results.md](evaluation/ndcg-results.md)（5 個查詢平均 0.828 對 0.510）。

### 4.4 Stage 4（80%+）：語意分析與關鍵字擴充

| | |
|---|---|
| **負責人** | 蔡妙青 |
| **期限** | 11/12 |
| **輸入** | Stage 3 抓回的網頁與原始關鍵字 |
| **輸出** | 擴充後的關鍵字集合，以及用它再跑一次 Stage 3 的結果 |
| **主要 package** | `semantic/`、`cli/Stage4Main` |
| **狀態** | ✅ 已完成（2026-11-01，PR #2；11/05 修正；12/10 加入專屬程度篩選），報告見 [stage4-report.md](notes/stage-reports/stage4-report.md) |

**做法：**

1. **斷詞**：用 HanLP 或 jieba-analysis（實際用 jieba-analysis）。**一定要加自訂詞典**，否則「塔托巴組合」、「鴻上集團」這類專有名詞會被切錯。
   - 替代方案：不斷詞，改用 **n-gram 搭配 `HashMap` 計數**，更貼近資料結構課的內容。
2. **過濾停用詞**：「的」、「是」、「劇中」等，詞表放在 `data/stopwords.txt`。
3. **找出相關詞**：自己實作詞頻、TF-IDF、共現次數，用 `HashMap` 計數、`PriorityQueue` 取 Top-K。
   - 延伸：把共現關係建成 **Graph（鄰接表）**，依邊的權重挑出擴充詞。
4. 把高相關的詞以**較低權重**加入關鍵字集合，再回到 Stage 3 搜尋一次。

**可能擴充出的詞：** 塔托巴組合、鴻上集團、伊達明（Birth）、後藤慎太郎、欲望、紫色硬幣、鴻上光生。

**避免偏題：** 例如「假面騎士W」常和 OOO 一起出現在劇場版中，可能把結果帶往別的作品。要設定相關度門檻，並限制迭代次數。

**2026-11-05 修正（已實作）：** 擴充改從段落摘要（見 4.5）挑出的段落找詞；關鍵字表所有寫法加入 jieba 詞典（「假面騎士」不再被切開）；DF 改用所有爬到的網頁計算，壓低「使用」「發出」這類泛用詞；剔除碎片、標點、日文助詞碎片與 `data/expansion-excludes.txt` 中的其他作品與泛用詞；權重 = 1 + 1.5 × 相關度；前 2 個新擴充詞加上「假面騎士OOO」再搜尋並重新排名，最多 2 輪（由 `engine/RealSearchEngine` 控制）。搜尋「貓咪」時擴充出「外科、貪吃、進化、天才、斬碎」與「暹罗、シャム、暹羅貓、压力、シャムネコ」（第 3、13 集的貓 Yummy）。當時的限制：搜尋「核心硬幣」只擴充出泛用詞「聲稱」。12/10 已加入專屬程度篩選（`data/background-terms.tsv`），找不到夠好的詞就不擴充；2026-12-14 搜尋「貓咪」的擴充詞是「外科、シャム」（第 13 集的標題）。執行：`cli/Stage4Main`，結果在 `data/results/stage4-results.csv`。

### 4.5 Stage 5（90%+）：上線

| | |
|---|---|
| **負責人** | 劉又綺、鄭年芮（程式組完成後支援） |
| **期限** | 11/19 |
| **主要 package** | `web/`、`src/main/resources/static/` |
| **狀態** | ✅ 已完成（網站 PR #3，2026-12-10；2026-12-13 公開於 https://ooo-search.com），報告見 [stage5-report.md](notes/stage-reports/stage5-report.md) 與 12/10、12/13、12/14 各報告 |

**做法：**

- 用 **Spring Boot** 建後端，架構與 HW4 Bonus 的 BMI 專案相同（controller／service）。
- Controller 只呼叫 `engine/` 的 `SearchEngine`，不直接碰底層的類別。
- 網站名稱「OOO 資料搜尋器」。

**頁面功能：**

- 使用者輸入任何關鍵字，例如「安卡 結局」、「貓咪」
- 每個結果以卡片呈現「為什麼相關」：段落、標籤、圖片、跳到該章節的連結（見下方）
- 顯示排名、分數、各關鍵字次數
- 可展開的網站樹狀結構
- 「系統自動擴充的關鍵字」區塊

**後來加上的功能（12/10–12/14）：** 多人排隊與合併相同查詢、LRU 結果快取、搜尋中可以取消、時間上限 30 秒／1 分鐘、1–5 顆星相關度、等待時播變身影片與進度、成功時播必殺技影片、失敗時播動畫並說明原因、攔截惡意與無意義的輸入、任意詞接回 OOO（分類樹、聯想詞）、中英文介面切換。詳見 [12/10](notes/stage-reports/2026-12-10-report.md)、[12/13](notes/stage-reports/2026-12-13-report.md)、[12/14](notes/stage-reports/2026-12-14-web-report.md) 各報告。

**為什麼相關：段落摘要、標籤與圖片（2026-11-05 已實作）**

實際結果（搜尋「貓咪」）：[docs/proposal/search-cards-cat.png](docs/proposal/search-cards-cat.png)；執行 `./mvnw compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.SearchMain -Dexec.args="貓咪"`，段落存到 `data/results/passages.csv`。

排名只說「哪個網頁最相關」，沒說「為什麼」。搜尋「貓咪」時第 1 名是 OOO 角色列表，使用者只看標題會不知道它和貓的關係。所以每個結果附上網頁中同時和查詢詞與 OOO 相關的段落，標出這段在講誰，並盡量附上圖片：

```
1. 中文維基：假面騎士OOO角色列表                    網站總分 6430
   為什麼相關：[卡佳里] [貓系]
   ┌ 主要角色 › 貪婪 › 卡佳里                       [卡佳里的圖片]
   │ 「…貓系幹部。下半身不完全，代表色是黃色…」          來源：Kamen Rider Wiki
   └ 前往這一段 →
```

| 步驟 | 做法 | 類別（`snippet/`，程式組負責） |
|---|---|---|
| 1. 切段落 | 以表格列、清單項目、段落為單位；用 **Stack** 記錄所在的章節標題路徑與錨點 | `PassageExtractor` |
| 2. 段落計分 | 段落必須含查詢詞；分數 `P_q(t) = (0.1 + ln(1 + q(t)) × cov(t)) × (1 + Σ w(k) × c(k, t))`（cov：多個查詢詞時段落提到的比例）；用 **PriorityQueue** 從整棵網站樹取前 3 段，相同內容只留一段，「熊貓」這類誤中用排除詞濾掉 | `PassageRanker` |
| 3. 標籤 | 段落中出現的 OOO 關鍵字，加上章節標題；各組合（塔托巴、獅虎豹…）要加進 `data/concepts.txt` | `PassageRanker` |
| 4. 圖片 | 依序：同段落／同章節的圖片（略過小於 100px 的圖示）→ 用關鍵字表的英文寫法查 Kamen Rider Wiki（Fandom）的代表圖（例如 Kazari）→ Fandom 檔案搜尋；都沒有就不顯示 | `ImageFinder` |

- 段落資料放在 `model/Passage`（文字、章節路徑、錨點網址、分數、標籤、圖片網址與來源）。
- 段落直接從網站樹各節點的網頁 HTML 切出，**不修改共用的 `PageResult`、`SiteResult`**；只在 `engine/SearchResponse` 加上每個網站的段落（修改前會先在群組告知）。
- 圖片只用原網址顯示並標示來源，不下載、不重新上傳。
- Stage 5 負責顯示：查詢詞與 OOO 關鍵字以螢光標示，旁邊列出標籤與圖片。
- 完整說明見 Proposal 2.5 節。

**部署（免費）：** 原本考慮 Render 免費方案或本機加 Cloudflare Tunnel，實際採用後者：2026-12-13 起公開於 https://ooo-search.com（步驟見[第 7 節](#對外公開httpsooo-searchcom2026-12-13)）。

**Demo 保險：** 網頁快取（`data/cache/`）讓系統在網路或來源網站出問題時，仍能用快取資料正常展示。

### 4.6 Stage 6（100%+）：與 LLM 比較

| | |
|---|---|
| **負責人** | 劉又綺、鄭年芮 |
| **期限** | 11/26 |
| **主要位置** | `llm/`（`PromptBuilder`）、`evaluation/` |
| **狀態** | 🟡 大致完成：ChatGPT、Gemini 各 30 筆回答已評分（2026-12-10～12-11）；DeepSeek 未測；評分由 AI 輔助，尚未經第二位組員複核。報告見 [stage6-report.md](notes/stage-reports/stage6-report.md) |

**做法：**

1. **包成 prompt（RAG 的概念）**：把段落摘要（見 4.5）挑出的相關段落連同來源網址放進 prompt，例如「根據以下檢索結果，說明安卡和映司的關係與結局」，讓 LLM 根據我們的檢索結果回答。
2. **對照組**：直接問 ChatGPT、Gemini、DeepSeek 同一個問題，不提供我們的資料。
3. **比較項目**：
   - 正確性：核心硬幣的種類與顏色、角色關係有沒有講錯
   - 有沒有附來源
   - 中文譯名是否正確
4. 設計 10～20 個問題，人工評分做成表格。

**不花錢的方式：** 在已訂閱的網頁介面手動提問。若需要自動化，使用 Gemini API 的免費額度。

**預期結論：** 純 LLM 在細節上常出錯，加上我們的檢索結果後準確度提升。

**實際結果（15 題，`evaluation/scoring-sheet.csv`）：**

| 模型・問法 | 正確性 0–2 | 附來源 0–1 | 譯名 0–1 | 總分 0–4 |
|---|---|---|---|---|
| ChatGPT 直接問 | 2.00 | 0.00 | 1.00 | 3.00 |
| ChatGPT＋我們的檢索 | 1.07 | 1.00 | 0.87 | 2.93 |
| Gemini 直接問 | 2.00 | 0.00 | 1.00 | 3.00 |
| Gemini＋我們的檢索 | 1.20 | 1.00 | 0.87 | 3.07 |

和預期不同：直接問就答對了，但沒有附來源；附上檢索結果後每題都有出處，但段落被截斷或沒命中重點，正確性反而下降。結論是 LLM 擅長回答，我們擅長提供可查證的證據。評分由 AI 輔助、尚未經第二位組員複核；DeepSeek 未測。

### 4.7 Stage 與 package 對照

| Stage | 負責人 | 主要 package |
|---|---|---|
| 0 | 温亮達 | `model/`、`fetch/`、`engine/`（介面） |
| 1 | 温亮達 | `scoring/` |
| 2 | 廖若羽 | `tree/` |
| 3 | 劉又綺、鄭年芮 | `search/` |
| 4 | 蔡妙青 | `semantic/` |
| 5 | 劉又綺、鄭年芮 | `web/`、`resources/static/` |
| 6 | 劉又綺、鄭年芮 | `llm/`、`evaluation/` |

### 4.8 課堂作業對照

| 作業 | 學到的內容 | 用在哪裡 | 延伸 |
|---|---|---|---|
| HW2 繼承、泛型、例外處理 | interface、`try-catch` | Stage 3 的 `SearchProvider` 介面與多種實作；網路錯誤統一處理 | 多個來源合併並去除重複 |
| HW3 WordCounter、Boyer-Moore | 字串搜尋 | Stage 1 計算關鍵字次數；攔截攻擊字串 | Aho-Corasick 多關鍵字比對（未完成） |
| HW4 KeywordList、Maven、Spring Boot | 有序串列、`Σ(count × weight)`、MVC | Stage 1 計分；Stage 5 網站 | 標題加權、長度正規化（2026-12-14 完成） |
| HW5 Stack 檢查 HTML 標籤 | Stack | Stage 1、2 抽取正文 | 用 Stack 跳過 `<script>`、`<style>`、`<nav>` |
| HW6 WebTree、後序走訪 | 樹、後序走訪 | Stage 2 核心 | BFS 自動建樹、`HashSet` 記錄已造訪網址、深度衰減 |
| 後續課程（Heap、Hash、Graph） | — | Stage 3 用 `PriorityQueue` 取 Top-K；Stage 4 用 `HashMap` 算詞頻 | 共現關係建成 Graph |

---

## 5. 協作方式

### 5.1 介面先行

各 Stage 是一層接一層的，如果每個人都要等上一個 Stage 寫完才能動工，時程一定會塞車。所以 **Stage 0 會先定好每一層對外的介面，並附上回傳假資料的實作**：

```java
// Stage 1 提供：分數 + 各關鍵字次數
public interface PageScorer {
    PageResult score(WebPage page, KeywordList keywords);
}

// Stage 2 提供：每個網站的總分與 WebTree
public interface SiteRanker {
    List<SiteResult> rank(List<String> rootUrls, KeywordList keywords);
}

// Stage 3 提供
public interface SearchProvider {
    List<String> search(String query, int limit);
}

// Stage 4 提供
public interface KeywordExpander {
    KeywordList expand(List<WebPage> pages, KeywordList original);
}

// Stage 5 只呼叫這一個：排名、樹、擴充出的關鍵字
public interface SearchEngine {
    SearchResponse search(String query);
}
```

**例子：** 廖若羽寫 Stage 2 時，可以先用一個「每頁都回傳 10 分」的假 `PageScorer`，不必等 Stage 1 完成。真正的實作寫好後換上去即可，Stage 2 的程式不用改。

#### 目前的假實作

這些假實作都**不連網路**，回傳固定格式的資料：

| 介面 | 位置 | 假實作 | 假實作的行為 | 誰會換成真的 |
|---|---|---|---|---|
| `PageScorer` | `scoring/` | `FakePageScorer` | 每頁 10 分，每個關鍵字次數為 0 | Stage 1 |
| `SiteRanker` | `tree/` | `FakeSiteRanker` | 每個根網址一棵單節點樹、10 分，依輸入順序排名 | Stage 2 |
| `SearchProvider` | `search/` | `FakeSearchProvider` | 回傳 `https://example.com/ooo/1`…（最多 5 個） | Stage 3 |
| `KeywordExpander` | `semantic/` | `FakeKeywordExpander` | 不擴充，原封不動回傳原關鍵字 | Stage 4 |
| `SearchEngine` | `engine/` | `FakeSearchEngine` | 用上面的假實作組出完整結果，擴充詞固定為「塔托巴組合」「鴻上集團」 | 程式組整合 |

#### 如何把假實作換成真的

1. 在同一個 package 新增一個實作同一介面的類別，例如 `scoring/KeywordPageScorer implements PageScorer`。
2. 把使用端的 `new FakePageScorer()` 改成 `new KeywordPageScorer()`。其他程式**不需要修改**，因為它們只認得介面。
3. **保留 `FakeXxx`**，不要刪除。其他人的測試可能還在用它，也可以拿來離線 Demo。

**修改共用介面前，請先在群組告知所有人。**

> **2026-11-05：** `SearchEngine` 介面沒變，新增正式實作 `engine/RealSearchEngine`（`RealSearchEngine.createDefault()`）。`SearchResponse` 新增 `getPassages(根網址)`，回傳該網站「為什麼相關」的段落（`model/Passage`：摘要、章節路徑、章節連結、標籤、圖片）；舊建構子保留，`FakeSearchEngine` 第一個結果附一段示範段落。`PageResult`、`SiteResult` 沒有修改。

### 5.2 依賴方向

```
web → engine → semantic → snippet → search → tree → scoring → fetch → model
```

- **下層不能 import 上層。** 例如 `scoring/` 不可以 import `tree/`。
- **只有 `web/` 可以使用 Spring。** 其他 package 都是純 Java，可以單獨測試，也能用 `cli/` 單獨 Demo。

### 5.3 Git 流程

1. **`main` 必須隨時能編譯、能執行。** 不要直接 push 到 `main`。
2. 每個 Stage 開自己的分支，命名方式為 `stage<N>/<描述>`，例如：
   - `stage0/skeleton`
   - `stage1/page-ranking`
   - `stage2/site-tree`
3. 完成後發 **Pull Request**，至少一位組員看過才能 merge。審查時順便確認有沒有改到別人負責的 package。
4. 要修改別人負責的 package，**先跟負責人說**。
5. 開始工作前先 `git pull`，減少衝突。

> **實際情況：** Stage 2–5 依這個流程用 PR 合併（PR #1、#2、#3、#5、#7；PR #4、#6 沒有合併）。12 月收尾階段的修改多直接提交到 `main`，提交前都先跑完全部測試。

### 5.4 共用資料

- 關鍵字、同義詞、種子網址、停用詞都放在 `data/` 的文字檔，**不要寫死在程式裡**。
- 要增減關鍵字或寫法，請改 `data/concepts.txt` 後執行 `KeywordSeedAnalyzer`，不要直接改 `data/keywords.txt`。
- 爬下來的網頁存在 `data/cache/`（不上傳 Git）。每個人都可以重建自己的快取，開發時也不用一直重新爬取。

### 5.5 Stage 報告

**每完成一個 Stage，負責人要在 [notes/stage-reports/](notes/stage-reports/) 寫一份報告**，檔名為 `stageN-report.md`（例如 `stage1-report.md`），跟該 Stage 最後一個 Pull Request 一起提交。

請複製 [TEMPLATE.md](notes/stage-reports/TEMPLATE.md) 來寫，內容包括：

1. 這個 Stage 做了什麼
2. 如何完成（類別、資料結構與演算法、使用的套件）
3. **是否與原始計畫相同**；如果不同，做了哪些更改、原因，以及**改動日期**
4. 執行結果與測試
5. 遇到的問題與解法
6. 未完成事項，以及給下一個 Stage 的交接說明

這些報告可以直接當作 Proposal、PPT 與期末報告的素材。

---

## 6. Repo 架構

### 原則：依「功能」分 package，不依「Stage」分

後面的 Stage 會用到前面的程式（Stage 2 用 Stage 1 的計分，Stage 3 用 Stage 2 的建樹）。如果開 `stage1/`、`stage2/` 資料夾，最後容易變成每個人各複製一份、各改各的。所以整個專案**只有一個 Maven 專案**，依功能分 package，每個 package 對應一位負責人。

### 目錄結構

```
dsa-final-project-group16/
├── pom.xml                      # Maven 設定：Spring Boot、Jsoup、jieba-analysis、Gson、Jackson、Selenium、JUnit
├── mvnw, mvnw.cmd, .mvn/        # Maven Wrapper，不用另外安裝 Maven
├── README.md                    # 本文件
├── start-tunnel.ps1             # 開 Cloudflare Tunnel（ooo-search.com，見第 7 節）
├── warm-up-site.ps1             # Demo 前預熱網站的搜尋結果（見第 7 節）
├── .gitignore
├── .gitattributes               # 固定 mvnw／mvnw.cmd 的換行格式
│
├── docs/                        # 要繳交的文件
│   ├── proposal/                # Proposal（md、docx、pdf）
│   ├── diagrams/                # Class Diagram（class-diagram.md）、搜尋流程圖
│   ├── images/                  # README 用圖片
│   └── presentation/            # 簡報產生器 build_deck.py、期末報告準備手冊.pdf、截圖（.pptx 不進 git）
│
├── notes/                       # 會議紀錄、討論
│   └── stage-reports/           # 各 Stage 與 12 月各次修改的報告（見 5.5）
│
├── data/                        # 非程式的資料，大家共用
│   ├── concepts.txt             # 概念表（人工）：關鍵字與其他寫法
│   ├── keywords.txt             # 關鍵字表（程式產生）：權重 | 關鍵字 | 其他寫法
│   ├── keyword-candidates/      # 候選關鍵字清單與權重計算明細（KeywordSeedAnalyzer 產生）
│   ├── query-synonyms.txt       # 查詢詞的其他寫法（貓咪｜貓、猫、ネコ…）
│   ├── stage1-urls.txt          # Stage 1 測試網址（stage2-urls.txt、seed-urls.txt 是 Stage 2 的根網址）
│   ├── stopwords.txt            # Stage 4 停用詞（另有 expansion-excludes.txt、background-terms.tsv）
│   ├── demo-queries.txt         # Demo 前預熱的查詢
│   ├── google_results.json      # Selenium 抓到的 Google 對照組
│   ├── results/                 # 各 Stage 的執行結果（CSV）
│   └── cache/                   # 網頁快取（不上傳 Git）
│
├── evaluation/                  # Stage 6 問題集、prompt、評分表；NDCG@10 盲評資料與結果
│
└── src/
    ├── main/java/com/group16/ooosearch/
    │   ├── model/       Keyword, KeywordList, WebPage, PageResult, Passage, SourceQuality
    │   ├── fetch/       PageFetcher, PageCache, TextExtractor, MediaWikiClient, UrlCanonicalizer
    │   ├── scoring/     PageScorer, KeywordPageScorer, QueryAwarePageScorer, WordCounter, BoyerMoore,
    │   │                SynonymTable, TextNormalizer
    │   ├── tree/        WebNode, WebTree, SiteResult, SiteRanker, RealSiteRanker, SiteCrawler, LinkFilter
    │   ├── search/      SearchProvider, DuckDuckGoProvider, MediaWikiProvider, CachedGoogleProvider,
    │   │                SearchAggregator, CandidateFinder, GoogleScraper（離線 Selenium）,
    │   │                QueryScope, InputGuard, QueryBridge, QuestionParser, TaxonBridge,
    │   │                RelatedTerms, SpellingSuggester, QueryTranslator, WikidataTranslator
    │   ├── semantic/    KeywordExpander, SemanticKeywordExpander, Tokenizer, TfIdfAnalyzer, BackgroundTerms
    │   ├── snippet/     PassageExtractor, PassageRanker, ImageFinder（段落摘要與圖片）
    │   ├── engine/      SearchEngine, SearchResponse, RealSearchEngine（串起所有 Stage 的總入口）
    │   ├── web/         OooSearchApplication, MediaConfig, controller/, service/, dto/
    │   ├── llm/         PromptBuilder
    │   └── cli/         Stage1Main–Stage4Main, Stage6Main, SearchMain, WarmUpMain, NdcgEvaluator,
    │                    KeywordSeedAnalyzer, ScoringCompare 等離線工具
    │   （各介面的 Fake 假實作都保留，見 5.1）
    │
    ├── main/resources/
    │   ├── application.properties
    │   ├── static/      index.html、CSS、JS（前端；i18n.js 中英文切換、cutscene.js 影片）
    │   └── music/、henshin/、super-kick/、bomb/、logo/   # 影音素材（不進 git，見第 7 節）
    │
    └── test/java/com/group16/ooosearch/   # JUnit 測試，結構與 main 對應
```

### 各 package 說明

| package | 內容 |
|---|---|
| `model/` | 資料類別，不依賴其他 package。由 HW4、HW6 的類別整理而來。用到 `WebTree` 的 `SiteResult`、`SearchResponse` 分別放在 `tree/`、`engine/`，以維持依賴方向 |
| `fetch/` | 抓網頁、快取、抽取正文（用 Stack 跳過非正文區塊） |
| `scoring/` | 文字正規化、同義詞表、關鍵字計數（長的寫法優先）、單頁計分 |
| `tree/` | BFS 爬取子頁面、連結過濾、建樹、後序走訪計分、網站排名 |
| `search/` | 各種搜尋來源與合併；查詢理解（攔截攻擊與亂打、emoji 與集數轉換、問句拆詞、錯字建議、Wikidata 翻譯與分類樹）；`GoogleScraper` 是離線執行的 Selenium 程式 |
| `semantic/` | 斷詞、TF-IDF、共現分析、關鍵字擴充 |
| `snippet/` | 從網站樹的網頁切出段落（Stack 記錄章節路徑）、挑出和查詢詞與 OOO 都相關的前 3 段（PriorityQueue）、標籤與圖片 |
| `engine/` | 把 Stage 1–4 串成一次完整的搜尋，Stage 5 只透過它呼叫 |
| `web/` | Spring Boot 的進入點、controller、service（排隊、合併相同查詢、LRU 結果快取、取消）、影音素材設定（`MediaConfig`） |
| `llm/` | 把檢索結果組成 prompt |
| `cli/` | 每個 Stage 各自的命令列 Demo，方便單獨展示與測試 |

### `.gitignore`

主要內容（完整見 [.gitignore](.gitignore)）：

- 建置輸出與 IDE：`target/`、`*.class`、`.idea/`、`.vscode/`、`*.iml`
- 網頁快取：`data/cache/`（每個人自己重建）
- 機密：`.env`（Cloudflare Tunnel 的 token）
- 個人作業：`notes/homeworks/`（檔名含學號）
- 版權不屬於本組的素材：`src/main/resources/` 下的 `music/`、`henshin/`、`super-kick/`、`bomb/`、`logo/`，`static/finisher-media/`，素材打包檔 `ooo-media-resources.zip`，以及內含影片的簡報 `docs/presentation/*.pptx` 與 `docs/presentation/build/`

> `notes/homeworks/` 是個人作業（檔名含學號），列在 `.gitignore`，只留在自己的電腦。2026-12-15 起不再由 git 追蹤（之前的提交歷史裡仍有這些檔案）。

---

## 7. 開發環境與執行方式

### 需要安裝

- **JDK 21 以上**（`pom.xml` 設定 `java.version` 為 21）
- **不需要安裝 Maven**：專案內附 Maven Wrapper（`mvnw`、`mvnw.cmd`），第一次執行時會自動下載 Maven 與所有套件，需要網路
- Google Chrome（只有執行離線的 `GoogleScraper` 時才需要）

### 常用指令

所有指令都要在**專案根目錄**執行（程式會從 `data/` 讀取檔案）。

| 用途 | PowerShell／cmd | Git Bash／macOS／Linux |
|---|---|---|
| 編譯並執行所有測試 | `.\mvnw.cmd test` | `./mvnw test` |
| 執行 Stage 1 Demo | `.\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.Stage1Main"` | `./mvnw compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.Stage1Main` |
| 完整搜尋（排名、擴充、段落與圖片） | `.\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.SearchMain" "-Dexec.args=貓咪"` | `./mvnw compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.SearchMain -Dexec.args="貓咪"` |
| 重新產生關鍵字表（修改 `concepts.txt` 後） | `.\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.KeywordSeedAnalyzer"` | `./mvnw compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.KeywordSeedAnalyzer` |
| Demo 前預熱（依序搜尋 `data/demo-queries.txt`，網頁存進快取） | `.\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.WarmUpMain"` | `./mvnw compile exec:java -Dexec.mainClass=com.group16.ooosearch.cli.WarmUpMain` |
| 產生 NDCG 盲評表／計算 NDCG@10（Proposal 2.6） | `... "-Dexec.mainClass=com.group16.ooosearch.cli.NdcgEvaluator" "-Dexec.args=sheet"`（填完分數後改 `score`） | `... -Dexec.mainClass=com.group16.ooosearch.cli.NdcgEvaluator -Dexec.args=sheet` |
| 重新產生背景詞頻表 `data/background-terms.tsv`（擴充詞專屬程度用） | `... "-Dexec.mainClass=com.group16.ooosearch.cli.BackgroundTermsBuilder"` | `... -Dexec.mainClass=com.group16.ooosearch.cli.BackgroundTermsBuilder` |
| 啟動網站，開啟 http://localhost:8080 | `.\mvnw.cmd spring-boot:run` | `./mvnw spring-boot:run` |
| 打包成 jar（輸出到 `target/`） | `.\mvnw.cmd package` | `./mvnw package` |

- 執行其他 Stage 的 Demo 時，把 `Stage1Main` 換成 `Stage2Main` 等即可。
- `exec:java` 不會自動編譯，所以前面要加 `compile`。
- 網站按 `Ctrl+C` 停止。第一次搜尋新詞約需 20 秒～1 分鐘，網頁會顯示排隊位置與進度。使用者可選的時間上限是 30 秒或 1 分鐘（伺服器最多接受 60 秒，預設值在 `application.properties` 的 `ooo.search.time-budget-seconds`），超過就先顯示已抓到的結果並標示「結果可能不完整」。同一時間只跑一個搜尋，其他人排隊（最多 8 個），同一個查詢只會跑一次；所以 2026-12-14 起把上限從 5 分鐘降到 1 分鐘，不讓單一查詢佔住太久。
- **中文變成亂碼**：在 cmd 先執行 `chcp 65001` 切換成 UTF-8。

### 網站素材：音樂、影片、logo（不進 git）

背景音樂、變身／必殺技／爆炸影片、標題 logo 與組合卡片圖的版權屬於東映等權利人，所以列在 `.gitignore`，`git clone` 下來時這些資料夾是空的。素材打包放在 Google 雲端硬碟：

**下載：[ooo-media-resources.zip](https://drive.google.com/file/d/1sqFo2dCoRTJIl_o_ZSQ2exvHF4LNSp4g/view?usp=sharing)**（約 154 MB）。只供本組課堂 Demo 使用，請勿再散布。

| 資料夾（解壓後位置） | 內容 | 少了它時 |
|---|---|---|
| `src/main/resources/music/` | 背景音樂 | 不放音樂，右下角音樂按鈕自動隱藏 |
| `src/main/resources/henshin/henshin-by-form/` | 搜尋等待時播的變身影片（14 支） | 不播影片，結果直接顯示 |
| `src/main/resources/super-kick/` | 搜尋成功時的必殺技影片 | 同上 |
| `src/main/resources/bomb/` | 搜尋失敗時的爆炸影片 | 同上 |
| `src/main/resources/logo/` | 標題 logo、組合與騎士卡片圖 | 標題改顯示文字，卡片沒有圖 |

**使用方式：**

1. 打開上面的連結，下載 `ooo-media-resources.zip`。檔案較大，Google 會說「無法掃描病毒」，按「仍要下載」。沒有權限時按「要求存取權」。
2. 把 zip 放到**專案根目錄**（有 `pom.xml` 的那一層），在那裡執行：
   ```powershell
   Expand-Archive .\ooo-media-resources.zip -DestinationPath . -Force
   ```
   zip 裡的路徑已經是 `src/main/resources/...`，會直接放到正確位置。用檔案總管的「解壓縮全部」也可以，但目的地要選專案根目錄，並刪掉 Windows 自動多加的 `\ooo-media-resources` 那一層。
3. 確認 `src/main/resources/` 底下有 `music/`、`henshin/`、`super-kick/`、`bomb/`、`logo/`，然後重新啟動網站（`.\mvnw.cmd spring-boot:run`）。打開 http://localhost:8080 會先出現「進入網站」的入口畫面並播放音樂，搜尋時會播變身影片。
4. 解壓後可以刪掉 zip；留在專案根目錄也不會進 git（已列在 `.gitignore`）。

- 資料夾與檔名不要改：程式依檔名找檔案，組合卡片的 `data-henshin` 也對應 `henshin-by-form/` 的檔名（去掉編號）。
- 要換素材時，把檔案放進上面的資料夾後重新打包 zip，上傳覆蓋雲端硬碟上的舊檔。檔名規則見 [media report 第 6 節](notes/stage-reports/2026-12-10-media-report.md)。

### 對外公開：https://ooo-search.com（2026-12-13）

網站跑在 Demo 電腦上，透過 Cloudflare Tunnel 對外公開。`cloudflared` 從這台電腦主動連到 Cloudflare，訪客連 `https://ooo-search.com` 時，Cloudflare 再把請求從這條連線送回這台電腦的 `localhost:8080`。不用設定路由器，學校網路也能用；HTTPS 憑證由 Cloudflare 處理。**只有在下面兩個視窗都開著時網站才連得到**，其他時間會顯示 Cloudflare 的錯誤頁。

| 步驟 | 指令（PowerShell） |
|---|---|
| 第一次：安裝 cloudflared | `winget install --id Cloudflare.cloudflared`（裝完重開終端機） |
| 第一次：放 token | 在專案根目錄建立 `.env`，內容一行 `TUNNEL_TOKEN=<通道 token>`（`.env` 在 `.gitignore` 裡，不會進 git） |
| 視窗 1：啟動網站 | `.\mvnw.cmd spring-boot:run` |
| 視窗 2：開通道 | `powershell -ExecutionPolicy Bypass -File .\start-tunnel.ps1`（從 `.env` 讀 token，不會印在畫面上） |
| 視窗 3：預熱網站 | `powershell -ExecutionPolicy Bypass -File .\warm-up-site.ps1`（透過網站依序搜尋首頁卡片與 `data/demo-queries.txt`，Demo 時點卡片馬上有結果；加 `-CardsOnly` 只搜首頁卡片。**每次重開網站都要再跑一次，Demo 查詢才會在快取裡**。首頁卡片的結果另外存在 `data/result-cache/`，網站會自己讀回、超過 3 天自動重搜（2026-12-17）） |
| 結束 | 兩個視窗各按 `Ctrl+C` |

- **通道 token**（只放在本機 `.env`）在 Cloudflare 後台 → Zero Trust → 網路功能 → Tunnels → `ooo-search` 的「Tunnel 令牌」。拿到 token 的人就能讓 `ooo-search.com` 指向他的電腦，**不要貼到群組或放進 git**；外洩時在同一頁按「輪換 Token」。
- **換電腦**：那台電腦要能跑網站（JDK 21 以上、`git clone`），並照上一節「網站素材」下載解壓素材，再複製快取 `data/cache/`（或先跑 `WarmUpMain` 預熱），在那台電腦建立自己的 `.env`，再執行上面兩個視窗。**兩台不要同時開通道**，Cloudflare 會把訪客隨機分給兩台。
- 網址轉送設定（`ooo-search.com` → `http://localhost:8080`）存在 Cloudflare 後台的「路由」，不在電腦上。服務 URL 必須是 `http`，填成 `https` 會變成 502。
- Demo 前：電腦接電源並關閉睡眠；網站啟動後跑 `warm-up-site.ps1` 預熱 Demo 查詢（`WarmUpMain` 只預熱網頁快取）。首頁卡片的結果存在 `data/result-cache/`，重開網站會讀回，超過 3 天自動重搜；想讓卡片立刻重搜（例如改了計分方式），刪掉這個資料夾再重開網站。在教室的網路試一次。萬一通道開不起來，直接投影 `http://localhost:8080`。

### 預期輸出

執行 Stage 1 Demo 會抓取 `data/stage1-urls.txt` 的網址（第一次需要網路，之後使用 `data/cache/` 的快取），印出排名與各網頁的關鍵字次數，並把結果存到 `data/results/stage1-results.csv`：

```
===== 排名 =====
名次	分數	原公式（名次）	正文字數	N(p)	標題分	說明
1	989.8	2275.4（2）	27780	2.42	5.0	台版維基（參考）
2	818.3	7661.4（1）	133262	10.67	10.0	日版維基（參考）
...
4	595.8	545.8（4）	6987	1.00	5.0	萌娘百科（簡體）
...

===== 各網頁關鍵字次數（只列出現過的） =====
...
6. PTT特攝板心得文：假面騎士OOO 8、安酷 5、貪婪 1、火野映司 18
```

可以用參數指定其他檔案：`Stage1Main [網址檔] [關鍵字檔]`，例如 `"-Dexec.args=data/my-urls.txt"`。

---

## 8. 風險與注意事項

### 8.1 爬蟲

- **萌娘百科有較嚴格的反爬蟲機制**，用 Jsoup 直接抓可能會被擋。以中文維基、Fandom 為主要來源，並盡量使用 MediaWiki API（`action=parse`）取得內容，比解析 HTML 穩定。
- 爬取時設定 User-Agent、每次請求間隔一段時間，並優先使用快取，避免被封鎖。
- 一定要限制爬取深度與數量。

### 8.2 搜尋來源

- 不要讓系統依賴 Google。Google 結果只當作離線取得的對照組。
- DuckDuckGo 的 HTML 結構可能改變。`MediaWikiProvider` 和 `data/seed-urls.txt` 是備案。

### 8.3 Demo 當天

- 事先用 Demo 要用的關鍵字跑一次，讓快取裡有完整資料。
- 網路或來源網站出問題時，系統改用快取資料展示。
- 網站跑在 Demo 電腦上：接電源、關閉睡眠，開網站、開通道、跑 `warm-up-site.ps1` 預熱（步驟見第 7 節，檢查清單見報告準備手冊第 8 章）；萬一通道連不上，直接投影 `http://localhost:8080`。
- Demo 結束後到 Cloudflare 後台輪換通道 token（`.env` 有給過組員）。

### 8.4 時程與分工

- Stage 2 只有 5 天（10/22 → 10/27），可以直接從 HW6 的程式改起。
- Stage 3 要等 Stage 2，而工作組 11/1 前還要寫 Proposal。`SearchProvider` 介面與 `FakeSiteRanker` 已在 Stage 0 完成，工作組可以先用假資料開發，不必等 Stage 2。
- Stage 3、5、6 和 PPT 集中在同兩位組員身上。**程式組在 Stage 4 完成後（11/12）支援 Stage 5**，PPT 與上台報告也要盡早指定負責人。
- **結果：** 前四個 Stage 都比期限早完成；Stage 5、6 延到 12 月，由全組一起完成；簡報初稿由温亮達製作，上台分五段（見第 3 節）。

### 8.5 使用 AI 工具

課程的 HW1 Bonus 要求記錄 prompt，並重視「用 AI 學習讀懂程式與除錯」，而不是直接產生程式碼。開發時請確保自己理解負責的程式碼，Demo 與報告時才講得清楚。

---

## 9. 進度追蹤

### 各資料夾的 TODO

每個資料夾都有一份 `TODO.md`，寫明負責人、期限、要建立的檔案與待辦事項。**完成一項就在該檔案打勾**，隨程式一起 commit。

| 負責人 | 要看的 TODO |
|---|---|
| 温亮達 | [model](src/main/java/com/group16/ooosearch/model/TODO.md)、[fetch](src/main/java/com/group16/ooosearch/fetch/TODO.md)、[scoring](src/main/java/com/group16/ooosearch/scoring/TODO.md)、[engine](src/main/java/com/group16/ooosearch/engine/TODO.md)、[snippet](src/main/java/com/group16/ooosearch/snippet/TODO.md)（段落摘要與圖片）、[diagrams](docs/diagrams/TODO.md)、[presentation](docs/presentation/TODO.md) |
| 廖若羽 | [tree](src/main/java/com/group16/ooosearch/tree/TODO.md)、[search](src/main/java/com/group16/ooosearch/search/TODO.md)（`SearchProvider` 介面） |
| 蔡妙青 | [semantic](src/main/java/com/group16/ooosearch/semantic/TODO.md) |
| 劉又綺、鄭年芮 | [proposal](docs/proposal/TODO.md)、[search](src/main/java/com/group16/ooosearch/search/TODO.md)、[web](src/main/java/com/group16/ooosearch/web/TODO.md)、[resources](src/main/resources/TODO.md)、[llm](src/main/java/com/group16/ooosearch/llm/TODO.md)、[evaluation](evaluation/TODO.md) |
| 所有人 | [cli](src/main/java/com/group16/ooosearch/cli/TODO.md)、[data](data/TODO.md)、[test](src/test/java/com/group16/ooosearch/TODO.md) |

根目錄的 `pom.xml` 與 Maven Wrapper（`mvnw`、`mvnw.cmd`）已在 Stage 0 建立。

### 整體里程碑

> 每完成一個 Stage，除了打勾，也要在 `notes/stage-reports/` 提交該 Stage 的報告（見 [5.5](#55-stage-報告)）。

- [x] 專案資料夾結構與各資料夾的 TODO
- [x] `.gitignore`
- [x] Stage 0：`pom.xml`、介面、假資料實作（2026-10-20）
- [x] Stage 1：單一網頁排名（2026-10-20）
- [x] Proposal 主題介紹（10/22）
- [x] Stage 2：網站排名（樹狀結構）（2026-10-24 初版；2026-10-31 修正計分，PR #1）
- [x] Stage 3：自主搜尋網址並重新排名（2026-10-28 初版；2026-10-31 修正計分並加入 Google 對照組，PR #1）
- [x] Proposal 最終版（11/05，[docs/proposal/](docs/proposal/)）
- [x] Stage 4：語意分析與關鍵字擴充（2026-11-01 初版，PR #2；2026-11-05 修正）
- [x] 正式版 `SearchEngine`：`RealSearchEngine`，把 Stage 1–4 與段落摘要串起來（2026-11-05）
- [x] 段落摘要與圖片：結果頁說明「為什麼相關」（2026-11-05）
- [x] Stage 5：網站上線（網站 PR #3；2026-12-13 透過 Cloudflare Tunnel 公開於 https://ooo-search.com）
- [x] 計分改良：長度正規化＋標題加權（2026-12-14，[報告](notes/stage-reports/2026-12-14-scoring-report.md)）
- [x] Stage 6：與 LLM 比較（ChatGPT、Gemini 各 30 筆已評分，2026-12-11；DeepSeek 未測，評分待第二位組員複核）
- [x] PPT 完稿（2026-12-14：由 `docs/presentation/build_deck.py` 產生 PPTX 初稿，上傳 Google Slides 後修改成英文最終版，見 [docs/presentation/](docs/presentation/TODO.md)）
- [x] 報告準備手冊（2026-12-15，[期末報告準備手冊.pdf](docs/presentation/期末報告準備手冊.pdf)：專案總覽、各段重點、英文講稿與中文對照、Demo 流程）
- [ ] 最終 Demo（12/17）
- [ ] 上台分工：温亮達負責 01 主題與動機、06 分工與時程與 Demo；Part A–D 待其他四位組員認領

### 目前狀態（2026-12-15）

| Stage | 負責人 | 期限 | 狀態 | 報告 |
|---|---|---|---|---|
| 0、1 | 温亮達 | 10/22 | 已完成（10/20） | [stage0](notes/stage-reports/stage0-report.md)、[stage1](notes/stage-reports/stage1-report.md) |
| 2 | 廖若羽 | 10/27 | 已完成（10/31 修正） | [stage2](notes/stage-reports/stage2-report.md) |
| 3 | 劉又綺、鄭年芮 | 11/01 | 已完成（10/31 修正；12/10 補 NDCG 工具；12/13 完成盲評；12/14 改用新計分公式後 NDCG@10 平均 0.828 對 Google 0.510，5 題全贏，評分者為 AI，見報告第 9 節） | [stage3](notes/stage-reports/stage3-report.md) |
| 4 | 蔡妙青 | 11/12 | 已完成（12/10 加入專屬程度篩選） | [stage4](notes/stage-reports/stage4-report.md) |
| 正式版 SearchEngine、段落摘要與圖片 | 温亮達 | 11/16 | 已完成（11/05） | Proposal 2.4、2.5 節 |
| 5 | 劉又綺、鄭年芮 | 11/19 | 網站完成（PR #3）；12/13 透過 Cloudflare Tunnel 公開於 https://ooo-search.com（見 [第 7 節](#對外公開httpsooo-searchcom2026-12-13)） | [stage5](notes/stage-reports/stage5-report.md) |
| 6 | 劉又綺、鄭年芮 | 11/26 | 大致完成（ChatGPT、Gemini 各 30 筆回答已評分，12/10–12/11；DeepSeek 未測；評分待第二位組員複核） | [stage6](notes/stage-reports/stage6-report.md) |
| 任意輸入強化、UI 改版、必殺技、惡意與無關輸入的攔截與橋接、搜不到時改找聯想詞 | — | — | 已完成（12/10） | [2026-12-10-report](notes/stage-reports/2026-12-10-report.md) |
| 背景音樂、搜尋動畫影片、進度側欄、logo 與組合圖卡（素材不進 git） | 温亮達 | — | 已完成（12/10） | [2026-12-10-media-report](notes/stage-reports/2026-12-10-media-report.md) |
| 關閉 PR #6（星星相關度搬到 main）、NDCG@10 盲評、網站上線 https://ooo-search.com、素材打包到雲端硬碟 | 温亮達 | — | 已完成（12/13） | [2026-12-13-report](notes/stage-reports/2026-12-13-report.md) |
| 期末簡報重做（取代 PR #7 的版本）；Class Diagram；各資料夾 TODO 打勾 | 温亮達 | — | 已完成（12/14） | [docs/diagrams/class-diagram.md](docs/diagrams/class-diagram.md) |
| 搜尋中可以取消（按鈕、Esc，伺服器端也會停）；修正超級塔托巴、蛇龜鱷圖卡搜尋失敗 | 温亮達 | — | 已完成（12/14） | [2026-12-14-web-report](notes/stage-reports/2026-12-14-web-report.md) |
| 計分改良：長度正規化＋標題加權；Stage 1–4 結果、NDCG@10、簡報重新產生 | 温亮達 | — | 已完成（12/14） | [2026-12-14-scoring-report](notes/stage-reports/2026-12-14-scoring-report.md) |
| Demo 多人使用：時間上限最多 1 分鐘（伺服器也限制）、聯想詞重搜只重搜 1 個詞；必殺技影片洗牌輪播（三支都播過才重洗）；CSS／JS 加版本號避免手機用舊檔；右上角中英文切換（只翻介面，伺服器的進度與說明維持中文，`static/i18n.js`） | 温亮達 | — | 已完成（12/14） | [2026-12-14-web-report](notes/stage-reports/2026-12-14-web-report.md) |
| 期末簡報改成 PPTX（範例「貓咪」、可上傳 Google Slides）；網站預熱腳本 `warm-up-site.ps1`；必殺技影片整段播完（預載＋放寬卡住判斷）；亂打偵測加「罕見相鄰兩字母」規則 | 温亮達 | — | 已完成（12/14） | [2026-12-14-wrapup-report](notes/stage-reports/2026-12-14-wrapup-report.md) |
| 報告準備手冊：專案總覽、Part A–D 重點與可能被問的問題、英文講稿與中文對照、Demo 流程 | 温亮達 | — | 已完成（12/15） | [期末報告準備手冊.pdf](docs/presentation/期末報告準備手冊.pdf) |
| 首頁卡片的搜尋結果存到硬碟（`data/result-cache/`，`web/service/ResultStore`）：網站重開後讀回，超過 3 天自動在背景重搜；Demo 查詢仍用 `warm-up-site.ps1` 預熱 | 温亮達 | — | 已完成（12/17） | [2026-12-17-multilingual-report](notes/stage-reports/2026-12-17-multilingual-report.md) 第 6 節 |
| 支援多語言輸入：中英文以外的查詢（韓文、俄文、日文假名…）先用 Wikidata 翻成中文再搜尋，翻不出來才說明；搜尋框旁加「輸入語言」選單（預設自動判斷，可指定日、韓、俄、法、德、西、英文） | 温亮達 | — | 已完成（12/17） | [2026-12-17-multilingual-report](notes/stage-reports/2026-12-17-multilingual-report.md) |

全部 434 個測試通過（`./mvnw test`，2026-12-17），其中 230 個是「隨便輸入」測試（`RobustQueryTest`）。

**待處理：**

- **Demo（12/17）**：Demo 電腦開網站、開通道、跑 `warm-up-site.ps1`，並在教室網路試一次（第 7 節、報告準備手冊第 8 章）；結束後到 Cloudflare 後台輪換通道 token。
- **上台分工**：Part A–D 待組員認領；各段重點與講稿見[報告準備手冊](docs/presentation/期末報告準備手冊.pdf)。
- **Stage 6**：DeepSeek 未測（擬沿用 ChatGPT、Gemini 的結果，待組員確認）；評分待第二位組員複核。
- **NDCG@10 盲評**：已由兩個 AI 評分代理完成（2026-12-13，見 [stage3 報告第 9 節](notes/stage-reports/stage3-report.md)）；2026-12-14 改用新計分公式後重新計算：我們 0.828、Google 0.510，5 個查詢全贏（[計分改良報告](notes/stage-reports/2026-12-14-scoring-report.md)）。組員可複核：改 `evaluation/ndcg-rating-sheet.csv` 的分數後重新執行 `score`。
- **已知限制**：
  - 標籤為「核心硬幣」的段落都拿到同一張代表圖；標籤必須有英文寫法才查得到 Fandom 圖。
  - 亂打偵測會誤判 kowalczyk 這類罕見拼法。
  - Aho-Corasick 多關鍵字比對沒有做。
- **計分改良**：長度正規化＋標題加權已完成（2026-12-14）；Proposal 2.6 的對數詞頻 × 涵蓋度沒有採用（長度正規化已處理長頁面占便宜的問題）。
