// The mechanics-reference renderer, shared by every documentation page (/help
// and its /help/genome and /help/body subpages). The server hands each page a
// JSON list of sections — every figure in them read off the running
// simulation's own constants — and this module turns one section into DOM.
// One renderer for three pages, so the reference cannot drift apart visually
// and a new kind of block (a worked table, a channel list) reaches all of
// them at once.

export interface MechRow { label: string; value: string; unit: string; note: string; }
export interface MechTable { caption: string; headers: string[]; rows: string[][]; }
export interface MechItem { name: string; detail: string; idx?: string; }
export interface MechGroup { title: string; items: MechItem[]; }
export interface MechSection {
  id: string; title: string; intro: string; rows: MechRow[];
  table?: MechTable; groups?: MechGroup[];
}

/** The nav wraps to however many rows its links need, so the anchor offset
 *  can't be a constant — measure the real height and keep the scroll root's
 *  padding in step with it. Every documentation page has the one sticky
 *  #pagenav, so the measurement lives with the renderer they share.
 *
 *  Measured CLOSED even when it is open: following a link closes the menu, so
 *  the nav an arriving heading has to clear is the collapsed one. Measuring it
 *  open would push every anchor most of a screen too far down. */
export function syncNavPad(): void {
  const nav = document.getElementById('pagenav');
  if (!nav) return;
  const open = nav.classList.contains('open');
  if (open) nav.classList.remove('open');
  const h = nav.offsetHeight;
  if (open) nav.classList.add('open');
  document.documentElement.style.scrollPaddingTop = `${h + 8}px`;
}

/** Wires the narrow-screen "contents" disclosure. Runs on import, because all
 *  three documentation pages import this module and all three carry the same
 *  nav — a page that had to remember to call it is a page that will not. */
function wireNav(): void {
  const nav = document.getElementById('pagenav');
  const btn = document.getElementById('navtoggle');
  if (!nav || !btn) return;
  const setOpen = (open: boolean) => {
    nav.classList.toggle('open', open);
    btn.setAttribute('aria-expanded', String(open));
  };
  btn.addEventListener('click', () => setOpen(!nav.classList.contains('open')));
  // Following a link puts the menu away: left open it covers the heading the
  // link just scrolled to, which is the one thing the reader asked to see.
  nav.addEventListener('click', ev => {
    if ((ev.target as HTMLElement).closest('a')) setOpen(false);
  });
  window.addEventListener('resize', syncNavPad);
  syncNavPad();
}
if (typeof window !== 'undefined') wireNav();

/** Text into a fresh element, escaped by the DOM rather than by us. */
export function el<K extends keyof HTMLElementTagNameMap>(
    tag: K, text?: string, cls?: string): HTMLElementTagNameMap[K] {
  const e = document.createElement(tag);
  if (text !== undefined) e.textContent = text;
  if (cls) e.className = cls;
  return e;
}

function mechSection(m: MechSection, into: HTMLElement): void {
  const h = el('h2', m.title);
  h.id = m.id;
  into.append(h);
  // Blank-line-separated paragraphs, so the server can write more than one
  // without smuggling markup through the wire.
  for (const para of m.intro.split('\n\n')) into.append(el('p', para, 'note'));

  // A list, not a table: each fact is its name and figure on one line and the
  // reason under them, which reads the same on a phone as on a desk.
  if (m.rows.length) {
    const dl = el('dl', undefined, 'facts-list');
    for (const r of m.rows) {
      const item = el('div', undefined, 'fact');
      const v = el('dd', r.value, 'v');
      if (r.unit) {
        v.append(document.createTextNode(' '));
        v.append(el('span', r.unit, 'unit'));
      }
      item.append(el('dt', r.label), v);
      if (r.note) item.append(el('dd', r.note, 'why'));
      dl.append(item);
    }
    into.append(dl);
  }

  if (m.table) into.append(worked(m.table));
  if (m.groups) for (const g of m.groups) into.append(channels(g));
}

/** A named group of channels — a sensor bank, a set of acts, a clade's built-in
 *  reflexes. These describe a SURFACE rather than a quantity, so they read as a
 *  list of names with what each one means, not as a table of figures. Where the
 *  name is a wire name the engine itself uses, the list is checkable. */
export function channels(g: MechGroup): HTMLElement {
  const box = el('div', undefined, 'chan');
  box.append(el('h3', g.title));
  const dl = el('dl');
  for (const i of g.items) {
    dl.append(el('dt', i.name), el('dd', i.detail));
  }
  box.append(dl);
  return box;
}

/** A worked table: the constants above, applied across the range of bodies or
 *  paces the world can actually produce. This is where the model stops being a
 *  formula and starts being a claim about what living here is like. */
export function worked(w: MechTable): HTMLElement {
  // One entry per row: the row's first cell as its heading, then each other
  // column as "name: figure". A table of figures was wider than a phone.
  const box = el('div', undefined, 'tblock');
  box.append(el('p', w.caption, 'tcap'));
  const ul = el('ul', undefined, 'worked-list');
  for (const row of w.rows) {
    const li = el('li');
    const head = el('div', undefined, 'wh');
    head.append(el('span', w.headers[0] ?? '', 'k'), document.createTextNode(' '), el('b', row[0] ?? ''));
    li.append(head);
    const rest = el('div', undefined, 'wr');
    for (let i = 1; i < row.length; i++) {
      const pair = el('span', undefined, 'wp');
      pair.append(el('span', w.headers[i] ?? '', 'k'), document.createTextNode(' '), el('span', row[i], 'v'));
      rest.append(pair);
    }
    li.append(rest);
    ul.append(li);
  }
  box.append(ul);
  return box;
}

/**
 * Fetches one documentation page's sections and renders them into `mount`,
 * filing a link per section into the nav span named by `navGroup`. The whole
 * of a subpage's body, and the mechanics half of /help.
 */
export async function renderMechPage(url: string, mount: HTMLElement,
    navGroup?: string): Promise<MechSection[]> {
  let secs: MechSection[] = [];
  try {
    const r = await fetch(url);
    if (r.ok) secs = await r.json();
  } catch {
    /* offline: better a page with no rules on it than a page of stale ones */
  }
  for (const m of secs) {
    if (navGroup) {
      const host = document.getElementById(navGroup);
      if (host) {
        const a = document.createElement('a');
        a.href = `#${m.id}`;
        a.textContent = m.title;
        host.append(a);
      }
    }
  }
  for (const m of secs) mechSection(m, mount);
  return secs;
}
