import { test } from 'node:test';
import assert from 'node:assert/strict';
import { handle } from '../js/agent.js';
import { emptyLog, mergeLogs, findItem } from '../js/model.js';
import { itemStats, overallStats, recommend } from '../js/analytics.js';

const at = (iso) => new Date(iso);

test('start then end pairs a session and computes time and pages', () => {
  let log = emptyLog(at('2026-12-01T08:00:00Z'));
  let r = handle('start reading Dune at page 40', log, at('2026-12-01T20:00:00Z'));
  assert.equal(r.changed, true);
  assert.match(r.reply, /Started reading Dune at page 40/);
  log = r.log;
  r = handle('stopped Dune at page 70', log, at('2026-12-01T20:45:00Z'));
  assert.match(r.reply, /Logged 45 min on Dune, 30 pages/);
  const s = r.log.sessions[0];
  assert.equal(s.endPage, 70);
  assert.equal(s.endedAt, '2026-12-01T20:45:00.000Z');
  const st = itemStats(r.log, r.log.items[0], at('2026-12-01T21:00:00Z'));
  assert.equal(st.pagesPerHour, 40);
});

test('end without a title closes the latest open session', () => {
  let { log } = handle('start Sapiens page 1 of 400 pages', emptyLog(), at('2026-12-02T10:00:00Z'));
  const r = handle('done at page 41', log, at('2026-12-02T11:00:00Z'));
  assert.match(r.reply, /Sapiens, 40 pages/);
});

test('fuzzy title match from speech', () => {
  let { log } = handle('start Project Hail Mary at page 10', emptyLog(), at('2026-12-02T10:00:00Z'));
  assert.equal(findItem(log, 'project hail marry').title, 'Project Hail Mary');
  const r = handle('stop hail mary at page 30', log, at('2026-12-02T10:30:00Z'));
  assert.match(r.reply, /20 pages/);
});

test('bare "title page N" starts then ends', () => {
  let r = handle('Wired magazine page 5', emptyLog(), at('2026-12-03T09:00:00Z'));
  assert.match(r.reply, /Started reading Wired/);
  r = handle('Wired page 25', r.log, at('2026-12-03T09:20:00Z'));
  assert.match(r.reply, /Logged 20 min on Wired, 20 pages/);
});

test('rejects an end before the start', () => {
  const { log } = handle('start Dune at page 100', emptyLog(), at('2026-12-01T20:00:00Z'));
  const r = handle('stop Dune at page 90', log, at('2026-12-01T21:00:00Z'));
  assert.equal(r.changed, false);
  assert.match(r.reply, /after page 90/);
});

test('percent-based game, finishing marks FINISHED', () => {
  let r = handle('started playing Zelda at 90 percent', emptyLog(), at('2026-12-01T20:00:00Z'));
  r = handle('finished Zelda at 100 percent', r.log, at('2026-12-01T22:00:00Z'));
  assert.equal(r.log.items[0].kind, 'GAME');
  assert.equal(r.log.items[0].status, 'FINISHED');
  assert.match(r.reply, /You finished it/);
});

test('prediction uses rate and daily reading time', () => {
  let log = emptyLog();
  // 4 sessions of 1h at 10%/h over ~3 days: 6h left at ~79 min/day => ~5 days.
  for (let d = 1; d <= 4; d++) {
    log = handle(`start Dune at ${(d - 1) * 10} percent`, log, at(`2026-12-0${d}T20:00:00Z`)).log;
    log = handle(`stop Dune at ${d * 10} percent`, log, at(`2026-12-0${d}T21:00:00Z`)).log;
  }
  const st = itemStats(log, log.items[0], at('2026-12-04T21:00:00Z'));
  assert.equal(st.percentPerHour, 10);
  assert.equal(st.currentPercent, 40);
  assert.equal(st.hoursLeft, 6);
  assert.equal(st.sessions, 4);
  assert.ok(st.daysToFinish >= 4 && st.daysToFinish <= 6, `days ${st.daysToFinish}`);
  const o = overallStats(log, at('2026-12-04T22:00:00Z'));
  assert.equal(o.streakDays, 4);
  assert.equal(o.totals.minutes, 240);
});

test('long forgotten session is capped', () => {
  let r = handle('start Dune at page 1', emptyLog(), at('2026-12-01T08:00:00Z'));
  r = handle('stop Dune at page 61', r.log, at('2026-12-02T08:00:00Z'));
  assert.match(r.reply, /counted only 6/);
  assert.equal(itemStats(r.log, r.log.items[0], at('2026-12-02T09:00:00Z')).pagesPerHour, 10);
});

test('merge: union by id, newer wins, same title collapses', () => {
  const a = handle('start Dune at page 1', emptyLog(), at('2026-12-01T08:00:00Z')).log;
  const b = handle('start dune at page 5', emptyLog(), at('2026-12-01T09:00:00Z')).log;
  b.sessions[0].source = 'android';
  const m = mergeLogs(a, b);
  assert.equal(m.items.length, 1);
  assert.equal(m.sessions.length, 2);
  assert.ok(m.sessions.every((s) => s.itemId === m.items[0].id));
  const a2 = handle('stop Dune at page 20', a, at('2026-12-01T10:00:00Z')).log;
  const m2 = mergeLogs(a, a2);
  assert.equal(m2.sessions[0].endPage, 20);
});

test('recommendations surface nearly finished and stalled', () => {
  let log = emptyLog();
  log = handle('start Dune at 10 percent', log, at('2026-11-01T20:00:00Z')).log;
  log = handle('stop Dune at 20 percent', log, at('2026-11-01T21:00:00Z')).log;
  log = handle('start Emma at 60 percent', log, at('2026-12-10T20:00:00Z')).log;
  log = handle('stop Emma at 80 percent', log, at('2026-12-10T21:00:00Z')).log;
  const r = recommend(log, at('2026-12-12T12:00:00Z'));
  assert.equal(r.fromLibrary[0].title, 'Emma');
  assert.ok(r.fromLibrary.some((x) => x.title === 'Dune' && /Not touched/.test(x.reason)));
});

test('asks for position when missing', () => {
  const r = handle('start reading Dune', emptyLog(), at('2026-12-01T08:00:00Z'));
  assert.equal(r.needs, 'position');
  assert.equal(r.changed, false);
});
