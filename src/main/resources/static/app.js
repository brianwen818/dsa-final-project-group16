const form = document.getElementById("search-form");
const queryInput = document.getElementById("query-input");
const searchBtn = document.getElementById("search-btn");
const cancelBtn = document.getElementById("cancel-btn");
const statusBar = document.getElementById("status-bar");
const expandedSection = document.getElementById("expanded-section");
const expandedList = document.getElementById("expanded-list");
const resultsSection = document.getElementById("results-section");
const notesSection = document.getElementById("notes-section");

// 伺服器每次請求最多等 2 秒（搜完就馬上回），前端只要短暫停一下再問，結果出來時不會多等
const POLL_INTERVAL_MS = 300;
// 前端最多等多久：使用者選的時間上限之外，再留時間給找不到時的備援搜尋（聯想詞、假面騎士、慾望）
const EXTRA_WAIT_MS = 3 * 60 * 1000;

// 首頁的「搜尋時間上限」（秒）：記住使用者的選擇，送給伺服器（/api/search 的 budget）
const budgetSelect = document.getElementById("budget-select");
const BUDGET_KEY = "ooo-search-budget";
const DEFAULT_BUDGET = 60;
try {
  const saved = localStorage.getItem(BUDGET_KEY);
  if (saved && [...budgetSelect.options].some((o) => o.value === saved)) budgetSelect.value = saved;
} catch (_) {}
budgetSelect.addEventListener("change", () => {
  try {
    localStorage.setItem(BUDGET_KEY, budgetSelect.value);
  } catch (_) {}
});
const budgetSeconds = () => Number(budgetSelect.value) || DEFAULT_BUDGET;
/** 「1 分鐘」「90 秒」這類給人看的時間。 */
const formatSeconds = (s) => (s % 60 === 0 ? `${s / 60} 分鐘` : `${s} 秒`);
let currentSearch = 0; // 每次新搜尋 +1；舊搜尋的回應到達時直接忽略

// ---- 取消搜尋（2026-12-14）----
// 這個分頁的隨機 id：伺服器用它分辨「同一個查詢還有沒有別人在等」，取消時不會停掉別人的搜尋
const CLIENT_ID = (() => {
  try {
    if (crypto.randomUUID) return crypto.randomUUID();
  } catch (_) {}
  return `c-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
})();
/** 還在等伺服器回應的搜尋：{ token, query, controller }；結果出來（或取消）後為 null。 */
let active = null;

function setSearching(on) {
  cancelBtn.classList.toggle("hidden", !on);
  searchBtn.setAttribute("aria-busy", on ? "true" : "false");
}

/** 通知伺服器不用再搜了（排隊中的移出佇列，搜尋中的提早停下）。離開網頁時也要送得出去，所以用 keepalive。 */
function sendCancel(query) {
  fetch(`/api/search?q=${encodeURIComponent(query)}&cid=${encodeURIComponent(CLIENT_ID)}`, {
    method: "DELETE",
    keepalive: true,
  }).catch(() => {});
}

/**
 * 使用者反悔：停止目前的搜尋。silent：馬上要開始新的搜尋（不顯示「已取消」，畫面交給新的搜尋）。
 * 結果已經出來、正在播必殺技影片時不算「搜尋中」，不能取消（影片可以按「跳過」）。
 */
function cancelSearch({ silent = false } = {}) {
  if (!active) return;
  const { query, controller } = active;
  active = null;
  currentSearch++; // 舊搜尋的迴圈看到 token 不同就直接結束
  controller.abort();
  sendCancel(query);
  if (silent) return;
  if (typeof Cutscene !== "undefined") Cutscene.stop();
  setSearching(false);
  resultsSection.innerHTML = "";
  doneLoading();
  showStatus(`已取消搜尋「${query}」。可以修改關鍵字後重新搜尋。`, false);
  queryInput.focus();
  queryInput.select();
}

cancelBtn.addEventListener("click", () => cancelSearch());
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && active) {
    e.preventDefault(); // 不要順便清空搜尋框（type="search" 按 Esc 會清空）
    cancelSearch();
  }
});
// 關掉或離開網頁：搜尋還沒好就告訴伺服器不用搜了，不佔排隊名額
window.addEventListener("pagehide", () => {
  if (active) sendCancel(active.query);
});

// 搜尋框的輸入建議（關鍵字表與同義詞表）
fetch("/api/keywords")
  .then((res) => (res.ok ? res.json() : []))
  .then((words) => {
    const list = document.getElementById("keyword-options");
    (words || []).slice(0, 200).forEach((w) => {
      const option = document.createElement("option");
      option.value = w;
      list.appendChild(option);
    });
  })
  .catch(() => {});

function showSkeleton() {
  resultsSection.setAttribute("aria-busy", "true");
  resultsSection.innerHTML = `<div class="skeleton" aria-hidden="true">
    <div class="skeleton-card"></div><div class="skeleton-card"></div><div class="skeleton-card"></div></div>`;
}

function doneLoading() {
  resultsSection.removeAttribute("aria-busy");
}

form.addEventListener("submit", (e) => {
  e.preventDefault();
  runSearch(queryInput.value);
});

document.querySelectorAll(".quick-queries .chip, .combo-card").forEach((btn) => {
  btn.addEventListener("click", () => {
    const q = btn.dataset.q;
    queryInput.value = q;
    runSearch(q, { henshin: btn.dataset.henshin });
  });
});

/**
 * 查詢裡有組合或騎士名稱（例如「塔托巴」、「獅虎豹組合的能力」）時，回傳那個型態的變身影片名稱。
 * 取最長的名稱：「Birth X」不能被當成「Birth」，「超級塔托巴」不能被當成「塔托巴」。
 */
function henshinFor(query) {
  const text = query.toLowerCase();
  let best = null;
  let bestLength = 0;
  for (const card of document.querySelectorAll(".combo-card[data-henshin]")) {
    const el = card.querySelector(".combo-name");
    const name = el ? el.textContent.trim().toLowerCase() : "";
    if (name && name.length > bestLength && text.includes(name)) {
      best = card.dataset.henshin;
      bestLength = name.length;
    }
  }
  return best;
}

async function runSearch(rawQuery, { henshin = null } = {}) {
  const query = (rawQuery || "").trim();
  if (!query) return;
  if (active && active.query === query) return; // 同一個查詢已經在搜尋（例如連按兩次 Enter）
  cancelSearch({ silent: true }); // 搜尋中改搜別的詞：先取消上一個，伺服器不必把它搜完

  const token = ++currentSearch;
  const controller = new AbortController();
  active = { token, query, controller };
  setSearching(true);
  resultsSection.innerHTML = "";
  notesSection.innerHTML = "";
  notesSection.classList.add("hidden");
  expandedSection.classList.add("hidden");
  showStatus(`正在搜尋「${query}」…（按「取消」或 Esc 可以停止）`, false);
  showSkeleton();
  if (typeof Cutscene !== "undefined") {
    // 等待中輪播變身影片；搜尋的是某個組合時，第一支播那個型態的變身
    Cutscene.startWaiting(query, {
      form: henshin || henshinFor(query),
      limit: budgetSeconds(),
      onCancel: () => cancelSearch(),
    });
  }

  const budget = budgetSeconds();
  const giveUpAt = Date.now() + budget * 1000 + EXTRA_WAIT_MS;
  try {
    while (Date.now() < giveUpAt) {
      const res = await fetch(
        `/api/search?q=${encodeURIComponent(query)}&budget=${budget}&cid=${encodeURIComponent(CLIENT_ID)}`,
        { signal: controller.signal });
      if (token !== currentSearch) return; // 使用者已經開始新的搜尋或取消了
      const data = await readJson(res);
      if (token !== currentSearch) return;

      if (res.status === 202) {
        showProgress(data);
        await sleep(POLL_INTERVAL_MS);
        if (token !== currentSearch) return;
        continue;
      }
      if (res.status === 409 && data && data.error === "CANCELLED") {
        // 等的那一次搜尋被取消了（例如同一個查詢的另一個分頁按了取消）：再問一次就會開始新的搜尋
        await sleep(POLL_INTERVAL_MS);
        if (token !== currentSearch) return;
        continue;
      }
      // 伺服器有回應了（結果或錯誤）：不再算「搜尋中」，接下來播必殺技或爆炸影片
      active = null;
      setSearching(false);
      if (!res.ok) {
        showStatus((data && data.message) || `搜尋失敗（HTTP ${res.status}），請稍後再試。`, true);
        const code = data && data.error;
        if (code === "TOO_LONG") await fail(token, "TOO_LONG", query, [], false, true);
        else if (code === "BUSY") await fail(token, "BUSY", query, [], false, true);
        else if (res.status >= 500) await fail(token, "ERROR", query, [], false, true);
        else if (typeof Cutscene !== "undefined") Cutscene.stop();
        return;
      }

      const cacheHint = data.fromCache ? "（來自快取）" : `（耗時 ${(data.elapsedMs / 1000).toFixed(1)} 秒）`;
      const scored = data.results.filter((r) => r.scorable && r.totalScore > 0).length;
      const franchiseCount = (data.franchiseResults || []).length;
      const franchiseHint = franchiseCount ? `；${franchiseCount} 個網站和假面騎士相關` : "";
      showStatus(`搜尋「${data.query}」：${scored} 個網站和 OOO 相關${franchiseHint}，共檢查 ${data.results.length} 個網站 ${cacheHint}`,
        false);
      doneLoading();
      renderNotes(data);
      renderExpandedKeywords(data.expandedKeywords || []);
      renderResults(data.results || [], data);
      renderBridge(data);
      renderRelated(data);
      renderFranchise(data);
      // 結果已經排在影片底下：變身影片播完後，成功接必殺技影片、失敗接爆炸影片，播完就看到結果
      if (data.failure && data.failure !== "EMPTY") {
        await fail(token, data.failure, data.query, data.suggestions || [], !!data.bridgeNote,
          false, (data.franchiseResults || []).length > 0);
      } else {
        if (typeof Cutscene !== "undefined") await Cutscene.finale("kick");
        if (token === currentSearch) reveal(); // 必殺技播完、結果出現：爆炸並點燃最相關的卡片
      }
      return;
    }
    // 等太久了：前端放棄，也請伺服器停下（已抓到的網頁仍在網頁快取裡）
    active = null;
    setSearching(false);
    sendCancel(query);
    showStatus("搜尋時間太長，請稍後再試一次（已抓到的網頁會保留，下次比較快）。", true);
    await fail(token, "ERROR", query, [], false, true);
  } catch (err) {
    if (token === currentSearch && err.name !== "AbortError") {
      active = null;
      setSearching(false);
      showStatus("無法連線至伺服器，請確認網站是否正在執行。", true);
      await fail(token, "ERROR", query, [], false, true);
    }
  } finally {
    if (token === currentSearch) {
      if (active && active.token === token) active = null;
      setSearching(false);
      doneLoading();
      const skeleton = resultsSection.querySelector(".skeleton");
      if (skeleton) skeleton.remove();
    }
  }
}

/**
 * 找到結果的揭曉特效（reveal.js）：爆炸，「最相關的回答」與前 3 名網站燒起來；
 * 顏色跟著這次播的變身型態。只有聯想結果時改燒聯想卡片。
 */
function reveal() {
  if (typeof Reveal === "undefined") return;
  const cards = [
    resultsSection.querySelector(":scope > .best-answer"),
    ...resultsSection.querySelectorAll(":scope > .result-card[data-top]"),
  ].filter(Boolean);
  if (!cards.length) {
    const related = resultsSection.querySelector(":scope > .related-answer");
    if (related) cards.push(related);
  }
  Reveal.play(cards, typeof Cutscene !== "undefined" ? Cutscene.lastForm() : null);
}

/**
 * 搜尋失敗：先播爆炸影片（cutscene.js），再出現必殺技說明卡；沒有影片就照舊播必殺技動畫。
 * now：查詢太長、排隊已滿、連不上伺服器這類錯誤，不等變身影片播完，立刻爆炸。
 */
async function fail(token, type, query, suggestions, hasBridge = false, now = false, hasFranchise = false) {
  const played = typeof Cutscene !== "undefined" && (await Cutscene.finale("bomb", { now }));
  if (token !== currentSearch) return; // 影片播放時使用者已經開始新的搜尋
  finisher(type, query, suggestions, hasBridge, played, hasFranchise);
}

/**
 * 回答不出來：放出必殺技（finisher.js）。skipAnimation：剛播過影片，直接顯示說明卡。
 * hasFranchise：OOO 裡找不到，但找到和假面騎士有關的網站（說明卡會提到下方的結果）。
 */
function finisher(type, query, suggestions, hasBridge, skipAnimation = false, hasFranchise = false) {
  if (typeof Finisher === "undefined") return;
  Finisher.play(type, {
    query,
    suggestions,
    hasBridge,
    hasFranchise,
    skipAnimation,
    onSuggest: (s) => {
      queryInput.value = s;
      runSearch(s);
    },
    onRetry: () => {
      queryInput.focus();
      queryInput.select();
    },
  });
}

/** 伺服器偶爾回傳非 JSON（例如代理伺服器的錯誤頁），不能讓 res.json() 直接丟例外。 */
async function readJson(res) {
  try {
    return await res.json();
  } catch {
    return null;
  }
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function showProgress(pending) {
  if (!pending) return;
  const seconds = (pending.elapsedMs / 1000).toFixed(0);
  const head = pending.status === "queued"
    ? `排隊中：前面還有 ${pending.position} 個查詢，輪到時會自動開始。`
    : `正在搜尋「${pending.query}」，已經 ${seconds} 秒（時間上限 ${formatSeconds(budgetSeconds())}）。`;
  const steps = (pending.progress || []).slice(-3).join("\n");
  showStatus(steps ? `${head}\n${steps}` : head, false);
  if (typeof Cutscene !== "undefined") {
    Cutscene.setProgress({
      queued: pending.status === "queued",
      position: pending.position,
      steps: pending.progress || [],
    });
  }
}

/** 查詢怎麼被理解（多詞、部分比對、錯字、翻譯、時間上限）與「你是不是要找」。 */
function renderNotes(data) {
  const notes = data.notes || [];
  const suggestions = data.suggestions || [];
  notesSection.innerHTML = "";
  if (!notes.length && !suggestions.length) {
    notesSection.classList.add("hidden");
    return;
  }
  notesSection.classList.remove("hidden");
  notes.forEach((note) => {
    const p = document.createElement("p");
    p.className = data.partial && note.includes("時間上限") ? "note warn" : "note";
    p.textContent = note;
    notesSection.appendChild(p);
  });
  if (suggestions.length) {
    const p = document.createElement("p");
    p.className = "note suggest";
    p.append("你是不是要找：");
    suggestions.forEach((s) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "suggest-chip";
      btn.textContent = s;
      btn.addEventListener("click", () => {
        queryInput.value = s;
        runSearch(s);
      });
      p.appendChild(btn);
    });
    notesSection.appendChild(p);
  }
}

function showStatus(msg, isError) {
  statusBar.textContent = msg;
  statusBar.classList.remove("hidden", "error");
  if (isError) statusBar.classList.add("error");
}

function renderExpandedKeywords(keywords) {
  expandedList.innerHTML = "";
  if (!keywords.length) {
    expandedSection.classList.add("hidden");
    return;
  }
  expandedSection.classList.remove("hidden");
  keywords.forEach((kw) => {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "expanded-chip";
    btn.innerHTML = `${escapeHtml(kw.term)} <small>權重 ${Number(kw.weight).toFixed(1)}</small>`;
    btn.addEventListener("click", () => {
      queryInput.value = kw.term;
      runSearch(kw.term);
    });
    expandedList.appendChild(btn);
  });
}

function renderResults(results, data) {
  const query = data.query;
  resultsSection.innerHTML = "";
  const relevant = results.filter((r) => r.scorable && r.totalScore > 0);
  // 有假面騎士備援的結果時，那張卡片已經說明「找不到和 OOO 相關的網站」，這裡不再重複
  if (!relevant.length && !(data.relatedGroups || []).length && !(data.franchiseResults || []).length) {
    const hint = (data.suggestions || []).length ? "可以試試上面的建議，" : "";
    resultsSection.innerHTML = `<div class="result-card empty">找不到同時和「${escapeHtml(query)}」與《假面騎士OOO》相關的網頁。${hint}或換個寫法（例如角色名、日文名）再搜尋。</div>`;
    if (!results.length) return;
  }

  renderBestAnswers(data);

  const top = topScore(results);
  results.forEach((site, i) => {
    const card = siteCard(site, data, top);
    if (i < 3 && site.scorable && site.totalScore > 0) card.dataset.top = String(i + 1); // 揭曉時會燃燒
    resultsSection.appendChild(card);
  });
}

/** 這份清單中可評分網站的最高總分（星星以它為 5 顆）。 */
function topScore(sites) {
  return Math.max(0, ...sites.filter((s) => s.scorable).map((s) => s.totalScore));
}

/** 相關度星星：和第一名比，1–5 顆（0 分不顯示）。原本在 PR #6，2026-12-13 搬過來。 */
function starsHtml(score, top) {
  if (!(score > 0) || !(top > 0)) return "";
  const n = Math.max(1, Math.min(5, Math.ceil((score / top) * 5)));
  return `<span class="stars" role="img" aria-label="相關度 ${n} 顆星（滿分 5 顆）">${"★".repeat(n)}<span class="off">${"★".repeat(5 - n)}</span></span>`;
}

/** 一個網站的結果卡：網站名稱、相關度星星與總分、相關段落、各關鍵字次數、網站樹狀結構。top 是同一份清單的最高分。 */
function siteCard(site, data, top) {
  const query = data.query;
  const card = document.createElement("article");
  card.className = "result-card";

  const scoreHtml = site.scorable
    ? `${starsHtml(site.totalScore, top)}<span class="score-text">網站總分 ${Number(site.totalScore).toFixed(2)}</span>`
    : `<span class="score-text unratable">無法評分</span>`;

  const passages = (site.passages || []).slice(0, 3);
  const passagesHtml = passages.length
    ? `<div class="passage-list">${passages
        .map((p) => renderPassage(p, buildHighlightTerms(query, data.highlightTerms || [], p.tags || [])))
        .join("")}</div>`
    : "";

  const kwCountsEntries = Object.entries(site.keywordCounts || {})
    .sort((a, b) => b[1] - a[1])
    .slice(0, 10);
  const kwCountsHtml = kwCountsEntries.length
    ? `<div class="kw-counts"><strong>各關鍵字次數：</strong>${kwCountsEntries
        .map(([k, v]) => `${escapeHtml(k)} (${v})`)
        .join("、")}</div>`
    : "";

  const treeHtml = site.tree
    ? `<details class="tree-details">
         <summary>展開網站樹狀結構</summary>
         <ul class="tree-ul">${renderTreeNode(site.tree)}</ul>
       </details>`
    : "";

  const footerHtml = kwCountsHtml || treeHtml
    ? `<div class="card-footer">${kwCountsHtml}${treeHtml}</div>`
    : "";

  card.innerHTML = `
    <div class="card-header">
      <a class="site-link" href="${escapeAttr(site.rootUrl)}" target="_blank" rel="noopener noreferrer">
        ${site.rank}. ${escapeHtml(site.title || site.rootUrl)}
      </a>
      ${scoreHtml}
    </div>
    ${passagesHtml}
    ${footerHtml}
  `;

  return card;
}

/**
 * OOO 裡找不到（聯想詞也接不上）時，改找到的和假面騎士（整個系列）有關的網站：
 * 說明、最相關的段落、網站卡片（排在所有結果最上面）。
 */
function renderFranchise(data) {
  const sites = data.franchiseResults || [];
  if (!sites.length) return;
  const card = document.createElement("article");
  card.className = "result-card franchise-answer";
  card.innerHTML = "<h2>和假面騎士有關的網站</h2>"; // 下方說明寫「找不到和假面騎士OOO相關的網站，但…」
  const intro = document.createElement("p");
  intro.className = "bridge-intro";
  intro.textContent = data.franchiseNote || "";
  card.appendChild(intro);
  const terms = buildHighlightTerms(data.query, [...(data.highlightTerms || []), "假面騎士"], []);
  card.insertAdjacentHTML("beforeend", (data.franchiseAnswers || [])
    .map((p) => `${renderPassage(p, terms)}<div class="best-site">出處：${escapeHtml(p.pageTitle || p.anchorUrl)}</div>`)
    .join(""));
  const list = document.createElement("div");
  list.className = "franchise-sites";
  const siteData = { ...data, highlightTerms: [...(data.highlightTerms || []), "假面騎士"] };
  const top = topScore(sites);
  sites.forEach((site) => list.appendChild(siteCard(site, siteData, top)));
  card.appendChild(list);
  resultsSection.prepend(card);
}

/** 搜不到時，改從大家會聯想到的詞（Wikidata：職業、國籍、類型…）找到的 OOO 內容。 */
function renderRelated(data) {
  const groups = data.relatedGroups || [];
  if (!groups.length) return;
  const card = document.createElement("article");
  card.className = "result-card related-answer";
  card.innerHTML = "<h2>搜不到，換個方式找</h2>";
  const intro = document.createElement("p");
  intro.className = "bridge-intro";
  intro.textContent = data.relatedNote || "";
  card.appendChild(intro);
  groups.forEach((g) => {
    const section = document.createElement("section");
    section.className = "related-group";
    section.innerHTML = `<h3>${escapeHtml(g.term)}<small>${escapeHtml(g.reason)}</small></h3>`;
    const terms = [...(g.highlightTerms || [g.term])].sort((a, b) => b.length - a.length);
    section.insertAdjacentHTML("beforeend", (g.passages || [])
      .map((p) => `${renderPassage(p, terms)}<div class="best-site">出處：${escapeHtml(p.pageTitle || p.anchorUrl)}</div>`)
      .join(""));
    card.appendChild(section);
  });
  resultsSection.prepend(card);
}

/** 找不到直接相關的內容時，從 OOO 的主題（慾望）接過去的回答。 */
function renderBridge(data) {
  if (!data.bridgeNote || !(data.bridgeAnswers || []).length) return;
  const card = document.createElement("article");
  card.className = "result-card bridge-answer";
  const terms = ["慾望", "欲望", "Yummy", "ヤミー", "貪婪", "グリード"];
  const intro = document.createElement("p");
  intro.className = "bridge-intro";
  intro.textContent = data.bridgeNote;
  card.innerHTML = "<h2>不過，你可能會想知道</h2>";
  card.appendChild(intro);
  card.insertAdjacentHTML("beforeend", data.bridgeAnswers
    .map((p) => `${renderPassage(p, terms)}<div class="best-site">出處：${escapeHtml(p.pageTitle || p.anchorUrl)}</div>`)
    .join(""));
  resultsSection.prepend(card);
}

/** 最上方「最相關的回答」：所有網站中分數最高的段落。 */
function renderBestAnswers(data) {
  const best = data.bestAnswers || [];
  if (!best.length) return;
  const card = document.createElement("article");
  card.className = "result-card best-answer";
  const terms = buildHighlightTerms(data.query, data.highlightTerms || [], []);
  card.innerHTML = `<h2>最相關的回答</h2>${best
    .map((p) => `${renderPassage(p, terms)}<div class="best-site">出處：${escapeHtml(p.pageTitle || p.anchorUrl)}</div>`)
    .join("")}`;
  resultsSection.appendChild(card);
}

function renderPassage(p, highlightTerms) {
  const pathLabel = p.sectionPath || p.pageTitle || "前往這一段";
  const pathHtml = p.anchorUrl
    ? `<a class="passage-path" href="${escapeAttr(p.anchorUrl)}" target="_blank" rel="noopener noreferrer">${escapeHtml(pathLabel)}</a>`
    : `<div class="passage-path">${escapeHtml(pathLabel)}</div>`;

  const tagsHtml = (p.tags || []).length
    ? `<div class="tags-row">${p.tags.map((t) => `<span class="tag">${escapeHtml(t)}</span>`).join("")}</div>`
    : "";

  let captionHtml = "";
  if (p.imageSource) {
    captionHtml = p.imageSourceUrl
      ? `<figcaption>來源：<a href="${escapeAttr(p.imageSourceUrl)}" target="_blank" rel="noopener noreferrer">${escapeHtml(p.imageSource)}</a></figcaption>`
      : `<figcaption>來源：${escapeHtml(p.imageSource)}</figcaption>`;
  }

  const imgHtml = p.imageUrl
    ? `<figure class="passage-figure">
         <img src="${escapeAttr(p.imageUrl)}" alt="${escapeAttr(pathLabel)}"
              loading="lazy" onerror="this.closest('figure').remove()" />
         ${captionHtml}
       </figure>`
    : "";

  return `
    <div class="passage-row">
      <div class="passage-body">
        ${pathHtml}
        <p class="passage-text">${highlightText(p.text || "", highlightTerms)}</p>
        ${tagsHtml}
      </div>
      ${imgHtml}
    </div>
  `;
}

function renderTreeNode(node) {
  const counts = Object.entries(node.keywordCounts || {})
    .slice(0, 5)
    .map(([k, v]) => `${escapeHtml(k)}:${v}`)
    .join(", ");
  const meta = `單頁分 ${node.pageScore} / 累積總分 ${node.nodeScore}${counts ? ` ｜ ${counts}` : ""}`;
  const childrenHtml = (node.children || []).length
    ? `<ul class="tree-ul">${node.children.map(renderTreeNode).join("")}</ul>`
    : "";

  return `
    <li class="tree-li">
      <a href="${escapeAttr(node.url)}" target="_blank" rel="noopener noreferrer">${escapeHtml(node.title || node.url)}</a>
      <span class="tree-meta">(${meta})</span>
      ${childrenHtml}
    </li>
  `;
}

function buildHighlightTerms(query, serverTerms, tags) {
  const terms = new Set();
  query.split(/\s+/).filter(Boolean).forEach((t) => terms.add(t));
  serverTerms.forEach((t) => terms.add(t));
  tags.forEach((t) => terms.add(t));
  return Array.from(terms).filter((t) => t.trim().length >= 1).sort((a, b) => b.length - a.length);
}

/** 先在原文上找出要標示的位置，再逐段跳脫，避免標示到「&amp;」這類跳脫後的字元。 */
function highlightText(rawText, terms) {
  if (!terms.length) return escapeHtml(rawText);
  const pattern = terms.map(escapeRegExp).join("|");
  const regex = new RegExp(pattern, "gi");
  let html = "";
  let last = 0;
  for (const match of rawText.matchAll(regex)) {
    if (!match[0]) continue;
    html += escapeHtml(rawText.slice(last, match.index)) + `<mark>${escapeHtml(match[0])}</mark>`;
    last = match.index + match[0].length;
  }
  return html + escapeHtml(rawText.slice(last));
}

function escapeHtml(str) {
  return String(str)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

function escapeAttr(str) {
  const s = String(str || "").trim();
  if (!s) return "#";
  if (/^https?:\/\//i.test(s) || (s.startsWith("/") && !s.startsWith("//"))) return escapeHtml(s);
  return "#";
}

function escapeRegExp(str) {
  return str.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}