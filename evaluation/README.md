# Stage 6 評估說明（與 LLM 比較）

## 1. 產生 Prompt

單題快速產生（以 Q02「貓咪」為例，會沿用已建立的快取）：

    .\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.Stage6Main" "-Dexec.args=Q02"

一次產生全部 15 題（輸出到 evaluation/prompts/）：

    .\mvnw.cmd compile exec:java "-Dexec.mainClass=com.group16.ooosearch.cli.Stage6Main"

## 2. 進行比較（不花錢方式）

1. 開啟 ChatGPT、Gemini、DeepSeek 網頁介面（每題建議開新對話避免上下文干擾）。
2. 對照組（Pure_LLM）：複製 evaluation/prompts/QXX-baseline.txt 提問。
3. 實驗組（OOO_RAG）：複製 evaluation/prompts/QXX-rag.txt 提問。
4. 依下方評分標準將結果填入 evaluation/scoring-sheet.csv。

## 3. 人工評分標準（滿分 4 分）

| 項目 | 欄位 | 給分標準 |
|---|---|---|
| 正確性 | accuracy_0_to_2 | 2 = 核心細節全對；1 = 部分正確或遺漏關鍵細節；0 = 嚴重錯誤或幻覺 |
| 有無附來源 | has_source_0_to_1 | 1 = 有附上可驗證的來源網址；0 = 未附來源或捏造網址 |
| 中文譯名正確性 | tw_terminology_0_to_1 | 1 = 符合台灣繁體慣用譯名（如安酷/安卡、核心硬幣、貪婪）；0 = 出現亂譯或明顯錯譯 |