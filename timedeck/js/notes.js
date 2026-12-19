// Pure post-it and reminder logic (no DOM), tested under `node --test`.
//
// Data:
//   cat:  { id, name, color, group: 'all'|'month'|'week', subs: [{ id, name, color }] }
//   note: { id, catId, subId|null, text, priority: 'high'|'med'|'low'|'none', color|null,
//           date: 'YYYY-MM-DD', remindAt: 'YYYY-MM-DDTHH:mm'|null, done, fired, created, updated }

export const PALETTE = ['#FFD54F', '#4FC3F7', '#81C784', '#F06292', '#BA68C8', '#FF8A65',
  '#4DB6AC', '#9575CD', '#AED581', '#E57373', '#FFB74D', '#90A4AE'];

export const PRIORITIES = [
  { k: 'high', name: 'High', color: '#FF4D4F' },
  { k: 'med', name: 'Medium', color: '#FFB020' },
  { k: 'low', name: 'Low', color: '#2ECC71' },
  { k: 'none', name: 'None', color: '#8A8A8A' },
];
export const prio = (k) => PRIORITIES.find((p) => p.k === k) || PRIORITIES[3];
export const VIEWS = [
  { k: 'card', name: 'Cards', icon: '▭' },
  { k: 'list', name: 'List', icon: '☰' },
  { k: 'board', name: 'Board', icon: '▦' },
  { k: 'priority', name: 'Priority', icon: '⚑' },
  { k: 'week', name: 'Week', icon: '7' },
  { k: 'month', name: 'Month', icon: '31' },
];

// First palette colour not already used; cycles once every colour is taken.
export function autoColor(used, offset = 0) {
  const set = new Set(used.map((c) => c.toUpperCase()));
  for (let i = 0; i < PALETTE.length; i++) {
    const c = PALETTE[(i + offset) % PALETTE.length];
    if (!set.has(c)) return c;
  }
  return PALETTE[(used.length + offset) % PALETTE.length];
}
export const newCat = (cats, name, id) => ({ id, name, color: autoColor(cats.map((c) => c.color)), group: 'all', subs: [] });
// Sub-categories start from a different point in the palette than categories, and avoid their parent's colour.
export const newSub = (cat, name, id) => ({ id, name, color: autoColor([cat.color, ...cat.subs.map((s) => s.color)], 5) });

export const noteColor = (note, cat) => note.color || cat?.color || PALETTE[0];

// Readable text colour on a background.
export function inkFor(hex) {
  const n = parseInt(hex.replace('#', ''), 16);
  const r = (n >> 16) & 255, g = (n >> 8) & 255, b = n & 255;
  return 0.299 * r + 0.587 * g + 0.114 * b > 140 ? '#111' : '#fff';
}

// ---------- dates (local time, 'YYYY-MM-DD') ----------
const pad = (n) => String(n).padStart(2, '0');
export const ymd = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
export const parseYmd = (s) => { const [y, m, d] = s.slice(0, 10).split('-').map(Number); return new Date(y, m - 1, d); };
export const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
export const DOW = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];

export function weekStart(d) {
  const x = new Date(d.getFullYear(), d.getMonth(), d.getDate());
  x.setDate(x.getDate() - ((x.getDay() + 6) % 7)); // Monday
  return x;
}
export function isoWeek(d) {
  const t = new Date(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()));
  const day = t.getUTCDay() || 7;
  t.setUTCDate(t.getUTCDate() + 4 - day);
  const y0 = new Date(Date.UTC(t.getUTCFullYear(), 0, 1));
  return { year: t.getUTCFullYear(), week: Math.ceil(((t - y0) / 86400000 + 1) / 7) };
}
export const addDays = (d, n) => { const x = new Date(d); x.setDate(x.getDate() + n); return x; };

// The date a note belongs to in calendar views: its reminder day if it has one, else its own date.
export const noteDay = (n) => (n.remindAt ? n.remindAt.slice(0, 10) : n.date);

export function groupKey(note, mode) {
  const d = parseYmd(noteDay(note));
  if (mode === 'month') return `${d.getFullYear()}-${pad(d.getMonth() + 1)}`;
  if (mode === 'week') { const w = isoWeek(d); return `${w.year}-W${pad(w.week)}`; }
  return 'all';
}
export function groupLabel(key, mode, today = new Date()) {
  if (mode === 'month') {
    const [y, m] = key.split('-').map(Number);
    return `${MONTHS[m - 1]} ${y}`;
  }
  if (mode === 'week') {
    const cur = isoWeek(today);
    const [y, w] = key.split('-W').map(Number);
    // Monday of that ISO week
    const jan4 = new Date(y, 0, 4);
    const mon = addDays(weekStart(jan4), (w - 1) * 7);
    const rel = y === cur.year && w === cur.week ? 'This week · ' : '';
    return `${rel}${mon.getDate()} ${MONTHS[mon.getMonth()]} – ${addDays(mon, 6).getDate()} ${MONTHS[addDays(mon, 6).getMonth()]}`;
  }
  return 'All';
}

const prioRank = { high: 0, med: 1, low: 2, none: 3 };
export const sortNotes = (notes) => [...notes].sort((a, b) =>
  (a.done - b.done) || (prioRank[a.priority] - prioRank[b.priority]) || noteDay(a).localeCompare(noteDay(b)) || (b.updated - a.updated));

export function groupNotes(notes, mode, today = new Date()) {
  const map = new Map();
  for (const n of notes) {
    const k = groupKey(n, mode);
    if (!map.has(k)) map.set(k, []);
    map.get(k).push(n);
  }
  return [...map.keys()].sort().map((k) => ({ key: k, label: groupLabel(k, mode, today), items: sortNotes(map.get(k)) }));
}
export const byPriority = (notes) => PRIORITIES.map((p) => ({ ...p, items: sortNotes(notes.filter((n) => (n.priority || 'none') === p.k)) }));

// Monday-first grid of 'YYYY-MM-DD' (null for padding days) for a month.
export function monthGrid(year, month) {
  const first = new Date(year, month, 1);
  const lead = (first.getDay() + 6) % 7;
  const days = new Date(year, month + 1, 0).getDate();
  const cells = Array(lead).fill(null);
  for (let d = 1; d <= days; d++) cells.push(ymd(new Date(year, month, d)));
  while (cells.length % 7) cells.push(null);
  const weeks = [];
  for (let i = 0; i < cells.length; i += 7) weeks.push(cells.slice(i, i + 7));
  return weeks;
}
export const weekDays = (anyDay) => { const m = weekStart(anyDay); return Array.from({ length: 7 }, (_, i) => ymd(addDays(m, i))); };

// ---------- reminders ----------
export function reminderBuckets(notes, now) {
  const today = ymd(new Date(now));
  const out = { overdue: [], today: [], upcoming: [], done: [] };
  const rem = notes.filter((n) => n.remindAt).sort((a, b) => a.remindAt.localeCompare(b.remindAt));
  for (const n of rem) {
    const t = new Date(n.remindAt).getTime();
    if (n.done) out.done.push(n);
    else if (t <= now) out.overdue.push(n);
    else if (n.remindAt.slice(0, 10) === today) out.today.push(n);
    else out.upcoming.push(n);
  }
  out.done.reverse();
  return out;
}
// Reminders that have come due and not been announced yet.
export const dueReminders = (notes, now) => notes.filter((n) => n.remindAt && !n.done && !n.fired && new Date(n.remindAt).getTime() <= now);

export function snooze(remindAtMinutesFromNow, now) {
  const d = new Date(now + remindAtMinutesFromNow * 60000);
  return `${ymd(d)}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

// ---------- dictation ----------
// Turns a spoken note into fields: "remind me to call mom tomorrow at 5 pm" ->
// { text: 'Call mom', remindAt: '<tomorrow>T17:00' }. Also picks up priority words and "for <category>".
const WEEKDAYS = ['sunday', 'monday', 'tuesday', 'wednesday', 'thursday', 'friday', 'saturday'];
const NUM_WORDS = { a: 1, an: 1, one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, nine: 9, ten: 10,
  eleven: 11, twelve: 12, fifteen: 15, twenty: 20, thirty: 30, forty: 40, 'forty five': 45, fifty: 50, sixty: 60, ninety: 90 };
const reEsc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const localStr = (d) => `${ymd(d)}T${pad(d.getHours())}:${pad(d.getMinutes())}`;

export function parseDictation(raw, now, cats = []) {
  let t = ` ${String(raw).trim()} `;
  const out = { text: '', remindAt: null, priority: null, catId: null, remind: false };
  const take = (re, fn) => { const m = t.match(re); if (!m) return false; t = t.replace(m[0], ' '); fn(m); return true; };

  take(/^\s*(please\s+)?(set\s+an?\s+)?(remind(er)?|alarm)(\s+me)?(\s+to)?\b[:,]?/i, () => { out.remind = true; });
  take(/\b(urgent|important|high priority)\b/i, () => { out.priority = 'high'; });
  take(/\b(medium|normal) priority\b/i, () => { out.priority = 'med'; });
  take(/\blow priority\b/i, () => { out.priority = 'low'; });
  for (const c of [...cats].sort((a, b) => b.name.length - a.name.length)) {
    if (take(new RegExp(`\\b(in|for|under)\\s+(the\\s+)?${reEsc(c.name)}(\\s+(category|list))?(?=\\W)`, 'i'), () => { out.catId = c.id; })) break;
  }

  let rel = null, day = null, hh = null, mm = 0, defHour = 9;
  const numRe = `(\\d+(?:\\.\\d+)?|half an?|an?|${Object.keys(NUM_WORDS).sort((a, b) => b.length - a.length).join('|')})`;
  take(new RegExp(`\\b(?:in|after)\\s+${numRe}\\s*(minutes?|mins?|hours?|hrs?|days?|weeks?)\\b`, 'i'), (m) => {
    const w = m[1].toLowerCase();
    const n = /^half/.test(w) ? 0.5 : NUM_WORDS[w] ?? parseFloat(w);
    const u = m[2][0].toLowerCase();
    rel = n * (u === 'm' ? 60000 : u === 'h' ? 3600000 : u === 'd' ? 86400000 : 7 * 86400000);
  });
  take(/\bday after tomorrow\b/i, () => { day = 2; })
    || take(/\btomorrow( morning| afternoon| evening| night)?\b/i, (m) => { day = 1; defHour = partHour(m[1], 9); })
    || take(/\b(today|tonight|this (morning|afternoon|evening))\b/i, (m) => { day = 0; defHour = partHour(m[1], 9); });
  if (day == null) {
    take(new RegExp(`\\b(?:on\\s+)?(next\\s+)?(${WEEKDAYS.join('|')})\\b`, 'i'), (m) => {
      const target = WEEKDAYS.indexOf(m[2].toLowerCase()), cur = new Date(now).getDay();
      day = (target - cur + 7) % 7 || 7;
    });
  }
  const setTime = (m) => {
    hh = +m[1]; mm = m[2] ? +m[2] : 0;
    const mer = (m[3] || '').toLowerCase().replace(/\./g, '');
    if (mer === 'pm' && hh < 12) hh += 12;
    if (mer === 'am' && hh === 12) hh = 0;
    if (!mer && hh >= 1 && hh <= 7) hh += 12; // "at 5" means 5 pm
  };
  take(/\b(?:at\s+)?(noon|midday|midnight)\b/i, (m) => { hh = /mid(night)/i.test(m[1]) && m[1].toLowerCase() === 'midnight' ? 0 : 12; })
    || take(/\bat\s+(\d{1,2})(?:[:.](\d{2}))?\s*(a\.?\s?m\.?|p\.?\s?m\.?)?(?=\W)/i, setTime)
    || take(/\b(\d{1,2})(?:[:.](\d{2}))?\s*(a\.?\s?m\.?|p\.?\s?m\.?)(?=\W)/i, setTime);

  if (rel != null) out.remindAt = localStr(new Date(now + rel));
  else if (day != null || hh != null) {
    const d = new Date(now);
    d.setDate(d.getDate() + (day ?? 0));
    d.setHours(hh ?? defHour, hh != null ? mm : 0, 0, 0);
    if (day == null && d.getTime() <= now) d.setDate(d.getDate() + 1);
    out.remindAt = localStr(d);
  }

  let text = t.replace(/\s+/g, ' ').replace(/\s+([,.!?])/g, '$1').trim();
  text = text.replace(/^(to|that|about)\s+/i, '').replace(/^[,.:;\-\s]+/, '').replace(/(\s+(at|on|by|for|in))+[\s,.]*$/i, '').replace(/[,\s]+$/, '');
  out.text = text.charAt(0).toUpperCase() + text.slice(1);
  return out;
}
function partHour(part, def) {
  const p = (part || '').trim().toLowerCase();
  return /morning/.test(p) ? 9 : /afternoon/.test(p) ? 14 : /evening/.test(p) ? 18 : /night|tonight/.test(p) ? 20 : def;
}
