// One topic of the reference at /help/<id>: its section from the server
// (/help/topic/<id>), a breadcrumb to its group, and links to the topics
// before and after it in the index.
import './docs.css';
import { el, mechSection, type MechSection } from './mechdoc';

interface Topic { id: string; title: string; summary: string; }
interface Group { title: string; topics: Topic[]; }

const style = document.createElement('style');
style.textContent = `
nav.pager { display: flex; justify-content: space-between; gap: 1rem; flex-wrap: wrap;
  margin-top: 2rem; padding-top: .8rem; border-top: 1px solid #1c212b; font-size: 13px; }
`;
document.head.append(style);

void (async () => {
  const id = location.pathname.replace(/\/+$/, '').split('/').pop() ?? '';
  const root = document.getElementById('root')!;
  let sec: MechSection | null = null;
  let groups: Group[] = [];
  try {
    const [s, g] = await Promise.all([fetch(`/help/topic/${encodeURIComponent(id)}`), fetch('/help/index.json')]);
    if (s.ok) sec = await s.json();
    if (g.ok) groups = await g.json();
  } catch {
    /* offline: say so below */
  }
  if (!sec) {
    root.append(el('p', 'This topic could not be loaded.', 'note'));
    return;
  }
  document.title = `bluproto — ${sec.title.toLowerCase()}`;
  document.getElementById('title')!.textContent = sec.title;
  const here = document.getElementById('crumb-here');
  if (here) here.textContent = sec.title;
  // The section's own heading would repeat the page title.
  const host = el('div');
  mechSection(sec, host);
  host.querySelector('h2')?.remove();
  root.append(...Array.from(host.childNodes));

  const flat = groups.flatMap(g => g.topics.map(t => ({ ...t, group: g.title })));
  const i = flat.findIndex(t => t.id === id);
  const crumbGroup = document.getElementById('crumb-group');
  if (i >= 0 && crumbGroup) {
    const a = el('a', flat[i].group);
    a.href = `/help#${flat[i].group.toLowerCase().replace(/[^a-z]+/g, '-')}`;
    crumbGroup.replaceWith(a);
  }
  const pager = document.getElementById('pager');
  if (pager && i >= 0) {
    const prev = flat[i - 1], next = flat[i + 1];
    const a1 = el('a', prev ? `← ${prev.title}` : '');
    if (prev) { a1.href = `/help/${prev.id}`; a1.rel = 'prev'; }
    const a2 = el('a', next ? `${next.title} →` : '');
    if (next) { a2.href = `/help/${next.id}`; a2.rel = 'next'; }
    pager.append(a1, a2);
  }
})();
