/*
 * 回答不出來時的必殺技動畫（2026-12-10 新增）。
 * 角色「搜尋騎士 Q」是本組原創角色（不是任何官方騎士的造型）：圓頭盔＋一條橫向護目鏡、兩支短角、紅圍巾、胸前六角核心。
 * 依回答不出來的原因放出不同必殺技；動畫結束後顯示說明卡（可點建議、再試一次、關閉）。
 * 使用者設定「減少動態效果」時不播放動作，只顯示角色與說明卡。
 */
const Finisher = (() => {
  // 各必殺技的動作與顏色；名稱、喊聲、說明在 i18n.js 的 move.<類型>.name／shout／explain（中英文）
  const MOVES = {
    UNSUPPORTED_LANGUAGE: {
      fx: "kick",
      core: "#7c3aed",
    },
    NO_LETTERS: {
      fx: "slash",
      core: "#0ea5e9",
    },
    NO_RESULTS: {
      fx: "punch",
      core: "#dc2626",
    },
    TYPO: {
      fx: "beam",
      core: "#16a34a",
    },
    TOO_LONG: {
      fx: "crush",
      core: "#64748b",
    },
    ATTACK: {
      fx: "shield",
      core: "#0891b2",
    },
    INJECTION: {
      fx: "shield",
      core: "#0891b2",
    },
    PROFANITY: {
      fx: "rest",
      core: "#64748b",
    },
    BOPOMOFO: {
      fx: "beam",
      core: "#16a34a",
    },
    GIBBERISH: {
      fx: "slash",
      core: "#0ea5e9",
    },
    BUSY: {
      fx: "rest",
      core: "#eab308",
    },
    ERROR: {
      fx: "rest",
      core: "#eab308",
    },
  };

  // 本機素材（finisher-media/media.json，不進 git）：有設定就優先播放使用者自己的影片片段或梗圖
  const MEDIA_FILE = /^[^/\\]+\.(mp4|webm|gif|png|jpe?g|webp)$/i;
  let media = {};
  fetch("/finisher-media/media.json")
    .then((res) => (res.ok ? res.json() : {}))
    .then((json) => {
      media = json && typeof json === "object" ? json : {};
    })
    .catch(() => {});

  function mediaFor(type) {
    const file = media[type] || media.default;
    return typeof file === "string" && MEDIA_FILE.test(file) ? `/finisher-media/${encodeURIComponent(file)}` : null;
  }

  function mediaElement(src) {
    const isVideo = /\.(mp4|webm)$/i.test(src);
    const el = document.createElement(isVideo ? "video" : "img");
    el.className = "finisher-media";
    el.src = src;
    if (isVideo) {
      el.muted = true;
      el.autoplay = true;
      el.playsInline = true;
    } else {
      el.alt = "";
    }
    return el;
  }

  const reduceMotion = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  function riderSvg(core) {
    return `
      <svg class="rider" viewBox="0 0 200 300" aria-hidden="true">
        <path class="scarf" d="M78 96 C40 100 22 118 6 112 C26 128 52 124 80 112 Z" fill="#dc2626"/>
        <rect x="62" y="104" width="76" height="92" rx="22" fill="#1f2937"/>
        <polygon class="core" points="100,124 116,133 116,151 100,160 84,151 84,133" fill="${core}" stroke="#f8fafc" stroke-width="3"/>
        <rect x="58" y="190" width="84" height="16" rx="6" fill="#334155"/>
        <circle cx="100" cy="198" r="9" fill="#e2e8f0"/>
        <rect class="arm arm-left" x="40" y="110" width="22" height="70" rx="11" fill="#1f2937"/>
        <rect class="arm arm-right" x="138" y="110" width="22" height="70" rx="11" fill="#1f2937"/>
        <rect class="leg leg-left" x="68" y="204" width="26" height="78" rx="12" fill="#111827"/>
        <rect class="leg leg-right" x="106" y="204" width="26" height="78" rx="12" fill="#111827"/>
        <path d="M74 30 L82 6 L90 30 Z M110 30 L118 6 L126 30 Z" fill="#94a3b8"/>
        <circle cx="100" cy="62" r="46" fill="#374151"/>
        <rect class="visor" x="62" y="50" width="76" height="22" rx="11" fill="#22d3ee"/>
        <rect x="70" y="55" width="22" height="5" rx="2" fill="#ecfeff" opacity="0.8"/>
      </svg>`;
  }

  function effectLayer(fx, query) {
    const safe = document.createElement("span");
    safe.textContent = query || "";
    const text = safe.innerHTML;
    switch (fx) {
      case "kick":
        return `<div class="ring r1"></div><div class="ring r2"></div><div class="ring r3"></div>`;
      case "slash":
        return `<div class="victim"><span class="half top">${text}</span><span class="half bottom">${text}</span></div>
                <div class="slash-line"></div>`;
      case "punch":
        return `<div class="impact-coin"></div>`;
      case "beam":
        return `<div class="victim typo">${text}</div><div class="beam"></div>`;
      case "shield":
        return `<div class="barrier"></div><div class="bolt b1"></div><div class="bolt b2"></div><div class="bolt b3"></div>`;
      case "crush":
        return `<div class="wall top"></div><div class="victim long">${text}</div><div class="wall bottom"></div>`;
      default:
        return `<div class="zzz">Z<span>z</span><span>z</span></div>`;
    }
  }

  let open = null;

  function finish(overlay) {
    if (open !== overlay || overlay.classList.contains("done")) return;
    overlay.classList.add("done");
    overlay.querySelector(".dismiss").focus();
  }

  function close() {
    if (!open) return;
    open.remove();
    open = null;
    document.removeEventListener("keydown", onKey);
  }

  function onKey(e) {
    if (e.key === "Escape") close();
  }

  /**
   * 放出必殺技。type：回答不出來的原因；opts：{ query, suggestions, onSuggest(q), onRetry(), skipAnimation }。
   * skipAnimation：剛播過影片（cutscene.js），不再播動作，直接顯示說明卡。
   */
  function play(type, opts = {}) {
    close();
    const key = MOVES[type] ? type : "NO_RESULTS";
    const fx = MOVES[key];
    const move = {
      ...fx,
      name: I18n.t(`move.${key}.name`),
      shout: I18n.t(`move.${key}.shout`),
      explain: I18n.t(`move.${key}.explain`),
    };
    const overlay = document.createElement("div");
    const still = reduceMotion() || !!opts.skipAnimation;
    overlay.className = `finisher-overlay fx-${move.fx}${still ? " still" : ""}`;
    overlay.setAttribute("role", "dialog");
    overlay.setAttribute("aria-modal", "true");
    overlay.setAttribute("aria-label", I18n.t("fin.aria", { name: move.name }));
    overlay.innerHTML = `
      <div class="stage">
        ${effectLayer(move.fx, opts.query)}
        <div class="rider-wrap">${riderSvg(move.core)}</div>
        <div class="shout"></div>
        <div class="flash"></div>
      </div>
      <div class="finisher-card">
        <p class="move-label">${I18n.t("fin.label")}</p>
        <h2 class="move-name"></h2>
        <p class="move-explain"></p>
        <div class="move-suggest"></div>
        <div class="move-actions">
          <button type="button" class="retry">${I18n.t("fin.retry")}</button>
          <button type="button" class="dismiss">${I18n.t("fin.close")}</button>
        </div>
      </div>`;
    overlay.querySelector(".shout").textContent = move.shout;
    overlay.querySelector(".move-name").textContent = move.name;
    overlay.querySelector(".move-explain").textContent = opts.hasFranchise
      ? I18n.t("fin.franchise", { explain: move.explain })
      : opts.hasBridge
        ? I18n.t("fin.bridge", { explain: move.explain })
        : move.explain;

    const suggestBox = overlay.querySelector(".move-suggest");
    (opts.suggestions || []).forEach((s) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "suggest-chip";
      btn.textContent = s;
      btn.addEventListener("click", () => {
        close();
        if (opts.onSuggest) opts.onSuggest(s);
      });
      suggestBox.appendChild(btn);
    });
    overlay.querySelector(".retry").addEventListener("click", () => {
      close();
      if (opts.onRetry) opts.onRetry();
    });
    overlay.querySelector(".dismiss").addEventListener("click", close);
    overlay.addEventListener("click", (e) => {
      if (e.target === overlay && overlay.classList.contains("done")) close();
    });

    const src = opts.skipAnimation ? null : mediaFor(type);
    let duration = still ? 0 : 2300;
    if (src) {
      // 使用者自己的素材：取代原創角色的動作；影片播完（最多 8 秒）或圖片顯示 2.5 秒後出現說明卡
      const stage = overlay.querySelector(".stage");
      stage.innerHTML = "";
      const el = mediaElement(src);
      stage.appendChild(el);
      overlay.classList.add("with-media");
      duration = /\.(mp4|webm)$/i.test(src) ? 8000 : 2500;
      el.addEventListener("ended", () => finish(overlay));
      el.addEventListener("error", () => finish(overlay)); // 檔案不存在就直接顯示說明卡
    }

    document.body.appendChild(overlay);
    document.addEventListener("keydown", onKey);
    open = overlay;
    setTimeout(() => finish(overlay), duration);
  }

  return { play, close, MOVES };
})();
