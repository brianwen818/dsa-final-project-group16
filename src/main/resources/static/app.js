const form = document.getElementById("search-form");
const queryInput = document.getElementById("query-input");
const searchBtn = document.getElementById("search-btn");
const statusBar = document.getElementById("status-bar");
const expandedSection = document.getElementById("expanded-section");
const expandedList = document.getElementById("expanded-list");
const resultsSection = document.getElementById("results-section");
const notesSection = document.getElementById("notes-section");

const POLL_INTERVAL_MS = 2000;
const MAX_POLLS = 150; // 最多等 5 分鐘
let currentSearch = 0; // 每次新搜尋 +1；舊搜尋的回應到達時直接忽略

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

/** 查詢裡有組合名稱（例如「塔托巴」、「獅虎豹組合的能力」）時，回傳那個型態的變身影片名稱。 */
function henshinFor(query) {
  for (const card of document.querySelectorAll(".combo-card[data-henshin]")) {
    const name = card.querySelector(".combo-name");
    if (name && query.includes(name.textContent.trim())) return card.dataset.henshin;
  }
  return null;
}

async function runSearch(rawQuery, { henshin = null } = {}) {
  const query = (rawQuery || "").trim();
  if (!query) return;

  const token = ++currentSearch;
  searchBtn.disabled = true;
  resultsSection.innerHTML = "";
  notesSection.innerHTML = "";
  notesSection.classList.add("hidden");
  expandedSection.classList.add("hidden");
  showStatus(`正在搜尋「${query}」…`, false);
  showSkeleton();
  if (typeof Cutscene !== "undefined") {
    // 等待中輪播變身影片；搜尋的是某個組合時，第一支播那個型態的變身
    Cutscene.startWaiting(query, { form: henshin || henshinFor(query) });
  }

  try {
    for (let poll = 0; poll < MAX_POLLS; poll++) {
      const res = await fetch(`/api/search?q=${encodeURIComponent(query)}`);
      if (token !== currentSearch) return; // 使用者已經開始新的搜尋
      const data = await readJson(res);

      if (res.status === 202) {
        showProgress(data);
        await sleep(POLL_INTERVAL_MS);
        if (token !== currentSearch) return;
        continue;
      }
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
      showStatus(`搜尋「${data.query}」：${scored} 個網站和 OOO 相關，共檢查 ${data.results.length} 個網站 ${cacheHint}`,
        false);
      doneLoading();
      renderNotes(data);
      renderExpandedKeywords(data.expandedKeywords || []);
      renderResults(data.results || [], data);
      renderBridge(data);
      renderRelated(data);
      // 結果已經排在影片底下：變身影片播完後，成功接必殺技影片、失敗接爆炸影片，播完就看到結果
      if (data.failure && data.failure !== "EMPTY") {
        await fail(token, data.failure, data.query, data.suggestions || [], !!data.bridgeNote);
      } else if (typeof Cutscene !== "undefined") {
        await Cutscene.finale("kick");
      }
      return;
    }
    showStatus("搜尋時間太長，請稍後再試一次（已抓到的網頁會保留，下次比較快）。", true);
    await fail(token, "ERROR", query, [], false, true);
  } catch (err) {
    if (token === currentSearch) {
      showStatus("無法連線至伺服器，請確認網站是否正在執行。", true);
      await fail(token, "ERROR", query, [], false, true);
    }
  } finally {
    if (token === currentSearch) {
      searchBtn.disabled = false;
      doneLoading();
      const skeleton = resultsSection.querySelector(".skeleton");
      if (skeleton) skeleton.remove();
    }
  }
}

/**
 * 搜尋失敗：先播爆炸影片（cutscene.js），再出現必殺技說明卡；沒有影片就照舊播必殺技動畫。
 * now：查詢太長、排隊已滿、連不上伺服器這類錯誤，不等變身影片播完，立刻爆炸。
 */
async function fail(token, type, query, suggestions, hasBridge = false, now = false) {
  const played = typeof Cutscene !== "undefined" && (await Cutscene.finale("bomb", { now }));
  if (token !== currentSearch) return; // 影片播放時使用者已經開始新的搜尋
  finisher(type, query, suggestions, hasBridge, played);
}

/** 回答不出來：放出必殺技（finisher.js）。skipAnimation：剛播過影片，直接顯示說明卡。 */
function finisher(type, query, suggestions, hasBridge, skipAnimation = false) {
  if (typeof Finisher === "undefined") return;
  Finisher.play(type, {
    query,
    suggestions,
    hasBridge,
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
    : `正在搜尋「${pending.query}」，已經 ${seconds} 秒（第一次搜尋新詞約需 1～3 分鐘）。`;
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
  if (!relevant.length && !(data.relatedGroups || []).length) {
    const hint = (data.suggestions || []).length ? "可以試試上面的建議，" : "";
    resultsSection.innerHTML = `<div class="result-card empty">找不到同時和「${escapeHtml(query)}」與《假面騎士OOO》相關的網頁。${hint}或換個寫法（例如角色名、日文名）再搜尋。</div>`;
    if (!results.length) return;
  }

  renderBestAnswers(data);

  results.forEach((site) => {
    const card = document.createElement("article");
    card.className = "result-card";

    const scoreHtml = site.scorable
      ? `<span class="score-text">網站總分 ${Number(site.totalScore).toFixed(2)}</span>`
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

    resultsSection.appendChild(card);
  });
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