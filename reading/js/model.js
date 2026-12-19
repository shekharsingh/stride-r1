// Data model shared with the Android app. See docs/SYNC_CONTRACT.md.
// Pure functions only, so the same rules run in tests, on the R1 and (ported) on Android.

export const SCHEMA_VERSION = 1;
export const KINDS = ['BOOK', 'MAGAZINE', 'GAME'];

export function emptyLog(now = new Date()) {
  return { schemaVersion: SCHEMA_VERSION, updatedAt: now.toISOString(), items: [], sessions: [] };
}

export function uuid() {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID();
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
  });
}

export function normTitle(s) {
  return (s || '').toLowerCase().replace(/[^\p{L}\p{N} ]/gu, ' ')
    .replace(/\b(the|a|an)\b/g, ' ').replace(/\s+/g, ' ').trim();
}

function levenshtein(a, b) {
  if (a === b) return 0;
  const dp = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    let prev = dp[0];
    dp[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const tmp = dp[j];
      dp[j] = Math.min(dp[j] + 1, dp[j - 1] + 1, prev + (a[i - 1] === b[j - 1] ? 0 : 1));
      prev = tmp;
    }
  }
  return dp[b.length];
}

// Speech recognition mangles titles, so match loosely: exact, then prefix/contains, then edit distance.
export function findItem(log, title) {
  const n = normTitle(title);
  if (!n) return null;
  const items = log.items.filter((i) => !i.deleted);
  let hit = items.find((i) => normTitle(i.title) === n);
  if (hit) return hit;
  hit = items.find((i) => { const t = normTitle(i.title); return t.startsWith(n) || n.startsWith(t); });
  if (hit) return hit;
  hit = items.find((i) => { const t = normTitle(i.title); return t.length > 3 && (t.includes(n) || n.includes(t)); });
  if (hit) return hit;
  let best = null; let bestScore = 0;
  for (const i of items) {
    const t = normTitle(i.title);
    const score = 1 - levenshtein(t, n) / Math.max(t.length, n.length);
    if (score > bestScore) { best = i; bestScore = score; }
  }
  return bestScore >= 0.75 ? best : null;
}

export function createItem({ title, author = null, kind = 'BOOK', totalPages = null }, now = new Date()) {
  const ts = now.toISOString();
  return {
    id: uuid(), title, author, kind: KINDS.includes(kind) ? kind : 'BOOK', totalPages,
    // Library fields (optional in the contract; the Android app owns most of them).
    genre: null, subjects: [], format: null, ownership: null, isbn: null, coverUrl: null,
    publisher: null, publishedYear: null, status: 'READING',
    createdAt: ts, updatedAt: ts, deleted: false,
  };
}

export function openSessions(log) {
  return log.sessions.filter((s) => !s.deleted && !s.endedAt)
    .sort((a, b) => b.startedAt.localeCompare(a.startedAt));
}

export function touch(log, now) { log.updatedAt = now.toISOString(); return log; }

// Union by id, newer updatedAt wins. Items with different ids but the same normalized title are
// collapsed onto the older id, and sessions are re-pointed, so two devices that both created
// "Dune" offline converge.
export function mergeLogs(a, b) {
  const pick = (x, y) => (!x ? y : !y ? x : (y.updatedAt || '') > (x.updatedAt || '') ? y : x);
  const byId = (lists) => {
    const m = new Map();
    for (const list of lists) for (const r of list || []) m.set(r.id, pick(m.get(r.id), r));
    return m;
  };
  const items = [...byId([a.items, b.items]).values()].map((x) => ({ ...x }));
  const remap = new Map();
  const byTitle = new Map();
  items.sort((x, y) => (x.createdAt || x.updatedAt || '').localeCompare(y.createdAt || y.updatedAt || ''));
  const keep = [];
  for (const it of items) {
    const key = normTitle(it.title) + '|' + it.kind;
    const first = byTitle.get(key);
    if (first && !it.deleted && !first.deleted) {
      remap.set(it.id, first.id);
      for (const f of ['author', 'totalPages', 'genre', 'isbn', 'coverUrl', 'format', 'ownership', 'publisher', 'publishedYear']) {
        if (first[f] == null && it[f] != null) first[f] = it[f];
      }
    } else {
      if (!it.deleted) byTitle.set(key, it);
      keep.push(it);
    }
  }
  const sessions = [...byId([a.sessions, b.sessions]).values()].map((s) =>
    remap.has(s.itemId) ? { ...s, itemId: remap.get(s.itemId) } : s);
  sessions.sort((x, y) => (x.startedAt || '').localeCompare(y.startedAt || ''));
  const updatedAt = [a.updatedAt, b.updatedAt].filter(Boolean).sort().pop() || new Date().toISOString();
  return { schemaVersion: SCHEMA_VERSION, updatedAt, items: keep, sessions };
}

// Converts page <-> percent when the item's page count is known.
export function toPercent(item, page, percent) {
  if (percent != null) return percent;
  if (page != null && item?.totalPages) return Math.min(100, (page / item.totalPages) * 100);
  return null;
}
export function toPage(item, page, percent) {
  if (page != null) return page;
  if (percent != null && item?.totalPages) return Math.round((percent / 100) * item.totalPages);
  return null;
}
