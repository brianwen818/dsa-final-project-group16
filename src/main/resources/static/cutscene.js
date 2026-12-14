/*
 * 搜尋動畫影片（2026-12-10 新增），全螢幕播放，播放時暫停背景音樂（bgm.js）：
 *   等待中：henshin/henshin-by-form/ 洗牌輪播，一支播完換下一支；整輪每支都播過一次才重新洗牌（重新整理也記得）。
 *   搜尋的是某個組合（點組合卡片，或查詢裡有組合名稱）時，第一支固定播那個型態的變身，之後才照洗牌順序。
 *   搜尋成功：接 super-kick/ 的必殺技影片，也是洗牌輪播（三支都播過才重新洗牌，2026-12-14）；
 *   結果先在影片底下排好，影片一播完就看到結果。結果好了、變身還在播時就先預載這支影片；
 *   必殺技要整段播完才收起，正常的緩衝不會被當成卡住（FINALE_STALL_MS，2026-12-14）。
 *   搜尋失敗：接 bomb/ 的影片，播完再放必殺技動畫與說明卡（finisher.js）。
 * 結果好了之後，變身影片播完才接結尾影片（2026-12-14：原本播 3 秒就自動切，點組合卡片時看不完變身）；
 * 想早點看結果就按「跳過」或 Esc。
 * 影片片段與音量在 CLIPS、KIND_GAIN 設定（影片檔不進 git，所以在這裡剪，不改檔案）。
 * 影片清單來自 /api/cutscenes；資料夾沒放影片（例如別台電腦）時什麼都不播，網站照常運作。
 * 結果好了、還在播變身時，右上角有「跳過」（或按 Esc），直接出招；必殺技與爆炸影片不能跳過。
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

  /**
   * 每支影片要播的片段（秒）：start 從第幾秒開始，end 播到第幾秒，trimEnd 去掉最後幾秒。
   * 鍵是檔名；沒列出的影片整支播。
   */
  const CLIPS = {
    "kick.mp4": { start: 6 },
    "punch.mp4": { start: 4, end: 13 },
    "bomb.mp4": { start: 1, trimEnd: 2 },
  };
  /** 各種影片的音量倍數（影片本身的音量最大只到 1，要更大聲得經過 Web Audio）。super-kick 的影片比較小聲。 */
  // 2026-12-10：必殺技 2 倍還是偏小聲，調到 3 倍；2026-12-14：爆炸影片原本沒設定（1 倍）太小聲，也調到 3 倍。
  // 2026-12-14（晚）：使用者希望必殺技與爆炸影片再大聲一點，兩者都調到 5 倍（約 +4.4 dB）。
  // 放大後由限幅器（unlockSound）壓住峰值，不會破音
  const KIND_GAIN = { kick: 5, bomb: 5 };
  /** 保險：結果好了、變身影片卻卡住（一直沒開始播，或這麼久都沒有進度）時，就直接出招。 */
  const STUCK_MS = 8000;
  /**
   * 保險：結尾影片（必殺技、爆炸）這麼久都沒有任何進度（沒在播、也沒在下載）才放棄、直接顯示結果。
   * 2026-12-14：原本「6 秒內沒開始播」或「5 秒沒有播放進度」就收起，透過 ooo-search.com（Cloudflare Tunnel）
   * 載入 14 MB 的影片時，正常的緩衝也會被當成卡住，必殺技播到一半就跳到結果。改成下載進度也算進度，等久一點。
   */
  const FINALE_STALL_MS = 15000;

  // 變身影片的洗牌袋：還沒播的影片（照順序取），整輪播完才重新洗牌；存在 localStorage，重新整理也記得
  const BAG_KEY = "ooo-henshin-bag";
  const LAST_KEY = "ooo-henshin-last";
  const load = (key, fallback) => {
    try {
      const value = JSON.parse(localStorage.getItem(key));
      return value ?? fallback;
    } catch (_) {
      return fallback;
    }
  };
  const save = (key, value) => {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch (_) {}
  };
  let bag = (() => {
    const saved = load(BAG_KEY, []);
    return Array.isArray(saved) ? saved.filter((s) => typeof s === "string") : [];
  })();
  let lastHenshin = typeof load(LAST_KEY, null) === "string" ? load(LAST_KEY, null) : null;
  try {
    localStorage.removeItem("ooo-recent-henshin"); // 舊版「最近 3 支」的紀錄
  } catch (_) {}

  let failures = 0; // 變身影片連續載入失敗的次數，全部壞掉就停止
  let pendingKind = null; // 搜尋已經結束，變身播完後要接的影片種類
  let pendingSrc = null; // 變身播完後要接的那支結尾影片（已經開始預載）
  // 預載用的影片元素（不放進畫面）：變身還在播時先下載結尾影片，透過 Tunnel 播放時比較不會緩衝
  const preloader = document.createElement("video");
  preloader.preload = "auto";
  preloader.muted = true;
  let resolveFinale = null;
  let startedAt = 0;
  let timer = null;
  const MAX_STEPS = 12;

  const overlay = document.createElement("div");
  overlay.className = "cutscene-overlay hidden";
  overlay.setAttribute("role", "dialog");
  overlay.setAttribute("aria-modal", "true");
  overlay.setAttribute("aria-label", I18n.t("cut.label"));
  overlay.dataset.i18nAriaLabel = "cut.label";
  overlay.innerHTML = `
    <div class="cutscene-stage">
      <video class="cutscene-video" playsinline preload="auto"></video>
      <button type="button" class="cutscene-unmute hidden" data-i18n="cut.unmute">${I18n.t("cut.unmute")}</button>
      <button type="button" class="cutscene-skip hidden" data-i18n="cut.skip">${I18n.t("cut.skip")}</button>
    </div>
    <aside class="cutscene-panel" aria-label="${I18n.t("cut.panel")}" data-i18n-aria-label="cut.panel">
      <p class="cp-label" data-i18n="cut.panel">${I18n.t("cut.panel")}</p>
      <p class="cp-query"></p>
      <p class="cp-status" aria-live="polite"></p>
      <p class="cp-reason hidden" aria-live="polite"></p>
      <p class="cp-timer"></p>
      <button type="button" class="cp-cancel hidden" data-i18n="cut.cancel">${I18n.t("cut.cancel")}</button>
      <ol class="cp-steps"></ol>
    </aside>`;
  const video = overlay.querySelector("video");
  const panel = overlay.querySelector(".cutscene-panel");
  const queryEl = overlay.querySelector(".cp-query");
  const statusEl = overlay.querySelector(".cp-status");
  const reasonEl = overlay.querySelector(".cp-reason");
  const timerEl = overlay.querySelector(".cp-timer");
  const stepsEl = overlay.querySelector(".cp-steps");
  const unmuteBtn = overlay.querySelector(".cutscene-unmute");
  const skipBtn = overlay.querySelector(".cutscene-skip");
  const cancelBtn = overlay.querySelector(".cp-cancel");
  let onCancel = null; // startWaiting 傳入：使用者按「取消搜尋」時呼叫（app.js 停止搜尋並收起影片）
  document.body.appendChild(overlay);

  const holdMusic = () => typeof Bgm !== "undefined" && Bgm.hold();
  const releaseMusic = () => typeof Bgm !== "undefined" && Bgm.release();

  // ---- 搜尋進度側欄 ----

  function setStatus(text, tone = "") {
    statusEl.textContent = text;
    statusEl.className = `cp-status${tone ? ` ${tone}` : ""}`;
  }

  let limitSeconds = 60; // 首頁選的搜尋時間上限（startWaiting 的 limit）

  function tick() {
    const seconds = Math.floor((Date.now() - startedAt) / 1000);
    const limit = limitSeconds % 60 === 0 ? I18n.t("time.min", { n: limitSeconds / 60 }) : I18n.t("time.sec", { n: limitSeconds });
    timerEl.textContent = I18n.t("cut.timer", { s: seconds, limit });
  }

  function stopTimer(final) {
    if (timer) clearInterval(timer);
    timer = null;
    if (final && startedAt) timerEl.textContent = I18n.t("cut.total", { s: Math.floor((Date.now() - startedAt) / 1000) });
  }

  function resetPanel(query) {
    stopTimer(false);
    queryEl.textContent = query ? `「${query}」` : "";
    setStatus(I18n.t("cut.searching"));
    setReason("");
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

  /** 播爆炸影片時，狀態下方顯示失敗的簡短原因（app.js 傳入，已是目前語言）；空字串表示不顯示。 */
  function setReason(text) {
    reasonEl.textContent = text || "";
    reasonEl.classList.toggle("hidden", !text);
  }

  function markReady(kind) {
    stopTimer(true);
    [...stepsEl.children].forEach((li) => li.classList.remove("current"));
    if (kind === "kick") setStatus(I18n.t("cut.foundWait"), "ok");
    else setStatus(I18n.t("cut.failWait"), "bad");
  }

  function markFinale(kind) {
    stopTimer(true);
    [...stepsEl.children].forEach((li) => li.classList.remove("current"));
    if (kind === "kick") setStatus(I18n.t("cut.foundGo"), "ok");
    else setStatus(I18n.t("cut.failGo"), "bad");
  }


  let firstForm = null; // 這次搜尋第一支要播的型態，例如 "Tatoba"（對應 01-Tatoba.mp4）
  let lastForm = null; // 最後播的變身型態（小寫，例如 "tajador"）：結果的揭曉特效（reveal.js）用它決定屬性

  /** 網址的檔名：/cutscene/kick/kick.mp4 → "kick.mp4"。 */
  const fileOf = (src) => decodeURIComponent(src.split("/").pop());

  /** 影片檔名去掉編號與副檔名：/cutscene/henshin/01-Tatoba.mp4 → "tatoba"。 */
  const formOf = (src) => fileOf(src).replace(/\.\w+$/, "").replace(/^\d+[-_ ]*/, "").toLowerCase();

  /** 洗牌（Fisher–Yates）；新一輪的第一支不能是上一輪最後播的那支（avoid）。 */
  function shuffled(list, avoid = lastHenshin) {
    const order = [...list];
    for (let i = order.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [order[i], order[j]] = [order[j], order[i]];
    }
    if (order.length > 1 && order[0] === avoid) {
      const k = 1 + Math.floor(Math.random() * (order.length - 1));
      [order[0], order[k]] = [order[k], order[0]];
    }
    return order;
  }

  /**
   * 結尾影片（kind = "kick" 必殺技、"bomb" 爆炸）的洗牌袋，和變身影片同樣的規則：
   * 整輪每支都播過一次才重新洗牌，新一輪第一支不會是剛播過的那支；存在 localStorage，重新整理也記得。
   */
  function pickFinale(kind, list) {
    const bagKey = `ooo-finale-bag-${kind}`;
    const lastKey = `ooo-finale-last-${kind}`;
    const saved = load(bagKey, []);
    let finaleBag = Array.isArray(saved) ? saved.filter((s) => typeof s === "string" && list.includes(s)) : [];
    const last = load(lastKey, null);
    if (!finaleBag.length) finaleBag = shuffled(list, last);
    const src = finaleBag.shift();
    save(bagKey, finaleBag);
    save(lastKey, src);
    return src;
  }

  /** 從洗牌袋取下一支變身影片；指定型態時先播那支（也從袋子裡拿掉，這一輪不再重複）。 */
  function pickWaiting(list) {
    bag = bag.filter((src) => list.includes(src)); // 影片資料夾換過時，去掉已經不存在的
    const wanted = firstForm && list.find((src) => formOf(src) === firstForm.toLowerCase());
    firstForm = null; // 只有第一支指定，之後照洗牌順序
    let src;
    if (wanted) {
      src = wanted;
      bag = bag.filter((s) => s !== wanted);
    } else {
      if (!bag.length) bag = shuffled(list);
      src = bag.shift();
    }
    lastHenshin = src;
    save(BAG_KEY, bag);
    save(LAST_KEY, lastHenshin);
    return src;
  }

  /** 結果好了、還在播變身時才能跳過（直接出招）；必殺技與爆炸影片不能跳過。 */
  const canSkip = () => mode === "waiting" && !!pendingKind;

  function updateSkip() {
    const visible = canSkip();
    const wasHidden = skipBtn.classList.contains("hidden");
    skipBtn.classList.toggle("hidden", !visible);
    if (visible && wasHidden) skipBtn.focus({ preventScroll: true });
  }

  /** 還在搜尋（結果沒出來）時才能取消；結果出來後改成「跳過」。 */
  const canCancel = () => !!onCancel && (mode === "starting" || mode === "waiting") && !pendingKind;

  function updateCancel() {
    cancelBtn.classList.toggle("hidden", !canCancel());
  }

  function show() {
    overlay.classList.remove("hidden");
    document.body.classList.add("cutscene-open"); // 暫停被影片蓋住的背景動畫（style.css）
    holdMusic();
    updateSkip();
    updateCancel();
  }

  // ---- 音量：video → 增益 → 限幅器（放大後不破音）→ 喇叭 ----

  let sound = null; // { ctx, gain }；瀏覽器不支援 Web Audio 時一直是 null，影片照原本音量播
  let soundBroken = false;

  /** 建立（或喚醒）音訊管線；要在使用者剛操作完時呼叫，瀏覽器才允許出聲。 */
  function unlockSound() {
    if (soundBroken) return;
    try {
      if (!sound) {
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (!AudioCtx) {
          soundBroken = true;
          return;
        }
        const ctx = new AudioCtx();
        const source = ctx.createMediaElementSource(video);
        const gain = ctx.createGain();
        const limiter = ctx.createDynamicsCompressor();
        limiter.threshold.value = -1; // 放大後接近破音時才壓，盡量保留音量
        limiter.knee.value = 0;
        limiter.ratio.value = 20;
        limiter.attack.value = 0.003;
        limiter.release.value = 0.25;
        source.connect(gain).connect(limiter).connect(ctx.destination);
        sound = { ctx, gain };
      }
      if (sound.ctx.state === "suspended") sound.ctx.resume().catch(() => {});
    } catch (_) {
      soundBroken = true;
    }
  }

  /** 音訊管線被瀏覽器暫停時影片會沒聲音：當成被擋，請使用者點一下。 */
  const soundBlocked = () => !!sound && sound.ctx.state !== "running";

  // ---- 播放與片段 ----

  let clip = null; // 目前影片的片段：{ start, end, trimEnd, stopAt, done }
  let started = false; // 目前影片真的開始播了嗎
  let lastProgressAt = 0; // 影片最後一次有進度的時間（結尾影片卡住的保險用）

  function playSrc(src, kind) {
    const spec = CLIPS[fileOf(src)] || {};
    clip = { start: spec.start || 0, end: spec.end ?? null, trimEnd: spec.trimEnd || 0, stopAt: null, done: false };
    started = false;
    if (sound) sound.gain.gain.value = KIND_GAIN[kind] ?? 1;
    // #t= 讓瀏覽器直接從片段開頭載入；loadedmetadata 時再確認一次
    const url = clip.start > 0 ? `${src}#t=${clip.start}` : src;
    video.src = url;
    video.muted = false;
    unmuteBtn.classList.toggle("hidden", !soundBlocked());
    // 瀏覽器不讓出聲時改成靜音播放，至少看得到畫面，並請使用者點一下開聲音
    video.play().catch(() => {
      if (video.getAttribute("src") !== url) return; // 已經換成別支影片
      video.muted = true;
      unmuteBtn.classList.remove("hidden");
      video.play().catch(() => {});
    });
  }

  unmuteBtn.addEventListener("click", () => {
    unlockSound();
    video.muted = false;
    video.play().catch(() => {});
    unmuteBtn.classList.add("hidden");
  });

  video.addEventListener("loadedmetadata", () => {
    if (!clip) return;
    const duration = video.duration;
    const known = Number.isFinite(duration);
    if (clip.start > 0 && video.currentTime < clip.start - 0.25 && (!known || clip.start < duration)) {
      video.currentTime = clip.start;
    }
    let stop = clip.end;
    if (clip.trimEnd && known) stop = Math.min(stop ?? Infinity, duration - clip.trimEnd);
    clip.stopAt = stop != null && stop > clip.start ? stop : null;
  });


  /** 讓等著結尾影片的程式往下跑；played：有沒有真的播出影片。 */
  function settle(played) {
    const done = resolveFinale;
    resolveFinale = null;
    pendingKind = null;
    clearPreload();
    if (done) done(played);
  }

  /** 先下載結尾影片（變身播完才會用到）。 */
  function preload(src) {
    pendingSrc = src;
    preloader.src = CLIPS[fileOf(src)]?.start > 0 ? `${src}#t=${CLIPS[fileOf(src)].start}` : src;
    preloader.load();
  }

  function clearPreload() {
    pendingSrc = null;
    if (preloader.getAttribute("src")) {
      preloader.removeAttribute("src");
      preloader.load();
    }
  }

  /**
   * 收起影片、繼續背景音樂。
   * keepOpen：馬上要換下一段影片時保留黑幕，音樂不會在中間短暫響起。
   */
  function close(keepOpen = false) {
    session++;
    mode = null;
    video.pause();
    clip = null;
    started = false;
    video.removeAttribute("src");
    video.load();
    unmuteBtn.classList.add("hidden");
    skipBtn.classList.add("hidden");
    cancelBtn.classList.add("hidden");
    if (!keepOpen) {
      stopTimer(false);
      onCancel = null;
    }
    if (!keepOpen && !overlay.classList.contains("hidden")) {
      overlay.classList.add("hidden");
      document.body.classList.remove("cutscene-open");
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
    const src = pickWaiting(list);
    lastForm = formOf(src);
    playSrc(src, "henshin");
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
    // 變身影片播放時已經預載好的那支（finale() 選的）；沒有就現在從洗牌袋取
    const src = pendingSrc && list.includes(pendingSrc) ? pendingSrc : pickFinale(kind, list);
    close(true); // 會清掉 pendingSrc 與預載
    resolveFinale = done;
    mode = "finale";
    markFinale(kind);
    show();
    playSrc(src, kind);
    // 保險：FINALE_STALL_MS 都沒有任何進度（沒開始播、沒在下載，或播到一半卡死）才直接顯示結果，
    // 不讓結果卡在黑幕後面；這段影片不能跳過，卡住就沒有別的出路。還在下載、緩衝中不算卡住
    const playing = session;
    lastProgressAt = Date.now();
    const watchdog = setInterval(() => {
      if (playing !== session) clearInterval(watchdog);
      else if ((!started || !video.paused) && Date.now() - lastProgressAt > FINALE_STALL_MS) close();
    }, 1000);
  }

  function skip() {
    if (!canSkip()) return; // 結果還沒出來，不能跳過
    if (mode === "waiting") playFinale(pendingKind); // 結果好了：直接出招
    else close();
  }

  /** 一支影片播完（整支播完，或播到片段結尾）：變身接下一支或結尾影片，結尾影片播完就收起。 */
  function onClipEnd() {
    if (!clip || clip.done) return;
    clip.done = true;
    if (mode === "waiting") {
      if (pendingKind) playFinale(pendingKind);
      else nextWaiting();
    } else if (mode === "finale") {
      close();
    }
  }

  video.addEventListener("playing", () => {
    started = true;
    lastProgressAt = Date.now();
    if (mode === "waiting") failures = 0;
  });
  // 下載有進度也算有進度：緩衝中（還在下載）不會被保險機制當成卡住
  video.addEventListener("progress", () => {
    if (video.getAttribute("src")) lastProgressAt = Date.now();
  });
  video.addEventListener("ended", onClipEnd);
  video.addEventListener("timeupdate", () => {
    lastProgressAt = Date.now();
    if (clip && clip.stopAt != null && video.currentTime >= clip.stopAt) onClipEnd();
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
  cancelBtn.addEventListener("click", () => {
    if (!canCancel()) return;
    const cancel = onCancel;
    onCancel = null;
    cancel(); // app.js 會呼叫 stop() 收起影片
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && canSkip()) skip();
  });

  return {
    /**
     * 開始搜尋：隨機輪播變身影片，側欄顯示查詢詞與計時。
     * form：第一支要播的型態（檔名去掉編號，例如 "Tatoba"、"Tajador-Eternity"）；找不到就照常隨機。
     * limit：首頁選的搜尋時間上限（秒），顯示在進度側欄。
     * onCancel：使用者在影片畫面按「取消搜尋」時呼叫（結果出來前才有這個按鈕）。
     */
    async startWaiting(query = "", { form = null, limit = 60, onCancel: cancel = null } = {}) {
      limitSeconds = limit;
      unlockSound(); // 在按下搜尋的當下建立音訊管線，之後的必殺技影片才放得出（放大的）聲音
      close(true);
      onCancel = cancel;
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
      setStatus(queued ? I18n.t("cut.queued", { n: position }) : I18n.t("cut.searching"));
      addSteps(steps);
    },

    /**
     * 搜尋結束：kind 是 "kick"（成功）或 "bomb"（失敗）。
     * 變身影片還在播時，等它播完再接（使用者可以按「跳過」）；now 為 true 時立刻切換
     * （例如查詢太長、連不上伺服器，不必讓人等變身）。
     * 回傳的 Promise 在結尾影片播完或被跳過時得到 true；沒有影片可播時得到 false。
     */
    async finale(kind, { now = false, reason = "" } = {}) {
      settle(true); // 上一次還沒結束的結尾（理論上不會發生）
      setReason(kind === "bomb" ? reason : "");
      const finished = new Promise((resolve) => {
        resolveFinale = resolve;
      });
      onCancel = null; // 結果出來了，不能再取消
      updateCancel();
      if (!now && (mode === "starting" || mode === "waiting")) {
        pendingKind = kind;
        const finaleList = lists[kind] || [];
        if (finaleList.length) preload(pickFinale(kind, finaleList));
        markReady(kind);
        if (mode === "waiting") updateSkip();
        // 保險：變身影片卡住時不讓結果一直卡在黑幕後面。正常播放中的影片不會被切掉，只有
        // 一直沒開始播（started 為 false）或 STUCK_MS 都沒有進度時才直接出招
        const waitingSession = session;
        const readyAt = Date.now();
        lastProgressAt = Date.now();
        const watchdog = setInterval(() => {
          if (waitingSession !== session || !(mode === "starting" || mode === "waiting") || !pendingKind) {
            clearInterval(watchdog);
          } else if ((!started && Date.now() - readyAt > STUCK_MS) || (started && Date.now() - lastProgressAt > STUCK_MS)) {
            clearInterval(watchdog);
            playFinale(pendingKind);
          }
        }, 1000);
        return finished;
      }
      const token = session;
      await ready;
      if (token === session) playFinale(kind);
      return finished;
    },

    /** 使用者開始新的搜尋等情況：直接收起。 */
    stop: () => close(),

    /** 最後播的變身型態（例如 "tajador"）；還沒播過時為 null。 */
    lastForm: () => lastForm,
  };
})();
