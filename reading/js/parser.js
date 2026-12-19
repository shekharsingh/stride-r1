// Turns a spoken sentence into a structured command.
// Pure function, no DOM: unit tested in tests/parser.test.js.

const UNITS = {
  zero: 0, oh: 0, one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7,
  eight: 8, nine: 9, ten: 10, eleven: 11, twelve: 12, thirteen: 13, fourteen: 14,
  fifteen: 15, sixteen: 16, seventeen: 17, eighteen: 18, nineteen: 19,
};
const TENS = {
  twenty: 20, thirty: 30, forty: 40, fourty: 40, fifty: 50, sixty: 60,
  seventy: 70, eighty: 80, ninety: 90,
};

// "two hundred and forty five" -> "245". Leaves other words alone.
export function wordsToNumbers(text) {
  const tokens = text.split(/(\s+|-)/);
  const out = [];
  let current = null; // running number
  let pending = []; // separator tokens swallowed while inside a number
  const flush = () => {
    if (current !== null) out.push(String(current));
    current = null;
    out.push(...pending);
    pending = [];
  };
  for (const raw of tokens) {
    const w = raw.toLowerCase();
    if (/^\s+$|^-$/.test(raw)) {
      if (current !== null) pending.push(raw); else out.push(raw);
      continue;
    }
    if (w in UNITS || w in TENS) {
      const v = w in UNITS ? UNITS[w] : TENS[w];
      if (current === null) current = v;
      else if (current % 100 === 0 || (current >= 20 && current % 10 === 0 && v < 10)) current += v;
      else { flush(); current = v; }
      pending = [];
      continue;
    }
    if (w === 'hundred' && current !== null) { current *= 100; pending = []; continue; }
    if (w === 'thousand' && current !== null) { current *= 1000; pending = []; continue; }
    if (w === 'and' && current !== null && current >= 100) { pending.push(raw); continue; }
    flush();
    out.push(raw);
  }
  flush();
  return out.join('').replace(/\s+/g, ' ').trim();
}

const START_WORDS = /\b(start(?:ing|ed)?|begin(?:ning)?|began|resum(?:e|ing|ed)|continu(?:e|ing)|open(?:ing)?|pick(?:ing)? up|i(?:'m| am) (?:now )?(?:reading|playing)|reading|playing)\b/;
const END_WORDS = /\b(stop(?:ped|ping)?|finish(?:ed|ing)?|end(?:ed|ing)?|done(?: with)?|pause[ds]?|paus(?:ing)|clos(?:e|ed|ing)|complet(?:e|ed)|quit|put down|reached|got to|i'?m at|i am at|now at|left off)\b/;

const KIND_WORDS = [
  { re: /\b(magazine|issue|journal)\b/, kind: 'MAGAZINE' },
  { re: /\b(game|playing|played|play)\b/, kind: 'GAME' },
  { re: /\b(book|novel|reading|read)\b/, kind: 'BOOK' },
];

function extractProgress(t) {
  const res = {};
  let m;
  if ((m = t.match(/(\d+(?:\.\d+)?)\s*(?:%|percent|per cent)/))) res.percent = clampPct(parseFloat(m[1]));
  else if (/\b(halfway|half way|half)\b/.test(t)) res.percent = 50;
  else if (/\b(finished it|the end|completed it|finished the (?:book|game|magazine)|all done)\b/.test(t)) res.percent = 100;
  if ((m = t.match(/\b(?:page|pg|p\.?)\s*(?:number\s*)?(\d+)\b/))) res.page = parseInt(m[1], 10);
  else if ((m = t.match(/\b(?:at|on|from|to)\s+(\d+)\b(?!\s*(?:%|percent|pages|minutes|hours))/))) res.page = parseInt(m[1], 10);
  if ((m = t.match(/\b(?:of|out of|has|with|total(?:ling)?)\s+(\d+)\s*pages\b/)) || (m = t.match(/\b(\d+)\s*pages?\s*(?:long|total|in total)\b/))) res.totalPages = parseInt(m[1], 10);
  return res;
}

function clampPct(p) { return Math.max(0, Math.min(100, Math.round(p * 10) / 10)); }

// Strip command words and progress phrases to leave the title (and author).
function extractTitle(original) {
  let t = ' ' + original + ' ';
  const kill = [
    /\b(?:out of|of|has|with|total(?:ling)?)\s+\d+\s*pages\b/gi,
    /\b\d+\s*pages?\s*(?:long|total|in total)\b/gi,
    /\b(?:at|on|from|to|around|about)?\s*(?:page|pg|p\.)\s*(?:number\s*)?\d+\b/gi,
    /\b(?:at|on|from|to|around|about)?\s*\d+(?:\.\d+)?\s*(?:%|percent|per cent)/gi,
    /\b(?:at|on|from|to)\s+\d+\b/gi,
    /\b(?:at |from |to )?(?:the )?(?:halfway|half way|half)(?: point| mark)?\b/gi,
    /\b(?:i'?m|i am|i have|i've|i|just|now|today|again|please|okay|ok|hey|rabbit|so|and)\b/gi,
    /\b(?:start(?:ing|ed)?|begin(?:ning)?|began|resum(?:e|ing|ed)|continu(?:e|ing)|open(?:ing)?|pick(?:ing)? up|stop(?:ped|ping)?|finish(?:ed|ing)?|end(?:ed|ing)?|done(?: with)?|pause[ds]?|pausing|clos(?:e|ed|ing)|complet(?:e|ed)|quit|put down|reached|got to|left off|reading|playing|to read|to play)\b/gi,
    /\b(?:the )?(?:book|novel|magazine|game|issue)\b(?:\s+called|\s+named)?/gi,
    /\b(?:called|named|titled)\b/gi,
    /\b(?:session|for now|for today|it)\b/gi,
    /[.,!?;:]+/g,
  ];
  for (const re of kill) t = t.replace(re, ' ');
  t = t.replace(/\s+/g, ' ').trim();
  t = t.replace(/^(?:(?:with|at|on|in|from|to|of|reading|my)\s+)+/i, '').replace(/(?:\s+(?:at|on|from|to|of|with))+$/i, '').trim();
  let author = null;
  const m = t.match(/^(.*?)\s+by\s+(.+)$/i);
  if (m && m[1].trim()) { t = m[1].trim(); author = titleCase(m[2].trim()); }
  return { title: t ? titleCase(t) : null, author };
}

const SMALL = new Set(['a', 'an', 'the', 'of', 'and', 'or', 'in', 'on', 'to', 'for', 'at', 'by', 'with']);
export function titleCase(s) {
  return s.split(' ').map((w, i) => {
    const lw = w.toLowerCase();
    if (i > 0 && SMALL.has(lw)) return lw;
    if (/[A-Z].*[A-Z]|\d/.test(w)) return w; // keep acronyms / mixed case like "iOS"
    return lw.charAt(0).toUpperCase() + lw.slice(1);
  }).join(' ');
}

export function parseCommand(input) {
  if (!input || !input.trim()) return { intent: 'unknown', raw: input || '' };
  const raw = input.trim();
  const normalized = wordsToNumbers(raw);
  const t = normalized.toLowerCase();

  if (/\b(help|what can (?:i|you) (?:say|do))\b/.test(t)) return { intent: 'help', raw };
  if (/\b(suggest|recommend|what should i (?:read|play)|next (?:book|read))\b/.test(t)) return { intent: 'suggest', raw };
  if (/\b(undo|cancel (?:that|last))\b/.test(t)) return { intent: 'undo', raw };
  if (/\b(sync|upload|backup|back up)\b/.test(t) && !/\bpage\b/.test(t)) return { intent: 'sync', raw };
  if (/\b(stats?|statistics|how (?:am i|fast|much)|reading rate|progress|summary|analy[sz]|when will i finish|how long)\b/.test(t)) {
    const { title } = extractTitle(normalized.replace(/\b(stats?|statistics|how am i doing|how fast|how much|reading rate|progress|summary|analy[sz]\w*|when will i finish|how long(?: will it take)?(?: to finish)?|for|on|show|me|my|what'?s|whats|tell)\b/gi, ' '));
    return { intent: 'stats', title, raw };
  }
  if (/\b(what am i reading|currently reading|open sessions|list)\b/.test(t)) return { intent: 'list', raw };

  const progress = extractProgress(t);
  const isEnd = END_WORDS.test(t);
  const isStart = START_WORDS.test(t);
  let intent = 'unknown';
  // End words win when both appear ("stopped reading Dune at page 80").
  if (isEnd) intent = 'end';
  else if (isStart) intent = 'start';
  else if (progress.page != null || progress.percent != null) intent = 'progress'; // "Dune page 80": app decides start vs end

  let kind = null;
  for (const k of KIND_WORDS) if (k.re.test(t)) { kind = k.kind; break; }
  const { title, author } = extractTitle(normalized);

  return { intent, title, author, kind, ...progress, raw };
}
