// Thin wrapper over the rabbit r1 creations runtime (creationStorage, PluginMessageHandler,
// hardware events). Each call falls back to a browser equivalent so the app runs on a laptop too.

export const isR1 = typeof window !== 'undefined' && typeof window.PluginMessageHandler !== 'undefined';

// ---------- storage (values are base64 on the r1) ----------
const b64e = (s) => {
  const bytes = new TextEncoder().encode(s);
  let bin = '';
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(bin);
};
const b64d = (b) => new TextDecoder().decode(Uint8Array.from(atob(b), (c) => c.charCodeAt(0)));

const store = (secure) => (secure ? window.creationStorage?.secure : window.creationStorage?.plain);
export async function getJSON(key, { secure = false } = {}) {
  try {
    const cs = store(secure);
    const raw = cs ? await cs.getItem(key) : localStorage.getItem('td:' + key);
    if (!raw) return null;
    return JSON.parse(cs ? b64d(raw) : raw);
  } catch (e) { console.warn('storage read failed', key, e); return null; }
}
export async function setJSON(key, value, { secure = false } = {}) {
  const s = JSON.stringify(value);
  const cs = store(secure);
  try {
    if (cs) await cs.setItem(key, b64e(s)); else localStorage.setItem('td:' + key, s);
  } catch (e) { console.warn('storage write failed', key, e); }
}

// ---------- alerts ----------
let ctx = null;
export function unlockAudio() {
  try {
    ctx = ctx || new (window.AudioContext || window.webkitAudioContext)();
    if (ctx.state === 'suspended') ctx.resume();
  } catch { /* no audio */ }
}
// pattern: list of [frequencyHz, durationMs, gapMs]
export function beep(pattern = [[880, 180, 90], [880, 180, 90], [1175, 320, 0]]) {
  unlockAudio();
  if (!ctx) return;
  let t = ctx.currentTime + 0.02;
  for (const [f, d, g] of pattern) {
    const o = ctx.createOscillator(), v = ctx.createGain();
    o.type = 'sine'; o.frequency.value = f;
    v.gain.setValueAtTime(0.0001, t);
    v.gain.exponentialRampToValueAtTime(0.4, t + 0.02);
    v.gain.exponentialRampToValueAtTime(0.0001, t + d / 1000);
    o.connect(v).connect(ctx.destination);
    o.start(t); o.stop(t + d / 1000 + 0.02);
    t += (d + g) / 1000;
  }
}
export const SOUNDS = {
  done: [[880, 180, 90], [880, 180, 90], [1175, 400, 0]],
  phase: [[660, 160, 80], [990, 260, 0]],
  soft: [[740, 140, 0]],
  tick: [[1200, 40, 0]],
};
export function vibrate(ms = [200, 100, 200]) { try { navigator.vibrate?.(ms); } catch { /* ignore */ } }

// Speak through the r1's own voice (its LLM reads the text). Slow, so it is opt-in.
export function speak(text) {
  if (isR1) {
    window.PluginMessageHandler.postMessage(JSON.stringify({
      message: `Say exactly the following text and nothing else: "${String(text).replace(/"/g, "'")}"`,
      useLLM: true, wantsR1Response: true,
    }));
  } else if ('speechSynthesis' in window) {
    window.speechSynthesis.cancel();
    window.speechSynthesis.speak(new SpeechSynthesisUtterance(text));
  }
}
if (typeof window !== 'undefined') window.onPluginMessage = () => {}; // replies are not needed

// ---------- hardware ----------
// r1: scroll wheel -> scrollUp/scrollDown, side button -> sideClick, hold -> longPressStart/End.
// Laptop: arrows = wheel, Enter = side click, Space = long press.
export function onHardware(h) {
  window.addEventListener('scrollUp', () => h.scrollUp?.());
  window.addEventListener('scrollDown', () => h.scrollDown?.());
  window.addEventListener('sideClick', () => h.sideClick?.());
  window.addEventListener('longPressStart', () => h.longPress?.());
  window.addEventListener('longPressEnd', () => h.longPressEnd?.());
  if (!isR1) {
    window.addEventListener('keydown', (e) => {
      const tag = e.target.tagName;
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || tag === 'BUTTON') return;
      const map = { ArrowUp: h.scrollUp, ArrowDown: h.scrollDown, Enter: h.sideClick, Space: h.longPress };
      const fn = map[e.code];
      if (fn && !e.repeat) { e.preventDefault(); fn(); }
    });
    window.addEventListener('keyup', (e) => {
      const tag = e.target.tagName;
      if (e.code === 'Space' && !['INPUT', 'TEXTAREA', 'SELECT', 'BUTTON'].includes(tag)) h.longPressEnd?.();
    });
  }
}

let lock = null;
export async function keepAwake(on) {
  try {
    if (on && !lock && navigator.wakeLock) { lock = await navigator.wakeLock.request('screen'); lock.addEventListener?.('release', () => { lock = null; }); }
    if (!on && lock) { await lock.release(); lock = null; }
  } catch { lock = null; }
}
