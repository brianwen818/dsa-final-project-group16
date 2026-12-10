/*
 * 搜尋動畫影片（2026-12-10 新增），全螢幕播放，播放時暫停背景音樂（bgm.js）：
 *   等待中：henshin/henshin-by-form/ 隨機輪播，一支播完換下一支；不會是最近播過的 3 支（重新整理也記得）。
 *   搜尋的是某個組合（點組合卡片，或查詢裡有組合名稱）時，第一支固定播那個型態的變身，之後才隨機。
 *   搜尋成功：等目前這支變身影片播完，接 super-kick/ 隨機一支；結果先在影片底下排好，影片一播完就看到結果。
 *   搜尋失敗：同樣等變身播完，接 bomb/ 的影片，播完再出現必殺技說明卡。
 * 一定先播完一支變身影片：結果來自快取、馬上回來時（例如 Demo 前預熱過），觀眾也看得到變身。
 * 影片清單來自 /api/cutscenes；資料夾沒放影片（例如別台電腦）時什麼都不播，網站照常運作。
 * 結果還沒出來時沒有「跳過」；結果好了才出現右上角「跳過」（或按 Esc），直接跳到下一段影片。
 * 第一支變身影片在使用者按下搜尋的當下就開始播：瀏覽器只在使用者剛操作完時允許影片出聲。
 * 還是被擋成靜音時，畫面上會出現「點一下開聲音」。
 * 右邊（窄螢幕在下方）的「搜尋進度」側欄：查詢詞、狀態、計時、伺服器回報的每個步驟，不壓在影片上。
 */
const Cutscene = (() => {
  let lists = {};
  let loaded = false;
  const ready = fetch("/api/cutscenes")
    .then((res) => (res.ok ? res.json() : {}))
    .then((json) => {
      lists = json && typeof json === "object" ? json : {};
      loaded = true;
    })
    .catch(() => {});

  let session = 0; // 每次開始或停止 +1；舊的非同步動作看到編號不同就放棄
  let mode = null; // "starting"（等影片清單）| "waiting"（變身）| "finale"（必殺技或爆炸）| null
  const RECENT_KEY = "ooo-recent-henshin";
  const RECENT_COUNT = 3; // 新的一支不能是前 1～3 支播過的
  let recentWaiting = (() => {
    try {
      const saved = JSON.parse(localStorage.getItem(RECENT_KEY) || "[]");
      return Array.isArray(saved) ? saved.filter((s) => typeof s === "string") : [];
    } catch (_) {
      return [];
    }
  })();
  let failures = 0; // 變身影片連續載入失敗的次數，全部壞掉就停止
  let pendingKind = null; // 搜尋已經結束，變身播完後要接的影片種類
  let resolveFinale = null;
  let startedAt = 0;
  let timer = null;
  const MAX_STEPS = 12;

  const overlay = document.createElement("div");
  overlay.className = "cutscene-overlay hidden";
  overlay.setAttribute("role", "dialog");
  overlay.setAttribute("aria-modal", "true");
  overlay.setAttribute("aria-label", "搜尋動畫");
  overlay.innerHTML = `
    <div class="cutscene-stage">
      <video class="cutscene-video" playsinline preload="auto"></video>
      <button type="button" class="cutscene-unmute hidden">🔇 點一下開聲音</button>
      <button type="button" class="cutscene-skip hidden">跳過 ▶▶</button>
    </div>
    <aside class="cutscene-panel" aria-label="搜尋進度">
      <p class="cp-label">搜尋進度</p>
      <p class="cp-query"></p>
      <p class="cp-status" aria-live="polite"></p>
      <p class="cp-timer"></p>
      <ol class="cp-steps"></ol>
    </aside>`;
  const video = overlay.querySelector("video");
  const panel = overlay.querySelector(".cutscene-panel");
  const queryEl = overlay.querySelector(".cp-query");
  const statusEl = overlay.querySelector(".cp-status");
  const timerEl = overlay.querySelector(".cp-timer");
  const stepsEl = overlay.querySelector(".cp-steps");
  const unmuteBtn = overlay.querySelector(".cutscene-unmute");
  const skipBtn = overlay.querySelector(".cutscene-skip");
  document.body.appendChild(overlay);

  const holdMusic = () => typeof Bgm !== "undefined" && Bgm.hold();
  const releaseMusic = () => typeof Bgm !== "undefined" && Bgm.release();

  // ---- 搜尋進度側欄 ----

  function setStatus(text, tone = "") {
    statusEl.textContent = text;
    statusEl.className = `cp-status${tone ? ` ${tone}` : ""}`;
  }

  function tick() {
    const seconds = Math.floor((Date.now() - startedAt) / 1000);
    timerEl.textContent = `⏱ 已經 ${seconds} 秒・新詞約需 1～3 分鐘`;
  }

  function stopTimer(final) {
    if (timer) clearInterval(timer);
    timer = null;
    if (final && startedAt) timerEl.textContent = `⏱ 共 ${Math.floor((Date.now() - startedAt) / 1000)} 秒`;
  }

  function resetPanel(query) {
    stopTimer(false);
    queryEl.textContent = query ? `「${query}」` : "";
    setStatus("搜尋中…");
    stepsEl.innerHTML = "";
    startedAt = Date.now();
    tick();
    timer = setInterval(tick, 1000);
  }

  /** 伺服器只回傳最近幾行：沒看過的才加到清單尾端，最新一行標成「進行中」。 */
  function addSteps(lines) {
    const seen = new Set([...stepsEl.children].map((li) => li.textContent));
    lines.filter((line) => line && !seen.has(line)).forEach((line) => {
      const li = document.createElement("li");
      li.textContent = line;
      stepsEl.appendChild(li);
    });
    while (stepsEl.children.length > MAX_STEPS) stepsEl.firstElementChild.remove();
    [...stepsEl.children].forEach((li, i, all) => li.classList.toggle("current", i === all.length - 1 && !pendingKind));
    stepsEl.scrollTop = stepsEl.scrollHeight;
  }

  function markReady(kind) {
    stopTimer(true);
    [...stepsEl.children].forEach((li) => li.classList.remove("current"));
    if (kind === "kick") setStatus("✔ 找到了！變身完成後出招", "ok");
    else setStatus("✖ 搜尋結束，變身完成後揭曉", "bad");
  }

  function markFinale(kind) {
    stopTimer(true);
    [...stepsEl.children].forEach((li) => li.classList.remove("current"));
    if (kind === "kick") setStatus("✔ 出招！影片結束就看到結果", "ok");
    else setStatus("✖ 搜尋失敗", "bad");
  }

  function pick(list, avoid = []) {
    const choices = list.filter((src) => !avoid.includes(src));
    const pool = choices.length ? choices : list;
    return pool[Math.floor(Math.random() * pool.length)];
  }

  /** 挑一支最近 3 支都沒播過的變身影片（影片少於 4 支時，盡量避開最近播過的），並記下來。 */
  let firstForm = null; // 這次搜尋第一支要播的型態，例如 "Tatoba"（對應 01-Tatoba.mp4）

  /** 影片檔名去掉編號與副檔名：/cutscene/henshin/01-Tatoba.mp4 → "tatoba"。 */
  const formOf = (src) =>
    decodeURIComponent(src.split("/").pop()).replace(/\.\w+$/, "").replace(/^\d+[-_ ]*/, "").toLowerCase();

  function pickWaiting(list) {
    const wanted = firstForm && list.find((src) => formOf(src) === firstForm.toLowerCase());
    firstForm = null; // 只有第一支指定，之後照常隨機
    const n = Math.min(RECENT_COUNT, list.length - 1);
    const avoid = n > 0 ? recentWaiting.slice(-n) : [];
    const src = wanted || pick(list, avoid);
    recentWaiting = [...recentWaiting.filter((s) => s !== src), src].slice(-RECENT_COUNT);
    try {
      localStorage.setItem(RECENT_KEY, JSON.stringify(recentWaiting));
    } catch (_) {}
    return src;
  }

  /** 結果好了（或正在播結尾影片）才能跳過。 */
  const canSkip = () => mode === "finale" || (mode === "waiting" && !!pendingKind);

  function updateSkip() {
    const visible = canSkip();
    const wasHidden = skipBtn.classList.contains("hidden");
    skipBtn.classList.toggle("hidden", !visible);
    if (visible && wasHidden) skipBtn.focus({ preventScroll: true });
  }

  function show() {
    overlay.classList.remove("hidden");
    holdMusic();
    updateSkip();
  }

  function playSrc(src) {
    video.src = src;
    video.muted = false;
    unmuteBtn.classList.add("hidden");
    // 瀏覽器不讓出聲時改成靜音播放，至少看得到畫面，並請使用者點一下開聲音
    video.play().catch(() => {
      if (video.getAttribute("src") !== src) return; // 已經換成別支影片
      video.muted = true;
      unmuteBtn.classList.remove("hidden");
      video.play().catch(() => {});
    });
  }

  unmuteBtn.addEventListener("click", () => {
    video.muted = false;
    video.play().catch(() => {});
    unmuteBtn.classList.add("hidden");
  });

  /** 讓等著結尾影片的程式往下跑；played：有沒有真的播出影片。 */
  function settle(played) {
    const done = resolveFinale;
    resolveFinale = null;
    pendingKind = null;
    if (done) done(played);
  }

  /**
   * 收起影片、繼續背景音樂。
   * keepOpen：馬上要換下一段影片時保留黑幕，音樂不會在中間短暫響起。
   */
  function close(keepOpen = false) {
    session++;
    mode = null;
    video.pause();
    video.removeAttribute("src");
    video.load();
    unmuteBtn.classList.add("hidden");
    skipBtn.classList.add("hidden");
    if (!keepOpen) stopTimer(false);
    if (!keepOpen && !overlay.classList.contains("hidden")) {
      overlay.classList.add("hidden");
      releaseMusic();
    }
    settle(true);
  }

  function nextWaiting() {
    const list = lists.henshin || [];
    if (!list.length || failures >= list.length) {
      if (pendingKind) playFinale(pendingKind);
      else close();
      return;
    }
    playSrc(pickWaiting(list));
  }

  /** 播必殺技或爆炸影片，播完（或被跳過）時 settle。 */
  function playFinale(kind) {
    const list = lists[kind] || [];
    const done = resolveFinale;
    resolveFinale = null;
    pendingKind = null;
    if (!list.length) {
      close();
      if (done) done(false);
      return;
    }
    close(true);
    resolveFinale = done;
    mode = "finale";
    markFinale(kind);
    show();
    playSrc(pick(list));
    // 保險：影片 6 秒內都沒開始播（瀏覽器擋住、檔案壞掉），就直接顯示結果，不讓結果卡在黑幕後面
    const playing = session;
    setTimeout(() => {
      if (playing === session && video.currentTime === 0) close();
    }, 6000);
  }

  function skip() {
    if (!canSkip()) return; // 結果還沒出來，不能跳過
    if (mode === "waiting") playFinale(pendingKind); // 結果好了：直接出招
    else close();
  }

  video.addEventListener("playing", () => {
    if (mode === "waiting") failures = 0;
  });
  video.addEventListener("ended", () => {
    if (mode === "waiting") {
      if (pendingKind) playFinale(pendingKind);
      else nextWaiting();
    } else if (mode === "finale") {
      close();
    }
  });
  video.addEventListener("error", () => {
    if (!video.getAttribute("src")) return; // close() 清掉 src 時也會觸發
    if (mode === "waiting") {
      failures++;
      if (pendingKind) playFinale(pendingKind);
      else nextWaiting();
    } else if (mode === "finale") {
      close();
    }
  });
  skipBtn.addEventListener("click", skip);
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && canSkip()) skip();
  });

  return {
    /**
     * 開始搜尋：隨機輪播變身影片，側欄顯示查詢詞與計時。
     * form：第一支要播的型態（檔名去掉編號，例如 "Tatoba"、"Tajador-Eternity"）；找不到就照常隨機。
     */
    async startWaiting(query = "", { form = null } = {}) {
      close(true);
      firstForm = form;
      const token = session;
      mode = "starting";
      resetPanel(query);
      // 影片清單通常在開網頁時就載好了：不要 await，讓第一支影片在按下搜尋的同一瞬間開始播（才允許出聲）
      if (!loaded) {
        await ready;
        if (token !== session) return;
      }
      if (!(lists.henshin || []).length) {
        if (pendingKind) playFinale(pendingKind);
        else close();
        return;
      }
      mode = "waiting";
      failures = 0;
      show();
      nextWaiting();
    },

    /** 伺服器回報的進度：queued 時顯示排隊位置；steps 是最近的進度訊息。 */
    setProgress({ queued = false, position = 0, steps = [] } = {}) {
      if (!(mode === "starting" || mode === "waiting") || pendingKind) return;
      setStatus(queued ? `排隊中：前面還有 ${position} 個查詢` : "搜尋中…");
      addSteps(steps);
    },

    /**
     * 搜尋結束：kind 是 "kick"（成功）或 "bomb"（失敗）。
     * 變身影片還在播時，等它播完再接；now 為 true 時立刻切換（例如查詢太長、連不上伺服器，不必讓人等變身）。
     * 回傳的 Promise 在結尾影片播完或被跳過時得到 true；沒有影片可播時得到 false。
     */
    async finale(kind, { now = false } = {}) {
      settle(true); // 上一次還沒結束的結尾（理論上不會發生）
      const finished = new Promise((resolve) => {
        resolveFinale = resolve;
      });
      if (!now && (mode === "starting" || mode === "waiting")) {
        pendingKind = kind;
        markReady(kind);
        if (mode === "waiting") updateSkip();
        return finished;
      }
      const token = session;
      await ready;
      if (token === session) playFinale(kind);
      return finished;
    },

    /** 使用者開始新的搜尋等情況：直接收起。 */
    stop: () => close(),
  };
})();
