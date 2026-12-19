import { test } from 'node:test';
import assert from 'node:assert/strict';
import { syncLog } from '../js/sync.js';
import { handle } from '../js/agent.js';
import { emptyLog } from '../js/model.js';

// In-memory fake of the GitHub contents API, including stale-sha conflicts.
function fakeGitHub() {
  const files = new Map(); let n = 0;
  const fetch = async (url, init = {}) => {
    const path = decodeURIComponent(new URL(url).pathname.split('/contents/')[1]);
    if (!init.method || init.method === 'GET') {
      const f = files.get(path);
      if (!f) return { ok: false, status: 404 };
      return { ok: true, status: 200, json: async () => ({ sha: f.sha, content: f.content }) };
    }
    const body = JSON.parse(init.body);
    const cur = files.get(path);
    if ((cur && body.sha !== cur.sha) || (!cur && body.sha)) return { ok: false, status: 409 };
    const sha = 'sha' + (++n);
    files.set(path, { sha, content: body.content });
    return { ok: true, status: 200, json: async () => ({ content: { sha } }) };
  };
  return { files, fetch };
}

test('push, then a second device merges instead of overwriting', async () => {
  const gh = fakeGitHub();
  globalThis.fetch = gh.fetch;
  const cfg = { owner: 'me', repo: 'reading-data', token: 't' };
  const r1 = handle('start Dune at page 1', emptyLog(), new Date('2026-12-01T08:00:00Z')).log;
  const a = await syncLog(cfg, r1, { statsFn: () => ({ ok: true }) });
  assert.equal(a.pushed, true);
  assert.ok(gh.files.has('sync/stats.json'));
  const phone = handle('start Emma at page 3', emptyLog(), new Date('2026-12-01T09:00:00Z')).log;
  const b = await syncLog(cfg, phone);
  assert.deepEqual(b.log.items.map((i) => i.title).sort(), ['Dune', 'Emma']);
  const again = await syncLog(cfg, b.log);
  assert.equal(again.pushed, false);
});
