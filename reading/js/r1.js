// Thin wrapper over the rabbit r1 creations runtime (PluginMessageHandler, creationStorage,
// hardware events). Every call has a browser fallback so the app also runs on a laptop for testing.

export const isR1 = typeof window !== 'undefined' && typeof window.PluginMessageHandler !== 'undefined';

// ---------- storage (values must be base64 on the r1) ----------
const b64e = (s) => {
  const bytes = new TextEncoder().encode(s);
  let bin = '';
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(bin);
};
const b64d = (b) => new TextDecoder().decode(Uint8Array.from(atob(b), (c) => c.charCodeAt(0)));
export { b64e, b64d };

function backend(secure) {
  const cs = window.creationStorage;
  if (cs) return secure ? cs.secure : cs.plain;
  return null;
}

export async function getJSON(key, { secure = false } = {}) {
  try {
    const be = backend(secure);
    const raw = be ? await be.getItem(key) : localStorage.getItem('r1rt:' + key);
    if (!raw) return null;
    return JSON.parse(be ? b64d(raw) : raw);
  } catch (e) { console.warn('storage read failed', key, e); return null; }
}

export async function setJSON(key, value, { secure = false } = {}) {
  const s = JSON.stringify(value);
  const be = backend(secure);
  if (be) await be.setItem(key, b64e(s)); else localStorage.setItem('r1rt:' + key, s);
}

// ---------- LLM channel ----------
// onPluginMessage responses are not correlated with requests, so requests are serialized.
let queue = Promise.resolve();
let waiter = null;
if (typeof window !== 'undefined') {
  window.onPluginMessage = (data) => {
    if (!waiter) return; // unsolicited
    const w = waiter; waiter = null;
    w(data);
  };
}

function extractJSON(data) {
  for (const field of [data?.data, data?.message]) {
    if (!field) continue;
    if (typeof field === 'object') return field;
    try { return JSON.parse(field); } catch { /* fallthrough */ }
    const m = String(field).match(/\{[\s\S]*\}/);
    if (m) { try { return JSON.parse(m[0]); } catch { /* ignore */ } }
  }
  return null;
}

function post(payload, timeoutMs) {
  const run = () => new Promise((resolve) => {
    if (!isR1) { resolve(null); return; }
    const timer = setTimeout(() => { waiter = null; resolve(null); }, timeoutMs);
    waiter = (d) => { clearTimeout(timer); resolve(d); };
    window.PluginMessageHandler.postMessage(JSON.stringify(payload));
  });
  const p = queue.then(run, run);
  queue = p.catch(() => {});
  return p;
}

// Ask the r1 LLM for JSON. Returns the parsed object or null.
export async function askLLMJson(prompt, timeoutMs = 25000) {
  const data = await post({ message: prompt + '\nRespond ONLY with valid JSON, no prose.', useLLM: true }, timeoutMs);
  return data ? extractJSON(data) : null;
}

// ---------- speech output ----------
export async function speak(text, enabled = true) {
  if (!enabled || !text) return;
  if (isR1) {
    // The r1 speaker is reached through its own LLM voice.
    await post({ message: `Say exactly the following text and nothing else: "${text.replace(/"/g, "'")}"`, useLLM: true, wantsR1Response: true }, 15000);
    return;
  }
  if ('speechSynthesis' in window) {
    window.speechSynthesis.cancel();
    window.speechSynthesis.speak(new SpeechSynthesisUtterance(text));
  }
}

// ---------- hardware ----------
export function onHardware(handlers) {
  for (const [evt, fn] of Object.entries(handlers)) window.addEventListener(evt, fn);
  // Keyboard stand-ins for desktop testing: Space = PTT hold, arrows = wheel.
  if (!isR1) {
    let down = false;
    window.addEventListener('keydown', (e) => {
      if (e.target.tagName === 'INPUT' || e.target.tagName === 'TEXTAREA') return;
      if (e.code === 'Space' && !down) { down = true; handlers.longPressStart?.(); e.preventDefault(); }
      if (e.code === 'ArrowUp') handlers.scrollUp?.();
      if (e.code === 'ArrowDown') handlers.scrollDown?.();
    });
    window.addEventListener('keyup', (e) => {
      if (e.code === 'Space' && down) { down = false; handlers.longPressEnd?.(); }
    });
  }
}

export function closeCreation() { window.closeWebView?.postMessage(''); }
