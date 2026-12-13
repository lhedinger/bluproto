// Magma and crystals, alive: the underdark's two lit grounds drawn moving over
// their still bake. ART-STYLE.md §4.
//
// Built like the moving water (flow.ts): one art-resolution canvas a chunk,
// transparent wherever nothing moves, rebuilt every few ticks from the bake's
// own pixels and drawn over the ground and under the bodies in both renderers.
//
//  - Magma churns: deep in a pool the bake's own surface swirls slowly, every
//    pixel taken from one a turning offset away, so the colours and their mix
//    are the bake's and nothing else. The crust plates hold still, and the
//    swirl dies away toward the bank (the cooling rim the bake drew,
//    Grid.meltAt), which never moves. A repainted heat field was tried first:
//    its mix of shades was not the bake's, and the hand-over showed.
//  - Magma bubbles: one or two a tile, each at its own pace -- a dome swells
//    (pale rim, hot centre), bursts in a flash of the core, and leaves a ring
//    of the dark shade that closes over.
//  - Crystals glint, now and then: a spark on a facet that opens into a small
//    cross and closes, and single facets that flare for a moment. Both add
//    the crystal's own spark colour over the bake, on whole art-pixels, the
//    water glints' idiom.
//  - Still water breathes: a lake's own pixels sway on a slow swell (the
//    churn's way, a pixel at most), and now and then a ripple widens from a
//    point and fades -- flattened to the world's slant, lit on its north
//    side. Only where no river runs, nor beside one: the river's own layer
//    owns those pixels (flow.ts).
//
// `motion=0` stills it, with every other live layer over the ground (flags.ts).

import { ART, hash01 } from './artCore';
import { MOTION_OFF } from './flags';
import { pixels, shaded } from './flow';


/** GroundTextures.RAMP magma and its MAGMA_CORE accent; the basalt shades its crust wears. */
const MAGMA = [0x7a2010, 0xc4421a, 0xec7a2a], CORE = 0xffc860;
const MOLTEN_RAMP = [...MAGMA, CORE];
/** Green over red of each molten colour: how a baked pixel is matched to one. */
const MOLTEN_GR = MOLTEN_RAMP.map(c => ((c >> 8) & 255) / ((c >> 16) & 255));
/**
 * How much of its molten colour a baked pixel kept, or 0 where it is not
 * molten. By hue, not by palette: the bake lays the scanline overlay over
 * every pixel (rows of translucent black, View.renderEffects), so on most
 * rows magma is its ramp colour darkened, and an exact match churned one row
 * and skipped the next -- speckle. Crust and the rim's basalt are too dark in
 * red to pass.
 */
function moltenKept(rgb: number): number {
  const r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
  if (r < 0x50 || g > 0.85 * r || b > 0.42 * r) return 0;
  const gr = g / r;
  let best = 0;
  for (let k = 1; k < MOLTEN_GR.length; k++) if (Math.abs(MOLTEN_GR[k] - gr) < Math.abs(MOLTEN_GR[best] - gr)) best = k;
  return Math.min(1, r / ((MOLTEN_RAMP[best] >> 16) & 255));
}
/** A molten colour darkened as the bake darkened the pixel it replaces. */
function kept(rgb: number, f: number): number {
  return (Math.round(((rgb >> 16) & 255) * f) << 16) | (Math.round(((rgb >> 8) & 255) * f) << 8) | Math.round((rgb & 255) * f);
}
/** GroundTextures.CRYSTAL_SPARK: the glint. */
const SPARK = 0xd0ecff;

/** The feature mask's codes (WorldHost.features). */
export const F_VENT = 1, F_MAGMA = 2, F_CRYSTAL = 3, F_CRYSTAL_BED = 4, F_CRYSTAL_SPARSE = 5,
  F_LAKE = 6, F_LAKE_SHALLOW = 7;

/** GroundTextures.RAMP water and shallows: what a ripple is drawn in. */
const WATER = [0x1a3a60, 0x24568c, 0x3172b0], SHALLOWS = [0x2b6a78, 0x4093a6, 0x63becd];

/** Rebuild at most every this many ticks: the churn is slow, a glint lasts 20. */
const REBUILD_TICKS = 3;
/** Art-px from the bank inside which the bake's own rim is kept still. */
const RIM_KEEP = 4;
/** The churn: how far a pixel's source swings (art-px), the swirl's size
 *  (art-px a turn of the field), and how fast it turns (radians a second). */
const CHURN_REACH = 1.5, CHURN_SCALE = 18, CHURN_TURN = 0.5;
/** A crystal tile's glint comes round every this many seconds, give or take half. */
const GLINT_EVERY = 7;

function vnoise(x: number, y: number, s: number): number {
  const xi = Math.floor(x), yi = Math.floor(y), xf = x - xi, yf = y - yi;
  const u = xf * xf * (3 - 2 * xf), v = yf * yf * (3 - 2 * yf);
  const a = hash01(xi, yi, s), b = hash01(xi + 1, yi, s), c = hash01(xi, yi + 1, s), d = hash01(xi + 1, yi + 1, s);
  return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
}

type ChunkSource = (cx: number, cy: number, z: number, fetch: boolean) => HTMLCanvasElement | null;

let feat: Uint8Array | null = null;
let cols = 0, rows = 0, gridLevel = -1;
let byChunk = new Map<number, number[]>();
let chunkTilesFor = 0;

/** Hands the layer a level's feature mask (one byte a tile, F_*). */
export function setMineralGrid(features: Uint8Array | null, c: number, r: number, level: number): void {
  feat = features;
  cols = c;
  rows = r;
  gridLevel = level;
  chunkTilesFor = 0;
  layers.clear();
}

function index(chunkTiles: number): void {
  if (chunkTilesFor === chunkTiles) return;
  chunkTilesFor = chunkTiles;
  byChunk = new Map();
  const cxN = Math.ceil(cols / chunkTiles);
  for (let i = 0; i < feat!.length; i++) {
    if (feat![i] < F_MAGMA) continue;
    const tx = i % cols, ty = (i / cols) | 0;
    const key = Math.floor(ty / chunkTiles) * cxN + Math.floor(tx / chunkTiles);
    let l = byChunk.get(key);
    if (!l) byChunk.set(key, (l = []));
    l.push(i);
  }
}

type Layer = { cv: HTMLCanvasElement; img: ImageData; built: number; rev: number; swell: Uint8Array | null };
const layers = new Map<number, Layer>();

/** The live magma and crystals over the chunks in view, as art-resolution
 *  canvases a chunk each (the same shape flowLayers hands back). Empty at far
 *  zoom, where an art-pixel is under a device pixel. */
export function mineralLayers(scale: number, view: { x0: number; y0: number; x1: number; y1: number },
    chunkTiles: number, level: number, getChunk: ChunkSource, tick: number):
    Array<{ key: number; cv: HTMLCanvasElement; rev: number; wx: number; wy: number }> {
  const out: Array<{ key: number; cv: HTMLCanvasElement; rev: number; wx: number; wy: number }> = [];
  if (MOTION_OFF || !feat || level !== gridLevel || scale < ART || chunkTiles <= 0) return out;
  index(chunkTiles);
  const cxN = Math.ceil(cols / chunkTiles);
  const cx0 = Math.max(0, Math.floor(view.x0 / chunkTiles)), cx1 = Math.floor(view.x1 / chunkTiles);
  const cy0 = Math.max(0, Math.floor(view.y0 / chunkTiles)), cy1 = Math.floor(view.y1 / chunkTiles);
  for (let cy = cy0; cy <= cy1; cy++) {
    for (let cx = cx0; cx <= cx1; cx++) {
      const key = cy * cxN + cx;
      const tiles = byChunk.get(key);
      const bake = tiles ? getChunk(cx, cy, level, false) : null;
      if (!tiles || !bake) continue;
      let L = layers.get(key);
      if (!L) {
        const cv = document.createElement('canvas');
        cv.width = cv.height = chunkTiles * ART;
        L = { cv, img: cv.getContext('2d')!.createImageData(cv.width, cv.height), built: -1e9, rev: 0, swell: null };
        layers.set(key, L);
      }
      if (tick - L.built >= REBUILD_TICKS || tick < L.built) {
        paint(L, tiles, cx * chunkTiles, cy * chunkTiles, chunkTiles, bake, tick / 33);
        L.built = tick;
        L.rev++;
      }
      out.push({ key, cv: L.cv, rev: L.rev, wx: cx * chunkTiles, wy: cy * chunkTiles });
    }
  }
  return out;
}

const featAt = (tx: number, ty: number) =>
  tx < 0 || ty < 0 || tx >= cols || ty >= rows ? 0 : feat![ty * cols + tx];

/** Art-px from pixel (ai, aj) of magma tile (tx, ty) to the nearest ground
 *  that is not magma, among its eight neighbours; ART when there is none. */
function bankDistance(tx: number, ty: number, ai: number, aj: number): number {
  let d = ART;
  for (let dy = -1; dy <= 1; dy++) {
    for (let dx = -1; dx <= 1; dx++) {
      if ((dx || dy) && featAt(tx + dx, ty + dy) !== F_MAGMA) {
        const ex = dx < 0 ? ai + 0.5 : dx > 0 ? ART - ai - 0.5 : 0;
        const ey = dy < 0 ? aj + 0.5 : dy > 0 ? ART - aj - 0.5 : 0;
        d = Math.min(d, Math.max(ex, ey));
      }
    }
  }
  return d;
}

const ABGR = (rgb: number, a = 255) =>
  ((a << 24) | ((rgb & 255) << 16) | (rgb & 0xff00) | ((rgb >> 16) & 255)) >>> 0;

function paint(L: Layer, tiles: number[], wx0: number, wy0: number, chunkTiles: number,
    bake: HTMLCanvasElement, t: number): void {
  const d = new Uint32Array(L.img.data.buffer);
  d.fill(0);
  const src = pixels(bake), sw = bake.width, W = chunkTiles * ART;
  const baked = (lx: number, ly: number) => {
    const v = src[ly * sw + lx];
    return ((v & 0xff) << 16) | (v & 0xff00) | ((v >> 16) & 0xff);
  };
  for (const i of tiles) {
    const tx = i % cols, ty = (i / cols) | 0, f = feat![i];
    const lx0 = (tx - wx0) * ART, ly0 = (ty - wy0) * ART;
    if (f === F_MAGMA) magmaTile(d, W, baked, tx, ty, lx0, ly0, t);
    else if (f === F_LAKE || f === F_LAKE_SHALLOW) lakeTile(L, d, W, baked, tx, ty, lx0, ly0, t);
    else crystalTile(d, W, baked, tx, ty, lx0, ly0, t);
  }
  L.cv.getContext('2d')!.putImageData(L.img, 0, 0);
}

function magmaTile(d: Uint32Array, W: number, baked: (x: number, y: number) => number,
    tx: number, ty: number, lx0: number, ly0: number, t: number): void {
  // The churn: deep in the pool, the bake's own surface swirled. Each pixel
  // takes the molten pixel a slowly turning offset away -- a smooth field, so
  // whole blobs bend together -- and the offset shrinks to nothing toward the
  // bank, so the rim the bake drew never moves and no hand-over shows.
  for (let aj = 0; aj < ART; aj++) {
    for (let ai = 0; ai < ART; ai++) {
      const lx = lx0 + ai, ly = ly0 + aj;
      const f = moltenKept(baked(lx, ly));
      if (f === 0) continue; // crust and the bank's own rim hold still
      const gx = tx * ART + ai, gy = ty * ART + aj;
      const room = Math.min(CHURN_REACH, (bankDistance(tx, ty, ai, aj) - RIM_KEEP) / 2);
      if (room < 0.5) continue;
      const ang = vnoise(gx / CHURN_SCALE, gy / CHURN_SCALE, 840) * Math.PI * 4 + t * CHURN_TURN;
      const amp = room * (0.6 + 0.4 * Math.sin(t * 0.7 + vnoise(gx / CHURN_SCALE, gy / CHURN_SCALE, 841) * 6.3));
      const sx = lx + Math.round(Math.cos(ang) * amp), sy = ly + Math.round(Math.sin(ang) * amp);
      if (sx < 0 || sy < 0 || sx >= W || sy >= W) continue;
      const src = baked(sx, sy), fs = moltenKept(src);
      if (fs === 0) continue;
      d[ly * W + lx] = ABGR(kept(src, Math.min(1, f / fs))); // the source's colour, at this row's darkness
    }
  }
  // The bubbles: one or two a tile, each on its own clock.
  for (let k = 0; k < 2; k++) {
    const per = 2.2 + hash01(tx, ty, 820 + k) * 1.6, ph = hash01(tx, ty, 822 + k) * per;
    const c = ((t + ph) % per) / per, id = Math.floor((t + ph) / per);
    if (c >= 0.85) continue;
    const bi = 2 + Math.floor(hash01(tx * 3 + id, ty, 824 + k) * 8);
    const bj = 2 + Math.floor(hash01(tx, ty * 3 + id, 826 + k) * 8);
    if (bankDistance(tx, ty, bi, bj) < RIM_KEEP || moltenKept(baked(lx0 + bi, ly0 + bj)) === 0) continue;
    for (let aj = Math.max(0, bj - 3); aj <= Math.min(ART - 1, bj + 3); aj++) {
      for (let ai = Math.max(0, bi - 3); ai <= Math.min(ART - 1, bi + 3); ai++) {
        const lx = lx0 + ai, ly = ly0 + aj;
        const f = moltenKept(baked(lx, ly));
        if (f === 0) continue;
        const r = Math.hypot(ai - bi, aj - bj);
        let col = -1;
        if (c < 0.6) { // a dome swelling: pale rim, hot centre
          const R = c < 0.2 ? 0.5 : c < 0.4 ? 1.2 : 1.9;
          if (r <= R) col = r > R - 0.9 && R > 1 ? MAGMA[2] : CORE;
        } else if (c < 0.68) { // the burst
          if (r <= 2.2) col = CORE;
        } else if (r > 1.8 && r <= 2.8) { // the ring it leaves, closing over
          col = MAGMA[0];
        }
        if (col >= 0) d[ly * W + lx] = ABGR(kept(col, f));
      }
    }
  }
}

/** A facet: the bright pixels of a crystal tile, whatever light the bake gave them. */
const facet = (rgb: number) => ((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255) >= 200;

function crystalTile(d: Uint32Array, W: number, baked: (x: number, y: number) => number,
    tx: number, ty: number, lx0: number, ly0: number, t: number): void {
  const put = (ai: number, aj: number, a: number) => {
    if (ai < 0 || aj < 0 || ai >= ART || aj >= ART || a <= 0) return;
    const p = (ly0 + aj) * W + lx0 + ai, al = Math.min(255, Math.round(a * 255));
    if ((d[p] >>> 24) < al) d[p] = ABGR(SPARK, al);
  };
  // Single facets flaring, rarely: a narrow crest of a slow wave each.
  for (let aj = 0; aj < ART; aj++) {
    for (let ai = 0; ai < ART; ai++) {
      if (!facet(baked(lx0 + ai, ly0 + aj))) continue;
      const gx = tx * ART + ai, gy = ty * ART + aj;
      const w = Math.sin(t * 1.3 + hash01(gx >> 1, gy >> 1, 830) * 60);
      if (w > 0.985) put(ai, aj, (w - 0.985) / 0.015);
    }
  }
  // The glint: now and then, a spark on one facet opens into a cross and closes.
  const per = GLINT_EVERY * (0.5 + hash01(tx, ty, 832)), ph = hash01(tx, ty, 833) * per;
  const s = ((t + ph) % per) / 0.6;
  if (s >= 1) return;
  const id = Math.floor((t + ph) / per);
  let si = -1, sj = -1;
  for (let n = 0; n < 6 && si < 0; n++) { // a facet to sit on, or none this time
    const i = 1 + Math.floor(hash01(tx * 5 + id, ty + n, 834) * 10), j = 1 + Math.floor(hash01(tx + n, ty * 5 + id, 835) * 10);
    if (facet(baked(lx0 + i, ly0 + j))) { si = i; sj = j; }
  }
  if (si < 0) return;
  const a = s < 0.5 ? s * 2 : (1 - s) * 2;
  put(si, sj, a);
  if (s > 0.25 && s < 0.75) {
    for (const [dx, dy, k] of [[1, 0, 0.8], [-1, 0, 0.8], [0, 1, 0.8], [0, -1, 0.8], [2, 0, 0.5], [-2, 0, 0.5], [0, 2, 0.5], [0, -2, 0.5]]) {
      put(si + dx, sj + dy, a * k);
    }
  }
}

/** Whether a baked pixel is water (flow.ts's test: blue well clear of red). */
function wet(rgb: number): boolean {
  const r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
  return b > 1.5 * r && b >= 0.75 * g;
}
/** Shallows (teal) rather than open water: the swell never mixes the two. */
const tealish = (rgb: number) => ((rgb >> 8) & 255) > 0.77 * (rgb & 255);
const isLake = (f: number) => f === F_LAKE || f === F_LAKE_SHALLOW;

/** The swell: how far (art-px) a pixel's source sways, the swell's size and its pace (radians a second). */
const SWELL_REACH = 1, SWELL_SCALE = 20, SWELL_PACE = 0.8;
/** A tile's ripple comes round every 3 to 7 s and lives this long (s); its widest radius (art-px). */
const RIPPLE_LIFE = 1.6, RIPPLE_REACH = 5;

function lakeTile(L: Layer, d: Uint32Array, W: number, baked: (x: number, y: number) => number,
    tx: number, ty: number, lx0: number, ly0: number, t: number): void {
  let inner = true;
  for (let dy = -1; dy <= 1 && inner; dy++) for (let dx = -1; dx <= 1 && inner; dx++) inner = isLake(featAt(tx + dx, ty + dy));
  // Two art-px off the bank: a pixel moves only with water all round it.
  const open = (lx: number, ly: number) => {
    if (inner) return true;
    for (let j = -2; j <= 2; j++) for (let i = -2; i <= 2; i++) {
      const x = lx + i, y = ly + j;
      if (x < 0 || y < 0 || x >= W || y >= W || !wet(baked(x, y))) return false;
    }
    return true;
  };
  // The swell's phase per pixel, a smooth field: worked out once per chunk.
  if (!L.swell) L.swell = new Uint8Array(W * W);
  const ph = L.swell;
  for (let aj = 0; aj < ART; aj++) {
    for (let ai = 0; ai < ART; ai++) {
      const lx = lx0 + ai, ly = ly0 + aj, p = ly * W + lx;
      const c = baked(lx, ly);
      if (!wet(c) || !open(lx, ly)) continue;
      const gx = tx * ART + ai, gy = ty * ART + aj;
      if (ph[p] === 0) ph[p] = 1 + Math.floor(vnoise(gx / SWELL_SCALE, gy / SWELL_SCALE, 910) * 254);
      const ang = ph[p] / 255 * Math.PI * 4 + t * SWELL_PACE;
      // Sideways only: the bake's scanline rows (View.renderEffects) darken every
      // other row, and a sway up or down laid dark rows on light ones -- noise.
      const sx = lx + Math.round(Math.cos(ang) * SWELL_REACH);
      if (sx === lx) continue;
      const src = baked(sx, ly);
      if (src !== c && wet(src) && tealish(src) === tealish(c)) d[p] = ABGR(src);
    }
  }
  // The ripple: now and then, a ring widens from a point and fades.
  const per = 3 + hash01(tx, ty, 900) * 4, phs = hash01(tx, ty, 901) * per;
  const s = ((t + phs) % per) / RIPPLE_LIFE;
  if (s >= 1) return;
  const id = Math.floor((t + phs) / per);
  const ci = 2 + hash01(tx + id, ty, 902) * 8, cj = 2 + hash01(tx, ty + id, 903) * 8;
  const ramp = featAt(tx, ty) === F_LAKE_SHALLOW ? SHALLOWS : WATER;
  const r = 0.5 + s * (RIPPLE_REACH - 0.5);
  for (let aj = Math.floor(cj - r) - 1; aj <= Math.ceil(cj + r) + 1; aj++) {
    for (let ai = Math.floor(ci - r) - 1; ai <= Math.ceil(ci + r) + 1; ai++) {
      const lx = lx0 + ai, ly = ly0 + aj;
      if (lx < 0 || ly < 0 || lx >= W || ly >= W) continue;
      const dd = Math.hypot(ai + 0.5 - ci, (aj + 0.5 - cj) * 1.4); // flattened: the world's slant
      if (Math.abs(dd - r) >= 0.6) continue;
      const gx = tx * ART + ai, gy = ty * ART + aj;
      if (hash01(gx, gy + id, 904) >= 1 - s * s * 0.8) continue; // it breaks up as it fades
      if (!wet(baked(lx, ly)) || !open(lx, ly)) continue;
      const col = dd < 2 || aj + 0.5 < cj ? ramp[2] : ramp[0]; // lit north, sunk south
      d[ly * W + lx] = ABGR(shaded(col, gx, gy));
    }
  }
}
