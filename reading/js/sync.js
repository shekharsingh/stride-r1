// Two-way sync with a private GitHub repo through the contents API. No server needed:
// the Android app reads and writes the same file with the same merge rules.

import { mergeLogs } from './model.js';
import { b64e, b64d } from './r1.js';

const API = 'https://api.github.com';

function headers(token) {
  return { Authorization: `Bearer ${token}`, Accept: 'application/vnd.github+json', 'X-GitHub-Api-Version': '2022-11-28' };
}

function url(cfg, path) {
  return `${API}/repos/${encodeURIComponent(cfg.owner)}/${encodeURIComponent(cfg.repo)}/contents/${path.split('/').map(encodeURIComponent).join('/')}`;
}

async function getFile(cfg, path) {
  const r = await fetch(url(cfg, path) + `?ref=${encodeURIComponent(cfg.branch || 'main')}&t=${Date.now()}`, { headers: headers(cfg.token), cache: 'no-store' });
  if (r.status === 404) return { sha: null, json: null };
  if (!r.ok) throw new Error(`GitHub read ${r.status}`);
  const j = await r.json();
  return { sha: j.sha, json: JSON.parse(b64d(j.content.replace(/\n/g, ''))) };
}

async function putFile(cfg, path, json, sha, message) {
  const body = { message, content: b64e(JSON.stringify(json, null, 1)), branch: cfg.branch || 'main' };
  if (sha) body.sha = sha;
  const r = await fetch(url(cfg, path), { method: 'PUT', headers: { ...headers(cfg.token), 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  if (r.status === 409 || r.status === 422) return { conflict: true };
  if (!r.ok) throw new Error(`GitHub write ${r.status}`);
  return { conflict: false, sha: (await r.json()).content.sha };
}

export function syncConfigured(cfg) { return !!(cfg && cfg.owner && cfg.repo && cfg.token); }

// Pull remote, merge with local, push if anything differs. Returns the merged log.
export async function syncLog(cfg, local, { statsFn } = {}) {
  const path = cfg.path || 'sync/reading-log.json';
  for (let attempt = 0; attempt < 3; attempt++) {
    const remote = await getFile(cfg, path);
    const merged = remote.json ? mergeLogs(remote.json, local) : local;
    const same = remote.json && JSON.stringify(canon(remote.json)) === JSON.stringify(canon(merged));
    if (same) return { log: merged, pushed: false };
    const res = await putFile(cfg, path, merged, remote.sha, `r1: reading log update ${new Date().toISOString()}`);
    if (res.conflict) { local = merged; continue; }
    // Derived stats for the phone app's dashboard (read-only, always regenerated).
    if (statsFn) {
      try {
        const sp = cfg.statsPath || 'sync/stats.json';
        const cur = await getFile(cfg, sp);
        await putFile(cfg, sp, statsFn(merged), cur.sha, 'r1: stats');
      } catch (e) { console.warn('stats upload failed', e); }
    }
    return { log: merged, pushed: true };
  }
  throw new Error('Sync conflict, try again');
}

function canon(log) {
  const sortById = (a) => [...(a || [])].sort((x, y) => x.id.localeCompare(y.id));
  return { items: sortById(log.items), sessions: sortById(log.sessions) };
}
