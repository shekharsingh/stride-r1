// UI + glue: voice -> agent -> storage -> sync. Runs on the r1 and in any desktop browser.

import { handle, describeItem } from './agent.js';
import { emptyLog, openSessions } from './model.js';
import { wordsToNumbers } from './parser.js';
import { itemStats, overallStats, recommend } from './analytics.js';
import { getJSON, setJSON, speak, onHardware, isR1 } from './r1.js';
import { Voice } from './voice.js';
import { syncLog, syncConfigured } from './sync.js';
import { enrich, llmSuggestions } from './lookup.js';

const $ = (id) => document.getElementById(id);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const safeImg = (u) => (/^https:\/\//.test(u || '') ? esc(u) : '');

const DEFAULT_CFG = { owner: '', repo: 'reading-data', branch: 'main', path: 'sync/reading-log.json', token: '',
  sttEndpoint: '', sttKey: '', sttModel: 'whisper-1', lang: 'en-US', speakReplies: true, autoLookup: true, maxSessionHours: 6 };

let log = emptyLog();
let cfg = { ...DEFAULT_CFG };
let pending = null; // half-finished command waiting for a page or title
let lastAction = null; // for "undo"
let selectedItemId = null;
let currentView = 'talk';
let listIndex = 0;
const voice = new Voice(() => ({ ...cfg, prompt: log.items.slice(-30).map((i) => i.title).join(', ') }));

const opts = () => ({ maxSessionHours: Number(cfg.maxSessionHours) || 6, stalledDays: 14 });

// ---------- persistence ----------
async function load() {
  log = (await getJSON('log')) || emptyLog();
  const plain = (await getJSON('config')) || {};
  const secret = (await getJSON('secrets', { secure: true })) || {};
  cfg = { ...DEFAULT_CFG, ...plain, ...secret };
}
async function save() { await setJSON('log', log); }
async function saveConfig() {
  const { token, sttKey, ...plain } = cfg;
  await setJSON('config', plain);
  await setJSON('secrets', { token, sttKey }, { secure: true });
}

// ---------- sync ----------
let syncTimer = null;
function scheduleSync(delay = 4000) { clearTimeout(syncTimer); syncTimer = setTimeout(doSync, delay); }
async function doSync() {
  const dot = $('syncDot');
  if (!syncConfigured(cfg)) { dot.className = ''; return; }
  dot.className = 'busy';
  try {
    const r = await syncLog(cfg, log, { statsFn: (l) => overallStats(l, new Date(), opts()) });
    log = r.log; await save();
    dot.className = 'ok';
    renderAll();
  } catch (e) {
    console.warn(e); dot.className = 'err';
  }
}

// ---------- talking ----------
function setReply(text) { $('reply').textContent = text || ''; }

async function processUtterance(text) {
  if (!text) { setReply("I didn't hear anything. Try again."); return; }
  $('heard').textContent = `“${text}”`;
  if (pending && pending.needs === 'position' && /\d|percent|half/i.test(wordsToNumbers(text))) {
    text = `${pending.cmd.raw} ${/page|percent|%/i.test(text) ? text : 'page ' + text}`;
  } else if (pending && pending.needs === 'title') {
    text = `${pending.cmd.raw} ${text}`;
  }
  pending = null;

  const r = handle(text, log, new Date(), opts());
  if (r.action === 'undo') return undo();
  if (r.action === 'sync') { setReply('Syncing…'); await doSync(); setReply('Sync done.'); return; }
  if (r.action === 'suggest') { showView('suggest'); const msg = suggestionSpeech(r.rec); setReply(msg); speak(msg, cfg.speakReplies); return; }
  if (r.needs) pending = { needs: r.needs, cmd: r.cmd };
  if (r.changed) {
    const prevSession = log.sessions.find((s) => s.id === r.sessionId);
    lastAction = { sessionId: r.sessionId, wasOpen: !!prevSession && !prevSession.endedAt, created: !prevSession };
    log = r.log;
    await save();
    renderAll();
    scheduleSync();
    if (r.created && cfg.autoLookup) lookupItem(r.itemId);
  }
  if (r.itemId && !r.changed) selectedItemId = r.itemId;
  setReply(r.reply);
  speak(r.reply, cfg.speakReplies);
}

async function undo() {
  if (!lastAction) { setReply('Nothing to undo.'); return; }
  const s = log.sessions.find((x) => x.id === lastAction.sessionId);
  const ts = new Date().toISOString();
  if (s && lastAction.created) { s.deleted = true; s.updatedAt = ts; setReply(`Removed the ${s.itemTitle} session.`); }
  else if (s && lastAction.wasOpen) { Object.assign(s, { endedAt: null, endPage: null, endPercent: null, updatedAt: ts }); setReply(`${s.itemTitle} is open again.`); }
  lastAction = null;
  await save(); renderAll(); scheduleSync();
}

async function lookupItem(itemId) {
  const item = log.items.find((i) => i.id === itemId);
  if (!item) return;
  try {
    const { changed } = await enrich(item);
    if (changed) { await save(); renderAll(); scheduleSync(); }
  } catch (e) { console.warn('enrich failed', e); }
}

let listening = false;
async function startListening() {
  if (listening) return;
  listening = true;
  $('mic').classList.add('listening');
  $('micLabel').textContent = 'Listening… release to finish';
  showView('talk');
  try {
    const text = await voice.start();
    $('mic').classList.remove('listening'); $('mic').classList.add('thinking');
    await processUtterance(text);
  } catch (e) {
    setReply(e.message);
  } finally {
    listening = false;
    $('mic').classList.remove('listening', 'thinking');
    $('micLabel').innerHTML = 'Hold side button<br>and speak';
  }
}
function stopListening() { if (listening) { $('micLabel').textContent = 'Thinking…'; voice.stop(); } }

function suggestionSpeech(rec) {
  if (!rec.fromLibrary.length) return 'No suggestions from your library yet. Tap "Ask r1 for new ideas".';
  return 'Try ' + rec.fromLibrary.slice(0, 2).map((r) => `${r.title}. ${r.reason}`).join(' Or ');
}

// ---------- rendering ----------
const fmtM = (m) => (m == null ? '–' : m >= 60 ? `${Math.floor(m / 60)}h${Math.round(m % 60)}m` : `${Math.round(m)}m`);
const KIND_ABBR = { BOOK: 'BK', MAGAZINE: 'MAG', GAME: 'GAME' };

function renderOpen() {
  const open = openSessions(log);
  $('openList').innerHTML = open.length ? open.map((s) => {
    const mins = (Date.now() - Date.parse(s.startedAt)) / 60000;
    const pos = s.startPage != null ? `p${s.startPage}` : s.startPercent != null ? `${s.startPercent}%` : '';
    return `<div class="row-item"><div class="grow"><div class="t">${esc(s.itemTitle)}</div>
      <div class="m">from ${esc(pos)} · ${fmtM(mins)} ago</div></div></div>`;
  }).join('') : '<p class="muted">No open sessions. Say “start &lt;title&gt; at page N”.</p>';
}

function renderTitles() {
  const now = new Date();
  const rows = log.items.filter((i) => !i.deleted).map((i) => ({ i, s: itemStats(log, i, now, opts()) }))
    .sort((a, b) => (b.s.lastRead || b.i.updatedAt).localeCompare(a.s.lastRead || a.i.updatedAt));
  $('titleList').innerHTML = rows.length ? rows.map(({ i, s }, idx) => `
    <div class="row-item${idx === listIndex && currentView === 'titles' ? ' sel' : ''}" data-id="${esc(i.id)}">
      ${safeImg(i.coverUrl) ? `<img src="${safeImg(i.coverUrl)}" alt="">` : ''}
      <div class="grow"><div class="t"><span class="kind">${KIND_ABBR[i.kind] || ''}</span>${esc(i.title)}</div>
      <div class="m">${s.currentPercent != null ? s.currentPercent + '%' : s.currentPage != null ? 'p' + s.currentPage : ''}
        ${s.pagesPerHour ? ' · ' + s.pagesPerHour + ' p/h' : ''}${s.predictedFinish ? ' · ~' + s.daysToFinish + 'd left' : ''}${s.finished ? ' · done' : ''}</div>
      <div class="bar"><i style="transform:scaleX(${(s.currentPercent || 0) / 100})"></i></div></div>
    </div>`).join('') : '<p class="muted">Nothing tracked yet.</p>';
  $('titleList').querySelectorAll('.row-item').forEach((el) => el.addEventListener('click', () => { selectedItemId = el.dataset.id; showView('item'); }));
}

function renderItem() {
  const i = log.items.find((x) => x.id === selectedItemId);
  if (!i) { $('itemDetail').innerHTML = ''; return; }
  const s = itemStats(log, i, new Date(), opts());
  $('itemDetail').innerHTML = `
    ${safeImg(i.coverUrl) ? `<img src="${safeImg(i.coverUrl)}" alt="">` : ''}
    <h4 style="margin-top:2px">${esc(i.title)}</h4>
    <div class="muted">${esc([i.author, i.genre, i.totalPages ? i.totalPages + ' pages' : null].filter(Boolean).join(' · '))}</div>
    <div class="stat-grid" style="clear:both">
      <div class="stat"><b>${s.currentPercent ?? (s.currentPage != null ? 'p' + s.currentPage : '–')}${s.currentPercent != null ? '%' : ''}</b><span>progress</span></div>
      <div class="stat"><b>${fmtM(s.totalMinutes)}</b><span>${s.sessions} sessions</span></div>
      <div class="stat"><b>${s.pagesPerHour ?? s.percentPerHour ?? '–'}</b><span>${s.pagesPerHour ? 'pages/hour' : '%/hour'}</span></div>
      <div class="stat"><b>${s.sessionsPerWeek ?? '–'}</b><span>sessions/week</span></div>
      <div class="stat"><b>${s.finished ? '✓' : s.daysToFinish ?? '–'}</b><span>${s.finished ? 'finished' : 'days to finish'}</span></div>
      <div class="stat"><b>${s.avgGapDays ?? '–'}</b><span>days between reads</span></div>
    </div>
    <p class="muted">${esc(describeItem(s))}</p>`;
}

function hbars(rows, max = 5) {
  const top = rows.slice(0, max);
  const peak = Math.max(1, ...top.map((r) => r.minutes));
  return top.map((r) => `<div class="hbar"><span class="lbl">${esc(r.key)}</span>
    <span class="track"><i style="width:${(r.minutes / peak) * 100}%"></i></span><span class="v">${fmtM(r.minutes)}</span></div>`).join('');
}

function renderStats() {
  const o = overallStats(log, new Date(), opts());
  $('statsBody').innerHTML = `
    <div class="stat-grid">
      <div class="stat"><b>${fmtM(o.totals.minutes)}</b><span>total time</span></div>
      <div class="stat"><b>${o.totals.sessions}</b><span>sessions</span></div>
      <div class="stat"><b>${o.avgPagesPerHour ?? '–'}</b><span>avg pages/hour</span></div>
      <div class="stat"><b>${o.streakDays}</b><span>day streak</span></div>
      <div class="stat"><b>${fmtM(o.last30Days.minutes)}</b><span>last 30 days</span></div>
      <div class="stat"><b>${o.totals.finished}/${o.totals.items}</b><span>finished</span></div>
    </div>
    <h4>By genre</h4>${hbars(o.byGenre) || '<p class="muted">–</p>'}
    <h4>By type</h4>${hbars(o.byKind)}
    <h4>Time of day</h4>${hbars(o.byTimeOfDay)}
    <h4>Weekday</h4>${hbars(o.byWeekday, 7)}`;
}

function renderSuggest() {
  const rec = recommend(log, new Date(), opts());
  $('suggestBody').innerHTML = rec.fromLibrary.length
    ? rec.fromLibrary.map((r) => `<div class="sugg"><b>${esc(r.title)}</b><div class="why">${esc(r.reason)}</div></div>`).join('')
    : '<p class="muted">Log a few sessions and I will suggest what to pick up next.</p>';
}

async function askIdeas() {
  $('llmIdeas').innerHTML = '<p class="muted">Asking r1…</p>';
  const rec = recommend(log, new Date(), opts());
  const ideas = await llmSuggestions(rec.profile, rec.profile.favouriteKind || 'BOOK');
  $('llmIdeas').innerHTML = ideas.length
    ? ideas.map((s) => `<div class="sugg"><b>${esc(s.title)}</b> <span class="muted">${esc(s.author || '')}</span><div class="why">${esc(s.why || '')}</div></div>`).join('')
    : `<p class="muted">${isR1 ? 'No answer from r1, try again.' : 'Needs the r1 (LLM is reached through the device).'}</p>`;
}

function renderSettings() {
  const f = $('settingsForm');
  for (const el of f.elements) {
    if (!el.name) continue;
    if (el.type === 'checkbox') el.checked = !!cfg[el.name]; else el.value = cfg[el.name] ?? '';
  }
}

function renderAll() { renderOpen(); renderTitles(); renderItem(); renderStats(); renderSuggest(); }

const VIEWS = ['talk', 'open', 'titles', 'stats', 'suggest', 'settings'];
const TITLES = { talk: 'Talk', open: 'Reading now', titles: 'Library', item: 'Details', stats: 'Insights', suggest: 'Suggestions', settings: 'Settings' };
function showView(v) {
  currentView = v;
  document.querySelectorAll('.view').forEach((el) => el.classList.toggle('active', el.id === 'v-' + v));
  document.querySelectorAll('nav button').forEach((b) => b.classList.toggle('on', b.dataset.view === v || (v === 'item' && b.dataset.view === 'titles')));
  $('viewTitle').textContent = TITLES[v];
  if (v === 'titles') renderTitles();
  if (v === 'item') renderItem();
  if (v === 'settings') renderSettings();
}

// Scroll wheel: scroll the list/view; on Talk, switch views.
function wheel(dir) {
  const view = document.querySelector('.view.active');
  if (currentView === 'titles') {
    const n = $('titleList').children.length;
    listIndex = Math.max(0, Math.min(n - 1, listIndex + dir));
    renderTitles();
    $('titleList').children[listIndex]?.scrollIntoView({ block: 'nearest' });
    return;
  }
  if (currentView === 'talk') { showView(VIEWS[(VIEWS.indexOf('talk') + (dir > 0 ? 1 : VIEWS.length - 1)) % VIEWS.length]); return; }
  if (view.scrollHeight > view.clientHeight) {
    const before = view.scrollTop;
    view.scrollTop += dir * 60;
    if (view.scrollTop !== before) return;
  }
  const i = VIEWS.indexOf(currentView === 'item' ? 'titles' : currentView);
  showView(VIEWS[(i + dir + VIEWS.length) % VIEWS.length]);
}

// ---------- wiring ----------
function wire() {
  document.querySelectorAll('nav button').forEach((b) => b.addEventListener('click', () => showView(b.dataset.view)));
  // Touch on the mic: press-and-hold, same as the side button.
  const mic = $('mic');
  mic.addEventListener('pointerdown', (e) => { e.preventDefault(); startListening(); });
  mic.addEventListener('pointerup', stopListening);
  mic.addEventListener('pointerleave', stopListening);
  $('typeForm').addEventListener('submit', (e) => {
    e.preventDefault();
    const t = $('typeInput').value.trim();
    $('typeInput').value = '';
    $('typeInput').blur();
    processUtterance(t);
  });
  $('moreIdeas').addEventListener('click', askIdeas);
  $('settingsForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    for (const el of e.target.elements) {
      if (!el.name) continue;
      cfg[el.name] = el.type === 'checkbox' ? el.checked : el.type === 'number' ? Number(el.value) : el.value.trim();
    }
    await saveConfig();
    $('settingsMsg').textContent = 'Saved.';
    doSync();
  });
  $('syncNow').addEventListener('click', doSync);

  onHardware({
    longPressStart: startListening,
    longPressEnd: stopListening,
    // Single click: on Item view go back; elsewhere toggle listening (tap to start, tap to stop).
    sideClick: () => {
      if (currentView === 'item') return showView('titles');
      if (currentView === 'titles') { const el = $('titleList').children[listIndex]; if (el?.dataset.id) { selectedItemId = el.dataset.id; return showView('item'); } }
      return listening ? stopListening() : startListening();
    },
    scrollUp: () => wheel(-1),
    scrollDown: () => wheel(1),
  });
  document.addEventListener('visibilitychange', () => { if (!document.hidden) doSync(); });
}

(async function main() {
  await load();
  wire();
  renderAll();
  const open = openSessions(log);
  setReply(open.length
    ? `${open[0].itemTitle} is open. Hold the side button and say “stop at page …” when you finish.`
    : 'Hold the side button and say, for example, “Start Dune at page 40”.');
  if (voice.mode() === 'typed') $('heard').textContent = 'Voice unavailable here: type below, or add a speech key in Settings.';
  doSync();
})();
