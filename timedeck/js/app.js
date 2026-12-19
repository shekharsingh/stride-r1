import * as E from './engine.js';
import * as R from './r1.js';
import { Voice } from './voice.js';
import { notesViews, DEFAULT_NOTES, checkReminders, notesSummary } from './notes-ui.js';

const $ = (s, el = document) => el.querySelector(s);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const clockTime = (t) => new Date(t).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
const secsLabel = (s) => (s >= 60 ? `${Math.round(s / 60)} min` : `${s} s`);

// ---------------------------------------------------------------- state
export const THEMES = [
  ['orange', 'Rabbit', '#000', '#ff7a00'], ['ocean', 'Ocean', '#0d1726', '#3fa9ff'], ['forest', 'Forest', '#0e1a12', '#35d07f'],
  ['sakura', 'Sakura', '#1e1019', '#ff6fae'], ['violet', 'Violet', '#151024', '#a98bff'], ['mono', 'Mono', '#111', '#f0f0f0'],
  ['paper', 'Paper (light)', '#f6f3ee', '#e8650a'],
];
const applyTheme = () => { document.documentElement.dataset.theme = S.settings.theme || 'orange'; };

const DEFAULT_STATE = () => ({
  v: 1,
  settings: { sound: true, vibrate: true, voice: false, askRating: true, warnSec: 60, theme: 'orange',
    stt: { endpoint: '', model: 'whisper-1', lang: 'en-US' },
    pomo: { ...E.DEFAULT_POMO }, micro: { ...E.DEFAULT_MICRO } },
  timer: { durMs: 10 * 60000, run: null },
  stopwatch: { run: null },
  pomodoro: { run: null },
  visual: { durMs: 15 * 60000, run: null },
  routines: [
    { id: 'morning', name: 'Morning', steps: E.parseSteps('Water & meds 2\nShower 10\nGet dressed 5\nBreakfast 15\nPack bag 3\nShoes & keys 2') },
    { id: 'leave', name: 'Leave the house', steps: E.parseSteps('Wrap up what you are doing 3\nBathroom 3\nPhone, wallet, keys 2\nShoes & jacket 2') },
    { id: 'winddown', name: 'Wind-down', steps: E.parseSteps('Tidy up 5\nPrep tomorrow 5\nScreens off, stretch 5\nRead 20') },
  ],
  routine: { activeId: 'morning', run: null },
  micro: { run: null },
  dates: [],
  notes: DEFAULT_NOTES(),
  pending: [], // [{id, drop, rerate}] sessions waiting for an effectiveness rating
});

let S = DEFAULT_STATE();
let sessions = [];
let cur = 'start';
let startSel = 0, startBuilt = 0;
let statsVer = 0, homeVer = -1, histVer = -1;
let homeSel = 0;
let saveTimer = null;
let routineEdit = null; // null | 'new' | routine id
let sttKey = ''; // speech-to-text API key, kept in the r1's encrypted storage
const voice = new Voice(() => ({ sttEndpoint: S.settings.stt.endpoint, sttKey, sttModel: S.settings.stt.model, lang: S.settings.stt.lang }));

function save() {
  clearTimeout(saveTimer);
  saveTimer = setTimeout(() => { R.setJSON('state', S); R.setJSON('sessions', sessions); }, 250);
}
function changed() { statsVer++; save(); }

// ---------------------------------------------------------------- sessions + rating
function record(type, { start, end, ms, completed = true, label = '', ask = true, drop = false }) {
  const s = { id: E.uid(), type, start: Math.round(start), end: Math.round(end), ms: Math.max(0, Math.round(ms)), completed, score: null, label };
  sessions.push(s);
  if (sessions.length > 3000) sessions.splice(0, sessions.length - 3000);
  if (ask && (S.settings.askRating || drop)) { S.pending.push({ id: s.id, drop }); setTimeout(openRating, 50); }
  changed();
  return s;
}

let rating = null;
function openRating() {
  if (rating) return;
  while (S.pending.length && !sessions.find((x) => x.id === S.pending[0].id)) S.pending.shift();
  if (!S.pending.length) return;
  rating = S.pending[0];
  const s = sessions.find((x) => x.id === rating.id);
  const prev = [...sessions].reverse().find((x) => x.type === s.type && x.score != null && x.id !== s.id);
  const v = s.score ?? prev?.score ?? 7;
  $('#rt-q').textContent = s.type === 'dates' ? 'How ready do you feel?' : 'How effective was it?';
  $('#rt-sub').textContent = `${E.TYPES[s.type].icon} ${E.TYPES[s.type].name}${s.label ? ' · ' + s.label : ''}${s.ms ? ' · ' + E.fmtDur(s.ms) : ''}`;
  $('#rt-range').value = v;
  showVal();
  const more = S.pending.length - 1;
  $('#rt-more').textContent = more > 0 ? `${more} more to rate` : '';
  $('#rate').classList.remove('hidden');
}
function showVal() {
  const v = +$('#rt-range').value;
  $('#rt-val').textContent = v;
  $('#rt-val').style.color = E.scoreColor(v);
  $('#rt-range').style.setProperty('--fill', `${v * 10}%`);
}
function closeRating(score) {
  if (!rating) return;
  const p = rating;
  rating = null;
  S.pending = S.pending.filter((x) => x !== p);
  const s = sessions.find((x) => x.id === p.id);
  if (s) {
    if (score != null) s.score = score;
    else if (p.drop) sessions = sessions.filter((x) => x !== s);
  }
  $('#rate').classList.add('hidden');
  changed();
  setTimeout(openRating, 200);
}
function rateSession(id) {
  if (rating) return;
  S.pending.unshift({ id, rerate: true });
  openRating();
}

// ---------------------------------------------------------------- alerts
let toastTimer = null;
function toast(msg, ms = 2500) {
  const t = $('#toast');
  t.textContent = msg;
  t.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.remove('show'), ms);
}
function notify(msg, { sound = 'done', say = null, fresh = true } = {}) {
  toast(msg, sound === 'soft' ? 3500 : 6000);
  if (!fresh) return; // happened while the creation was closed: show, but don't ring
  if (S.settings.sound) R.beep(R.SOUNDS[sound]);
  if (S.settings.vibrate) R.vibrate(sound === 'soft' ? [120] : [250, 120, 250, 120, 400]);
  if (S.settings.voice && say !== false) R.speak(say || msg);
  const f = $('#flash');
  f.classList.remove('go'); void f.offsetWidth; f.classList.add('go');
}

// ---------------------------------------------------------------- background engine
function processEvents(now) {
  const isFresh = (t) => now - t < 15000;

  for (const k of ['timer', 'visual']) {
    const st = S[k], r = st.run;
    if (!r || E.isPaused(r)) continue;
    const el = E.elapsed(r, now), rem = st.durMs - el;
    const endAt = r.startedAt + r.pausedMs + st.durMs;
    if (k === 'visual' && rem > 0) {
      if (!r.c50 && st.durMs >= 4 * 60000 && el >= st.durMs / 2) {
        r.c50 = true; save();
        notify('Halfway there', { sound: 'soft', fresh: isFresh(endAt - st.durMs / 2), say: false });
      }
      if (!r.c1 && st.durMs >= 3 * 60000 && rem <= 60000) {
        r.c1 = true; save();
        notify('One minute left', { sound: 'soft', fresh: isFresh(endAt - 60000) });
      }
    }
    if (rem <= 0) {
      st.run = null;
      record(k, { start: r.startedAt, end: endAt, ms: st.durMs, label: `${E.fmtDur(st.durMs)} ${k === 'timer' ? 'countdown' : 'visual'}` });
      notify(k === 'timer' ? "⏲ Time's up!" : '◔ Visual timer done', { fresh: isFresh(endAt) });
    }
  }

  const p = S.pomodoro.run;
  if (p && !E.isPaused(p)) {
    const cfg = S.settings.pomo;
    const st = E.pomodoroAt(cfg, E.elapsed(p, now));
    if (st.index > p.lastIdx) {
      const phStart = now - (st.phaseMs - st.remainingMs);
      const done = [];
      for (let i = p.lastIdx; i < st.index; i++) if (E.pomodoroKindAt(cfg, i) === 'work' && !(p.skipped || []).includes(i)) done.push(i);
      p.lastIdx = st.index;
      done.forEach((_, i) => record('pomodoro', { start: phStart - cfg.work * 60000, end: phStart, ms: cfg.work * 60000,
        label: 'Focus block', ask: i === done.length - 1 }));
      const msg = st.kind === 'work' ? '🍅 Break over. Time to focus' : st.kind === 'long' ? '🍅 Great work! Long break' : '🍅 Focus done. Short break';
      notify(msg, { sound: 'phase', fresh: isFresh(phStart) });
      save();
    }
  }

  const rr = S.routine.run;
  if (rr && !E.isPaused(rr)) {
    const rt = S.routines.find((x) => x.id === rr.routineId);
    if (!rt) { S.routine.run = null; save(); }
    else {
      const st = E.routineAt(rt.steps, E.elapsed(rr, now));
      if (st.done) {
        const endAt = rr.startedAt + rr.pausedMs + st.totalMs;
        S.routine.run = null;
        record('routine', { start: rr.startedAt, end: endAt, ms: st.totalMs, label: rt.name });
        notify(`🔗 ${rt.name} complete!`, { fresh: isFresh(endAt) });
      } else {
        if (st.index > rr.lastIdx) {
          rr.lastIdx = st.index; save();
          notify(`➡ Now: ${st.step.name} (${E.fmtDur(st.stepMs)})`, { sound: 'phase', fresh: isFresh(now - (st.stepMs - st.remainingMs)), say: `Now, ${st.step.name}` });
        }
        const w = S.settings.warnSec * 1000;
        if (st.next && w > 0 && rr.warnIdx !== st.index && st.remainingMs <= w && st.stepMs > w) {
          rr.warnIdx = st.index; save();
          notify(`${secsLabel(S.settings.warnSec)} left · next: ${st.next.name}`, { sound: 'soft', fresh: isFresh(now - (w - st.remainingMs)), say: `Next up, ${st.next.name}` });
        }
      }
    }
  }

  const m = S.micro.run;
  if (m && !E.isPaused(m)) {
    const st = E.microAt(S.settings.micro, E.elapsed(m, now));
    if (st.key > m.lastKey) {
      m.lastKey = st.key; save();
      const fresh = isFresh(now - (st.phaseMs - st.remainingMs));
      if (st.inBreak) notify(`🧘 ${st.tip}`, { sound: 'phase', fresh, say: st.tip });
      else notify('Break over, back to it', { sound: 'soft', fresh, say: false });
    }
  }

  checkReminders(S, now, notify, save);

  for (const d of S.dates) {
    const t = new Date(d.at).getTime();
    if (!d.fired && t <= now) { d.fired = true; save(); notify(`📅 ${d.name} is here!`, { fresh: isFresh(t) }); }
  }
}

const anyRunning = () => [S.timer.run, S.stopwatch.run, S.pomodoro.run, S.visual.run, S.routine.run, S.micro.run]
  .some((r) => r && !E.isPaused(r));

// ---------------------------------------------------------------- shared bits
function foot(type) {
  const t = E.aggregate(sessions.filter((s) => s.type === type), Date.now()).byType[type];
  const avg = t.avg == null ? '–' : t.avg.toFixed(1);
  return `<div class="foot">Effectiveness <b style="color:${E.scoreColor(t.avg)}">${avg}</b>/10 · ${t.count} sessions · ${E.fmtDur(t.ms)}</div>`;
}
const ctrl = (btns) => `<div class="ctrl">${btns.map(([act, label, cls = '']) => `<button data-act="${act}" class="${cls}" id="b-${act}">${label}</button>`).join('')}</div>`;
const startLabel = (run) => (!run ? '▶ Start' : E.isPaused(run) ? '▶ Resume' : '❚❚ Pause');
function startPause(st, extra = {}) {
  const now = Date.now();
  if (!st.run) st.run = E.newRun(now, extra);
  else st.run = E.isPaused(st.run) ? E.resumeRun(st.run, now) : E.pauseRun(st.run, now);
  R.unlockAudio();
  save();
  rebuild();
}

function liveStatus(k, now) {
  switch (k) {
    case 'timer': case 'visual': {
      const st = S[k];
      if (!st.run) return E.fmtDur(st.durMs);
      return (E.isPaused(st.run) ? '❚❚ ' : '') + E.fmtLeft(st.durMs - E.elapsed(st.run, now));
    }
    case 'stopwatch': {
      const r = S.stopwatch.run;
      return r ? `${E.isPaused(r) ? '❚❚ ' : ''}${E.fmtClock(E.elapsed(r, now))}` : 'ready';
    }
    case 'pomodoro': {
      const r = S.pomodoro.run, c = S.settings.pomo;
      if (!r) return `${c.work}/${c.short} min`;
      const st = E.pomodoroAt(c, E.elapsed(r, now));
      return `${E.isPaused(r) ? '❚❚' : st.kind === 'work' ? 'Focus' : 'Break'} ${E.fmtLeft(st.remainingMs)}`;
    }
    case 'routine': {
      const r = S.routine.run;
      const rt = S.routines.find((x) => x.id === (r ? r.routineId : S.routine.activeId));
      if (!r || !rt) return rt ? rt.name : 'none';
      const st = E.routineAt(rt.steps, E.elapsed(r, now));
      return st.done ? 'done' : `${E.isPaused(r) ? '❚❚ ' : ''}${st.step.name}`;
    }
    case 'micro': {
      const r = S.micro.run;
      if (!r) return `every ${S.settings.micro.workMin}m`;
      const st = E.microAt(S.settings.micro, E.elapsed(r, now));
      return `${E.isPaused(r) ? '❚❚ ' : ''}${st.inBreak ? 'Break' : 'Next'} ${E.fmtLeft(st.remainingMs)}`;
    }
    case 'dates': {
      const up = E.sortDates(S.dates, now).find((d) => new Date(d.at).getTime() >= now);
      return up ? `${up.name}: ${E.fmtUntil(up.at, now)}` : S.dates.length ? 'all passed' : 'add a date';
    }
  }
  return '';
}
const isRunning = (k) => (k === 'routine' ? S.routine.run : k === 'dates' ? null : S[k].run);

// ---------------------------------------------------------------- views
const views = {};

// ----- front page
const START = [['notes', '📝', 'Post-it'], ['home', '⏱', 'Timers'], ['reminders', '🔔', 'Reminders']];
views.start = {
  title: 'TimeDeck',
  build() {
    const now = Date.now();
    startBuilt = now;
    const ns = notesSummary(S, now), a = E.aggregate(sessions, now);
    const running = [S.timer.run, S.stopwatch.run, S.pomodoro.run, S.visual.run, S.routine.run, S.micro.run].filter((r) => r && !E.isPaused(r)).length;
    const subs = { notes: ns.notes, home: `${a.pct == null ? 'no score yet' : a.pct + '% effective'}${running ? ` · ${running} running` : ''}`, reminders: ns.reminders };
    return `<div class="launch">${START.map(([k, ic, name], i) => `<button class="lbtn${i === startSel ? ' sel' : ''}${k === 'reminders' && ns.overdue ? ' alert' : ''}${k === 'home' && running ? ' running' : ''}" data-act="go" data-arg="${k}">
        <span class="lic">${ic}</span><span class="grow"><b>${name}</b><small>${esc(subs[k])}</small></span><span class="chev">›</span></button>`).join('')}</div>
      ${ns.next ? `<div class="nextrem">🔔 Next: ${esc(ns.next.text)} · in ${E.fmtUntil(ns.next.remindAt, now)}</div>` : ''}`;
  },
  update(now) { if (now - startBuilt > 3000) rebuild(); },
  wheel(d) {
    startSel = (startSel + d + START.length) % START.length;
    document.querySelectorAll('.lbtn').forEach((b, i) => b.classList.toggle('sel', i === startSel));
  },
  click() { go(START[startSel][0]); },
};

// ----- timers dashboard
views.home = {
  title: '⏱ Timers',
  build() {
    const now = Date.now();
    const a = E.aggregate(sessions, now);
    homeVer = statsVer;
    const ring = `--p:${a.pct ?? 0}%;--c:${E.scoreColor(a.score)}`;
    const maxDay = Math.max(1, ...a.daily.map((d) => d.ms));
    const week = a.daily.map((d) => `<div class="day"><div class="col"><i style="height:${Math.round((d.ms / maxDay) * 100)}%;background:${E.scoreColor(d.avg)}"></i></div><span>${d.label}</span></div>`).join('');
    const tiles = E.TYPE_KEYS.map((k, i) => {
      const t = a.byType[k];
      return `<button class="tile${i === homeSel ? ' sel' : ''}" data-act="go" data-arg="${k}" id="tile-${k}">
        <span class="ic">${E.TYPES[k].icon}</span><span class="sc" style="color:${E.scoreColor(t.avg)}">${t.avg == null ? '–' : t.avg.toFixed(1)}</span>
        <span class="nm">${E.TYPES[k].name}</span><span class="live" id="live-${k}"></span></button>`;
    }).join('');
    const rows = E.TYPE_KEYS.map((k) => {
      const t = a.byType[k];
      return `<div class="hbar"><span class="lbl">${E.TYPES[k].icon} ${E.TYPES[k].name}</span>
        <span class="track"><i style="width:${(t.avg ?? 0) * 10}%;background:${E.scoreColor(t.avg)}"></i></span>
        <span class="v">${t.avg == null ? '–' : t.avg.toFixed(1)}</span></div>
        <div class="sub">${t.count} sessions · ${E.fmtDur(t.ms)} used${t.rated ? ` · ${E.fmtDur(t.effMs)} effective` : ''}</div>`;
    }).join('');
    return `
      <div class="score">
        <div class="ring" style="${ring}"><b>${a.pct ?? '–'}</b>${a.pct == null ? '' : '<small>%</small>'}</div>
        <div class="score-txt"><div class="lbl">Usage effectiveness</div>
          <div class="muted">${E.fmtDur(a.totalMs)} · ${a.count} sessions${a.streak ? ` · 🔥${a.streak}d` : ''}</div>
          ${a.unrated ? `<button class="link" data-act="rateLatest">${a.unrated} unrated ›</button>` : ''}</div>
      </div>
      <div class="tiles">${tiles}</div>
      <h4>Last 7 days</h4><div class="week">${week}</div>
      <p class="insight">${esc(a.insight)}</p>
      <h4>Effectiveness by timer</h4>${rows}
      <button class="wide" data-act="go" data-arg="history">History &amp; re-rate ›</button>`;
  },
  update(now) {
    if (homeVer !== statsVer) { const sc = $('#main').scrollTop; rebuild(); $('#main').scrollTop = sc; return; }
    for (const k of E.TYPE_KEYS) {
      const el = $('#live-' + k);
      if (el) el.textContent = liveStatus(k, now);
      $('#tile-' + k)?.classList.toggle('running', !!isRunning(k) && !E.isPaused(isRunning(k)));
    }
  },
  wheel(d) {
    homeSel = (homeSel + d + E.TYPE_KEYS.length) % E.TYPE_KEYS.length;
    document.querySelectorAll('.tile').forEach((t, i) => t.classList.toggle('sel', i === homeSel));
    $('.tile.sel')?.scrollIntoView({ block: 'nearest' });
  },
  click() { go(E.TYPE_KEYS[homeSel]); },
};

// ----- countdown timer
views.timer = {
  title: '⏲ Timer',
  build() {
    const st = S.timer, idle = !st.run;
    return `<div class="big" id="clk"></div>
      <div class="bar"><i id="bar"></i></div>
      <div class="muted center" id="sub"></div>
      <div class="presets">${[1, 3, 5, 10, 15, 30, 60].map((m) => `<button data-act="preset" data-arg="${m}" ${idle ? '' : 'disabled'} class="${st.durMs === m * 60000 ? 'on' : ''}">${m}</button>`).join('')}</div>
      <div class="presets">${[['-60', '−1m'], ['-10', '−10s'], ['10', '+10s'], ['60', '+1m'], ['300', '+5m']].map(([v, l]) => `<button data-act="adj" data-arg="${v}" ${idle ? '' : 'disabled'}>${l}</button>`).join('')}</div>
      ${ctrl([['start', startLabel(st.run), 'primary'], ['reset', 'Reset']])}
      ${foot('timer')}`;
  },
  update(now) {
    const st = S.timer, rem = st.run ? st.durMs - E.elapsed(st.run, now) : st.durMs;
    $('#clk').textContent = E.fmtLeft(rem);
    $('#bar').style.width = `${(rem / st.durMs) * 100}%`;
    $('#sub').textContent = st.run ? (E.isPaused(st.run) ? 'paused' : `ends at ${clockTime(now + rem)}`) : 'wheel adjusts · side button starts';
  },
  act: {
    preset(m) { S.timer.durMs = m * 60000; save(); rebuild(); },
    adj(s) { S.timer.durMs = Math.min(24 * 3600000, Math.max(10000, S.timer.durMs + s * 1000)); save(); rebuild(); },
    start() { startPause(S.timer); },
    reset() { stopCountdown('timer'); },
  },
  wheel(d) { if (!S.timer.run) this.act.adj(d * 60); },
  click() { this.act.start(); },
  long() { this.act.reset(); },
};
function stopCountdown(k) {
  const st = S[k], r = st.run;
  if (!r) return;
  const el = E.elapsed(r, Date.now());
  st.run = null;
  if (el >= 10000) record(k, { start: r.startedAt, end: Date.now(), ms: el, completed: false, label: `stopped at ${E.fmtDur(el)} of ${E.fmtDur(st.durMs)}` });
  save(); rebuild();
}

// ----- stopwatch with laps
views.stopwatch = {
  title: '⏱ Lap counter',
  build() {
    const r = S.stopwatch.run;
    return `<div class="big" id="clk"></div>
      <div class="muted center" id="sub"></div>
      ${ctrl([['start', !r ? '▶ Start' : E.isPaused(r) ? '▶ Resume' : '❚❚ Stop', 'primary'], ['lap', '⚑ Lap'], ['reset', 'Reset']])}
      <div class="laps" id="laps"></div>
      ${foot('stopwatch')}`;
  },
  update(now) {
    const r = S.stopwatch.run, el = E.elapsed(r, now), laps = r?.laps || [];
    $('#clk').textContent = E.fmtClock(el, { tenths: true });
    $('#sub').textContent = r ? `${laps.length} laps${E.isPaused(r) ? ' · stopped' : ''}` : 'side button: start/stop · hold: lap';
    $('#b-lap').disabled = !r || E.isPaused(r);
    const key = laps.length + ':' + (r ? 1 : 0);
    const box = $('#laps');
    if (box.dataset.k !== key) {
      box.dataset.k = key;
      const splits = laps.map((t, i) => t - (laps[i - 1] || 0));
      const min = Math.min(...splits), max = Math.max(...splits);
      box.innerHTML = splits.map((s, i) => `<div class="lap ${splits.length > 2 && s === min ? 'best' : ''} ${splits.length > 2 && s === max ? 'worst' : ''}">
        <span>#${i + 1}</span><span>${E.fmtClock(s, { tenths: true })}</span><span class="muted">${E.fmtClock(laps[i], { tenths: true })}</span></div>`).reverse().join('');
    }
  },
  act: {
    start() { startPause(S.stopwatch, { laps: [] }); },
    lap() {
      const r = S.stopwatch.run;
      if (!r || E.isPaused(r)) return;
      r.laps.push(E.elapsed(r, Date.now()));
      if (S.settings.sound) R.beep(R.SOUNDS.tick);
      save();
    },
    reset() {
      const r = S.stopwatch.run;
      if (!r) return;
      const el = E.elapsed(r, Date.now());
      S.stopwatch.run = null;
      if (el >= 5000) record('stopwatch', { start: r.startedAt, end: Date.now(), ms: el, label: `${r.laps.length} laps` });
      save(); rebuild();
    },
  },
  click() { this.act.start(); },
  long() { const r = S.stopwatch.run; if (r && !E.isPaused(r)) this.act.lap(); else this.act.reset(); },
};

// ----- pomodoro
views.pomodoro = {
  title: '🍅 Pomodoro',
  build() {
    const r = S.pomodoro.run, c = S.settings.pomo, dis = r ? 'disabled' : '';
    const num = (k, lbl, max) => `<label>${lbl}<input type="number" min="1" max="${max}" data-pomo="${k}" value="${c[k]}" ${dis}></label>`;
    return `<div class="phase" id="ph"></div>
      <div class="big" id="clk"></div>
      <div class="bar"><i id="bar"></i></div>
      <div class="dots" id="dots"></div>
      ${ctrl([['start', startLabel(r), 'primary'], ['skip', '⏭ Skip'], ['stop', '■ Stop']])}
      <details class="cfg"><summary>Durations (min)</summary><div class="grid4">
        ${num('work', 'Focus', 180)}${num('short', 'Short', 60)}${num('long', 'Long', 120)}${num('every', 'Rounds', 12)}</div></details>
      ${foot('pomodoro')}`;
  },
  update(now) {
    const r = S.pomodoro.run, c = S.settings.pomo;
    const st = r ? E.pomodoroAt(c, E.elapsed(r, now)) : { kind: 'work', remainingMs: c.work * 60000, phaseMs: c.work * 60000, round: 1, workDone: 0 };
    const name = st.kind === 'work' ? `Focus ${st.round}/${c.every}` : st.kind === 'long' ? 'Long break' : 'Short break';
    $('#ph').textContent = name + (r && E.isPaused(r) ? ' · paused' : '');
    $('#ph').className = 'phase ' + st.kind;
    $('#clk').textContent = E.fmtLeft(st.remainingMs);
    $('#bar').style.width = `${(st.remainingMs / st.phaseMs) * 100}%`;
    $('#bar').style.background = st.kind === 'work' ? 'var(--accent)' : '#2ecc71';
    const inCycle = st.workDone % c.every;
    const today = sessions.filter((s) => s.type === 'pomodoro' && s.completed && new Date(s.end).toDateString() === new Date(now).toDateString()).length;
    $('#dots').innerHTML = Array.from({ length: c.every }, (_, i) => `<i class="${i < inCycle ? 'f' : ''}"></i>`).join('') + `<span class="muted"> ${today} today</span>`;
  },
  act: {
    start() { startPause(S.pomodoro, { lastIdx: 0, skipped: [] }); },
    skip() {
      const r = S.pomodoro.run;
      if (!r) return;
      const c = S.settings.pomo, now = Date.now();
      const st = E.pomodoroAt(c, E.elapsed(r, now));
      if (st.kind === 'work') {
        r.skipped.push(st.index);
        const done = st.phaseMs - st.remainingMs;
        if (done >= 60000) record('pomodoro', { start: now - done, end: now, ms: done, completed: false, label: 'Focus block (cut short)' });
      }
      S.pomodoro.run = E.advanceRun(r, st.remainingMs);
      save(); rebuild();
    },
    stop() {
      const r = S.pomodoro.run;
      if (!r) return;
      const now = Date.now(), st = E.pomodoroAt(S.settings.pomo, E.elapsed(r, now));
      S.pomodoro.run = null;
      const done = st.phaseMs - st.remainingMs;
      if (st.kind === 'work' && done >= 60000) record('pomodoro', { start: now - done, end: now, ms: done, completed: false, label: 'Focus block (stopped)' });
      save(); rebuild();
    },
  },
  input(el) {
    const k = el.dataset.pomo, v = Math.round(+el.value);
    if (k && v >= 1) { S.settings.pomo[k] = v; save(); }
  },
  click() { this.act.start(); },
  long() { this.act.skip(); },
};

// ----- visual timer for time blindness
views.visual = {
  title: '◔ Visual timer',
  build() {
    const st = S.visual, idle = !st.run;
    return `<div class="pie-wrap"><div class="pie" id="pie"><div class="pie-in"><b id="vmin"></b><span id="vunit"></span></div></div>
        <div class="vside"><div id="vends" class="vends"></div><div id="vblocks" class="vblocks"></div></div></div>
      <div class="presets">${[5, 10, 15, 20, 25, 45, 60].map((m) => `<button data-act="preset" data-arg="${m}" ${idle ? '' : 'disabled'} class="${st.durMs === m * 60000 ? 'on' : ''}">${m}</button>`).join('')}</div>
      ${ctrl([['start', startLabel(st.run), 'primary'], ['reset', 'Reset']])}
      ${foot('visual')}`;
  },
  update(now) {
    const st = S.visual, rem = Math.max(0, st.run ? st.durMs - E.elapsed(st.run, now) : st.durMs);
    const frac = rem / st.durMs, col = E.visualColor(frac);
    const pie = $('#pie');
    pie.style.background = `conic-gradient(${col} ${frac * 360}deg, var(--surface2) 0)`;
    if (rem >= 60000) { $('#vmin').textContent = Math.ceil(rem / 60000); $('#vunit').textContent = 'min left'; }
    else { $('#vmin').textContent = Math.ceil(rem / 1000); $('#vunit').textContent = 'sec left'; }
    $('#vmin').style.color = col;
    $('#vends').innerHTML = st.run ? (E.isPaused(st.run) ? 'Paused' : `Ends<br><b>${clockTime(now + rem)}</b>`) : `Total<br><b>${E.fmtDur(st.durMs)}</b>`;
    // One block per 5 minutes left (per minute under 10), so the remaining time can be counted at a glance.
    const unit = st.durMs > 10 * 60000 ? 5 : 1;
    const total = Math.ceil(st.durMs / 60000 / unit), left = Math.ceil(rem / 60000 / unit);
    const key = `${total}:${left}:${col}`;
    const vb = $('#vblocks');
    if (vb.dataset.k !== key) {
      vb.dataset.k = key;
      vb.innerHTML = Array.from({ length: Math.min(total, 24) }, (_, i) => `<i style="background:${i < left ? col : 'var(--surface2)'}"></i>`).join('') + `<div class="muted">1 block = ${unit} min</div>`;
    }
  },
  act: {
    preset(m) { S.visual.durMs = m * 60000; save(); rebuild(); },
    start() { startPause(S.visual); },
    reset() { stopCountdown('visual'); },
  },
  wheel(d) { if (!S.visual.run) { S.visual.durMs = Math.min(180, Math.max(1, S.visual.durMs / 60000 + d)) * 60000; save(); rebuild(); } },
  click() { this.act.start(); },
  long() { this.act.reset(); },
};

// ----- chained routines / transitions
const activeRoutine = () => S.routines.find((x) => x.id === (S.routine.run?.routineId || S.routine.activeId)) || S.routines[0];
views.routine = {
  title: '🔗 Routines',
  build() {
    if (routineEdit) {
      const rt = routineEdit === 'new' ? { name: '', steps: [] } : S.routines.find((x) => x.id === routineEdit);
      return `<label>Name<input id="rname" value="${esc(rt.name)}" placeholder="Morning"></label>
        <label>Steps, one per line: name + minutes<textarea id="rsteps" rows="7" placeholder="Shower 10&#10;Get dressed 5&#10;Stretch 90s">${esc(E.stepsToText(rt.steps))}</textarea></label>
        ${ctrl([['saveR', 'Save', 'primary'], ['cancelR', 'Cancel']].concat(routineEdit !== 'new' ? [['delR', 'Delete', 'danger']] : []))}`;
    }
    const r = S.routine.run, rt = activeRoutine();
    if (!rt) return `<p class="muted">No routines yet.</p>${ctrl([['newR', '+ New routine', 'primary']])}`;
    const total = rt.steps.reduce((a, s) => a + s.min, 0) * 60000;
    const picker = r ? `<div class="rhead">${esc(rt.name)}</div>` :
      `<div class="rpick"><select id="rsel">${S.routines.map((x) => `<option value="${x.id}" ${x.id === rt.id ? 'selected' : ''}>${esc(x.name)}</option>`).join('')}</select>
        <button data-act="editR">✎</button><button data-act="newR">＋</button></div>
        <div class="muted">${rt.steps.length} steps · ${E.fmtDur(total)} · done ~${clockTime(Date.now() + total)}</div>`;
    return `${picker}
      <div class="rnow" id="rnow"></div>
      <div class="bar"><i id="bar"></i></div>
      ${ctrl([['start', startLabel(r), 'primary'], ['next', '⏭ Next'], ['stop', '■ Stop']])}
      <div class="steps" id="steps"></div>
      ${foot('routine')}`;
  },
  update(now) {
    if (routineEdit) return;
    const r = S.routine.run, rt = activeRoutine();
    if (!rt) return;
    const st = r ? E.routineAt(rt.steps, E.elapsed(r, now)) : null;
    const rn = $('#rnow');
    if (st && !st.done) {
      rn.innerHTML = `<div class="rstep">${esc(st.step.name)}</div><div class="big sm">${E.fmtLeft(st.remainingMs)}</div>
        <div class="muted">${st.next ? `next: ${esc(st.next.name)}` : 'last step'} · all done ${clockTime(now + st.totalRemainingMs)}${E.isPaused(r) ? ' · paused' : ''}</div>`;
      const warn = st.next && st.remainingMs <= S.settings.warnSec * 1000;
      rn.classList.toggle('warn', !!warn);
      $('#bar').style.width = `${(st.remainingMs / st.stepMs) * 100}%`;
    } else {
      rn.innerHTML = `<div class="muted">Side button to start. Each step flows into the next, with a heads-up ${secsLabel(S.settings.warnSec)} before each transition.</div>`;
      $('#bar').style.width = '0%';
    }
    const key = `${rt.id}:${st ? st.index : -1}`;
    const box = $('#steps');
    if (box.dataset.k !== key) {
      box.dataset.k = key;
      box.innerHTML = rt.steps.map((s, i) => `<div class="step ${st && i < st.index ? 'done' : ''} ${st && i === st.index ? 'cur' : ''}">
        <span>${st && i < st.index ? '✓' : i + 1}</span><span class="grow">${esc(s.name)}</span><span class="muted">${E.fmtDur(s.min * 60000)}</span></div>`).join('');
    }
  },
  act: {
    start() {
      const rt = activeRoutine();
      if (!rt || !rt.steps.length) return;
      startPause(S.routine, { routineId: rt.id, lastIdx: 0, warnIdx: -1 });
    },
    next() {
      const r = S.routine.run, rt = activeRoutine();
      if (!r || !rt) return;
      const st = E.routineAt(rt.steps, E.elapsed(r, Date.now()));
      if (!st.done) S.routine.run = E.advanceRun(r, st.remainingMs);
      save();
    },
    stop() {
      const r = S.routine.run, rt = activeRoutine();
      if (!r) return;
      const now = Date.now(), el = E.elapsed(r, now);
      const st = E.routineAt(rt.steps, el);
      S.routine.run = null;
      if (el >= 30000) record('routine', { start: r.startedAt, end: now, ms: el, completed: false, label: `${rt.name} (stopped at step ${st.index + 1}/${rt.steps.length})` });
      save(); rebuild();
    },
    editR() { routineEdit = activeRoutine().id; rebuild(); },
    newR() { routineEdit = 'new'; rebuild(); },
    cancelR() { routineEdit = null; rebuild(); },
    saveR() {
      const name = $('#rname').value.trim() || 'Routine';
      const steps = E.parseSteps($('#rsteps').value);
      if (!steps.length) { toast('Add at least one step, e.g. "Shower 10"'); return; }
      if (routineEdit === 'new') { const id = E.uid(); S.routines.push({ id, name, steps }); S.routine.activeId = id; }
      else Object.assign(S.routines.find((x) => x.id === routineEdit), { name, steps });
      routineEdit = null; save(); rebuild();
    },
    delR(_, btn) {
      if (!btn.dataset.sure) { btn.dataset.sure = 1; btn.textContent = 'Sure?'; return; }
      S.routines = S.routines.filter((x) => x.id !== routineEdit);
      S.routine.activeId = S.routines[0]?.id || null;
      routineEdit = null; save(); rebuild();
    },
  },
  change(el) { if (el.id === 'rsel') { S.routine.activeId = el.value; save(); rebuild(); } },
  wheel(d) {
    if (S.routine.run || routineEdit || !S.routines.length) return;
    const i = S.routines.findIndex((x) => x.id === activeRoutine().id);
    S.routine.activeId = S.routines[(i + d + S.routines.length) % S.routines.length].id;
    save(); rebuild();
  },
  click() { if (!routineEdit) this.act.start(); },
  long() { if (!routineEdit) this.act.next(); },
};

// ----- micro-break / ergonomic
views.micro = {
  title: '🧘 Micro-break',
  build() {
    const r = S.micro.run, c = S.settings.micro, dis = r ? 'disabled' : '';
    const sel = (k, opts, fmt) => `<select data-micro="${k}" ${dis}>${opts.map((v) => `<option value="${v}" ${c[k] === v ? 'selected' : ''}>${fmt(v)}</option>`).join('')}</select>`;
    return `<div class="micro" id="mbox"></div>
      <div class="bar"><i id="bar"></i></div>
      <div class="mcfg">Break every ${sel('workMin', [10, 15, 20, 25, 30, 45, 60, 90], (v) => v + ' min')} for ${sel('breakSec', [20, 30, 60, 120, 300], (v) => secsLabel(v))}</div>
      ${ctrl([['start', startLabel(r), 'primary'], ['skip', '⏭ Break now'], ['stop', '■ Stop']])}
      ${foot('micro')}`;
  },
  update(now) {
    const r = S.micro.run, c = S.settings.micro;
    const st = r ? E.microAt(c, E.elapsed(r, now)) : null;
    const box = $('#mbox');
    if (!st) box.innerHTML = `<div class="muted">Work in focused stretches. Every ${c.workMin} min you get a ${secsLabel(c.breakSec)} ergonomic break: eyes, posture, stretch, water.</div>`;
    else if (st.inBreak) box.innerHTML = `<div class="mtip">${esc(st.tip)}</div><div class="big sm">${E.fmtLeft(st.remainingMs)}</div>`;
    else box.innerHTML = `<div class="muted">Next break in</div><div class="big">${E.fmtLeft(st.remainingMs)}</div><div class="muted">${st.breaksDone} breaks taken${E.isPaused(r) ? ' · paused' : ''}</div>`;
    box.classList.toggle('brk', !!st?.inBreak);
    $('#bar').style.width = st ? `${(st.remainingMs / st.phaseMs) * 100}%` : '0%';
    $('#bar').style.background = st?.inBreak ? '#2ecc71' : 'var(--accent)';
    $('#b-skip').textContent = st?.inBreak ? '⏭ End break' : '⏭ Break now';
  },
  act: {
    start() { startPause(S.micro, { lastKey: 0 }); },
    skip() {
      const r = S.micro.run;
      if (!r) return;
      const st = E.microAt(S.settings.micro, E.elapsed(r, Date.now()));
      S.micro.run = E.advanceRun(r, st.remainingMs);
      save();
    },
    stop() {
      const r = S.micro.run;
      if (!r) return;
      const now = Date.now(), el = E.elapsed(r, now), st = E.microAt(S.settings.micro, el);
      S.micro.run = null;
      if (el >= 60000) record('micro', { start: r.startedAt, end: now, ms: el, label: `${st.breaksDone} breaks` });
      save(); rebuild();
    },
  },
  change(el) { const k = el.dataset.micro; if (k) { S.settings.micro[k] = +el.value; save(); rebuild(); } },
  click() { this.act.start(); },
  long() { this.act.skip(); },
};

// ----- countdowns to dates
views.dates = {
  title: '📅 Countdowns',
  build() {
    const now = Date.now();
    const list = E.sortDates(S.dates, now).map((d) => {
      const u = E.untilDate(d.at, now);
      const when = new Date(d.at).toLocaleString([], { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', ...(d.at.length > 10 && !d.at.endsWith('T00:00') ? { hour: '2-digit', minute: '2-digit' } : {}) });
      const last = [...sessions].reverse().find((s) => s.type === 'dates' && s.ref === d.id && s.score != null);
      return `<div class="drow ${u.past ? 'past' : ''}">
        <div class="grow"><div class="dname">${esc(d.name)}</div><div class="muted">${when}</div></div>
        <div class="dleft" data-at="${esc(d.at)}">${E.fmtUntil(d.at, now)}</div>
        <button data-act="rate" data-arg="${d.id}" title="Rate readiness" style="color:${E.scoreColor(last?.score)}">${last ? last.score : '★'}</button>
        <button data-act="del" data-arg="${d.id}">✕</button></div>`;
    }).join('');
    return `<form id="dform" class="dform" autocomplete="off">
        <input id="dname" placeholder="Event name" maxlength="40" required>
        <div class="drow2"><input id="ddate" type="date" required><input id="dtime" type="time"><button class="primary">＋</button></div>
      </form>
      <div id="dlist">${list || '<p class="muted">Add as many dates as you like: birthdays, deadlines, trips. ★ rates how ready you feel.</p>'}</div>
      ${foot('dates')}`;
  },
  update(now) {
    document.querySelectorAll('.dleft').forEach((el) => { el.textContent = E.fmtUntil(el.dataset.at, now); });
  },
  submit() {
    const name = $('#dname').value.trim(), date = $('#ddate').value, time = $('#dtime').value || '00:00';
    if (!name || !date) return;
    const at = `${date}T${time}`;
    S.dates.push({ id: E.uid(), name, at, fired: new Date(at).getTime() <= Date.now() });
    save(); rebuild();
  },
  act: {
    del(id, btn) {
      if (!btn.dataset.sure) { btn.dataset.sure = 1; btn.textContent = '?'; return; }
      S.dates = S.dates.filter((d) => d.id !== id); save(); rebuild();
    },
    rate(id) {
      const d = S.dates.find((x) => x.id === id);
      const s = record('dates', { start: Date.now(), end: Date.now(), ms: 0, label: d.name, drop: true });
      s.ref = id;
    },
  },
  wheel(d) { $('#main').scrollBy({ top: d * 44, behavior: 'smooth' }); },
};

// ----- history
views.history = {
  title: 'History',
  build() {
    histVer = statsVer;
    const rows = [...sessions].reverse().slice(0, 80).map((s) => `<div class="hrow">
      <span class="hic">${E.TYPES[s.type]?.icon || '?'}</span>
      <div class="grow"><div class="t">${esc(s.label || E.TYPES[s.type]?.name)}</div>
        <div class="muted">${new Date(s.end).toLocaleString([], { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })}${s.ms ? ' · ' + E.fmtDur(s.ms) : ''}${s.completed ? '' : ' · partial'}</div></div>
      <button class="chip" data-act="rerate" data-arg="${s.id}" style="border-color:${E.scoreColor(s.score)};color:${E.scoreColor(s.score)}">${s.score ?? 'rate'}</button>
      <button data-act="delS" data-arg="${s.id}">✕</button></div>`).join('');
    return rows || '<p class="muted">No sessions yet.</p>';
  },
  update() { if (histVer !== statsVer) { const sc = $('#main').scrollTop; rebuild(); $('#main').scrollTop = sc; } },
  act: {
    rerate(id) { rateSession(id); },
    delS(id, btn) {
      if (!btn.dataset.sure) { btn.dataset.sure = 1; btn.textContent = '?'; return; }
      sessions = sessions.filter((s) => s.id !== id); changed();
    },
  },
  wheel(d) { $('#main').scrollBy({ top: d * 40, behavior: 'smooth' }); },
};

// ----- settings
views.settings = {
  title: '⚙ Settings',
  build() {
    const s = S.settings;
    const cb = (k, l) => `<label class="row"><input type="checkbox" data-set="${k}" ${s[k] ? 'checked' : ''}> ${l}</label>`;
    return `<h4>Theme</h4><div class="themes">${THEMES.map(([k, name, bg, ac]) => `<button data-act="theme" data-arg="${k}" class="th ${s.theme === k ? 'on' : ''}" style="background:${bg};color:${ac};border-color:${s.theme === k ? ac : 'var(--line)'}"><i style="background:${ac}"></i>${name}</button>`).join('')}</div>
      <h4>Behaviour</h4>${cb('askRating', 'Ask for an effectiveness score after each session')}
      ${cb('sound', 'Sound alerts')}${cb('vibrate', 'Vibrate (if supported)')}
      ${cb('voice', 'Announce with the r1 voice (slower, uses the r1 assistant)')}
      <label>Routine heads-up before each transition
        <select data-set="warnSec">${[0, 30, 60, 120, 300].map((v) => `<option value="${v}" ${s.warnSec === v ? 'selected' : ''}>${v ? secsLabel(v) : 'off'}</option>`).join('')}</select></label>
      <h4>Voice (for post-its and reminders)</h4>
      <div class="muted" id="vmode">${{ webspeech: '✓ Using the built-in speech recognition', whisper: '✓ Using your speech-to-text key', typed: 'Not set up: this device has no built-in speech recognition, so add a key below.' }[voice.mode()]}</div>
      <label>Language<select data-stt="lang">${[['en-US', 'English (US)'], ['en-IN', 'English (India)'], ['en-GB', 'English (UK)'], ['hi-IN', 'Hindi']].map(([v, l]) => `<option value="${v}" ${s.stt.lang === v ? 'selected' : ''}>${l}</option>`).join('')}</select></label>
      <label>Speech-to-text endpoint (Whisper-compatible)<input data-stt="endpoint" value="${esc(s.stt.endpoint)}" placeholder="https://api.groq.com/openai/v1/audio/transcriptions"></label>
      <div class="two"><label>Model<input data-stt="model" value="${esc(s.stt.model)}" placeholder="whisper-1"></label>
        <label>API key<input data-sttkey type="password" value="${sttKey ? '••••••••' : ''}" placeholder="paste key"></label></div>
      <p class="muted">OpenAI: api.openai.com/v1/audio/transcriptions, model whisper-1. Groq (free tier): api.groq.com/openai/v1/audio/transcriptions, model whisper-large-v3-turbo.</p>
      <button class="wide" data-act="test">Test alert</button>
      <button class="wide danger" data-act="clear">Clear all history</button>
      <p class="muted" style="margin-top:8px">Timers keep running from timestamps, so you can close the creation; reopen it to see where they are. Alerts only ring while it is open.<br>Controls: wheel = adjust/select · side button = start/pause · hold = lap/skip/next.</p>`;
  },
  change(el) {
    if (el.dataset.stt) { S.settings.stt[el.dataset.stt] = el.value.trim(); save(); $('#vmode').textContent = voice.mode() === 'typed' ? 'Not set up yet' : '✓ Voice ready'; return; }
    if (el.hasAttribute('data-sttkey')) {
      if (el.value.includes('•')) return;
      sttKey = el.value.trim(); R.setJSON('sttKey', sttKey, { secure: true });
      $('#vmode').textContent = voice.mode() === 'typed' ? 'Not set up yet' : '✓ Voice ready';
      return;
    }
    const k = el.dataset.set;
    if (!k) return;
    S.settings[k] = el.type === 'checkbox' ? el.checked : +el.value;
    save();
  },
  act: {
    theme(k) { S.settings.theme = k; applyTheme(); save(); rebuild(); },
    test() { R.unlockAudio(); notify('This is how alerts look', { sound: 'done' }); },
    clear(_, btn) {
      if (!btn.dataset.sure) { btn.dataset.sure = 1; btn.textContent = 'Tap again to delete all sessions'; return; }
      sessions = []; S.pending = []; changed(); toast('History cleared'); rebuild();
    },
  },
};

// ----- post-its and reminders
Object.assign(views, notesViews({
  get S() { return S; }, esc, save, voice, go: (v) => go(v), rebuild: () => rebuild(), toast,
  scroll: (px) => $('#main').scrollBy({ top: px, behavior: 'smooth' }),
}));

// ---------------------------------------------------------------- navigation
const PARENT = { start: null, home: 'start', notes: 'start', reminders: 'start', settings: 'start', history: 'home', cats: 'notes', noteEdit: null };
const parentOf = (v) => (v in PARENT ? PARENT[v] : 'home');
let editFrom = 'notes';
function go(v) {
  if (v === 'noteEdit') editFrom = cur;
  cur = v;
  if (v !== 'routine') routineEdit = null;
  $('#back').classList.toggle('hidden', v === 'start');
  $('#gear').classList.toggle('hidden', v !== 'start');
  $('#title').textContent = views[v].title;
  $('#main').scrollTop = 0;
  rebuild();
}
function rebuild() {
  $('#main').innerHTML = views[cur].build();
  views[cur].update?.(Date.now());
}

function wire() {
  const main = $('#main');
  document.addEventListener('pointerdown', R.unlockAudio, { once: true });
  $('#back').addEventListener('click', () => go(cur === 'noteEdit' ? editFrom : parentOf(cur)));
  $('#gear').addEventListener('click', () => go('settings'));
  main.addEventListener('click', (e) => {
    const b = e.target.closest('[data-act]');
    if (!b || b.disabled) return;
    const act = b.dataset.act, arg = b.dataset.arg;
    if (act === 'go') { if (E.TYPE_KEYS.includes(arg)) homeSel = E.TYPE_KEYS.indexOf(arg); go(arg); return; }
    if (act === 'rateLatest') { const s = [...sessions].reverse().find((x) => x.score == null); if (s) rateSession(s.id); return; }
    const fn = views[cur].act?.[act];
    if (fn) fn.call(views[cur].act, isNaN(+arg) || arg === '' || arg == null ? arg : +arg, b);
  });
  main.addEventListener('change', (e) => views[cur].change?.(e.target));
  main.addEventListener('input', (e) => views[cur].input?.(e.target));
  main.addEventListener('submit', (e) => { e.preventDefault(); views[cur].submit?.(e.target); });

  $('#rt-range').addEventListener('input', showVal);
  $('#rt-save').addEventListener('click', () => closeRating(+$('#rt-range').value));
  $('#rt-skip').addEventListener('click', () => closeRating(null));

  const wheel = (d) => {
    if (rating) { const r = $('#rt-range'); r.value = Math.max(0, Math.min(10, +r.value + d)); showVal(); return; }
    views[cur].wheel?.(d);
  };
  // Lists move down when the wheel rolls down; values go up when it rolls up.
  const LISTY = ['start', 'home', 'dates', 'history', 'routine', 'notes', 'noteEdit', 'cats', 'reminders'];
  R.onHardware({
    scrollUp: () => wheel(LISTY.includes(cur) ? -1 : 1),
    scrollDown: () => wheel(LISTY.includes(cur) ? 1 : -1),
    sideClick: () => { R.unlockAudio(); if (rating) closeRating(+$('#rt-range').value); else views[cur].click?.call(views[cur]); },
    longPress: () => { if (rating) closeRating(null); else views[cur].long?.call(views[cur]); },
    longPressEnd: () => { if (!rating) views[cur].longEnd?.call(views[cur]); },
  });
}

async function boot() {
  const st = await R.getJSON('state');
  if (st && st.v === 1) {
    const d = DEFAULT_STATE();
    S = { ...d, ...st, notes: st.notes?.cats?.length ? { ...d.notes, ...st.notes } : d.notes, settings: { ...d.settings, ...st.settings, stt: { ...d.settings.stt, ...st.settings?.stt }, pomo: { ...d.settings.pomo, ...st.settings?.pomo }, micro: { ...d.settings.micro, ...st.settings?.micro } } };
  }
  sessions = (await R.getJSON('sessions')) || [];
  sttKey = (await R.getJSON('sttKey', { secure: true })) || '';
  applyTheme();
  wire();
  go('start');
  processEvents(Date.now());
  openRating();
  setInterval(() => {
    const now = Date.now();
    processEvents(now);
    if (!(cur === 'routine' && routineEdit)) views[cur].update?.(now);
    R.keepAwake(anyRunning());
  }, 200);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) processEvents(Date.now()); });
}
boot();

// exposed for debugging in a desktop browser
window.__td = { get S() { return S; }, get sessions() { return sessions; } };
