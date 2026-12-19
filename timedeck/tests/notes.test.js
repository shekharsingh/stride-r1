import { test } from 'node:test';
import assert from 'node:assert/strict';
import * as N from '../js/notes.js';

test('auto colours are distinct for categories and avoid the parent for subs', () => {
  const cats = [];
  for (const n of ['A', 'B', 'C']) cats.push(N.newCat(cats, n, n));
  assert.equal(new Set(cats.map((c) => c.color)).size, 3);
  const c = cats[0];
  c.subs.push(N.newSub(c, 'x', 'x'));
  c.subs.push(N.newSub(c, 'y', 'y'));
  const cols = [c.color, ...c.subs.map((s) => s.color)];
  assert.equal(new Set(cols).size, 3);
  // wraps around when the palette is used up
  assert.ok(N.PALETTE.includes(N.autoColor(N.PALETTE)));
});

test('ink colour', () => {
  assert.equal(N.inkFor('#FFD54F'), '#111');
  assert.equal(N.inkFor('#222222'), '#fff');
});

test('iso weeks and grouping', () => {
  assert.deepEqual(N.isoWeek(new Date(2026, 11, 19)), { year: 2026, week: 51 });
  assert.deepEqual(N.isoWeek(new Date(2027, 0, 1)), { year: 2026, week: 53 });
  assert.equal(N.ymd(N.weekStart(new Date(2026, 11, 20))), '2026-12-14'); // Sunday -> Monday before
  const notes = [
    { id: 1, date: '2026-12-19', priority: 'low', done: false, updated: 1 },
    { id: 2, date: '2026-12-02', priority: 'high', done: false, updated: 1 },
    { id: 3, date: '2027-01-05', priority: 'none', done: false, updated: 1, remindAt: '2026-12-21T09:00' },
  ];
  const byMonth = N.groupNotes(notes, 'month', new Date(2026, 11, 19));
  assert.deepEqual(byMonth.map((g) => [g.label, g.items.map((n) => n.id)]), [['Dec 2026', [2, 1, 3]]]); // reminder day wins
  const byWeek = N.groupNotes(notes, 'week', new Date(2026, 11, 19));
  assert.deepEqual(byWeek.map((g) => g.items.map((n) => n.id)), [[2], [1], [3]]);
  assert.equal(byWeek[1].label, 'This week · 14 Dec – 20 Dec');
  assert.equal(N.groupNotes(notes, 'all')[0].items[0].id, 2);
  assert.deepEqual(N.byPriority(notes).map((g) => g.items.length), [1, 0, 1, 1]);
});

test('month grid is Monday first', () => {
  const g = N.monthGrid(2026, 11); // Dec 2026 starts on a Tuesday
  assert.equal(g[0][0], null);
  assert.equal(g[0][1], '2026-12-01');
  assert.ok(g.every((w) => w.length === 7));
  assert.equal(g.flat().filter(Boolean).length, 31);
  assert.deepEqual(N.weekDays(new Date(2026, 11, 19)).slice(0, 2), ['2026-12-14', '2026-12-15']);
});

test('reminder buckets and due list', () => {
  const now = new Date('2026-12-19T10:00').getTime();
  const notes = [
    { id: 'simple', text: 'no reminder' },
    { id: 'over', remindAt: '2026-12-19T09:00' },
    { id: 'today', remindAt: '2026-12-19T18:00' },
    { id: 'later', remindAt: '2026-12-25T08:00' },
    { id: 'done', remindAt: '2026-12-18T08:00', done: true },
    { id: 'fired', remindAt: '2026-12-19T08:00', fired: true },
  ];
  const b = N.reminderBuckets(notes, now);
  assert.deepEqual(b.overdue.map((n) => n.id), ['fired', 'over']);
  assert.deepEqual(b.today.map((n) => n.id), ['today']);
  assert.deepEqual(b.upcoming.map((n) => n.id), ['later']);
  assert.deepEqual(b.done.map((n) => n.id), ['done']);
  assert.deepEqual(N.dueReminders(notes, now).map((n) => n.id), ['over']);
  assert.equal(N.snooze(10, now), '2026-12-19T10:10');
});

test('dictation parsing', () => {
  const now = new Date('2026-12-19T10:00').getTime(); // a Saturday
  const cats = [{ id: 'w', name: 'Work' }, { id: 'p', name: 'Personal' }];
  const P = (s) => N.parseDictation(s, now, cats);
  assert.deepEqual(P('remind me to call mom tomorrow at 5 pm'), { text: 'Call mom', remindAt: '2026-12-20T17:00', priority: null, catId: null, remind: true });
  let r = P('urgent buy milk in 30 minutes');
  assert.deepEqual([r.text, r.priority, r.remindAt], ['Buy milk', 'high', '2026-12-19T10:30']);
  r = P('Dentist on Monday at 10:30');
  assert.deepEqual([r.text, r.remindAt], ['Dentist', '2026-12-21T10:30']);
  r = P('ideas for the blog');
  assert.deepEqual([r.text, r.remindAt, r.catId], ['Ideas for the blog', null, null]);
  r = P('team sync for work at 9');
  assert.deepEqual([r.text, r.catId, r.remindAt], ['Team sync', 'w', '2026-12-20T09:00']);
  r = P('pay rent tonight');
  assert.deepEqual([r.text, r.remindAt], ['Pay rent', '2026-12-19T20:00']);
  r = P('stretch in half an hour low priority');
  assert.deepEqual([r.text, r.priority, r.remindAt], ['Stretch', 'low', '2026-12-19T10:30']);
  r = P('call the bank at 3');
  assert.equal(r.remindAt, '2026-12-19T15:00');
  r = P('lunch with Ana at noon');
  assert.deepEqual([r.text, r.remindAt], ['Lunch with Ana', '2026-12-19T12:00']);
  r = P('submit report in two hours');
  assert.equal(r.remindAt, '2026-12-19T12:00');
});
