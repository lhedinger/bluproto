package net.hedinger.prototype.engine;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * Procedurally generated ground tile textures. Instead of painting each field
 * as a flat colour, the ground gets a monochrome *pattern* per terrain type --
 * top-down grass (stipple when thin, mottle when lush), water ripples, mud
 * speckle, tall-grass cover -- so terrains are told apart by texture (identity)
 * and a scalar like vegetation density rides on top (magnitude).
 *
 * <p>Grass is a flat green {@link #GRASS_GREEN} base (drawn by the caller) plus
 * a pattern overlay. Lush mottle is sampled from one large, toroidally seamless
 * <em>world-space</em> field: each tile draws the window of that field at its
 * world position, so blobs flow continuously across tile boundaries and mottle
 * neighbours connect. Where a mottle tile borders thinner grass its overlay is
 * faded on that edge (an alpha ramp composited in), so lush clumps melt into the
 * plain green the stipple shares instead of ending in a hard square. All of it
 * is baked once from a dedicated {@link Random} that never touches the sim RNG.
 */
public final class GroundTextures {

	/**
	 * Art-pixels per tile — the 12px lattice every painter in the design
	 * system lands on (ART-STYLE.md). This is the one number the ground pass,
	 * the autotiler, ramp seating, concealment, and every stamp painter must
	 * agree on to line up on screen, and it was inlined as a bare 12 in eight
	 * of them with a comment pleading "must match". The web client keeps its
	 * own copy (ART in render.ts) because the two languages cannot share a
	 * constant — that copy's comment points back here.
	 */
	public static final int ART = 12;


	/** Opaque earth under everything, so bare/grazed ground reads as soil. */
	public static final Color SOIL = new Color(78, 64, 46);
	/** Opaque grass ground the caller fills before the pattern overlay; it hides
	 * the blue floor sprite so grass reads green, not murky teal. */
	public static final Color GRASS_GREEN = new Color(58, 120, 60);
	/** Opaque deep-water surface the caller fills before the overlay. */
	public static final Color WATER_BLUE = new Color(30, 78, 150);
	/** Turquoise shallows drawn where water meets land. */
	public static final Color SHORE = new Color(96, 190, 205);

	// ---- pixel-ground palette (RenderFx.pixelGround) -----------------------
	// Per terrain class: {shadow, base, highlight}, natural palette from the
	// art-style prototype. Colour = ramp indexed by a world-space shade noise.
	public static final int CLS_WATER = 0, CLS_GRASS = 1, CLS_SOIL = 2, CLS_MUD = 3, CLS_COVER = 4,
			CLS_WALL = 5, CLS_HOLE = 6, CLS_STONE = 7, CLS_FUNGUS = 8, CLS_RUBBLE = 9,
			CLS_SAND = 10, CLS_REEDS = 11, CLS_SHALLOWS = 12, CLS_QUICKSAND = 13,
			CLS_CRYSTAL = 14, CLS_VENT = 15, CLS_WALL_BUILT = 16, CLS_PAVED = 17,
			CLS_PLATE = 18, CLS_CATWALK = 19, CLS_SHAFT = 20, CLS_PIPES = 21,
			CLS_AIRVENT = 22, CLS_CONCRETE = 23, CLS_STEELWALL = 24, CLS_DUCT = 25,
			CLS_CRYSTAL_BED = 26, CLS_CRYSTAL_SPARSE = 27, CLS_SWITCH = 28, CLS_DOCK = 29,
			CLS_ROCKY = 30, CLS_SLUDGE = 31, CLS_RAIL = 32, CLS_SERVER = 33,
			CLS_TREADPLATE = 34, CLS_LIGHTGRATE = 35, CLS_COLLAPSE = 36,
			CLS_COOLANT = 37, CLS_EXCHANGER = 38, CLS_MESA = 39,
			CLS_STALAGMITE = 40, CLS_CACTUS = 41, CLS_BONES = 42,
			CLS_HAZARD = 43, CLS_CONVEYOR = 44, CLS_WINDOW = 45,
			CLS_DESK = 46, CLS_BUNK = 47, CLS_WRECK = 48,
			CLS_TALLGRASS = 49, CLS_SCRUB = 50,
			CLS_TURBINE = 51, CLS_CONSOLE = 52, CLS_LIFT = 53,
			CLS_PEAT = 54, CLS_SPHAGNUM = 55, CLS_POOL = 56, CLS_MIRE = 57, CLS_SEDGE = 58,
			CLS_BASALT = 59, CLS_MAGMA = 60, CLS_LICHEN = 61, CLS_SALT = 62;
	private static final int[][] RAMP = {
			{ 0x1a3a60, 0x24568c, 0x3172b0 }, // water
			{ 0x2a4d24, 0x3f7a38, 0x5f9850 }, // grass
			{ 0x40301f, 0x63472e, 0x866543 }, // soil / bare
			{ 0x38291a, 0x574024, 0x775a38 }, // mud
			{ 0x1b3a16, 0x2b5422, 0x456c36 }, // cover (dark grass)
			{ 0x3a3e49, 0x565b69, 0x7c828f }, // wall (stone)
			{ 0x090a0e, 0x14161f, 0x222634 }, // hole (pit)
			{ 0x2e323c, 0x484d59, 0x666c7a }, // stone floor (darker than wall mass)
			{ 0x16352a, 0x2a6b4f, 0x54c78e }, // fungus (bioluminescent teal-green)
			{ 0x333845, 0x515866, 0x747b8a }, // rubble (between stone floor and wall)
			{ 0x6e5f42, 0x98865c, 0xc0aa7e }, // sand (pale warm)
			{ 0x14301f, 0x2c5a36, 0x4f8752 }, // reeds (wet green)
			{ 0x2b6a78, 0x4093a6, 0x63becd }, // shallows (the old SHORE turquoise family)
			{ 0x483d2a, 0x685740, 0x8c795a }, // quicksand (wet, darker sand)
			{ 0x232c44, 0x46568a, 0x7d96c8 }, // crystal (cool mineral blue)
			{ 0x261f1c, 0x3c332c, 0x584c40 }, // vent (scorched stone)
			{ 0x453f33, 0x665e4c, 0x8a8069 }, // built wall (dressed warm masonry)
			{ 0x36342e, 0x504d44, 0x6d695d }, // paved floor (worn warm slabs)
			{ 0x353a42, 0x515862, 0x707885 }, // facility deck plate (cool steel)
			{ 0x272b33, 0x454b56, 0x646b78 }, // catwalk grate metal
			{ 0x0a0b10, 0x16181f, 0x232630 }, // shaft void
			{ 0x2e3d3a, 0x4a615c, 0x6b8781 }, // pipes (industrial green-grey)
			{ 0x2c3037, 0x474d57, 0x656c79 }, // air-vent housing
			{ 0x45464a, 0x64656a, 0x86878c }, // poured concrete (neutral grey)
			{ 0x30343d, 0x4d535f, 0x6e7583 }, // steel bulkhead wall
			{ 0x3f454c, 0x616974, 0x88929e }, // galvanised duct metal (brightest)
			{ 0x1f2637, 0x38466e, 0x5f74a4 }, // crystal bed (grounded, a step darker)
			{ 0x2c313e, 0x464c5e, 0x646c82 }, // sparse shards (cave stone, cool cast)
			{ 0x353a42, 0x515862, 0x707885 }, // switch plate (deck steel family)
			{ 0x2a2f38, 0x424a57, 0x5d6675 }, // charge dock (deck steel, a shade colder)
			// Rocky grassland's grit: the bridge between meadow earth and bare
			// rock. Deliberately BETWEEN its two neighbours — the soil ramp
			// desaturated and lifted toward the stone's grey, but staying warm
			// enough that it never reads as the cave's cold blue floor. The
			// slabs bedded in it are drawn from CLS_STONE itself, so a rocky
			// tile's rock IS the rock floor's rock.
			{ 0x4a4338, 0x6b6353, 0x8f8776 }, // rocky grassland (dusty grit)
			{ 0x2a4a16, 0x548f22, 0x86c832 }, // waste sludge (acid green, never pit-dark)
			{ 0x35302a, 0x554c40, 0x7a6f5d }, // tram bed (creosoted sleepers, warm grey-brown)
			{ 0x14171d, 0x252a34, 0x3c434f }, // server rack (darkest built thing in the world)
			{ 0x2f343c, 0x4a515c, 0x6b7480 }, // loading deck (plate, worn brighter by traffic)
			{ 0x3a3f34, 0x5c6450, 0x8d9670 }, // lit grating (metal warmed by the light below)
			{ 0x35373c, 0x53565d, 0x767a83 }, // collapsed deck (concrete dust over steel)
			{ 0x36505c, 0x5b8698, 0x9ecad8 }, // coolant run (rimed steel, the plant's cold side)
			{ 0x2b2420, 0x453833, 0x6b574c }, // heat exchanger (scorched fins, the hot side)
			// Mesa rock: the rust accent (0x8a5a34) promoted to a body colour
			// the sanctioned way -- by deriving the two shades it lacks off the
			// accent itself (x0.65 down, x1.25 up), so the red rock is the same
			// red the weathered pipework already wears, not a new desert.
			{ 0x5a3a22, 0x8a5a34, 0xac7041 }, // mesa rock (rust, promoted)
			{ 0x3a3e49, 0x565b69, 0x7c828f }, // stalagmite: cave rock's own ramp, verbatim
			{ 0x2a4d24, 0x3f7a38, 0x5f9850 }, // cactus: the flora family's green, verbatim
			{ 0x6e5f42, 0x98865c, 0xc0aa7e }, // bone field: its ground IS sand, verbatim
			// The last three rows keep the table parallel to the CLS list;
			// their painters draw from signal colours and borrowed families.
			{ 0x17171a, 0xd8b028, 0xd8b028 }, // hazard striping (the signal pair, on record)
			{ 0x14171d, 0x252a34, 0x3c434f }, // conveyor: the rack's dark steel, verbatim
			{ 0x36505c, 0x5b8698, 0x9ecad8 }, // window: coolant's cold glass-blue, verbatim
			{ 0x53565d, 0x767a83, 0x9aa0ab }, // desk: concrete's greys a step up -- worn pale laminate
			{ 0x36505c, 0x5b8698, 0x9ecad8 }, // bunk: the facility-issue blanket is coolant blue, verbatim
			{ 0x14171d, 0x252a34, 0x3c434f }, // wreck: dead machinery is rack steel, verbatim
			// The two cover tiles borrow rather than invent, the way the cactus
			// and the bone field already do. Tall grass IS the meadow's grass,
			// standing up; scrub's ground IS sand, and its wood is drawn from
			// the flora green the cactus wears (its lower two shades only, so a
			// desert bush reads dry rather than lush).
			{ 0x2a4d24, 0x3f7a38, 0x5f9850 }, // tall grass: the grass ramp, verbatim
			{ 0x6e5f42, 0x98865c, 0xc0aa7e }, // desert scrub: its ground IS sand, verbatim
			{ 0x30343d, 0x4d535f, 0x6e7583 }, // turbine: the steel bulkhead's ramp, verbatim -- plant, not furniture
			{ 0x14171d, 0x252a34, 0x3c434f }, // control panel: the rack's steel, verbatim -- the same cabinet family
			{ 0x0a0b10, 0x16181f, 0x232630 }, // lift shaft: the shaft void's ramp, verbatim -- a drop is a drop
			// The bog derives every colour it has from the wet ground the world
			// already had. Peat is mud at x0.62: the same earth, waterlogged and
			// half-rotted, so it sits a step darker than the mud it grades out
			// of. The tannin pool is water steeped in that peat -- each shade
			// is the water ramp mixed 45% toward mud, then x0.72 -- tea-black
			// and still, never the lake's blue. Sphagnum is the thicket's green
			// pulled toward sand (35/42/50% up the ramp, the ochre-olive of a
			// living moss cushion) and then x0.78 so the mat sits down into the
			// peat instead of standing up off it. Mire and cotton grass are peat
			// verbatim: one is peat with pool in it, the other peat with tufts
			// on it, and neither owns a colour of its own.
			{ 0x221910, 0x352716, 0x493722 }, // peat: mud x0.62
			{ 0x2b371c, 0x45512d, 0x666c46 }, // sphagnum mat: cover toward sand, x0.78
			{ 0x1c242e, 0x2a3642, 0x3a4a57 }, // tannin pool: water steeped in mud, x0.72
			{ 0x221910, 0x352716, 0x493722 }, // mire: peat, verbatim -- half of it is pool
			{ 0x221910, 0x352716, 0x493722 }, // cotton grass: peat, verbatim -- the tufts are reeds
			// The deep's own two. Basalt is cooled lava: a near-black warm grey,
			// a shade off the vent's soot, laid in hex columns. Magma is the
			// vent's ember made a ground -- its ramp runs from the ember's dark
			// red through the ember itself to a hot orange, with the core's
			// yellow as a rare accent (MAGMA_CORE) above the ramp.
			{ 0x1c1719, 0x2c2528, 0x3d3437 }, // basalt
			{ 0x7a2010, 0xc4421a, 0xec7a2a }, // magma
			// Glow lichen: a dull sulphur green, kept well off the waste
			// sludge's acid green, so a crust in the dark never reads as a
			// spill. Salt: a warm off-white, the brightest ground in the deep
			// when a light pool finds it, and still grey in the dark.
			{ 0x4d5228, 0x7f8a3a, 0xb9c25c }, // glow lichen
			{ 0x8e8b84, 0xbdb9ae, 0xe2ded2 }, // salt flat
	};
	/** The design system's cover translucency: every concealment veil — the
	 *  thicket canopy, reed stalks, the duct's ribbed lid — draws its
	 *  re-stamped pixels at 25% translucency, so a veiled body always
	 *  half-reads through its cover. One global constant, shared with the web
	 *  client (VEIL_ALPHA in render.ts) and documented in ART-STYLE.md §4. */
	public static final float VEIL_ALPHA = 0.75f;

	/** Facility accents: hazard striping for anything that drops or crushes,
	 *  and a rust bloom for weathered pipework. */
	private static final int HAZARD = 0xd8b028, HAZARD_DARK = 0x17171a, RUST = 0x8a5a34;
	/** The one colour allowed above the sludge ramp: an acid bloom on a
	 *  surfacing bubble. Kept distinct from the fungus spark (0x9df5c6) on
	 *  purpose -- the caves glow because they are alive, the spill glows
	 *  because it is not, and the two must never read as the same thing. */
	private static final int TOXIC = 0xb6f04a;
	/** The rare over-bright spore speck on a fungus clump -- the one colour
	 *  allowed to sit above its ramp, so the beds read as faintly emissive. */
	private static final int FUNGUS_SPARK = 0x9df5c6;
	/** Wildflower / berry accents, matching the shrub decoration palette
	 *  (Grid.SH_BERRY / SH_FLOWER) so meadow blossoms, shrub berries and
	 *  thicket berries read as one flora. */
	private static final int BLOOM_RED = 0xE0455F, BLOOM_CREAM = 0xF0E8C6;
	/** Crystal facet glint and vent ember: the mineral accents, disciplined
	 *  the same way as the fungus spark -- rare, small, deliberate. */
	private static final int CRYSTAL_SPARK = 0xD0ECFF, VENT_EMBER = 0xD8622C;
	/** The hottest of the magma: an accent above its ramp, the brightest pixels in the deep. */
	private static final int MAGMA_CORE = 0xFFC860;
	/** The indicator-lamp family (ART-STYLE.md §2, "signal colours"): dim
	 *  for a lamp that is present and dark, lit for one that is on. Written
	 *  down here as constants for the first time -- the design system named
	 *  these values before any ground painter used them, and the server
	 *  racks are the first. The lit shade is the same white-blue as the
	 *  crystal spark by design, not by accident: one "this is emitting"
	 *  colour across the whole world, whether the emitter grew or was
	 *  built. */
	private static final int LAMP_DIM = 0x6a7280, LAMP_LIT = 0xD0ECFF;

	/** Whether a class is a solid structure rather than open ground. */
	public static boolean isStructure(int cls) {
		return cls == CLS_WALL || cls == CLS_WALL_BUILT || cls == CLS_CRYSTAL
				|| cls == CLS_CONCRETE || cls == CLS_STEELWALL || cls == CLS_MESA;
	}

	/** Terrain colour class for a tile: ground, structure, or -1 (ramp).
	 *  Type-driven: a tile type has ONE class, so autotiling and edge laps
	 *  never depend on live state. Live vegetation is not part of the ground's
	 *  identity — it lives in the sprite layer stamped on top (see the web
	 *  client's vegetation layer / server VegFeed). The one static scalar the
	 *  pixel pass adds is grassland's fertility potential (see {@link #sward}),
	 *  fixed at world-gen and therefore bakeable. */
	public static int groundClass(Tile t) {
		return groundClass(t.getType());
	}

	/** The class straight from the type — for callers that hold no tile
	 *  (rank lookups, catalog probes), so asking never builds one. */
	public static int groundClass(Tile.TileType type) {
		switch (type) {
		case TYPE_WATER:
			return CLS_WATER;
		case TYPE_MUD:
			return CLS_MUD;
		case TYPE_COVER:
			return CLS_COVER;
		case TYPE_WALL:
			return CLS_WALL;
		case TYPE_HOLE:
			return CLS_HOLE;
		case TYPE_STONE:
			return CLS_STONE;
		case TYPE_FUNGUS:
			return CLS_FUNGUS;
		case TYPE_RUBBLE:
			return CLS_RUBBLE;
		case TYPE_SAND:
			return CLS_SAND;
		case TYPE_REEDS:
			return CLS_REEDS;
		case TYPE_SHALLOWS:
			return CLS_SHALLOWS;
		case TYPE_QUICKSAND:
			return CLS_QUICKSAND;
		case TYPE_CRYSTAL:
			return CLS_CRYSTAL;
		case TYPE_CRYSTAL_BED:
			return CLS_CRYSTAL_BED;
		case TYPE_CRYSTAL_SPARSE:
			return CLS_CRYSTAL_SPARSE;
		case TYPE_SWITCH:
			return CLS_SWITCH;
		case TYPE_DOCK:
			return CLS_DOCK;
		case TYPE_SLUDGE:
			return CLS_SLUDGE;
		case TYPE_MESA:
			return CLS_MESA;
		case TYPE_STALAGMITE:
			return CLS_STALAGMITE;
		case TYPE_CACTUS:
			// A cactus tile IS sand, with a plant standing on it. The plant is
			// the vegetation sprite layer's now -- the only layer that can carry
			// a live number -- so the ground under it bakes as what it is, and
			// the tile type survives for the one thing the sprite cannot do:
			// stop a body walking through the trunk.
			return CLS_SAND;
		case TYPE_BONES:
			return CLS_BONES;
		case TYPE_HAZARD:
			return CLS_HAZARD;
		case TYPE_CONVEYOR:
			return CLS_CONVEYOR;
		case TYPE_WINDOW:
			return CLS_WINDOW;
		case TYPE_DESK:
			return CLS_DESK;
		case TYPE_BUNK:
			return CLS_BUNK;
		case TYPE_WRECK:
			return CLS_WRECK;
		case TYPE_TALLGRASS:
			return CLS_TALLGRASS;
		case TYPE_SCRUB:
			return CLS_SCRUB;
		case TYPE_TURBINE:
			return CLS_TURBINE;
		case TYPE_CONSOLE:
			return CLS_CONSOLE;
		case TYPE_LIFT:
			return CLS_LIFT;
		case TYPE_PEAT:
			return CLS_PEAT;
		case TYPE_SPHAGNUM:
			return CLS_SPHAGNUM;
		case TYPE_POOL:
			return CLS_POOL;
		case TYPE_MIRE:
			return CLS_MIRE;
		case TYPE_SEDGE:
			return CLS_SEDGE;
		case TYPE_BASALT:
			return CLS_BASALT;
		case TYPE_MAGMA:
			return CLS_MAGMA;
		case TYPE_LICHEN:
			return CLS_LICHEN;
		case TYPE_SALT:
			return CLS_SALT;
		case TYPE_RAIL:
			return CLS_RAIL;
		case TYPE_SERVER:
			return CLS_SERVER;
		case TYPE_EXCHANGER:
			return CLS_EXCHANGER;
		case TYPE_COOLANT:
			return CLS_COOLANT;
		case TYPE_COLLAPSE:
			return CLS_COLLAPSE;
		case TYPE_LIGHTGRATE:
			return CLS_LIGHTGRATE;
		case TYPE_TREADPLATE:
			return CLS_TREADPLATE;
		case TYPE_VENT:
			return CLS_VENT;
		case TYPE_WALL_BUILT:
			return CLS_WALL_BUILT;
		case TYPE_PAVED:
			return CLS_PAVED;
		case TYPE_PLATE:
			return CLS_PLATE;
		case TYPE_CATWALK:
			return CLS_CATWALK;
		case TYPE_SHAFT:
			return CLS_SHAFT;
		case TYPE_PIPES:
			return CLS_PIPES;
		case TYPE_AIRVENT:
			return CLS_AIRVENT;
		case TYPE_WALL_CONCRETE:
			return CLS_CONCRETE;
		case TYPE_WALL_STEEL:
			return CLS_STEELWALL;
		case TYPE_DUCT:
			return CLS_DUCT;
		case TYPE_ROCKY:
			return CLS_ROCKY; // slabs bedded in grit; its sward is drawn from fertility too
		case TYPE_FLOOR:
			// The living substrate. Its class is earth (for autotiling rank);
			// the pixel pass paints it as sward(fertility) — green where the
			// ground CAN be lush, dirt where it cannot. The standing crop is
			// still the sprite layer's story.
			return CLS_SOIL;
		default:
			return -1;
		}
	}

	/** Colour for a ground class at a world position. Keeps the full three-shade
	 *  contrast (crisp, pixelated) but samples a finer-grained noise, so shadow and
	 *  highlight scatter as small speckles/clumps -- a textured surface rather than
	 *  the tile-sized blobs that read as camouflage. */
	public static int groundColor(int cls, double wx, double wy) {
		double sh = Utils.noise2(wx, wy, 3.7);
		return RAMP[cls][sh < 0.32 ? 0 : (sh > 0.80 ? 2 : 1)];
	}

	// ---- ordered dither, striation, cracks --------------------------------

	/** 4x4 Bayer matrix: the classic ordered-dither threshold pattern. */
	private static final int[] BAYER4 = {
			0, 8, 2, 10,
			12, 4, 14, 6,
			3, 11, 1, 9,
			15, 7, 13, 5 };

	/** Ordered-dither threshold in (0,1) for a world-absolute art-pixel. */
	public static double bayer(int px, int py) {
		return (BAYER4[(py & 3) * 4 + (px & 3)] + 0.5) / 16.0;
	}

	/**
	 * A ramp shade for a continuous shade index {@code p} in [0,2], picked by
	 * Bayer-dithering between the two adjacent shades: the fractional part of
	 * {@code p} becomes checkerboard coverage of the brighter shade. Gradients
	 * thus render as ordered-dither mixes of the same three ramp colours, never
	 * as new in-between colours.
	 */
	public static int ditherRamp(int cls, double p, int px, int py) {
		p = p < 0 ? 0 : (p > 2 ? 2 : p);
		int lo = (int) p;
		if (lo >= 2) {
			return RAMP[cls][2];
		}
		return RAMP[cls][p - lo > bayer(px, py) ? lo + 1 : lo];
	}

	/**
	 * Calm mineral ground: base-dominant, structured by soft shadow patches
	 * (layered noise, handed over by a wide dither -- {@link #gentle}) and
	 * sparse 2-px grains -- never lone pixels. The quiet interior shared by soil, mud and stone,
	 * over which the crack networks draw their seams.
	 */
	public static int quietGround(int cls, double wx, double wy, int px, int py) {
		double g = hash01(px >> 1, py, 46); // 2-px grain clusters
		if (g < 0.05) {
			return RAMP[cls][0];
		}
		if (g > 0.965) {
			return RAMP[cls][2];
		}
		return ditherRamp(cls, gentle(layered(wx + 13, wy + 29, 0.45)), px, py);
	}

	/**
	 * Noise at three sizes, each half the last and weaker: the edges of what
	 * it draws come out ragged and natural. One size alone drew round blobs
	 * cut into flat tones -- camouflage -- over every field of ground.
	 */
	public static double layered(double wx, double wy, double f) {
		return 0.55 * Utils.noise2(wx, wy, f) + 0.3 * Utils.noise2(wx + 5.3, wy + 1.7, f * 2.1)
				+ 0.15 * Utils.noise2(wx + 9.1, wy + 4.4, f * 4.3);
	}

	/** {@link #layered} with its coordinates swirled by a second field: the
	 *  shapes flow and branch, as currents and wind lines on water do. */
	public static double warped(double wx, double wy, double f) {
		double k = 0.6 / f;
		double ux = wx + k * (Utils.noise2(wx * 1.7 + 3, wy * 1.7, f) - 0.5);
		double uy = wy + k * (Utils.noise2(wx * 1.7, wy * 1.7 + 7, f) - 0.5);
		return layered(ux, uy, f);
	}

	/** A field as the share between a ramp's shadow (0) and base (1): two
	 *  neighbouring shades only, handed over across a wide band that
	 *  ditherRamp dithers, so one patch fades into the next. Gentle because it
	 *  never reaches the highlight and never cuts a hard edge. A band of 0.12
	 *  still drew patches with a rim; 0.3 reads as soft light on the ground. */
	public static double gentle(double v) {
		double t = (v - 0.45) / 0.3 + 0.5;
		return t < 0 ? 0 : (t > 1 ? 1 : t);
	}

	// ---- grassland sward ---------------------------------------------------

	/** Fertility below which grassland bakes as bare dry earth: the badlands'
	 *  zero-fertility dirt keeps its sun-cracked clay look. */
	public static final double SWARD_BARE = 0.15;
	/** Fertility at which the baked sward closes into unbroken green — the
	 *  richest meadows read fully lush, poorer ground grades down from there. */
	public static final double SWARD_FULL = 0.75;

	/**
	 * Grassland ground at its POTENTIAL: the baked sward's green coverage is
	 * the tile's fertility — the cap on what can grow there — not the standing
	 * crop, which stays the live vegetation sprite layer stamped on top.
	 * Below {@link #SWARD_BARE} the substrate reads as the dry cracked clay it
	 * is; across the window the sward closes from scattered flecks through
	 * clumped patches to unbroken green at {@link #SWARD_FULL}, so a rich
	 * meadow looks rich before a single blade of its crop is drawn. Fertility
	 * is a world-gen field (nutrient closure drifts it up slowly; a bake
	 * snapshots genesis), so the ground stays bakeable: type + fertility in,
	 * one deterministic picture out.
	 */
	public static int sward(double fert, double wx, double wy, int px, int py) {
		double cover = (fert - SWARD_BARE) / (SWARD_FULL - SWARD_BARE);
		cover = cover < 0 ? 0 : (cover > 1 ? 1 : cover);
		if (cover > 0) {
			// Clumped, not sprinkled: a fine world-space field gathers the
			// grass into patches whose share grows with coverage, and Bayer
			// dithers each patch border — the mix never leaves the two ramps.
			double clump = Utils.noise2(wx + 57, wy + 91, 1.6);
			double local = cover * 1.5 + (clump - 0.5) * 0.7 - 0.25;
			if (local > bayer(px, py)) {
				return grassPixel(fert, wx, wy, px, py);
			}
		}
		// The earth between the grass: the quiet soil interior, sun-cracked
		// into clay plates only where the ground is genuinely dry — a closed
		// sward's rare soil pockets are moist shadow, not badlands.
		if (cover < 0.35 && crack(wx, wy, 0.38, 0.05)) {
			return RAMP[CLS_SOIL][0];
		}
		return quietGround(CLS_SOIL, wx, wy, px, py);
	}

	/** One pixel of living sward: grass-ramp mottle self-shaded by a coarse
	 *  world-space light field, sparse 2-px blade-tip glints, and on the
	 *  richest ground the odd meadow blossom — the same red/cream accents the
	 *  shrubs and thickets wear, so all the flora reads as one family. */
	private static int grassPixel(double fert, double wx, double wy, int px, int py) {
		if (fert > 0.8 && hash01(px, py, 93) > 0.9965) {
			return hash01(px, py, 94) > 0.45 ? BLOOM_RED : BLOOM_CREAM;
		}
		double g = hash01(px >> 1, py, 47); // 2-px grain clusters, quietGround's grammar
		if (g < 0.045) {
			return RAMP[CLS_GRASS][0];
		}
		if (g > 0.97) {
			return RAMP[CLS_GRASS][2];
		}
		return ditherRamp(CLS_GRASS, gentle(layered(wx + 23, wy + 47, 0.45)), px, py);
	}

	/**
	 * Rocky grassland: broad stone slabs bedded in dusty grit, with what grass
	 * the thin ground can keep clinging around their edges.
	 *
	 * <p>Three materials, and only one of them is new. The slabs are drawn from
	 * {@link #CLS_STONE} — the rock-floor ramp itself, so a slab here and a
	 * stone-floor tile next door are the same rock — and the grass is
	 * {@link #grassPixel}, the same blades the meadow grows. Only the grit
	 * between them has its own ramp, and that one is built as the bridge
	 * between the two. The tile therefore reads as a PLACE where meadow and
	 * rock meet, not as a third biome with a palette of its own.
	 *
	 * <p>The grass gets a shelter bonus close to a slab: on thin ground the
	 * blades come up in the lee of the stones, where the runoff collects and
	 * nothing can trample them flat, which is what makes a rocky sward read as
	 * rocky rather than merely patchy.
	 */
	public static int rockyGround(double fert, double wx, double wy, int px, int py) {
		// Slabs on a jittered lattice: the repeated-motif-varied-placement
		// grammar the canopy and the reed beds use, at stone scale. Each plate
		// is FACETED rather than round — its radius steps per angular sector,
		// so the outline breaks into straight runs and corners the way split
		// rock does. A smooth ellipse here reads as a pebble, and a field of
		// identical pebbles reads as procedural; broken edges read as bedrock.
		// Pitch and radius are set so a stone is a FRACTION of a body, not a
		// match for one: the ground should read as stony, and a rock drawn at
		// creature scale stops being ground and starts being an obstacle the
		// eye expects to walk around.
		int C = 8; // stone lattice pitch, art-px
		int cx0 = Math.floorDiv(px, C), cy0 = Math.floorDiv(py, C);
		double bestD = 1e9, bestDy = 0, bestR = 0;
		boolean bestPale = false;
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int cx = cx0 + ox, cy = cy0 + oy;
				if (hash01(cx, cy, 96) < 0.48) {
					continue; // open grit between the stones: most of the ground
				}
				double jx = cx * C + 1 + hash01(cx, cy, 97) * (C - 2);
				double jy = cy * C + 1 + hash01(cx, cy, 98) * (C - 2);
				double r = 1.3 + hash01(cx, cy, 99) * 2.1;
				// Each stone lies its own way: some squat, some long.
				double squash = 0.66 + hash01(cx, cy, 93) * 0.5;
				double dx = (px + 0.5 - jx) * squash, dy = (py + 0.5 - jy) * 1.3;
				double d = Math.sqrt(dx * dx + dy * dy);
				int sector = (int) ((Math.atan2(dy, dx) + Math.PI) * (5 / (2 * Math.PI)));
				double rr = r * (0.78 + 0.42 * hash01(cx * 5 + sector, cy, 94));
				if (d - rr < bestD - bestR) {
					bestD = d;
					bestDy = py + 0.5 - jy;
					bestR = rr;
					// Stones weather differently: some sit pale in the light,
					// others stay dark. Without this a rock field is one colour.
					bestPale = hash01(cx, cy, 95) > 0.42;
				}
			}
		}
		if (bestD < bestR) {
			// At three or four pixels across a stone is a SHAPE, not a surface:
			// a lit crown, a body, and the shadow below. Texture inside it —
			// the foliation banding a tile-wide slab could carry — would only
			// read as speckle at this size, so only the rare big one gets it.
			if (bestDy < -0.4 * bestR) {
				return RAMP[CLS_STONE][2]; // the crown catches the light
			}
			int body = bestPale ? 2 : 1;
			if (bestR > 2.6 && Utils.noise2(wx * 3.4 + 61, wy * 0.8 + 17, 2.2) > 0.62) {
				return RAMP[CLS_STONE][bestPale ? 1 : 0]; // layering, on the big ones only
			}
			return RAMP[CLS_STONE][body];
		}
		if (bestD < bestR + 0.8 && bestDy > 0) {
			return RAMP[CLS_ROCKY][0]; // contact shadow grounding the stone's south edge
		}
		// Off the stone: what the thin ground can grow, then the grit itself.
		double cover = (fert - SWARD_BARE) / (SWARD_FULL - SWARD_BARE);
		cover = cover < 0 ? 0 : (cover > 1 ? 1 : cover);
		if (cover > 0) {
			double clump = Utils.noise2(wx + 57, wy + 91, 1.6);
			double shelter = bestD - bestR < 2.5 ? 0.26 : 0.0; // the lee of a stone
			double local = cover * 1.3 + shelter + (clump - 0.5) * 0.8 - 0.30;
			if (local > bayer(px, py)) {
				return grassPixel(fert, wx, wy, px, py);
			}
		}
		if (hash01(px >> 1, py, 88) > 0.988) {
			return RAMP[CLS_SAND][2]; // a dead stalk bleached on the grit
		}
		if (hash01(px, py, 90) > 0.99) {
			return RAMP[CLS_STONE][2]; // a chip broken off the slabs
		}
		return quietGround(CLS_ROCKY, wx, wy, px, py);
	}

	/**
	 * Thicket canopy: overlapping leaf-clump caps stamped on a jittered
	 * lattice -- the round-clump grammar of top-down foliage. Each cap
	 * self-shades (some crowns lit, lower rims dark) and the crevices between
	 * caps drop to shadow, so the mass reads bumpy rather than flat.
	 *
	 * <p>Variety comes from coarse world-space fields rather than per-cell
	 * noise, so whole stands differ in character: a growth field swings cap
	 * size between old-growth mounds and fine young scrub, and a light field
	 * swings the share of lit crowns between airy bright stands and dense dark
	 * ones. Two more were added when the cover was given proper variety.
	 *
	 * <p>A CROWN field slides the cap from wide-and-low to tall-and-narrow, so
	 * a stand reads either as a field of mounds or as leafy strands running
	 * with the light. It is an ellipse rather than a second stamp because a
	 * canopy is a FIELD — §5 sends discrete objects to authored stamps and
	 * leaves texture procedural, and a leaf mass has no outline of its own to
	 * author.
	 *
	 * <p>A FRUIT field decides whether a stand is in fruit at all. The accent
	 * gate used to be one flat per-clump hash, so every thicket everywhere
	 * carried the same scattering of berries and none was ever bare or heavy —
	 * which is the opposite of what a stand of anything looks like. At the
	 * bottom of the field nothing fruits; at the top roughly a quarter of the
	 * clumps do. The accents themselves are unchanged and still §2's shared
	 * flora red and cream, so a berry here is the berry the shrubs wear.
	 *
	 * <p>On top of that, the odd cell is an open gap and big caps carry 2-px
	 * leaf flecks so they do not go flat.
	 *
	 * <p>The caps sit on a 6-px lattice: on the 4-px one they were far smaller
	 * than a creature and the stand read as a dark rug; at this size a cap is a
	 * little smaller than a body in it, so the body reads as IN foliage. Over
	 * the caps runs a vine tangle -- short wandering stems, one pixel wide, in
	 * four layers ({@link #canopyVine}) -- in the meadow's own greens, lit on
	 * the north side and sunk on the south. The vines are what lift the
	 * thicket out of the dark: tried beside bramble canes, needle stars, fern
	 * fronds, a flowering hedge and packed bush stamps, it was the one that
	 * read best, because it is the brightest.
	 */
	public static int canopy(double wx, double wy, int px, int py) {
		int vine = canopyVine(px, py);
		if (vine != 0) {
			return vine;
		}
		int C = 6; // cap lattice pitch, art-px
		int cx0 = Math.floorDiv(px, C), cy0 = Math.floorDiv(py, C);
		double growth = Utils.noise2(wx + 41, wy + 83, 0.35); // stand character
		double light = Utils.noise2(wx + 19, wy + 67, 0.3);
		// Both new fields run an order of magnitude SLOWER than growth and light
		// above them: Utils.noise2's lattice pitch is 1/frequency in TILES, so
		// 0.3 changes character every three tiles, which is mottling within one
		// patch rather than one patch differing from the next. At 0.07 a stand
		// ten tiles across is in fruit or it is not.
		double crown = Utils.noise2(wx + 71, wy + 13, 0.09);
		double fruit = Utils.noise2(wx + 7, wy + 101, 0.07);
		// Cap aspect: 0.66 wide-and-low .. 1.52 tall-and-narrow, reciprocal so a
		// cap keeps roughly its mass as it changes shape rather than also
		// changing size — growth is the field that owns size.
		double ey = 0.66 + 0.86 * crown, ex = 1 / ey;
		double bestD = 1e9, bestDy = 0, bestR = 1;
		boolean bestLit = false;
		int bestCx = 0, bestCy = 0;
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int cx = cx0 + ox, cy = cy0 + oy;
				if (hash01(cx, cy, 53) < 0.06) {
					continue; // an open gap in the canopy
				}
				double jx = cx * C + 1 + hash01(cx, cy, 43) * (C - 2);
				double jy = cy * C + 1 + hash01(cx, cy, 44) * (C - 2);
				double r = 2.6 + 1.2 * growth + hash01(cx, cy, 45) * 1.4;
				double dx = (px + 0.5 - jx) / ex, dy = (py + 0.5 - jy) / ey;
				double d = Math.sqrt(dx * dx + dy * dy);
				if (d - r < bestD - bestR) {
					bestD = d;
					bestDy = dy;
					bestR = r;
					bestLit = hash01(cx, cy, 47) < 0.25 + 0.6 * light;
					bestCx = cx;
					bestCy = cy;
				}
			}
		}
		if (bestD < bestR) {
			// The odd clump fruits or flowers at its core.
			double accent = hash01(bestCx, bestCy, 52);
			// Whether this STAND is in fruit, not just whether this clump is:
			// the bare end of the field fruits nothing at all.
			if (bestD < 0.7 && accent > 1 - 0.26 * fruit) {
				return accent > 1 - 0.05 * fruit ? BLOOM_CREAM : BLOOM_RED;
			}
			if (bestLit && bestDy < -0.3 * bestR) {
				return RAMP[CLS_COVER][2]; // lit crown of this clump
			}
			// Leaf flecks keep a broad old-growth cap from reading flat.
			if (bestR > 3.4 && bestD < bestR * 0.8 && hash01(px >> 1, py, 54) < 0.08) {
				return RAMP[CLS_COVER][0];
			}
			return RAMP[CLS_COVER][bestDy > 0.55 * bestR ? 0 : 1]; // flank / dark lower rim
		}
		return RAMP[CLS_COVER][0]; // crevice between clumps
	}

	/** The vine tangle: how many layers of stems, and the share of each
	 *  stem's run that is kept (the rest are the breaks between short vines). */
	private static final int VINE_LAYERS = 4;
	private static final double VINE_KEEP = 0.42;

	/** How far art-pixel (x, y) lies off layer k's stems: a ridge of a swirled
	 *  noise field, 0 on a stem. Swirled, so the stems curve and loop. */
	private static double vineRidge(double x, double y, int k) {
		double wx = x / ART, wy = y / ART, f = 1.1 + 0.5 * k;
		double ux = wx + 0.9 * (Utils.noise2(wx * 1.3 + 7 + k, wy * 1.3, 0.8) - 0.5);
		double uy = wy + 0.9 * (Utils.noise2(wx * 1.3, wy * 1.3 + 3 + k, 0.8) - 0.5);
		return Math.abs(Utils.noise2(ux + 31 * k, uy + 17 * k, f) - 0.5);
	}

	/**
	 * A vine over the thicket at art-pixel (px, py), or 0 for none. Four
	 * layers of stems, each a finer field than the last, broken into short
	 * runs; a stem pixel only where its ridge is lowest across the stem, so
	 * every vine is one pixel wide (a plain threshold swelled into bright
	 * blobs wherever the field ran flat); lit on its north side, sunk on its
	 * south, in the grass ramp. Quarter arcs on a 7-px lattice came first:
	 * bright, but the lattice showed the tile pattern through the stand.
	 */
	private static int canopyVine(int px, int py) {
		for (int k = 0; k < VINE_LAYERS; k++) {
			double r = vineRidge(px + 0.5, py + 0.5, k);
			if (r >= 0.05) {
				continue;
			}
			double rl = vineRidge(px - 0.5, py + 0.5, k), rr = vineRidge(px + 1.5, py + 0.5, k);
			double ru = vineRidge(px + 0.5, py - 0.5, k), rd = vineRidge(px + 0.5, py + 1.5, k);
			if (!((r <= rl && r <= rr) || (r <= ru && r <= rd))) {
				continue; // inside a stem, not on its line
			}
			if (Utils.noise2(px / (double) ART * 4.5 + 50 + 9 * k, py / (double) ART * 4.5, 1) > VINE_KEEP) {
				continue; // a break between short vines
			}
			return RAMP[CLS_GRASS][ru > r ? 2 : 0];
		}
		return 0;
	}

	/**
	 * Top-down water: a calm surface of soft shadow/base patches (layered
	 * noise, swirled so they flow like currents, handed over by a wide dither
	 * -- {@link #gentle}) with rare 2-px sun glints near the shore. No directional
	 * strokes -- from straight above, water has no profile to band.
	 *
	 * <p>{@code depth} in [0,1] is the distance-from-shore term: it pulls the
	 * shade index down so a lake darkens toward its middle, and past the
	 * shadow shade it dither-fades into a still darker abyss tone, so a big
	 * lake reads as a deep hole and a puddle stays bright.
	 */
	public static int waterTop(double wx, double wy, int px, int py, double depth) {
		if (depth < 0.55 && hash01(px >> 1, py, 14) > 0.992) {
			return RAMP[CLS_WATER][2]; // sparse glint, 2 px wide, shallows only
		}
		double p = gentle(warped(wx + 31, wy + 17, 0.4)); // swirled: currents, not blobs
		p -= depth * 1.7; // deeper water -> darker shades
		if (p >= 0) {
			return ditherRamp(CLS_WATER, p, px, py);
		}
		double deep = Math.min(1, -p / 0.7); // past shadow: fade to the abyss tone
		return bayer(px, py) < deep ? darken(RAMP[CLS_WATER][0], 0.70) : RAMP[CLS_WATER][0];
	}

	/**
	 * The flat top of a wall mass -- the cross-section seen from above. Kept
	 * calm: base shade with sparse 2x2-px darker chips and the odd light
	 * fleck, so the mass reads as one quiet solid and the carved texture is
	 * saved for the vertical face ({@link #wallFace}).
	 */
	public static int wallTop(int px, int py, boolean litEdge) {
		double r = hash01(px >> 1, py >> 1, 13);
		int idx = r < 0.12 ? 0 : (r > 0.96 ? 2 : 1);
		if (litEdge) {
			idx = Math.min(2, idx + 1);
		}
		return RAMP[CLS_WALL][idx];
	}

	/**
	 * The exposed vertical face of a wall (where it fronts open ground to the
	 * south): flat vertical dashes of 4-7 px with hard, per-column-staggered
	 * breaks, biased a shade dark so the face reads as the shadowed side of a
	 * raised mass. Adjacent dashes that hash alike merge into longer runs on
	 * their own.
	 */
	public static int wallFace(int px, int py) {
		int len = 4 + (int) (hash01(px, 0, 10) * 4); // dash length per column, 4..7 px
		int phase = (int) (hash01(px, 1, 11) * len); // stagger columns
		int seg = Math.floorDiv(py + phase, len);
		double r = hash01(px, seg, 12);
		return RAMP[CLS_WALL][r < 0.45 ? 0 : (r > 0.90 ? 2 : 1)];
	}

	/**
	 * True where (wx,wy) lies on the crack network that plates bare ground: the
	 * ridge lines of a jittered-lattice Voronoi diagram (points where the two
	 * nearest feature points are nearly equidistant). {@code cell} is the plate
	 * diameter in tiles and {@code width} the seam width in tiles -- absolute,
	 * so small plates keep readable seams. Purely positional, so the network
	 * is seamless across tiles and chunk bakes.
	 */
	public static boolean crack(double wx, double wy, double cell, double width) {
		double cx = wx / cell, cy = wy / cell;
		int ix = (int) Math.floor(cx), iy = (int) Math.floor(cy);
		double d1 = 9, d2 = 9;
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int nx = ix + ox, ny = iy + oy;
				double dx = cx - (nx + 0.18 + 0.64 * hash01(nx, ny, 1));
				double dy = cy - (ny + 0.18 + 0.64 * hash01(nx, ny, 2));
				double d = Math.sqrt(dx * dx + dy * dy);
				if (d < d1) {
					d2 = d1;
					d1 = d;
				} else if (d < d2) {
					d2 = d;
				}
			}
		}
		return d2 - d1 < width / cell;
	}

	/**
	 * A cave fungus bed, drawn as the MAT it is: mycelium creeping over stone,
	 * not a field of mushrooms.
	 *
	 * <p>The bed used to stamp rounded caps on a lattice at the tile's ideal
	 * density, and the caps ate the tile — 16% of every fungus tile came out
	 * the ramp highlight, the brightest colour anywhere in the caves. That is a
	 * problem of what the layers are FOR. The ground says what a tile IS and is
	 * baked once; the fruiting bodies are the vegetation sprite layer's job and
	 * are the only thing that tracks how much food is actually left. A ground
	 * that draws caps at full density is drawing the sprite layer's subject,
	 * permanently at full — so the caps that carry the real number were stamped
	 * onto a tile that already looked stocked, and the whole 1..5 growth range
	 * was invisible. The mat is the substrate; the caps standing in it are the
	 * crop.
	 *
	 * <p>Grammar is §3's crack network read positive: two jittered-lattice
	 * Voronoi webs, coarse runners in the ramp's base and fine hyphae in its
	 * shadow, over the same {@code quietGround} stone the cave floor around it
	 * is made of, so a bed reads as rock that has been colonised rather than as
	 * a square of something else. The sample position is warped by a little
	 * noise first, because an unwarped Voronoi web runs in long straight
	 * segments meeting at right angles and reads as circuitry. Where a runner
	 * crosses a hypha the mat thickens into a lit knot — which is also where a
	 * real fruiting body would initiate — and a few knots carry the spore
	 * spark. Both are punctate: the highlight is now 3% of the tile instead of
	 * 16%, and it is dots on a web rather than the crowns of a crowd.
	 *
	 * <p>Rejected on the comparison sheet: runners painted in the highlight
	 * (the web became a glowing lattice that competed with the caps all over
	 * again, and read mechanical); an unfelted web (correct but so quiet the
	 * bed stopped reading as a distinct patch at map zoom); a warp strong
	 * enough to break the threads into dashes, which read as noise rather than
	 * as a network; and a heavier felt at twice this warp, which closed the mat
	 * into a dark field — the rock between the threads stopped showing, and a
	 * mat you cannot see the floor through is on its way back to being the
	 * crowd of caps this replaced. The bed wants to be OPEN: the stone reading
	 * between the threads is what keeps the crop the densest thing on the tile.
	 *
	 * <p>There is no {@code veg} parameter any more. The bake always passed 1,
	 * because a chunk bake is static and cannot know live state — the argument
	 * only ever documented an intention the renderer could not honour.
	 */
	public static int fungus(double wx, double wy, int px, int py) {
		double ux = wx + 0.15 * (Utils.noise2(wx + 11, wy + 3, 2.6) - 0.5);
		double uy = wy + 0.15 * (Utils.noise2(wx + 61, wy + 97, 2.6) - 0.5);
		boolean runner = crack(ux, uy, 0.55, 0.045);
		boolean hypha = crack(ux + 40, uy + 70, 0.22, 0.022);
		if (runner && hypha) {
			// A knot, and rarely the spore spark sitting on one.
			return hash01(px, py, 35) > 0.90 ? FUNGUS_SPARK : RAMP[CLS_FUNGUS][2];
		}
		if (runner) {
			return RAMP[CLS_FUNGUS][1];
		}
		if (hypha) {
			return RAMP[CLS_FUNGUS][0];
		}
		// Felt: where the colony is thickest the rock between the threads is
		// dithered toward the mat's shadow, so the bed has a footprint at map
		// zoom instead of dissolving into a scribble.
		double felt = Utils.noise2(wx + 77, wy + 55, 1.9);
		if (felt > 0.52 && bayer(px, py) < (felt - 0.52) * 2.2) {
			return RAMP[CLS_FUNGUS][0];
		}
		return quietGround(CLS_STONE, wx, wy, px, py); // the rock it grows on
	}

	/**
	 * Scree: broken rock chips in 2x2-px chunks, dense enough to read as
	 * unstable ground but with a calm base so it does not shimmer.
	 */
	public static int rubble(int px, int py) {
		double r = hash01(px >> 1, py >> 1, 24);
		if (r < 0.24) {
			return RAMP[CLS_RUBBLE][0];
		}
		if (r > 0.90) {
			return RAMP[CLS_RUBBLE][2];
		}
		// 2-px grit between the chips (lone pixels would read as noise).
		return hash01(px >> 1, py, 25) < 0.10 ? RAMP[CLS_RUBBLE][0] : RAMP[CLS_RUBBLE][1];
	}

	/**
	 * Sand: a deliberately quiet surface -- sparse 2-px grain clusters (never
	 * lone pixels, which read as noise) over the base, crossed by sparse dark
	 * wind-ripple dashes (same dash grammar as water, far sparser).
	 */
	public static int sand(int px, int py) {
		int len = 4 + (int) (hash01(py, 0, 26) * 3);
		int seg = Math.floorDiv(px + (int) (hash01(py, 1, 27) * len), len);
		if (hash01(seg, py, 28) > 0.94) {
			return RAMP[CLS_SAND][0]; // wind-ripple dash
		}
		double g = hash01(px >> 1, py, 29); // 2-px horizontal grains
		return RAMP[CLS_SAND][g < 0.06 ? 0 : (g > 0.94 ? 2 : 1)];
	}

	/**
	 * The reed bed's five tuft forms, authored rather than computed.
	 *
	 * <p>Each is a 5x5 stamp anchored on its centre cell: {@code S} a stalk,
	 * {@code T} a tip catching the light, {@code H} a brown cattail head,
	 * {@code .} the wet ground showing through. The bed was one shape before
	 * this — a plus drawn by testing {@code |dx|==1} and {@code |dy|<=tall} —
	 * so every reed bed in the world was the same bed, and the only thing that
	 * varied within one was whether a stalk stood one pixel taller.
	 *
	 * <p>Authored because these are MOTIFS, not a field: §3's motif-lattice
	 * grammar is a cell grid that hash-picks a stamp and jitters its anchor,
	 * and §5's "authored beats computed" is about exactly the distance tests
	 * the old shape was built from. The forms are also what lets the bed have a
	 * character at all — a mat and a cattail differ in outline, which is the
	 * only thing that survives at the size a tile is actually seen.
	 *
	 * <p>Rejected on the comparison sheet: a six-pixel "broken stalk" form, and
	 * a form whose tip sat off-centre. The first read as damage rather than as
	 * a plant and the second broke the north-lit tip convention — a tip is lit
	 * because it is the top of the stalk, so it has to sit on it.
	 */
	/** How many tuft forms the bed can grow. */
	public static final int REED_FORMS_N = 5;

	/** One tuft form's 5x5 stamp rows, copied. Public so the scenario that pins
	 *  the stamps can read the authored data rather than guess at it from
	 *  pixels — the only mechanical check this art will ever get. */
	public static String[] reedForm(int i) {
		return REED_FORMS[i].clone();
	}

	private static final String[][] REED_FORMS = {
			// mat — low and broad, the marsh grass of a shallow bed
			{ ".....",
			  ".....",
			  "STSTS",
			  ".S.S.",
			  "....." },
			// tuft — the plus that shipped, kept so old beds still read as reeds
			{ ".....",
			  "..T..",
			  ".SSS.",
			  "..S..",
			  "....." },
			// fan — two tips splaying off one stem, a young clump
			{ ".T.T.",
			  ".SSS.",
			  "..S..",
			  "..S..",
			  "....." },
			// stand — a tall stalk with arms, the deep-bed reed
			{ "..T..",
			  "..S..",
			  ".SSS.",
			  "..S..",
			  "..S.." },
			// cattail — one spike, brown head, no arms
			{ "..H..",
			  "..S..",
			  "..S..",
			  "..S..",
			  "....." },
	};

	/**
	 * Tall grass, as authored blade clumps on a fine lattice.
	 *
	 * <p>Three forms — a single stem, a pair, and a splayed three — each a 5x5
	 * stamp anchored on its centre cell. {@code B} is a blade, {@code T} the lit
	 * tip, {@code .} the sward showing through. Authored for the same reason the
	 * reed tufts are: §3's motif lattice is a cell grid that hash-picks a stamp,
	 * and blades drawn by a distance test are the computed-object mistake §5
	 * names.
	 *
	 * <p>Rejected: a form with a bent head, which at one art-pixel of bend read
	 * as a mistake rather than as a droop, and a four-blade form, which at this
	 * lattice pitch closed the tile completely and made tall grass look like the
	 * thicket it is supposed to sit below.
	 */
	/** How many blade clumps the sward can grow. */
	public static final int BLADE_FORMS_N = 3;

	/** One blade form's 5x5 stamp rows, copied — same contract as
	 *  {@link #reedForm}: the scenario pins the authored data, not pixels. */
	public static String[] bladeForm(int i) {
		return BLADE_FORMS[i].clone();
	}

	private static final String[][] BLADE_FORMS = {
			// one stem
			{ "..T..",
			  "..B..",
			  "..B..",
			  "..B..",
			  "..B.." },
			// a pair, leaning apart
			{ ".T.T.",
			  ".B.B.",
			  ".B.B.",
			  "..B..",
			  "..B.." },
			// a splayed three
			{ "T...T",
			  ".B.B.",
			  ".B.B.",
			  "..B..",
			  "..B.." },
	};

	/**
	 * Tall grass: the standing sward a body can lie down in.
	 *
	 * <p>The meadow had exactly one step between open ground and a closed
	 * thicket, and this is the step between them — grass, drawn standing. It
	 * keeps the meadow's own ramp verbatim rather than taking a third green,
	 * because it is the same plant at a different height.
	 *
	 * <p>The concealment veil re-stamps only the lit TIPS, which is a rule of
	 * its own: the thicket re-stamps clustered blocks at half coverage and the
	 * reeds re-stamp every stalk, so a body reads most strongly through this and
	 * least through the thicket. That ordering is the whole point of a third
	 * cover — it is cover you are partly visible in.
	 */
	public static int tallGrass(double wx, double wy, int px, int py) {
		int C = 4; // blade lattice pitch, art-px
		int cx0 = Math.floorDiv(px, C), cy0 = Math.floorDiv(py, C);
		// Stand height, bed-scale like the reeds' fields: a wind-flattened sward
		// against a stand you lose a grazer in.
		double stature = Utils.noise2(wx + 5, wy + 37, 0.09);
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int cx = cx0 + ox, cy = cy0 + oy;
				// Open enough that the sward reads between the stems. A first pass
				// at pitch 3 with a sixth of the cells empty closed the tile
				// completely and made tall grass look like the thicket it is
				// meant to sit below -- the whole point of it is being the middle
				// step, so it has to LOOK like the middle step.
				if (hash01(cx, cy, 71) < 0.34 + 0.26 * (1 - stature)) {
					continue; // a trodden gap where the sward shows
				}
				int tx = cx * C + (int) (hash01(cx, cy, 72) * C);
				int ty = cy * C + (int) (hash01(cx, cy, 73) * C);
				int dx = px - tx + 2, dy = py - ty + 2;
				if (dx < 0 || dy < 0 || dx > 4 || dy > 4) {
					continue;
				}
				double f = hash01(cx, cy, 74);
				int form = f < 0.46 - 0.20 * stature ? 0 : f < 0.82 - 0.14 * stature ? 1 : 2;
				char c = BLADE_FORMS[form][dy].charAt(dx);
				if (c == 'B') {
					return RAMP[CLS_GRASS][1];
				}
				if (c == 'T') {
					return RAMP[CLS_GRASS][2]; // the lit tip — and the veil's whole rule
				}
			}
		}
		return RAMP[CLS_GRASS][0]; // the sward between the stems
	}

	/**
	 * The desert scrub's thorn clumps, authored like every other motif here.
	 *
	 * <p>{@code W} is woody stem, {@code D} a thorn, {@code .} the sand. Both
	 * marks come from the flora green the cactus already wears, and from its
	 * LOWER TWO shades only — the highlight is what makes a plant look watered,
	 * and nothing in the badlands is.
	 *
	 * <p>Rejected: clumps with a lit crown, which read as a healthy bush parked
	 * in a desert, and a form built from a single 3x3 block, which at tile scale
	 * was indistinguishable from the bone field's debris.
	 */
	/** How many clump forms the scrub can grow. */
	public static final int SCRUB_FORMS_N = 3;

	/** One clump form's 5x5 stamp rows, copied. */
	public static String[] scrubForm(int i) {
		return SCRUB_FORMS[i].clone();
	}

	private static final String[][] SCRUB_FORMS = {
			// a low thorn bush
			{ ".....",
			  ".DWD.",
			  ".WWW.",
			  ".DWD.",
			  "....." },
			// a spray, taller than wide
			{ "..D..",
			  ".DWD.",
			  "D.W.D",
			  "..W..",
			  "..D.." },
			// twiggy and lopsided, the half-dead one
			{ ".D...",
			  "..W..",
			  ".DWD.",
			  "..W.D",
			  "....." },
	};

	/**
	 * Desert scrub: thorn clumps on a sand pan.
	 *
	 * <p>The badlands were the one biome with no cover at all — a hunter there
	 * had nowhere to wait and nothing to lose you behind, and the cactus is
	 * explicitly too narrow to hide behind. The ground is the desert's own sand,
	 * drawn by the same {@link #sand} the pan uses, so the scrub is the pan with
	 * bushes standing in it rather than a new terrain.
	 *
	 * <p>Sparse by nature: a stand of these is mostly sand, which is honest
	 * about how much it hides. Its veil re-stamps the wood, so a body in scrub
	 * reads through it almost completely — cover for a stalk, not a hiding
	 * place.
	 */
	public static int scrub(double wx, double wy, int px, int py) {
		int C = 5; // clump lattice pitch, art-px: sparse, unlike the grass
		int cx0 = Math.floorDiv(px, C), cy0 = Math.floorDiv(py, C);
		// How much the stand has taken hold: bare pan against a thicket of thorn.
		double take = Utils.noise2(wx + 91, wy + 23, 0.08);
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int cx = cx0 + ox, cy = cy0 + oy;
				if (hash01(cx, cy, 81) > 0.30 + 0.55 * take) {
					continue; // bare pan between the bushes
				}
				int tx = cx * C + 1 + (int) (hash01(cx, cy, 82) * (C - 2));
				int ty = cy * C + 1 + (int) (hash01(cx, cy, 83) * (C - 2));
				int dx = px - tx + 2, dy = py - ty + 2;
				if (dx < 0 || dy < 0 || dx > 4 || dy > 4) {
					continue;
				}
				char c = SCRUB_FORMS[(int) (hash01(cx, cy, 84) * 2.999)][dy].charAt(dx);
				if (c == 'W') {
					return RAMP[CLS_CACTUS][1];
				}
				if (c == 'D') {
					return RAMP[CLS_CACTUS][0]; // thorns, in the plant's own shadow shade
				}
			}
		}
		return sand(px, py); // the pan itself, drawn by the pan's own texture
	}

	/**
	 * Reed beds from above: stamped tufts over connected wet-dark ground.
	 *
	 * <p>Two coarse world-space fields give whole BEDS a character, the way the
	 * canopy's growth and light fields do for stands of thicket — which the
	 * reeds had no equivalent of, so a marsh fringe and a deep bed were drawn
	 * identically. {@code stature} slides the form table from mats and small
	 * tufts toward tall stalks and cattails; {@code openness} slides how much
	 * water shows between them, from a choked bed to a sparse fringe.
	 *
	 * <p>Note what the sparse end does for free: the client's concealment veil
	 * re-stamps every pixel that is not the bed's gap colour, and the Java
	 * pass regenerates from this same function, so a thinner bed hides a body
	 * less. The two renderers need no agreement beyond this function and that
	 * one colour.
	 */
	public static int reeds(double wx, double wy, int px, int py) {
		int C = 4; // tuft lattice pitch, art-px
		int cx0 = Math.floorDiv(px, C), cy0 = Math.floorDiv(py, C);
		// Bed-sized, not pixel-sized: noise2's lattice pitch is 1/frequency in
		// tiles, so these change over eight to ten tiles and a whole fringe
		// shares a character while the next one along differs.
		double stature = Utils.noise2(wx + 13, wy + 29, 0.10);
		double openness = Utils.noise2(wx + 57, wy + 7, 0.12);
		double gap = 0.08 + 0.30 * openness;
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int cx = cx0 + ox, cy = cy0 + oy;
				if (hash01(cx, cy, 35) < gap) {
					continue; // open water gap in the bed
				}
				int tx = cx * C + 1 + (int) (hash01(cx, cy, 36) * (C - 2));
				int ty = cy * C + 1 + (int) (hash01(cx, cy, 37) * (C - 2));
				int dx = px - tx + 2, dy = py - ty + 2; // into the 5x5 stamp
				if (dx < 0 || dy < 0 || dx > 4 || dy > 4) {
					continue;
				}
				double f = hash01(cx, cy, 38);
				// The bed's stature slides the whole table rather than picking
				// between two shapes: at every point along it the bed is a mix,
				// and what changes is which forms dominate it.
				int form = f < 0.30 - 0.22 * stature ? 0
						: f < 0.68 - 0.24 * stature ? 1
						: f < 0.86 - 0.12 * stature ? 2
						: f < 0.97 - 0.10 * stature ? 3
						: 4;
				char c = REED_FORMS[form][dy].charAt(dx);
				if (c == 'S') {
					return RAMP[CLS_REEDS][1];
				}
				if (c == 'T') {
					return RAMP[CLS_REEDS][2];
				}
				if (c == 'H') {
					return RAMP[CLS_MUD][2]; // the mud ramp's highlight, so no new colour
				}
			}
		}
		return RAMP[CLS_REEDS][0]; // wet dark ground between tufts
	}

	/**
	 * One continuous water surface across the shallows AND the open water,
	 * driven by {@code d} -- the bilinear distance from true land (~1 on the
	 * walkable shallows band, ~2 at the first open-water tile, rising toward
	 * the middle). The sunlit turquoise darkens as it deepens, hands off to
	 * the water blues through a Bayer-dithered blend band, and from there the
	 * existing depth shading carries on down to the abyss tone. Both tile
	 * classes render through this same function, so the walkable/unwalkable
	 * boundary is invisible in the picture -- exactly like the deep-water
	 * gradient, one material all the way across.
	 */
	public static int waterSurface(double wx, double wy, int px, int py, double d) {
		double depth = Math.max(0, (d - 1.8) / 2.6);
		double blend = (d - 1.3) / 0.9; // 0 inner shallows .. 1 fully open water
		if (blend >= 1 || (blend > 0 && bayer(px, py) < blend)) {
			return waterTop(wx, wy, px, py, depth);
		}
		if (hash01(px >> 1, py, 62) > 0.985) {
			return RAMP[CLS_SHALLOWS][2]; // 2-px sparkle, denser than open water
		}
		double sh = Utils.noise2(wx + 9, wy + 3, 0.9);
		double p = (sh - 0.18) / 0.38 - (d - 1.0) * 1.2; // deeper wading = darker turquoise
		p = p < 0 ? 0 : (p > 1.9 ? 1.9 : p);
		return ditherRamp(CLS_SHALLOWS, p, px, py);
	}

	/**
	 * Quicksand: sodden, darker sand confined to the shadow/base shades so
	 * the pocket reads sunken against the pale pan around it, swirled by a
	 * coarse noise, with the rare 2-px surfacing bubble.
	 */
	public static int quicksand(double wx, double wy, int px, int py) {
		if (hash01(px >> 1, py, 63) > 0.988) {
			return RAMP[CLS_QUICKSAND][2]; // surfacing bubble
		}
		return ditherRamp(CLS_QUICKSAND, gentle(layered(wx + 63, wy + 21, 0.45)), px, py);
	}

	// ---- the bog ------------------------------------------------------------

	/** The one accent the bog owns: red sphagnum, a fleck in the green mat.
	 *  Bloom red at x0.55 -- the flora accent promoted by darkening it, the
	 *  way the mushroom cap's shadow and the mesa's rock were. */
	public static final int SPHAGNUM_RED = darken(BLOOM_RED, 0.55);

	/**
	 * Peat: quiet ground in its own darkened-mud ramp, with a wet sheen --
	 * rare 2-px glints of the pool's highlight, only where a coarse noise says
	 * the ground is lowest, because that is where the water table shows.
	 */
	public static int peat(double wx, double wy, int px, int py) {
		int c = quietGround(CLS_PEAT, wx, wy, px, py);
		boolean low = Utils.noise2(wx + 5, wy + 9, 0.5) < 0.3;
		return low && hash01(px >> 1, py, 51) < 0.04 ? RAMP[CLS_POOL][2] : c;
	}

	/**
	 * A tannin pool: the lake's own surface, in tea-black. The same soft,
	 * swirled shadow/base patches off the same field, and the same sparse
	 * 2-px glint in the highlight -- so it reads as water first and as dark
	 * water second. No depth term: a bog pool is opaque at an inch.
	 */
	public static int tanninPool(double wx, double wy, int px, int py) {
		if (hash01(px >> 1, py, 14) > 0.992) {
			return RAMP[CLS_POOL][2]; // sparse glint, 2 px wide
		}
		return ditherRamp(CLS_POOL, gentle(warped(wx + 31, wy + 17, 0.4)), px, py);
	}

	/** How far into the pool (negative tiles) and into the lake (positive)
	 *  the pool blend reaches. Past either end the plain painter takes over
	 *  and the blend is already identical to it, so there is no step. */
	public static final double POOL_BLEND_POOL = -2, POOL_BLEND_LAKE = 3;

	/**
	 * Where a tannin pool meets a lake: the pool's dark water bleeds out in
	 * tongues and the lake deepens toward it, so nothing in between reads as
	 * a shore. {@code side} is the signed distance across the seam in tiles
	 * (0 on it, positive into the lake); {@code lakeDepth} is the lake's own
	 * shore distance there.
	 *
	 * <p>A Bayer cross-fade between the two surfaces, its centre bent by a
	 * slow noise so the stain comes out in tongues rather than a band, and
	 * sharpened so each tongue has a solid core and only a dithered rim. On
	 * the lake side the depth is pushed toward the abyss as it nears the
	 * pool, which is the half that matters: tea-black tongues end in dark
	 * water, not against bright blue.
	 */
	public static int poolBlend(double wx, double wy, int px, int py, double side, double lakeDepth) {
		double n = Utils.noise2(wx + 70, wy + 20, 0.55);
		double t = (side + 1) / 3 + (n - 0.5) * 1.1;
		t = t < 0.3 ? 0 : (t > 0.7 ? 1 : (t - 0.3) / 0.4);
		if (bayer(px, py) >= t) {
			return tanninPool(wx, wy, px, py);
		}
		double near = 1 - side / POOL_BLEND_LAKE;
		near = near < 0 ? 0 : (near > 1 ? 1 : near);
		// ...but not where the lake is also at a real shore: there the
		// shallows belong to the land, and darkening them would hide the
		// beach beside the pool along with the one that is not there.
		double open = (lakeDepth - 1.2) / 1.6;
		near *= open < 0 ? 0 : (open > 1 ? 1 : open);
		// Deepen toward the pool; at the band's lake edge (near = 0) this is
		// the lake's own depth exactly, so the hand-off has no step.
		return waterSurface(wx, wy, px, py, lakeDepth + near * (Math.max(0, 4.4 - lakeDepth) + 2.5));
	}

	/**
	 * Mire: ground that is half water. Peat and pool interleaved by a
	 * sharpened noise and Bayer-dithered at the seam, so neither reads as a
	 * patch laid on the other -- the same material, sometimes under water.
	 */
	public static int mire(double wx, double wy, int px, int py) {
		double n = Utils.noise2(wx + 40, wy + 3, 0.7);
		double p = (n - 0.38) / 0.24;
		p = p < 0 ? 0 : (p > 1 ? 1 : p);
		return bayer(px, py) < p ? tanninPool(wx, wy, px, py) : quietGround(CLS_PEAT, wx, wy, px, py);
	}

	/** Cushion lattice pitch of the sphagnum mat (art-px): a cushion every
	 *  three pixels, a quarter of a small body across, so the mat reads as a
	 *  texture a creature stands ON rather than a field of things it stands
	 *  among. The first draft used a six-pixel lattice and the hummocks came
	 *  out body-sized; the sheet caught it with a herbivore beside them. */
	private static final int SPH_C = 3;

	/**
	 * Sphagnum mat: a connected carpet of moss over peat. A coarse coverage
	 * noise says where the mat lies (dithered at its edge, so patches join
	 * through a stipple rather than butt); inside, each lattice cell grows
	 * one small cushion, lit on the single pixel north of its centre, sunk
	 * on its south half, and 2.5% of the mat's pixels are the red fleck.
	 */
	public static int sphagnum(double wx, double wy, int px, int py) {
		int c = quietGround(CLS_PEAT, wx, wy, px, py);
		double cov = Utils.noise2(wx + 21, wy + 33, 0.55);
		double p = (cov - 0.34) / 0.2; // 0 bare peat .. 1 solid mat
		p = p < 0 ? 0 : (p > 1 ? 1 : p);
		if (bayer(px, py) >= p) {
			return c;
		}
		c = RAMP[CLS_SPHAGNUM][1];
		int cx0 = Math.floorDiv(px, SPH_C), cy0 = Math.floorDiv(py, SPH_C);
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int kx = cx0 + ox, ky = cy0 + oy;
				if (hash01(kx, ky, 21) > 0.7) {
					continue; // a cell with no cushion: flat mat
				}
				int jx = kx * SPH_C + 1 + (int) (hash01(kx, ky, 22) * 2);
				int jy = ky * SPH_C + 1 + (int) (hash01(kx, ky, 23) * 2);
				int dx = px - jx, dy = py - jy;
				double r = 1.0 + hash01(kx, ky, 24) * 0.6;
				if (dx * dx + dy * dy <= r * r) {
					c = dy < 0 && dx == 0 ? RAMP[CLS_SPHAGNUM][2]
							: dy > 0 ? RAMP[CLS_SPHAGNUM][0] : RAMP[CLS_SPHAGNUM][1];
				}
			}
		}
		return hash01(px, py, 26) < 0.025 ? SPHAGNUM_RED : c;
	}

	/** Tuft lattice pitch of cotton grass (art-px). */
	private static final int SEDGE_C = 5;

	/**
	 * Cotton grass: open cover on peat. Reed-ramp tufts on a lattice, each a
	 * stem with a lit top and, on a third of them, a cream seed head one
	 * pixel above -- the bloom cream every other flora accent wears. The
	 * veil keeps the stem shades and the head, so a body in cotton grass is
	 * seen between the tufts the way it is between reed stalks.
	 */
	public static int sedge(double wx, double wy, int px, int py) {
		int c = quietGround(CLS_PEAT, wx, wy, px, py);
		int cx0 = Math.floorDiv(px, SEDGE_C), cy0 = Math.floorDiv(py, SEDGE_C);
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int kx = cx0 + ox, ky = cy0 + oy;
				if (hash01(kx, ky, 61) > 0.55) {
					continue; // bare peat between tufts
				}
				int jx = kx * SEDGE_C + 1 + (int) (hash01(kx, ky, 62) * 3);
				int jy = ky * SEDGE_C + 1 + (int) (hash01(kx, ky, 63) * 3);
				int dx = px - jx, dy = py - jy;
				if (Math.abs(dx) <= 1 && dy >= -3 && dy <= 1 && (dx == 0 || dy >= -1)) {
					c = dy <= -2 ? RAMP[CLS_REEDS][2] : RAMP[CLS_REEDS][1];
				}
				boolean headed = hash01(kx, ky, 64) < 0.35;
				if (headed && dy == -4 && (dx == 0
						|| (Math.abs(dx) == 1 && hash01(kx, ky, 65) < 0.5))) {
					c = BLOOM_CREAM;
				}
			}
		}
		return c;
	}

	/** Prism lattice pitch for the dense formation (art-px). */
	private static final int XTAL_C = 6;

	/**
	 * A dense crystal formation: a thicket of big standing prisms grown from
	 * the cave floor -- NOT a wall. Each prism head is its own faceted
	 * diamond (lit north-west facet, mid flanks, shadowed south wedge, dark
	 * cut rim, glinting apex), some carry a raised tip plateau for height,
	 * and each drops a short contact shadow onto the ground south of it. The
	 * ground showing in the crevices IS the stone floor, so the silhouette
	 * stays jagged prism-by-prism -- impassable because the prisms stand
	 * shoulder to shoulder, not because a mass has a face.
	 */
	public static int crystal(double wx, double wy, int px, int py) {
		int c = crystalPrism(px, py);
		if (c >= 0) {
			return c;
		}
		int ground = quietGround(CLS_STONE, wx, wy, px, py);
		// Each prism's own cast shadow: two softening steps of ground south
		// of any head -- per-prism depth in place of a wall's graded band.
		if (crystalPrism(px, py - 1) >= 0) {
			return darken(ground, 0.55);
		}
		if (crystalPrism(px, py - 2) >= 0) {
			return darken(ground, 0.75);
		}
		return ground;
	}

	/** The facet colour of the formation prism covering this art-pixel, or
	 *  -1 where none does (a crevice between prisms). */
	private static int crystalPrism(int px, int py) {
		int cx0 = Math.floorDiv(px, XTAL_C), cy0 = Math.floorDiv(py, XTAL_C);
		int bestM = Integer.MAX_VALUE;
		int bestR = -1, bestCx = 0, bestCy = 0, bestDx = 0, bestDy = 0;
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int cx = cx0 + ox, cy = cy0 + oy;
				if (hash01(cx, cy, 74) > 0.94) {
					continue; // the odd missing prism keeps the thicket jagged
				}
				int sx = cx * XTAL_C + 1 + (int) (hash01(cx, cy, 64) * (XTAL_C - 2));
				int sy = cy * XTAL_C + 1 + (int) (hash01(cx, cy, 65) * (XTAL_C - 2));
				int r = 3 + (int) (hash01(cx, cy, 66) * 1.99); // head radius 3..4
				int dx = px - sx, dy = py - sy;
				int m = Math.abs(dx) + Math.abs(dy);
				if (m <= r && m < bestM) { // nearest head owns the pixel
					bestM = m;
					bestR = r;
					bestCx = cx;
					bestCy = cy;
					bestDx = dx;
					bestDy = dy;
				}
			}
		}
		if (bestR < 0) {
			return -1;
		}
		if (bestM == 0 && hash01(bestCx, bestCy, 67) > 0.45) {
			return CRYSTAL_SPARK; // glinting apex
		}
		if (bestM == bestR) {
			return RAMP[CLS_CRYSTAL][0]; // dark cut rim
		}
		// Diagonal facet split to one light source: NW catches the light, the
		// flanks hold the mid tone, the south wedge falls dark.
		int idx = bestDx + bestDy < 0 ? 2
				: (bestDy > 0 && Math.abs(bestDy) > Math.abs(bestDx) ? 0 : 1);
		if (bestM <= bestR - 3 && hash01(bestCx, bestCy, 72) > 0.5) {
			idx = Math.min(2, idx + 1); // a raised tip plateau: the tall prisms
		}
		if (hash01(bestCx, bestCy, 68) > 0.8) {
			idx = Math.min(2, idx + 1); // an occasional paler prism
		}
		return RAMP[CLS_CRYSTAL][idx];
	}

	/**
	 * A packed crystal bed: the cave floor grown thick with knee-high shard
	 * diamonds -- the walkable-but-slow middle density. The ground between
	 * shards IS the stone floor (so the bed reads as passable ground, not a
	 * pit), and the shards are big enough to count: radius-2 diamonds with
	 * the formation's facet grammar, packing most of the lattice.
	 */
	public static int crystalBed(double wx, double wy, int px, int py) {
		int C = 5; // shard lattice pitch, art-px
		int cx0 = Math.floorDiv(px, C), cy0 = Math.floorDiv(py, C);
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int cx = cx0 + ox, cy = cy0 + oy;
				if (hash01(cx, cy, 74) > 0.9) {
					continue; // the odd bare gap keeps the bed from tiling
				}
				int sx = cx * C + 1 + (int) (hash01(cx, cy, 64) * (C - 2));
				int sy = cy * C + 1 + (int) (hash01(cx, cy, 65) * (C - 2));
				int dx = px - sx, dy = py - sy;
				int m = Math.abs(dx) + Math.abs(dy);
				if (m > 2) {
					continue; // readable diamonds, all one size
				}
				if (m == 0 && hash01(cx, cy, 67) > 0.8) {
					return CRYSTAL_SPARK; // the odd glinting apex
				}
				if (m == 2) {
					return RAMP[CLS_CRYSTAL_BED][0]; // dark cut edge
				}
				return RAMP[CLS_CRYSTAL_BED][dx + dy < 0 ? 2 : 1]; // lit / far facet
			}
		}
		return quietGround(CLS_STONE, wx, wy, px, py); // floor between shards
	}

	/**
	 * Sparse shards: ordinary cave-stone ground with the occasional small
	 * crystal cluster grown through it -- fully walkable, and blending
	 * seamlessly into plain stone because the ground IS plain stone. The
	 * shards reuse the bed's facet grammar at cluster scale.
	 */
	public static int crystalSparse(double wx, double wy, int px, int py) {
		int C = 6; // wide lattice: clusters are the exception, not the rule
		int cx0 = Math.floorDiv(px, C), cy0 = Math.floorDiv(py, C);
		for (int oy = -1; oy <= 1; oy++) {
			for (int ox = -1; ox <= 1; ox++) {
				int cx = cx0 + ox, cy = cy0 + oy;
				if (hash01(cx, cy, 71) > 0.30) {
					continue; // most lattice cells grow nothing
				}
				int sx = cx * C + 1 + (int) (hash01(cx, cy, 64) * (C - 2));
				int sy = cy * C + 1 + (int) (hash01(cx, cy, 65) * (C - 2));
				int r = 1 + (int) (hash01(cx, cy, 66) * 1.99); // shard radius 1..2
				int dx = px - sx, dy = py - sy;
				int m = Math.abs(dx) + Math.abs(dy);
				if (m > r) {
					continue;
				}
				if (m == 0 && hash01(cx, cy, 67) > 0.8) {
					return CRYSTAL_SPARK; // glinting apex
				}
				if (m == r) {
					return RAMP[CLS_CRYSTAL_BED][0]; // dark cut edge
				}
				return RAMP[CLS_CRYSTAL_BED][dx + dy < 0 ? 2 : 1]; // lit / far facet
			}
		}
		return quietGround(CLS_STONE, wx, wy, px, py); // the cave floor itself
	}

	/**
	 * Geothermal vent: scorched sooty stone with a near-black throat at the
	 * tile centre and a dithered ember rim glowing around it -- the caves'
	 * warm accent beside the fungus' cold one. ({@code ai},{@code aj}) are
	 * tile-local art-pixel coordinates; the mouth sits per tile.
	 */
	public static int vent(int ai, int aj, int px, int py) {
		double d = Math.hypot(ai - 5.5, aj - 5.5);
		if (d < 2.2) {
			return RAMP[CLS_HOLE][0]; // the throat
		}
		if (d < 3.2) {
			return hash01(px, py, 68) < 0.5 ? VENT_EMBER : RAMP[CLS_VENT][0]; // ember rim
		}
		double g = hash01(px >> 1, py, 69);
		return RAMP[CLS_VENT][g < 0.12 ? 0 : (g > 0.93 ? 2 : 1)]; // sooty ground
	}

	/**
	 * Basalt: cooled lava set in hex columns about seven art-px across, world-
	 * absolute (axial-rounded on the art grid, so the columns run on across
	 * tiles). Each column's face is lit north and sunk south; the joints are
	 * the ramp's shadow; and where {@code hot} the joints still glow with the
	 * vent's ember -- basalt beside magma has not finished cooling.
	 */
	public static int basalt(int px, int py, boolean hot) {
		long me = hexCell(px, py);
		if (hexCell(px + 1, py) != me || hexCell(px, py + 1) != me) {
			return hot && hash01(px, py, 91) < 0.6 ? VENT_EMBER : RAMP[CLS_BASALT][0] - 0x0b0606; // a joint
		}
		double dy = py + 0.5 - HEX * 1.5 * hexAxial(px, py)[1]; // from the column's centre row
		return RAMP[CLS_BASALT][dy < -1 ? 2 : dy > 1 ? 0 : 1];
	}

	/** A basalt column's size: the hex's centre-to-corner, in art-px. */
	private static final double HEX = 3.6;

	/** The axial hex cell holding art-pixel (px, py), as one key. */
	private static long hexCell(int px, int py) {
		long[] ac = hexAxial(px, py);
		return ac[0] * 100003L + ac[1];
	}

	/** Axial (q, r) of the hex column holding (px, py), on a world-absolute lattice. */
	private static long[] hexAxial(int px, int py) {
		double x = px + 0.5, y = py + 0.5;
		double q = (Math.sqrt(3) / 3 * x - y / 3) / HEX, r = (2.0 / 3 * y) / HEX;
		long a = Math.round(q), c = Math.round(r), b = Math.round(-q - r);
		double ea = Math.abs(a - q), ec = Math.abs(c - r), eb = Math.abs(b + q + r);
		if (ea > eb && ea > ec) {
			a = -b - c;
		} else if (ec > eb) {
			c = -a - b;
		}
		return new long[] { a, c };
	}

	/**
	 * Magma: the molten ground, in world-space noise so a pool is one body.
	 * The ramp runs dark red to hot orange; the hottest swirls take the core's
	 * yellow; and crust skins over it in dark plates, the basalt's own shadow,
	 * so it reads as a liquid with a surface rather than a glowing tile.
	 */
	public static int magma(double wx, double wy, int px, int py) {
		return magma(wx, wy, px, py, 1);
	}

	/** Magma {@code edge} of the way from its smoothed shoreline (0) to full
	 *  melt (1): over the first half the melt cools -- crust and the dark shade gather toward
	 *  the bank, the way shallows ring deep water. */
	public static int magma(double wx, double wy, int px, int py, double edge) {
		if (edge < 0.5) {
			double t = edge / 0.5; // 0 at the bank, 1 at the band's inner side
			double b = bayer(px, py);
			if (b > t + 0.35) {
				return RAMP[CLS_BASALT][1]; // crust at the very edge
			}
			if (b > t) {
				return RAMP[CLS_MAGMA][0];
			}
		}
		double crust = Utils.noise2(wx * 1.9 + 51, wy * 1.9 + 7, 0.9);
		if (crust > 0.7) {
			return crust > 0.76 ? RAMP[CLS_BASALT][0] : RAMP[CLS_BASALT][1];
		}
		double heat = Utils.noise2(wx * 2.6 + 17, wy * 2.6 + 93, 0.9);
		if (heat > 0.68 && hash01(px >> 1, py >> 1, 92) < 0.7) {
			return MAGMA_CORE;
		}
		return RAMP[CLS_MAGMA][heat > 0.5 ? 2 : heat > 0.3 ? 1 : 0];
	}

	/**
	 * Glow lichen: rosettes on the rock. Colonies sit on a coarse 8-art-px
	 * lattice, each hash-placed and sized (2.5-6 px) with a five-lobed rim; the
	 * growing rim is pale, the old centre flecked with the shadow shade, and
	 * the rock shows between colonies. Lobed rosettes, not threads: the fungus
	 * mat is threads, and the two must not read as one bed.
	 */
	public static int lichen(double wx, double wy, int px, int py) {
		double bd = 9;
		int gx = Math.floorDiv(px, 8), gy = Math.floorDiv(py, 8);
		for (int cy = gy - 1; cy <= gy + 1; cy++) {
			for (int cx = gx - 1; cx <= gx + 1; cx++) {
				if (hash01(cx, cy, 401) < 0.25) {
					continue; // bare rock here
				}
				double ox = cx * 8 + hash01(cx, cy, 402) * 8, oy = cy * 8 + hash01(cx, cy, 403) * 8;
				double r = 2.5 + hash01(cx, cy, 404) * 3.5;
				double ex = px + 0.5 - ox, ey = py + 0.5 - oy;
				double lobe = 1 + 0.18 * Math.sin(Math.atan2(ey, ex) * 5 + cx);
				bd = Math.min(bd, Math.sqrt(ex * ex + ey * ey) / (r * lobe));
			}
		}
		if (bd > 1) {
			return quietGround(CLS_STONE, wx, wy, px, py); // the rock it grows on
		}
		if (bd > 0.78) {
			return RAMP[CLS_LICHEN][2]; // the growing rim
		}
		if (bd < 0.4 && hash01(px >> 1, py >> 1, 406) < 0.3) {
			return RAMP[CLS_LICHEN][0]; // the old centre, flecked
		}
		return RAMP[CLS_LICHEN][1];
	}

	/**
	 * Salt flat: a dried pan's crust in polygons -- a world-absolute cellular
	 * lattice of 9-art-px cells, each plate bounded by a raised ridge where the
	 * crust buckled. The ridge is lit on the north side of a plate and sunk on
	 * the south (§4's raised grammar); the plates carry a sparse 2-px glint.
	 */
	public static int salt(int px, int py) {
		final int cs = 9;
		double best = 1e9, second = 1e9, bestOy = 0;
		int gx = Math.floorDiv(px, cs), gy = Math.floorDiv(py, cs);
		for (int cy = gy - 1; cy <= gy + 1; cy++) {
			for (int cx = gx - 1; cx <= gx + 1; cx++) {
				double ox = cx * cs + hash01(cx, cy, 430) * cs, oy = cy * cs + hash01(cx, cy, 431) * cs;
				double d = Math.hypot(px + 0.5 - ox, py + 0.5 - oy);
				if (d < best) {
					second = best;
					best = d;
					bestOy = oy;
				} else if (d < second) {
					second = d;
				}
			}
		}
		double ridge = second - best;
		if (ridge < 1.0) {
			return RAMP[CLS_SALT][2]; // the ridge's crest
		}
		if (ridge < 2.0) {
			return py + 0.5 < bestOy ? RAMP[CLS_SALT][0] : RAMP[CLS_SALT][2]; // its flank: sunk south of a ridge, lit north
		}
		return hash01(px >> 1, py >> 1, 432) < 0.08 ? RAMP[CLS_SALT][2] : RAMP[CLS_SALT][1];
	}

	/**
	 * The cross-section top of a man-made wall: running-bond masonry --
	 * 4-px courses of 6-px dressed blocks, joints staggered course to
	 * course, mortar in the shadow shade, each block hash-toned. The
	 * regularity IS the tell: nature striates, builders course.
	 */
	public static int wallTopBuilt(int px, int py, boolean litEdge) {
		int course = Math.floorDiv(py, 4);
		int off = (course & 1) == 0 ? 0 : 3; // running bond
		if (Math.floorMod(py, 4) == 0 || Math.floorMod(px + off, 6) == 0) {
			return RAMP[CLS_WALL_BUILT][0]; // mortar seam
		}
		// Blocks lean bright: the raised masonry catches the light, and the
		// tonal lift is what separates a wall top from the paving below it.
		int idx = hash01(Math.floorDiv(px + off, 6), course, 70) > 0.35 ? 2 : 1;
		if (litEdge) {
			idx = 2;
		}
		return RAMP[CLS_WALL_BUILT][idx];
	}

	/**
	 * The exposed south face of a man-made wall: tighter 3-px courses in the
	 * darker paved ramp, so the shadowed face reads as coursed stone rather
	 * than the natural wall's ragged dashes.
	 */
	public static int wallFaceBuilt(int px, int py) {
		int course = Math.floorDiv(py, 3);
		int off = (course & 1) == 0 ? 0 : 2;
		if (Math.floorMod(py, 3) == 0 || Math.floorMod(px + off, 4) == 0) {
			return RAMP[CLS_PAVED][0]; // joints
		}
		return RAMP[CLS_PAVED][hash01(Math.floorDiv(px + off, 4), course, 71) > 0.7 ? 2 : 1];
	}

	/**
	 * Paved corridor floor: large tile-sized slabs with shadow-shade joints,
	 * quiet worn grain, the odd sunken-dark slab and the odd diagonally
	 * cracked one. Deliberately calm and dark against the bright, busy
	 * masonry coursing of the walls: busy-wall/calm-floor is what makes a
	 * built interior read from above.
	 */
	public static int paved(int px, int py) {
		int S = 12; // slab size, art-px (one slab per tile)
		if (Math.floorMod(px, S) == 0 || Math.floorMod(py, S) == 0) {
			return RAMP[CLS_PAVED][0]; // joint
		}
		int sxi = Math.floorDiv(px, S), syi = Math.floorDiv(py, S);
		double slab = hash01(sxi, syi, 72);
		if (slab > 0.88 && Math.floorMod(px, S) == Math.floorMod(py, S)) {
			return RAMP[CLS_PAVED][0]; // cracked slab: diagonal fracture
		}
		double g = hash01(px >> 1, py, 73);
		int idx = g < 0.06 ? 0 : (g > 0.94 ? 2 : 1);
		if (slab < 0.12) {
			idx = 0; // a sunken, darker slab
		}
		return RAMP[CLS_PAVED][idx];
	}

	/**
	 * The cross-section top of a poured concrete wall: broad 6-px form
	 * panels separated by faint seams, a form-tie dimple in each panel, and
	 * sparse 2-px weather stains -- utilitarian and calm, the mass the
	 * facility is carved from.
	 */
	public static int concreteTop(int px, int py, boolean litEdge) {
		int S = 6;
		if (Math.floorMod(px, S) == 0 || Math.floorMod(py, S) == 0) {
			return RAMP[CLS_CONCRETE][0]; // form seam
		}
		if (Math.floorMod(px, S) == 3 && Math.floorMod(py, S) == 3) {
			return RAMP[CLS_CONCRETE][0]; // form-tie dimple
		}
		if (litEdge) {
			return RAMP[CLS_CONCRETE][2];
		}
		return hash01(px >> 1, py, 84) < 0.07 ? RAMP[CLS_CONCRETE][0] : RAMP[CLS_CONCRETE][1];
	}

	/**
	 * The exposed south face of a concrete wall: low-contrast vertical drip
	 * streaks in the dark half of the ramp -- weathered pour lines, quieter
	 * than natural rock's carved dashes.
	 */
	public static int concreteFace(int px, int py) {
		int len = 5 + (int) (hash01(px, 0, 85) * 4);
		int phase = (int) (hash01(px, 1, 86) * len);
		int seg = Math.floorDiv(py + phase, len);
		return RAMP[CLS_CONCRETE][hash01(px, seg, 87) < 0.55 ? 0 : 1];
	}

	/**
	 * The cross-section top of a steel bulkhead: large 6-px riveted panels
	 * -- rivets marching along the seams, not just the corners -- darker
	 * than the deck so the wall mass reads heavy against the floor.
	 */
	public static int steelTop(int px, int py, boolean litEdge) {
		int S = 6;
		int mx = Math.floorMod(px, S), my = Math.floorMod(py, S);
		if (mx == 0 || my == 0) {
			// Seam, studded with rivets every third pixel.
			return (mx == 0 && my % 3 == 1) || (my == 0 && mx % 3 == 1)
					? RAMP[CLS_STEELWALL][2] : RAMP[CLS_STEELWALL][0];
		}
		if (litEdge) {
			return RAMP[CLS_STEELWALL][2];
		}
		return hash01(px >> 1, py, 88) < 0.05 ? RAMP[CLS_STEELWALL][0] : RAMP[CLS_STEELWALL][1];
	}

	/**
	 * The exposed south face of a steel bulkhead: corrugated -- hard 3-px
	 * vertical ribs cycling shadow/body/lit, the machine-regular counterpart
	 * of concrete's drip streaks.
	 */
	public static int steelFace(int px, int py) {
		return RAMP[CLS_STEELWALL][Math.floorMod(px, 3)];
	}

	/**
	 * The open channel of a crawl duct (its lid is drawn separately, over
	 * whatever crawls inside): galvanised sheet floor with side walls along
	 * the run and cross-seams every 6 px.
	 */
	public static int ductChannel(int along, int across, int px, int py) {
		if (across == 0 || across == 11) {
			return RAMP[CLS_DUCT][0]; // the duct's side walls
		}
		if (across == 1 || across == 10) {
			return RAMP[CLS_DUCT][1]; // inner wall face
		}
		if (Math.floorMod(along, 6) == 0) {
			return RAMP[CLS_DUCT][0]; // sheet seam
		}
		return hash01(px >> 1, py, 89) > 0.94 ? RAMP[CLS_DUCT][2] : RAMP[CLS_DUCT][1];
	}

	/**
	 * The duct's ribbed lid, re-stamped over anything crawling inside (the
	 * concealment pass): bright cross-ribs with slotted gaps, so a crawler
	 * reads as glimpses between ribs -- the facility's answer to the thicket
	 * canopy. Returns null in the slots.
	 */
	public static Integer ductLid(int along, int across, int px, int py) {
		if (across == 0 || across == 11) {
			return RAMP[CLS_DUCT][0]; // side walls stay solid
		}
		int m = Math.floorMod(along, 3);
		if (m == 0) {
			return RAMP[CLS_DUCT][2]; // lit rib
		}
		if (m == 1) {
			return RAMP[CLS_DUCT][1]; // rib flank
		}
		return null; // the slot between ribs: the crawler shows through
	}

	/**
	 * Facility deck plating: 6-px steel plates with shadow seams, a dark
	 * rivet sunk at each plate corner, and diagonal tread ribs on a share of
	 * the plates -- the workhorse floor of the base, quiet enough for
	 * everything else to sit on.
	 */
	public static int plate(int px, int py) {
		int S = 6;
		int mx = Math.floorMod(px, S), my = Math.floorMod(py, S);
		if (mx == 0 || my == 0) {
			return RAMP[CLS_PLATE][0]; // plate seam
		}
		if (mx == 1 && my == 1) {
			return RAMP[CLS_PLATE][0]; // corner rivet
		}
		int sxi = Math.floorDiv(px, S), syi = Math.floorDiv(py, S);
		double sp = hash01(sxi, syi, 80);
		if (sp > 0.7 && (mx + my) % 3 == 0) {
			return RAMP[CLS_PLATE][2]; // tread rib on this plate
		}
		return hash01(px >> 1, py, 81) < 0.06 ? RAMP[CLS_PLATE][0] : RAMP[CLS_PLATE][1];
	}

	/**
	 * Catwalk grating for art-pixel (i along the run, j across it): solid
	 * side rails with a lit outer edge, cross-treads every second pixel --
	 * and null in the gaps, so whatever lies a level below shows through the
	 * grate exactly as it does through a pit.
	 */
	public static Integer catwalk(int along, int across, int px, int py) {
		if (across <= 1 || across >= 10) {
			return across == 0 || across == 11
					? RAMP[CLS_CATWALK][2] : RAMP[CLS_CATWALK][1]; // rails, lit outer edge
		}
		if (Math.floorMod(along, 2) == 0) {
			return hash01(px, py, 82) < 0.08
					? RAMP[CLS_CATWALK][0] : RAMP[CLS_CATWALK][1]; // tread bar, the odd worn px
		}
		return null; // the gap: the level below shows through
	}

	/** Hazard striping (diagonal yellow/black) for a drop or crush edge. */
	public static int hazardStripe(int px, int py) {
		return Math.floorMod((px + py) / 2, 2) == 0 ? HAZARD : HAZARD_DARK;
	}

	/**
	 * A pipe run: two parallel pipes over deck plating, autotiled from the
	 * sides the run continues into — the same shape-from-a-mask contract as
	 * {@link #rail}, because a pipe gallery turns corners and tees exactly as
	 * often as a tram line does, and the boolean it had before ("is there pipe
	 * north or south?") drew a corner as two perpendicular stubs meeting at a
	 * seam. One arm is a stub closed by a blind flange, two opposite a
	 * straight, two adjacent an elbow, three a tee, four a crossing.
	 *
	 * <p>An elbow at this size is the rails' L with its corner cut, lane for
	 * lane: each 2-px pipe runs straight to the lane it becomes and turns, the
	 * inner pipe tight against the corner the bend hugs, the outer sweeping
	 * wide. Each pipe keeps its own lit edge (north for an east-west pipe, west
	 * for a north-south one — one sun, small cylinders), its flange rings every
	 * 6 px along its own run, and the odd rust bloom.
	 */
	public static Integer pipes(int mask, int ai, int aj, int px, int py) {
		int arm = pipeArm(mask, ai, aj);
		if (arm == 0) {
			return null; // deck shows between and beside the pipes
		}
		boolean vertical = arm == 1;
		// A stub's end is capped by a blind flange: a run has to end in
		// something, and stopping in mid-deck reads as unfinished art (the
		// rails' buffer-stop lesson, in pipefitting).
		int arms = Integer.bitCount(mask & (RAIL_N | RAIL_E | RAIL_S | RAIL_W));
		if (arms == 1) {
			int stop = 8;
			boolean cap = ((mask & RAIL_N) != 0 && aj == stop)
					|| ((mask & RAIL_S) != 0 && aj == 11 - stop)
					|| ((mask & RAIL_E) != 0 && ai == 11 - stop)
					|| ((mask & RAIL_W) != 0 && ai == stop);
			if (cap) {
				return RAMP[CLS_PIPES][0];
			}
		}
		if (Math.floorMod(vertical ? py : px, 6) == 0) {
			return RAMP[CLS_PIPES][0]; // flange ring
		}
		if (hash01(px >> 1, py >> 1, 83) > 0.93) {
			return RUST; // weathering bloom
		}
		boolean lit = vertical ? (ai == 3 || ai == 7) : (aj == 3 || aj == 7);
		return RAMP[CLS_PIPES][lit ? 2 : 1];
	}

	/**
	 * Which run the art-pixel at {@code (ai, aj)} belongs to for a pipe tile
	 * whose gallery continues into the sides named by {@code mask}: 0 none
	 * (deck), 1 a north-south pipe, 2 an east-west one. The two lanes sit at
	 * art-pixels 3–4 and 7–8, and the elbow geometry is {@link #railHead}'s
	 * translated from 1-px rails to 2-px lanes: a lane's arm runs to the far
	 * edge of the lane it merges into, so the bend's corner is filled rather
	 * than mitred. Where runs cross, the north-south pipe reads on top —
	 * somebody routed one over the other.
	 */
	private static int pipeArm(int mask, int ai, int aj) {
		boolean n = (mask & RAIL_N) != 0, e = (mask & RAIL_E) != 0;
		boolean s = (mask & RAIL_S) != 0, w = (mask & RAIL_W) != 0;
		int arms = (n ? 1 : 0) + (e ? 1 : 0) + (s ? 1 : 0) + (w ? 1 : 0);
		int vl = ai == 3 || ai == 4 ? 0 : (ai == 7 || ai == 8 ? 1 : -1);
		int hl = aj == 3 || aj == 4 ? 0 : (aj == 7 || aj == 8 ? 1 : -1);

		if (arms == 2 && !(n && s) && !(e && w)) {
			// An elbow. The inner lanes are the ones nearer the corner the
			// bend hugs; each lane runs to the far edge of the lane it joins.
			int innerV = e ? 1 : 0; // vertical lane nearer the horizontal exit
			int innerH = n ? 0 : 1; // horizontal lane nearer the vertical exit
			if (vl >= 0) {
				int join = vl == innerV ? innerH : 1 - innerH;
				int end = n ? (join == 0 ? 4 : 8) : (join == 0 ? 3 : 7);
				if (n ? aj <= end : aj >= end) {
					return 1;
				}
			}
			if (hl >= 0) {
				int join = hl == innerH ? innerV : 1 - innerV;
				int end = e ? (join == 0 ? 3 : 7) : (join == 0 ? 4 : 8);
				if (e ? ai >= end : ai <= end) {
					return 2;
				}
			}
			return 0;
		}
		if (arms == 1) {
			// A stub: the run comes in from its edge and stops (capped above).
			int stop = 8;
			if (n) {
				return vl >= 0 && aj <= stop ? 1 : 0;
			}
			if (s) {
				return vl >= 0 && aj >= 11 - stop ? 1 : 0;
			}
			if (e) {
				return hl >= 0 && ai >= 11 - stop ? 2 : 0;
			}
			return hl >= 0 && ai <= stop ? 2 : 0;
		}
		// Straights, tees and crossings: every arm present runs the full tile,
		// and the north-south run crosses over the east-west one.
		if ((n || s) && vl >= 0) {
			return 1;
		}
		if ((e || w) && hl >= 0) {
			return 2;
		}
		if (arms == 0) {
			return hl >= 0 ? 2 : 0; // a lone tile: a scrap of east-west run
		}
		return 0;
	}

	/**
	 * Floor-mounted ventilation grille: deck plating with a centred housing,
	 * louver slats alternating dark and mid inside a framed square, and a
	 * screw glint at each frame corner.
	 */
	public static int airVent(int ai, int aj, int px, int py) {
		boolean inFrame = ai >= 2 && ai <= 9 && aj >= 2 && aj <= 9;
		if (!inFrame) {
			return plate(px, py); // the surrounding deck
		}
		boolean rim = ai == 2 || ai == 9 || aj == 2 || aj == 9;
		if (rim) {
			boolean corner = (ai == 2 || ai == 9) && (aj == 2 || aj == 9);
			return corner ? RAMP[CLS_AIRVENT][2]
					: aj == 2 ? lighten2(RAMP[CLS_AIRVENT][2], 1.15) // lit north frame
					: RAMP[CLS_AIRVENT][1];
		}
		// Louvers with real depth: near-black slots between lit slat edges, so
		// the grille reads as an opening in the deck, not a patch of it.
		return Math.floorMod(aj, 2) == 0
				? darken(RAMP[CLS_AIRVENT][0], 0.5) : RAMP[CLS_AIRVENT][2];
	}

	/**
	 * A switch pedestal tile, test-chamber style: a broad pale circular base
	 * plate nearly filling the tile -- polished concrete, lit on its north
	 * arc -- around a dark circular seat where the control sits. The base is
	 * the socket only: the red control itself (a plate's broad disc or a
	 * button's domed cap, up or pressed) is drawn live by the {@code Switch}
	 * entity, since baked ground cannot animate.
	 */
	public static int switchPlate(int ai, int aj, int px, int py) {
		double dx = ai - 5.5, dy = aj - 5.5; // centre of the 12-px tile
		double d2 = dx * dx + dy * dy;
		if (d2 > 27) {
			return plate(px, py); // deck showing at the corners
		}
		if (d2 > 16) {
			// The pale base ring, shaded to the one light source.
			return dy < -Math.abs(dx) * 0.5 ? lighten2(RAMP[CLS_CONCRETE][2], 1.12)
					: dy > Math.abs(dx) * 0.5 ? RAMP[CLS_CONCRETE][1]
					: RAMP[CLS_CONCRETE][2];
		}
		if (d2 > 12) {
			return RAMP[CLS_SWITCH][0]; // the dark seam between base and seat
		}
		return darken(RAMP[CLS_SWITCH][0], 0.8); // the recessed seat
	}

	/**
	 * The steward drone's charge dock: a recessed berth sunk into the deck,
	 * hazard-striped on its two open sides and lit by a ring of contacts the
	 * drone settles onto. Baked, so nothing here animates -- the berth reads
	 * as occupied or empty from the drone parked over it, not from the pad.
	 *
	 * <p>Drawn on the same 12-per-tile art-pixel grid as the switch seat and
	 * the same deck-steel family, so a dock reads as facility furniture
	 * rather than as a new material: the eye should place it beside the vent
	 * grille and the pressure plate, not beside the crystal.
	 */
	public static int chargeDock(int ai, int aj, int px, int py) {
		// The hazard border: the outermost art-pixel ring, striped on the
		// diagonal like every other "machinery works here" marking in the
		// facility, so the berth is legible as a keep-clear square.
		if (ai == 0 || aj == 0 || ai == 11 || aj == 11) {
			return ((ai + aj) & 3) < 2 ? HAZARD : HAZARD_DARK;
		}
		double dx = ai - 5.5, dy = aj - 5.5;
		double d2 = dx * dx + dy * dy;
		if (d2 > 20) {
			return plate(px, py); // ordinary deck showing inside the stripes
		}
		if (d2 > 12) {
			// The contact ring, shaded to the world's one light source: lit on
			// the north arc, in shadow on the south, mid on the flanks.
			return dy < -Math.abs(dx) * 0.5 ? lighten2(RAMP[CLS_DOCK][2], 1.2)
					: dy > Math.abs(dx) * 0.5 ? RAMP[CLS_DOCK][0]
					: RAMP[CLS_DOCK][2];
		}
		if (d2 > 8) {
			return RAMP[CLS_DOCK][0]; // the seam around the sunken berth
		}
		// The berth floor, with the charge coil's faint glow at dead centre --
		// the one warm pixel on the pad, so a dock is findable at a glance.
		return d2 < 2 ? HAZARD : darken(RAMP[CLS_DOCK][0], 0.75);
	}

	/**
	 * A waste channel: the facility's spill, pooled and going nowhere.
	 *
	 * <p>Built from the same grammar as quicksand -- a low-frequency noise
	 * field dithered across the ramp, with hash-gated bubbles surfacing -- for
	 * the good reason that they are the same kind of thing: a treacherous
	 * liquid ground you can walk into. What separates them is entirely
	 * palette and rate. Sludge is thicker, so the noise is coarser and the
	 * pools read as slabs of colour rather than a gradient; it is fouler, so
	 * the bubbles are twice as common and a few carry the acid bloom.
	 *
	 * <p>The scum crust along the top of each pool is the one detail doing
	 * real work: a flat green field reads as painted floor, and the crust is
	 * what says liquid.
	 */
	public static int sludge(double wx, double wy, int px, int py) {
		double pool = Utils.noise2(wx + 141, wy + 87, 0.55);
		// A surfacing bubble, and occasionally one bright enough to be a
		// warning. 2-px clusters, never lone pixels -- see quietGround.
		double b = hash01(px >> 1, py >> 1, 74);
		if (b > 0.982) {
			return pool > 0.5 ? TOXIC : RAMP[CLS_SLUDGE][2];
		}
		// Scum crust: where the pool field crosses its own edge going north,
		// a 1-px lip of the pale shade. The eye reads it as a meniscus.
		double above = Utils.noise2(wx + 141, wy + 87 - 0.09, 0.55);
		if (pool > 0.5 && above <= 0.5) {
			return RAMP[CLS_SLUDGE][2];
		}
		double p = (pool - 0.3) / 0.4;
		p = p < 0 ? 0 : (p > 1 ? 1 : p);
		return ditherRamp(CLS_SLUDGE, p, px, py);
	}

	/**
	 * The flat top of a mesa-rock mass: the same quiet cross-section grammar
	 * as {@link #wallTop}, in the red ramp.
	 */
	public static int mesaTop(int px, int py, boolean litEdge) {
		double r = hash01(px >> 1, py >> 1, 57);
		int idx = r < 0.12 ? 0 : (r > 0.96 ? 2 : 1);
		if (litEdge) {
			idx = Math.min(2, idx + 1);
		}
		return RAMP[CLS_MESA][idx];
	}

	/**
	 * The exposed face of mesa rock: horizontal STRATA, where grey rock's face
	 * is vertical dashes -- texture is identity, and a sedimentary cliff and a
	 * granite one must not read as the same stone. Each stratum is 3 px tall,
	 * shaded per 4-px run so the bands wander, with the top line of each
	 * stratum caught by the light.
	 */
	public static int mesaFace(int px, int py) {
		int seg = Math.floorDiv(py, 3);
		double r = hash01(px >> 2, seg, 58);
		int idx = r < 0.35 ? 0 : (r > 0.9 ? 2 : 1);
		if (Math.floorMod(py, 3) == 0 && idx < 2) {
			idx++; // the lit brow of each stratum
		}
		return RAMP[CLS_MESA][idx];
	}

	/**
	 * A stalagmite cluster: two authored spires on the cave floor, seen from
	 * above -- north caps lit, south rims sunk, contact shadow south of each,
	 * cave stone showing everywhere else. An authored stamp, because a
	 * distance-tested cone is the computed nest ring again.
	 */
	// The first draft's spires were 4 px wide and read as smudges on the cave
	// floor -- grey on grey, outshone by the vein glints beside them. The mass
	// is what carries a fixture at map zoom: one dominant spire with a full
	// shadow rim and a bright north cap, and a small companion so the pair
	// still reads as growth rather than a boulder.
	private static final String[] STALAGMITE_STAMP = {
			"............",
			"...hhh......",
			"..hbbbs.....",
			".hbbbbbs....",
			".bbbbbbs....",
			".sbbbbs.....",
			"..ssss......",
			"...xx...hh..",
			".......hbbs.",
			".......sbbs.",
			"........ss..",
			".........x..",
	};

	public static int stalagmite(int ai, int aj, double wx, double wy, int px, int py) {
		char c = STALAGMITE_STAMP[aj].charAt(ai);
		switch (c) {
		case 'h':
			return RAMP[CLS_STALAGMITE][2];
		case 'b':
			return RAMP[CLS_STALAGMITE][1];
		case 's':
			return RAMP[CLS_STALAGMITE][0];
		case 'x': // contact shadow on the cave floor
			return darken(quietGround(CLS_STONE, wx, wy, px, py), 0.65);
		default:
			return quietGround(CLS_STONE, wx, wy, px, py);
		}
	}

	/**
	 * How old the cactus standing on a tile is, 0 (a seedling) .. 1 (a veteran),
	 * from a slow world-space field.
	 *
	 * <p>The plant itself is no longer drawn here. It was five authored stamps
	 * in this file, baked into the ground, and the ground bake is static -- so
	 * the age could never be anything but a function of position, and a growing
	 * cactus would have needed the whole chunk re-baked to show it. It moved to
	 * the vegetation sprite layer, beside the mushroom, which is the only layer
	 * in the renderer that carries a live number.
	 *
	 * <p>What stayed is this: the field, in one place, because the server reads
	 * it to decide which stage each plant is at and nothing else should be
	 * computing a second copy of it. When vegetation starts growing, this is the
	 * function that gets replaced by an age the world actually keeps -- and it
	 * is the only thing that has to change, because the layer the plant is drawn
	 * in is already the one that can be told.
	 */
	public static double cactusMaturity(double wx, double wy) {
		return Utils.noise2(wx + 131, wy + 17, 0.07);
	}

	/**
	 * A bone field: sand with old remains scattered on the motif lattice --
	 * 6-px cells that hash-decide between nothing, a long bone, or a rib run,
	 * each bone a pale run with its own 1-px south shadow so it lies ON the
	 * sand rather than in it. The pale is concrete's highlight: sun-bleached
	 * bone and weathered pale concrete are the same white in this palette.
	 */
	public static int boneField(double wx, double wy, int px, int py) {
		int cx = Math.floorDiv(px, 6), cy = Math.floorDiv(py, 6);
		double pick = hash01(cx, cy, 61);
		int ox = px - cx * 6, oy = py - cy * 6;
		if (pick > 0.45) {
			int jx = (int) (hash01(cx, cy, 62) * 2), jy = (int) (hash01(cy, cx, 66) * 2);
			int bx = ox - 1 - jx, by = oy - 2 - jy;
			if (pick > 0.75) {
				// A rib run: three short parallel pale dashes.
				if (by >= 0 && by <= 4 && by % 2 == 0 && bx >= 0 && bx <= 1 + by / 2) {
					return RAMP[CLS_CONCRETE][2];
				}
			} else {
				// A long bone: a 4-px shaft with knobbed ends, shadow under.
				if (by == 0 && bx >= 0 && bx <= 3) {
					return bx == 0 || bx == 3
							? RAMP[CLS_CONCRETE][1] : RAMP[CLS_CONCRETE][2];
				}
				if (by == 1 && bx >= 0 && bx <= 3) {
					return darken(sand(px, py), 0.75);
				}
			}
		}
		return sand(px, py);
	}

	/**
	 * A conveyor belt carrying toward {@code dir} (0 N, 1 E, 2 S, 3 W), at
	 * art-pixel (ai, aj) of the tile whose global art-pixel is (gx, gy): the
	 * belt in the rack's dark steel with lit chevron slats every 4 px pointing
	 * the way it carries, framed by tread-worn side rails. Paint, slats and
	 * rails are all borrowed families -- the belt is the same steel as the
	 * racks it feeds.
	 *
	 * <p>The direction is the tile's own ({@link Tile#getBeltRun}) rather than
	 * a guess at which axis the run lies on. Guessing could name two axes but
	 * never four directions, so a belt pointed whichever way the arithmetic
	 * happened to run; asking the tile means a belt points where it was laid
	 * to point, and can be turned around by saying so.
	 *
	 * <p>The slat phase is driven by the GLOBAL coordinate along the run, so
	 * chevrons march unbroken across tile seams, while the belt's width is
	 * measured in the tile's own, so the side rails land on the tile edges.
	 */
	public static int conveyor(int dir, int ai, int aj, int gx, int gy) {
		boolean vertical = (dir & 1) == 0; // N and S run down the columns
		int across = vertical ? ai : aj;
		if (across <= 1 || across >= 10) {
			return RAMP[CLS_TREADPLATE][1]; // the side rails
		}
		if (across == 2 || across == 9) {
			return RAMP[CLS_CONVEYOR][0]; // the belt's shadowed lip
		}
		// The chevron's apex sits at the low end of `along`, so a belt carrying
		// north or west takes the run coordinate as it lies and one carrying
		// south or east takes it negated: the same arrow, mirrored.
		int along = vertical ? gy : gx;
		if (dir == Tile.DIR_S || dir == Tile.DIR_E) {
			along = -along;
		}
		// Depth out from the belt's centreline. The interior is 3..8, so the
		// centre falls BETWEEN 5 and 6 and both sit at depth 0 -- a two-pixel
		// apex with arms of equal length. Mirroring about a single column, as
		// this did, put the apex off centre and left one arm a pixel longer
		// than the other on a belt that is symmetrical everywhere else.
		int depth = across <= 5 ? 5 - across : across - 6;
		return Math.floorMod(along - depth, 4) == 0
				? RAMP[CLS_CONVEYOR][2] // the lit slat
				: RAMP[CLS_CONVEYOR][1];
	}

	/**
	 * A window wall: steel mullions framing glass panes. The frame is the
	 * bulkhead's own steel; the glass is coolant's cold blue with the crystal
	 * glint as its one accent, hash-gated rare, so a pane catches the light
	 * the way the prisms do. Solid to a body, open to the eye -- the pens and
	 * the control room look THROUGH this.
	 */
	public static int windowWall(int ai, int aj, int px, int py) {
		boolean frame = ai == 0 || ai == 11 || aj == 0 || aj == 11
				|| ai == 5 || ai == 6;
		if (frame) {
			return RAMP[CLS_STEELWALL][aj == 0 ? 2 : (aj == 11 ? 0 : 1)];
		}
		if (hash01(px, py, 67) > 0.985) {
			return CRYSTAL_SPARK; // the pane catches the light
		}
		// The glass: pale toward the north edge of each pane, the way a lit
		// sheet reads, dithered in the pane's own two shades.
		return RAMP[CLS_WINDOW][aj < 4 ? 2 : 1];
	}

	/**
	 * A desk: pale worktop on a steel frame, a terminal at its north edge with
	 * one dim screen pixel from the indicator family, papers as pale flecks,
	 * contact shadow south. The floor around it is paved -- desks live in the
	 * paved rooms, and the tile carries its own patch of that floor.
	 */
	private static final String[] DESK_STAMP = {
			"............",
			".hhhhhhhhhh.",
			".htmmthhhhb.",
			".htmmthphhb.",
			".hhhhhhhhhb.",
			".hhphhhhphb.",
			".hbbbbbbbbb.",
			"..x......x..",
			"............",
			"............",
			"............",
			"............",
	};

	public static int desk(int ai, int aj, int px, int py) {
		char c = DESK_STAMP[aj].charAt(ai);
		switch (c) {
		case 'h':
			return RAMP[CLS_DESK][2];
		case 'b':
			return RAMP[CLS_DESK][0];
		case 't':
			return RAMP[CLS_SERVER][0]; // the terminal's housing
		case 'm':
			return hash01(px >> 2, py >> 2, 68) > 0.5 ? LAMP_DIM : RAMP[CLS_SERVER][1];
		case 'p':
			return RAMP[CLS_CONCRETE][2]; // loose papers
		case 'x':
			return darken(paved(px, py), 0.65);
		default:
			return paved(px, py);
		}
	}

	/**
	 * A bunk: steel frame, pale mattress, pillow block at the north end and
	 * the facility-issue blanket -- coolant blue, verbatim -- across the
	 * south two thirds. Contact shadow south; deck plate around it.
	 */
	private static final String[] BUNK_STAMP = {
			"............",
			"..ffffff....",
			"..fpphmf....",
			"..fpphmf....",
			"..fmmmmf....",
			"..fkkkkf....",
			"..fkkkkf....",
			"..fkkkkf....",
			"..fkbkbf....",
			"..ffffff....",
			"...x..x.....",
			"............",
	};

	public static int bunk(int ai, int aj, int px, int py) {
		char c = BUNK_STAMP[aj].charAt(ai);
		switch (c) {
		case 'f':
			return RAMP[CLS_SERVER][1]; // the frame's steel
		case 'p':
			return RAMP[CLS_CONCRETE][2]; // the pillow
		case 'h':
			return RAMP[CLS_CONCRETE][2];
		case 'm':
			return RAMP[CLS_CONCRETE][1]; // mattress
		case 'k':
			return RAMP[CLS_BUNK][1]; // the blanket
		case 'b':
			return RAMP[CLS_BUNK][0]; // its folds
		case 'x':
			return darken(plate(px, py), 0.65);
		default:
			return plate(px, py);
		}
	}

	/**
	 * A dead machine: a rack-steel hull holed at one corner, rust blooming
	 * where the weather got in, its own debris beneath it. Rubble around it,
	 * because a machine dies into its own mess.
	 */
	private static final String[] WRECK_STAMP = {
			"............",
			"..hhhhhh....",
			".hkkkkkkh...",
			".hkrrkkkbh..",
			".hkkkkokkb..",
			".hkkoookkb..",
			".hkkkokrkb..",
			".hbkkkkkbb..",
			"..bbbbbbb...",
			"...x...x....",
			"............",
			"............",
	};

	public static int wreck(int ai, int aj, int px, int py) {
		char c = WRECK_STAMP[aj].charAt(ai);
		switch (c) {
		case 'h':
			return RAMP[CLS_WRECK][2];
		case 'k':
			return RAMP[CLS_WRECK][1];
		case 'b':
			return RAMP[CLS_WRECK][0];
		case 'r':
			return RUST; // the bloom where the weather got in
		case 'o':
			// The hole torn in the hull: the ramp's own shadow -- inventing a
			// darker in-between shade is exactly what the ramp rule forbids,
			// and the rack steel's shadow is already the darkest built colour
			// in the world.
			return RAMP[CLS_WRECK][0];
		case 'x':
			return darken(rubble(px, py), 0.7);
		default:
			return rubble(px, py);
		}
	}

	/**
	 * A turbine: a generator set lying east-west on the deck -- the casing lit
	 * along its north crown and sunk along its south, cooling fins as dark
	 * ribs across it, the coolant inlet's flange at the west end in the run's
	 * own rimed steel so the cold side is visibly the cold side. Contact
	 * shadow south; deck plate around it.
	 *
	 * <p>Rejected first: a lamp on the casing. The exchanger beside it already
	 * carries the plant's warm read, and a second warm mark on the same bench
	 * is the drone's second eye again -- a turbine says what it is by its
	 * shape, which is the one thing here the exchanger's flat grille does not
	 * have.
	 */
	private static final String[] TURBINE_STAMP = {
			"............",
			"............",
			".hhhhhhhhhh.",
			".ckkkkkkkkb.",
			".cbkkbkkbkb.",
			".cbkkbkkbkb.",
			".cbkkbkkbkb.",
			".ckkkkkkkkb.",
			".bbbbbbbbbb.",
			"..xxxxxxxx..",
			"............",
			"............",
	};

	public static int turbine(int ai, int aj, int px, int py) {
		char c = TURBINE_STAMP[aj].charAt(ai);
		switch (c) {
		case 'h':
			return RAMP[CLS_TURBINE][2];
		case 'k':
			return RAMP[CLS_TURBINE][1];
		case 'b':
			return RAMP[CLS_TURBINE][0];
		case 'c':
			return RAMP[CLS_COOLANT][1]; // the inlet flange: the cold side, in its own steel
		case 'x':
			return darken(plate(px, py), 0.65);
		default:
			return plate(px, py);
		}
	}

	/**
	 * A control panel: a bank of instruments in the rack's cabinet steel, its
	 * sloped face lit along the top, a screen of indicator glass across the
	 * upper half, a rank of lamps under it with a hash-gated few of them lit,
	 * and the key strip in the desk's pale paper along the bottom. Contact
	 * shadow south; deck plate around it. The lamps are the signal family
	 * the desk's terminal already uses, at the desk's own gating, so a panel
	 * and a terminal read as the same electronics at two sizes.
	 */
	private static final String[] CONSOLE_STAMP = {
			"............",
			".hhhhhhhhhh.",
			".kssssssssb.",
			".kssssssssb.",
			".kkkkkkkkkb.",
			".kmkmkmkmkb.",
			".kppppppppb.",
			".bbbbbbbbbb.",
			"..xxxxxxxx..",
			"............",
			"............",
			"............",
	};

	public static int console(int ai, int aj, int px, int py) {
		char c = CONSOLE_STAMP[aj].charAt(ai);
		switch (c) {
		case 'h':
			return RAMP[CLS_CONSOLE][2];
		case 'k':
			return RAMP[CLS_CONSOLE][1];
		case 'b':
			return RAMP[CLS_CONSOLE][0];
		case 's':
			return LAMP_DIM; // the screen: indicator glass, unlit
		case 'm':
			return hash01(px >> 1, py >> 1, 69) > 0.7 ? LAMP_LIT : LAMP_DIM;
		case 'p':
			return RAMP[CLS_CONCRETE][2]; // the key strip
		case 'x':
			return darken(plate(px, py), 0.65);
		default:
			return plate(px, py);
		}
	}

	/**
	 * The lift shaft's frame: the steel cage standing round the opening, in
	 * the rack's dark cabinet steel with a bulkhead-bright rivet every third
	 * pixel. Drawn by the ground pass on the rim cells of a lift the way a
	 * drop shaft's hazard stripes are; the throat inside it is the pit's own
	 * treatment.
	 *
	 * <p>Rejected first: the bulkhead's own mid steel for the frame. On the
	 * sheet it was the deck's grey against the deck, and the lift read as a
	 * bare square hole -- a frame has to be darker than what it stands on or
	 * it is not there.
	 */
	public static int liftFrame(int px, int py) {
		return (px + py) % 3 == 0 ? RAMP[CLS_STEELWALL][2] : RAMP[CLS_SERVER][1];
	}

	/** Side bits for the autotiled runs ({@link #rail}, {@link #pipes}): which
	 *  sides of this tile the run continues into. */
	public static final int RAIL_N = 1, RAIL_E = 2, RAIL_S = 4, RAIL_W = 8;

	/** The two rail lines, in art-pixels across the 12-px tile. Everything the
	 *  track draws hangs off this pair. */
	private static final int RAIL_A = 3, RAIL_B = 8;

	/**
	 * A tram run: two polished rails on creosoted sleepers, laid on a ballast
	 * bed, autotiled from the sides the track continues into.
	 *
	 * <p>{@code mask} is the four neighbour bits, and the shape follows from how
	 * many are set: one arm is a stub closed by a buffer stop, two opposite are
	 * a straight, two adjacent a curve, three a set of points, four a crossing.
	 * Six shapes out of one number, which is what autotiling buys — the world
	 * generator lays tiles and the track works out its own geometry.
	 *
	 * <p>Before this the orientation was a single boolean ("is there rail north
	 * or south?"), which is exactly enough for the one straight run the base
	 * happens to contain and wrong for everything else. A corner drew as two
	 * perpendicular stubs meeting at a seam; a crossing drew as a vertical tile
	 * with the east-west run dead-ending into it. Nothing showed it because
	 * nothing had yet asked the track to turn.
	 *
	 * <p>A curve at this size is an L with its corner cut, not an arc. Twelve
	 * art-pixels is too few for a radius to read as anything but lumpy, and
	 * ART-STYLE is explicit that discrete shapes are authored rather than
	 * rasterised — so each rail is drawn as two straight runs meeting where it
	 * turns into the perpendicular one. The inner rail turns tight against the
	 * corner the curve hugs and the outer sweeps wide, which is the whole of
	 * what makes a bend read as a bend.
	 *
	 * <p>The rail heads are the one place ordinary ground is allowed to be
	 * near-white: a rail in use is polished by the wheels to a shine nothing
	 * else underground has, and that shine is the entire silhouette. Everything
	 * else here is deliberately drab so the bright lines carry it.
	 */
	public static int rail(int mask, int ai, int aj, int px, int py) {
		if (railHead(mask, ai, aj)) {
			return RAMP[CLS_STEELWALL][2]; // polished steel, the run's signature
		}
		// The web's shadow: one pixel east of a rail running north-south, one
		// south of a rail running east-west -- the same light the whole world
		// is lit by, applied to a very small raised thing.
		if (railHead(mask, ai - 1, aj) || railHead(mask, ai, aj - 1)) {
			return RAMP[CLS_RAIL][0];
		}
		// Sleepers lie across the run, so a straight north-south track has them
		// horizontal and an east-west one vertical. A junction has no single
		// run to lie across; it gets the east-west bed, and the rails crossing
		// over it are what the eye reads anyway.
		boolean vertical = (mask & (RAIL_N | RAIL_S)) != 0 && (mask & (RAIL_E | RAIL_W)) == 0;
		boolean sleeper = Math.floorMod(vertical ? aj : ai, 4) < 2;
		if (sleeper) {
			return hash01(px >> 1, py, 76) < 0.25 ? RAMP[CLS_RAIL][0] : RAMP[CLS_RAIL][1];
		}
		double g = hash01(px, py >> 1, 77); // ballast: coarse, quiet grit
		return g < 0.14 ? RAMP[CLS_RAIL][0] : (g > 0.9 ? RAMP[CLS_RAIL][2] : RAMP[CLS_RAIL][1]);
	}

	/**
	 * Whether the art-pixel at {@code (ai, aj)} is rail head, for a tile whose
	 * run continues into the sides named by {@code mask}. Out-of-tile
	 * coordinates answer false, which is what makes the web-shadow lookup above
	 * safe at the tile's north and west edges.
	 */
	private static boolean railHead(int mask, int ai, int aj) {
		if (ai < 0 || aj < 0 || ai > 11 || aj > 11) {
			return false;
		}
		boolean n = (mask & RAIL_N) != 0, e = (mask & RAIL_E) != 0;
		boolean s = (mask & RAIL_S) != 0, w = (mask & RAIL_W) != 0;
		int arms = (n ? 1 : 0) + (e ? 1 : 0) + (s ? 1 : 0) + (w ? 1 : 0);
		boolean onV = ai == RAIL_A || ai == RAIL_B; // on a north-south rail line
		boolean onH = aj == RAIL_A || aj == RAIL_B; // on an east-west rail line

		if (arms == 2 && !(n && s) && !(e && w)) {
			// A curve. The inner rail is the one on the side the track leaves
			// by: it turns tight against that corner, and the outer sweeps
			// wide. Each rail stops where it meets the perpendicular rail it
			// becomes, which is what joins the two arms into one bend.
			int innerV = e ? RAIL_B : RAIL_A; // vertical rail nearer the exit
			int outerV = e ? RAIL_A : RAIL_B;
			int innerH = n ? RAIL_A : RAIL_B; // horizontal rail nearer the exit
			int outerH = n ? RAIL_B : RAIL_A;
			boolean vertArm = n
					? (aj <= (ai == innerV ? innerH : outerH))
					: (aj >= (ai == innerV ? innerH : outerH));
			boolean horzArm = e
					? (ai >= (aj == innerH ? innerV : outerV))
					: (ai <= (aj == innerH ? innerV : outerV));
			return (onV && vertArm) || (onH && horzArm);
		}
		if (arms == 1) {
			// A stub: the rails run in from their edge and stop at a buffer,
			// drawn as a bar laid across both of them. Track has to end
			// somewhere, and ending in mid-ballast reads as unfinished art.
			int stop = 8;
			if (n) {
				return (onV && aj <= stop) || (aj == stop && ai >= RAIL_A && ai <= RAIL_B);
			}
			if (s) {
				return (onV && aj >= 11 - stop) || (aj == 11 - stop && ai >= RAIL_A && ai <= RAIL_B);
			}
			if (e) {
				return (onH && ai >= 11 - stop) || (ai == 11 - stop && aj >= RAIL_A && aj <= RAIL_B);
			}
			return (onH && ai <= stop) || (ai == stop && aj >= RAIL_A && aj <= RAIL_B);
		}
		// Straights, points and crossings: every arm present runs the full
		// width of the tile, and where they meet they simply cross. A frog and
		// check rails would be the real thing, and at twelve pixels they would
		// be three grey specks -- the crossing rails already say "junction".
		boolean any = false;
		if ((n || s) && onV) {
			any = true;
		}
		if ((e || w) && onH) {
			any = true;
		}
		if (arms == 0) {
			any = onH; // a lone tile: draw it as a scrap of east-west track
		}
		return any;
	}

	/**
	 * The cross-section top of a server rack: a dark cabinet of stacked
	 * blade slots, a vented flank, and a column of indicator lamps.
	 *
	 * <p>It is drawn as a wall top -- this is a solid, and it obeys the raised
	 * grammar like every other mass -- but it is the darkest built thing in the
	 * world on purpose. A rack absorbs light where concrete and steel bounce
	 * it, so a room full of them reads as a hole in the deck's brightness, and
	 * the lamps are the only thing in that hole with any value at all.
	 *
	 * <p>The lamps use the reserved indicator family rather than inventing a
	 * colour, and they are hash-gated so a bank of racks blinks in an
	 * irregular pattern that is nonetheless fixed per world position -- machine
	 * rooms should look busy, not animated.
	 */
	public static int serverRack(int ai, int aj, int px, int py, boolean litEdge) {
		// Blade slots: 2-px shelves stacked up the face, with a thin dark gap
		// between each. The regularity is the tell, as with masonry courses.
		boolean gap = Math.floorMod(aj, 3) == 0;
		if (ai == 1 || ai == 10) {
			return RAMP[CLS_SERVER][0]; // cabinet uprights
		}
		if (ai >= 8) {
			// The lamp column, down the cabinet's east edge.
			if (!gap && hash01(px, py >> 1, 78) > 0.62) {
				return hash01(px, py, 79) > 0.5 ? LAMP_LIT : LAMP_DIM;
			}
			return RAMP[CLS_SERVER][gap ? 0 : 1];
		}
		if (gap) {
			return RAMP[CLS_SERVER][0]; // the shadow between blades
		}
		// The blade faces themselves, lifted on the lit north edge like any
		// raised mass, and vented with a fine hash grille.
		int idx = (litEdge && aj <= 1) ? 2 : 1;
		return hash01(px >> 1, py, 80) < 0.18 ? RAMP[CLS_SERVER][0] : RAMP[CLS_SERVER][idx];
	}

	/**
	 * Loading deck: the same steel plate as the rest of the facility, laid in
	 * bigger panels and worn brighter by whatever was dragged across it —
	 * chequerplate tread, scuffed smooth along the lines of travel.
	 *
	 * <p>Deliberately a near neighbour of {@link #plate} rather than a new
	 * material. A loading bay is not made of something else; it is the same
	 * deck that has had a harder life, and saying that with panel size and wear
	 * rather than with a different colour is what keeps the facility reading as
	 * one building.
	 */
	public static int treadPlate(int px, int py) {
		int S = 12; // one broad panel per tile, against plate's 6
		int mx = Math.floorMod(px, S), my = Math.floorMod(py, S);
		if (mx == 0 || my == 0) {
			return RAMP[CLS_TREADPLATE][0]; // panel seam
		}
		// The tread: a lozenge every 3 px, offset row to row so the pattern
		// reads as chequerplate rather than as a grid.
		int lx = Math.floorMod(px + (Math.floorDiv(py, 3) & 1) * 2, 3);
		int ly = Math.floorMod(py, 3);
		if (lx == 1 && ly == 1) {
			return RAMP[CLS_TREADPLATE][2]; // a raised nub catching the light
		}
		if (lx == 1 && ly == 2) {
			return RAMP[CLS_TREADPLATE][0]; // and its shadow
		}
		// Wear: broad smooth scuffs where the traffic ran, hashed coarsely so
		// they read as paths rather than as noise.
		double wear = Utils.noise2(px * 0.08, py * 0.16, 0.5);
		return wear > 0.62 ? RAMP[CLS_TREADPLATE][2] : RAMP[CLS_TREADPLATE][1];
	}

	/**
	 * Lit grating: a walkway grille with light coming up through it.
	 *
	 * <p>The counterpart to the catwalk, and the contrast is the point. A
	 * catwalk's gaps show the void and are therefore dark; these show a lit
	 * plenum underneath and are therefore bright. Same grille, opposite
	 * reading, and a body can tell at a glance whether the hole under its feet
	 * goes anywhere.
	 *
	 * <p>The light is the ramp's own highlight rather than a new colour, and it
	 * only ever appears in the gaps — the bars stay metal. Painting the whole
	 * tile pale would make it a glowing floor instead of a floor with light
	 * beneath it.
	 */
	public static int litGrate(int ai, int aj, int px, int py) {
		boolean bar = Math.floorMod(aj, 4) < 2; // grille bars, across the walk
		boolean stringer = Math.floorMod(ai, 6) == 0; // the members they sit on
		if (stringer) {
			return RAMP[CLS_LIGHTGRATE][0];
		}
		if (bar) {
			// A bar, lit along its northern edge like every raised thing.
			return Math.floorMod(aj, 4) == 0 ? RAMP[CLS_LIGHTGRATE][2] : RAMP[CLS_LIGHTGRATE][1];
		}
		// The gap: light from below, dithered so it reads as glow through a
		// grille rather than as a flat pale stripe.
		return hash01(px, py, 81) < 0.72 ? LAMP_LIT : RAMP[CLS_LIGHTGRATE][2];
	}

	/**
	 * Collapsed deck: plate under a fall of ceiling. Concrete rubble and dust
	 * over steel, with the deck still showing through in patches.
	 *
	 * <p>Built as two materials fighting rather than as one new one, because
	 * that is what a collapse is: the floor is still there, and something else
	 * is now on top of it. The patches where plate wins are what stop it
	 * reading as a natural rubble field that wandered indoors.
	 */
	public static int collapsedDeck(double wx, double wy, int px, int py) {
		double fall = Utils.noise2(wx + 311, wy + 47, 0.7);
		if (fall < 0.42) {
			return plate(px, py); // deck still showing between the debris
		}
		// Concrete chunks: 2-px clusters, never lone pixels, with dust between.
		double g = hash01(px >> 1, py >> 1, 82);
		if (g > 0.86) {
			return RAMP[CLS_COLLAPSE][2]; // a lit chunk face
		}
		if (g < 0.2) {
			return RAMP[CLS_COLLAPSE][0]; // the shadow under one
		}
		return RAMP[CLS_COLLAPSE][1];
	}

	/**
	 * Coolant run: heavy pipework carrying the facility's cold side, rimed with
	 * frost and dripping condensate onto the deck around it.
	 *
	 * <p>Drawn on the same lattice as {@link #pipeRun} and coloured against it:
	 * the working pipes are industrial green-grey, these are a pale blue-white.
	 * The base now has two pipe systems that are visibly different fluids,
	 * which is the whole reason this is its own tile rather than a recolour —
	 * when temperature arrives, the cold has to already be somewhere the eye
	 * has been told about.
	 *
	 * <p>The frost is the ramp's highlight, gathered on the pipe's northern
	 * face where the light does not fall, and it thins as it runs away from the
	 * lagging. No new accent: cold is a ramp, not a spark.
	 */
	public static Integer coolant(int mask, int ai, int aj, int px, int py) {
		// The same shape-from-a-mask contract as {@link #pipes}: the cold side
		// turns corners exactly as often as the hot one, and the boolean it
		// had before drew the reactor's round loop as perpendicular stubs
		// meeting at seams -- the rails' corner bug, in lagging.
		int arm = pipeArm(mask, ai, aj);
		if (arm == 0) {
			// The deck between and beside the runs, with condensate pooling.
			return hash01(px, py >> 1, 83) > 0.93 ? RAMP[CLS_COOLANT][0] : null;
		}
		boolean vertical = arm == 1;
		int arms = Integer.bitCount(mask & (RAIL_N | RAIL_E | RAIL_S | RAIL_W));
		if (arms == 1) {
			// A stub ends in a blind flange, like the working pipes' caps.
			int stop = 8;
			boolean cap = ((mask & RAIL_N) != 0 && aj == stop)
					|| ((mask & RAIL_S) != 0 && aj == 11 - stop)
					|| ((mask & RAIL_E) != 0 && ai == 11 - stop)
					|| ((mask & RAIL_W) != 0 && ai == stop);
			if (cap) {
				return RAMP[CLS_COOLANT][0];
			}
		}
		if (Math.floorMod(vertical ? py : px, 6) == 0) {
			return RAMP[CLS_COOLANT][0]; // a band clamp on the lagging
		}
		boolean face = vertical ? (ai == 3 || ai == 7) : (aj == 3 || aj == 7);
		if (face) {
			// Frost: gathers unevenly along the run, thickest in patches.
			double rime = Utils.noise2((vertical ? py : px) * 0.3 + 90, arm, 0.6);
			if (rime > 0.55 && hash01(px, py, 84) > 0.35) {
				return RAMP[CLS_COOLANT][2]; // a bloom of frost on the lagging
			}
		}
		return RAMP[CLS_COOLANT][face ? 2 : 1];
	}

	/**
	 * Heat exchanger: a finned grille sunk into the deck, where the plant puts
	 * the heat it has taken out of everything else.
	 *
	 * <p>The counterpart to the coolant run, and it borrows the caves'
	 * {@link #VENT_EMBER} rather than inventing a warm colour of its own. That
	 * is deliberate: the world should have exactly one "this is hot", whether
	 * the heat came out of the rock or out of a machine. A geothermal vent and
	 * a heat exchanger are the same fact about a place, arrived at differently.
	 *
	 * <p>The ember only ever shows deep between the fins. Heat is glimpsed
	 * through a grille, not radiated off its face, and keeping the accent down
	 * in the gaps is what stops the tile reading as lava in a box.
	 */
	public static int heatExchanger(int ai, int aj, int px, int py) {
		if (ai == 0 || ai == 11 || aj == 0 || aj == 11) {
			return RAMP[CLS_EXCHANGER][0]; // the housing rim, sunk into the deck
		}
		boolean fin = Math.floorMod(aj, 3) != 2; // fins across the run, gaps between
		if (fin) {
			// A fin: lit on its north edge, sooty along the rest.
			int idx = Math.floorMod(aj, 3) == 0 ? 2 : 1;
			return hash01(px >> 1, py, 85) < 0.15 ? RAMP[CLS_EXCHANGER][0] : RAMP[CLS_EXCHANGER][idx];
		}
		// The gap between fins: the glow, and only here.
		return hash01(px, py, 86) < 0.45 ? VENT_EMBER : RAMP[CLS_EXCHANGER][0];
	}

	private static int lighten2(int rgb, double f) {
		int r = Math.min(255, (int) (((rgb >> 16) & 255) * f));
		int g = Math.min(255, (int) (((rgb >> 8) & 255) * f));
		int b = Math.min(255, (int) ((rgb & 255) * f));
		return (r << 16) | (g << 8) | b;
	}

	private static int darken(int rgb, double f) {
		int r = (int) (((rgb >> 16) & 255) * f);
		int g = (int) (((rgb >> 8) & 255) * f);
		int b = (int) ((rgb & 255) * f);
		return (r << 16) | (g << 8) | b;
	}

	/** Deterministic integer-lattice hash to [0,1): {@link Hash#unit(int, int, int)},
	 *  kept under this name for the painters and the world generator that
	 *  draw with it. */
	public static double hash01(int x, int y, int s) {
		return Hash.unit(x, y, s);
	}

	/** A specific ramp shade (0 shadow, 1 base, 2 highlight) for a class. */
	public static int rampColor(int cls, int idx) {
		return RAMP[cls][idx];
	}

	private static final int VARIANTS = 3;
	private static final int FIELD_TILES = 4; // mottle field spans this many tiles before repeating
	private static boolean ready = false;

	private static BufferedImage[][] stipple;   // [thin level 0..1][variant]
	private static BufferedImage[] mottleField; // [lush level 0..1] big seamless world-space field
	private static BufferedImage[] edgeMask;    // [16] per-tile alpha ramp to fade edges
	private static BufferedImage mottleTmp;     // reused scratch for edge-faded mottle tiles
	private static BufferedImage featherTmp;    // reused scratch for edge-feathered opaque fills
	private static BufferedImage waterField;    // big seamless world-space ripple field
	private static BufferedImage[] mud;
	private static BufferedImage[] cover;

	private GroundTextures() {
	}

	public static void ensure() {
		if (ready) {
			return;
		}
		int ts = ResourceManager.tileSize;
		int big = FIELD_TILES * ts;
		Random rng = new Random(0x6C9A11E5L); // dedicated: not the sim RNG

		stipple = new BufferedImage[2][VARIANTS];
		for (int l = 0; l < 2; l++) {
			for (int v = 0; v < VARIANTS; v++) {
				stipple[l][v] = makeStipple(ts, l == 0 ? 55 : 105, rng);
			}
		}
		mottleField = new BufferedImage[2];
		mottleField[0] = makeMottleField(big, ts, 12 * FIELD_TILES * FIELD_TILES, rng);
		mottleField[1] = makeMottleField(big, ts, 20 * FIELD_TILES * FIELD_TILES, rng);
		edgeMask = new BufferedImage[16];
		for (int m = 0; m < 16; m++) {
			edgeMask[m] = makeEdgeMask(ts, m);
		}
		mottleTmp = new BufferedImage(ts, ts, BufferedImage.TYPE_INT_ARGB);
		featherTmp = new BufferedImage(ts, ts, BufferedImage.TYPE_INT_ARGB);
		waterField = makeWaterField(big, ts, rng);

		mud = new BufferedImage[VARIANTS];
		cover = new BufferedImage[VARIANTS];
		for (int v = 0; v < VARIANTS; v++) {
			mud[v] = makeMud(ts, rng);
			cover[v] = makeCover(ts, rng);
		}
		ready = true;
	}

	/** Grass density level for a vegetation fraction: -1 bare, 0-1 stipple, 2-3 mottle. */
	public static int grassLevel(double veg) {
		if (veg < 0.12) {
			return -1;
		}
		return veg < 0.35 ? 0 : veg < 0.6 ? 1 : veg < 0.85 ? 2 : 3;
	}

	public static boolean isMottle(int level) {
		return level >= 2;
	}

	/** The transparent stipple overlay (thin grass) for a level/variant. */
	public static BufferedImage stipplePattern(int level, int variant) {
		ensure();
		int v = (variant & 0x7fffffff) % VARIANTS;
		return stipple[Math.min(1, level)][v];
	}

	/**
	 * Draws the lush mottle overlay for one tile, sampled from the continuous
	 * world-space field at (worldX, worldY) so it joins its mottle neighbours.
	 * {@code edgeMask} (bits N=1, E=2, S=4, W=8) fades the overlay on edges that
	 * face thinner grass.
	 */
	public static void drawMottle(Graphics2D g, int sx, int sy, int ts, int level,
			int worldX, int worldY, int edgeMaskBits) {
		ensure();
		BufferedImage field = mottleField[level - 2];
		int big = FIELD_TILES * ts;
		int srcX = Math.floorMod(worldX * ts, big);
		int srcY = Math.floorMod(worldY * ts, big);
		if ((edgeMaskBits & 15) == 0) {
			g.drawImage(field, sx, sy, sx + ts, sy + ts, srcX, srcY, srcX + ts, srcY + ts, null);
			return;
		}
		Graphics2D tg = mottleTmp.createGraphics();
		tg.setComposite(AlphaComposite.Src); // overwrite the scratch with this window
		tg.drawImage(field, 0, 0, ts, ts, srcX, srcY, srcX + ts, srcY + ts, null);
		tg.setComposite(AlphaComposite.DstIn); // keep dst alpha * ramp
		tg.drawImage(edgeMask[edgeMaskBits & 15], 0, 0, null);
		tg.dispose();
		g.drawImage(mottleTmp, sx, sy, null);
	}

	/**
	 * Fills a tile with an opaque colour or texture, but fades ({@code edgeMask}
	 * bits N=1, E=2, S=4, W=8) the edges that face a different terrain, so the
	 * fill melts into whatever substrate is already drawn underneath rather than
	 * ending in a hard straight tile seam. Interior tiles (mask 0) draw the plain
	 * opaque fill unchanged. Pass a colour or an image; the other is null.
	 */
	public static void drawFeathered(Graphics2D g, int sx, int sy, int ts,
			Color color, BufferedImage img, int edgeMaskBits) {
		ensure();
		if ((edgeMaskBits & 15) == 0) {
			if (img != null) {
				g.drawImage(img, sx, sy, ts, ts, null);
			} else {
				g.setColor(color);
				g.fillRect(sx, sy, ts, ts);
			}
			return;
		}
		Graphics2D tg = featherTmp.createGraphics();
		tg.setComposite(AlphaComposite.Src); // overwrite the scratch fully
		if (img != null) {
			tg.drawImage(img, 0, 0, ts, ts, null);
		} else {
			tg.setColor(color);
			tg.fillRect(0, 0, ts, ts);
		}
		tg.setComposite(AlphaComposite.DstIn); // keep dst alpha * ramp
		tg.drawImage(edgeMask[edgeMaskBits & 15], 0, 0, null);
		tg.dispose();
		g.drawImage(featherTmp, sx, sy, null);
	}

	/** Opaque per-tile texture for mud/cover, else null. */
	public static BufferedImage terrain(Tile t, int hash) {
		ensure();
		int v = (hash & 0x7fffffff) % VARIANTS;
		switch (t.getType()) {
		case TYPE_MUD:
			return mud[v];
		case TYPE_COVER:
			return cover[v];
		default:
			return null;
		}
	}

	/**
	 * Draws the water ripple overlay for one tile, sampled from the continuous
	 * world-space field at (worldX, worldY) so ripples flow across water tiles.
	 * The caller fills {@link #WATER_BLUE} first.
	 */
	public static void drawWater(Graphics2D g, int sx, int sy, int ts, int worldX, int worldY) {
		ensure();
		int big = FIELD_TILES * ts;
		int srcX = Math.floorMod(worldX * ts, big);
		int srcY = Math.floorMod(worldY * ts, big);
		g.drawImage(waterField, sx, sy, sx + ts, sy + ts, srcX, srcY, srcX + ts, srcY + ts, null);
	}

	// ---- generators --------------------------------------------------------

	private static Graphics2D gfx(BufferedImage img) {
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		return g;
	}

	/**
	 * Dots as top-down grass grain, transparent-backed. Dense and fairly high
	 * contrast (bright tips + dark shade) so thin grass clearly reads as a
	 * stippled texture rather than flat green -- it has to stay legible under the
	 * global scanline overlay the view composites on top.
	 */
	private static BufferedImage makeStipple(int ts, int count, Random rng) {
		BufferedImage img = new BufferedImage(ts, ts, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = gfx(img);
		for (int i = 0; i < count; i++) {
			int x = rng.nextInt(ts), y = rng.nextInt(ts), r = 2 + rng.nextInt(3);
			boolean light = rng.nextBoolean();
			g.setColor(light ? new Color(116, 200, 112, 230) : new Color(18, 56, 26, 230));
			g.fillOval(x, y, r, r);
		}
		g.dispose();
		return img;
	}

	/**
	 * One large toroidally seamless field of organic light/dark blotches. Blobs
	 * are placed over [0, big) and drawn at the nine period offsets so the field
	 * wraps; the image is padded by one tile so any tile-window inside it is
	 * fully readable. Tiles sample contiguous windows, so blobs cross boundaries.
	 */
	private static BufferedImage makeMottleField(int big, int ts, int blobs, Random rng) {
		BufferedImage img = new BufferedImage(big + ts, big + ts, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = gfx(img);
		for (int i = 0; i < blobs; i++) {
			int x = rng.nextInt(big), y = rng.nextInt(big);
			int r = ts / 6 + rng.nextInt(ts / 3);
			boolean light = rng.nextBoolean();
			g.setColor(light ? new Color(84, 168, 92, 80) : new Color(24, 72, 34, 95));
			for (int ox = -big; ox <= big; ox += big) {
				for (int oy = -big; oy <= big; oy += big) {
					g.fillOval(x - r / 2 + ox, y - r / 2 + oy, r, r);
				}
			}
		}
		g.dispose();
		return img;
	}

	/** White mask whose alpha ramps to 0 on each flagged edge (N=1,E=2,S=4,W=8). */
	private static BufferedImage makeEdgeMask(int ts, int mask) {
		BufferedImage img = new BufferedImage(ts, ts, BufferedImage.TYPE_INT_ARGB);
		int fade = ts / 4;
		for (int y = 0; y < ts; y++) {
			for (int x = 0; x < ts; x++) {
				double f = 1.0;
				if ((mask & 1) != 0) {
					f = Math.min(f, y / (double) fade);
				}
				if ((mask & 2) != 0) {
					f = Math.min(f, (ts - 1 - x) / (double) fade);
				}
				if ((mask & 4) != 0) {
					f = Math.min(f, (ts - 1 - y) / (double) fade);
				}
				if ((mask & 8) != 0) {
					f = Math.min(f, x / (double) fade);
				}
				if (f > 1) {
					f = 1;
				}
				int a = (int) (255 * f);
				img.setRGB(x, y, (a << 24) | 0xFFFFFF);
			}
		}
		return img;
	}

	/**
	 * One large seamless top-down water surface, transparent-backed (drawn over
	 * the {@link #WATER_BLUE} base). Not ripple lines (which read side-on) but a
	 * satellite look: subtle low-contrast reflectance/depth mottle plus a sparse
	 * scatter of bright sun-glint specks. Blobs are drawn at the nine period
	 * offsets so the field wraps; tiles sample contiguous windows, so it flows
	 * continuously across water tiles.
	 */
	private static BufferedImage makeWaterField(int big, int ts, Random rng) {
		BufferedImage img = new BufferedImage(big + ts, big + ts, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = gfx(img);
		int blobs = 14 * FIELD_TILES * FIELD_TILES;
		for (int i = 0; i < blobs; i++) {
			int x = rng.nextInt(big), y = rng.nextInt(big);
			int r = ts / 4 + rng.nextInt(ts / 2);
			boolean light = rng.nextBoolean();
			g.setColor(light ? new Color(120, 175, 230, 30) : new Color(16, 50, 118, 48));
			for (int ox = -big; ox <= big; ox += big) {
				for (int oy = -big; oy <= big; oy += big) {
					g.fillOval(x - r / 2 + ox, y - r / 2 + oy, r, r);
				}
			}
		}
		int glints = 3 * FIELD_TILES * FIELD_TILES; // specular sun sparkle
		for (int i = 0; i < glints; i++) {
			int x = rng.nextInt(big), y = rng.nextInt(big);
			int r = 2 + rng.nextInt(3);
			g.setColor(new Color(205, 232, 255, 90 + rng.nextInt(90)));
			for (int ox = -big; ox <= big; ox += big) {
				for (int oy = -big; oy <= big; oy += big) {
					g.fillOval(x - r / 2 + ox, y - r / 2 + oy, r, r);
				}
			}
		}
		g.dispose();
		return img;
	}

	/** Opaque brown with scattered darker/lighter speckle. */
	private static BufferedImage makeMud(int ts, Random rng) {
		BufferedImage img = new BufferedImage(ts, ts, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = gfx(img);
		g.setColor(new Color(96, 70, 44, 240));
		g.fillRect(0, 0, ts, ts);
		for (int i = 0; i < 40; i++) {
			int x = rng.nextInt(ts), y = rng.nextInt(ts), r = 1 + rng.nextInt(3);
			int d = rng.nextInt(50) - 25;
			g.setColor(new Color(clamp(96 + d), clamp(70 + d), clamp(44 + d), 200));
			g.fillOval(x, y, r, r);
		}
		g.dispose();
		return img;
	}

	/**
	 * Dense dark canopy, top-down: a shadowy green base with many overlapping
	 * clumps so it reads as a thicket you can hide in (it blocks sight), distinct
	 * from open grass by being darker and busier -- no side-view blades.
	 */
	private static BufferedImage makeCover(int ts, Random rng) {
		BufferedImage img = new BufferedImage(ts, ts, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = gfx(img);
		g.setColor(new Color(26, 72, 34, 245));
		g.fillRect(0, 0, ts, ts);
		// Overlapping blobs -> a bushy canopy seen from above.
		for (int i = 0; i < 64; i++) {
			int x = rng.nextInt(ts), y = rng.nextInt(ts);
			int r = ts / 8 + rng.nextInt(ts / 4);
			boolean light = rng.nextInt(3) == 0;
			g.setColor(light ? new Color(66, 146, 72, 110) : new Color(15, 52, 24, 140));
			g.fillOval(x - r / 2, y - r / 2, r, r);
		}
		// A few bright tips for sparkle, still round (no strokes).
		for (int i = 0; i < 10; i++) {
			int x = rng.nextInt(ts), y = rng.nextInt(ts), r = 1 + rng.nextInt(2);
			g.setColor(new Color(120, 200, 120, 150));
			g.fillOval(x, y, r, r);
		}
		g.dispose();
		return img;
	}

	private static int clamp(int v) {
		return v < 0 ? 0 : (v > 255 ? 255 : v);
	}
}
