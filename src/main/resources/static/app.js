const form = document.getElementById("search-form");
const queryInput = document.getElementById("query-input");
const searchBtn = document.getElementById("search-btn");
const statusBar = document.getElementById("status-bar");
const expandedSection = document.getElementById("expanded-section");
const expandedList = document.getElementById("expanded-list");
const resultsSection = document.getElementById("results-section");

form.addEventListener("submit", (e) => {
  e.preventDefault();
  runSearch(queryInput.value);
});

document.querySelectorAll(".quick-queries .chip").forEach((btn) => {
  btn.addEventListener("click", () => {
    const q = btn.dataset.q;
    queryInput.value = q;
    runSearch(q);
  });
});

async function runSearch(rawQuery) {
  const query = (rawQuery || "").trim();
  if (!query) return;

  searchBtn.disabled = true;
  resultsSection.innerHTML = "";
  expandedSection.classList.add("hidden");
  showStatus(`正在搜尋「${query}」並分析網站樹與相關段落（首次即時爬取可能需要數分鐘）...`, false);

  try {
    const res = await fetch(`/api/search?q=${encodeURIComponent(query)}`);
    const data = await res.json();

    if (!res.ok) {
      showStatus(data.message || "搜尋失敗，請稍後再試。", true);
      return;
    }

    const cacheHint = data.fromCache ? "（來自快取）" : `（耗時 ${(data.elapsedMs / 1000).toFixed(2)} 秒）`;
    if (data.fallback) {
      showStatus(`在《假面騎士OOO》資料中查無「${data.query}」，以下改為一般搜尋引擎的原始結果（共 ${data.results.length} 筆）${cacheHint}`, false);
    } else {
      showStatus(`搜尋「${data.query}」共找到 ${data.results.length} 個相關網站 ${cacheHint}`, false);
    }

    renderExpandedKeywords(data.expandedKeywords || []);
    renderResults(data.results || [], data.query, Boolean(data.fallback));
  } catch (err) {
    showStatus(`無法連線至伺服器：${err.message}`, true);
  } finally {
    searchBtn.disabled = false;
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

function renderResults(results, query, isFallback) {
  resultsSection.innerHTML = "";
  if (!results.length) {
    resultsSection.innerHTML = `<div class="result-card">找不到與「${escapeHtml(query)}」相關的結果。</div>`;
    return;
  }

  results.forEach((site) => {
    const card = document.createElement("article");
    card.className = "result-card";

    let scoreHtml;
    if (isFallback) {
      scoreHtml = `<span class="score-text">一般網頁結果</span>`;
    } else if (site.scorable) {
      scoreHtml = `<span class="score-text">網站總分 ${Number(site.totalScore).toFixed(2)}</span>`;
    } else {
      scoreHtml = `<span class="score-text unratable">無法評分</span>`;
    }

    const passages = (site.passages || []).slice(0, 3);
    const passagesHtml = passages.length
      ? `<div class="passage-list">${passages
          .map((p) => renderPassage(p, buildHighlightTerms(query, p.tags || [], site.keywordCounts || {})))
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

    const treeHtml = !isFallback && site.tree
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

function buildHighlightTerms(query, tags, kwCounts) {
  const terms = new Set();
  query.split(/\s+/).filter(Boolean).forEach((t) => terms.add(t));
  tags.forEach((t) => terms.add(t));
  Object.keys(kwCounts).slice(0, 12).forEach((t) => terms.add(t));
  return Array.from(terms).filter((t) => t.length >= 1).sort((a, b) => b.length - a.length);
}

function highlightText(rawText, terms) {
  let escaped = escapeHtml(rawText);
  if (!terms.length) return escaped;
  const pattern = terms.map((t) => escapeRegExp(escapeHtml(t))).join("|");
  const regex = new RegExp(`(${pattern})`, "gi");
  return escaped.replace(regex, "<mark>$1</mark>");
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
  if (/^https?:\/\//i.test(s) || s.startsWith("/")) return escapeHtml(s);
  return "#";
}

function escapeRegExp(str) {
  return str.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}