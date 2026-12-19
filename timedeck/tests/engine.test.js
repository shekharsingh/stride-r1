import { test } from 'node:test';
import assert from 'node:assert/strict';
import * as E from '../js/engine.js';

const MIN = 60000;

test('runs pause and resume', () => {
  let r = E.newRun(1000);
  assert.equal(E.elapsed(r, 6000), 5000);
  r = E.pauseRun(r, 6000);
  assert.equal(E.elapsed(r, 60000), 5000);
  r = E.resumeRun(r, 10000);
  assert.equal(E.elapsed(r, 12000), 7000);
  assert.equal(E.elapsed(E.advanceRun(r, 3000), 12000), 10000);
});

test('formatting', () => {
  assert.equal(E.fmtClock(65000), '01:05');
  assert.equal(E.fmtClock(3725000), '1:02:05');
  assert.equal(E.fmtClock(1234, { tenths: true }), '00:01.2');
  assert.equal(E.fmtLeft(59001), '01:00');
  assert.equal(E.fmtLeft(-5), '00:00');
  assert.equal(E.fmtDur(45000), '45s');
  assert.equal(E.fmtDur(25 * MIN), '25m');
  assert.equal(E.fmtDur(125 * MIN), '2h 05m');
});

test('pomodoro phases', () => {
  const c = { work: 25, short: 5, long: 15, every: 4 };
  let s = E.pomodoroAt(c, 0);
  assert.equal(s.kind, 'work'); assert.equal(s.round, 1); assert.equal(s.remainingMs, 25 * MIN);
  s = E.pomodoroAt(c, 26 * MIN);
  assert.equal(s.kind, 'short'); assert.equal(s.index, 1); assert.equal(s.workDone, 1); assert.equal(s.remainingMs, 4 * MIN);
  s = E.pomodoroAt(c, 30 * MIN);
  assert.equal(s.kind, 'work'); assert.equal(s.round, 2);
  // 4 work + 3 short = 115 min, then the long break
  s = E.pomodoroAt(c, 116 * MIN);
  assert.equal(s.kind, 'long'); assert.equal(s.workDone, 4); assert.equal(s.round, 4);
  s = E.pomodoroAt(c, 130 * MIN);
  assert.equal(s.kind, 'work'); assert.equal(s.index, 8); assert.equal(s.round, 1); assert.equal(s.workDone, 4);
  assert.equal(E.pomodoroKindAt(c, 7), 'long');
  assert.equal(E.pomodoroKindAt(c, 8), 'work');
});

test('routine steps chain', () => {
  const steps = [{ name: 'A', min: 2 }, { name: 'B', min: 3 }];
  let s = E.routineAt(steps, MIN);
  assert.equal(s.step.name, 'A'); assert.equal(s.next.name, 'B'); assert.equal(s.remainingMs, MIN); assert.equal(s.totalRemainingMs, 4 * MIN);
  s = E.routineAt(steps, 2 * MIN);
  assert.equal(s.index, 1); assert.equal(s.next, null);
  assert.equal(E.routineAt(steps, 5 * MIN).done, true);
});

test('parseSteps', () => {
  assert.deepEqual(E.parseSteps('Shower 10\nBrush teeth - 3 min\n\nStretch 90s\nMeditate\nTea: 2.5'), [
    { name: 'Shower', min: 10 }, { name: 'Brush teeth', min: 3 }, { name: 'Stretch', min: 1.5 },
    { name: 'Meditate', min: 5 }, { name: 'Tea', min: 2.5 }]);
  const steps = E.parseSteps('Stretch 30s\nWalk 4');
  assert.deepEqual(E.parseSteps(E.stepsToText(steps)), steps);
});

test('micro-break cycles', () => {
  const c = { workMin: 20, breakSec: 60 };
  let s = E.microAt(c, 5 * MIN);
  assert.equal(s.inBreak, false); assert.equal(s.remainingMs, 15 * MIN); assert.equal(s.key, 0);
  s = E.microAt(c, 20.5 * MIN);
  assert.equal(s.inBreak, true); assert.equal(s.remainingMs, 30000); assert.equal(s.key, 1); assert.equal(s.tip, E.TIPS[0]);
  s = E.microAt(c, 22 * MIN);
  assert.equal(s.inBreak, false); assert.equal(s.breaksDone, 1); assert.equal(s.key, 2);
});

test('date countdowns', () => {
  const now = new Date('2026-12-19T10:00').getTime();
  const u = E.untilDate('2026-12-25T12:30', now);
  assert.deepEqual([u.past, u.days, u.hours, u.minutes], [false, 6, 2, 30]);
  assert.equal(E.fmtUntil('2026-12-25T12:30', now), '6d 2h');
  assert.equal(E.fmtUntil('2026-12-19T09:00', now), '1h 0m ago');
  const sorted = E.sortDates([{ at: '2027-05-01T00:00' }, { at: '2026-01-01T00:00' }, { at: '2026-12-31T00:00' }], now);
  assert.deepEqual(sorted.map((d) => d.at), ['2026-12-31T00:00', '2027-05-01T00:00', '2026-01-01T00:00']);
});

test('effectiveness aggregate', () => {
  const now = new Date('2026-12-19T18:00').getTime();
  const day = 86400000;
  const sessions = [
    { type: 'pomodoro', ms: 25 * MIN, score: 9, end: now - 1000 },
    { type: 'pomodoro', ms: 25 * MIN, score: 7, end: now - 2000 },
    { type: 'timer', ms: 10 * MIN, score: 4, end: now - day },
    { type: 'stopwatch', ms: 5 * MIN, score: null, end: now - 2 * day },
    { type: 'dates', ms: 0, score: 6, end: now - 3 * day },
  ];
  const a = E.aggregate(sessions, now);
  assert.equal(a.byType.pomodoro.avg, 8);
  assert.equal(a.byType.pomodoro.count, 2);
  assert.equal(a.byType.timer.effMs, 4 * MIN);
  assert.equal(a.byType.stopwatch.avg, null);
  assert.equal(a.unrated, 1);
  // weighted by minutes: (25*9 + 25*7 + 10*4 + 1*6) / 61
  assert.equal(a.pct, Math.round(((25 * 9 + 25 * 7 + 10 * 4 + 6) / 61) * 10));
  assert.equal(a.streak, 4);
  assert.equal(a.daily.length, 7);
  assert.equal(a.daily[6].n, 2);
  assert.match(a.insight, /Most effective: Pomodoro/);
  assert.match(a.insight, /Weakest: Timer/);
  assert.equal(E.aggregate([], now).pct, null);
});
