# The pixel-art design system

How bluproto draws its world, written down as the system it already is. The
rules here are extracted from the renderer (`GroundTextures`, `Grid`,
`ProcCreature`, the `render` painter package) — when code and this document
disagree, one of them has a bug worth a commit. The style is enforced socially,
not mechanically: every new visual should walk the checklist at the bottom.

## 1. Foundations

### The art-pixel grid
The atomic unit is the **art-pixel**: every tile is **12×12 art-pixels**
(`A = 12`), whatever the on-screen zoom. Everything painted on the ground —
textures, dithers, door slabs, switch lamps — lands on this grid, indexed by
**world-absolute** art-pixel coordinates (`gx = tileX * 12 + ai`), so patterns
are stable frame to frame and continuous across tile seams. Screen size per
art-pixel is derived (`tileSize / 12`, fractionally rounded); nothing may
position itself off-lattice to "look smoother".

World-absolute indexing is for **ground**. A pattern belonging to a body that
*moves* — the hazard checker on the drone's plates — is indexed **body-locally**
instead, or the world lattice shows through it and the pattern crawls across the
hull as the machine flies. The lattice still decides where marks land; only what
the pattern is a function of changes. A one-on-one-off checker survives the
derived headings unchanged *because the stamp grid is odd*: a quarter turn maps
`(r, c)` to `(N-1-c, r)`, which preserves the parity of `r + c` when `N` is odd
and inverts it when `N` is even. On an even grid the same checker flips every
quarter turn. Patterns with a longer period survive neither, and want checking
per facing.

### Texture is identity, scalars are magnitude
Terrains are told apart by **pattern**, not by flat colour: grass stipples,
mud speckles, water ripples, steel rivets. A live scalar (vegetation density,
crystal density, depletion) rides **on top of** the identity as a modulation —
motif density, dither coverage — never as a palette change.

### Determinism
All texture functions are **pure functions of world position and seed**
(`Utils.noise2` and `hash01` draw no RNG). A texture may never consume sim RNG
or wall-clock time; animation phase comes from the tick.

## 2. Colour

### Ramps: three shades per class
Every terrain class owns a **ramp of exactly three colours** —
`{shadow, base, highlight}` (`GroundTextures.RAMP`). All ground art is built
from ramp entries; materials elsewhere (door timber, switch steel) borrow
existing ramp families so built things sit in the same world as grown things.

A terrain that is a **meeting of two others** borrows both rather than
inventing a third look: rocky grassland draws its slabs from the stone ramp
and its grass from the grass ramp, so a slab there is the same rock as the
rock floor and a blade there is the same blade as the meadow. Only the grit
between them gets a ramp of its own, and that one is built to sit *between*
its two neighbours in hue and value. A transitional terrain with a wholly new
palette reads as a third biome; one built this way reads as a frontier.

### No in-between colours
Gradients render as **ordered-dither mixes of the same three ramp colours,
never as new in-between colours** (`ditherRamp`). Alpha-blending a wash over
art to approximate a state is a violation — the depletion overlay bug and the
corpse grey-square bug were both exactly this. The sanctioned translucency is
listed in §4 (shadows and haze); everything else is opaque ramp paint.

### Accents: rare, small, deliberate
A handful of colours are allowed to sit **above** their ramp, and each is
disciplined: the fungus spark (`0x9df5c6`), crystal glint (`0xD0ECFF`), vent
ember (`0xD8622C`), bloom red/cream (`0xE0455F`/`0xF0E8C6` — shared by
wildflowers, shrub berries and thicket berries so all flora reads as one
family). Accents are single art-pixels or 2-px motifs, at low hash-gated
frequency. If an accent is common enough to read as a texture, it is a ramp
colour now — pick one of the three.

**Promote it by deriving, never by picking.** An accent that becomes a body
colour needs the two shades it does not have; take them off the accent itself
by scaling, the way §4's raised grammar and `chargeDock`'s contact ring already
do (the drone's hull uses ×0.65 down and ×1.18 up), so the hue stays the
world's. The drone's hull is the facility's own hazard yellow
`0xd8b028` given a shadow and a highlight, which is why a machine painted in it
still reads as belonging to the same building as the stripes on its floor.
Choosing a fresh yellow would have read as a machine from somewhere else.

**One accent to a body.** Two warm accents on the same small glyph do not add
up, they compete — see "the second eye" in §7.

### Signal colours
Interactive state gets its own reserved family: button/plate red
(`0xE0455F`, dark `0x7c2434`, lit `0xF0788C`), indicator lamps (housing
`0x14161f`, dim `0x6a7280`, lit `0xD0ECFF`), hazard striping
(`0xd8b028` on `0x17171a`) for anything that drops or crushes.

## 3. Pattern grammars

These are the approved ways to build texture. New art composes these before
inventing new ones.

- **Ordered dither (Bayer 4×4)** — for *coverage and gradients*: the classic
  threshold matrix indexed by world-absolute art-pixel (`bayer(px, py)`).
  Period 4 divides the 12-px tile, so every tile is in phase. Used for shade
  ramps, shore deepening, rim dropouts.
- **Soft patches** — for *variation across a field of ground*: noise at
  three sizes (`layered`; swirled for water, `warped`), handed between a
  ramp's shadow and base across a wide dither band (`gentle`) -- never the
  highlight, never a hard edge. One size of noise cut into flat tones drew
  round blobs over every meadow, lake and cave floor: camouflage. A narrow
  band still drew each patch with a rim; the wide one reads as soft light on
  the ground. Directional (stretched) noise, cells, contours, rings and scales
  were all tried and turned down for open ground.
- **Canopy caps and vines** — the thicket is leaf caps on a 6-px lattice, a
  little smaller than a creature in it (on a 4-px lattice the stand read as a
  dark rug), under a vine tangle in the meadow's own greens, lit north: short
  wandering stems, one pixel wide, in four layers of swirled noise ridges.
  The vines lift the stand out of the dark. Quarter arcs on a lattice were
  bright but showed the tile pattern; a plain ridge threshold swelled into
  blobs. Bramble canes, needle stars, fern fronds, a flowering hedge and
  packed bush stamps were tried beside them with a creature inside for scale.
- **Reed stalks** — a reed bed is a carpet of short upright stalks, one pixel
  wide and lit at the tip, with stands of tall cattails rising out of it,
  brown heads lit on top. The nearest stalk is drawn over the ones behind.
  The floor is water within about a tile of open water, with a ripple pixel
  each side of a stalk's base, and mud inland; a narrow ordered dither blends
  the two. A hard edge read as a shoreline that was not there, a wide band as
  a checker rug. Tufts, fanned blades, clumps and leaning stalks were tried.
- **Twig bushes** — desert scrub is a bush on an 8-px lattice: a woody crown
  with five to seven twigs spoking out, thorns at their ends, in the cactus
  ramp's two lower shades on the pan's own sand. Short strokes in patches
  read as a green rash; the old 5x5 clumps as debris.
- **Hash scatter** — for *organic placement*: `hash01(x, y, salt)` gates
  grains, sparks, tufts. Grains come in 2-px clusters, **never lone pixels**
  (`quietGround`). A smell uses hash stipple, not Bayer — the ordered matrix
  reads as mechanical, wrong for organic haze.
- **Motif lattice** — for *stamped plants*: a coarse cell grid where each
  cell hash-decides whether it grows a motif (tuft, clump, sprout, cap) and
  jitters its anchor. The vegetation sprites are built this way: per-tile,
  hash-scattered motifs whose count and reach step with the growth stage.
- **Autotiled edges** — boundaries are *drawn shapes, not noise*: the
  higher-ranked terrain laps 1–3 px into its neighbour in scalloped runs with
  quarter-round corners (`resolveEdge`), deterministic and tile-anchored.
  **Shorelines are the exception** (`Grid.shoreAt`): where open water or
  shallows meet open ground, and where deep water meets the shallows round it,
  the tile mask is smoothed by a tent filter eight art-px wide -- read exactly
  per pixel, the filter being separable -- and cut at a threshold that wanders
  with world-position noise. Straight banks stay on the tile line and wander
  two or three pixels; every bend rounds, either way round; a brook that
  steps east-south-east-south is a smooth diagonal, and a pond is a pond. The
  scallop laps drew a tileset's edge, saw-teeth on four-pixel runs with
  right-angled bends, where a river wants banks. Rock, walls and pits in reach
  keep their own edges, which are drawn shapes of their own. The moving-water
  layer (§4) moves water only within its own water and fades out by dither
  against still water, so neither drags the outline back onto the grid.
- **Crack networks** — seams for baked ground (badland clay, flagstones):
  the crack colour is the ramp's own shadow shade — "soft creases, never hard
  black lines".

## 4. Light, depth and shadow

One sun, straight overhead-north. The grammar:

- **Below the ground, the light is the world's own.** A level under the
  surface is lit by `Climate`'s light field, baked into its ground
  (`LayerBaker.lightUnderground`): rock and unlit floor fall to 0.42 of their
  colour, and where light gets in -- a hole, a shaft or open air in the floor
  above, a ramp's mouth, a lit grating -- the floor is lit in **six flat
  steps**: a tight core (the field to the 4th power) over a faint wide pool
  (half the field's reach). Lit floor only loses its dark: **never brighter
  than the same ground on the surface**. Rock is not lit. Light is never
  painted white on the ground; the one exception is the **shaft** -- light in
  the air, not on the floor -- a column of vertical lines on alternate
  art-pixel columns rising north from an opening's north edge, over a faint
  haze. A shaft is **translucent and irregular**: it adds at most 0.3 toward
  white, so the rock reads through it; and every line has its **own foot**
  (landing up to 4 art-px either side of the opening's middle), its **own
  length** and its **own strength**, hashed per line. Anything a row of
  openings shares lines up into a ruled edge. Fungus beds and crystals **glow**
  the same way: they lift the dark on their own tile and a tile or two round
  it, with no colour (tinted glows read as coloured haze); rock does not
  catch it, but a crystal cluster is its own light. Ramps follow the field like
  floor, and an up ramp is an opening (its top always is). What the browser
  draws live over the bake follows the same rule: the moving water's marks
  darken by it (`flow.ts`, `lightMul`), and glints show only on lit water --
  a glint is light caught on water. Bodies are never darkened: a creature has
  to be visible first.
- **Magma is its own light.** It is the one ground the dark never takes:
  baked at full colour, a ramp from deep red to orange with a rare pale core
  (`MAGMA_CORE`), crossed by drifting plates of crust in basalt shades. It
  lights the field round it (`Climate.LIGHT_MAGMA`), so the floor beside it
  lifts by the same six steps as under a hole. Basalt is lightless hex
  columns, joints in its shadow shade; beside magma the joints glow ember.
  Magma and crystals are **alive** in the browser (`client/src/minerals.ts`),
  the moving water's way: magma churns by swirling the bake's own pixels (a
  repainted heat field got the mix of shades wrong and showed its hand-over),
  still at the bank, and bubbles -- a dome, a flash of the core, a dark ring;
  crystals glint now and then and single facets flare, in the spark colour on
  whole art-pixels. Still water (no river in or beside the tile) sways
  sideways by a pixel and now and then a ripple widens, flattened to the
  world's slant and lit north; the sway is sideways only, because a sway up
  or down laid the bake's dark scanline rows on its light ones. A baked pixel
  is matched by hue, never by exact colour: the scanline overlay darkens
  every other row of the bake.
  Magma meets the ground by the **shoreline rule** (`Grid.meltAt`), and
  inside the bank it **cools**: crust, then the dark shade, dithered over the
  first half of the way to full melt, as shallows ring deep water.
- **Glow lichen and salt** are the deep's quiet grounds. Lichen is lobed
  **rosettes** on the rock (threads are the fungus's; the two must not read
  as one bed), pale at the growing rim, and it glows fainter than a fungus
  bed. What grazing does to it rides on the sprite layer: scraped 2x2 scars
  of the cave stone's shadow shade, and fruit pixels on a crust left alone.
  Salt is a dried pan's crust in **polygons**, each ridge lit north and sunk
  south; it takes the dark like any rock.
- **Things that hang** from the ceiling of a level -- roots under the trees
  above -- fall **south** on the floor, the way a shaft rises north: a thing in
  the air seen at a slant. Each strand takes its own place, length and wander,
  lies on open floor only, casts a one-pixel shadow south-east, and is painted
  before the light, so the dark takes it like the rock round it.

- **Raised things**: screen-**north edge lit** (ramp highlight, or ×1.3
  shade), screen-**south edge sunk** (×0.65), long flanks rimmed slightly dark
  (×0.78). Walls add a face band where mass fronts open ground to the south,
  from 0.35 of the tile down (`Grid.WALL_FACE`; at 0.55 it was a sliver and a
  block read flat), and a cornice/base-shadow read (`wallDepth`). The top is
  lifted ×1.22 and the face sunk ×0.78 on top of that, so a mass stands off
  the ground round it, and one art-pixel of outline runs wherever the mass
  meets anything that is not more of it: the edge pixel ×0.62 after the
  lift, so the lift cannot wash it out (`Grid.WALL_OUTLINE`). A fixed
  near-black (the darkest shade ×0.5) read as a drawn line, too heavy. Walls take no
  lit north band: over the lifted top and the outline it read as a second
  rim on the side away from the face. Doors, crates and slabs reuse
  exactly this.
- **A face needs a drop to front.** The band is drawn where a mass stands
  *above* what is beside it, so a tile that arrives at the mass's own height
  gets none: an up ramp's head is where the climb lands, level with the rock,
  and a cliff drawn across it walls off the very tile the slope exists to
  reach. Its flanks are a different question and keep their faces — there the
  wall really does stand over ground below it.
- **Sunken things** (pits, shafts): a lit, *crumbling* north lip — a broken
  run of dashes with per-column depth, not a solid band — and thin dim edges
  with dithered dropouts elsewhere. A natural pit's **mouth takes the water
  treatment**: it ranks below everything in the autotiler, so the surrounding
  terrain overhangs it in scalloped, corner-rounded laps and a gorge's
  outline is a drawn shape, not a staircase of tile edges — ground breaks
  off over a drop, and nothing pours out of one. Shafts and catwalk gaps
  stay square: machine-cut openings are. In the sky a hole takes **no rim
  against rock that carries on down** (the world's border, a stack, the
  base of a higher table): there is no ground there to break off, only a
  sheer face carrying its own edge, and the lip along it drew every storey's
  border as a ledge. Past the world's edge is rock too, for the same reason:
  the border never fronts open ground, so it takes no face band there.
- **A down ramp is cut into the pit's outline, not stood in it.** Its sprite
  is a square, and the pit must not take that square from it. Where a ramp's
  side opens onto a pit, the pit's edge scallops on past the tile in the
  ramp's **own stone** at that point of the slope (`Grid.rampFlankAt`), the
  sprite's dark channel on that side is lifted to the body shade so no crease
  shows (`dropFlankPixel`), and the pit's rim runs along it as along any
  ground. At its **foot** the pit opens as wide as the ramp: the laps from the
  pit's sides start at nothing on the ramp's edge and deepen one art-px for
  every two away from it, and no corner rounds there.
- **A pit is a hole, not a picture of one.** Inside the lip, a hole with a
  level under it is one flat veil of **translucent black at
  `RenderFx.holeDepth` opacity** with real alpha beneath (`Grid.pitFloor`,
  `Grid.veilPixel`) — §4's own sanctioned shadow, doing what a pit does to
  the floor a storey down: showing all of it, darkly. At the default 0.7 the
  floor below reads through at 30% brightness, whole. The sky's openings are
  the one exception: seen from the level above the ground, the surface is open
  air away rather than rock away, so they veil lighter (`RenderFx.skyVeil`),
  and the veils of the storeys stack to a straight line: the ground reads at
  88% one storey up, 76% two up, 64% three up. A flat 0.35 a storey
  multiplied instead (65%, 42%, 27%) and from the top floor read as night.
  The drop still reads, because the tables stay fully lit and the lip and
  cliff carry the height. This replaced a hashed
  scatter of fully-open pixels among void ones, which showed the floor bright
  but only in specks — and specks read as noise ON the pit, not a view
  through it. A window is better dim than perforated: continuity is what
  makes the parallax slide legible. The alpha channel of a served chunk means
  exactly "you can see down here", so every other pass must cover its own
  tile completely. A pit with nothing under it — the lowest level's — is
  opaque void shade all the way, and reads bottomless because it is. Grate
  gaps and drop-shafts are small pits and take the identical treatment.
- **Water glints are live light.** The bake scatters a
  few fixed 2-px glints in each water's highlight; the web client adds the
  ones that come and go (`render.ts` `glintsFor`/`drawGlints`, from the
  server's per-tile water mask). Each kind sparkles its own way — shallows
  densest and quickest, open water sparser, a bog pool rare and slow with the
  water highlight as a sky reflection on black, mire rarer still — so the
  waters tell apart by motion as well as pattern. A glint is a 2-px dash on
  the art-pixel lattice in the ramp's highlight, a 4-px spark through the
  middle of its blink, fading in and out as whole blocks (the haze's idiom:
  pixelated structure, soft tint), and nothing is ever a new colour. Position, period and
  phase are hashed from world position; the phase runs on the simulation
  tick, never the wall clock. Drawn from 12 px a tile up only, where an
  art-pixel is at least a device pixel.
- **Moving water moves; still water never does.** The bake draws every water
  still -- `waterTop` has no directional strokes because from straight above
  still water has no profile to band -- and the web client moves only what a
  river laid (`client/src/flow.ts`, from `/api/world/flow/{z}`). Which way and
  how fast are **stored** by the river carver as it walks downhill
  (`World.setFlow`), never guessed from the water around a tile: a channel's
  upstream and downstream ends look the same, which is the belt lesson (§7).
  Three things move. *The drift* is the bake's own water pixels carried
  downstream -- a state re-composites the bake, never repaints it (§6) -- and
  because a texture shifted by a growing offset must jump back somewhere, two
  copies half a tile apart are mixed by **ordered dither**, each weighted to
  nothing as it resets: every pixel is one copy or the other, never a blend,
  and the loop shows no seam. Only pixels that are water in the bake move,
  judged by hue (the bake tints its ramps, so an exact match missed most of a
  river); a bank's laps stay exactly where the autotiler drew them. *The
  dashes* are short runs of the water's own base and highlight riding lanes
  downstream, fastest away from the banks, outrunning the drift: the texture
  says moving, the dashes say which way and how fast. *Whitewater* is the
  shallows ramp, densest where the river is roughest -- rapids, and a
  **cascade**, which takes the grammar for a drop: a lit lip, and past it the
  sunk band of deeper water below the step. Three speeds, one grammar (slow
  0.05, brook 0.12, rapids 0.4 art-px a tick), all on the sim tick; drawn
  under every body and plant, so a swimmer is never painted over; from 12 px
  a tile up only, like the glints. Where water changes level it carries
  a mark (`World.FLOW_FALL`, `FLOW_PLUNGE`). The **lip** of a fall breaks
  white along the edge it pours over, and the **sheet** is drawn into the drop
  ahead -- streaks running down fast in the water ramp, the shallows
  highlight on their leading ends, thinning by ordered dither with every
  art-pixel of fall until the pit veil's dark takes them, and only in lanes
  where water reaches the lip, so a fall is as wide as its river. A storey
  down, the **plunge pool** churns at its core in the shallows ramp and sends
  out ripple rings -- authored stamps, radius 4, 7 and 10, the newest in the
  highlight and the one before in the base -- one every eight ticks. Where
  rock stands under the lip (a table's edge always; a gorge's where its wall
  is rock) the pool's core says so (`FLOW_FACE`), and a fall from the north
  is seen from the foot too, since only a south face is drawn: the **face
  sheet** runs down the wall's face band over the pool -- whitewater on the
  cornice row, streaks falling in the water ramp, spray on the foot row --
  six art-px wide, a table's brook being one tile of water, its outer lanes
  dithered to half against the rock. And every river **rises** somewhere you
  can see (`World.FLOW_SPRING`, both marks at once on the tile it starts on):
  the **spring** is a sunk thing, so it takes the sunken grammar -- a throat
  in the water ramp's shadow, its north lip lit and crumbling, the rest of its
  rim boiling in the shallows ramp -- and it wells out in the plunge pool's two
  smaller rings at half the pool's beat. Not the pool's white churn: on a
  shallows brook that vanished, as the cascade bar did (§7); a spring reads by
  its dark.
- **What shows through a hole moves with its own depth.** The client draws the
  level below scaled about the screen centre by `parallaxFactor(scale)` =
  1 / (1 + scale / `PARALLAX_ZOOM`), with `PARALLAX_ZOOM` 500 and the scale in
  device px per tile: the projection of a plane one storey further from an eye
  at a fixed height, so the deeper floor recedes more the closer you zoom. Pan
  by *d* and the top layer moves *d* while the floor below moves 0.98*d* at the
  fit zoom (~9 px a tile), 0.94*d* at 30 and 0.83*d* at 100. `parallax=0` (the
  URL or the ⚙ dialog) pins the factor to 1: the floors below still show
  through every pit, they just stop sliding. That slide is the whole
  point of the transparency — it is what separates "there is a place down
  there" from "someone painted rock on the lid", and no amount of texture in a
  painted stand-in can produce it. Nothing dims the lower floor on the way up;
  the darkness a pit needs is already carried by the void-shade scatter around
  the openings. Two rules keep the stack whole. **Floors draw deepest first
  across the whole view**, never chunk by chunk: a deeper floor shrinks
  further toward the centre, so a chunk's deep floors reach past its seam and,
  drawn after the neighbour's upper floors, paint over their veils. And the
  view down is **ranged for its deepest floor**, not the top one: the screen's
  edge reaches further into the world the further down the floor, and where
  the chunks run out a low map shows through under a second veil.
- **Drop shadows**: one art-pixel south of the body, translucent black
  (~`alpha 110`), art-pixel-aligned blocks. Entities that stand (doors,
  shrubs, creatures) sit ON the ground because of this; nothing floats.
  A body that genuinely flies still casts — "nothing floats" means nothing is
  drawn without a shadow to sit against, not that nothing may leave the
  ground. It casts *further south* (the drone at eight art-pixels, clear of
  its own glyph), and the gap between body and shadow is the only cue that
  says the thing is airborne. Use the blocky oval below rather than a copy of
  the silhouette: a silhouette shadow fills the gaps that make a compact glyph
  legible, and pushed far enough to clear the body it stops reading as shadow
  and becomes a second dark object parked underneath.
- **Fog lies in banks.** Where it can stand is `Climate.fog`: humidity
  averaged over four tiles each way, so it rolls off the water onto the
  shore, cooler air fogging more, under the sky only. A slow noise drifts
  east across that field, and a bank is where the two pass a threshold, with
  an ordered-dither edge on whole art-pixels. A bank lifts everything under
  it 0.3 toward white, bodies and trees included, as a shaft does. Haze,
  wisps and every-other-row ground mist were tried beside it: haze was too
  faint to read, wisps too thin on a phone, mist read as stripes.
- **Sanctioned translucency** — exactly five: (1) drop/contact shadows as
  above; (2) the **blocky translucent oval** — an ellipse rasterised into
  art-pixel steps, each block *tinting* the ground (shrub shadows, hollows);
  (3) pheromone haze blocks (chunky art-pixels at low alpha — structure stays
  pixelated, only the tint is soft); (4) the **concealment veil** — every
  cover re-stamp (thicket canopy, reed stalks, duct lids, tall grass tips,
  scrub thorns, cotton-grass tufts) draws at a single
  global **25% translucency** (`VEIL_ALPHA = 0.75`, defined once in
  `GroundTextures` and mirrored in the web client's `render.ts`), so a veiled
  body always half-reads through its cover; (5) **air** — a light shaft,
  steam and fog lift what is under them toward white, never more than 0.3,
  on whole art-pixels. Smooth `fillOval`/`arc`/
  anti-aliased curves are **never** drawn into world art.

## 5. Entities

- **Machines** are authored stamps rather than procedural bodies, and where
  they have a heading they need one stamp per facing. Author a cardinal and a
  diagonal and derive the other six by **90-degree lattice rotations**, which
  are lossless on a square grid; a 45-degree rotation is not, and rasterising
  one is the computed-ring mistake again. Rotate the **silhouette only** and
  apply the light afterwards, in world space — the sun does not turn with the
  body, and a rotated copy of a pre-lit sprite is lit from underneath for half
  the compass. A run one art-pixel tall is its own north and south edge at
  once, so it stays mid rather than lit.

  Draw the diagonal **to the cardinal**, and check it in the *body's* axes
  rather than the screen's — length along the heading, width across it. Nothing
  else catches a mismatch: both stamps can be on the lattice, on the ramp, lit
  from the north and in the catalog while the machine visibly changes size as it
  turns, because "consistent with the other stamp" is not otherwise a rule. The
  trap is drawing a diagonal as a staircase of fixed vertical thickness, which
  is the obvious way and is wrong: `T` rows of thickness buys only `T/√2`
  measured across the body, and the shortfall compounds with every step of
  length. Features on a diagonal match by **weight, not depth**, for the same
  reason — a rank measured along a diagonal crosses a wider slice of the body,
  so a tail cap cut to the cardinal's depth comes out half again as large and
  reads as a bite taken out of the machine.
- **Material and light compose.** A stamp with more than one material says what
  each cell is *made of*; the run it sits in says which way that cell *faces the
  sun*. Resolve the two together when the stamp is baked, rather than laying
  materials down and shading over them afterwards. Markings are the exception
  that proves the rule: a hazard stripe is paint *on* a surface, not a surface,
  so it takes no shade — the ground painters do not shade theirs either.
- **Direction is carried by mass, not by an accent.** A lamp reads as "there is
  a lamp" long before it reads as "and therefore that end is the front". Put an
  asymmetry in the *silhouette* — the drone's rearmost rank is chassis iron —
  and let the accent confirm the reading rather than carry it. A one-art-pixel
  protrusion is not an asymmetry: it is invisible at the size the thing is
  actually seen, and gone entirely at map zoom.
- **Creatures** are `ProcCreature` organisms: procedural bodies on their own
  small art-pixel grid (radius `ph.r` art-px), palette derived from genome
  markers, 8 facings × 8 gait frames, plus shared **action envelopes**
  (squash/stretch/offset/tint/dissolve — lunge, hurt, eat, court, alarm,
  spawn, death). State changes are envelopes over the same body, never
  separate sprites.
- **The plans' outlines**: a grazer is a **pear** -- a broad rear, a narrower
  front lobe (`pear`) -- a scavenger a chain of
  segments, a hunter an oval behind **two claws** (`oval`), a parasite a
  **comma** -- a round head and a tapering, wagging tail (`head`). The hunter was
  a wedge, and a triangle read as an arrowhead, not an animal; the parasite was
  a disc, and a disc among ellipses read as a small grazer; the grazer was an
  ellipse 4.8 by 3.7 art-px, round enough that its heading did not read at all.
  All three were chosen
  from abstract sheets after organic ones (insects, amphibians) read as too
  detailed at a body's size: the outline names the role, the relief does the rest.
- **A body is carved, not inked.** Its plan is pressed into a relief and the
  relief is lit (`ProcCreature.relief`): height rises from the outline as a
  dome; a scavenger's segments are arched grooves of uneven pitch that fade
  toward the flanks, a hunter's claws are cut off at its front with a valley
  down its back, a parasite's head is a dome above a neck, and a grazer is the
  plain dome of its pear (a snail's shell over its rear read as a head, and the
  grazer seemed to walk backwards); the genome's core and pattern become a dimple, a bump or a keel
  groove. The sun is the world's (§4, overhead-north). The light picks a step
  on a **five-step ramp** -- deep, shade, base, lit, crest, all `shade` or
  `mixWhite` of the base so the neutral atlas re-tints exactly -- ordered-
  dithered between neighbours, with a mottle of hashed **two-pixel flecks**
  one step down, off the rim. Limbs, feelers and tails keep their dark shades.
  `TheCreaturesAreCarvedFromTheirRamp` pins the palette, the relief and the sun.
- **A clade is one plan in eight bodies.** The plan says what a creature eats;
  the third marker gene picks which of the plan's eight variants a lineage
  wears (`ProcCreature.VARIANT_NAMES`), and every variant is an **outline**
  difference — longer, broader, waisted, horned, hooked, forked — because
  outline is the only thing that survives being drawn at the size a creature
  is actually watched. A feature is a small disc **sized to `r`** and hung
  off the body's **own extent**, never off `r`: a horn on a big body that is
  the same one pixel as on a small one is a speck, and a feeler pinned to `r`
  lands inside a long body and vanishes. Reach is budgeted by the smallest
  body's atlas cell (r + 2.4 art-px), and `EveryBodyStaysInItsCell` pins it.
- **Corpses** keep the body and lose the colour (saturation stripped by
  luminance, then a dark drain) — what died and how big stays readable.
- **Furniture** (doors, switches, nests) is built from tile-ramp materials on
  the 12-px grid, obeys the raised grammar, and its *state* is drawn state:
  leaves slide, plates sink, lamps light. Machinery signals with the signal
  colours; wiring is shown (lamp trails), not implied.
- **Large flora** -- trees and big shrubs (`client/src/flora.ts`, placed by
  `Worlds.plantFlora`) -- is authored parts placed by hand: leaf clumps, cone
  tiers, trap lobes, split leaves, arranged differently per layout and mirrored,
  never one stamp turned round a centre. It stands at the world's angle: the
  crown lifted by the plant's height (four art-px for a broadleaf, at 1.5 tiles
  across), a short band of shade under its south edge, a trunk stub, and the
  §4 shadow on the ground at the foot -- heavier (0.5) and a size larger, a
  pixel south. The light is the **tile vegetation's grammar**, applied after
  any flip: **no outline**, a plant told from the ground by value; a five-step
  ramp off the ground's own (deep, shade, base, lit, and a crest in the
  meadow's blade-tip highlight); a **crown is one mass** -- its clumps'
  silhouette with the notches closed, lit crest, body, sunk underside like a
  cactus, keeping only its front clumps' crests and the crevice above each, so
  it reads as two or three lobes the way the thicket's caps do; tiers and
  leaves keep their parts, each lit on its own, a part further back a step
  down, the crevice where a nearer one covers it in the ramp's deep, never a
  near-black. A signature colour stays itself however far back (a trap's red;
  dark, it reads as withered). It draws over the creatures, and at the veil's
  translucency (§4) while one is under the
  crown. Natural, never cartoon: no teeth, no throat, no faces. It grows in
  **four stages** -- seedling, sapling, young, mature -- and each younger stage
  is its own smaller arrangement of the same stamps (fewer clumps, a lower
  tier count, one trap, a single uncut leaf), never the grown plant scaled
  down: scaling falls off the lattice and thins the outline to nothing. A
  sapling's trunk stands proud of its crown, so it reads as a young tree and
  not a shrub; a seedling is a sprout, no lift and no trunk.
- **Items** are compact glyphs with a shadow, a body, and one readable
  identity feature (leaf, braces, spikes).
- **Authored beats computed.** Small fixtures and glyphs are hand-drawn
  stamps (a string-array sprite in the painter), not geometry rasterised by
  distance tests — a computed ring of blocks is on-lattice and ramp-coloured
  and *still* reads as lumpy math, because pixel art is symmetric runs and a
  deliberate outline. Procedural texture is for *fields* (ground, patterns);
  discrete objects get drawn.

### Overlays and dialogues: the scan idiom
What the viewer draws *over* the world about a body -- the inspector's body
tab, the entity card's thumbnail -- is not world art and does not pretend to
be: it is an instrument reading, and it wears the **scan idiom**. A cell grid
(96×48 at four device pixels a cell for a panel, 48×24 at three for a card),
the panel's own dark fill with a faint eight-cell grid and one dithered scan
band, the body as a blob outline in the crystal glint with a single dithered
halo ring outside it, organs as gauges that fill from the bottom with a bright
edge and a solid dim fill, and callouts as cell-run leaders from the skin
outward to monospace labels in the margin. The colours are the world's ramps
and accents, each organ a {bright, dim} pair; the glow is one bright cell and
one dim cell, never a blur; and the drawing is a pure function of the body
plan and the five books, so the same creature in the same state is the same
picture. `client/src/bodyScan.ts` is the painter, `/sprites` shows every
plan and a grazer through a day, and `TheBodyScanIsPaintedFromRamps` holds
the file to its palette. What was rejected on the way: dithered organ fills
(speckle at four pixels), a checkered fat band (busier than the organ it
framed), organs touching the wall (growths), and a blurred vector pixelated
afterwards (mud).

## 6. The two renderers

The **Java renderer is the visual source of truth**. It bakes the ground
layers and creature atlases the web serves, and draws scenario captures.
The web client repaints what it must live (furniture glyphs, overlays,
corpse/rim bakes) in a deliberately simpler idiom — but that idiom follows
the same rules where it counts: art-pixel blocks over smooth curves, ramp
colours over invented ones, dither over alpha washes. The ground bake is a
pure function of tile type — one look per meaning, no live state frozen in —
and live state rides above it in the client's own layers: vegetation as the
five-stage sprite stamps, concealment by **re-compositing the bake's own
pixels** (the cover tile's pixels through the ported gap mask), so every
ground pixel shown is one the Java renderer authored.

**`/sprites` is the catalog of record for the web view.** Everything the
client draws into the world must have an entry there, rendered by the *same
code path* the live view runs (the exported painters and compositors —
`drawDoor`, `veilTile`, `ditherTile`, the atlas bakes), with the Java bake
beside it wherever a Java twin exists. A client visual with no catalog entry
is a review failure; a divergence visible on the page is a bug report.

**The two renderers cannot share a literal**, so nothing holds them together
except a test that says so. Assert one against the other — the scenario guarding
the drone reads the client's stamp strings and compares them to the Java
painter's — because "somebody remembered to edit both" is not a mechanism, and
the drone is the entity that proves it: for weeks the client drew a sentinel the
Java renderer had never heard of, and nothing said a word. Where the shading
rule exists in only one language, compare the authored silhouettes; silhouette
drift is the failure that actually happens.

Note too that `SnapshotRenderer` draws its **own diagnostic glyphs** — heading
arrows, carry links — rather than going through the painters, so a scenario shot
is not a picture of entity art and never was. `EntityShot` is the tool that is:
it builds a real `World` and `View` and calls `renderWorld`, the same entry
point the live application uses, so it exercises the painter **dispatch** as
well as the painter — which matters, because the dispatch is where the drone was
missing, and a harness calling the painter directly would have drawn a perfect
drone while the renderer drew none.

```
EntityShot out.png --focus StewardDrone --sweep --ticks 3000 --span 12000
```

`--sweep` keeps one frame per heading the body is actually seen in. It reports
how many of the eight it got and never invents the rest: a drone that spends the
first few thousand ticks berthed returns a strip of one, which is the truth
about that run rather than a gap in the art.

## 7. Case law — how these rules were learned

Every rule above that reads like an opinion was paid for by a visual bug.
The precedents, so nobody pays twice:

- **The depletion wash** — grazing depletion was first drawn as a translucent
  brown alpha wash in 3×3-art-pixel blocks, Bayer-indexed per tile. Three
  violations in one: invented in-between colours, cells coarser than the art
  grid, and a dither out of phase with the bake's own. The lasting lesson:
  *a state is drawn art, not a tint* — the fix baked a fully-grazed twin and
  dithered between the two bakes per art-pixel; today the same principle is
  served by the five-stage vegetation sprites stamped over a ground bake that
  carries no vegetation at all. Either way, every pixel shown is one a
  renderer authored, never a wash.
- **The corpse grey square** — the client's corpse bake filled the whole atlas
  cell with grey in `'saturation'` mode, assuming the blend would clip to the
  sprite. Blend modes composite source-over: everywhere the cell was
  transparent turned opaque grey, and every corpse stamped a grey tile.
  Rule: blend modes are not clips — re-clip to the silhouette
  (`destination-in`) after any whole-canvas pass. Corollary: `/sprites` exists
  so a bug like this is on display the day it ships.
- **The smooth nest ring** — the first client nest was stroked, dashed arcs;
  the Java hollow a `fillOval`; the ring blocks art-pixel-*sized* but placed
  off-lattice by continuous angles; the raised ring unshaded. Four checklist
  failures in one fixture — the checklist works, walk it.
- **The computed nest ring** — the second attempt rasterised a distance-tested
  ring of lattice blocks: on-grid, ramp-coloured, and still lumpy math.
  That is where "authored beats computed" (§5) comes from: procedural
  belongs to fields, discrete objects are drawn stamps.
- **The overlap seams** — the stamp's translucent hollow cells were sized
  `ceil(step)` on fractional spacing, so neighbours overlapped and the
  double-tinted overlaps read as grid lines. Rule: translucent cells tile
  **edge-exact** — each block's extent computed from its neighbour's rounded
  edge, never a rounded-up box.
- **The straw at one-in-five** — the first nest ring hash-gated its straw
  accent at ~20% of ring pixels, and the accent started reading as texture.
  Accents are rare or they are ramp colours (§2); the stamp keeps exactly two.
- **The wash canopy** — the web client's thicket concealment was a translucent
  green wash: three invented alpha tones blobbed over every cover tile, while
  the Java pass re-stamps the tile's *own baked pixels* through a clustered
  gap mask (invisible where nothing is beneath). Nobody noticed for months
  because the canopy had no catalog entry. Two rules came out of it: a state
  overlay re-composites the bake, never repaints it (§6) — and `/sprites` is
  the catalog of record, so a client visual without an entry drawn by its own
  live code path does not merge.

- **The bed that drew its own crop** — the cave fungus ground stamped mushroom
  caps at the tile's ideal density, putting 16% of every fungus tile in the ramp
  highlight, the brightest colour in the caves. The caps that carry the real
  number are the vegetation sprite layer's, stamped on top, and they were
  landing on a tile that already looked fully stocked — so the whole 1..5 growth
  range read identically and the food signal was gone. The ground layer is baked
  once and cannot know live state; drawing the live layer's subject at a
  constant is drawing a lie, and a bright one drowns the truth painted over it.
  Rule: **a ground says what a tile is, at the quietest reading that still says
  it** — the mat, not the mushrooms; the sward's potential, not the standing
  crop. Where two layers describe the same thing, the static one yields
  contrast to the live one. The bed is now a mycelium mat (§3's crack network
  read positive) whose highlight is punctate at 3%, and
  `TheFungusBedLeavesRoomForItsCrop` pins the number because a screenshot cannot
  tell 16% from 3%.

- **The palette from nowhere** — that same mushroom sprite wore six colours
  found in no ramp in the project, under a comment asserting they were "in the
  ground bake's key". They were not, and nothing caught it for as long as the
  sprite existed: an invented palette is invisible precisely because it looks
  fine on its own. Grep before you write a hex literal, and grep the comment
  too — a claim about where a colour came from is worth exactly as much as a
  claim about anything else in a comment. The cap is now the bloom red the rest
  of the world's flora-food wears, promoted by deriving its missing shade off
  the accent (§2); the stem and button come off the sand ramp, and
  `TheMushroomIsPaintedFromRamps` holds the client file to it because Java
  cannot read `render.ts` and nothing else links the two.

- **Open cover keeps, closed cover drops** — a concealment veil names the
  baked pixels it re-stamps, and which way it names them is not a coding
  taste. Closed cover (a thicket) is a canopy with holes: the veil
  says *drop the ground colour* and everything else comes through. Open cover
  (a reed bed, tall grass, desert scrub, cotton grass) is mostly ground with things
  standing in it: the same drop rule would re-stamp the whole tile and turn an
  open sward into a solid lid, so the veil says *keep these exact marks* — the
  lit blade tip, the two thorn shades, the reed stalks and cattail heads, the
  reed stems and cream seed heads of the cotton-grass tufts — and the body
  reads between them. The consequence is that an
  open-cover painter must keep emitting its kept colour, because that colour
  IS the cover; a scenario pins it (`TheTallAndTheDryAreOpenCover`,
  `TheBogIsPaintedFromTheWetGroundItHas`),
  since dropping it would leave a body standing in tall grass with nothing
  drawn over it and no other check would notice.

- **The rotated sentinel** — the drone's first glyph was polygons rotated by
  `ctx.rotate()` in three invented greys, with an anti-aliased `arc` for its
  eye, no shading at all, sized from the body radius rather than the tile
  grid, no Java twin, and no catalog entry. Six checklist failures, and it
  passed CI and shipped, because not one of them is mechanically checkable.
  Two lessons, and the second is the load-bearing one. Scenarios asserting
  over the resolved stamp data — every cell a sanctioned mark, one accent, all
  headings lit from the north — put the checklist on the gate cheaply, and the
  first one written found a case nobody had considered. And the real cause was
  never the code: the guide simply was not read before the art was drawn, and
  a glyph iterated to "looks good" against screenshots will satisfy an eye
  while breaking every rule on this page.
- **Judging one draft at a time** — three sentinel silhouettes were drawn,
  screenshotted and rejected in sequence before six candidates on a single
  sheet settled the shape in one pass. Pixel art cannot be judged by reading
  it, and it can barely be judged in isolation: when a shape is not working,
  the next move is a comparison sheet, not another guess. Put every heading, a
  zoom ladder, and two different grounds on it — most failures are invisible
  at one size on one background.
- **The seam that took three tries** — a ramp is a cut in the rock, and made
  it look like one three separate times before it was. A wall is drawn by
  **two systems that must agree**: its MASS comes from the tile sprite chosen
  by the tilecode (`isConnectedStatic` → `ProcTiles.buildWall`), and its
  LIGHTING — face band, cornice, base shadow — is decided independently in the
  ground pixel pass (`isWallish` → `wallDepth`). Teaching only the first that
  a ramp is rock left the second still drawing a cliff across the ramp's head,
  and the screen did not move. The rules that fell out:
  *(a)* when two tiles are one mass, **both** must say so — a boundary drawn
  from either side is a boundary, and one drawn from both is a doubled seam;
  *(b)* a query like `isWallish(nx, ny)` that answers for a neighbour **alone**
  cannot express "this counts as rock *to you*" — anything gating on a
  neighbour's material has to know who is asking; and *(c)* the tests written
  along the way passed every time while the picture stayed wrong, because each
  pinned the path already thought of. **A render fix is not verified until the
  render is looked at** — bake the actual scene and compare it side by side.
  (An image diff will not do it either: the film grain moves a third of every
  tile in the map between any two renders, so the diff reports everything
  changed. Compare the picture, or assert on the data the art is chosen by.)
- **The stretching diagonal** — the drone's cardinal and diagonal stamps were
  each drawn until they looked right on their own, and never against each other.
  Measured in the body's own axes the cardinal hull ran 10 art-pixels by 5 and
  the diagonal 13.7 by 3.8, so turning forty-five degrees made the machine a
  third longer and a quarter thinner, then swelled it back on the next bucket.
  Every existing rule passed: both were on the lattice, drawn from the ramp, lit
  from the north, catalogued. What was missing was any rule saying the facings
  must agree with *each other*, and the fix was to measure — the numbers were
  obvious the moment anyone computed them, and invisible for as long as nobody
  did. Where a shape exists in more than one orientation, the comparison is the
  test.
- **The second eye** — the drone's tail was given a warm vent ember to sell it
  as running machinery. It was the best-sounding idea of that session and the
  worst on screen: against the red lamp at the head, an orange pixel at the tail
  is indistinguishable at a glance, so the body read as having two eyes and
  stopped saying which way it faced. An accent that duplicates another accent's
  job does not add detail, it destroys the reading the first one was carrying.
  Hence "one accent to a body" (§2) — and the general form, that a second cue
  for something already cued is a cue competing, not reinforcing.
- **The threshold that fought geometry** — a scenario written to pin the
  stretching diagonal asserted the two hulls were within ten lattice cells of
  each other. It failed on art that was correct, so it was loosened to a ratio;
  the ratio then failed on the *loader*, in the opposite direction, and the
  second failure is the instructive one. **Cell count is not a cross-orientation
  measure of shape at all.** Rasterised at forty-five degrees the same form can
  gain cells or lose them depending only on how its edges fall on the lattice —
  measured here, half-extents 5.0×1.5 come out at 1.12 of the axis-aligned
  count, 5.0×2.5 at 0.96, 4.0×4.0 at 0.75 and 6.0×1.0 at 0.64. Not even
  monotonic. The first fix reasoned from one shape and wrote the conclusion down
  as though it were general, which is the same mistake as the original threshold
  wearing a better disguise.
  What survives is: compare **extents**, in the body's own axes, and test
  hollowness *directly* — assert the hull encloses no empty cell — rather than
  inferring it from an area that the lattice is free to change. Three rules out
  of it. **A threshold you chose yourself is a hypothesis**: when correct art
  fails it, fix the premise, do not bend the art. **A fix derived from one
  example is also a hypothesis** — the loosened ratio was as invented as the
  number it replaced. And **run a new assertion against the OLD art before
  trusting it**: an assertion that has never failed has not been shown to be
  capable of failing.

- **The pits that were holes in the picture** — pit interiors were drawn by
  *skipping* the see-through art-pixels: leave them unpainted and the level
  below, composited underneath, shows through with its parallax. True in the
  desktop renderer. False in the one thing anyone looks at — the served chunks
  are **one opaque level each**, so every skipped pixel stayed the black the
  image was cleared to. Measured on the surface bake: 55% of every pit, plus a
  third of every catwalk grate, was pure `#000000`, a colour that is in no
  ramp. Two rules: *(a)* **a render trick that depends on what is underneath
  is a bet on the compositor**, and there are two compositors here (§6) — the
  bake can only draw what it can look up itself, so a pit reads the tile one
  level down and paints it; and *(b)* when the fix was first written as a
  Bayer threshold it laid a **regular halftone across the hole** that read as
  a wire mesh, and rewriting it as an alpha blend traded that for invented
  in-between colours (§2). The scatter is neither a gradient nor a wash — it
  is broken sight of something far away, and the grammar for that is a
  **hash** (§3). Reaching for the wrong one of the three is the whole bug.
  *Coda*: painting the floor below into those pixels was the right fix for a
  format that could not do better, and the wrong end state. The material was
  correct and the place was not — the same rock sat in the same spot however
  the camera moved, which is a texture of a pit rather than a view down one.
  Giving the chunks an alpha channel let the client put the **real** level
  under the hole and move it with its own parallax, and the whole illusion
  arrived with it. **When a stand-in is convincing but static, ask what it is
  standing in for**: the answer is usually cheaper than it looks, because the
  thing itself was already rendered somewhere.
- **The bake that was tested on the wrong renderer** — the test written to pin
  all of the above baked its levels through `renderLevelImage`, and passed. It
  was asserting on the DESKTOP renderer's layers, which composite every level
  into one picture, so a pit there is filled by the floor below and can never
  be see-through; what the server actually slices and serves is
  `bakeLevelImage`. The test only failed once the pits were genuinely
  transparent — because the path it watched had never had them. §6 says the
  Java renderer is the source of truth, and that is still true, but **"the Java
  renderer" is not one function**: check which entry point the server calls
  before asserting on it, or the test pins a picture nobody is shown. Exactly
  the bug it was written to catch, one level up.
- **Grass from the wrong level, the second time** — the caves wore the meadow's
  grass again, years of comments later, and nothing about the art was wrong:
  the server's grid for the deep level was 311 fungus tiles and no grass, the
  bake had none, and a fresh client drew none. It took **cycling** levels to
  show. The GPU layer cache re-uploads a texture only when its *revision*
  changes, but the vegetation layer rebuilds its chunk canvases and restarts
  their revisions on every level change — so chunk `veg:37` was revision 1 on
  the surface and revision 1 again underground, and the GPU kept showing the
  meadow. The rule: **a cache keyed on a number the caller manages is only as
  correct as the caller's discipline**, and discipline is invisible in a
  screenshot. The fix moved the invariant inside the cache — it now compares
  the source object's identity as well, so "a different canvas that happens to
  reuse the key" can never be mistaken for "same canvas, unchanged". Note also
  what made this findable: the sprite layer and the bake were separated by
  measurement (turning the layer off changed nothing), which ruled out three
  quarters of the code before any of it was read.
- **The belt that could only point two ways** — a conveyor's art asked whether
  the tiles north and south were also belts, and drew along whichever axis
  answered. That reads like the autotiling the rails and the pipe gallery use,
  and it is not: a **track is the same run travelled either way**, so its shape
  really is a fact about its neighbours, but a **belt has a near end and a far
  end**, and no arrangement of surrounding tiles can say which is which. The
  neighbour test could name two axes; a belt needs four directions. So every
  belt laid along a row pointed west and every belt down a column pointed
  north — not as a decision, but because that is the way the arithmetic fell
  out, and nobody could have turned one around. The rule: **autotile what the
  neighbours genuinely determine; store what they cannot.** A shape is
  neighbours' business, a heading is the builder's, and the tile carries it —
  the same reason `rampUphill` is stored rather than guessed. Two tells that a
  guess is standing in for a fact: the catalog can only show half the cases
  (`/tiles` listed "east-west" and "north-south" because those were the only
  two pictures that existed), and no caller anywhere can express the other
  half. Note the near miss in the diagnosis, too — reaching for the rail's
  four-bit mask because the belt "looked like" a rail. The mask would have
  bought elbows and tees for a machine whose actual defect was that it could
  not say which way it ran.
- **The sky that baked the world into itself** — a level of open air above the
  ground came out a near-black sheet. Nothing was wrong with the air: the tiles
  were `VOID`, and `VOID` is drawn by drawing nothing, which is exactly the
  distinction it carries. **A pit is an opening cut in a floor, so it has a rim
  and a shaded throat; open air was never a floor, so it has no edge of its
  own** — what bounds it is the spire standing in it. What was wrong was
  underneath. `World.render` composites the WHOLE stack, every floor drawn
  bottom-up with a 59% black scrim after each one below the camera, because
  that is what the desktop view is. The served chunks are not that: a chunk is
  one level, its alpha means "you can see down here" and nothing else, and the
  client draws the floor below at its own parallax. Baking the composite in
  handed the client a second, unparallaxed copy to draw its own copy over.
  That survived for as long as every level's own art was opaque — the stack was
  painted over, and showed only through pits, where the pit's own 70% veil hid
  it. Open air is what made it visible: with almost nothing painted over, three
  scrims came through at `1-(1-150/255)³` = **alpha 237**. The rule: **when a
  level is a layer in a composite somewhere else, bake it alone.** And note
  what let it ship — the bake test asked for `alpha < 255`, which 237 satisfies.
  A test for "see-through" must ask for *actually* see-through; "not fully
  opaque" is a different and much weaker claim, and a 93% black sheet meets it.
  *Coda*: the sky is no longer open air. It is finished as holes — the next
  entry — and `VOID` survives as what the builder thinks in, never as what a
  viewer is served. The rule stands for any level that does keep open air.
- **The mesa fenced in masonry** — a mesa's table ended in a ring of the
  rock-wall tile, one thick, and the wall art draws a one-thick ring as a
  capped masonry wall: every plateau in the sky looked walled in, where it
  should have looked like ground breaking off over a drop. Removing the ring
  left the table meeting open air with no edge at all, because open air is
  drawn by drawing nothing and so draws no lip. The edge a cliff needs was
  already in the system, belonging to the pit: the land ranks above a hole in
  the autotiler and overhangs it in scalloped laps (§4). So the sky is **one
  big hole**, and the floor below shows through it under the pit veil. That
  dims the whole view down from up there to 30%, and it is kept on purpose:
  from a mesa the world below *should* read as far away, and the parallax
  slide still says it is a real place. The first cut made the rim a ring of
  holes too, and it looked right and was a trap: under the rim was the hill's
  own rock, and a hole over rock is a fall onto nothing — 114 of 121 bodies
  that climbed a mesa died of it. The real error was older than the art. The
  rim existed because the sky was a *second opinion* about the land's height,
  a summit threshold just off the ground's own, and every place the two
  opinions disagreed needed a tile to paper over it. **Rock a storey tall has
  a top**: over every tile of surface rock the sky is floor, nowhere else is
  it anything but a hole, and the table's edge stands exactly over the
  cliff's foot. Two things fell out. A drop is also a fact a body senses: a
  hole reads on the hazard channel and open air never did, so the cliff is one
  a creature can see coming. And when a boundary looks wrong, look first for
  whether the thing on either side of it is the same fact stated twice —
  the masonry was a symptom of two elevations, and the cliff took no new art
  at all.
- **The placeholder that stayed** — each level's low map, one small picture of
  the whole floor, was made a JPEG to land fast, and JPEG has no alpha: a pit
  was painted as its veil over the page background, a loss accepted because
  it lasted "the second before its chunk lands". The same week, chunks came to
  be fetched at near zoom only — and the zoom a world opens at is not near. So
  at fit zoom the low map *was* the ground for as long as anyone looked, and
  the view down went nowhere: the sky was a black sheet with the plateaus on
  it, every pit on the surface a veil over nothing. Neither change was wrong
  alone, and each commit said so in its message. The rule: **a stand-in is
  judged by the longest anyone will look at it, not the shortest**, and when a
  change makes something last longer, what it stood in for must be asked
  again. The low map now ships its alpha as a small greyscale PNG beside the
  JPEG, and the view down is drawn from the floors' own low maps wherever no
  chunk is there to give a sharper one.
- **The floor that made every body one size** — zooming out, the parasites
  did not get smaller; they seemed to grow against their hosts. Nothing drew
  a parasite differently. Every body went through one line, `r = max(3.5,
  size × zoom)`, and the floor was the whole story: it was put there so a
  distant body never vanishes into the ground, and at 3.5 device pixels it
  **binds the smallest bodies first**. A 5 px parasite pinned below 45 px per
  tile, a 12 px grazer below 19, a 17 px host below 13 — and a fitted world sits
  at about 9. So across the entire band the world is actually watched at,
  every creature was one size, only the tiles scaled, and a parasite held at 7
  px while its host shrank from 24 px down to meet it: measured, the ratio of
  drawn to true radius ran 1.9 for the parasite and 1.0 for the host at 24 px
  per tile, 4.5 against 2.5 at 10. The sizes are the one thing the bodies are
  meant to show at a glance — which one is bigger is what the hunt, the latch
  and the grip are all decided on — and a floor that flattens them lies about
  exactly that. The rule: **a visibility floor sits barely above vanishing,
  and is checked against the smallest body in the world, not the typical
  one.** Lowered to 1.5 px (a dot's side to 2), the same measurement read 1.0
  for every role from 24 px per tile up and still held the parasite below 19 —
  so the floor went altogether. **A body's drawn radius is its true radius
  times the zoom, at every zoom, in both tiers**: a creature scales exactly as
  the tiles under it do, and what a 5 px body is at 9 px per tile is under a
  pixel, which is the picture. Note what made this findable in one
  pass rather than by staring: spy on the stamp itself — the atlas draw's
  destination box IS the drawn radius — map it back to world space, and print
  drawn over true per role at each zoom. A ratio above 1 is a floor, wherever
  it hides.

- **The lip that vanished on a brook** -- a cascade was first drawn as the
  exploration sheet drew it, a whitewater bar across the channel in the
  shallows highlight, and on the sheet's deep blue river it read at once. The
  world's rivers are mostly one-tile brooks the shore pass lays as shallows,
  whose own bake is already that highlight: the bar drew, and the
  `flow=0` comparison counted its pixels, and nobody could see it. The fix
  was §4's drop grammar, which the bar had skipped -- a lit lip *and* the sunk
  band past it, a ramp deeper -- because a step is a change in height, and
  height reads by its shadow, not its highlight. **Judge a mark on the ground
  it will actually sit on**, not the one the sheet was drawn over: a sheet
  is a hypothesis about the world, and the world had less contrast to give.
- **The clade that was one body in a dozen greens** — every clade had a body
  plan, and within the plan a lineage could differ by leg count and a
  one-pixel mark. Both were there, both were heritable, and neither read at
  the size a creature is watched: a herd of grazers was one shape in a dozen
  colours, and the ask was for eight bodies a clade. The first attempt drew
  the new features — horns, hooks, pincers — as single limb-dark pixels, the
  way the tail and the feelers already were, and on the comparison sheet they
  vanished into the ambient shadow at every radius. The rule: **a variant is
  an outline, and a feature is part of the body** — it joins the silhouette
  before the light is applied, is a small disc sized to `r` rather than a
  pixel, and hangs off the body's own extent. What made the fix a single pass
  was the sheet itself: thirty-two bodies at three radii on two grounds in one
  image, so the eight that did not read were obvious at a glance. And note
  the constraint that shaped everything: the atlas cell. The smallest body had
  one art-pixel of room past its outline before it drew into the next frame
  of the sheet, so the art radius came down from 0.22 to 0.18 of the cell —
  in both renderers, together — and a test now draws every body at every
  heading into a three-by-three of cells and asserts the neighbours are empty.
  The pincered scavenger failed it on the diagonals alone: a corner's reach
  is its radial distance, and every cardinal heading had passed.
- **The seam only parallax could see** — seen from the top storey, a bright
  line ran down one chunk seam, then (once that was fixed) a dark band down the
  side of the screen, and the bottom of the map was a stack of ledges. Every
  chunk, low map and alpha mask checked out clean on its own. What found it
  was a toggle: with `parallax=0` all three vanished, so the fault was in how
  the floors were stacked, not in any one picture. Dumping the rects the
  below-pass drew showed the rest: a chunk's own z0..z4 drawn as one stack
  before its neighbour's, so the neighbour's deep floors landed on top of this
  chunk's upper veils for three pixels; and a chunk range taken from the top
  floor's view, so the floors below ran out of chunks short of the screen's
  edge. The ledges were not parallax at all but a bake fault that parallax
  multiplied: the world's edge read as open ground, so the border on every
  floor drew a cliff face over nothing, each at its own depth. Two lessons:
  **turn the depth cue off before reading the pictures** — a flag that
  removes the effect splits "wrong layer" from "wrong stacking" in one
  screenshot; and **a fault on every floor is one fault**: the same bad edge
  repeated at five parallax depths looks like a feature of the projection.
- **The pier in the drop** — every climb onto a table is a down ramp at the
  table's edge, and the pit beside it kept the ramp tile's straight sides and
  square corners while the table round it scalloped: a square pier sticking
  out of each drop. The first fix lapped the table's own ground (its uphill
  neighbour's class) along the ramp's sides, and stuck a ribbon of grass to
  the stone. The second lapped in the ramp's channel shade, which near the foot
  is the void's near-black and drew a black outline darker than the veil it
  sat on. What held was the ramp's own body shade, with the sprite's channel
  on that side lifted to match. Then the foot turned up the opposite fault:
  the pit's side laps pinched its mouth narrower than the ramp coming down
  into it, a step at every descent, fixed by tapering the laps from nothing at
  the ramp's edge. **The material that carries an outline on is the one on
  the near side of it**, and **check both ends of a transition** -- the side
  that was fixed made the end that was left alone the odd one out.
- **The forest that took six sheets** -- trees and big shrubs were drawn on
  comparison sheets before any code, and every sheet was a rule. On bare
  ground the crowns were twice the size they should be and steeper than every
  wall: only composited into a live capture, a wall and a creature in frame,
  did size and angle read, and the trees came down to 1.5 tiles at a lift of
  four art-px. Without an outline the dark crowns vanished into meadow. A
  conifer drawn as a disc was what straight down looks like, and this view is
  not; drawn as a tall tree it was steeper than the walls; a cone of tiers
  between the two is the answer. The flytrap was a trap stamp turned round a
  centre and read as a red cross, then a star, then (with cream bristles) lace;
  given jaws and teeth it read as an animal; it reads as a plant once its traps
  are placed by hand at different sizes and angles, one shut, red faces on a
  hinge and a fringe of fine pale cilia. The monstera, eight turned leaves, was
  a square; with speckle its slits vanished; in one green its leaves fused --
  depth between parts, a step down the ladder further back and a shadow line
  where a nearer leaf lies over one behind, is what separated them. Two
  lessons over all of it: **judge art in the world, not on a swatch**, and
  **organic is placed, not rotated** -- symmetry is what a symbol has.

- **The outline that pasted the forest on** -- the trees shipped with a
  selective near-black outline, the comparison sheets' answer to crowns
  vanishing into meadow. In the world it was the only outlined thing among
  tiles drawn without one, and it read as stickers on the ground. Redrawn in
  the grass's own grammar they melted into it; the contrast came back not from
  a line but from value -- a crest in the meadow's brightest green, a sunk
  underside, a heavier shadow -- and from abstraction: a crown as one mass with
  a few lobes, not a dozen leaves. **Match the grammar of what a thing stands
  in**, and when it then disappears, widen its values before reaching for an
  edge.
- **The creatures drawn at their own pixel size** -- the specimens were
  designed at 4 to 6 screen px an art-pixel and placed in a world drawn at 8,
  each body at a scale of its own, and the scene looked wrong before anyone
  could say why: mixed pixel fidelity. The three cures were weighed in one
  sheet -- half the world's pixel for everything, the world's pixel at twice
  the size, the world's pixel at true size -- and the last was chosen, at the
  price of 1 to 7 art-px bodies: so every form was redrawn per size class to
  keep one mark at that size. On the way, hand-drawn animals read as comical,
  today's blobs relit read as the old blobs, and arrows and crescents read as
  icons; what held were specimens -- beads, pores, keels, plates, threads.
  **One pixel size on screen**, and when that makes a thing tiny, draw it
  small rather than shrink it.
- **The specimens that could not be seen** -- the specimens shipped, on the
  world's grid at true size and then at twice the fidelity at the closest zoom,
  and in the live world they lost to the bodies they replaced: 3 to 7 art-px
  of bead or pore on busy ground does not carry, where the procedural bodies --
  coarser in idea, finer in pixel, a clear outline with legs and feelers --
  are picked out at a glance. They were reverted to the `ProcCreature` bodies.
  The lesson is the order of the constraints: **a creature has to be visible
  first**; pixel consistency is worth a lot, and not that. The specimen
  sheets are the record if the question is asked again with a way round it --
  drawing bodies larger than true size, which this world has so far refused.
- **The light that looked solid** -- underground light went through soft
  dithered pools (read as speckle), hard banded columns (read as a solid
  object on the floor), warm lamps with stepped rings (read as fire) and
  coloured halos before it settled. What made light read as light was
  ADDING it to the paint rather than painting over it, so the floor's own
  texture shows through; what kept it clean was six flat steps rather than
  dither. Then two corrections from looking at it in the world: lit ground
  brighter than the surface is wrong (only the shaft, light in the air, may
  add white); and every value a shaft's lines shared drew a straight line
  across the floor -- one length ended them on one horizontal at the top, one
  foot landed them on one horizontal at the bottom, and one strength made the
  column a row of equal bars. Each line now takes its own of all three, and
  the whole shaft stays translucent: light is something the rock is seen
  through, not a thing standing on it. The general rule, for any effect drawn
  in repeated strokes: **hash every stroke's ends and weight, or the strokes
  will agree and draw a ruler.**
- **The deep that was dropped** -- the underdark's first candidates were
  basalt, magma, glow lichen, salt flats, a chasm edge and bone beds. The
  bone beds read as clip-art (a bone is an icon long before it is ground),
  and the chasm edge restated what the drops already draw; both went. Magma
  took the place of a coloured light: the deep is lit from below, by ground
  that glows, not by a tint. Lichen and salt wait their turn.
- **The patterns that were drawn on** -- the bodies were relit after the
  plants' grammar and given their animals' anatomy: a snail's spiral, a
  woodlouse's plates, a beetle's seam, a tick's shield. Inked as lines they read
  as cartoon -- a spiral on a blob is a drawing of a snail, not a snail. Carved
  into a smooth relief and lit at twice the pixel they read as tissue, but that
  was a finer grid beside the world's, a north-west sun and a smooth mottle:
  three rules broken (§3, §4, checklist 15). Brought back to the creature's own
  grid, the world's sun, a dithered five-step ramp and hashed flecks, the
  shallow grooves dissolved into the dither; what survived was making the
  anatomy **bolder** -- fewer, deeper grooves, a larger shell, flecks kept off
  the rim. At a body's few pixels, organic is a matter of form and light, and
  the form has to be cut deep enough for the light to find it.

## 8. Conformance checklist

Before a new visual merges, ask:

1. Is every mark on the **art-pixel lattice** — indexed world-absolutely for
   ground, body-locally for a pattern that travels with a moving body (§1)?
2. Do all colours come from an existing **ramp** (or a disciplined accent /
   signal colour)? No new in-betweens, no alpha washes?
3. Are gradients **dithered**, organic scatters **hashed**, plants on a
   **motif lattice**?
4. Does anything raised follow **north-lit/south-sunk**, and anything
   standing cast its **south drop shadow**?
5. Is translucency limited to the four sanctioned uses (§4)?
6. Is it a **pure function** of position/seed/state — no RNG, no wall-clock?
7. Does the web client's version (if any) agree with the Java bake on
   `/sprites`?
8. If it touches how tiles meet, does **every** system that draws that
   boundary agree — the tile sprite's autotiling *and* the ground pass's
   lighting (§7, "the seam that took three tries")?
9. Has the **actual scene been baked and looked at**, before and after? A
   green suite is not evidence a render changed.
10. If it exists in more than one orientation or facing, do those agree with
   **each other** — same size, same proportions, measured in the body's axes
   (§5, §7 "the stretching diagonal")?
11. Does it **cover its own tile completely**? A served chunk's alpha means
    "you can see down here" and nothing else, so an unpainted pixel anywhere
    else is a window onto the wrong floor (§4, §7 "the pits that were holes").
12. If it is verified by a bake, is that the **entry point the server calls**?
    `bakeLevelImage` is served; `renderLevelImage` builds the desktop
    renderer's composited layers (§7, "the bake that was tested on the wrong
    renderer").
13. If it has a **facing**, does the tile *carry* that facing rather than the
    painter inferring it from the neighbours? Autotile what the neighbours
    genuinely determine — a run's shape — and store what they cannot: which
    way it runs (§7, "the belt that could only point two ways").
14. If it is an **absence**, is it drawn by drawing nothing — alpha 0, no rim,
    no veil? A pit is an opening cut in a floor and gets an edge; open air was
    never a floor and gets none. And nothing else may bake in behind it: a
    served chunk is one level (§7, "the sky that baked the world into itself").
15. Is it drawn on the **world's own art-pixel lattice**, at the world's pixel
   size -- one pixel size on screen, nothing finer or coarser beside the ground
   (§7 "the creatures drawn at their own pixel size")? The one standing
   exception is the creatures: `ProcCreature` bodies on their own finer grid,
   kept because on the world's grid at true size they were too small to see
   (§7, "the specimens that could not be seen").
16. Does it **scale exactly as the tiles do**, with no minimum on-screen size?
    A floor binds the smallest bodies first, and any band of zoom where it
    binds is a band where sizes lie (§7, "the floor that made every body one
    size"). If something must stay findable when small, that is a marker's
    job, not the body's.
17. If it is meant to tell two bodies apart, is the difference an **outline**,
    sized to the body, and does it survive on a comparison sheet at every
    radius the body is drawn at? A one-pixel mark or a dark accent is not a
    variant (§7, "the clade that was one body in a dozen greens"). And does
    it stay inside its **atlas cell** at every heading?

If the answer to any of these is "no", either the art changes or this
document does — silently diverging is the only wrong move.
