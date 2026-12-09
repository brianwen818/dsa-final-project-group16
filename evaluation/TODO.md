# evaluation/ — Stage 6 評估資料

- **Stage**：6
- **負責人**：劉又綺、鄭年芮
- **期限**：11/26

## 要完成的工作

- [x] 設計 10～20 個問題（核心硬幣種類與顏色、角色關係、中文譯名…）
- [ ] 對照組：直接問 ChatGPT、Gemini、DeepSeek，記錄回答
- [ ] 實驗組：用 `PromptBuilder` 加入檢索結果後提問，記錄回答
- [ ] 人工評分表：正確性、有沒有附來源、譯名是否正確
- [ ] （選做）Python 腳本畫圖、統計


## 評測進度

- [x] 已產生 15 題 Baseline 與 15 題 RAG Prompt，及 `all-prompts.md`（固定資料 commit `3ef417c`）。
- 檢索非空率 12/15（80%），Q01、Q03、Q05 為 0 段；保留原始結果，不排除零檢索題。
- 正式實測回答已評分 30/90 筆（ChatGPT Baseline 15/15、RAG 15/15；Gemini 0/30、DeepSeek 0/30）。採 ChatGPT 輔助評分，待組員複核。全模型完成前不勾選總項目。
