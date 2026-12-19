// Pure timing and statistics logic. No DOM, so it runs under `node --test`.
// Every timer is a "run": { startedAt, pausedAt, pausedMs }. All state is derived from timestamps,
// so timers keep correct time while the creation is closed or the r1 screen is off.

export const TYPES = {
  timer: { name: 'Timer', icon: '⏲' },
  stopwatch: { name: 'Lap counter', icon: '⏱' },
  pomodoro: { name: 'Pomodoro', icon: '🍅' },
  visual: { name: 'Visual timer', icon: '◔' },
  routine: { name: 'Routines', icon: '🔗' },
  micro: { name: 'Micro-break', icon: '🧘' },
  dates: { name: 'Countdowns', icon: '📅' },
};
export const TYPE_KEYS = Object.keys(TYPES);

// ---------- runs ----------
export const newRun = (now, extra = {}) => ({ startedAt: now, pausedAt: null, pausedMs: 0, ...extra });
export const isPaused = (run) => !!run && run.pausedAt != null;
export const pauseRun = (run, now) => (run && run.pausedAt == null ? { ...run, pausedAt: now } : run);
export const resumeRun = (run, now) =>
  run && run.pausedAt != null ? { ...run, pausedMs: run.pausedMs + (now - run.pausedAt), pausedAt: null } : run;
export const elapsed = (run, now) => (run ? Math.max(0, (run.pausedAt ?? now) - run.startedAt - run.pausedMs) : 0);
// Jump forward by `ms` of run time (used for "skip to next phase/step").
export const advanceRun = (run, ms) => ({ ...run, startedAt: run.startedAt - ms });

// ---------- formatting ----------
const pad = (n) => String(n).padStart(2, '0');
export function fmtClock(ms, { tenths = false } = {}) {
  const neg = ms < 0;
  ms = Math.abs(ms);
  const total = Math.floor(ms / 1000);
  const h = Math.floor(total / 3600), m = Math.floor((total % 3600) / 60), s = total % 60;
  let out = h ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
  if (tenths) out += '.' + Math.floor((ms % 1000) / 100);
  return (neg ? '-' : '') + out;
}
// Countdown display rounds up, so "00:00" only shows once time is really up.
export const fmtLeft = (ms) => fmtClock(Math.max(0, Math.ceil(ms / 1000) * 1000));
export function fmtDur(ms) {
  const s = Math.round(ms / 1000);
  if (s < 60) return `${s}s`;
  const m = Math.round(s / 60);
  if (m < 60) return `${m}m`;
  const h = Math.floor(m / 60);
  return `${h}h ${pad(m % 60)}m`;
}

// ---------- pomodoro ----------
export const DEFAULT_POMO = { work: 25, short: 5, long: 15, every: 4 };
export function pomodoroPhases(cfg = DEFAULT_POMO) {
  const out = [];
  for (let i = 0; i < cfg.every; i++) {
    out.push({ kind: 'work', ms: cfg.work * 60000 });
    out.push(i === cfg.every - 1 ? { kind: 'long', ms: cfg.long * 60000 } : { kind: 'short', ms: cfg.short * 60000 });
  }
  return out;
}
export const pomodoroKindAt = (cfg, index) => { const ph = pomodoroPhases(cfg); return ph[index % ph.length].kind; };
export function pomodoroAt(cfg, el) {
  const ph = pomodoroPhases(cfg);
  const cycle = ph.reduce((a, p) => a + p.ms, 0);
  const n = Math.floor(el / cycle);
  let r = el - n * cycle, i = 0;
  while (r >= ph[i].ms) { r -= ph[i].ms; i++; }
  const workBefore = ph.slice(0, i).filter((p) => p.kind === 'work').length;
  return {
    index: n * ph.length + i,
    kind: ph[i].kind,
    phaseMs: ph[i].ms,
    remainingMs: ph[i].ms - r,
    workDone: n * cfg.every + workBefore, // completed focus blocks
    round: workBefore + (ph[i].kind === 'work' ? 1 : 0) || cfg.every,
  };
}

// ---------- chained routines ----------
export function routineAt(steps, el) {
  const totalMs = steps.reduce((a, s) => a + s.min * 60000, 0);
  let r = el;
  for (let i = 0; i < steps.length; i++) {
    const ms = steps[i].min * 60000;
    if (r < ms) {
      return { done: false, index: i, step: steps[i], next: steps[i + 1] || null, stepMs: ms,
        remainingMs: ms - r, totalMs, totalRemainingMs: totalMs - el };
    }
    r -= ms;
  }
  return { done: true, index: steps.length, step: null, next: null, stepMs: 0, remainingMs: 0, totalMs, totalRemainingMs: 0 };
}
// One step per line: "Shower 10", "Brush teeth - 3 min", "Stretch 90s". No number = 5 min.
export function parseSteps(text) {
  const out = [];
  for (const raw of String(text).split(/\n/)) {
    const line = raw.trim();
    if (!line) continue;
    const m = line.match(/^(.*?)[\s,:\-–]*(\d+(?:\.\d+)?)\s*(m|min|mins|minutes?|s|secs?|seconds?)?\.?$/i);
    if (m && m[1].trim()) {
      let min = parseFloat(m[2]);
      if (m[3] && /^s/i.test(m[3])) min = min / 60;
      if (min > 0) out.push({ name: m[1].trim(), min: Math.round(min * 100) / 100 });
    } else {
      out.push({ name: line, min: 5 });
    }
  }
  return out;
}
export const stepsToText = (steps) =>
  steps.map((s) => (s.min < 1 ? `${s.name} ${Math.round(s.min * 60)}s` : `${s.name} ${s.min}`)).join('\n');

// ---------- micro-breaks ----------
export const DEFAULT_MICRO = { workMin: 30, breakSec: 60 };
export const TIPS = [
  '20-20-20: look at something 20 feet away for 20 seconds',
  'Roll your shoulders back slowly, 10 times',
  'Stand up and stretch tall, arms overhead',
  'Wrist circles both ways, then shake out your hands',
  'Tuck your chin, then tilt your head side to side',
  'Drink some water',
  'Walk around for a minute',
  'Blink slowly 10 times, then close your eyes',
  'Posture check: feet flat, back supported, screen at eye level',
  'Breathe: in for 4, hold for 4, out for 6',
];
export function microAt(cfg, el) {
  const work = cfg.workMin * 60000, br = cfg.breakSec * 1000, cyc = work + br;
  const n = Math.floor(el / cyc), r = el - n * cyc, inBreak = r >= work;
  return { inBreak, cycle: n, key: n * 2 + (inBreak ? 1 : 0), breaksDone: n,
    remainingMs: inBreak ? cyc - r : work - r, phaseMs: inBreak ? br : work, tip: TIPS[n % TIPS.length] };
}

// ---------- date countdowns ----------
export function untilDate(at, now) {
  const ms = new Date(at).getTime() - now;
  const a = Math.abs(ms);
  return { past: ms < 0, ms, days: Math.floor(a / 86400000), hours: Math.floor((a % 86400000) / 3600000),
    minutes: Math.floor((a % 3600000) / 60000), seconds: Math.floor((a % 60000) / 1000) };
}
export function fmtUntil(at, now) {
  const u = untilDate(at, now);
  const s = u.days ? `${u.days}d ${u.hours}h` : u.hours ? `${u.hours}h ${u.minutes}m` : `${u.minutes}m ${u.seconds}s`;
  return u.past ? `${s} ago` : s;
}
export function sortDates(dates, now) {
  const t = (d) => new Date(d.at).getTime();
  const up = dates.filter((d) => t(d) >= now).sort((a, b) => t(a) - t(b));
  const past = dates.filter((d) => t(d) < now).sort((a, b) => t(b) - t(a));
  return [...up, ...past];
}

// ---------- effectiveness ----------
// Session: { id, type, start, end, ms, completed, score (0-10 or null), label }
const weight = (s) => Math.max(1, s.ms / 60000); // minutes, at least 1 (so date ratings count)
const dayKey = (t) => { const d = new Date(t); return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`; };

export function aggregate(sessions, now, days = 7) {
  const byType = {};
  for (const k of TYPE_KEYS) byType[k] = { count: 0, ms: 0, rated: 0, sum: 0, wsum: 0, wscore: 0, effMs: 0, recent: [] };
  let wsum = 0, wscore = 0, totalMs = 0, rated = 0;
  const sorted = [...sessions].sort((a, b) => a.end - b.end);
  for (const s of sorted) {
    const t = byType[s.type];
    if (!t) continue;
    t.count++; t.ms += s.ms; totalMs += s.ms;
    if (s.score != null) {
      const w = weight(s);
      t.rated++; t.sum += s.score; t.wsum += w; t.wscore += w * s.score; t.effMs += (s.ms * s.score) / 10;
      t.recent.push(s.score);
      wsum += w; wscore += w * s.score; rated++;
    }
  }
  for (const k of TYPE_KEYS) {
    const t = byType[k];
    t.avg = t.rated ? t.sum / t.rated : null;
    t.weighted = t.wsum ? t.wscore / t.wsum : null;
    t.recent = t.recent.slice(-8);
    delete t.sum; delete t.wsum; delete t.wscore;
  }
  // Daily usage for the last `days` days, oldest first.
  const daily = [];
  const today = new Date(now); today.setHours(0, 0, 0, 0);
  for (let i = days - 1; i >= 0; i--) {
    const d = new Date(today); d.setDate(d.getDate() - i);
    daily.push({ key: dayKey(d), label: 'SMTWTFS'[d.getDay()], ms: 0, n: 0, scoreSum: 0, rated: 0 });
  }
  const idx = Object.fromEntries(daily.map((d, i) => [d.key, i]));
  const activeDays = new Set();
  for (const s of sessions) {
    activeDays.add(dayKey(s.end));
    const i = idx[dayKey(s.end)];
    if (i == null) continue;
    daily[i].ms += s.ms; daily[i].n++;
    if (s.score != null) { daily[i].scoreSum += s.score; daily[i].rated++; }
  }
  for (const d of daily) { d.avg = d.rated ? d.scoreSum / d.rated : null; delete d.scoreSum; }
  // Streak: consecutive days with any session, ending today (or yesterday if nothing yet today).
  let streak = 0;
  const cur = new Date(today);
  if (!activeDays.has(dayKey(cur))) cur.setDate(cur.getDate() - 1);
  while (activeDays.has(dayKey(cur))) { streak++; cur.setDate(cur.getDate() - 1); }

  const score = wsum ? wscore / wsum : null;
  return {
    byType, daily, streak, totalMs, count: sessions.length, rated, unrated: sessions.length - rated,
    score, // 0-10, weighted by minutes used
    pct: score == null ? null : Math.round(score * 10),
    insight: insight(byType),
  };
}

export function insight(byType) {
  const scored = TYPE_KEYS.filter((k) => byType[k].rated > 0).map((k) => ({ k, v: byType[k].avg }));
  if (!scored.length) return 'Finish a session and rate it to see your effectiveness.';
  scored.sort((a, b) => b.v - a.v);
  const best = scored[0];
  const most = TYPE_KEYS.reduce((a, k) => (byType[k].ms > byType[a].ms ? k : a), TYPE_KEYS[0]);
  let out = `Most effective: ${TYPES[best.k].name} (${best.v.toFixed(1)}/10).`;
  if (scored.length > 1) {
    const worst = scored[scored.length - 1];
    if (best.v - worst.v >= 1) out += ` Weakest: ${TYPES[worst.k].name} (${worst.v.toFixed(1)}).`;
  }
  if (most !== best.k && byType[most].ms > 0 && byType[best.k].ms < byType[most].ms / 2)
    out += ` You use ${TYPES[most].name} most; try ${TYPES[best.k].name} more.`;
  return out;
}

export const scoreColor = (v) => (v == null ? '#555' : v >= 7 ? '#2ecc71' : v >= 4 ? '#f1c40f' : '#e74c3c');
// Visual timer colour by fraction of time left.
export const visualColor = (frac) => (frac > 0.5 ? '#2ecc71' : frac > 0.2 ? '#f1c40f' : '#e74c3c');
export const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 7);
