// Reading analytics: rates, frequency, completion prediction, habits, recommendations.
// Pure functions over the sync log. The Android app can port these 1:1.

import { toPercent, toPage } from './model.js';

const DAY = 86400000;
export const DEFAULTS = { maxSessionHours: 6, stalledDays: 14, minRateMinutes: 2 };

const dayKey = (d) => new Date(d).toISOString().slice(0, 10);

// One closed session -> normalized numbers.
export function sessionMetrics(s, item, opts = DEFAULTS) {
  const start = Date.parse(s.startedAt);
  const end = Date.parse(s.endedAt);
  let minutes = Math.max(0, (end - start) / 60000);
  // A forgotten "stop" would wreck the rate; cap it and flag it.
  const capped = minutes > opts.maxSessionHours * 60;
  if (capped) minutes = opts.maxSessionHours * 60;
  const sp = toPage(item, s.startPage, s.startPercent);
  const ep = toPage(item, s.endPage, s.endPercent);
  const spc = toPercent(item, s.startPage, s.startPercent);
  const epc = toPercent(item, s.endPage, s.endPercent);
  const pages = sp != null && ep != null ? Math.max(0, ep - sp) : null;
  const percent = spc != null && epc != null ? Math.max(0, epc - spc) : null;
  return { minutes, capped, pages, percent, start, end };
}

export function itemStats(log, item, now = new Date(), opts = DEFAULTS) {
  const all = log.sessions.filter((s) => s.itemId === item.id && !s.deleted);
  const closed = all.filter((s) => s.endedAt).sort((a, b) => a.startedAt.localeCompare(b.startedAt));
  const open = all.find((s) => !s.endedAt) || null;
  const ms = closed.map((s) => sessionMetrics(s, item, opts));
  const totalMinutes = ms.reduce((a, m) => a + m.minutes, 0);
  // Sessions shorter than minRateMinutes (e.g. a quick correction) would give absurd speeds.
  const minM = opts.minRateMinutes ?? DEFAULTS.minRateMinutes;
  const timedPages = ms.filter((m) => m.pages != null && m.minutes >= minM);
  const timedPct = ms.filter((m) => m.percent != null && m.minutes >= minM);
  const pagesRead = timedPages.reduce((a, m) => a + m.pages, 0);
  const percentRead = timedPct.reduce((a, m) => a + m.percent, 0);
  const minsP = timedPages.reduce((a, m) => a + m.minutes, 0);
  const minsPc = timedPct.reduce((a, m) => a + m.minutes, 0);
  const pagesPerHour = minsP > 0 ? pagesRead / (minsP / 60) : null;
  const percentPerHour = minsPc > 0 ? percentRead / (minsPc / 60) : null;

  // Current position = furthest known point (latest end, or the open session's start).
  let currentPercent = null; let currentPage = null;
  for (const s of [...closed, ...(open ? [open] : [])]) {
    const pc = s.endedAt ? toPercent(item, s.endPage, s.endPercent) : toPercent(item, s.startPage, s.startPercent);
    const pg = s.endedAt ? toPage(item, s.endPage, s.endPercent) : toPage(item, s.startPage, s.startPercent);
    if (pc != null) currentPercent = pc;
    if (pg != null) currentPage = pg;
  }
  const finished = item.status === 'FINISHED' || (currentPercent != null && currentPercent >= 99.5);

  const days = [...new Set(closed.map((s) => dayKey(s.startedAt)))].sort();
  const firstStart = all.length ? all.map((s) => s.startedAt).sort()[0] : null;
  const lastRead = closed.length ? closed[closed.length - 1].endedAt : null;
  const spanDays = firstStart ? Math.max(1, (now - Date.parse(firstStart)) / DAY) : null;
  const gaps = days.slice(1).map((d, i) => (Date.parse(d) - Date.parse(days[i])) / DAY);
  const avgGapDays = gaps.length ? gaps.reduce((a, b) => a + b, 0) / gaps.length : null;
  const sessionsPerWeek = spanDays ? closed.length / Math.max(1, spanDays / 7) : 0;
  const daysSinceLastRead = lastRead ? (now - Date.parse(lastRead)) / DAY : null;

  // Prediction: remaining work / (reading speed x reading time per calendar day).
  let remainingPercent = currentPercent != null ? Math.max(0, 100 - currentPercent) : null;
  let hoursLeft = null; let daysToFinish = null; let predictedFinish = null;
  if (!finished && remainingPercent != null && percentPerHour) {
    hoursLeft = remainingPercent / percentPerHour;
    const minutesPerDay = spanDays ? totalMinutes / spanDays : 0;
    if (minutesPerDay > 0) {
      daysToFinish = Math.ceil(hoursLeft * 60 / minutesPerDay);
      predictedFinish = dayKey(now.getTime() + daysToFinish * DAY);
    }
  } else if (!finished && closed.length && remainingPercent != null && spanDays && currentPercent > 0) {
    // No timed sessions with percent data: fall back to calendar pace.
    const perDay = currentPercent / spanDays;
    daysToFinish = Math.ceil(remainingPercent / perDay);
    predictedFinish = dayKey(now.getTime() + daysToFinish * DAY);
  }
  if (finished) remainingPercent = 0;

  return {
    itemId: item.id, title: item.title, kind: item.kind, genre: item.genre || null,
    sessions: closed.length, openSessionId: open?.id || null,
    totalMinutes: round(totalMinutes), avgSessionMinutes: closed.length ? round(totalMinutes / closed.length) : null,
    pagesRead, percentRead: round(percentRead),
    pagesPerHour: round(pagesPerHour), percentPerHour: round(percentPerHour),
    currentPage, currentPercent: round(currentPercent), remainingPercent: round(remainingPercent),
    readingDays: days.length, sessionsPerWeek: round(sessionsPerWeek), avgGapDays: round(avgGapDays),
    firstStarted: firstStart, lastRead, daysSinceLastRead: round(daysSinceLastRead),
    hoursLeft: round(hoursLeft), daysToFinish, predictedFinish, finished,
    stalled: !finished && daysSinceLastRead != null && daysSinceLastRead > opts.stalledDays && !open,
    cappedSessions: ms.filter((m) => m.capped).length,
  };
}

function round(x, d = 1) { return x == null || Number.isNaN(x) ? null : Math.round(x * 10 ** d) / 10 ** d; }

const BUCKETS = [[5, 12, 'morning'], [12, 17, 'afternoon'], [17, 22, 'evening']];
function timeOfDay(ts) {
  const h = new Date(ts).getHours();
  for (const [a, b, n] of BUCKETS) if (h >= a && h < b) return n;
  return 'night';
}
const WEEKDAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

export function overallStats(log, now = new Date(), opts = DEFAULTS) {
  const items = log.items.filter((i) => !i.deleted);
  const per = items.map((i) => itemStats(log, i, now, opts));
  const closed = log.sessions.filter((s) => !s.deleted && s.endedAt);
  const itemById = new Map(items.map((i) => [i.id, i]));
  const sum = (arr, f) => arr.reduce((a, x) => a + (f(x) || 0), 0);

  const byKind = {}; const byGenre = {}; const byTime = {}; const byWeekday = {}; const byAuthor = {};
  for (const s of closed) {
    const it = itemById.get(s.itemId);
    if (!it) continue;
    const m = sessionMetrics(s, it, opts);
    const add = (obj, k) => { obj[k] = round((obj[k] || 0) + m.minutes); };
    add(byKind, it.kind);
    add(byGenre, it.genre || 'Unknown');
    add(byTime, timeOfDay(s.startedAt));
    add(byWeekday, WEEKDAYS[new Date(s.startedAt).getDay()]);
    if (it.author) add(byAuthor, it.author);
  }

  // Streak: consecutive days with at least one session, ending today or yesterday.
  const daySet = new Set(closed.map((s) => dayKey(s.startedAt)));
  let streak = 0;
  let d = now.getTime();
  if (!daySet.has(dayKey(d))) d -= DAY;
  while (daySet.has(dayKey(d))) { streak++; d -= DAY; }

  const last30 = closed.filter((s) => now - Date.parse(s.startedAt) <= 30 * DAY);
  const top = (o) => Object.entries(o).sort((a, b) => b[1] - a[1]).map(([k, v]) => ({ key: k, minutes: v }));
  const timedPages = per.filter((p) => p.pagesPerHour != null);

  return {
    generatedAt: now.toISOString(),
    totals: {
      items: items.length, sessions: closed.length, openSessions: log.sessions.filter((s) => !s.deleted && !s.endedAt).length,
      minutes: round(sum(per, (p) => p.totalMinutes)), pages: sum(per, (p) => p.pagesRead),
      finished: per.filter((p) => p.finished).length, stalled: per.filter((p) => p.stalled).length,
    },
    last30Days: {
      sessions: last30.length,
      minutes: round(last30.reduce((a, s) => a + sessionMetrics(s, itemById.get(s.itemId) || {}, opts).minutes, 0)),
      activeDays: new Set(last30.map((s) => dayKey(s.startedAt))).size,
    },
    avgPagesPerHour: timedPages.length ? round(sum(timedPages, (p) => p.pagesPerHour) / timedPages.length) : null,
    streakDays: streak,
    byKind: top(byKind), byGenre: top(byGenre), byTimeOfDay: top(byTime), byWeekday: top(byWeekday), byAuthor: top(byAuthor),
    items: per,
  };
}

// Local, explainable suggestions from the user's own library. The R1 LLM adds new titles on top
// (see llm.js), using the taste profile built here.
export function recommend(log, now = new Date(), opts = DEFAULTS) {
  const o = overallStats(log, now, opts);
  const out = [];
  const active = o.items.filter((p) => !p.finished);
  for (const p of active.filter((p) => p.currentPercent >= 70).sort((a, b) => b.currentPercent - a.currentPercent)) {
    out.push({ itemId: p.itemId, title: p.title, reason: `Almost done: ${p.currentPercent}%${p.hoursLeft ? `, about ${p.hoursLeft}h left` : ''}.` });
  }
  for (const p of active.filter((p) => p.stalled).sort((a, b) => b.daysSinceLastRead - a.daysSinceLastRead)) {
    out.push({ itemId: p.itemId, title: p.title, reason: `Not touched in ${Math.round(p.daysSinceLastRead)} days.` });
  }
  const favGenre = o.byGenre.find((g) => g.key !== 'Unknown')?.key;
  const itemById = new Map(log.items.map((i) => [i.id, i]));
  for (const p of active.filter((p) => p.sessions === 0 && !p.openSessionId)) {
    const it = itemById.get(p.itemId);
    if (it?.status === 'WANT' || p.sessions === 0) {
      out.push({ itemId: p.itemId, title: p.title, reason: it?.genre && it.genre === favGenre ? `Unstarted, and ${favGenre} is your top genre.` : 'In your library, not started yet.' });
    }
  }
  const seen = new Set();
  return {
    fromLibrary: out.filter((r) => !seen.has(r.itemId) && seen.add(r.itemId)).slice(0, 5),
    profile: {
      topGenres: (o.byGenre.some((g) => g.key !== 'Unknown') ? o.byGenre.filter((g) => g.key !== 'Unknown').map((g) => g.key)
        : countTop(log.items.filter((i) => !i.deleted).map((i) => i.genre))).slice(0, 3),
      topAuthors: (o.byAuthor.length ? o.byAuthor.map((a) => a.key) : countTop(log.items.filter((i) => !i.deleted).map((i) => i.author))).slice(0, 3),
      favouriteKind: o.byKind[0]?.key || null,
      finishedTitles: o.items.filter((p) => p.finished).map((p) => p.title).slice(-10),
      allTitles: log.items.filter((i) => !i.deleted).map((i) => i.title),
    },
  };
}

function countTop(values) {
  const c = {};
  for (const v of values) if (v) c[v] = (c[v] || 0) + 1;
  return Object.entries(c).sort((a, b) => b[1] - a[1]).map(([k]) => k);
}
