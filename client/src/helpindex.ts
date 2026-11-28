// The /help index: every topic of the reference, one page each, grouped by
// area. The mechanics topics come from the server (Mechanics.topicIndex), each
// with its first sentence; the art topics from artTopics.ts.
import './docs.css';
import { el } from './mechdoc';
import { ART_TOPICS } from './artTopics';

interface Topic { id: string; title: string; summary: string; }
interface Group { title: string; topics: Topic[]; }

const style = document.createElement('style');
style.textContent = `
ul.topics { list-style: none; margin: .6rem 0 0; padding: 0; max-width: 72ch; }
ul.topics li { padding: .4rem 0; border-top: 1px solid #1c212b; }
ul.topics li:first-child { border-top: 0; }
ul.topics a { font-weight: 600; }
ul.topics p { margin: .1rem 0 0; color: #8b93a3; }
`;
document.head.append(style);

function group(title: string, id: string, items: { href: string; title: string; summary?: string }[]): HTMLElement {
  const box = el('section');
  const h = el('h2', title);
  h.id = id;
  const ul = el('ul', undefined, 'topics');
  for (const it of items) {
    const li = el('li');
    const a = el('a', it.title);
    a.href = it.href;
    li.append(a);
    if (it.summary) li.append(el('p', it.summary));
    ul.append(li);
  }
  box.append(h, ul);
  return box;
}

void (async () => {
  const root = document.getElementById('root')!;
  let groups: Group[] = [];
  try {
    const r = await fetch('/help/index.json');
    if (r.ok) groups = await r.json();
  } catch {
    /* offline: the art and the pages below still list */
  }
  for (const g of groups) {
    root.append(group(g.title, g.title.toLowerCase().replace(/[^a-z]+/g, '-'),
      g.topics.map(t => ({ href: `/help/${t.id}`, title: t.title, summary: t.summary }))));
  }
  root.append(group('Energy', 'energy', [
    { href: '/help/energy', title: 'Where the energy goes', summary: 'Grass to grazers to hunters, scavengers and parasites, in blocks.' },
  ]));
  const art = el('div');
  art.id = 'art';
  for (const name of [...new Set(ART_TOPICS.map(t => t.group))]) {
    art.append(group(name, name.toLowerCase().replace(/[^a-z]+/g, '-'),
      ART_TOPICS.filter(t => t.group === name).map(t => ({ href: `/help/art/${t.id}`, title: t.title }))));
  }
  root.append(art);
  root.append(group('Other references', 'other', [
    { href: '/tiles', title: 'Tiles', summary: 'Every ground type, its flags and its variants.' },
    { href: '/help/design', title: 'Design system', summary: "The viewer's controls and their rules." },
  ]));
})();
