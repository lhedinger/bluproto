// The /help/energy page: the energy economy as rows of blocks. The server
// computes every amount from the simulation's constants (Mechanics.energyPage)
// and says how many blocks each is; this module only draws them. One block is
// a few days of a resting reference body's burn -- a unit for the eye, not the
// simulation's own -- and the scale sits at the top of the page.
import './docs.css';
import { el, syncNavPad } from './mechdoc';

interface Part { kind: string; blocks: number; hollow?: boolean; }
interface Row { label: string; energy: string; sub?: string; parts: Part[]; }
interface Step { id: string; title: string; note: string; rows: Row[]; }
interface Page { blockEnergy: string; blockDays: number; steps: Step[]; sources: { name: string; value: string }[]; }

/** Each kind of energy wears a colour from the world's own ramps: grass and
 *  the gut the grass ramp, dung the soil, glycogen the crystal blue the body
 *  scan's tank wears, fat its gold, the womb the cave fungus teal, fresh meat
 *  the bloom red, the scavengers' share its dark, a parasite the shallows,
 *  and what leaves the food chain the stone floor's grey. */
const KINDS: Record<string, [string, string]> = {
  grass: ['#5f9850', 'grass'],
  gut: ['#3f7a38', 'in the gut'],
  dung: ['#866543', 'dung'],
  glycogen: ['#7d96c8', 'glycogen'],
  fat: ['#d6b16a', 'fat'],
  womb: ['#54c78e', 'womb'],
  meat: ['#E0455F', 'fresh meat'],
  rot: ['#a63a4c', 'scavenger meat'],
  parasite: ['#63becd', 'parasite'],
  lost: ['#484d59', 'heat, rot, egesta'],
};

const style = document.createElement('style');
style.textContent = `
.escale { display: flex; align-items: center; gap: .8rem; margin: 1rem 0 .4rem; padding: .7rem .9rem;
  border: 1px solid #262b36; background: #14161a; max-width: 70ch; }
.escale .one { width: 22px; height: 22px; background: #D0ECFF; flex: none; }
.escale b { color: #D0ECFF; }
.elegend { display: flex; flex-wrap: wrap; gap: .3rem 1rem; color: #8b93a3; font-size: 13px; margin: .6rem 0 0; }
.elegend span { display: inline-flex; align-items: center; gap: .35rem; }
.elegend i { width: 10px; height: 10px; display: inline-block; }
.erows { display: flex; flex-direction: column; gap: .55rem; border-left: 2px solid #262b36;
  padding-left: .8rem; margin-top: .8rem; max-width: 680px; }
.erow .lab { display: flex; justify-content: space-between; align-items: baseline; gap: .8rem; }
.erow .what { min-width: 0; }
.erow .sub { display: block; color: #8b93a3; font-size: 12.5px; }
.erow .amt { color: #d6b16a; font: 12px ui-monospace, monospace; white-space: nowrap; flex: none;
  font-variant-numeric: tabular-nums; }
.eblocks { display: flex; flex-wrap: wrap; gap: 2px; margin-top: .25rem; }
.eblocks span { width: 12px; height: 12px; flex: none; }
.eblocks span.hollow { background: transparent !important; box-shadow: inset 0 0 0 2px var(--c); }
.esrc { color: #8b93a3; font-size: 12.5px; }
.esrc code { color: #cdd3de; }
@media (max-width: 420px) { .eblocks span { width: 10px; height: 10px; } }
`;
document.head.append(style);

function blocksOf(r: Row): number {
  return Math.round(r.parts.reduce((t, p) => t + p.blocks, 0) * 10) / 10;
}

function row(r: Row): HTMLElement {
  const box = el('div', undefined, 'erow');
  const lab = el('div', undefined, 'lab');
  const what = el('span', r.label, 'what');
  if (r.sub) what.append(el('span', r.sub, 'sub'));
  lab.append(what, el('span', `${r.energy} energy · ${blocksOf(r)} ■`, 'amt'));
  const bl = el('div', undefined, 'eblocks');
  bl.setAttribute('role', 'img');
  bl.setAttribute('aria-label', `${blocksOf(r)} blocks`);
  for (const p of r.parts) {
    const c = (KINDS[p.kind] ?? KINDS.lost)[0];
    for (let k = 0; k < p.blocks; k++) {
      const b = el('span');
      b.style.background = c;
      b.style.setProperty('--c', c);
      if (p.hollow) b.className = 'hollow';
      const part = Math.min(1, p.blocks - k); // a part block: less than one, cut from the left
      if (part < 1) b.style.width = `calc(12px * ${part})`;
      bl.append(b);
    }
  }
  box.append(lab, bl);
  return box;
}

void (async () => {
  const root = document.getElementById('root')!;
  let page: Page | null = null;
  try {
    const r = await fetch('/help/energy.json');
    if (r.ok) page = await r.json();
  } catch {
    /* offline: no figures rather than stale ones */
  }
  if (!page) {
    root.append(el('p', 'The figures could not be loaded from the server.', 'note'));
    return;
  }
  const scale = el('div', undefined, 'escale');
  scale.append(el('span', undefined, 'one'));
  const words = el('span');
  words.append(el('b', `1 block ≈ ${page.blockEnergy} energy`),
    document.createTextNode(` ≈ ${page.blockDays} days of a resting body's burn. Amounts round to whole blocks; less than one shows as part of a block. A hollow block is empty room in a store.`));
  scale.append(words);
  root.append(scale);
  const legend = el('div', undefined, 'elegend');
  for (const [c, name] of Object.values(KINDS)) {
    const s = el('span');
    const i = el('i');
    i.style.background = c;
    s.append(i, document.createTextNode(name));
    legend.append(s);
  }
  root.append(legend);
  const navHost = document.getElementById('nav-doc');
  for (const st of page.steps) {
    const h = el('h2', st.title);
    h.id = st.id;
    root.append(h, el('p', st.note, 'note'));
    const rows = el('div', undefined, 'erows');
    for (const r of st.rows) rows.append(row(r));
    root.append(rows);
    if (navHost) {
      const a = el('a', st.title);
      a.href = `#${st.id}`;
      navHost.append(a);
    }
  }
  const src = el('h2', 'Where the figures come from');
  src.id = 'sources';
  root.append(src);
  const p = el('p', undefined, 'esrc');
  page.sources.forEach((s, i) => {
    if (i) p.append(document.createTextNode('; '));
    p.append(el('code', s.name), document.createTextNode(` ${s.value}`));
  });
  root.append(p);
  syncNavPad();
})();
