// Tall grass and reeds, alive: their own pixels moved over the still bake.
// ART-STYLE.md §4.
//
// Built like the magma (minerals.ts): one art-resolution canvas a chunk,
// transparent wherever nothing moves, rebuilt every few ticks and drawn over
// the ground and under the bodies in both renderers. It never paints a colour
// the bake did not: each baked pixel is read back as one of its tile's ramp
// colours and how far the bake's scanlines darkened it, and only those move.
//
//  - Sway: a slow wave of wind runs across the ground. Where it passes, the
//    tall grass's lit tips lean one pixel with it, the blade under them
//    showing where a tip stood; a reed's top three pixels lean, its head
//    with them, over its still base.
//  - Parting: blades and stalks bend away from a body walking through, a
//    ring pushed out up to two pixels and falling back as it passes. Reeds
//    bend sideways only: a stalk is upright and its base stays in the mud.
//
// `tilefx=0` stills it, with every other live layer over the ground (flags.ts).

import { ART } from './artCore';
import { MOTION_OFF } from './flags';
import { pixels } from './flow';

/** GroundTextures.RAMP colours a moving tile can be made of. Grass: sward,
 *  blade, lit tip. Reeds: the reed ramp, the cattail heads (mud [1] and [2]),
 *  the mud floor and the shallows floor. */
const PALETTE = [
  0x2a4d24, 0x3f7a38, 0x5f9850, // 0-2 grass
  0x14301f, 0x2c5a36, 0x4f8752, // 3-5 reeds
  0x574024, 0x775a38, // 6-7 cattail head
  0x38291a, // 8 mud floor
  0x2b6a78, 0x4093a6, 0x63becd, // 9-11 shallows floor
];
const G_BLADE = 1, G_TIP = 2, R_BASE = 3;
const GRASS_SET = [0, 1, 2], REED_SET = [3, 4, 5, 6, 7, 8, 9, 10, 11];
/** A reed colour that is part of a stalk: stem, tip, head. */
const stalk = (k: number) => k >= 4 && k <= 7;
/** The cover mask's codes (WorldHost cover). */
const REEDS = 3, TALL_GRASS = 4;
/** The bake's scanlines darken a row by at most a quarter (scanline_500.png,
 *  alpha 0x41), so a pixel is its ramp colour times this much or more. */
const DARKEST = 0.72;

/** Rebuild at most every this many ticks. */
const REBUILD_TICKS = 2;
/** The wind: art-px a wave front spans across x and down y, and seconds a wave takes to pass. */
const WAVE_X = 40, WAVE_Y = 90, WAVE_SEC = 3;
/** Parting: reach around a body and the furthest a blade is pushed, both art-px. */
const PART_REACH = 9, PART_PUSH = 2.5;
/** How many pixels at the top of a reed lean with the wind. */
const REED_LEAN = 3;

type ChunkSource = (cx: number, cy: number, z: number, fetch: boolean) => HTMLCanvasElement | null;

/** One chunk read off its bake: the palette index (-1 where the pixel is not
 *  a moving tile's) and how far the bake darkened it. */
type Read = { cls: Int8Array; fac: Float32Array; reed: Uint8Array };
const reads = new WeakMap<HTMLCanvasElement, Read>();

type Layer = { cv: HTMLCanvasElement; img: ImageData; built: number; rev: number };
const layers = new Map<string, Layer>();

let coverFor: Uint8Array | null = null, chunkTilesFor = 0;
let byChunk = new Map<number, number[]>();

function index(cover: Uint8Array, cols: number, chunkTiles: number): void {
  if (coverFor === cover && chunkTilesFor === chunkTiles) return;
  coverFor = cover;
  chunkTilesFor = chunkTiles;
  byChunk = new Map();
  layers.clear();
  const cxN = Math.ceil(cols / chunkTiles);
  for (let i = 0; i < cover.length; i++) {
    if (cover[i] !== TALL_GRASS && cover[i] !== REEDS) continue;
    const tx = i % cols, ty = (i / cols) | 0;
    const key = Math.floor(ty / chunkTiles) * cxN + Math.floor(tx / chunkTiles);
    let l = byChunk.get(key);
    if (!l) byChunk.set(key, (l = []));
    l.push(i);
  }
}

/** The palette colour of `set` a baked pixel is, darkened no further than
 *  the scanlines can, as [index, factor]; index -1 where none fits. */
function match(rgb: number, set: number[]): [number, number] {
  const r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
  let best = -1, bestF = 1, bestE = 18;
  for (const k of set) {
    const c = PALETTE[k], cr = (c >> 16) & 255, cg = (c >> 8) & 255, cb = c & 255;
    const f = Math.max(DARKEST, Math.min(1, (r + g + b) / (cr + cg + cb)));
    const e = Math.abs(r - cr * f) + Math.abs(g - cg * f) + Math.abs(b - cb * f);
    if (e < bestE) {
      bestE = e;
      best = k;
      bestF = f;
    }
  }
  return [best, bestF];
}

function read(bake: HTMLCanvasElement, tiles: number[], cover: Uint8Array, cols: number,
    wx0: number, wy0: number, W: number): Read {
  let R = reads.get(bake);
  if (R) return R;
  const src = pixels(bake), sw = bake.width;
  R = { cls: new Int8Array(W * W).fill(-1), fac: new Float32Array(W * W), reed: new Uint8Array(W * W) };
  for (const i of tiles) {
    const reed = cover[i] === REEDS, set = reed ? REED_SET : GRASS_SET;
    const lx0 = (i % cols - wx0) * ART, ly0 = (((i / cols) | 0) - wy0) * ART;
    for (let aj = 0; aj < ART; aj++) {
      for (let ai = 0; ai < ART; ai++) {
        const x = lx0 + ai, y = ly0 + aj, v = src[y * sw + x];
        const [k, f] = match(((v & 0xff) << 16) | (v & 0xff00) | ((v >> 16) & 0xff), set);
        if (k < 0) continue;
        R.cls[y * W + x] = k;
        R.fac[y * W + x] = f;
        R.reed[y * W + x] = reed ? 1 : 0;
      }
    }
  }
  reads.set(bake, R);
  return R;
}

const ABGR = (rgb: number, f: number) => {
  const r = Math.round(((rgb >> 16) & 255) * f), g = Math.round(((rgb >> 8) & 255) * f);
  const b = Math.round((rgb & 255) * f);
  return ((255 << 24) | (b << 16) | (g << 8) | r) >>> 0;
};

/** The moving tall grass and reeds over the chunks in view, as art-resolution
 *  canvases a chunk each (the shape mineralLayers hands back). `bodies` are
 *  the living bodies on the level in world art-px. Empty at far zoom. */
export function swayLayers(scale: number, view: { x0: number; y0: number; x1: number; y1: number },
    chunkTiles: number, level: number, getChunk: ChunkSource, tick: number,
    cover: Uint8Array | null, cols: number, bodies: Array<[number, number]>):
    Array<{ key: number; cv: HTMLCanvasElement; rev: number; wx: number; wy: number }> {
  const out: Array<{ key: number; cv: HTMLCanvasElement; rev: number; wx: number; wy: number }> = [];
  if (MOTION_OFF || !cover || scale < ART || chunkTiles <= 0) return out;
  index(cover, cols, chunkTiles);
  const cxN = Math.ceil(cols / chunkTiles);
  const cx0 = Math.max(0, Math.floor(view.x0 / chunkTiles)), cx1 = Math.floor(view.x1 / chunkTiles);
  const cy0 = Math.max(0, Math.floor(view.y0 / chunkTiles)), cy1 = Math.floor(view.y1 / chunkTiles);
  for (let cy = cy0; cy <= cy1; cy++) {
    for (let cx = cx0; cx <= cx1; cx++) {
      const key = cy * cxN + cx;
      const tiles = byChunk.get(key);
      const bake = tiles ? getChunk(cx, cy, level, false) : null;
      if (!tiles || !bake) continue;
      const lk = level + ':' + key;
      let L = layers.get(lk);
      if (!L) {
        const cv = document.createElement('canvas');
        cv.width = cv.height = chunkTiles * ART;
        L = { cv, img: cv.getContext('2d')!.createImageData(cv.width, cv.height), built: -1e9, rev: 0 };
        layers.set(lk, L);
      }
      if (tick - L.built >= REBUILD_TICKS || tick < L.built) {
        paint(L, read(bake, tiles, cover, cols, cx * chunkTiles, cy * chunkTiles, chunkTiles * ART),
          cx * chunkTiles * ART, cy * chunkTiles * ART, chunkTiles * ART, bodies, tick / 33);
        L.built = tick;
        L.rev++;
      }
      out.push({ key, cv: L.cv, rev: L.rev, wx: cx * chunkTiles, wy: cy * chunkTiles });
    }
  }
  return out;
}

let work = new Int8Array(0);

function paint(L: Layer, R: Read, gx0: number, gy0: number, W: number,
    bodies: Array<[number, number]>, t: number): void {
  const d = new Uint32Array(L.img.data.buffer);
  d.fill(0);
  if (work.length !== W * W) work = new Int8Array(W * W);
  const base = R.cls, reed = R.reed, c = work;
  c.set(base);

  // Parting: each pixel near a body takes the colour from one nearer the
  // body, so blades and stalks lean out of its way.
  for (const [bx, by] of bodies) {
    const lx = bx - gx0, ly = by - gy0;
    if (lx < -PART_REACH || ly < -PART_REACH || lx > W + PART_REACH || ly > W + PART_REACH) continue;
    const x0 = Math.max(0, Math.floor(lx - PART_REACH)), x1 = Math.min(W - 1, Math.ceil(lx + PART_REACH));
    const y0 = Math.max(0, Math.floor(ly - PART_REACH)), y1 = Math.min(W - 1, Math.ceil(ly + PART_REACH));
    for (let y = y0; y <= y1; y++) {
      for (let x = x0; x <= x1; x++) {
        const i = y * W + x;
        if (base[i] < 0) continue;
        const dx = x + 0.5 - lx, dy = y + 0.5 - ly, r = Math.hypot(dx, dy);
        if (r >= PART_REACH || r < 0.01) continue;
        const m = PART_PUSH * (1 - r / PART_REACH);
        const sx = Math.round(x - dx / r * m), sy = reed[i] ? y : Math.round(y - dy / r * m * 0.5);
        if (sx < 0 || sy < 0 || sx >= W || sy >= W || reed[sy * W + sx] !== reed[i]) continue;
        const k = base[sy * W + sx];
        if (k >= 0) c[i] = k;
      }
    }
  }

  // Sway: where the wave is, tips lean a pixel with the wind.
  const phase = 2 * Math.PI * t / WAVE_SEC;
  for (let y = 0; y < W; y++) {
    for (let x = 0; x < W; x++) {
      const i = y * W + x, k = base[i];
      if (k < 0 || c[i] !== k) continue; // not a moving tile, or parted already
      const isReed = reed[i] === 1;
      if (isReed ? !stalk(k) : k !== G_TIP) continue;
      const ph = Math.sin(2 * Math.PI * ((gx0 + x) / WAVE_X + (gy0 + y) / WAVE_Y) - phase);
      const dx = ph > 0.45 ? 1 : ph < -0.75 ? -1 : 0;
      if (!dx || x + dx < 0 || x + dx >= W || base[i + dx] < 0 || reed[i + dx] !== reed[i]) continue;
      if (!isReed) {
        c[i] = y + 1 < W && base[i + W] === G_BLADE ? G_BLADE : 0;
        c[i + dx] = G_TIP;
        continue;
      }
      // A reed leans from its top: only its top few pixels move.
      let depth = 0;
      while (depth < REED_LEAN && y - depth - 1 >= 0 && stalk(base[i - (depth + 1) * W])) depth++;
      if (depth >= REED_LEAN) continue;
      const behind = x - dx >= 0 && x - dx < W ? base[i - dx] : -1;
      if (c[i] === k) c[i] = behind >= 0 && !stalk(behind) ? behind : R_BASE;
      c[i + dx] = k;
    }
  }

  for (let i = 0; i < W * W; i++) {
    if (c[i] !== base[i]) d[i] = ABGR(PALETTE[c[i]], R.fac[i]);
  }
  L.cv.getContext('2d')!.putImageData(L.img, 0, 0);
}
