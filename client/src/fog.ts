// Fog banks: patches of fog drifting over humid ground. ART-STYLE.md §4.
//
// Where fog can stand is the server's fog field (Climate.fog): the humidity
// averaged over a few tiles, so it rolls off the water onto the shore, nudged
// by temperature, under the sky only. When it stands there is a slow noise
// drifting across it with the wind. A bank is where the two together pass a
// threshold, with an ordered-dither edge, on whole art-pixels.
//
// A fog pixel lifts what is under it toward white by FOG_LIFT: drawn as white
// at that alpha over the finished world, bodies and trees included, the way
// steam lifts the ground it rises over. The viewer only: no body sees less.
//
// Built like the other live layers: one canvas a chunk, transparent wherever
// there is no fog, rebuilt every few ticks. Near zoom draws it on the art
// grid; far zoom builds it four pixels a tile, which is what a tile is there.
// `tilefx=0` stills it, with every other live layer (flags.ts).

import { ART, hash01 } from './artCore';
import { MOTION_OFF } from './flags';

/** How far a fog pixel lifts the world under it toward white. */
const FOG_LIFT = 0.3;
/** Fog field times drift noise at which a bank begins, and the width of its dithered edge. */
const BANK_AT = 0.42, BANK_EDGE = 0.14;
/** Size of a bank in tiles (one turn of the noise), and how fast banks drift east, tiles a second. */
const BANK_TILES = 7, DRIFT = 0.6;
/** Rebuild at most every this many ticks. */
const REBUILD_TICKS = 4;
/** Pixels a tile at far zoom. */
const FAR_RES = 4;

const BAYER4 = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5];
const bayer = (x: number, y: number) => (BAYER4[(y & 3) * 4 + (x & 3)] + 0.5) / 16;

function vnoise(x: number, y: number, s: number): number {
  const xi = Math.floor(x), yi = Math.floor(y), xf = x - xi, yf = y - yi;
  const u = xf * xf * (3 - 2 * xf), v = yf * yf * (3 - 2 * yf);
  const a = hash01(xi, yi, s), b = hash01(xi + 1, yi, s), c = hash01(xi, yi + 1, s), d = hash01(xi + 1, yi + 1, s);
  return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
}
const fbm = (x: number, y: number) => 0.6 * vnoise(x, y, 2) + 0.3 * vnoise(x * 2.1, y * 2.1, 9) + 0.1 * vnoise(x * 4.3, y * 4.3, 15);

let field: Float32Array | null = null;
let cols = 0, rows = 0, fieldLevel = -1;
let byChunk = new Map<number, number[]>(), chunkTilesFor = 0;

/** Hands the layer a level's fog field (one byte a tile, 0..255 for 0..1). */
export function setFogGrid(bytes: Uint8Array | null, c: number, r: number, level: number): void {
  field = bytes ? Float32Array.from(bytes, b => b / 255) : null;
  cols = c;
  rows = r;
  fieldLevel = level;
  chunkTilesFor = 0;
  layers.clear();
}

function index(chunkTiles: number): void {
  if (chunkTilesFor === chunkTiles) return;
  chunkTilesFor = chunkTiles;
  byChunk = new Map();
  const cxN = Math.ceil(cols / chunkTiles);
  for (let i = 0; i < field!.length; i++) {
    if (field![i] <= 0) continue;
    const tx = i % cols, ty = (i / cols) | 0;
    const key = Math.floor(ty / chunkTiles) * cxN + Math.floor(tx / chunkTiles);
    let l = byChunk.get(key);
    if (!l) byChunk.set(key, (l = []));
    l.push(i);
  }
}

const fogAt = (tx: number, ty: number) =>
  tx < 0 || ty < 0 || tx >= cols || ty >= rows ? 0 : field![ty * cols + tx];
/** The fog field between tile centres. */
function fogLerp(x: number, y: number): number {
  x -= 0.5;
  y -= 0.5;
  const xi = Math.floor(x), yi = Math.floor(y), fx = x - xi, fy = y - yi;
  return (1 - fy) * ((1 - fx) * fogAt(xi, yi) + fx * fogAt(xi + 1, yi))
    + fy * ((1 - fx) * fogAt(xi, yi + 1) + fx * fogAt(xi + 1, yi + 1));
}

type Layer = { cv: HTMLCanvasElement; img: ImageData; built: number; rev: number };
const layers = new Map<string, Layer>();

/** The fog over the chunks in view, as canvases a chunk each with their world
 *  origin (in tiles), at `res` pixels a tile. */
export function fogLayers(scale: number, view: { x0: number; y0: number; x1: number; y1: number },
    chunkTiles: number, level: number, tick: number):
    Array<{ key: string; cv: HTMLCanvasElement; rev: number; wx: number; wy: number }> {
  const out: Array<{ key: string; cv: HTMLCanvasElement; rev: number; wx: number; wy: number }> = [];
  if (MOTION_OFF || !field || level !== fieldLevel || chunkTiles <= 0) return out;
  index(chunkTiles);
  const res = scale >= ART ? ART : FAR_RES;
  const cxN = Math.ceil(cols / chunkTiles);
  const cx0 = Math.max(0, Math.floor(view.x0 / chunkTiles)), cx1 = Math.floor(view.x1 / chunkTiles);
  const cy0 = Math.max(0, Math.floor(view.y0 / chunkTiles)), cy1 = Math.floor(view.y1 / chunkTiles);
  for (let cy = cy0; cy <= cy1; cy++) {
    for (let cx = cx0; cx <= cx1; cx++) {
      const tiles = byChunk.get(cy * cxN + cx);
      if (!tiles) continue;
      const key = level + ':' + res + ':' + (cy * cxN + cx);
      let L = layers.get(key);
      if (!L) {
        const cv = document.createElement('canvas');
        cv.width = cv.height = chunkTiles * res;
        L = { cv, img: cv.getContext('2d')!.createImageData(cv.width, cv.height), built: -1e9, rev: 0 };
        layers.set(key, L);
      }
      if (tick - L.built >= REBUILD_TICKS || tick < L.built) {
        paint(L, tiles, cx * chunkTiles, cy * chunkTiles, chunkTiles, res, tick / 33);
        L.built = tick;
        L.rev++;
      }
      out.push({ key, cv: L.cv, rev: L.rev, wx: cx * chunkTiles, wy: cy * chunkTiles });
    }
  }
  return out;
}

const FOG_PX = ((Math.round(FOG_LIFT * 255) << 24) | 0xffffff) >>> 0; // white, little-endian RGBA

function paint(L: Layer, tiles: number[], wx0: number, wy0: number, chunkTiles: number, res: number, t: number): void {
  const d = new Uint32Array(L.img.data.buffer);
  d.fill(0);
  const W = chunkTiles * res, step = ART / res, drift = t * DRIFT;
  for (const i of tiles) {
    const tx = i % cols, ty = (i / cols) | 0;
    const lx0 = (tx - wx0) * res, ly0 = (ty - wy0) * res;
    for (let j = 0; j < res; j++) {
      for (let k = 0; k < res; k++) {
        const wx = tx + (k + 0.5) / res, wy = ty + (j + 0.5) / res;
        const f = fogLerp(wx, wy);
        if (f <= 0) continue;
        const e = (f * fbm((wx - drift) / BANK_TILES, wy / BANK_TILES) - BANK_AT) / BANK_EDGE;
        if (e <= 0) continue;
        // the dither on world art-pixels, so a bank's edge is on the art grid
        const ax = Math.floor(wx * ART / step), ay = Math.floor(wy * ART / step);
        if (e >= 1 || bayer(ax, ay) < e) d[(ly0 + j) * W + lx0 + k] = FOG_PX;
      }
    }
  }
  L.cv.getContext('2d')!.putImageData(L.img, 0, 0);
}
