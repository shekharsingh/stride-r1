// Fills in book details (author, pages, genre, ISBN, cover) from Open Library, and falls back to
// the r1 LLM for genres of games, magazines and anything Open Library doesn't know.

import { askLLMJson } from './r1.js';
import { normTitle } from './model.js';

const GENRES = [
  ['Science Fiction', /science fiction|sci-fi|space opera|dystopi|cyberpunk/],
  ['Fantasy', /fantasy|magic|dragons|wizards/],
  ['Mystery & Thriller', /mystery|detective|thriller|crime|suspense/],
  ['Romance', /romance|love stories/],
  ['Horror', /horror|ghost|vampire/],
  ['Historical Fiction', /historical fiction/],
  ['Biography & Memoir', /biograph|memoir|autobiograph/],
  ['History', /\bhistory\b|world war|ancient/],
  ['Business & Finance', /business|finance|economics|management|investing|entrepreneur/],
  ['Self-Help', /self-help|self help|personal development|habits|success|motivation|psychology/],
  ['Science', /science|physics|biology|astronomy|chemistry|evolution|mathematics/],
  ['Technology', /computer|programming|software|technology|artificial intelligence/],
  ['Philosophy & Religion', /philosophy|religion|spiritual|buddhism|christian|hindu/],
  ['Poetry', /poetry|poems/],
  ['Children & Young Adult', /juvenile|children|young adult/],
  ['Comics & Graphic Novels', /comic|graphic novel|manga/],
  ['Classics', /classic/],
  ['Literary Fiction', /fiction/],
];

export function genreFromSubjects(subjects = []) {
  const text = subjects.join(' | ').toLowerCase();
  for (const [g, re] of GENRES) if (re.test(text)) return g;
  return null;
}

export async function openLibraryLookup(title, author) {
  const q = new URLSearchParams({ title, limit: '1', fields: 'title,author_name,number_of_pages_median,subject,first_publish_year,isbn,cover_i,publisher' });
  if (author) q.set('author', author);
  const r = await fetch('https://openlibrary.org/search.json?' + q);
  if (!r.ok) return null;
  const d = (await r.json()).docs?.[0];
  if (!d) return null;
  // Guard against a confident wrong hit: the found title must contain the asked one, or vice versa.
  const a = normTitle(title); const b = normTitle(d.title);
  if (!a || !b || !(a.includes(b) || b.includes(a))) return null;
  return {
    title: d.title,
    author: d.author_name?.[0] || null,
    totalPages: d.number_of_pages_median || null,
    subjects: (d.subject || []).slice(0, 15),
    genre: genreFromSubjects(d.subject || []),
    isbn: d.isbn?.find((i) => i.length === 13) || d.isbn?.[0] || null,
    coverUrl: d.cover_i ? `https://covers.openlibrary.org/b/id/${d.cover_i}-L.jpg` : null,
    publisher: d.publisher?.[0] || null,
    publishedYear: d.first_publish_year || null,
  };
}

export async function llmClassify(item) {
  const j = await askLLMJson(
    `Classify this ${item.kind.toLowerCase()} titled "${item.title}"${item.author ? ` by ${item.author}` : ''}. `
    + 'Return {"genre":"short genre","author":"author/creator or null","totalPages":number or null}.',
  );
  return j && typeof j.genre === 'string' ? j : null;
}

// Mutates and returns the item with any newly found fields. Never overwrites user-set values.
export async function enrich(item) {
  let info = null;
  if (item.kind === 'BOOK') {
    try { info = await openLibraryLookup(item.title, item.author); } catch (e) { console.warn('lookup failed', e); }
  }
  if (!info?.genre) {
    const l = await llmClassify(item);
    if (l) info = { ...(info || {}), genre: l.genre, author: info?.author || l.author || null, totalPages: info?.totalPages || l.totalPages || null };
  }
  if (!info) return { item, changed: false };
  let changed = false;
  for (const k of ['author', 'totalPages', 'genre', 'isbn', 'coverUrl', 'publisher', 'publishedYear']) {
    if (item[k] == null && info[k] != null) { item[k] = info[k]; changed = true; }
  }
  if ((!item.subjects || !item.subjects.length) && info.subjects?.length) { item.subjects = info.subjects; changed = true; }
  if (changed) item.updatedAt = new Date().toISOString();
  return { item, changed };
}

export async function llmSuggestions(profile, kind = 'BOOK') {
  const j = await askLLMJson(
    `Suggest 3 ${kind === 'GAME' ? 'games' : 'books'} for someone whose favourite genres are ${profile.topGenres.join(', ') || 'unknown'}, `
    + `favourite authors ${profile.topAuthors.join(', ') || 'unknown'}, and who recently finished ${profile.finishedTitles.join(', ') || 'nothing yet'}. `
    + `Do not suggest any of: ${profile.allTitles.join(', ') || 'none'}. `
    + 'Return {"suggestions":[{"title":"","author":"","why":"one short sentence"}]}.',
  );
  return Array.isArray(j?.suggestions) ? j.suggestions.slice(0, 3) : [];
}
