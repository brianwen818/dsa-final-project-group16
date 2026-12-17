/*
 * 介面的中英文切換（2026-12-14）。
 *   - 只翻譯介面文字（按鈕、說明、狀態列、影片進度欄、必殺技說明卡、結果卡片的標籤）。
 *     搜尋詞、組合名稱、網頁段落，以及伺服器回傳的進度步驟與查詢說明維持原文。
 *   - HTML 用 data-i18n（文字）、data-i18n-html（含標籤的字典內容）、data-i18n-placeholder、
 *     data-i18n-aria-label 標記；JS 用 I18n.t("key", { 變數 })。
 *   - 選擇存在 localStorage，重新整理也記得；切換時其他模組用 I18n.onChange 重畫自己的文字。
 * 這個檔案要比其他 JS 先載入（index.html）。
 */
const I18n = (() => {
  const KEY = "ooo-lang";

  const zh = {
    "page.title": "OOO 資料搜尋器 — 假面騎士OOO 搜尋引擎",
    "lang.toggle": "EN",
    "lang.toggleLabel": "Switch to English",
    "skip": "跳到搜尋結果",
    "brand.logoAlt": "假面騎士OOO",
    "brand.title": "資料搜尋器",
    "brand.subtitle": "輸入任何詞或問題，找出和《假面騎士OOO》最相關的段落，並說明為什麼相關",
    "search.formLabel": "搜尋假面騎士OOO 資料",
    "search.label": "關鍵字或問題（中文、英文；其他語言會自動翻譯）",
    "search.placeholder": "例如：貓咪、安卡 結局、安卡最後怎麼了？",
    "search.button": "搜尋",
    "search.cancel": "取消",
    "lang.label": "輸入語言",
    "lang.auto": "自動判斷",
    "budget.label": "搜尋時間上限",
    "budget.30": "30 秒",
    "budget.60": "1 分鐘",
    "budget.help": "<strong class=\"budget-warn\">⚠ 搜尋觸及上限時，結果可能不完整</strong>（時間到就先顯示已經找到的網站；抓到的網頁會保留，同一個詞再搜一次通常就完整了）",
    "search.help": "支援多個詞、問句與錯字建議；搜尋過的詞會馬上出現結果。",
    "quick.label": "試試看",
    "notes.label": "查詢說明",
    "expanded.title": "系統自動擴充的關鍵字",
    "results.label": "搜尋結果",
    "combo.title": "OOO 的組合與騎士",
    "combo.hint": "點一張卡片，直接搜尋那個組合或騎士",
    "combo.search": "搜尋{name}",
    "footer": "Data Structure Final Project Group 16 — 假面騎士OOO 搜尋引擎",

    "time.min": "{n} 分鐘",
    "time.sec": "{n} 秒",
    "status.cancelled": "已取消搜尋「{query}」。可以修改關鍵字後重新搜尋。",
    "status.searching": "正在搜尋「{query}」…（按「取消」或 Esc 可以停止）",
    "status.httpFail": "搜尋失敗（HTTP {status}），請稍後再試。",
    "status.fromCache": "（來自快取）",
    "status.elapsed": "（耗時 {s} 秒）",
    "status.franchise": "；{n} 個網站和假面騎士相關",
    "status.summary": "搜尋「{query}」：{scored} 個網站和 OOO 相關{franchise}，共檢查 {total} 個網站 {cache}",
    "status.tooSlow": "搜尋時間太長，請稍後再試一次（已抓到的網頁會保留，下次比較快）。",
    "status.offline": "無法連線至伺服器，請確認網站是否正在執行。",
    "status.queued": "排隊中：前面還有 {n} 個查詢，輪到時會自動開始。",
    "status.running": "正在搜尋「{query}」，已經 {s} 秒（時間上限 {limit}）。",
    "error.TOO_LONG": "查詢太長了，請縮短到 100 個字以內",
    "error.BUSY": "目前搜尋的人太多了，請稍後再試",
    "error.INVALID_QUERY": "請輸入搜尋關鍵字（例如：貓咪、核心硬幣、安卡 結局）",
    "error.SEARCH_FAILED": "搜尋時發生錯誤，請換個關鍵字或稍後再試",

    "notes.didYouMean": "你是不是要找：",
    "expanded.weight": "權重 {w}",
    "results.emptyHint": "可以試試上面的建議，",
    "results.empty": "找不到同時和「{query}」與《假面騎士OOO》相關的網頁。{hint}或換個寫法（例如角色名、日文名）再搜尋。",
    "card.stars": "相關度 {n} 顆星（滿分 5 顆）",
    "card.score": "網站總分 {score}",
    "card.unratable": "無法評分",
    "card.kwCounts": "各關鍵字次數：",
    "card.tree": "展開網站樹狀結構",
    "card.franchise": "和假面騎士有關的網站",
    "card.source": "出處：",
    "card.related": "搜不到，換個方式找",
    "card.bridge": "不過，你可能會想知道",
    "card.best": "最相關的回答",
    "card.gotoSection": "前往這一段",
    "card.imageSource": "來源：",
    "card.treeMeta": "單頁分 {page} / 累積總分 {total}",

    "cut.label": "搜尋動畫",
    "cut.unmute": "🔇 點一下開聲音",
    "cut.skip": "跳過 ▶▶",
    "cut.panel": "搜尋進度",
    "cut.cancel": "✕ 取消搜尋",
    "cut.timer": "⏱ 已經 {s} 秒・時間上限 {limit}",
    "cut.total": "⏱ 共 {s} 秒",
    "cut.searching": "搜尋中…",
    "cut.queued": "排隊中：前面還有 {n} 個查詢",
    "cut.foundWait": "✔ 找到了！變身完成後出招",
    "cut.failWait": "✖ 搜尋結束，變身完成後揭曉",
    "cut.foundGo": "✔ 出招！影片結束就看到結果",
    "cut.failGo": "✖ 搜尋失敗",
    "reason.label": "原因：",
    "reason.NO_RESULTS": "找不到同時和這個查詢與 OOO 相關的段落",
    "reason.TYPO": "找不到相關段落，可能是錯字或不同譯名（說明卡有建議）",
    "reason.BUSY": "排隊搜尋的人太多",
    "reason.ERROR": "搜尋時發生錯誤，或等太久了",
    "reason.franchise": "；下方有和假面騎士有關的網站",
    "reason.bridge": "；下方有從 OOO 的主題「慾望」接過來的內容",

    "fin.label": "必殺技",
    "fin.aria": "必殺技：{name}",
    "fin.retry": "換個關鍵字",
    "fin.close": "關閉",
    "fin.franchise": "{explain} 不過，找到和假面騎士有關的網站，關掉這張卡片後就在下方。",
    "fin.bridge": "{explain} 不過，關掉這張卡片後，下面有一段從 OOO 的主題「慾望」接過來的內容。",
    "move.UNSUPPORTED_LANGUAGE.name": "翻譯封印飛踢",
    "move.UNSUPPORTED_LANGUAGE.shout": "這個詞翻不過來！",
    "move.UNSUPPORTED_LANGUAGE.explain": "中英文以外的查詢會先用 Wikidata 翻成中文再搜尋，但這個詞找不到對應的中文（也可能是暫時連不上 Wikidata）。換成中文或英文試試，或改成單一個名詞。",
    "move.NO_LETTERS.name": "雜訊粉碎斬",
    "move.NO_LETTERS.shout": "全是符號，看招！",
    "move.NO_LETTERS.explain": "查詢裡只有符號、表情符號或數字，沒有可以搜尋的文字。",
    "move.NO_RESULTS.name": "空白硬幣重拳",
    "move.NO_RESULTS.shout": "找遍了也沒有！",
    "move.NO_RESULTS.explain": "找不到同時和這個查詢與《假面騎士OOO》相關的段落。試試角色名、道具名，或換個說法。",
    "move.TYPO.name": "錯字矯正光束",
    "move.TYPO.shout": "錯字，修正！",
    "move.TYPO.explain": "找不到相關段落，可能是打錯字或用了不同譯名。試試下面的建議：",
    "move.TOO_LONG.name": "重力壓縮波",
    "move.TOO_LONG.shout": "太長了，壓縮！",
    "move.TOO_LONG.explain": "查詢超過 100 個字。請縮短成幾個關鍵詞，或一句短問題。",
    "move.ATTACK.name": "防禦結界",
    "move.ATTACK.shout": "攻擊字串，反彈！",
    "move.ATTACK.explain": "偵測到網頁攻擊字串（例如 HTML、SQL 注入、路徑穿越）。這段文字沒有被送去搜尋，也不會在網頁上執行。想查 OOO 的資料，請直接輸入關鍵字。",
    "move.INJECTION.name": "指令反彈盾",
    "move.INJECTION.shout": "想改我的指令？反彈！",
    "move.INJECTION.explain": "偵測到要求忽略指示的文字（提示詞注入）。搜尋引擎只會把輸入當成要查的詞，不會照著執行，所以這次沒有送出搜尋。",
    "move.PROFANITY.name": "冷靜一下",
    "move.PROFANITY.shout": "深呼吸……",
    "move.PROFANITY.explain": "這個詞不會拿去搜尋。換個關鍵字吧，例如角色名、道具名，或直接問一個問題。",
    "move.BOPOMOFO.name": "選字提醒光",
    "move.BOPOMOFO.shout": "還沒選字喔！",
    "move.BOPOMOFO.explain": "只有注音符號，看起來還沒選字。選好字再搜尋一次吧。",
    "move.GIBBERISH.name": "雜訊粉碎斬",
    "move.GIBBERISH.shout": "亂打的吧，看招！",
    "move.GIBBERISH.explain": "這看起來是隨手亂打的字（鍵盤連續按鍵或同一個字一直重複），所以沒有花一兩分鐘去搜尋。",
    "move.BUSY.name": "能量充電中",
    "move.BUSY.shout": "能量不足……",
    "move.BUSY.explain": "目前排隊搜尋的人太多，騎士正在充電。請過幾秒再試一次。",
    "move.ERROR.name": "能量充電中",
    "move.ERROR.shout": "出了點狀況……",
    "move.ERROR.explain": "搜尋時發生錯誤或等太久。請稍後再試一次，已經抓到的網頁會保留，下次會比較快。",

    "bgm.on": "♪ 音樂：開",
    "bgm.off": "♪ 音樂：關",
    "bgm.turnOff": "關掉背景音樂",
    "bgm.turnOn": "打開背景音樂",
    "gate.label": "進入網站",
    "gate.title": "OOO 資料搜尋器",
    "gate.text": "瀏覽器要先點一下才能播放音樂",
    "gate.enter": "▶ 進入網站（開啟音樂）",
    "gate.quiet": "不開音樂進入",
  };

  const en = {
    "page.title": "OOO Data Search — Kamen Rider OOO Search Engine",
    "lang.toggle": "中文",
    "lang.toggleLabel": "切換成中文",
    "skip": "Skip to results",
    "brand.logoAlt": "Kamen Rider OOO",
    "brand.title": "Data Search",
    "brand.subtitle": "Type any word or question to find the passages most related to Kamen Rider OOO, with an explanation of why",
    "search.formLabel": "Search Kamen Rider OOO data",
    "search.label": "Keyword or question (Chinese, English; other languages are translated)",
    "search.placeholder": "e.g. Who is Ankh?, Ankh ending, 貓咪",
    "search.button": "Search",
    "search.cancel": "Cancel",
    "lang.label": "Input language",
    "lang.auto": "Auto-detect",
    "budget.label": "Time limit",
    "budget.30": "30 sec",
    "budget.60": "1 min",
    "budget.help": "<strong class=\"budget-warn\">⚠ Results may be incomplete when the time limit is reached</strong> (sites found so far are shown first; fetched pages are kept, so searching the same word again is usually complete)",
    "search.help": "Supports multiple words, questions and typo suggestions; words searched before show results instantly.",
    "quick.label": "Try",
    "notes.label": "How the query was understood",
    "expanded.title": "Keywords added by the system",
    "results.label": "Search results",
    "combo.title": "OOO Combos and Riders",
    "combo.hint": "Click a card to search that combo or rider",
    "combo.search": "Search {name}",
    "footer": "Data Structure Final Project Group 16 — Kamen Rider OOO Search Engine",

    "time.min": "{n} min",
    "time.sec": "{n} sec",
    "status.cancelled": "Search for “{query}” cancelled. You can edit the keyword and search again.",
    "status.searching": "Searching for “{query}”… (press Cancel or Esc to stop)",
    "status.httpFail": "Search failed (HTTP {status}). Please try again later.",
    "status.fromCache": "(from cache)",
    "status.elapsed": "(took {s} s)",
    "status.franchise": "; {n} sites about Kamen Rider",
    "status.summary": "“{query}”: {scored} sites related to OOO{franchise}, {total} sites checked {cache}",
    "status.tooSlow": "The search took too long. Please try again (fetched pages are kept, so it will be faster).",
    "status.offline": "Cannot reach the server. Please check that the site is running.",
    "status.queued": "Queued: {n} searches ahead of yours. It will start automatically.",
    "status.running": "Searching for “{query}”: {s} s so far (time limit {limit}).",
    "error.TOO_LONG": "The query is too long. Please keep it under 100 characters.",
    "error.BUSY": "Too many people are searching right now. Please try again later.",
    "error.INVALID_QUERY": "Please enter a keyword (e.g. Ankh, Core Medal, 貓咪).",
    "error.SEARCH_FAILED": "Something went wrong. Please try another keyword or try again later.",

    "notes.didYouMean": "Did you mean: ",
    "expanded.weight": "weight {w}",
    "results.emptyHint": "Try the suggestions above. ",
    "results.empty": "No pages related to both “{query}” and Kamen Rider OOO. {hint}You can also try another spelling (e.g. a character name or the Japanese name).",
    "card.stars": "Relevance: {n} of 5 stars",
    "card.score": "Site score {score}",
    "card.unratable": "Not scorable",
    "card.kwCounts": "Keyword counts: ",
    "card.tree": "Show site tree",
    "card.franchise": "Sites about Kamen Rider",
    "card.source": "From: ",
    "card.related": "Not found directly — searched another way",
    "card.bridge": "You might also want to know",
    "card.best": "Best answers",
    "card.gotoSection": "Go to this section",
    "card.imageSource": "Image: ",
    "card.treeMeta": "page {page} / subtree total {total}",

    "cut.label": "Search animation",
    "cut.unmute": "🔇 Tap to turn on sound",
    "cut.skip": "Skip ▶▶",
    "cut.panel": "Search progress",
    "cut.cancel": "✕ Cancel search",
    "cut.timer": "⏱ {s} s elapsed · time limit {limit}",
    "cut.total": "⏱ {s} s in total",
    "cut.searching": "Searching…",
    "cut.queued": "Queued: {n} searches ahead",
    "cut.foundWait": "✔ Found it! Finisher after the transformation",
    "cut.failWait": "✖ Search finished; result after the transformation",
    "cut.foundGo": "✔ Finisher! Results appear when the video ends",
    "cut.failGo": "✖ Search failed",
    "reason.label": "Reason: ",
    "reason.NO_RESULTS": "no passage is related to both this query and OOO",
    "reason.TYPO": "no related passage — maybe a typo or a different translation (suggestions on the card)",
    "reason.BUSY": "too many searches in the queue",
    "reason.ERROR": "an error occurred, or it took too long",
    "reason.franchise": "; sites about Kamen Rider are shown below",
    "reason.bridge": "; a passage linked through OOO's theme “desire” is shown below",

    "fin.label": "Finisher",
    "fin.aria": "Finisher: {name}",
    "fin.retry": "Try another keyword",
    "fin.close": "Close",
    "fin.franchise": "{explain} However, sites about Kamen Rider were found; close this card to see them below.",
    "fin.bridge": "{explain} However, after you close this card there is a passage linked through OOO's theme, “desire”.",
    "move.UNSUPPORTED_LANGUAGE.name": "Translation Seal Kick",
    "move.UNSUPPORTED_LANGUAGE.shout": "Can't translate that!",
    "move.UNSUPPORTED_LANGUAGE.explain": "Queries in languages other than Chinese and English are translated into Chinese through Wikidata first, but no Chinese name was found for this one (or Wikidata could not be reached). Try Chinese or English, or a single noun.",
    "move.NO_LETTERS.name": "Noise Crusher Slash",
    "move.NO_LETTERS.shout": "Nothing but symbols!",
    "move.NO_LETTERS.explain": "The query has only symbols, emoji or numbers — no text to search for.",
    "move.NO_RESULTS.name": "Blank Medal Punch",
    "move.NO_RESULTS.shout": "Searched everywhere, nothing!",
    "move.NO_RESULTS.explain": "No passage is related to both this query and Kamen Rider OOO. Try a character name, an item name, or different wording.",
    "move.TYPO.name": "Typo Correction Beam",
    "move.TYPO.shout": "Typo, corrected!",
    "move.TYPO.explain": "No related passages. It may be a typo or a different translation. Try these suggestions:",
    "move.TOO_LONG.name": "Gravity Compression Wave",
    "move.TOO_LONG.shout": "Too long, compress!",
    "move.TOO_LONG.explain": "The query is longer than 100 characters. Shorten it to a few keywords or one short question.",
    "move.ATTACK.name": "Defense Barrier",
    "move.ATTACK.shout": "Attack string, deflected!",
    "move.ATTACK.explain": "A web attack string was detected (e.g. HTML, SQL injection, path traversal). It was not sent to the search and will not run on this page. To look up OOO, just type a keyword.",
    "move.INJECTION.name": "Command Reflect Shield",
    "move.INJECTION.shout": "Changing my orders? Reflected!",
    "move.INJECTION.explain": "Text asking to ignore instructions was detected (prompt injection). The engine only treats input as words to search for and never follows it, so nothing was searched.",
    "move.PROFANITY.name": "Calm Down",
    "move.PROFANITY.shout": "Deep breath…",
    "move.PROFANITY.explain": "This word won't be searched. Try another keyword, such as a character or item name, or ask a question.",
    "move.BOPOMOFO.name": "Pick-a-Character Light",
    "move.BOPOMOFO.shout": "Characters not chosen yet!",
    "move.BOPOMOFO.explain": "Only Zhuyin symbols — it looks like the characters weren't selected yet. Pick them and search again.",
    "move.GIBBERISH.name": "Noise Crusher Slash",
    "move.GIBBERISH.shout": "Random typing? Take this!",
    "move.GIBBERISH.explain": "This looks like random typing (keys in a row or one character repeated), so we didn't spend a minute or two searching for it.",
    "move.BUSY.name": "Recharging",
    "move.BUSY.shout": "Out of energy…",
    "move.BUSY.explain": "Too many people are in the search queue; the rider is recharging. Please try again in a few seconds.",
    "move.ERROR.name": "Recharging",
    "move.ERROR.shout": "Something went wrong…",
    "move.ERROR.explain": "An error occurred or the search took too long. Please try again later; fetched pages are kept, so it will be faster next time.",

    "bgm.on": "♪ Music: on",
    "bgm.off": "♪ Music: off",
    "bgm.turnOff": "Turn off background music",
    "bgm.turnOn": "Turn on background music",
    "gate.label": "Enter the site",
    "gate.title": "OOO Data Search",
    "gate.text": "Your browser needs one click before music can play",
    "gate.enter": "▶ Enter (with music)",
    "gate.quiet": "Enter without music",
  };

  const dict = { zh, en };
  let lang = (() => {
    try {
      return localStorage.getItem(KEY) === "en" ? "en" : "zh";
    } catch (_) {
      return "zh";
    }
  })();
  const listeners = [];

  /** 取出目前語言的文字，{name} 換成 vars.name；英文缺字時用中文。 */
  function t(key, vars = {}) {
    const text = dict[lang][key] ?? zh[key] ?? key;
    return text.replace(/\{(\w+)\}/g, (_, k) => (vars[k] ?? ""));
  }

  /** 把 root 底下有 data-i18n* 的元素換成目前語言。 */
  function apply(root = document) {
    if (root === document) {
      document.documentElement.lang = lang === "en" ? "en" : "zh-Hant";
      document.title = t("page.title");
    }
    root.querySelectorAll("[data-i18n]").forEach((el) => {
      el.textContent = t(el.dataset.i18n);
    });
    root.querySelectorAll("[data-i18n-html]").forEach((el) => {
      el.innerHTML = t(el.dataset.i18nHtml); // 只有字典裡的固定內容，沒有使用者輸入
    });
    root.querySelectorAll("[data-i18n-placeholder]").forEach((el) => {
      el.placeholder = t(el.dataset.i18nPlaceholder);
    });
    root.querySelectorAll("[data-i18n-aria-label]").forEach((el) => {
      el.setAttribute("aria-label", t(el.dataset.i18nAriaLabel));
    });
    root.querySelectorAll("[data-i18n-alt]").forEach((el) => {
      el.alt = t(el.dataset.i18nAlt);
    });
  }

  function set(next) {
    lang = next === "en" ? "en" : "zh";
    try {
      localStorage.setItem(KEY, lang);
    } catch (_) {}
    apply();
    listeners.forEach((fn) => {
      try {
        fn(lang);
      } catch (_) {}
    });
  }

  /** 右上角的切換鍵：顯示「要切換成的語言」。 */
  function mountToggle() {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "lang-toggle";
    btn.dataset.i18n = "lang.toggle";
    btn.dataset.i18nAriaLabel = "lang.toggleLabel";
    btn.addEventListener("click", () => set(lang === "en" ? "zh" : "en"));
    document.body.appendChild(btn);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", () => {
      mountToggle();
      apply();
    });
  } else {
    mountToggle();
    apply();
  }

  return {
    t,
    apply,
    set,
    get lang() {
      return lang;
    },
    onChange(fn) {
      listeners.push(fn);
    },
  };
})();
