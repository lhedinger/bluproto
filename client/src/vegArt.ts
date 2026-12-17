// Vegetation art: the one-tile plant sprites stamped over the ground, and the
// vegetation byte's layout. Split out of render.ts; render.ts re-exports it.

import { ART, hash01 } from './artCore';

// ---- vegetation sprites ----------------------------------------------------
//
// One-tile vegetation, drawn as transparent sprites OVER the floor: each kind
// grows through five stages — 1 is what depletion leaves behind (trampled
// remnants), 5 is fully grown — with four variants per stage so a field
// doesn't tile visibly. Painted at art resolution (12px/tile) with
// transparent ground, so the same sprite reads on any floor tile. The world
// integration (drawing these over the baked ground per tile, replacing the
// baked-in grass) comes later; the sprites and this painter are the record.

/** The kind field of a vegetation byte: which plant a tile carries, as a
 *  five-bit index above the three stage bits (VegFeed.KIND_SHIFT). Set by the
 *  server in the full grid only; deltas carry density alone, because terrain
 *  never changes underfoot. The fungus bed (16) and the cactus (8) sit on the
 *  bytes they always sent -- 0x80 and 0x40 -- from when the field was two
 *  flags; the surface floras take the low indices, which are the tile's own
 *  FLORA_* numbering. */
const VEG_KIND_SHIFT = 3;
export const VEG_KIND_MASK = 0xF8;
/** The low bits: growth stage, 0 = nothing stands here, 1..5. For a crop that
 *  is how much has grown; for a cactus it is how old the plant is. */
export const VEG_STAGE_MASK = 0x07;
export type VegKind = 'grass' | 'tussock' | 'mushroom' | 'cactus' | 'fern' | 'wildflowers' | 'heather' | 'moss' | 'lichen';
export const VEG_KINDS: VegKind[] = ['grass', 'fern', 'wildflowers', 'heather', 'moss', 'mushroom', 'cactus', 'lichen', 'tussock'];
const VEG_KIND_BY_INDEX: Record<number, VegKind> = {
  0: 'grass', 1: 'fern', 2: 'wildflowers', 3: 'heather', 4: 'moss', 5: 'tussock', 8: 'cactus', 16: 'mushroom', 17: 'lichen',
};

/** Which plant a vegetation byte describes. An index no painter knows draws
 *  as grass rather than as nothing, so a new plant that has not landed here
 *  yet is at least visibly a crop. */
export function vegKindOf(b: number): VegKind {
  return VEG_KIND_BY_INDEX[(b & VEG_KIND_MASK) >> VEG_KIND_SHIFT] ?? 'grass';
}
export const VEG_STAGES = 5;
export const VEG_VARIANTS = 4;

// Palettes in the ground bake's key: greens for living grass, dry olives for
// trampled remains.
const GRASS_BLADE = ['#2f5c2a', '#3f7a38', '#57944a'];
const GRASS_TIP = '#8fc46f';
const GRASS_DRY = ['#8a8a52', '#6f6b3f'];

// The mushroom wore six colours that existed in no ramp anywhere — the comment
// above used to claim they were "in the fungus family" and they were not in any
// family at all. A cap is the cave's berry: the same thing on the same errand
// as a wildflower, a shrub berry and a thicket berry, which all share the bloom
// accents. So the cap is BLOOM_RED promoted to a body colour the sanctioned way
// (§2) — the shade it lacks derived off the accent itself at x0.65 — with the
// bloom cream, its own partner accent, as the fleck. Everything that is not the
// cap comes off the sand ramp, which is already what the world's bones wear.
const SHROOM_CAP = '#e0455f';      // bloom red, promoted
const SHROOM_CAP_DARK = '#912c3d'; // and its derived shadow (x0.65)
const SHROOM_SPOT = '#f0e8c6';     // bloom cream, the accent's own partner
const SHROOM_STEM = '#c0aa7e';     // sand highlight: a pale stalk
const SHROOM_BUD = '#98865c';      // sand base: an unopened button
const SHROOM_DEAD = '#6e5f42';     // sand shadow: what a grazed bed leaves
/** §4's contact shadow, at the same weight the loader's stands on. */
const SHADE = 'rgba(0,0,0,0.42)';

// The cactus: the flora family's green, verbatim from the ground ramp it used
// to be baked with (GroundTextures.RAMP[CLS_CACTUS]), plus the bloom red every
// other flowering thing in this world wears.
const CACTUS = ['#2a4d24', '#3f7a38', '#5f9850'];
const CACTUS_BLOOM = '#e0455f';

// The glow lichen. Its rosettes are the GROUND (GroundTextures.lichen): the
// bake says the rock is crusted. What grazing does to it is drawn here --
// scraped scars of the cave stone's shadow shade (RAMP stone[0], with the pit's
// highlight for the deepest), and on a crust left alone the fruiting bodies,
// single pixels in the lichen's own highlight. A crust holds a little over a
// third of what grass can, so the feed serves it at stages 1 and 2: 2 is the
// full crust and has to look like it, 1 is grazed bare.
const LICHEN_SCAR = ['#2e323c', '#222634'];
const LICHEN_FRUIT = '#b9c25c';

/**
 * Five authored stamps, ordered YOUNGEST TO OLDEST: a shoot, a bare column,
 * one arm, two arms, and a veteran carrying three.
 *
 * <p>These were baked into the ground until now, and the ground bake is static
 * — so a cactus could only ever be as old as its POSITION said, and a growing
 * one would have needed the whole chunk re-baked to show it. Here, on the
 * vegetation sprite layer beside the mushroom, the stage arrives per tile on
 * the veg feed and changes whenever the server says it does. Nothing about the
 * drawing had to change for that; only which layer it lives in.
 *
 * <p>The order is the point. A cactus does not have five looks, it has one life
 * with five moments in it, and the stage indexes them — so when vegetation
 * starts growing, a real age lands on a ladder that already climbs.
 *
 * <p>Marks: `h` a lit tip, `b` the body, `d` the sunk flank, `x` the contact
 * shadow on the sand, `.` nothing. Silhouettes double by mirroring, which is
 * lossless on a square grid and, unlike a rotation, keeps the sun where it is.
 */
const CACTUS_FORMS = [
  // a shoot: this year's growth, no arms yet
  ['............', '............', '............', '............',
   '............', '............', '.....hh.....', '.....bb.....',
   '.....bb.....', '.....dd.....', '.....xx.....', '............'],
  // a bare column, grown tall but still unbranched
  ['............', '............', '....hh......', '....bb......',
   '....bb......', '....bb......', '....bb......', '....bb......',
   '....bb......', '....dd......', '....xx......', '............'],
  // the first arm
  ['............', '....hh......', '....bb......', '....bb......',
   '....bb.hh...', '....bb.bb...', '....bbbbb...', '....bb.d....',
   '....bb......', '....dd......', '....xx......', '............'],
  // two arms
  ['............', '....hh......', '....bb......', '.hh.bb......',
   '.bb.bb.hh...', '.dbbbb.bb...', '....bbbbb...', '....bb.d....',
   '....bb......', '....dd......', '....xx......', '............'],
  // a veteran: three arms, the oldest thing standing in the pan
  ['....hh......', '....bb......', '.hh.bb.hh...', '.bb.bb.bb...',
   '.bbbbbbbb...', '.d..bb..d...', '....bb.hh...', '....bbbbb...',
   '....bb.d....', '....dd......', '....xx......', '............'],
];

/**
 * Paints one vegetation tile at (x, y) with `px` screen pixels per art pixel.
 * Deterministic per (kind, stage, variant): the same triple always paints the
 * same sprite, so the world and the catalog can never drift apart.
 */
export function drawVegetationTile(g: CanvasRenderingContext2D, kind: VegKind,
    stage: number, variant: number, x: number, y: number, px = 1): void {
  const rnd = (n: number) => hash01(variant * 31 + n * 7 + stage * 13, n * 5 + variant,
    kind === 'grass' ? 41 : 43);
  const p = (ax: number, ay: number, col: string) => {
    if (ax < 0 || ay < 0 || ax > 11 || ay > 11) return;
    g.fillStyle = col;
    g.fillRect(x + ax * px, y + ay * px, px, px);
  };
  if (kind === 'cactus') {
    drawCactus(g, stage, variant, x, y, px);
    return;
  }
  if (kind === 'lichen') {
    // Scars in 2x2 blocks (never lone pixels, §3): nearly half the tile
    // scraped at stage 1, a few at 2, none on a crust grown past what most
    // crusts can hold.
    const scar = [0, 0.45, 0.12, 0, 0, 0][stage];
    for (let by = 0; by < 6; by++) {
      for (let bx = 0; bx < 6; bx++) {
        if (rnd(bx * 7 + by * 13 + 60) >= scar) continue;
        const col = LICHEN_SCAR[rnd(bx + by * 6 + 140) < 0.75 ? 0 : 1];
        p(bx * 2, by * 2, col); p(bx * 2 + 1, by * 2, col);
        p(bx * 2, by * 2 + 1, col); p(bx * 2 + 1, by * 2 + 1, col);
      }
    }
    const fruits = [0, 0, 1, 2, 3, 3][stage];
    for (let i = 0; i < fruits; i++) {
      p(1 + Math.floor(rnd(i + 80) * 10), 1 + Math.floor(rnd(i + 90) * 10), LICHEN_FRUIT);
    }
    return;
  }
  if (kind === 'fern' || kind === 'wildflowers' || kind === 'heather' || kind === 'moss') {
    drawFlora(kind, stage, variant, p);
    return;
  }
  if (kind === 'grass' || kind === 'tussock') {
    if (stage <= 1) {
      trampled(p, rnd);
      return;
    }
    if (kind === 'grass') meadowCarpet(p, stage, variant);
    else tussocks(p, stage, variant, rnd);
  } else {
    if (stage <= 1) {
      // Kicked-over remains: a toppled stem and a scatter of spores.
      const sx = 3 + Math.floor(rnd(0) * 5), sy = 5 + Math.floor(rnd(1) * 4);
      p(sx, sy, SHROOM_DEAD); p(sx + 1, sy, SHROOM_DEAD);
      for (let i = 0; i < 3; i++) {
        p(1 + Math.floor(rnd(i + 10) * 10), 2 + Math.floor(rnd(i + 20) * 9), SHROOM_DEAD);
      }
      return;
    }
    // A cap is a raised thing, so it is lit north and sunk south (§4) — the
    // upper rank takes the bloom red, the rank under the dome its derived
    // shadow. This used to hash-pick ONE shade for the whole mushroom, which
    // made some of them uniformly dark and read as a second species rather
    // than as the same dome turned toward the same sun. A contact shadow one
    // art-pixel south of the stem sits the thing on the mat; nothing floats.
    const shroom = (cx: number, cy: number, big: boolean) => {
      if (big) {
        p(cx, cy + 2, SHADE); // contact shadow
        p(cx - 1, cy - 2, SHROOM_CAP); p(cx, cy - 2, SHROOM_CAP); p(cx + 1, cy - 2, SHROOM_CAP);
        p(cx - 2, cy - 1, SHROOM_CAP_DARK); p(cx - 1, cy - 1, SHROOM_CAP_DARK);
        p(cx, cy - 1, SHROOM_CAP_DARK); p(cx + 1, cy - 1, SHROOM_CAP_DARK);
        p(cx + 2, cy - 1, SHROOM_CAP_DARK);
        p(cx + (rnd(cx) > 0.5 ? 1 : -1), cy - 2, SHROOM_SPOT);
        p(cx, cy, SHROOM_STEM); p(cx, cy + 1, SHROOM_STEM);
      } else {
        p(cx, cy + 1, SHADE); // contact shadow
        p(cx - 1, cy - 1, SHROOM_CAP_DARK); p(cx, cy - 1, SHROOM_CAP);
        p(cx + 1, cy - 1, SHROOM_CAP_DARK);
        p(cx, cy, SHROOM_STEM);
      }
    };
    const bud = (cx: number, cy: number) => { p(cx, cy, SHROOM_BUD); p(cx + 1, cy, SHROOM_BUD); };
    const bx = 3 + Math.floor(rnd(50) * 4), by = 4 + Math.floor(rnd(51) * 4);
    const ox = 2 + Math.floor(rnd(52) * 7), oy = 2 + Math.floor(rnd(53) * 8);
    // The stages are spread over the range a fungus bed can actually REACH.
    // A tile's stage is measured against the world's maximum and its fertility
    // is the ceiling (vegetationCap = VEG_MAX * fertility); beds are seeded at
    // 0.6, so a bed that has fully regrown reports 60, which quantises to
    // stage 3 — and the live world serves nothing above it. The ramp used to
    // put its first big cap at 4 and its crowd at 5, which meant every bed in
    // the game, however full, was drawn as buds or one three-pixel cap. The
    // top of the reachable range has to look like the top of the range.
    //
    // 4 and 5 stay, and are not dead: nutrient closure drifts fertility up
    // over a world's life, so an old, well-fed bed grows into them.
    if (stage === 2) { shroom(bx, by, false); if (rnd(54) > 0.4) bud(ox, oy); return; }
    if (stage === 3) { shroom(bx, by, true); if (rnd(54) > 0.5) bud(ox, oy); return; }
    if (stage === 4) {
      shroom(bx, by, true);
      shroom(Math.min(10, ox + 1), Math.min(10, oy + 1), false);
      if (rnd(55) > 0.5) bud((bx + ox) % 10 + 1, 9);
      return;
    }
    // Stage 5 is a crowd: two open caps, a young one still small, and buds
    // coming. Anything running off the tile is clipped by p(), which is what
    // makes a bed read as continuous across its tiles rather than as a grid of
    // separate clumps.
    shroom(bx, by, true);
    shroom(bx <= 4 ? bx + 5 : bx - 4, by <= 5 ? by + 4 : by - 3, true);
    shroom(Math.min(10, ox + 1), Math.min(10, oy + 1), false);
    if (rnd(55) > 0.3) bud((bx + ox) % 10 + 1, 9);
  }
}

/**
 * One cactus, at the moment of its life `stage` puts it in.
 *
 * <p>Mirror and bloom are taken from the VARIANT rather than from a position,
 * because the sprite is baked once per (kind, stage, variant) and cached: a
 * mark that depended on anything else would be drawn once and then reused
 * everywhere, which is the same cache serving two different plants.
 */
function drawCactus(g: CanvasRenderingContext2D, stage: number, variant: number,
    x: number, y: number, px: number): void {
  const form = CACTUS_FORMS[Math.max(0, Math.min(CACTUS_FORMS.length - 1, stage - 1))];
  const mirror = (variant & 1) !== 0;
  const flowers = (variant & 2) !== 0 && stage >= 3; // only a grown plant blooms
  for (let ay = 0; ay < 12; ay++) {
    for (let ax = 0; ax < 12; ax++) {
      const c = form[ay][mirror ? 11 - ax : ax];
      if (c === '.') continue;
      g.fillStyle = c === 'h' ? (flowers && ay <= 2 ? CACTUS_BLOOM : CACTUS[2])
        : c === 'b' ? CACTUS[1]
        : c === 'd' ? CACTUS[0]
        : SHADE; // 'x', the contact shadow: it stands on the sand
      g.fillRect(x + ax * px, y + ay * px, px, px);
    }
  }
}

type Px = (ax: number, ay: number, col: string) => void;

/** Trampled leftovers, the same for every surface crop: flattened dry strokes
 *  lying sideways, a few crumbs. What a grazer leaves does not say what stood
 *  there, so stage 1 is shared and the plant only shows once it regrows. */
/** The grass ramp's shadow (GroundTextures.RAMP grass[0]): a blade's foot. */
const GRASS_FOOT = '#2a4d24';

/**
 * The meadow's grass: a carpet. Short blades on every other row, more of them
 * at each stage -- a tenth of the cells at stage 2, over a third at 5 -- each a
 * lit top over its blade and a dark foot, and at stages 4 and 5 some stand a
 * pixel taller. The density IS the food: a grazed meadow thins visibly where
 * the old strokes looked the same from stage 2 to 5.
 */
function meadowCarpet(p: Px, stage: number, variant: number): void {
  const dens = [0, 0, 0.1, 0.18, 0.27, 0.36][stage];
  for (let j = 1; j < 12; j += 2) {
    for (let i = 0; i < 12; i++) {
      const h = hash01(i + variant * 13, j + variant * 7, 61);
      if (h >= dens) continue;
      p(i, j, GRASS_BLADE[1]);
      p(i, j - 1, h < dens * 0.5 ? GRASS_TIP : GRASS_BLADE[2]);
      if (stage >= 4 && h < dens * 0.35) p(i, j - 2, GRASS_TIP);
      p(i, j + 1, GRASS_FOOT);
    }
  }
}

/** Tussocks, authored: a fan of blades, lit tips (t), lit blades (h), the
 *  blade (b) and a dark foot (d). Small, medium, large. */
const TUFTS = [
  ['..t..', '.bhb.', 'bb.bb', '.ddd.'],
  ['.t.t.', '.h.h.', 'bhbhb', '.bbb.', '.ddd.'],
  ['t..t..t', 'h.th.h.', '.bhbhb.', 'b.bbb.b', '.bbbbb.', '..ddd..'],
];

/**
 * Bunch grass: the grass of rocky ground, tall grass and the bog grows in
 * tufts. More and bigger tufts at each stage, placed on a 3x3 lattice of the
 * tile with a jitter per variant, so a field of them never lines up in rows
 * (scattered freely, they lined up at stages 4 and 5).
 */
function tussocks(p: Px, stage: number, variant: number, rnd: (n: number) => number): void {
  const plan = [[], [], [0, 0], [1, 0, 0], [2, 1, 0], [2, 2, 1, 0]][stage];
  plan.forEach((size, i) => {
    const cx = (i * 5 + variant * 3) % 3, cy = (i * 2 + variant) % 3;
    const x = cx * 4 - 1 + Math.floor(rnd(i + 50) * 3), y = cy * 4 - 1 + Math.floor(rnd(i + 59) * 3);
    const form = TUFTS[size], mirror = rnd(i + 70) > 0.5;
    for (let j = 0; j < form.length; j++) {
      for (let k = 0; k < form[j].length; k++) {
        const c = form[j][mirror ? form[j].length - 1 - k : k];
        const col = c === 't' ? GRASS_TIP : c === 'h' ? GRASS_BLADE[2] : c === 'b' ? GRASS_BLADE[1] : c === 'd' ? GRASS_FOOT : '';
        if (col) p(x + k, y + j, col);
      }
    }
  });
}

function trampled(p: Px, rnd: (n: number) => number): void {
  for (let i = 0; i < 4; i++) {
    const sx = 1 + Math.floor(rnd(i) * 8), sy = 2 + Math.floor(rnd(i + 10) * 8);
    const col = GRASS_DRY[i % 2];
    p(sx, sy, col); p(sx + 1, sy, col);
    if (rnd(i + 20) > 0.5) p(sx + 2, sy, col);
  }
  for (let i = 0; i < 3; i++) {
    p(1 + Math.floor(rnd(i + 30) * 10), 1 + Math.floor(rnd(i + 40) * 10), GRASS_DRY[1]);
  }
}

// The surface floras: four plants the meadow's one crop is drawn as, chosen
// per tile by worldgen (Tile.flora) and carried on the veg feed as the kind.
// Their ramps are all borrowed. Fern wears the reed bed's wet green -- the
// thicket's dark green was tried first and vanished into the sward, its
// highlight a hair off the meadow's own base. Heather and moss take that
// thicket green (GroundTextures.RAMP[CLS_COVER]) where it reads: heather as
// mounds against the pale margin, moss as cushions on rocky grit. Stems are
// soil, lichen flecks are the sand ramp's pale, and every bloom is the one
// bloom red and cream the rest of the world's flora already wears.
const FERN = ['#14301f', '#2c5a36', '#4f8752'];     // reeds ramp, verbatim
const THICKET = ['#1b3a16', '#2b5422', '#456c36'];  // cover ramp, verbatim
const STEM = '#63472e';      // soil base: a woody stalk, a fern's crown
const LICHEN = '#c0aa7e';    // sand highlight
const BLOOM = '#e0455f', BLOOM_CREAM = '#f0e8c6';

/**
 * The fern, seen from above: a crown `c` with fronds radiating from it.
 * Authored as ONE frond -- a rachis with pinnae alternating sides and
 * lengthening toward the base -- turned by lossless quarter-turns into the
 * others and lit afterwards in world space: north of the crown lit, level
 * with it mid, south of it sunk. The resolved stamps are frozen here, crown
 * at (5,5), so the scenario that pins them reads the same strings the
 * painter does; the painter moves a stamp about its crown, which keeps the
 * sun where it is.
 *
 * <p>A fern is PLACED the way §3's motif lattice places plants: one or two
 * small ferns per tile at hashed anchors, clipped by the tile edge so a bed
 * runs on across tiles. Rejected on the way: a generated five-frond rosette
 * with pinnae on both sides of every other cell (a cross-hatch); four fronds
 * of equal length (a crosshair); and a full-tile rosette with the crown
 * jittered by a pixel, which in the live world gridded into one crosshair
 * per tile over the sward. Small, offset and clipped is what reads as a bed.
 *
 * <p>Marks: `h` lit pinna, `b` frond, `d` sunk frond, `c` the crown, `x` the
 * contact shadow.
 */
const FERN_FIDDLEHEADS = [
  '............', '............', '............', '....hh......', '...h.b......', '.....b......',
  '.....b......', '.....d..hh..', '.....x.h.b..', '.........b..', '.........d..', '.........x..'];
const FERN_SMALL = [ // a young plant: two short fronds
  '............', '............', '...hhb......', '.....bhhh...', '...bbdb.b...', '.....cddd...',
  '.....x.b....', '.......b....', '............', '............', '............', '............'];
const FERN_MID = [ // three fronds
  '............', '.....bh.....', '...hhb......', '...h.bhhh...', '...bbdb.b...', '...ddcddd...',
  '....bx.b....', '....b..b....', '............', '............', '............', '............'];
const FERN_BIG = [ // a grown fern
  '....hb......', '.....bh.....', '...hhb......', '...h.bhhh...', '...bbdb.b...', '..dddcdddd..',
  '..b.bx.b.b..', '..b.b..b....', '............', '............', '............', '............'];

/** Stamps a fern with its crown at (ox, oy), mirrored or not. */
function stampFern(p: Px, form: string[], mirror: boolean, ox: number, oy: number): void {
  for (let ay = 0; ay < 12; ay++) {
    for (let ax = 0; ax < 12; ax++) {
      const c = form[ay][mirror ? 11 - ax : ax];
      if (c === '.') continue;
      p(ax + ox - 5, ay + oy - 5, c === 'h' ? FERN[2] : c === 'b' ? FERN[1] : c === 'd' ? FERN[0]
        : c === 'c' ? STEM : SHADE);
    }
  }
}

/** Moss cushions: three authored blobs, lit on top, sunk underneath. The first
 *  draft rasterised 3x3 squares and they read as cubes standing on the grit. */
const MOSS_BLOBS = [['hh', 'bd'], ['.hh.', 'hbbd', '.dd.'], ['hh.', 'bbh', '.db']];

function drawFlora(kind: VegKind, stage: number, variant: number, p: Px): void {
  const salt = kind === 'fern' ? 47 : kind === 'wildflowers' ? 53 : kind === 'heather' ? 61 : 59;
  const rnd = (n: number) => hash01(variant * 31 + n * 7 + stage * 13, n * 5 + variant, salt);
  if (stage <= 1) {
    if (kind === 'moss') {
      for (let i = 0; i < 3; i++) { // a dry crust
        const bx = 1 + Math.floor(rnd(i) * 9), by = 1 + Math.floor(rnd(i + 10) * 9);
        p(bx, by, GRASS_DRY[1]); p(bx + 1, by, GRASS_DRY[1]);
      }
    } else {
      trampled(p, rnd);
    }
    return;
  }
  if (kind === 'fern') {
    if (stage === 2) {
      stampFern(p, FERN_FIDDLEHEADS, (variant & 1) !== 0, 5, 5);
      return;
    }
    const ax = 2 + Math.floor(rnd(1) * 8), ay = 3 + Math.floor(rnd(2) * 7);
    stampFern(p, stage === 3 ? FERN_SMALL : stage === 4 ? FERN_MID : FERN_BIG, (variant & 1) !== 0, ax, ay);
    if (stage === 5) { // a second, younger plant beside the grown one
      stampFern(p, FERN_SMALL, (variant & 2) !== 0, 2 + Math.floor(rnd(3) * 8), 3 + Math.floor(rnd(4) * 7));
    }
    return;
  }
  if (kind === 'wildflowers') {
    wildflowerClumps(stage, variant, p, rnd);
    return;
  }
  if (kind === 'heather') {
    heatherCarpet(stage, variant, p, rnd);
    return;
  }
  // moss: cushions by a per-stage plan, then a lichen fleck or two. Rocky
  // ground is poor, so most moss in the world sits at stage 2; that rung has
  // to carry the identity, cushion and fleck both.
  const plan = [[], [], [0, 2], [0, 2, 0], [1, 0, 2, 0], [1, 1, 2, 0, 0]][stage];
  plan.forEach((bi, i) => {
    const blob = MOSS_BLOBS[bi];
    const bx = 1 + Math.floor(rnd(i) * (10 - blob[0].length));
    const by = 1 + Math.floor(rnd(i + 10) * (10 - blob.length));
    for (let yy = 0; yy < blob.length; yy++) {
      for (let xx = 0; xx < blob[0].length; xx++) {
        const c = blob[yy][xx];
        if (c !== '.') p(bx + xx, by + yy, c === 'h' ? THICKET[2] : c === 'b' ? THICKET[1] : THICKET[0]);
      }
    }
  });
  for (let i = 0; i < stage - 1; i++) {
    p(1 + Math.floor(rnd(i + 30) * 10), 1 + Math.floor(rnd(i + 40) * 10), LICHEN);
  }
}

/** The jittered 3x3 lattice the tussocks use: the i-th place of a tile, per
 *  variant, so a field of clumps never lines up in rows. */
function latticeSpot(i: number, variant: number, rnd: (n: number) => number): [number, number] {
  const cx = (i * 5 + variant * 3) % 3, cy = (i * 2 + variant) % 3;
  return [cx * 4 + Math.floor(rnd(i + 50) * 3), cy * 4 + Math.floor(rnd(i + 59) * 3)];
}

/** Flower clumps: heads (r, or c for cream), lit leaves (l), leaf (b), stem
 *  foot (s). One head, a pair, and a wide pair. */
const FLOWER_CLUMPS = [['.r.', 'lbl', '.s.'], ['r.c', 'lbl', '.s.'], ['r.r.', 'lblb', '.ss.']];

/**
 * Wildflowers in clumps over the meadow's carpet. The carpet runs a stage
 * behind, since the flowers take the room; the clumps sit on the tussocks'
 * jittered lattice, one at stage 2 to four at 5, in the bloom red or cream.
 * Loose single blooms, today's drawing until now, read as confetti on the
 * sward; a clump of heads and leaves reads as a plant.
 */
function wildflowerClumps(stage: number, variant: number, p: Px, rnd: (n: number) => number): void {
  meadowCarpet(p, Math.max(2, stage - 1), variant);
  const plan = [[], [], [0], [0, 1], [1, 0, 2], [2, 1, 0, 1]][stage];
  plan.forEach((f, i) => {
    const [x, y] = latticeSpot(i, variant, rnd);
    const head = rnd(i + 80) > 0.4 ? BLOOM : BLOOM_CREAM, form = FLOWER_CLUMPS[f], mirror = rnd(i + 70) > 0.5;
    for (let j = 0; j < form.length; j++) {
      for (let k = 0; k < form[j].length; k++) {
        const c = form[j][mirror ? form[j].length - 1 - k : k];
        if (c === '.') continue;
        p(x + k, y + j, c === 'r' ? head : c === 'c' ? BLOOM_CREAM : c === 'l' ? GRASS_BLADE[2]
          : c === 'b' ? GRASS_BLADE[1] : GRASS_FOOT);
      }
    }
  });
}

/**
 * Heather as a low carpet: the thicket green in short upright marks on every
 * other row, denser each stage, with a dark foot; and its bloom red dotted in
 * pairs from stage 3. The dry margin it grows on rarely passes stage 3, so the
 * carpet's density carries the crop and the blooms say "heather". The mounds
 * it replaced read as separate shrubs, not a heath.
 */
function heatherCarpet(stage: number, variant: number, p: Px, rnd: (n: number) => number): void {
  const dens = [0, 0, 0.12, 0.2, 0.3, 0.4][stage];
  for (let j = 1; j < 12; j += 2) {
    for (let i = 0; i < 12; i++) {
      if (hash01(i + variant * 13, j + variant * 7, 71) >= dens) continue;
      p(i, j, THICKET[1]); p(i, j - 1, THICKET[2]); p(i, j + 1, THICKET[0]);
    }
  }
  const blooms = [0, 0, 0, 1, 2, 4][stage];
  for (let k = 0; k < blooms; k++) {
    const x = 1 + Math.floor(rnd(k + 20) * 10), y = 1 + Math.floor(rnd(k + 30) * 10);
    p(x, y, BLOOM); p(x + 1, y + 1, BLOOM);
  }
}

/** The baked one-tile sprite for (kind, stage, variant) — 12px, transparent. */
const vegTileCache = new Map<string, HTMLCanvasElement>();
export function vegetationTileFor(kind: VegKind, stage: number, variant: number): HTMLCanvasElement {
  const key = `${kind}:${stage}:${variant}`;
  const hit = vegTileCache.get(key);
  if (hit) return hit;
  const cv = document.createElement('canvas');
  cv.width = ART;
  cv.height = ART;
  drawVegetationTile(cv.getContext('2d')!, kind, stage, variant, 0, 0, 1);
  vegTileCache.set(key, cv);
  return cv;
}
