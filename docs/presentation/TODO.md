# presentation/

- **負責人**：簡報初稿 温亮達；上台分五段：温亮達負責 01 主題與動機、06 分工與時程與 Demo，Part A–D 待其他四位組員認領
- **期限**：PPT 完稿 12/10；上台 Demo **12/17**（報告 6 分鐘＋Demo 6 分鐘）

- [ ] 組員認領 Part A–D（A：02 前半、B：02 後半、C：03 Evaluation、D：04 部署＋05 挑戰）
- [x] 最終版：PPTX 初稿上傳 Google Slides 後，修改成英文版 `OOO Search Engine Final Presentation EN.pptx`（18 頁＋3 頁附錄，第 17 頁「Demo!!!」、第 18 頁 QR code；`.pptx` 不進 git）
- [x] 報告準備手冊 `期末報告準備手冊.pdf`（2026-12-15）：專案總覽、Part A–D 重點與可能被問的問題、英文講稿與中文對照、Demo 6 分鐘流程與檢查清單。對應英文最終版，取代下面 PPTX 初稿講稿裡的【建議講者】
- [x] 簡報改成 PPTX（2026-12-14，取代 HTML 版）：`OOO搜尋引擎_期末簡報.pptx`，主簡報 17 頁＋附錄 A（資料結構）、B（歡迎挑戰）、C（類別圖）；每頁都有講稿（備忘稿），開頭標建議講者與秒數
  - 聽眾：資管系大一、大二、外系同學、教授與助教，預設不認識假面騎士 → 用語口語、每頁少字；類別名稱等技術細節放在講稿的「補充，被問到再講」
  - 產生：在 repo 根目錄執行 `py docs/presentation/build_deck.py`（需要 `pip install python-pptx`）。改內容請改這支腳本再重新產生；秒數依講稿字數自動估算（每秒 4.5 字）
  - 結構：01 主題與動機 → 02 一次搜尋的流程（範例「貓咪」；Q3、Q1、Q2 在第 5、6、7 頁）→ 03 Evaluation（Google：「安卡」實例＋NDCG；LLM：第 8 題實例，照實呈現「答得出來但沒有出處」）→ 04 部署 → 05 挑戰 → 06 分工與時程 → 07 Demo
  - 建議講者（依各自負責的 Stage，每人一段連續的頁面）：劉又綺 1–4、鄭年芮 5–7、蔡妙青 8–10、廖若羽 11–12、温亮達 13–17＋Demo 操作
  - 數字都取自實際執行：「貓咪」的候選網址數、擴充詞與排名是 `cli/SearchMain` 2026-12-14 的輸出；`shots/cat-best.png` 是本機網站截圖（隱藏圖片）；「安卡」的兩邊前 5 名與分數來自 `data/google_results.json`、`evaluation/ndcg-*.csv`
  - `.pptx` 內含影片、`build/` 是影片封面與含官方圖片的截圖，都不進 git；影片、logo 讀 `src/main/resources/`（下載見 README「網站素材」），沒有素材時該處改放文字
  - **上傳 Google Slides 時嵌入的影片會消失**：第 2 頁（`henshin/henshin-by-form/01-Tatoba.mp4`）與第 10 頁（`super-kick/kick.mp4`）要把影片上傳雲端硬碟後，用「插入 → 影片 → Google 雲端硬碟」放回（講稿裡也有寫）
  - 待組員確認：第 16 頁分工表第三欄依 git 紀錄整理，GitHub 帳號對應到哪位組員是推測的；Stage 6 分數是 AI 輔助評分、尚未複核
- [ ] 上台前把講稿讀過一次並計時（講稿估計約 5 分 50 秒；開場現場搜「貓咪」約 20 秒）
- [ ] Demo 前準備：重開網站後執行 `powershell -ExecutionPolicy Bypass -File .\warm-up-site.ps1`（首頁卡片＋`data/demo-queries.txt`，約 10–20 分鐘；只要卡片加 `-CardsOnly`，約 6 分鐘，第二次跑全部命中快取約 10 秒）；執行 `start-tunnel.ps1` 開啟通道，在教室網路測試 https://ooo-search.com
