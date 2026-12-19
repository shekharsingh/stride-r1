// The agent's brain: applies a parsed voice command to the log and builds the spoken reply.
// Pure (log in, new log out) so it is fully testable without the device.

import { parseCommand } from './parser.js';
import { findItem, createItem, openSessions, uuid, touch, toPercent, toPage } from './model.js';
import { itemStats, overallStats, recommend, DEFAULTS } from './analytics.js';

const clone = (x) => JSON.parse(JSON.stringify(x));
const fmtPos = (page, percent) => (page != null ? `page ${page}` : percent != null ? `${percent}%` : 'an unknown point');
const fmtMins = (m) => (m >= 60 ? `${Math.floor(m / 60)}h ${Math.round(m % 60)}m` : `${Math.round(m)} min`);
const KIND_VERB = { BOOK: 'reading', MAGAZINE: 'reading', GAME: 'playing' };

export const HELP = 'Say: "Start Dune at page 40", then later "Stop Dune at page 75". '
  + 'Percent works too: "Begin Wired magazine at 10 percent". Also: "How am I doing", "Stats for Dune", "Suggest a book", "Undo".';

export function handle(text, log, now = new Date(), opts = DEFAULTS) {
  const cmd = parseCommand(text);
  const next = clone(log);
  const ts = now.toISOString();
  const res = (reply, extra = {}) => ({ cmd, reply, log: next, changed: false, ...extra });

  switch (cmd.intent) {
    case 'help': return res(HELP);
    case 'sync': return res('Syncing now.', { action: 'sync' });
    case 'undo': return res('Undoing the last change.', { action: 'undo' });
    case 'list': {
      const open = openSessions(next);
      if (!open.length) return res('Nothing is open right now.');
      return res('Open: ' + open.map((s) => `${s.itemTitle} since ${fmtPos(s.startPage, s.startPercent)}`).join('; ') + '.');
    }
    case 'suggest': return res(null, { action: 'suggest', rec: recommend(next, now, opts) });
    case 'stats': {
      if (cmd.title) {
        const item = findItem(next, cmd.title);
        if (!item) return res(`I don't have ${cmd.title} yet.`);
        return res(describeItem(itemStats(next, item, now, opts)), { itemId: item.id });
      }
      return res(describeOverall(overallStats(next, now, opts)));
    }
  }

  if (!['start', 'end', 'progress'].includes(cmd.intent)) {
    return res(`Sorry, I didn't get that. ${HELP}`);
  }
  if (cmd.page == null && cmd.percent == null && cmd.intent !== 'end') {
    return res(`Which page or percent are you at${cmd.title ? ` in ${cmd.title}` : ''}?`, { needs: 'position', pending: cmd });
  }

  let item = cmd.title ? findItem(next, cmd.title) : null;
  const open = openSessions(next);
  let session = item ? open.find((s) => s.itemId === item.id) : null;

  // No title on an end command: close the most recent open session.
  if (!cmd.title && (cmd.intent === 'end' || cmd.intent === 'progress')) {
    session = open[0];
    if (!session) return res('No reading session is open. Say the title and where you are starting.');
    item = next.items.find((i) => i.id === session.itemId);
  }
  if (!item && !cmd.title) return res('Which title is that?', { needs: 'title', pending: cmd });

  const intent = cmd.intent === 'progress' ? (session ? 'end' : 'start') : cmd.intent;
  let created = false;
  if (!item) {
    if (intent === 'end') return res(`I don't have a session for ${cmd.title}. Say "start ${cmd.title} at page..." first.`);
    item = createItem({ title: cmd.title, author: cmd.author, kind: cmd.kind || 'BOOK', totalPages: cmd.totalPages ?? null }, now);
    next.items.push(item);
    created = true;
  } else {
    let dirty = false;
    if (cmd.totalPages && item.totalPages !== cmd.totalPages) { item.totalPages = cmd.totalPages; dirty = true; }
    if (cmd.author && !item.author) { item.author = cmd.author; dirty = true; }
    if (dirty) item.updatedAt = ts;
  }

  if (intent === 'start') {
    if (session) {
      return res(`${item.title} is already open since ${fmtPos(session.startPage, session.startPercent)}. Say "stop ${item.title} at..." to close it.`);
    }
    const s = {
      id: uuid(), itemId: item.id, itemTitle: item.title, startedAt: ts, endedAt: null,
      startPage: cmd.page ?? null, endPage: null, startPercent: cmd.percent ?? null, endPercent: null,
      source: 'r1', updatedAt: ts, deleted: false,
    };
    next.sessions.push(s);
    if (item.status !== 'READING') { item.status = 'READING'; item.updatedAt = ts; }
    touch(next, now);
    const welcome = created ? `New ${item.kind.toLowerCase()} added. ` : '';
    return res(`${welcome}Started ${KIND_VERB[item.kind]} ${item.title} at ${fmtPos(s.startPage, s.startPercent)}. Tell me when you stop.`,
      { changed: true, itemId: item.id, created, sessionId: s.id });
  }

  // intent === 'end'
  if (!session) return res(`${item.title} has no open session. Say "start ${item.title} at..." first.`);
  const endPage = cmd.page ?? null; const endPercent = cmd.percent ?? null;
  const sp = toPage(item, session.startPage, session.startPercent);
  const ep = toPage(item, endPage, endPercent);
  const spc = toPercent(item, session.startPage, session.startPercent);
  const epc = toPercent(item, endPage, endPercent);
  if ((sp != null && ep != null && ep < sp) || (spc != null && epc != null && epc < spc)) {
    return res(`You started ${item.title} at ${fmtPos(session.startPage, session.startPercent)}, which is after ${fmtPos(endPage, endPercent)}. Please say the end point again.`);
  }
  session.endedAt = ts; session.endPage = endPage; session.endPercent = endPercent; session.updatedAt = ts;
  // Unit mismatch (started in pages, ended in percent, no page count): ask for the page count later.
  const mismatch = (session.startPage != null && endPage == null && !item.totalPages) || (session.startPercent != null && endPercent == null && !item.totalPages);
  if (epc != null && epc >= 99.5) { item.status = 'FINISHED'; item.updatedAt = ts; }
  touch(next, now);
  const st = itemStats(next, item, now, opts);
  const mins = (Date.parse(ts) - Date.parse(session.startedAt)) / 60000;
  const parts = [`Logged ${fmtMins(mins)} on ${item.title}`];
  if (sp != null && ep != null) parts.push(`${ep - sp} pages`);
  else if (spc != null && epc != null) parts.push(`${Math.round(epc - spc)}%`);
  let reply = parts.join(', ') + '.';
  if (item.status === 'FINISHED') reply += ` You finished it! Total time ${fmtMins(st.totalMinutes)}.`;
  else if (st.predictedFinish) reply += ` At this pace you'll finish in about ${st.daysToFinish} day${st.daysToFinish === 1 ? '' : 's'}.`;
  if (mins > opts.maxSessionHours * 60) reply += ` That was over ${opts.maxSessionHours} hours, so I counted only ${opts.maxSessionHours} for your rate.`;
  if (mismatch) reply += ` Tip: tell me how many pages ${item.title} has so I can mix pages and percent.`;
  return res(reply, { changed: true, itemId: item.id, sessionId: session.id });
}

export function describeItem(s) {
  const bits = [`${s.title}: ${s.sessions} session${s.sessions === 1 ? '' : 's'}, ${fmtMins(s.totalMinutes || 0)} total`];
  if (s.currentPercent != null) bits.push(`at ${s.currentPercent}%`);
  else if (s.currentPage != null) bits.push(`at page ${s.currentPage}`);
  if (s.pagesPerHour) bits.push(`${s.pagesPerHour} pages per hour`);
  else if (s.percentPerHour) bits.push(`${s.percentPerHour}% per hour`);
  if (s.sessionsPerWeek) bits.push(`${s.sessionsPerWeek} sessions a week`);
  let out = bits.join(', ') + '.';
  if (s.finished) out += ' Finished.';
  else if (s.predictedFinish) out += ` Expected to finish in ${s.daysToFinish} days, around ${s.predictedFinish}.`;
  else out += ' Not enough data to predict a finish date yet.';
  return out;
}

export function describeOverall(o) {
  if (!o.totals.sessions) return 'No finished sessions yet. Start one by saying a title and page.';
  let out = `${o.totals.sessions} session${o.totals.sessions === 1 ? '' : 's'}, ${fmtMins(o.totals.minutes)} across ${o.totals.items} titles. `;
  out += `Last 30 days: ${fmtMins(o.last30Days.minutes)} on ${o.last30Days.activeDays} days.`;
  if (o.avgPagesPerHour) out += ` Average ${o.avgPagesPerHour} pages per hour.`;
  if (o.streakDays > 1) out += ` ${o.streakDays}-day streak.`;
  if (o.byGenre[0] && o.byGenre[0].key !== 'Unknown') out += ` Top genre: ${o.byGenre[0].key}.`;
  if (o.byTimeOfDay[0]) out += ` You mostly read in the ${o.byTimeOfDay[0].key}.`;
  return out;
}
