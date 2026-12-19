// Post-it and Reminders screens. Views follow the same shape as in app.js:
// { title, build() -> html, update(now), act: {...}, change(el), input(el), wheel(d), click(), long() }
import * as N from './notes.js';
import { fmtUntil, uid } from './engine.js';

export const DEFAULT_NOTES = () => {
  const cats = [];
  const add = (name, subs = [], group = 'all') => {
    const c = N.newCat(cats, name, uid() + cats.length);
    c.group = group;
    cats.push(c);
    for (const s of subs) c.subs.push(N.newSub(c, s, uid() + s));
  };
  add('General');
  add('Work', ['Meetings', 'Tasks'], 'week');
  add('Personal', ['Home', 'Health'], 'month');
  return { cats, items: [], view: 'board', filter: 'all', cursor: N.ymd(new Date()), selDay: N.ymd(new Date()) };
};

const fmtWhen = (at) => new Date(at).toLocaleString([], { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
const fmtDay = (d) => { const x = N.parseYmd(d); return `${N.DOW[(x.getDay() + 6) % 7]} ${x.getDate()} ${N.MONTHS[x.getMonth()]}`; };
const nowLocal = (plusMin = 60) => {
  const d = new Date(Date.now() + plusMin * 60000);
  d.setMinutes(Math.ceil(d.getMinutes() / 15) * 15, 0, 0);
  return `${N.ymd(d)}T${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
};

export function notesViews(ctx) {
  const { esc, save, go, rebuild, toast } = ctx;
  const NS = () => ctx.S.notes;
  const cat = (id) => NS().cats.find((c) => c.id === id) || NS().cats[0];
  const sub = (c, id) => c?.subs.find((s) => s.id === id) || null;
  const visible = () => NS().items.filter((n) => NS().filter === 'all' || n.catId === NS().filter);

  let draft = null; // note being edited
  let editReturn = 'notes';
  let openSwatch = null; // category whose colour row is open in the manager

  // ----- voice dictation
  let listening = false, transcribing = false;
  const micUi = () => {
    const b = document.querySelector('#mic');
    if (!b) return;
    b.classList.toggle('rec', listening);
    b.textContent = listening ? '■ Stop (or release)' : transcribing ? '… listening done, writing' : '🎤 Dictate';
  };
  async function dictate() {
    if (listening) { ctx.voice.stop(); return; }
    if (transcribing) return;
    if (ctx.voice.mode() === 'typed') { toast('Voice needs set-up: ⚙ Settings → Voice', 4500); return; }
    listening = true; micUi();
    let heard = '';
    try {
      const p = ctx.voice.start();
      transcribing = ctx.voice.mode() === 'whisper';
      heard = await p;
    } catch (e) {
      listening = false; transcribing = false; micUi();
      toast(/not-allowed|denied/i.test(e.message) ? 'Microphone blocked. Allow mic access for this creation.' : e.message || 'Voice failed', 5000);
      return;
    }
    listening = false; transcribing = false; micUi();
    if (!heard) { toast("Didn't catch that"); return; }
    if (!draft) return; // left the editor meanwhile
    const p = N.parseDictation(heard, Date.now(), NS().cats);
    draft.text = draft.text.trim() ? `${draft.text.trim()} ${p.text}` : p.text;
    if (p.priority) draft.priority = p.priority;
    if (p.catId && p.catId !== draft.catId) { draft.catId = p.catId; draft.subId = null; }
    if (p.remindAt) draft.remindAt = p.remindAt;
    rebuild();
    toast(`Heard: “${heard}”${p.remindAt ? ' · 🔔 ' + fmtWhen(p.remindAt) : ''}`, 4000);
  }
  const stopDictation = () => { if (listening) ctx.voice.stop(); };

  const openEditor = (note, ret) => {
    editReturn = ret;
    draft = note ? { ...note } : {
      id: null, catId: NS().filter !== 'all' ? NS().filter : NS().cats[0].id, subId: null, text: '', priority: 'none', color: null,
      date: NS().view === 'month' ? NS().selDay : N.ymd(new Date()), remindAt: ret === 'reminders' ? nowLocal() : null, done: false,
    };
    go('noteEdit');
  };

  // ----- shared renderers
  const metaHtml = (n) => {
    const c = cat(n.catId), s = sub(c, n.subId), p = N.prio(n.priority);
    return `${n.priority !== 'none' ? `<span class="pdot" style="background:${p.color}" title="${p.name}"></span>` : ''}`
      + `${s ? `<span class="subchip" style="background:${s.color};color:${N.inkFor(s.color)}">${esc(s.name)}</span>` : ''}`
      + `${n.remindAt ? `<span class="bell">🔔 ${fmtWhen(n.remindAt)}</span>` : ''}`;
  };
  const row = (n) => {
    const c = cat(n.catId), col = N.noteColor(n, c);
    return `<div class="nrow ${n.done ? 'done' : ''}" data-act="edit" data-arg="${n.id}" style="border-left-color:${col}">
      <div class="grow"><div class="ntext">${esc(n.text) || '<i class="muted">(empty)</i>'}</div><div class="nmeta">${metaHtml(n)}</div></div>
      <button class="tick" data-act="toggle" data-arg="${n.id}" style="border-color:${col}">${n.done ? '✓' : ''}</button></div>`;
  };
  const sticky = (n, i) => {
    const c = cat(n.catId), col = N.noteColor(n, c), ink = N.inkFor(col), p = N.prio(n.priority);
    return `<div class="sticky ${n.done ? 'done' : ''}" data-act="edit" data-arg="${n.id}" style="background:${col};color:${ink};--r:${[-2, 1.5, -1, 2][i % 4]}deg">
      ${n.priority !== 'none' ? `<span class="spin" style="background:${p.color}"></span>` : ''}
      <div class="stext">${esc(n.text)}</div>
      <div class="sfoot">${sub(c, n.subId) ? esc(sub(c, n.subId).name) : esc(c.name)}${n.remindAt ? ' · 🔔' : ''}</div></div>`;
  };
  const empty = (msg) => `<p class="muted pad">${msg}</p>`;

  // ----- views
  const notes = {
    title: '📝 Post-it',
    build() {
      const st = NS(), items = visible();
      const vbtns = N.VIEWS.map((v) => `<button data-act="view" data-arg="${v.k}" class="${st.view === v.k ? 'on' : ''}" title="${v.name}">${v.icon}</button>`).join('');
      const chips = [`<button data-act="filter" data-arg="all" class="chip2 ${st.filter === 'all' ? 'on' : ''}">All ${st.items.length}</button>`]
        .concat(st.cats.map((c) => `<button data-act="filter" data-arg="${c.id}" class="chip2 ${st.filter === c.id ? 'on' : ''}" style="--c:${c.color}">${esc(c.name)} ${st.items.filter((n) => n.catId === c.id).length}</button>`)).join('');
      let body = '';
      if (st.view === 'card') {
        const list = N.sortNotes(items);
        if (!list.length) body = empty('No notes yet. Tap ＋ or 🎤 to add one.');
        else {
          st.cardIdx = Math.max(0, Math.min(st.cardIdx || 0, list.length - 1));
          const n = list[st.cardIdx], c = cat(n.catId), s = sub(c, n.subId), p = N.prio(n.priority), col = N.noteColor(n, c);
          body = `<div class="cardnav"><button data-act="card" data-arg="-1" ${st.cardIdx ? '' : 'disabled'}>‹</button>
              <span>${st.cardIdx + 1} / ${list.length}</span><button data-act="card" data-arg="1" ${st.cardIdx < list.length - 1 ? '' : 'disabled'}>›</button></div>
            <div class="bigcard ${n.done ? 'done' : ''}" data-act="edit" data-arg="${n.id}" style="--c:${col};--ink:${N.inkFor(col)}">
              <div class="bc-head"><span>${esc(c.name)}${s ? ' · ' + esc(s.name) : ''}</span>${n.priority !== 'none' ? `<b style="background:${p.color}">${p.name}</b>` : ''}</div>
              <div class="bc-text">${esc(n.text)}</div>
              <div class="bc-foot">${n.remindAt ? `🔔 ${fmtWhen(n.remindAt)} · <span class="rwhen" data-at="${n.remindAt}">${fmtUntil(n.remindAt, Date.now())}</span>` : `📅 ${fmtDay(N.noteDay(n))}`}</div>
            </div>
            <div class="ctrl"><button data-act="toggle" data-arg="${n.id}">${n.done ? '↺ Undo' : '✓ Done'}</button><button data-act="edit" data-arg="${n.id}">✎ Edit</button></div>`;
        }
      } else if (st.view === 'list') {
        const cats = st.filter === 'all' ? st.cats : [cat(st.filter)];
        body = cats.map((c) => {
          const its = items.filter((n) => n.catId === c.id);
          if (!its.length && st.filter === 'all') return '';
          const groups = N.groupNotes(its, c.group);
          return `<div class="cathead" style="--c:${c.color}">${esc(c.name)}<span>${{ all: 'all together', month: 'month-wise', week: 'week-wise' }[c.group]}</span></div>`
            + (groups.length ? groups.map((g) => `${c.group !== 'all' ? `<div class="ghead">${g.label}</div>` : ''}${g.items.map(row).join('')}`).join('') : empty('No notes here yet.'));
        }).join('') || empty('No notes yet. Tap ＋ to add one.');
      } else if (st.view === 'board') {
        body = items.length ? `<div class="board">${N.sortNotes(items).map(sticky).join('')}</div>` : empty('Your board is empty. Tap ＋ to stick a note.');
      } else if (st.view === 'priority') {
        body = N.byPriority(items).filter((g) => g.items.length).map((g) =>
          `<div class="cathead" style="--c:${g.color}">${g.name}<span>${g.items.length}</span></div>${g.items.map(row).join('')}`).join('') || empty('No notes yet.');
      } else if (st.view === 'week') {
        const days = N.weekDays(N.parseYmd(st.cursor));
        const today = N.ymd(new Date());
        body = `<div class="calnav"><button data-act="shift" data-arg="-7">‹</button><span>${N.groupLabel(N.groupKey({ date: days[0] }, 'week'), 'week')}</span><button data-act="shift" data-arg="7">›</button></div>`
          + days.map((d) => {
            const its = N.sortNotes(items.filter((n) => N.noteDay(n) === d));
            return `<div class="wday ${d === today ? 'today' : ''}"><div class="wlabel" data-act="addOn" data-arg="${d}">${fmtDay(d)} <span>＋</span></div>${its.map(row).join('')}</div>`;
          }).join('');
      } else if (st.view === 'month') {
        const c = N.parseYmd(st.cursor), today = N.ymd(new Date());
        const grid = N.monthGrid(c.getFullYear(), c.getMonth());
        const byDay = {};
        for (const n of items) (byDay[N.noteDay(n)] ||= []).push(n);
        const sel = st.selDay;
        body = `<div class="calnav"><button data-act="shift" data-arg="-30">‹</button><span>${N.MONTHS[c.getMonth()]} ${c.getFullYear()}</span><button data-act="shift" data-arg="30">›</button></div>
          <div class="mgrid">${N.DOW.map((d) => `<b>${d[0]}</b>`).join('')}${grid.flat().map((d) => d
            ? `<button data-act="day" data-arg="${d}" class="mday ${d === today ? 'today' : ''} ${d === sel ? 'sel' : ''}">${+d.slice(8)}<span>${(byDay[d] || []).slice(0, 3).map((n) => `<i style="background:${N.noteColor(n, cat(n.catId))}"></i>`).join('')}</span></button>`
            : '<span></span>').join('')}</div>
          <div class="ghead">${fmtDay(sel)} <button class="link" data-act="addOn" data-arg="${sel}">＋ add</button></div>
          ${N.sortNotes(byDay[sel] || []).map(row).join('') || empty('Nothing on this day.')}`;
      }
      return `<div class="ntools"><div class="vsw">${vbtns}</div><button data-act="cats" title="Categories">🏷</button><button data-act="voice" title="Dictate a note">🎤</button><button data-act="add" class="primary">＋</button></div>
        <div class="chips">${chips}</div><div id="nbody">${body}</div>`;
    },
    act: {
      view(v) { NS().view = v; save(); rebuild(); },
      filter(f) { NS().filter = f; NS().cardIdx = 0; save(); rebuild(); },
      add() { openEditor(null, 'notes'); },
      voice() { openEditor(null, 'notes'); dictate(); },
      addOn(d) { openEditor(null, 'notes'); draft.date = d; rebuild(); },
      edit(id) { openEditor(NS().items.find((n) => n.id === id), 'notes'); },
      toggle(id) { const n = NS().items.find((x) => x.id === id); n.done = !n.done; n.updated = Date.now(); save(); rebuild(); },
      cats() { go('cats'); },
      shift(d) {
        const c = N.parseYmd(NS().cursor);
        if (Math.abs(d) === 30) { c.setDate(1); c.setMonth(c.getMonth() + Math.sign(d)); } else c.setDate(c.getDate() + d);
        NS().cursor = N.ymd(c); save(); rebuild();
      },
      day(d) { NS().selDay = d; save(); rebuild(); },
      card(d) {
        const n = visible().length;
        NS().cardIdx = Math.max(0, Math.min((NS().cardIdx || 0) + d, n - 1)); save(); rebuild();
      },
    },
    update(now) { document.querySelectorAll('.rwhen').forEach((el) => { el.textContent = fmtUntil(el.dataset.at, now); }); },
    wheel(d) { if (NS().view === 'card') this.act.card(d); else ctx.scroll(d * 50); },
    click() {
      if (NS().view === 'card') { const n = N.sortNotes(visible())[NS().cardIdx || 0]; if (n) { this.act.edit(n.id); return; } }
      this.act.add();
    },
    long() { this.act.voice(); },
    longEnd() { stopDictation(); },
  };

  const noteEdit = {
    get title() { return draft?.id ? '✎ Edit post-it' : '＋ New post-it'; },
    build() {
      const st = NS(), c = cat(draft.catId), col = N.noteColor(draft, c);
      return `<textarea id="ntext" rows="3" placeholder="Write your note…" maxlength="500" style="background:${col};color:${N.inkFor(col)}">${esc(draft.text)}</textarea>
        <button id="mic" class="mic${listening ? ' rec' : ''}" data-act="mic">${listening ? '■ Stop (or release)' : '🎤 Dictate'}</button>
        <div class="two"><label>Category<select data-f="catId">${st.cats.map((x) => `<option value="${x.id}" ${x.id === draft.catId ? 'selected' : ''}>${esc(x.name)}</option>`).join('')}</select></label>
          <label>Sub-category<select data-f="subId"><option value="">—</option>${c.subs.map((s) => `<option value="${s.id}" ${s.id === draft.subId ? 'selected' : ''}>${esc(s.name)}</option>`).join('')}</select></label></div>
        <label>Priority</label><div class="seg">${N.PRIORITIES.map((p) => `<button data-act="prio" data-arg="${p.k}" class="${draft.priority === p.k ? 'on' : ''}" style="--c:${p.color}">${p.name}</button>`).join('')}</div>
        <label>Colour</label><div class="swatches"><button data-act="color" data-arg="" class="sw auto ${!draft.color ? 'on' : ''}" style="background:${c.color}" title="Category colour">A</button>${N.PALETTE.map((p) => `<button data-act="color" data-arg="${p}" class="sw ${draft.color === p ? 'on' : ''}" style="background:${p}"></button>`).join('')}</div>
        <div class="two"><label>Date<input type="date" data-f="date" value="${draft.date}"></label>
          <label class="row rem"><input type="checkbox" data-f="hasRem" ${draft.remindAt ? 'checked' : ''}> 🔔 Reminder</label></div>
        ${draft.remindAt ? `<input type="datetime-local" data-f="remindAt" value="${draft.remindAt}">` : '<div class="muted">Simple note. Turn on 🔔 to make it a reminder.</div>'}
        ${draft.id ? `<label class="row"><input type="checkbox" data-f="done" ${draft.done ? 'checked' : ''}> Done</label>` : ''}
        <div class="ctrl"><button data-act="saveN" class="primary">Save</button><button data-act="cancelN">Cancel</button>${draft.id ? '<button data-act="delN" class="danger">Delete</button>' : ''}</div>`;
    },
    input(el) { if (el.id === 'ntext') draft.text = el.value; },
    change(el) {
      const f = el.dataset.f;
      if (!f) return;
      if (f === 'catId') { draft.catId = el.value; draft.subId = null; rebuild(); }
      else if (f === 'subId') draft.subId = el.value || null;
      else if (f === 'date') draft.date = el.value || N.ymd(new Date());
      else if (f === 'hasRem') { draft.remindAt = el.checked ? nowLocal() : null; rebuild(); }
      else if (f === 'remindAt') draft.remindAt = el.value || draft.remindAt;
      else if (f === 'done') draft.done = el.checked;
    },
    act: {
      mic() { dictate(); },
      prio(k) { draft.priority = k; rebuild(); },
      color(c) { draft.color = c || null; rebuild(); },
      saveN() {
        draft.text = (document.querySelector('#ntext')?.value ?? draft.text).trim();
        if (!draft.text) { toast('Write something first'); return; }
        const items = NS().items, now = Date.now();
        const old = draft.id ? items.find((n) => n.id === draft.id) : null;
        const fired = draft.remindAt && old && old.remindAt === draft.remindAt ? old.fired : !!draft.remindAt && new Date(draft.remindAt).getTime() <= now && !old;
        const n = { ...draft, fired: !!fired, updated: now };
        if (old) Object.assign(old, n);
        else items.push({ ...n, id: uid(), created: now });
        save(); toast(draft.remindAt ? '🔔 Saved with reminder' : 'Saved');
        draft = null; go(editReturn);
      },
      cancelN() { draft = null; go(editReturn); },
      delN(_, btn) {
        if (!btn.dataset.sure) { btn.dataset.sure = 1; btn.textContent = 'Sure?'; return; }
        NS().items = NS().items.filter((n) => n.id !== draft.id);
        save(); draft = null; go(editReturn);
      },
    },
    wheel(d) { ctx.scroll(d * 50); },
    long() { if (!listening) dictate(); },
    longEnd() { stopDictation(); },
  };

  const cats = {
    title: '🏷 Categories',
    build() {
      const st = NS();
      return st.cats.map((c) => `<div class="catbox" style="--c:${c.color}">
          <div class="catrow"><button class="sw big" data-act="swatch" data-arg="${c.id}" style="background:${c.color}"></button>
            <input data-cat="${c.id}" data-f="name" value="${esc(c.name)}" maxlength="24">
            <button data-act="delC" data-arg="${c.id}" class="danger">✕</button></div>
          ${openSwatch === c.id ? `<div class="swatches">${N.PALETTE.map((p) => `<button data-act="setColor" data-arg="${c.id}|${p}" class="sw ${c.color === p ? 'on' : ''}" style="background:${p}"></button>`).join('')}</div>` : ''}
          <select data-cat="${c.id}" data-f="group">${[['all', 'All together'], ['month', 'Month-wise'], ['week', 'Week-wise']].map(([v, l]) => `<option value="${v}" ${c.group === v ? 'selected' : ''}>${l}</option>`).join('')}</select>
          <div class="subs">${c.subs.map((s) => `<span class="subchip" style="background:${s.color};color:${N.inkFor(s.color)}" data-act="subColor" data-arg="${c.id}|${s.id}">${esc(s.name)} <b data-act="delSub" data-arg="${c.id}|${s.id}">✕</b></span>`).join('')}</div>
          <form class="addsub" data-cat="${c.id}"><input placeholder="＋ sub-category" maxlength="20"><button>Add</button></form>
        </div>`).join('')
        + `<form class="addsub" data-cat="new"><input placeholder="New category" maxlength="24"><button class="primary">＋</button></form>
        <p class="muted pad">Colours are picked automatically; tap a swatch to change a category, tap a sub-category to cycle its colour.</p>`;
    },
    change(el) {
      const c = NS().cats.find((x) => x.id === el.dataset.cat);
      if (!c) return;
      if (el.dataset.f === 'name' && el.value.trim()) c.name = el.value.trim();
      if (el.dataset.f === 'group') c.group = el.value;
      save();
    },
    submit(form) {
      const name = form.querySelector('input').value.trim();
      if (!name) return;
      const st = NS();
      if (form.dataset.cat === 'new') st.cats.push(N.newCat(st.cats, name, uid()));
      else { const c = st.cats.find((x) => x.id === form.dataset.cat); c.subs.push(N.newSub(c, name, uid())); }
      save(); rebuild();
    },
    act: {
      swatch(id) { openSwatch = openSwatch === id ? null : id; rebuild(); },
      setColor(arg) { const [id, col] = arg.split('|'); cat(id).color = col; openSwatch = null; save(); rebuild(); },
      subColor(arg) {
        const [cid, sid] = arg.split('|'), s = sub(cat(cid), sid);
        if (!s) return;
        s.color = N.PALETTE[(N.PALETTE.indexOf(s.color) + 1) % N.PALETTE.length]; save(); rebuild();
      },
      delSub(arg) {
        const [cid, sid] = arg.split('|'), c = cat(cid);
        c.subs = c.subs.filter((s) => s.id !== sid);
        NS().items.forEach((n) => { if (n.subId === sid) n.subId = null; });
        save(); rebuild();
      },
      delC(id, btn) {
        const st = NS();
        if (st.cats.length < 2) { toast('Keep at least one category'); return; }
        if (!btn.dataset.sure) { btn.dataset.sure = 1; btn.textContent = '?'; toast('Tap again: its notes move to another category'); return; }
        st.cats = st.cats.filter((c) => c.id !== id);
        st.items.forEach((n) => { if (n.catId === id) { n.catId = st.cats[0].id; n.subId = null; } });
        if (st.filter === id) st.filter = 'all';
        save(); rebuild();
      },
    },
    wheel(d) { ctx.scroll(d * 50); },
  };

  const reminders = {
    title: '🔔 Reminders',
    build() {
      const now = Date.now(), b = N.reminderBuckets(NS().items, now);
      const rrow = (n) => {
        const c = cat(n.catId);
        return `<div class="rrow ${n.done ? 'done' : ''}" style="border-left-color:${N.noteColor(n, c)}">
          <div class="grow" data-act="edit" data-arg="${n.id}"><div class="ntext">${esc(n.text)}</div>
            <div class="nmeta"><span class="rwhen" data-at="${n.remindAt}">${fmtUntil(n.remindAt, now)}</span> · ${fmtWhen(n.remindAt)}
            <span class="catdot" style="background:${c.color}"></span>${esc(c.name)}${n.priority !== 'none' ? ` <span class="pdot" style="background:${N.prio(n.priority).color}"></span>` : ''}</div></div>
          ${n.done ? '' : `<button data-act="snooze" data-arg="${n.id}" title="Snooze 10 min">💤</button>`}
          <button class="tick" data-act="toggle" data-arg="${n.id}">${n.done ? '↺' : '✓'}</button></div>`;
      };
      const sec = (title, list, cls = '') => (list.length ? `<div class="ghead ${cls}">${title} · ${list.length}</div>${list.map(rrow).join('')}` : '');
      const body = sec('Overdue', b.overdue, 'red') + sec('Today', b.today) + sec('Upcoming', b.upcoming) + sec('Done', b.done.slice(0, 10), 'grey');
      return `<div class="ctrl"><button class="primary" data-act="add">＋ New reminder</button><button data-act="voice">🎤 Say it</button></div>
        ${body || '<p class="muted pad">No reminders. Any post-it with 🔔 turned on shows up here.</p>'}`;
    },
    update(now) { document.querySelectorAll('.rwhen').forEach((el) => { el.textContent = fmtUntil(el.dataset.at, now); }); },
    act: {
      add() { openEditor(null, 'reminders'); },
      voice() { openEditor(null, 'reminders'); dictate(); },
      edit(id) { openEditor(NS().items.find((n) => n.id === id), 'reminders'); },
      toggle(id) { const n = NS().items.find((x) => x.id === id); n.done = !n.done; n.updated = Date.now(); save(); rebuild(); },
      snooze(id) {
        const n = NS().items.find((x) => x.id === id);
        n.remindAt = N.snooze(10, Date.now()); n.fired = false; n.updated = Date.now();
        save(); toast('💤 Snoozed 10 min'); rebuild();
      },
    },
    wheel(d) { ctx.scroll(d * 50); },
    click() { this.act.add(); },
    long() { this.act.voice(); },
    longEnd() { stopDictation(); },
  };

  return { notes, noteEdit, cats, reminders };
}

// Check due reminders; called from the app's main loop.
export function checkReminders(S, now, notify, save) {
  for (const n of N.dueReminders(S.notes.items, now)) {
    n.fired = true;
    save();
    notify(`🔔 ${n.text}`, { fresh: now - new Date(n.remindAt).getTime() < 60000, say: `Reminder: ${n.text}` });
  }
}

export function notesSummary(S, now) {
  const items = S.notes.items, open = items.filter((n) => !n.done);
  const b = N.reminderBuckets(items, now);
  return {
    notes: `${open.length} notes${open.filter((n) => n.priority === 'high').length ? ` · ${open.filter((n) => n.priority === 'high').length} high` : ''}`,
    reminders: b.overdue.length || b.today.length || b.upcoming.length
      ? [b.overdue.length && `${b.overdue.length} overdue`, b.today.length && `${b.today.length} today`, b.upcoming.length && `${b.upcoming.length} upcoming`].filter(Boolean).join(' · ')
      : 'none set',
    overdue: b.overdue.length,
    next: b.today[0] || b.upcoming[0] || null,
  };
}
