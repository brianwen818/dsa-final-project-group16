/*
 * 找到結果時的揭曉特效（2026-12-10 新增），由 app.js 在必殺技影片播完、結果出現時呼叫 Reveal.play()：
 *   1. 爆炸：全螢幕閃光、衝擊波、核心硬幣碎片與火花炸開，畫面輕微震動（約 1.4 秒，canvas 畫，不需要素材）。
 *   2. 燃燒：「最相關的回答」與前 3 名網站的卡片邊框燒起來、冒火星；3～4 秒後收成暗紅的餘燼，方便閱讀。
 *   3. 屬性：特效的顏色與粒子跟著這次播的變身型態（鷹雀鷲是火、鯨鰻章是水、鍬螳蝗是電、翼角暴是冰…）。
 * 文字本身不加特效；系統設定「減少動態效果」時不爆炸、不震動，卡片只有靜態的發光邊框（reveal.css）。
 */
const Reveal = (() => {
  /** 各屬性的三個顏色（主色、次色、亮色）與粒子：flame 往上飄的火星、bubble 泡泡、spark 電光、snow 往下飄的冰晶、dust 細塵。 */
  const ELEMENTS = {
    fire: { colors: ["#ff2a3d", "#ff7a1a", "#ffd23f"], particle: "flame" },
    tricolor: { colors: ["#ff2a3d", "#ffd23f", "#2ee66b"], particle: "flame" },
    lightning: { colors: ["#2ee66b", "#a3ff5a", "#eaffd0"], particle: "spark" },
    solar: { colors: ["#ffb300", "#ffd23f", "#fff3b0"], particle: "flame" },
    gravity: { colors: ["#8b93a7", "#c8cfdc", "#f1f5f9"], particle: "dust" },
    water: { colors: ["#1e6fd9", "#38bdf8", "#bae6fd"], particle: "bubble" },
    frost: { colors: ["#8b5cf6", "#b57bff", "#e0f2fe"], particle: "snow" },
    venom: { colors: ["#ff8a1f", "#c2410c", "#fdba74"], particle: "flame" },
    cell: { colors: ["#14b8a6", "#5eead4", "#e2e8f0"], particle: "spark" },
    dark: { colors: ["#7c3aed", "#22c55e", "#e9d5ff"], particle: "dust" },
  };
  /** 變身影片的型態（檔名去掉編號，小寫）→ 屬性；沒列出的用火焰。 */
  const FORM_ELEMENT = {
    tatoba: "tricolor",
    "super-tatoba": "tricolor",
    gatakiriba: "lightning",
    latorartar: "solar",
    sagohzo: "gravity",
    tajador: "fire",
    "tajador-eternity": "fire",
    tamashii: "fire",
    shauta: "water",
    putotyra: "frost",
    burakawani: "venom",
    birth: "cell",
    "birth-x": "cell",
    goda: "dark",
  };
  const MAX_BURNING = 4; // 最多燒幾張卡片（最相關的回答 + 前 3 名網站）
  const EMBERS_PER_CARD = [10, 7, 5, 4]; // 名次越前面火星越多
  const SETTLE_MS = 3500; // 燒多久之後收成餘燼
  const COOL_MS = 8000; // 再過多久完全熄火：只留靜態發光邊框，不再有任何動畫（不持續吃效能）

  const reducedMotion = () => window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  function elementFor(form) {
    const key = FORM_ELEMENT[(form || "").toLowerCase()] || "fire";
    return { name: key, ...ELEMENTS[key] };
  }

  // ---- 1. 爆炸（canvas） ----

  function explode(element) {
    if (reducedMotion()) return;
    const canvas = document.createElement("canvas");
    canvas.className = "reveal-burst";
    canvas.setAttribute("aria-hidden", "true");
    document.body.appendChild(canvas);
    const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
    const width = window.innerWidth;
    const height = window.innerHeight;
    canvas.width = width * dpr;
    canvas.height = height * dpr;
    const ctx = canvas.getContext("2d");
    ctx.scale(dpr, dpr);
    const cx = width / 2;
    const cy = height * 0.42;
    const [c1, c2, c3] = element.colors;
    const medalColors = element.name === "tricolor" ? ["#ff2a3d", "#ffd23f", "#2ee66b"] : [c1, c2, c3];
    const scale = Math.max(0.6, Math.min(1.4, Math.min(width, height) / 700));
    const rand = (a, b) => a + Math.random() * (b - a);

    // 核心硬幣碎片：會翻轉的圓片，受重力落下
    const medals = Array.from({ length: 24 }, () => {
      const angle = rand(0, Math.PI * 2);
      const speed = rand(7, 17) * scale;
      return {
        x: cx, y: cy, vx: Math.cos(angle) * speed, vy: Math.sin(angle) * speed - rand(2, 6),
        r: rand(7, 14) * scale, spin: rand(0, Math.PI), spinSpeed: rand(0.15, 0.4),
        color: medalColors[Math.floor(Math.random() * medalColors.length)],
      };
    });
    // 火花：拖著尾巴、逐漸減速的線
    const sparks = Array.from({ length: 48 }, () => {
      const angle = rand(0, Math.PI * 2);
      const speed = rand(10, 26) * scale;
      return {
        x: cx, y: cy, vx: Math.cos(angle) * speed, vy: Math.sin(angle) * speed,
        color: [c2, c3, "#ffffff"][Math.floor(Math.random() * 3)], width: rand(1.5, 3.5),
      };
    });
    const maxRing = Math.hypot(width, height) * 0.6;
    const duration = 1400;
    const start = performance.now();

    function frame(now) {
      const t = now - start;
      ctx.clearRect(0, 0, width, height);
      // 閃光
      if (t < 280) {
        ctx.fillStyle = `rgba(255, 255, 255, ${0.85 * (1 - t / 280)})`;
        ctx.fillRect(0, 0, width, height);
      }
      // 衝擊波（兩圈）
      [0, 120].forEach((delay, i) => {
        const p = (t - delay) / 650;
        if (p <= 0 || p >= 1) return;
        ctx.beginPath();
        ctx.arc(cx, cy, maxRing * (1 - Math.pow(1 - p, 3)), 0, Math.PI * 2);
        // 光暈用一條較粗的半透明線代替 shadowBlur（shadowBlur 很耗效能）
        ctx.strokeStyle = c2;
        ctx.globalAlpha = (1 - p) * 0.35;
        ctx.lineWidth = (i === 0 ? 34 : 20) * (1 - p) + 4;
        ctx.stroke();
        ctx.strokeStyle = i === 0 ? c3 : c1;
        ctx.globalAlpha = 1 - p;
        ctx.lineWidth = (i === 0 ? 14 : 8) * (1 - p) + 1;
        ctx.stroke();
        ctx.globalAlpha = 1;
      });
      const fade = Math.max(0, 1 - Math.max(0, t - duration * 0.55) / (duration * 0.45));
      // 火花
      sparks.forEach((s) => {
        s.x += s.vx;
        s.y += s.vy;
        s.vx *= 0.93;
        s.vy = s.vy * 0.93 + 0.25;
        ctx.beginPath();
        ctx.moveTo(s.x, s.y);
        ctx.lineTo(s.x - s.vx * 2.2, s.y - s.vy * 2.2);
        ctx.strokeStyle = s.color;
        ctx.globalAlpha = fade;
        ctx.lineWidth = s.width;
        ctx.stroke();
      });
      // 硬幣碎片
      medals.forEach((m) => {
        m.x += m.vx;
        m.y += m.vy;
        m.vx *= 0.985;
        m.vy += 0.35 * scale;
        m.spin += m.spinSpeed;
        const w = Math.max(1.5, Math.abs(Math.cos(m.spin)) * m.r);
        const tilt = m.spinSpeed * t * 0.002;
        ctx.fillStyle = m.color;
        ctx.globalAlpha = fade * 0.3; // 光暈：大一圈的半透明硬幣（代替 shadowBlur）
        ctx.beginPath();
        ctx.ellipse(m.x, m.y, w + 5, m.r + 5, tilt, 0, Math.PI * 2);
        ctx.fill();
        ctx.globalAlpha = fade;
        ctx.beginPath();
        ctx.ellipse(m.x, m.y, w, m.r, tilt, 0, Math.PI * 2);
        ctx.fill();
        ctx.lineWidth = 2;
        ctx.strokeStyle = "rgba(255, 255, 255, 0.7)";
        ctx.stroke();
      });
      ctx.globalAlpha = 1;
      if (t < duration) requestAnimationFrame(frame);
      else canvas.remove();
    }
    requestAnimationFrame(frame);

    // 畫面輕微震動
    const main = document.querySelector(".main-content");
    if (main) {
      main.classList.remove("reveal-shake");
      void main.offsetWidth; // 重新觸發動畫
      main.classList.add("reveal-shake");
      setTimeout(() => main.classList.remove("reveal-shake"), 450);
    }
  }

  // ---- 2. 燃燒的卡片 ----

  function ignite(cards, element) {
    const reduced = reducedMotion();
    cards.slice(0, MAX_BURNING).forEach((card, i) => {
      card.classList.add("burning", `burn-${element.particle}`, `burn-rank-${i}`);
      const [c1, c2, c3] = element.colors;
      card.style.setProperty("--b1", c1);
      card.style.setProperty("--b2", c2);
      card.style.setProperty("--b3", c3);
      const fx = document.createElement("span");
      fx.className = "burn-fx";
      fx.setAttribute("aria-hidden", "true");
      if (!reduced) {
        if (element.particle === "flame") {
          const tongues = document.createElement("span");
          tongues.className = "burn-tongues";
          fx.appendChild(tongues);
        }
        const count = EMBERS_PER_CARD[i] || 6;
        for (let k = 0; k < count; k++) {
          const ember = document.createElement("i");
          ember.className = "ember";
          ember.style.setProperty("--x", `${(Math.random() * 96 + 2).toFixed(1)}%`);
          ember.style.setProperty("--s", `${(Math.random() * 4 + 3).toFixed(1)}px`);
          ember.style.setProperty("--d", `${(Math.random() * 1.6 + 1.6).toFixed(2)}s`);
          ember.style.setProperty("--delay", `${(Math.random() * 2).toFixed(2)}s`);
          ember.style.setProperty("--drift", `${(Math.random() * 60 - 30).toFixed(0)}px`);
          fx.appendChild(ember);
        }
      }
      card.prepend(fx);
      // 燒一陣子後收成餘燼：保留發光邊框，火焰與火星變少，閱讀時不刺眼
      setTimeout(() => card.classList.add("embers"), SETTLE_MS + i * 300);
      // 完全熄火：拿掉火舌與火星，只留靜態的發光邊框
      setTimeout(() => {
        card.classList.add("cooled");
        fx.querySelectorAll(".ember, .burn-tongues").forEach((el) => el.remove());
      }, COOL_MS + i * 300);
    });
  }

  return {
    /**
     * 揭曉：先把結果捲到畫面上，再爆炸並點燃卡片。
     * cards：要燃燒的卡片（由強到弱）；form：這次播的變身型態（例如 "tajador"），決定顏色與粒子。
     */
    play(cards, form) {
      const element = elementFor(form);
      const list = (cards || []).filter(Boolean);
      if (list.length) list[0].scrollIntoView({ behavior: reducedMotion() ? "auto" : "smooth", block: "center" });
      // 等捲動差不多停下再炸，爆炸和燃燒同時發生
      setTimeout(() => {
        explode(element);
        ignite(list, element);
      }, reducedMotion() ? 0 : 350);
    },
    elementFor,
  };
})();
