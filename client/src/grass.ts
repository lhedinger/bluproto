// Tall grass, alive: the sward's own pixels moved over its still bake.
// ART-STYLE.md §4.
//
// Built like the magma (minerals.ts): one art-resolution canvas a chunk,
// transparent wherever nothing moves, rebuilt every few ticks and drawn over
// the ground and under the bodies in both renderers. It never paints a pixel
// the bake did not: each baked pixel is read back as one of the grass ramp's
// three shades and how far the bake darkened it, and only shades move.
//
//  - Sway: a slow wave of wind runs across the field, and where it passes the
//    lit blade tips lean one pixel with it, the blade under them showing where
//    a tip stood.
//  - Parting: the blades bend away from a body walking through, a ring of
//    them pushed out up to two pixels and falling back as it passes.
//
// `tilefx=0` stills it, with every other live layer over the ground (flags.ts).

import { ART } from './artCore';
import { MOTION_OFF } from './flags';
import { pixels } from './flow';

/** GroundTextures.RAMP grass: sward, blade, the lit tip. */
const GRASS = [0x2a4d24, 0x3f7a38, 0x5f9850];
/** Green over red of each shade: how a darkened baked pixel is matched to one. */
const GRASS_GR = GRASS.map(c => ((c >> 8) & 255) / ((c >> 16) & 255));
/** The cover mask's code for tall grass (WorldHost cover). */
const TALL_GRASS = 4;

/** Rebuild at most every this many ticks. */
const REBUILD_TICKS = 2;
/** The wind: art-px a wave front spans across x and down y, and seconds a wave takes to pass. */
const WAVE_X = 40, WAVE_Y = 90, WAVE_SEC = 3;
/** Parting: reach around a body and the furthest a blade is pushed, both art-px. */
const PART_REACH = 9, PART_PUSH = 2.5;

type ChunkSource = (cx: number, cy: number, z: number, fetch: boolean) => HTMLCanvasElement | null;

/** One chunk's grass read off its bake: the shade (-1 where the pixel is not
 *  tall grass) and how far the bake darkened it. */
type Read = { cls: Int8Array; fac: Float32Array };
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
    if (cover[i] !== TALL_GRASS) continue;
    const tx = i % cols, ty = (i / cols) | 0;
    const key = Math.floor(ty / chunkTiles) * cxN + Math.floor(tx / chunkTiles);
    let l = byChunk.get(key);
    if (!l) byChunk.set(key, (l = []));
    l.push(i);
  }
}

/** Which grass shade a baked pixel is, by hue (the bake's scanlines darken
 *  most rows, so an exact match would miss them), or -1. */
function shadeOf(rgb: number): number {
  const r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
  if (r < 8 || g < 1.4 * r || b > g) return -1;
  const gr = g / r;
  let best = 0;
  for (let k = 1; k < 3; k++) if (Math.abs(GRASS_GR[k] - gr) < Math.abs(GRASS_GR[best] - gr)) best = k;
  return Math.abs(GRASS_GR[best] - gr) < 0.12 ? best : -1;
}

function read(bake: HTMLCanvasElement, tiles: number[], cols: number, wx0: number, wy0: number, W: number): Read {
  let R = reads.get(bake);
  if (R) return R;
  const src = pixels(bake), sw = bake.width;
  R = { cls: new Int8Array(W * W).fill(-1), fac: new Float32Array(W * W) };
  for (const i of tiles) {
    const lx0 = (i % cols - wx0) * ART, ly0 = (((i / cols) | 0) - wy0) * ART;
    for (let aj = 0; aj < ART; aj++) {
      for (let ai = 0; ai < ART; ai++) {
        const x = lx0 + ai, y = ly0 + aj, v = src[y * sw + x];
        const rgb = ((v & 0xff) << 16) | (v & 0xff00) | ((v >> 16) & 0xff);
        const k = shadeOf(rgb);
        if (k < 0) continue;
        R.cls[y * W + x] = k;
        R.fac[y * W + x] = ((rgb >> 16) & 255) / ((GRASS[k] >> 16) & 255);
      }
    }
  }
  reads.set(bake, R);
  return R;
}

const ABGR = (rgb: number, f: number) => {
  const r = Math.min(255, Math.round(((rgb >> 16) & 255) * f)), g = Math.min(255, Math.round(((rgb >> 8) & 255) * f));
  const b = Math.min(255, Math.round((rgb & 255) * f));
  return ((255 << 24) | (b << 16) | (g << 8) | r) >>> 0;
};

/** The moving tall grass over the chunks in view, as art-resolution canvases
 *  a chunk each (the shape mineralLayers hands back). `bodies` are the living
 *  bodies on the level in world art-px. Empty at far zoom. */
export function grassLayers(scale: number, view: { x0: number; y0: number; x1: number; y1: number },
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
        paint(L, read(bake, tiles, cols, cx * chunkTiles, cy * chunkTiles, chunkTiles * ART),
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
  const base = R.cls, c = work;
  c.set(base);

  // Parting: each grass pixel near a body takes the shade from one nearer
  // the body, so the blades lean out of its way.
  for (const [bx, by] of bodies) {
    const lx = bx - gx0, ly = by - gy0;
    if (lx < -PART_REACH || ly < -PART_REACH || lx > W + PART_REACH || ly > W + PART_REACH) continue;
    const x0 = Math.max(0, Math.floor(lx - PART_REACH)), x1 = Math.min(W - 1, Math.ceil(lx + PART_REACH));
    const y0 = Math.max(0, Math.floor(ly - PART_REACH)), y1 = Math.min(W - 1, Math.ceil(ly + PART_REACH));
    for (let y = y0; y <= y1; y++) {
      for (let x = x0; x <= x1; x++) {
        if (base[y * W + x] < 0) continue;
        const dx = x + 0.5 - lx, dy = y + 0.5 - ly, r = Math.hypot(dx, dy);
        if (r >= PART_REACH || r < 0.01) continue;
        const m = PART_PUSH * (1 - r / PART_REACH);
        const sx = Math.round(x - dx / r * m), sy = Math.round(y - dy / r * m * 0.5);
        if (sx < 0 || sy < 0 || sx >= W || sy >= W) continue;
        const k = base[sy * W + sx];
        if (k >= 0) c[y * W + x] = k;
      }
    }
  }

  // Sway: where the wave is, a lit tip leans a pixel with the wind.
  const phase = 2 * Math.PI * t / WAVE_SEC;
  for (let y = 0; y < W; y++) {
    for (let x = 0; x < W; x++) {
      const i = y * W + x;
      if (base[i] !== 2 || c[i] !== 2) continue;
      const ph = Math.sin(2 * Math.PI * ((gx0 + x) / WAVE_X + (gy0 + y) / WAVE_Y) - phase);
      const dx = ph > 0.45 ? 1 : ph < -0.75 ? -1 : 0;
      if (!dx || x + dx < 0 || x + dx >= W || base[i + dx] < 0) continue;
      c[i] = y + 1 < W && base[i + W] === 1 ? 1 : 0;
      c[i + dx] = 2;
    }
  }

  for (let i = 0; i < W * W; i++) {
    if (c[i] !== base[i]) d[i] = ABGR(GRASS[c[i]], R.fac[i]);
  }
  L.cv.getContext('2d')!.putImageData(L.img, 0, 0);
}
