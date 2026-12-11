/*
 * 背景音樂（2026-12-10 新增）：打開網站就循環播放 src/main/resources/music/ 裡的歌。
 * 瀏覽器不允許網頁一打開就自動出聲（使用者還沒點過這個網站時一定會被擋），被擋下時蓋上一層「點一下進入」的入口畫面：
 * 點了就算使用者有操作，音樂馬上開始；也可以選「不開音樂進入」。沒蓋到的情況（例如按鍵）則在第一次點擊或按鍵時開始播。
 * 右下角按鈕可以暫停或繼續，選擇會記住；音樂檔不在（例如別台電腦沒放）時按鈕自動隱藏。
 * 播影片時 cutscene.js 會呼叫 Bgm.hold() 暫停音樂，影片結束後 Bgm.release() 再接著播。
 */
const Bgm = (() => {
  const FILE = "Anything Goes_ [Rd0tfHzFFgw].mp3"; // 換歌：把檔案放進 resources/music/，改這個檔名
  const VOLUME = 0.35; // 0–1，Demo 時不要蓋過講話的聲音
  const OFF_KEY = "ooo-bgm-off";
  // 這些事件算「使用者有操作」，瀏覽器才允許出聲（touchstart 不算，要用 touchend）
  const UNLOCK_EVENTS = ["pointerdown", "keydown", "touchend"];

  const remember = (off) => {
    try {
      if (off) localStorage.setItem(OFF_KEY, "1");
      else localStorage.removeItem(OFF_KEY);
    } catch (_) {}
  };
  const turnedOff = () => {
    try {
      return localStorage.getItem(OFF_KEY) === "1";
    } catch (_) {
      return false;
    }
  };

  let held = false; // 影片播放中
  let missing = false;

  const audio = new Audio(`/music/${encodeURIComponent(FILE)}`);
  audio.loop = true;
  audio.volume = VOLUME;
  audio.preload = "auto";

  const btn = document.createElement("button");
  btn.type = "button";
  btn.className = "bgm-toggle";

  function render() {
    const on = !turnedOff();
    btn.textContent = on ? "♪ 音樂：開" : "♪ 音樂：關";
    btn.setAttribute("aria-pressed", String(on));
    btn.setAttribute("aria-label", on ? "關掉背景音樂" : "打開背景音樂");
  }

  function playIfWanted() {
    if (!missing && !held && !turnedOff() && audio.paused) audio.play().catch(() => {});
  }

  function stopWaiting() {
    UNLOCK_EVENTS.forEach((t) => document.removeEventListener(t, onFirstAction, true));
    closeGate();
  }

  // ---- 入口畫面：自動播放被擋時才出現 ----

  let gate = null;

  function closeGate() {
    if (!gate) return;
    gate.remove();
    gate = null;
  }

  function openGate() {
    if (gate || missing) return;
    gate = document.createElement("div");
    gate.className = "bgm-gate";
    gate.setAttribute("role", "dialog");
    gate.setAttribute("aria-modal", "true");
    gate.setAttribute("aria-label", "進入網站");
    gate.innerHTML = `
      <div class="bgm-gate-card">
        <p class="bgm-gate-title">OOO 資料搜尋器</p>
        <p class="bgm-gate-text">瀏覽器要先點一下才能播放音樂</p>
        <button type="button" class="bgm-gate-enter">▶ 進入網站（開啟音樂）</button>
        <button type="button" class="bgm-gate-quiet">不開音樂進入</button>
      </div>`;
    gate.querySelector(".bgm-gate-enter").addEventListener("click", () => {
      stopWaiting();
      playIfWanted();
    });
    gate.querySelector(".bgm-gate-quiet").addEventListener("click", () => {
      stopWaiting();
      remember(true);
      render();
    });
    document.body.appendChild(gate);
    gate.querySelector(".bgm-gate-enter").focus({ preventScroll: true });
  }

  function onFirstAction(e) {
    if (btn.contains(e.target) || (gate && gate.contains(e.target))) return; // 按鈕與入口畫面自己處理
    stopWaiting();
    playIfWanted();
  }

  btn.addEventListener("click", () => {
    stopWaiting();
    remember(!turnedOff());
    render();
    if (turnedOff()) audio.pause();
    else playIfWanted();
  });
  audio.addEventListener("error", () => {
    missing = true;
    stopWaiting();
    btn.remove();
  });

  document.body.appendChild(btn);
  render();

  if (!turnedOff()) {
    audio.play().catch((err) => {
      if (!audio.paused) return;
      UNLOCK_EVENTS.forEach((t) => document.addEventListener(t, onFirstAction, true));
      // 被瀏覽器的自動播放規則擋下（不是檔案不存在）：蓋上入口畫面，請使用者點一下
      if (err && err.name === "NotAllowedError") openGate();
    });
  }

  return {
    /** 暫停音樂（播影片時用）。 */
    hold() {
      held = true;
      audio.pause();
    },
    /** 影片結束，使用者沒有關掉音樂就繼續播。 */
    release() {
      held = false;
      playIfWanted();
    },
  };
})();
