// The help page (/help). One rule holds the whole thing together: every entry
// is drawn by the SAME code the live viewer draws with, reading the same
// server-baked atlases. The web rendering is the source of truth, because it is
// the rendering anyone actually looks at — a picture produced down a second path
// is a picture of what the art ought to be, and the two drift silently.
//
// This began as a sprite catalog and is growing into the place the world
// explains itself; /sprites still redirects here. Sections that document
// mechanics rather than art belong here too.

import './docs.css'; // the skin all three documentation pages share
import {
  ART_RADIUS, CELL, DECAY_STEPS, MIP, atlasFor, atlasMipFor, corpseFor, corpseMipFor,
  tintedFor,
} from './atlas';
import type { Camera } from './camera';
import {
  ACT_AFFILIATE, ACT_ATTACK, ACT_CARRY, ACT_FLEE, ACT_GRAZE, ACT_HUNT, ACT_MATE, ACT_NEST,
  ACT_RIDE,
} from './protocol';
import type { EntityState } from './protocol';
import {
  DOT_LOD_SCALE, VEG_KINDS, VEG_STAGES, VEG_VARIANTS, VEIL_ALPHA,
  drawActionGlyph, drawCarryLink, drawDoor, drawDot, drawItem, drawNest, drawPlaceholder,
  drawLoader, drawRing, drawSentinel, drawSwitch, ductLidTile, pheroPuff, veilTile, vegetationTileFor,
  ART, drawGlints, glintsFor, setFlowGrid, steamBlocks,
} from './render';
import { flowLayers } from './flow';
import { F_CRYSTAL, F_CRYSTAL_BED, F_CRYSTAL_SPARSE, F_LAKE, F_MAGMA, mineralLayers, setMineralGrid } from './minerals';
import { FLORA_KINDS, FLORA_STAGES, floraInView, floraSprite, setFlora, type FloraRow } from './flora';
import { ART_TOPICS, artTopicOf } from './artTopics';
import { PLANS, SATED, bodyScanCanvas, type BodyState } from './bodyScan';

const root = document.getElementById('root')!;
const artRoot = document.createElement('div');
root.append(artRoot);

// The page shows one art topic, named by the last part of its path
// (/help/art/<id>). Every gallery below is still built, but only the topic's
// own sections are put on the page.
const topicId = location.pathname.replace(/\/+$/, '').split('/').pop() ?? '';
const topic = ART_TOPICS.find(t => t.id === topicId);
{
  const h1 = document.getElementById('title');
  if (h1) h1.textContent = topic ? topic.title : 'No such art topic';
  const crumb = document.getElementById('crumb-here');
  if (crumb) crumb.textContent = topic ? topic.title : topicId;
  if (topic) document.title = `bluproto — ${topic.title.toLowerCase()}`;
}

const GRASS = '#3f7a38'; // flat stand-in for the baked ground the viewer has
const DECK = '#4a5058'; // ditto, for the underground base's steel plate

// The intro is written once, in help.html, and this module does not touch it.
// It used to overwrite #intro with a second copy of the same paragraph, which
// worked for exactly as long as the two said the same thing: the moment the
// page grew a link to /tiles, the HTML had it and the script's copy silently
// painted over it on every load. A page cannot have two sources for one
// sentence and stay true -- the same reason there is only one catalog route.

/** A fixed pseudo-camera: `tiles * scale` px, origin at the canvas corner. */
function fixedCam(scale: number): Camera {
  return {
    scale,
    worldToScreen: (x: number, y: number) => ({ x: x * scale, y: y * scale }),
  } as unknown as Camera;
}

function ent(partial: Partial<EntityState>): EntityState {
  return {
    id: 0, kind: '', x: 0, y: 0, z: 0, dir: 0, size: 0, rgb: 0xffffff,
    flags: 0, attachedTo: -1, aux: 0, pheno: 0, ...partial,
  };
}

function slug(title: string): string {
  return title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
}

function section(title: string, note: string): HTMLDivElement {
  const mine = artTopicOf(title).id === topicId;
  const h = document.createElement('h2');
  h.textContent = title;
  h.id = `art-${slug(title)}`;
  const p = document.createElement('p');
  p.className = 'note';
  p.textContent = note;
  const grid = document.createElement('div');
  grid.className = 'grid';
  if (mine) artRoot.append(h, p, grid);
  return grid;
}

function figure(el: HTMLElement, caption: string, parent: HTMLElement): void {
  const f = document.createElement('figure');
  const c = document.createElement('figcaption');
  c.innerHTML = caption;
  f.append(el, c);
  parent.append(f);
}

/** A captioned live canvas. Kept as its own helper (rather than folded into
 *  `figure`) because these entries carry a label under a boxed canvas, and
 *  because it used to place a java bake beside each one -- the comparison the
 *  three-page catalog existed for. */
function pair(parent: HTMLElement, label: string,
    w: number, h: number, paint: (g: CanvasRenderingContext2D, t: number) => void): void {
  const outer = document.createElement('figure');
  const box = document.createElement('div');
  box.className = 'pair';
  figure(liveCanvas(w, h, paint), '<b>web client</b>', box);
  const cap = document.createElement('figcaption');
  cap.textContent = label;
  outer.append(box, cap);
  parent.append(outer);
}

// Every live figure on the page shares ONE animation loop, and a figure is
// painted only while it is on screen. Each had its own requestAnimationFrame
// and repainted all page long, so a reader at the top paid for every figure
// below the fold, every frame.
type Live = { g: CanvasRenderingContext2D; paint: (g: CanvasRenderingContext2D, t: number) => void };
const live = new Map<Element, Live>();
const visible = new Set<Live>();
const t0 = performance.now();
const seen = new IntersectionObserver(entries => {
  for (const e of entries) {
    const l = live.get(e.target);
    if (!l) continue;
    if (e.isIntersecting) visible.add(l); else visible.delete(l);
  }
}, { rootMargin: '100px' });
function liveLoop(): void {
  const t = (performance.now() - t0) / 1000;
  for (const l of visible) l.paint(l.g, t);
  requestAnimationFrame(liveLoop);
}
requestAnimationFrame(liveLoop);

/** A canvas repainted every frame it is on screen, with the elapsed seconds. */
function liveCanvas(w: number, h: number,
    paint: (g: CanvasRenderingContext2D, t: number) => void): HTMLCanvasElement {
  const cv = document.createElement('canvas');
  cv.width = w;
  cv.height = h;
  const l = { g: cv.getContext('2d')!, paint };
  live.set(cv, l);
  paint(l.g, 0); // a first frame, so a figure is never blank before it scrolls in
  seen.observe(cv);
  return cv;
}

/** The door slide the wire animates: sealed, open with a hold, sealed again. */
function extAt(t: number): number {
  const period = 6, p = (t % period) / period; // 0..1
  if (p < 0.2) return 1;                        // sealed
  if (p < 0.4) return 1 - ((p - 0.2) / 0.2) * 0.85; // opening
  if (p < 0.7) return 0.15;                     // held open
  if (p < 0.9) return 0.15 + ((p - 0.7) / 0.2) * 0.85; // closing
  return 1;
}

// ---- furniture & items --------------------------------------------------

const DOOR_RGB: Record<string, number> = {
  timber: 0x574024, stone: 0x665e4c, grate: 0x7c828f, hedge: 0x2b5422, blast: 0x515862,
};

const furniture = section('Furniture & items',
  'The live viewer\'s own drawing code over a flat ground tone. Doors open and close; '
  + 'switches press and release.');

for (const flavour of ['timber', 'stone', 'grate', 'hedge', 'blast']) {
  const S = 64;
  pair(furniture, `${flavour} door`, 4 * S, 3 * S, (g, t) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, 4 * S, 3 * S);
    drawDoor(g, fixedCam(S), ent({
      kind: `door.${flavour}`, x: 1, y: 1.5, dir: 0, size: 2,
      rgb: DOOR_RGB[flavour], aux: extAt(t),
    }));
  });
}

for (const mode of ['plate', 'button']) {
  const S = 48;
  pair(furniture,
      mode === 'plate' ? 'pressure plate (weight)' : 'button (intent)', 7 * S, 4 * S, (g, t) => {
    const pressed = (t % 6) >= 3; // held three seconds, released three
    // The wired door follows the press with the slide the wire would carry.
    const p = (t % 6) / 3; // 0..1 within the active half-cycle
    const slide = Math.max(0.15, Math.min(1, pressed ? 1 - p % 1 * 3 : 0.15 + (p % 1) * 3));
    g.fillStyle = GRASS;
    g.fillRect(0, 0, 7 * S, 4 * S);
    const door = ent({ kind: 'door.grate', x: 5, y: 1, dir: 0, size: 1,
      rgb: DOOR_RGB.grate, aux: slide });
    drawSwitch(g, fixedCam(S), ent({
      kind: `switch.${mode}`, x: 1, y: 2, aux: pressed ? 1 : 0,
    }), door);
    drawDoor(g, fixedCam(S), door);
  });
}

{
  const S = 56;
  pair(furniture, 'food · crate · hazard', 6 * S, 2 * S, (g) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, 6 * S, 2 * S);
    const r = S * 0.14;
    drawItem(g, 'item.food', 1 * S, 1 * S, r, '#C8402E');
    drawItem(g, 'item.crate', 3 * S, 1 * S, r * 1.6, '#9C6B3C');
    drawItem(g, 'item.hazard', 5 * S, 1 * S, r * 1.3, '#7A2E8A');
  });
}

{
  const S = 56;
  pair(furniture, 'nest (brood site)', 3 * S, 3 * S, (g) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, 3 * S, 3 * S);
    drawNest(g, 1.5 * S, 1.5 * S, S);
  });
}

{
  const S = 56;
  pair(furniture, 'pheromone cloud, evaporating', 4 * S, 4 * S, (g, t) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, 4 * S, 4 * S);
    // The viewer's haze, breathing out as strength decays — the same baked
    // puff sprite render.ts blits for kind "phero".
    const decay = 1 - ((t % 8) / 8);
    const r = Math.max(2, (1.4 + 2.6 * decay) * S * 0.5);
    g.imageSmoothingEnabled = true;
    g.drawImage(pheroPuff(), 2 * S - r, 2 * S - r, r * 2, r * 2);
    g.imageSmoothingEnabled = false;
  });
}

// ---- concealment: the veil over bodies in cover -------------------------

/** Fetch an image into a canvas (null on failure), for catalog inputs. */
function loadCanvas(src: string): Promise<HTMLCanvasElement | null> {
  return new Promise((resolve) => {
    const img = new Image();
    img.onload = () => {
      const cv = document.createElement('canvas');
      cv.width = img.naturalWidth;
      cv.height = img.naturalHeight;
      cv.getContext('2d')!.drawImage(img, 0, 0);
      resolve(cv);
    };
    img.onerror = () => resolve(null);
    img.src = src;
  });
}

// ---- the steward's drone -------------------------------------------------

const droneSec = section("The steward's drone",
  'The one machine body: a hand-drawn stamp in the facility\u2019s colours, safety yellow '
  + 'with hazard-checker plates and one red lamp. Two headings are drawn by hand; the other six '
  + 'are rotations of them, lit after the turn so the light always comes from one side.');

{
  const S = 96;
  pair(droneSec, 'eight headings \u2014 E, SE, S, SW, W, NW, N, NE', 8 * S, S * 1.5, (g) => {
    g.fillStyle = DECK;
    g.fillRect(0, 0, 8 * S, S * 1.5);
    for (let i = 0; i < 8; i++) {
      drawSentinel(g, S * (i + 0.5), S * 0.62, S, i);
    }
  });
}

{
  // The zoom ladder is the entry that earns its place: the stamp is sized by
  // the tile grid, not by the body radius, so this is what the drone actually
  // looks like as the viewer scrolls out — and where it stops being legible.
  const W = 900;
  pair(droneSec, 'tile size 16 to 120 px', W, 150, (g) => {
    g.fillStyle = DECK;
    g.fillRect(0, 0, W, 150);
    let x = 60;
    for (const sc of [16, 24, 32, 48, 64, 80, 96, 120]) {
      drawSentinel(g, x, 60, sc, 0);
      x += 110;
    }
  });
}

{
  // Turning on the spot, at the eight buckets the sticky headingCol snaps to.
  const S = 128;
  pair(droneSec, 'turning on the spot', S * 2, S * 2, (g, t) => {
    g.fillStyle = DECK;
    g.fillRect(0, 0, S * 2, S * 2);
    drawSentinel(g, S, S * 0.85, S, Math.floor(t * 1.5) % 8);
  });
}

// ---- the facility loader --------------------------------------------------

const loaderSec = section('The facility loader',
  'The facility\u2019s walking machine, in the drone\u2019s colours. Its shadow falls one '
  + 'art-pixel below it, the drone\u2019s eight: that gap is the difference between standing and flying.');

{
  const S = 104;
  pair(loaderSec, 'eight headings \u2014 E, SE, S, SW, W, NW, N, NE', 8 * S, S * 1.5, (g) => {
    g.fillStyle = DECK;
    g.fillRect(0, 0, 8 * S, S * 1.5);
    for (let i = 0; i < 8; i++) drawLoader(g, S * (i + 0.5), S * 0.72, S, i);
  });
}

{
  // The comparison that earns its place: the same heading, both machines, one
  // above the other. Nothing in either source says "one of these floats".
  const S = 128;
  pair(loaderSec, 'loader and drone at one scale', 4 * S, S * 2.1, (g, t) => {
    g.fillStyle = DECK;
    g.fillRect(0, 0, 4 * S, S * 2.1);
    const dir = Math.floor(t * 1.2) % 8;
    drawLoader(g, S * 1.1, S * 0.8, S, dir);
    drawSentinel(g, S * 2.9, S * 0.8, S, dir);
    g.fillStyle = '#cfd6e0';
    g.font = '13px ui-monospace, monospace';
    g.textAlign = 'center';
    g.fillText('loader \u2014 stands', S * 1.1, S * 1.75);
    g.fillText('drone \u2014 flies', S * 2.9, S * 1.75);
  });
}

{
  const W = 900;
  pair(loaderSec, 'tile size 16 to 120 px', W, 160, (g) => {
    g.fillStyle = DECK;
    g.fillRect(0, 0, W, 160);
    let x = 60;
    for (const sc of [16, 24, 32, 48, 64, 80, 96, 120]) {
      drawLoader(g, x, 65, sc, 0);
      x += 110;
    }
  });
}

const conceal = section('Concealment',
  'A body in cover is part-hidden by the tile\'s own pixels, stamped again over it: '
  + 'canopy, reeds, the duct lid, sedge.');

// ---- vegetation sprites ---------------------------------------------------

const vegSec = section('Vegetation sprites',
  'One-tile plants over the floor: five growth stages and four variants, transparent so '
  + 'they show on any ground. Stage 1 is what grazing leaves; poor ground stops growth at a '
  + 'lower stage.');

for (const kind of VEG_KINDS) {
  const S = 44, PAD = 6;
  const W = VEG_STAGES * (S + PAD) + PAD, H = VEG_VARIANTS * (S + PAD) + PAD;
  figure(liveCanvas(W, H, (g) => {
    // Checkerboard under the sprites: transparency is the point.
    for (let cy = 0; cy * 8 < H; cy++) {
      for (let cx = 0; cx * 8 < W; cx++) {
        g.fillStyle = (cx + cy) % 2 ? '#2e2a24' : '#3a352c';
        g.fillRect(cx * 8, cy * 8, 8, 8);
      }
    }
    g.imageSmoothingEnabled = false;
    for (let v = 0; v < VEG_VARIANTS; v++) {
      for (let st = 1; st <= VEG_STAGES; st++) {
        g.drawImage(vegetationTileFor(kind, st, v),
          PAD + (st - 1) * (S + PAD), PAD + v * (S + PAD), S, S);
      }
    }
  }), `<b>${kind}</b>: ${VEG_STAGES} stages × ${VEG_VARIANTS} variants`, vegSec);
  // The same sprites over two different grounds, cycling through growth: the
  // transparency promise, demonstrated. For the mushroom the right-hand ground
  // is the REAL fungus bed bake rather than a flat tone — the mat and the caps
  // are one reading (the mat says the tile is a bed, the caps say how much is
  // left on it), and a flat tone cannot show whether the crop survives its own
  // substrate. That is the check the bed was redrawn to pass.
  const D = 176, T = D / 4;
  const bed = kind === 'mushroom' ? await loadCanvas('/help/fungus_bed_ground.png') : null;
  pair(vegSec, bed ? `${kind} on flat tone and on its bed`
      : `${kind} on two grounds`, D * 2 + 12, D, (g, t) => {
    const stage = 1 + Math.floor((t % 7.5) / 1.5);
    // Each plant over the ground it actually stands on: grass and mushroom on
    // soil, the cactus on sand, moss on the grit of rocky grassland. A cactus
    // shown over loam is a picture of a plant somewhere it would die.
    const tones: readonly [number, string][] = kind === 'cactus'
      ? [[0, '#98865c'], [D + 12, '#6e5f42']]
      : kind === 'moss' ? [[0, '#6b6353'], [D + 12, '#584430']]
      : kind === 'lichen' ? [[0, '#7f8a3a'], [D + 12, '#484d59']]
      : kind === 'tussock' ? [[0, '#6b6353'], [D + 12, '#3f7a38']]
      : [[0, '#3f7a38'], [D + 12, '#584430']];
    for (const [gx, tone] of tones) {
      g.imageSmoothingEnabled = false;
      if (bed && gx > 0) {
        g.drawImage(bed, 0, 0, bed.width, bed.height, gx, 0, D, D);
      } else {
        g.fillStyle = tone;
        g.fillRect(gx, 0, D, D);
      }
      for (let ty = 0; ty < 4; ty++) {
        for (let tx = 0; tx < 4; tx++) {
          g.drawImage(vegetationTileFor(kind, stage, (tx * 7 + ty * 5) % VEG_VARIANTS),
            gx + tx * T, ty * T, T, T);
        }
      }
    }
  });
}

// ---- web-only bakes: living body, corpse ---------------------------------

const waters = section('Water glints',
  'Light on water, which a bake cannot hold. Each water twinkles its own way: shallows '
  + 'densest and quickest, mire the rarest.');

const steamSec = section('Steam',
  'Puffs over a vent mouth, drawn live over the bake: air, so they only add toward white. '
  + 'Four puffs a vent, each rising north, spreading and thinning to nothing.');

const mineralSec = section('Magma, crystals and still water',
  'The live layer over the bake. Magma churns (its own pixels swirled, still at the bank) and '
  + 'bubbles; crystals glint now and then, and single facets flare; still water sways sideways '
  + 'and ripples now and then.');

const moving = section('Moving water',
  'One reach of each kind from the running world, drawn by the live flow layer over its '
  + 'own bake. A river rises at a spring and falls over a lip into a plunge pool below.');

const floraSec = section('Large flora',
  'Trees and big shrubs from the running world: each kind where it grew, its two layouts '
  + 'and their mirrors, and its four growth stages. A crown goes translucent while a body is under it.');

const bakes = section('Atlas bakes',
  'What the viewer makes of a live creature\'s server-baked atlas: the tinted living '
  + 'stamp, the corpse and its rot.');

/** The live sprite, once the stream and the atlas endpoint have produced one.
 *  Null until then; every canvas that can do without it simply does. */
let liveAtlas: HTMLCanvasElement | null = null;

const expressions = section('Expressions — what each badge says',
  'The badge over a creature for each notable act. Wandering and resting show none, and '
  + 'badges fade as you zoom out.');

// The expressions gallery: each badge over a body, composed exactly as the live
// loop composes it (glyph at two body-radii above, sized to the body), so the
// icon is seen the way the world shows it.
//
// Rendered HERE, at module load, and deliberately NOT inside the async block
// below. A badge needs no phenotype, no atlas and no world: it is a glyph. Built
// down there it inherited that block's whole waiting list -- a WebSocket
// handshake, a full world snapshot, then an atlas PNG -- and on a real
// connection the section sat empty under its own heading for seconds, which
// reads exactly like a gallery that is missing. It now draws immediately over
// the placeholder body the live viewer itself uses, and quietly upgrades to the
// real sprite the moment `liveAtlas` arrives, because liveCanvas repaints every
// frame anyway.
const EXPR: Array<[number, string, string]> = [
  [ACT_ATTACK, 'attack', 'striking at a target'],
  [ACT_HUNT, 'hunt', 'locked onto prey'],
  [ACT_FLEE, 'flee', 'running from a threat'],
  [ACT_GRAZE, 'graze', 'eating plants'],
  [ACT_MATE, 'mate', 'courting a partner'],
  [ACT_AFFILIATE, 'affiliate', 'bonding with a packmate'],
  [ACT_CARRY, 'carry', 'hauling another creature'],
  [ACT_RIDE, 'ride', 'riding a host'],
  [ACT_NEST, 'nest', 'going to its nest'],
];
for (const [act, name, meaning] of EXPR) {
  const W = 150, H = 195, bx = W / 2, by = 125;
  const rb = (W * 0.75) * (ART_RADIUS / CELL); // the stamped body's on-screen radius
  figure(liveCanvas(W, H, (g, t) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, W, H);
    const dir = Math.floor((t / 1.2) % 8);
    const anim = Math.floor((t * 6) % 8);
    const box = W * 0.75;
    g.imageSmoothingEnabled = false;
    if (liveAtlas) {
      g.drawImage(liveAtlas, anim * CELL, dir * CELL, CELL, CELL,
        bx - box / 2, by - box / 2, box, box);
    } else {
      drawPlaceholder(g, bx, by, rb, (dir / 8) * Math.PI * 2, '#8b9bb4');
    }
    drawActionGlyph(g, bx, by - rb * 2.0, rb * 0.95, act);
  }), `<b>${name}</b> — ${meaning}`, expressions);
}

(async () => {
  // A live phenotype from the stream, so the atlas endpoint has it baked. The
  // atlas is keyed by SHAPE and baked colour-neutral; the creature's rgb rides
  // the same stream entity, and the page re-tints exactly as the live view does.
  let worldHello: { surface?: number; chunkTiles: number; build: string } | null = null;
  const found = await new Promise<{ pheno: number; rgb: number }>((resolve) => {
    const proto = location.protocol === 'https:' ? 'wss' : 'ws';
    const ws = new WebSocket(`${proto}://${location.host}/api/world/stream`);
    ws.onmessage = (ev) => {
      const m = JSON.parse(ev.data);
      if (m.type === 'hello') worldHello = m;
      const n = (m.entities || []).find((e: EntityState) => e.kind.startsWith('npc.') && e.pheno);
      if (m.type === 'full' && n) { resolve({ pheno: n.pheno, rgb: n.rgb }); ws.close(); }
    };
    // Closed either way: left open past the timeout, the page streamed the
    // whole world for as long as it stayed open, to find nothing.
    setTimeout(() => { ws.close(); resolve({ pheno: 0, rgb: 0 }); }, 20000);
  });
  const pheno = found.pheno;
  // No live phenotype (the stream never delivered one inside the timeout) is
  // survivable for most of this page, and it used to end it: everything below
  // sat after an early return, so the headings rendered and their contents
  // silently did not -- the badges gallery in particular, which does not need a
  // real body at all. Only the sections that genuinely stamp an atlas bow out.
  const atlas = pheno
    ? await new Promise<HTMLCanvasElement>((resolve) => {
      const poll = () => { const a = atlasFor(pheno); a ? resolve(a) : setTimeout(poll, 100); };
      poll();
    })
    : null;
  // The re-tinted living body — one bake per (shape, colour), the 2D path's
  // equivalent of the GL ramp shader. The galleries stamp this; the corpse
  // bakes stay on the neutral sheet, exactly as the live view derives them.
  const tinted = atlas ? tintedFor(pheno, found.rgb, atlas) : null;
  const tk = pheno + ':' + found.rgb;
  // Hand it to the galleries that started without one; they repaint every frame,
  // so they pick the real body up on the next tick with no rebuild.
  liveAtlas = tinted;
  if (!atlas) {
    const note = document.createElement('p');
    note.className = 'note';
    note.textContent = 'No creature came from the world stream, so the atlas entries '
      + 'are missing.';
    bakes.append(note);
  }
  const D = 192;
  const stamp = (src: CanvasImageSource) => liveCanvas(D, D, (g, t) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, D, D);
    const dir = Math.floor((t / 1.2) % 8);         // slow spin through the 8 facings
    const anim = Math.floor((t * 6) % 8);          // the idle gait
    g.imageSmoothingEnabled = false;
    g.drawImage(src, anim * CELL, dir * CELL, CELL, CELL, 0, 0, D, D);
  });
  if (atlas && tinted) {
  figure(stamp(atlas), '<b>shape bake</b> (grey)', bakes);
  figure(stamp(tinted), '<b>living stamp</b> (tinted)', bakes);
  figure(stamp(corpseFor(pheno, atlas)), '<b>corpse</b>', bakes);
  // The rot, stage by stage. A corpse lasts as long as the animal took to grow
  // up -- most of a minute for a big one -- so decay is a thing you watch, not a
  // single image, and the catalog of record should show all of it.
  for (let i = 0; i < DECAY_STEPS; i++) {
    const t = (i + 0.5) / DECAY_STEPS;
    figure(stamp(corpseFor(pheno, atlas, t)),
      `<b>rot ${i + 1}/${DECAY_STEPS}</b> (${Math.round(t * 100)}%)`, bakes);
  }
  // The far-zoom mips: what the world view actually stamps when the whole map
  // is in view — quarter-size cells, smoothed once at bake time.
  const M = CELL / MIP;
  const mipStamp = (src: HTMLCanvasElement) => liveCanvas(D, D, (g, t) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, D, D);
    const dir = Math.floor((t / 1.2) % 8);
    const anim = Math.floor((t * 6) % 8);
    g.imageSmoothingEnabled = false;
    g.drawImage(src, anim * M, dir * M, M, M, 0, 0, D, D);
  });
  figure(mipStamp(atlasMipFor(tk, tinted)), '<b>far-zoom mip</b>', bakes);
  figure(mipStamp(corpseMipFor(pheno, atlas)), '<b>corpse mip</b>', bakes);
  } // end of the entries that need a live atlas


  // Water glints: the live layer over the server's bake of each water, five
  // tiles across, the tick run from the clock here because the page has no
  // world to follow.
  for (const [name, kind] of [['water', 1], ['shallows', 2], ['pool', 3], ['mire', 4]] as const) {
    const ground = await loadCanvas(`/help/${name}_ground.png`);
    if (!ground) continue;
    const grid = new Uint8Array(7 * 7);
    for (let ty = 1; ty <= 5; ty++) for (let tx = 1; tx <= 5; tx++) grid[ty * 7 + tx] = kind;
    const glints = glintsFor(grid, 7, 7);
    const DC = 280, px = DC / (5 * ART);
    pair(waters, `glints on ${name}`, DC, DC, (g, t) => {
      g.imageSmoothingEnabled = false;
      g.drawImage(ground, 0, 0, DC, DC);
      drawGlints(g, glints, Math.floor(t * 33), -ART * px, -ART * px, px, ART, ART, 6 * ART, 6 * ART);
    });
  }

  // Steam: the live puffs over the server's bake of a vent in cave stone,
  // at two zooms -- a puff is 2x2 art-pixels and must not shrink to specks.
  {
    const ground = await loadCanvas('/help/vent_ground.png');
    if (ground) {
      for (const DC of [280, 140]) {
        const px = DC / (5 * ART);
        pair(steamSec, `steam at ${Math.round(px * ART)} px a tile`, DC, DC, (g, t) => {
          g.imageSmoothingEnabled = false;
          g.drawImage(ground, 0, 0, DC, DC);
          g.fillStyle = '#ffffff';
          steamBlocks(2 * ART + 6, 2 * ART + 4, t, 1, (bx, by, a) => {
            g.globalAlpha = a;
            g.fillRect(Math.round(bx * px), Math.round(by * px), Math.ceil(px * 2), Math.ceil(px * 2));
          });
          g.globalAlpha = 1;
        });
      }
    }
  }

  // Magma and crystals: the live layer over a baked 5x5 of each, the bake
  // brought down to its art resolution (what the world's chunks are), and the
  // layer handed a one-chunk world of its own each frame.
  for (const [name, grid] of [
    ['magma', (x: number, y: number) => (x >= 1 && x <= 3 && y >= 1 && y <= 3) || (x === 4 && y === 2) ? F_MAGMA : 0],
    ['crystal', (x: number, y: number) => {
      const d = Math.max(Math.abs(x - 2), Math.abs(y - 2));
      return d === 0 ? F_CRYSTAL : d === 1 ? F_CRYSTAL_BED : F_CRYSTAL_SPARSE;
    }],
    ['water', () => F_LAKE],
  ] as const) {
    const ground = await loadCanvas(`/help/${name}_ground.png`);
    if (!ground) continue;
    const art = document.createElement('canvas');
    art.width = art.height = 5 * ART;
    const ag = art.getContext('2d')!;
    ag.imageSmoothingEnabled = false;
    ag.drawImage(ground, 0, 0, 5 * ART, 5 * ART);
    const mask = new Uint8Array(25);
    for (let y = 0; y < 5; y++) for (let x = 0; x < 5; x++) mask[y * 5 + x] = grid(x, y);
    const DC = 280;
    pair(mineralSec, `${name}, live`, DC, DC, (g, t) => {
      g.imageSmoothingEnabled = false;
      g.drawImage(art, 0, 0, DC, DC);
      setMineralGrid(mask, 5, 5, 0);
      for (const m of mineralLayers(ART, { x0: 0, y0: 0, x1: 5, y1: 5 }, 5, 0, () => art, Math.floor(t * 33))) {
        g.drawImage(m.cv, 0, 0, DC, DC);
      }
    });
  }

  // Moving water: a reach of each tier from the live world, the flow layer over
  // that world's chunks -- and its falls, whose lip is a storey above the
  // plunge pool: a gorge's, and a spring's off a table. The layer holds one level's grid at a time,
  // so every figure hands it its own before it draws.
  const hw = worldHello as { surface?: number; chunkTiles: number; build: string } | null;
  if (hw) {
    const CT = hw.chunkTiles, sz = hw.surface ?? 0;
    const dec = (s: string) => Uint8Array.from(atob(s), c => c.charCodeAt(0));
    const grids = new Map<number, { flow: Uint8Array; water: Uint8Array; cols: number; rows: number } | null>();
    const gridOf = async (z: number) => {
      if (!grids.has(z)) {
        const fj = await fetch(`/api/world/flow/${z}`).then(r => (r.ok ? r.json() : null)).catch(() => null);
        const wj = await fetch(`/api/world/water/${z}`).then(r => (r.ok ? r.json() : null)).catch(() => null);
        grids.set(z, fj && wj ? { flow: dec(fj.data), water: dec(wj.data), cols: fj.cols, rows: fj.rows } : null);
      }
      return grids.get(z)!;
    };
    const chunks = new Map<string, HTMLCanvasElement>();
    const N = 7, DC = 280, px = DC / (N * ART); // a 7-tile window
    const reach = async (z: number, name: string, want: (f: number) => boolean) => {
      const G = await gridOf(z);
      if (!G) return;
      const { flow, water, cols, rows } = G;
      // The tile with the most moving water around it: a reach, not a trickle.
      let best = -1, i = -1;
      for (let k = 0; k < flow.length; k++) {
        if (!flow[k] || !want(flow[k])) continue;
        let n = 0;
        for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++) n += flow[k + dy * cols + dx] ? 1 : 0;
        if (n > best) { best = n; i = k; }
      }
      if (i < 0) return;
      const x0 = Math.max(0, (i % cols) - 3), y0 = Math.max(0, ((i / cols) | 0) - 3);
      // every chunk the window, and the drift's upstream reach, can touch
      const mine: Array<[number, number, HTMLCanvasElement]> = [];
      for (let cy = Math.floor((y0 - 1) / CT); cy <= Math.floor((y0 + N) / CT); cy++) {
        for (let cx = Math.floor((x0 - 1) / CT); cx <= Math.floor((x0 + N) / CT); cx++) {
          if (cx < 0 || cy < 0) continue;
          const key = `${z}/${cx}_${cy}`;
          if (!chunks.has(key)) {
            const cv = await loadCanvas(`/api/world/layers/${z}/${cx}_${cy}.png?v=${hw.build}`);
            if (cv) chunks.set(key, cv);
          }
          const cv = chunks.get(key);
          if (cv) mine.push([cx, cy, cv]);
        }
      }
      const getChunk = (cx: number, cy: number) => chunks.get(`${z}/${cx}_${cy}`) ?? null;
      pair(moving, name, DC, DC, (g, t) => {
        g.imageSmoothingEnabled = false;
        const tick = Math.floor(t * 33) + 1000;
        const at = (wx: number, wy: number) => [(wx - x0) * ART * px, (wy - y0) * ART * px] as const;
        for (const [cx, cy, cv] of mine) {
          const [dx, dy] = at(cx * CT, cy * CT);
          g.drawImage(cv, dx, dy, cv.width * px, cv.height * px);
        }
        setFlowGrid(flow, water, cols, rows, z);
        for (const f of flowLayers(ART, { x0, y0, x1: x0 + N, y1: y0 + N }, CT, z, getChunk, tick)) {
          const [dx, dy] = at(f.wx, f.wy);
          g.drawImage(f.cv, dx, dy, f.cv.width * px, f.cv.height * px);
        }
      });
    };
    await reach(sz, 'slow river', f => (f & 3) === 1 && !(f & 192));
    await reach(sz, 'brook', f => (f & 3) === 2 && !(f & 192));
    await reach(sz, 'spring', f => (f & 192) === 192);
    await reach(sz, 'rapids', f => (f & 3) === 3 && !(f & 32) && !(f & 192));
    await reach(sz, 'cascade step', f => (f & 32) !== 0 && !(f & 192));
    await reach(sz, 'waterfall lip', f => (f & 192) === 64);
    await reach(sz - 1, 'plunge pool, one level down', f => (f & 192) === 128 && (f & 32) !== 0);
    await reach(sz + 1, 'spring on a table', f => (f & 192) === 192);
    await reach(sz + 1, 'table river at the edge', f => (f & 192) === 64 && ((f >> 2) & 7) === 2);
    await reach(sz, 'table river down the cliff', f => (f & 192) === 128 && (f & 32) !== 0 && (f & 3) === 1 && ((f >> 2) & 7) === 2);

    // Large flora: each kind where it grew, the live layer over the live bake.
    const fj = await fetch(`/api/world/flora/${sz}`).then(r => (r.ok ? r.json() : null)).catch(() => null) as { plants: FloraRow[] } | null;
    if (fj) {
      setFlora(sz, fj.plants);
      for (let k = 0; k < FLORA_KINDS.length; k++) {
        const one = fj.plants.find(r => r[0] === k);
        if (!one) continue;
        const x0 = Math.floor(one[1] / ART) - 3, y0 = Math.floor(one[2] / ART) - 4;
        const mine: Array<[number, number, HTMLCanvasElement]> = [];
        for (let cy = Math.floor(y0 / CT); cy <= Math.floor((y0 + N) / CT); cy++) {
          for (let cx = Math.floor(x0 / CT); cx <= Math.floor((x0 + N) / CT); cx++) {
            if (cx < 0 || cy < 0) continue;
            const key = `${sz}/${cx}_${cy}`;
            if (!chunks.has(key)) {
              const cv = await loadCanvas(`/api/world/layers/${sz}/${cx}_${cy}.png?v=${hw.build}`);
              if (cv) chunks.set(key, cv);
            }
            const cv = chunks.get(key);
            if (cv) mine.push([cx, cy, cv]);
          }
        }
        const cam = { scale: ART * px, screenX: (wx: number) => (wx - x0) * ART * px, screenY: (wy: number) => (wy - y0) * ART * px };
        pair(floraSec, FLORA_KINDS[k] + ', where it grew', DC, DC, (g) => {
          g.imageSmoothingEnabled = false;
          for (const [cx, cy, cv] of mine) g.drawImage(cv, (cx * CT - x0) * ART * px, (cy * CT - y0) * ART * px, cv.width * px, cv.height * px);
          for (const d of floraInView(sz, cam, DC, DC, [], VEIL_ALPHA)) { g.globalAlpha = d.alpha; g.drawImage(d.sprite.cv, d.x, d.y, d.w, d.h); }
          g.globalAlpha = 1;
        });
        // its four faces on the same ground, and the veil a body under it brings
        const fx = (one[1] / ART - x0) * ART * px, fy = (one[2] / ART - y0) * ART * px;
        pair(floraSec, FLORA_KINDS[k] + ': layouts, mirrored, then veiled', DC * 2, DC / 2, (g) => {
          g.imageSmoothingEnabled = false;
          g.fillStyle = '#14161f'; g.fillRect(0, 0, DC * 2, DC / 2);
          const faces: Array<[number, boolean, number]> = [[0, false, 1], [0, true, 1], [1, false, 1], [1, true, 1], [0, false, VEIL_ALPHA]];
          faces.forEach(([layout, mir, a], i) => {
            const sp = floraSprite(FLORA_KINDS[k], layout, mir);
            const ox = i * (DC * 2 / faces.length), cell = DC * 2 / faces.length;
            for (const [cx, cy, cv] of mine) {
              g.save(); g.beginPath(); g.rect(ox, 0, cell, DC / 2); g.clip();
              g.drawImage(cv, ox + (cx * CT - x0) * ART * px - fx + cell / 2, (cy * CT - y0) * ART * px - fy + DC / 2 - 10, cv.width * px, cv.height * px);
              g.restore();
            }
            const s2 = px * 0.9;
            g.globalAlpha = a;
            g.drawImage(sp.cv, ox + cell / 2 - sp.fx * s2, DC / 2 - 10 - sp.fy * s2, sp.cv.width * s2, sp.cv.height * s2);
            g.globalAlpha = 1;
          });
        });
        // growing up, on the same ground: seedling, sapling, young, mature
        pair(floraSec, FLORA_KINDS[k] + ': seedling, sapling, young, mature', DC * 2, DC / 2, (g) => {
          g.imageSmoothingEnabled = false;
          const cell = DC * 2 / FLORA_STAGES;
          for (let st = 0; st < FLORA_STAGES; st++) {
            const sp = floraSprite(FLORA_KINDS[k], 0, false, st), ox = st * cell;
            g.save(); g.beginPath(); g.rect(ox, 0, cell, DC / 2); g.clip();
            for (const [cx, cy, cv] of mine) g.drawImage(cv, ox + (cx * CT - x0) * ART * px - fx + cell / 2, (cy * CT - y0) * ART * px - fy + DC / 2 - 10, cv.width * px, cv.height * px);
            g.restore();
            const s2 = px * 0.9;
            g.drawImage(sp.cv, ox + cell / 2 - sp.fx * s2, DC / 2 - 10 - sp.fy * s2, sp.cv.width * s2, sp.cv.height * s2);
          }
        });
      }
    }
  }

  // Concealment pairs: the client's veil code over the SAME staged ground the
  // Java scene was baked from. The Java pass veils the 3x3 tiles around the
  // occupant (tile 3,3 of the staged 7x7 world; the crop starts at tile 1,1),
  // so the demo veils exactly those — the live view veils every foliage tile,
  // which is equivalent because re-stamped pixels are invisible over the
  // identical ground.
  for (const [name, kind] of [['canopy', 1], ['reeds', 3], ['duct', 2], ['sedge', 6]] as const) {
    if (!atlas) break; // the whole point is a body under the veil
    const ground = await loadCanvas(`/help/${name}_ground.png`);
    if (!ground) continue;
    const ts = ground.width / 5;
    const veil = document.createElement('canvas');
    veil.width = veil.height = 5 * 12;
    const vg = veil.getContext('2d')!;
    for (let ty = 2; ty <= 4; ty++) {
      for (let tx = 2; tx <= 4; tx++) {
        if (kind === 2) {
          vg.imageSmoothingEnabled = false;
          vg.drawImage(ductLidTile(true), (tx - 1) * 12, (ty - 1) * 12);
        } else {
          veilTile(vg, kind, tx, ty, (tx - 1) * 12, (ty - 1) * 12,
            ground, (tx - 1) * ts, (ty - 1) * ts, ts);
        }
      }
    }
    // The stamped body matches the Java scene's occupant scale: a size-12
    // reference body is 12/32 tiles in radius; the live formula maps body
    // radius to an atlas-cell box (cells carry padding around the art).
    const DC = 280, scale = DC / 5;
    const box = (12 / 32) * scale * 2 * (CELL / (2 * ART_RADIUS));
    pair(conceal, `a body veiled in ${name}`, DC, DC, (g, t) => {
      g.imageSmoothingEnabled = false;
      g.drawImage(ground, 0, 0, DC, DC);
      const dir = Math.floor((t / 1.2) % 8);
      const anim = Math.floor((t * 6) % 8);
      g.drawImage(tinted!, anim * CELL, dir * CELL, CELL, CELL,
        (DC - box) / 2, (DC - box) / 2, box, box);
      g.globalAlpha = VEIL_ALPHA;
      g.drawImage(veil, 0, 0, DC, DC);
      g.globalAlpha = 1;
    });
  }
})();

// ---- the viewer's overlay language --------------------------------------

{
  const overlay = section('Viewer overlay language',
    'The rings and markers the viewer puts over creatures. They are not world art, so '
    + 'smooth strokes are allowed.');
  const S = 56;
  const RINGS = ['grabbed', 'carrying', 'follow', 'selected'] as const;
  figure(liveCanvas(RINGS.length * S * 1.5, S * 1.5, (g, t) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, RINGS.length * S * 1.5, S * 1.5);
    RINGS.forEach((kind, i) => {
      const x = i * S * 1.5 + S * 0.75, y = S * 0.75;
      g.fillStyle = '#b98a5a';
      g.beginPath(); g.arc(x, y, S * 0.18, 0, 7); g.fill();
      drawRing(g, kind, x, y, S * 0.18, t * 1000);
    });
  }), 'status rings: ' + RINGS.join(' · '), overlay);
  figure(liveCanvas(4 * S, S * 1.5, (g, t) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, 4 * S, S * 1.5);
    const y = S * 0.75;
    drawCarryLink(g, S, y, 3 * S, y, S);
    drawPlaceholder(g, S, y, S * 0.2, t, '#5a8ab9');
    drawPlaceholder(g, 3 * S, y, S * 0.2, -t, '#b95a8a');
  }), 'placeholders and a carry tether', overlay);
  figure(liveCanvas(6 * S, S * 1.5, (g) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, 6 * S, S * 1.5);
    // Actual map-view size on the left, the same dots at 6x beside them.
    const y = S * 0.75, d = 6;
    drawDot(g, S * 0.5, y, d, '#5a8ab9', false);
    drawDot(g, S * 0.85, y, d, '#b95a8a', false);
    drawDot(g, S * 1.2, y, d, '', true);
    drawDot(g, S * 2.6, y, d * 6, '#5a8ab9', false);
    drawDot(g, S * 3.9, y, d * 6, '#b95a8a', false);
    drawDot(g, S * 5.2, y, d * 6, '', true);
  }), `map-view dots, below ${DOT_LOD_SCALE} px/tile: `
    + 'live · live · corpse, actual size then 6×', overlay);
}

// ---- what the server bakes, and where to see it --------------------------

// ---- the bodies, drawn the way the world draws them --------------------------
// Every plan the organism renderer can express, and the named samples. The
// server hands over shape KEYS; the atlas comes down the same endpoint the live
// view uses and is stamped by the same code, so what is on this page is what a
// viewer sees rather than a second rendering that merely resembles it. These
// used to be baked GIFs, which is a picture of what the art ought to be.
interface RefBody { group: string; label: string; pheno: number; worn: boolean; rgb: number; }

// The body scan the inspector's body tab and the entity card draw: each plan
// sated, then one grazer through a day. Drawn by the live painter, so what is
// shown here is what a viewer is shown there.
const scans = section('Body scan',
  'A creature\'s cross-section as the inspector shows it. Gut, fat, glycogen, water and '
  + 'womb are each a gauge, on the plan of the creature\'s trophic role.');
for (const [role, plan] of Object.entries(PLANS)) {
  figure(bodyScanCanvas(plan, SATED, 96, 48, 3, true), `${role}, sated`, scans);
}
const day: [string, BodyState][] = [
  ['half', { hunger: 0.5, thirst: 0.45, fat: 0.6, glycogen: 0.5, health: 1 }],
  ['starving', { hunger: 0.95, thirst: 0.6, fat: 0.02, glycogen: 0.12, health: 0.85 }],
  ['hurt', { hunger: 0.25, thirst: 0.2, fat: 0.8, glycogen: 0.6, health: 0.3 }],
  ['carrying, a third of the way', { hunger: 0.3, thirst: 0.2, fat: 0.5, glycogen: 0.7, health: 1, pregnant: true, womb: 0.33 }],
  ['carrying, near term', { hunger: 0.3, thirst: 0.2, fat: 0.5, glycogen: 0.7, health: 1, pregnant: true, womb: 0.9 }],
];
for (const [name, st] of day) {
  figure(bodyScanCanvas(PLANS.herbivore, st, 96, 48, 3, true), `a grazer, ${name}`, scans);
}
figure(bodyScanCanvas(PLANS.predator, SATED, 48, 24, 3, false), 'card thumbnail, 48×24', scans);

const plans = section('Body plans',
  'Every body plan the renderer can draw, on one genome without trophic marks. No '
  + 'creature wears the plans marked unworn.');
// Eight bodies a clade, not counting colour, each an OUTLINE difference: a
// longer or broader body, horns, hooks, a waist, a forked tail. Marks and leg
// counts existed before this and did not read at the size a creature is
// watched; a clade was one shape in a dozen colours. One section per clade so
// a row is read against its own plan, and one colour per row so nothing but
// the body differs.
const variantSections: Record<string, HTMLElement> = {};
for (const [clade, blurb] of [
  ['herbivore', 'The grazer\'s pear: a broad rear, a narrower front — longer, rounder, broader, waisted, horned, tailed, frilled.'],
  ['predator', 'An oval behind two claws: longer, broader, slimmer, fanged, snouted.'],
  ['scavenger', 'The segmented body, with more or fewer segments.'],
  ['parasite', 'A round head and a tapering tail: ringed, spiked, hooked, oval, flat, twin-tailed.'],
]) {
  variantSections[clade] = section(`${clade[0].toUpperCase()}${clade.slice(1)} bodies`,
    `${blurb} A marker gene picks which one a lineage wears.`);
}
const samples = section('Creatures',
  'Fixed sample genomes with their trophic marks: claws on a hunter, feelers on a '
  + 'scavenger, the comma shape on a parasite. They do not change as the world evolves.');

/** One body, spun through its facings with the idle gait — the live view's own
 *  stamp, waiting on the same atlas fetch the world waits on. */
function refBody(b: RefBody, into: HTMLElement): void {
  const W = 150, H = 150, box = W * 0.72;
  figure(liveCanvas(W, H, (g, t) => {
    g.fillStyle = GRASS;
    g.fillRect(0, 0, W, H);
    const dir = Math.floor((t / 1.2) % 8);
    const anim = Math.floor((t * 6) % 8);
    g.imageSmoothingEnabled = false;
    const sheet = atlasFor(b.pheno);
    const tint = sheet ? tintedFor(b.pheno, b.rgb, sheet) : null;
    if (tint) {
      g.drawImage(tint, anim * CELL, dir * CELL, CELL, CELL,
        (W - box) / 2, (H - box) / 2, box, box);
    } else {
      // The same placeholder the live viewer shows while an atlas is in flight.
      drawPlaceholder(g, W / 2, H / 2, (W * 0.72) * (ART_RADIUS / CELL),
        (dir / 8) * Math.PI * 2, '#8b9bb4');
    }
  }), b.worn ? `<b>${b.label}</b>` : `${b.label} <i>(unworn)</i>`, into);
}

void (async () => {
  let bodies: RefBody[] = [];
  try {
    const r = await fetch('/help/bodies.json');
    if (r.ok) bodies = await r.json();
  } catch {
    /* offline: the sections below simply stay empty rather than lying */
  }
  for (const b of bodies) {
    const into = b.group === 'plan' ? plans
      : b.group.startsWith('variant:') ? variantSections[b.group.slice('variant:'.length)]
      : samples;
    refBody(b, into ?? samples);
  }
})();

const rest = section('Server-baked art',
  'The server bakes ground chunks and creature atlases, and the entries above draw them.');
{
  const p = document.createElement('p');
  p.className = 'note';
  p.innerHTML = 'Ground swatches are at <code>/help/ground_*.png</code>, creature atlases '
    + 'at <code>/api/world/atlas/&lt;pheno&gt;.png</code>.';
  rest.append(p);
}
