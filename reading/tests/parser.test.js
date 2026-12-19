import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseCommand, wordsToNumbers } from '../js/parser.js';

test('number words', () => {
  assert.equal(wordsToNumbers('page forty five'), 'page 45');
  assert.equal(wordsToNumbers('page two hundred and twelve'), 'page 212');
  assert.equal(wordsToNumbers('thirty percent'), '30 percent');
  assert.equal(wordsToNumbers('one hundred twenty'), '120');
});

const cases = [
  ['Start reading Dune at page 45', { intent: 'start', title: 'Dune', page: 45, kind: 'BOOK' }],
  ["I'm starting Atomic Habits by James Clear from page twelve", { intent: 'start', title: 'Atomic Habits', author: 'James Clear', page: 12 }],
  ['begin the hobbit at 20 percent', { intent: 'start', title: 'The Hobbit', percent: 20 }],
  ['Stopped reading Dune at page 80', { intent: 'end', title: 'Dune', page: 80 }],
  ['finished the hobbit at forty five percent', { intent: 'end', title: 'The Hobbit', percent: 45 }],
  ['done at page 120', { intent: 'end', title: null, page: 120 }],
  ['start magazine Wired page 10', { intent: 'start', title: 'Wired', kind: 'MAGAZINE', page: 10 }],
  ['started playing Zelda at 35%', { intent: 'start', title: 'Zelda', kind: 'GAME', percent: 35 }],
  ['start Sapiens page 1 of 450 pages', { intent: 'start', title: 'Sapiens', page: 1, totalPages: 450 }],
  ['Project Hail Mary page 200', { intent: 'progress', title: 'Project Hail Mary', page: 200 }],
  ['I am at halfway in Dune', { intent: 'end', percent: 50 }],
  ['suggest a book', { intent: 'suggest' }],
  ['how am I doing', { intent: 'stats', title: null }],
  ['stats for Dune', { intent: 'stats', title: 'Dune' }],
  ['when will I finish Dune', { intent: 'stats', title: 'Dune' }],
];

for (const [input, expected] of cases) {
  test(`parse: ${input}`, () => {
    const r = parseCommand(input);
    for (const [k, v] of Object.entries(expected)) assert.deepEqual(r[k], v, `${k} in ${JSON.stringify(r)}`);
  });
}
