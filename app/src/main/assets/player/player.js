// Phone Control — transparent video stage. Plays ONLY the supplied VP9+alpha WebM assets (no re-drawn art).
(function () {
  'use strict';
  const params = new URLSearchParams(location.search);
  const MODE = params.get('mode') || 'robot';
  const BASE = '/assets/robot/anim/';
  let manifest = {}, cfg = null;
  const blobs = new Map();           // id -> objectURL (LRU, max 18)
  const inUse = new Set();
  let paused = false;
  let L = { robot: { x: 0, y: 0, size: 200 }, bubble: { x: 0, y: 0, scale: 0.5 }, side: 'right' };

  const bridge = (fn, ...a) => { try { window.PCBridge && window.PCBridge[fn](...a); } catch (e) {} };

  async function getUrl(id) {
    if (blobs.has(id)) { const u = blobs.get(id); blobs.delete(id); blobs.set(id, u); return u; }
    const r = await fetch(BASE + id + '.webm');
    const b = await r.blob();
    const u = URL.createObjectURL(b);
    blobs.set(id, u);
    while (blobs.size > 18) {
      for (const [k, v] of blobs) { if (!inUse.has(k)) { URL.revokeObjectURL(v); blobs.delete(k); break; } else if (blobs.size <= 18) break; }
      if ([...blobs.keys()].every(k => inUse.has(k))) break;
    }
    return u;
  }

  function mkVideo(parent, cls) {
    const v = document.createElement('video');
    v.className = cls; v.muted = true; v.playsInline = true; v.setAttribute('playsinline', ''); v.preload = 'auto';
    v.disablePictureInPicture = true;
    parent.appendChild(v);
    return v;
  }

  // ---- character (double buffer to avoid flicker) ----
  const chars = document.getElementById('chars');
  const cv = [mkVideo(chars, 'cv'), mkVideo(chars, 'cv')];
  let front = 0, curId = null, seq = 0;

  function placeChars() {
    const s = L.robot.size / 640;
    cv.forEach(v => { v.style.transform = `translate(${L.robot.x}px,${L.robot.y}px) scale(${s})`; });
  }

  async function play(id) {
    const info = manifest[id]; if (!info || MODE === 'fx') return;
    const my = ++seq;
    const u = await getUrl(id);
    if (my !== seq) return;
    const back = cv[1 - front], old = cv[front];
    if (curId) inUse.delete(curId);
    inUse.add(id);
    back.loop = !!info.loop;
    back.onended = null;
    back.src = u; back.currentTime = 0;
    const idx = 1 - front;
    back.onended = () => { if (front === idx && !back.loop) bridge('ended', id); };
    try { await back.play(); } catch (e) { return; }
    if (my !== seq) return;
    back.style.opacity = 1;
    requestAnimationFrame(() => { old.style.opacity = 0; setTimeout(() => { if (front !== 1 - idx) {} try { old.pause(); } catch (e) {} }, 60); });
    front = idx; curId = id;
    if (paused) back.pause();
  }

  // ---- effects ----
  const fxs = document.getElementById('fxs');
  async function fx(id, ms, cx, cy, sizeDp) {
    if (!manifest[id]) return;
    const u = await getUrl(id);
    const v = mkVideo(fxs, 'fx'); v.loop = true; v.src = u;
    let size = sizeDp > 0 ? sizeDp : L.robot.size, x, y;
    if (cx >= 0 && cy >= 0) { x = cx - size / 2; y = cy - size / 2; } else { x = L.robot.x; y = L.robot.y; }
    v.style.transform = `translate(${x}px,${y}px) scale(${size / 640})`;
    try { await v.play(); } catch (e) {}
    setTimeout(() => { try { v.pause(); } catch (e) {} v.remove(); }, ms);
  }

  // ---- bubble ----
  const bub = document.getElementById('bub'), bvids = document.getElementById('bvids');
  const txtbox = document.getElementById('txtbox'), txt = document.getElementById('txt');
  const bv = [mkVideo(bvids, ''), mkVideo(bvids, '')];
  let bfront = 0, bseq = 0, bubVisible = false, bubState = '';

  function bubId(kind) { return 'bubble_' + kind + (L.side === 'left' ? '_tail_left' : ''); }

  function placeBubble() {
    const sc = L.bubble.scale;
    bub.style.transform = `translate(${L.bubble.x}px,${L.bubble.y}px) scale(${sc})`;
    if (!cfg) return;
    const r = (L.side === 'left' ? cfg.left : cfg.right).text_rect;
    txtbox.style.left = r[0] + 'px'; txtbox.style.top = r[1] + 'px';
    txtbox.style.width = (r[2] - r[0]) + 'px'; txtbox.style.height = (r[3] - r[1]) + 'px';
  }

  async function bplay(kind, loop, then) {
    const id = bubId(kind); if (!manifest[id]) return;
    const my = ++bseq;
    const u = await getUrl(id);
    if (my !== bseq) return;
    const back = bv[1 - bfront], old = bv[bfront], idx = 1 - bfront;
    back.loop = !!loop; back.src = u; back.currentTime = 0;
    back.onended = () => { if (bfront === idx && my === bseq && then) then(); };
    try { await back.play(); } catch (e) { return; }
    if (my !== bseq) return;
    back.style.opacity = 1;
    requestAnimationFrame(() => { old.style.opacity = 0; try { old.pause(); } catch (e) {} });
    bfront = idx; bubState = kind;
  }

  function fit(text) {
    txt.textContent = text;
    txt.setAttribute('dir', 'auto');
    const w = txtbox.clientWidth, h = txtbox.clientHeight;
    let size = 64; const min = 26;
    txtbox.style.fontSize = size + 'px';
    while (size > min && (txt.scrollHeight > h || txt.scrollWidth > w)) { size -= 4; txtbox.style.fontSize = size + 'px'; }
    if (txt.scrollHeight > h + 2) {   // still too long -> cut with an ellipsis
      let t = text;
      while (t.length > 4 && txt.scrollHeight > h) { t = t.slice(0, -4) + '…'; txt.textContent = t; }
    }
  }

  function bubbleShow(text, side) {
    L.side = side || L.side; placeBubble();
    bub.style.display = 'block'; bubVisible = true; fit(text);
    bplay('appear', false, () => bplay('idle', true));
  }
  function bubbleText(text, grow) {
    if (!bubVisible) return bubbleShow(text, L.side);
    fit(text);
    bplay(grow ? 'expand' : 'contract', false, () => bplay('idle', true));
  }
  function bubbleHide() {
    if (!bubVisible) return;
    bubVisible = false;
    bplay('disappear', false, () => { bub.style.display = 'none'; });
    setTimeout(() => { if (!bubVisible) bub.style.display = 'none'; }, 900);
  }

  // ---- misc ----
  async function probeAlpha() {
    try {
      const u = await getUrl('idle');
      const v = document.createElement('video'); v.muted = true; v.playsInline = true; v.src = u;
      await v.play(); await new Promise(r => setTimeout(r, 120));
      const c = document.createElement('canvas'); c.width = 64; c.height = 64;
      const g = c.getContext('2d', { willReadFrequently: true });
      g.clearRect(0, 0, 64, 64); g.drawImage(v, 0, 0, 640, 640, 0, 0, 64, 64);
      const a = g.getImageData(0, 0, 4, 4).data[3];  // top-left corner must be transparent
      v.pause(); v.removeAttribute('src');
      bridge('alpha', a < 10);
    } catch (e) { bridge('alpha', false); }
  }

  function setPaused(p) {
    paused = !!p;
    [...cv, ...bv].forEach(v => { try { p ? v.pause() : (v.src && v.play().catch(() => {})); } catch (e) {} });
  }

  function layout(o) {
    L = Object.assign(L, o);
    if (o.robot) L.robot = o.robot;
    placeChars(); placeBubble();
    if (o.testbg !== undefined) {
      const t = document.getElementById('testbg');
      t.style.display = o.testbg ? 'block' : 'none';
      t.style.background = 'repeating-conic-gradient(#ff2d95 0% 25%, #ffe600 0% 50%) 50% / 40px 40px';
    }
  }

  window.PC = { play, fx, layout, bubbleShow, bubbleText, bubbleHide, probeAlpha, setPaused, setFps: () => {} };

  async function boot() {
    try {
      const m = await (await fetch('/assets/robot/animation_manifest.json')).json();
      m.animations.forEach(a => { manifest[a.id] = a; });
      cfg = await (await fetch('/assets/robot/bubble_config.json')).json();
    } catch (e) {}
    bridge('ready');
  }
  boot();
})();
