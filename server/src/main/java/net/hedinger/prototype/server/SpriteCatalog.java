package net.hedinger.prototype.server;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import net.hedinger.prototype.engine.LayerRenderer;
import net.hedinger.prototype.engine.ProcCreature;
import net.hedinger.prototype.engine.ResourceManager;
import net.hedinger.prototype.engine.Tile;
import net.hedinger.prototype.engine.Utils;
import net.hedinger.prototype.engine.World;
import net.hedinger.prototype.entities.Genome;

/**
 * The art-system catalog behind {@code /sprites}: a static reference of every
 * visual the renderer can produce — ground textures, furniture and items with
 * their state changes, and distinct samples of the procedural creature space —
 * rendered through the REAL pipeline (staged mini-worlds through the layer
 * bake and the entity painters; creatures through {@link ProcCreature}), so
 * the catalog can never drift from what the world actually draws.
 *
 * <p>Everything is pre-rendered ONCE at server startup, before the live
 * simulation thread exists: catalog worlds tick and draw from the shared
 * engine RNG, and rendering them mid-run would perturb the live world's
 * deterministic stream (seed + command log ⇒ same world). Rendered bytes are
 * served from memory ever after.
 */
final class SpriteCatalog {

	/** Fixed seed for the catalog's own staging, so its samples never vary. */
	private static final long CATALOG_SEED = 424242;

	private final Map<String, byte[]> assets = new LinkedHashMap<>();
	// Captions and layout accumulated while baking. Nothing reads it any more:
	// this class had a page() that rendered a second, java-flavoured catalog, and
	// that page is gone -- /sprites is now the single catalog, drawn by the client
	// that draws the world. What survives here is the BAKING, because the client
	// page composites several of these images. Kept rather than unpicked so the
	// section()/add() helpers still read as a description of what is being baked.
	private final StringBuilder body = new StringBuilder();

	static SpriteCatalog render() {
		long t0 = System.currentTimeMillis();
		SpriteCatalog c = new SpriteCatalog();
		Utils.seed(CATALOG_SEED);
		// Ground bakes, and nothing else. This used to bake five sections; four
		// of them were never fetched by any page. Measured rather than guessed:
		// /help, /tiles, /help/genome and /help/body were loaded and scrolled to
		// the bottom with every request recorded, and the only images any of
		// them asked for were tile swatches, the tile-rule demos, and the four
		// empty-ground crops the concealment demo draws the CLIENT's veil over.
		// The ground swatches, the furniture, the creatures and the Java-veiled
		// bodies -- 73 of 159 bakes -- went to nobody.
		//
		// That is the web catalog working as designed, not a bug in it: every
		// entry is drawn by the code the live viewer runs, so a Java bake of the
		// same subject is a second picture of what the art ought to be. Only the
		// GROUND still has to come from here, because the ground genuinely is
		// baked server-side and shipped as PNG.
		c.concealmentGrounds();
		c.tileCatalog();
		System.out.println("sprite catalog: " + c.assets.size() + " assets in "
				+ (System.currentTimeMillis() - t0) + " ms");
		return c;
	}

	/** Asset bytes by file name ("ground_grass.png"), or null. */
	byte[] asset(String file) {
		return assets.get(file);
	}

	static String contentType(String file) {
		return file.endsWith(".gif") ? "image/gif" : "image/png";
	}

	// ---- sections ----------------------------------------------------------

	/**
	 * Concealment: a body standing in a walkable sight-blocker is part-hidden
	 * by the tile's own re-stamped pixels ({@code Grid.renderConcealment}).
	 * Each scene is baked twice from the same staged world — empty ground,
	 * then with an inert occupant — so the web catalog can run ITS veil code
	 * over the identical ground image and sit the result beside this one.
	 */
	private void concealmentGrounds() {
		// Empty ground only. This baked a second image per cover type -- the same
		// scene with an occupant, veiled by the JAVA concealment pass -- so the page
		// could sit the two side by side. The page never asked for it: it takes the
		// empty crop and runs the CLIENT's veil over it, which is the whole point of
		// a catalog whose rule is that every entry is drawn by the code the viewer
		// runs. A Java-veiled body was a picture of what the veil ought to look like.
		//
		// Only the three the page actually loops over are baked. Tall grass and
		// scrub were added here and never added there, so they baked into nothing.
		concealGround("canopy", Tile.TileType.TYPE_COVER);
		concealGround("reeds", Tile.TileType.TYPE_REEDS);
		concealGround("duct", Tile.TileType.TYPE_DUCT);
		concealGround("sedge", Tile.TileType.TYPE_SEDGE);
		// The four waters, for the glint demo: the client sparkles each in its
		// own way over the server's own bake of it.
		concealGround("water", Tile.TileType.TYPE_WATER);
		concealGround("shallows", Tile.TileType.TYPE_SHALLOWS);
		concealGround("pool", Tile.TileType.TYPE_POOL);
		concealGround("mire", Tile.TileType.TYPE_MIRE);
		bedGround();
		ventGround();
		mineralGrounds();
	}

	/**
	 * A clean 4x4 crop of mycelium mat, with nothing standing in it.
	 *
	 * <p>Not a concealment pair and not a ground swatch: it exists so the web
	 * catalog can draw the mushroom vegetation sprites over the ground they
	 * actually grow on. The mat and the fruiting bodies are one reading — the
	 * mat says a tile is a fungus bed, the caps say how much is left on it —
	 * and showing the caps over a flat tone, which is what the catalog did,
	 * proves the transparency but hides the only thing worth checking: whether
	 * the crop reads against its own substrate.
	 */
	private void bedGround() {
		World w = stage(8, 8);
		fill(w, Tile.TileType.TYPE_FUNGUS);
		w.alignTiles();
		int ts = ResourceManager.tileSize;
		BufferedImage img = frame(w, LayerBaker.chunkRenderer(w));
		assets.put("fungus_bed_ground.png", png(img.getSubimage(2 * ts, 2 * ts, 4 * ts, 4 * ts)));
	}

	/** A 5x5 crop of cave stone with one vent mouth in the middle, for the
	 *  web catalog's steam: the puffs drawn over the ground they rise from. */
	private void ventGround() {
		World w = stage(7, 7);
		for (int x = 1; x <= 5; x++) {
			for (int y = 1; y <= 5; y++) {
				w.setTile(x, y, 0, x == 3 && y == 3 ? Tile.TileType.TYPE_VENT : Tile.TileType.TYPE_STONE);
			}
		}
		w.alignTiles();
		int ts = ResourceManager.tileSize;
		assets.put("vent_ground.png", png(frame(w, LayerBaker.chunkRenderer(w)).getSubimage(ts, ts, 5 * ts, 5 * ts)));
	}

	/** 5x5 crops for the web catalog's live magma and crystals: a magma pool
	 *  in a basalt bank, and a crystal formation in its bed and shards. */
	private void mineralGrounds() {
		int ts = ResourceManager.tileSize;
		World w = stage(7, 7);
		for (int x = 1; x <= 5; x++) {
			for (int y = 1; y <= 5; y++) {
				boolean pool = x >= 2 && x <= 4 && y >= 2 && y <= 4;
				w.setTile(x, y, 0, pool || (x == 5 && y == 3) ? Tile.TileType.TYPE_MAGMA : Tile.TileType.TYPE_BASALT);
			}
		}
		w.alignTiles();
		assets.put("magma_ground.png", png(frame(w, LayerBaker.chunkRenderer(w)).getSubimage(ts, ts, 5 * ts, 5 * ts)));
		World c = stage(7, 7);
		for (int x = 1; x <= 5; x++) {
			for (int y = 1; y <= 5; y++) {
				int d = Math.max(Math.abs(x - 3), Math.abs(y - 3));
				c.setTile(x, y, 0, d == 0 ? Tile.TileType.TYPE_CRYSTAL
						: d == 1 ? Tile.TileType.TYPE_CRYSTAL_BED : Tile.TileType.TYPE_CRYSTAL_SPARSE);
			}
		}
		c.alignTiles();
		assets.put("crystal_ground.png", png(frame(c, LayerBaker.chunkRenderer(c)).getSubimage(ts, ts, 5 * ts, 5 * ts)));
	}

	private void concealGround(String name, Tile.TileType type) {
		World w = stage(7, 7);
		for (int x = 1; x <= 5; x++) {
			for (int y = 1; y <= 5; y++) {
				w.setTile(x, y, 0, type);
			}
		}
		w.alignTiles();
		int ts = ResourceManager.tileSize;
		BufferedImage ground = frame(w, LayerBaker.chunkRenderer(w)).getSubimage(ts, ts, 5 * ts, 5 * ts);
		assets.put(name + "_ground.png", png(ground));
	}

	// ---- furniture ---------------------------------------------------------

	// ---- creatures ---------------------------------------------------------

	/** A deterministic genome at a chosen point of the phenotype space. */
	/**
	 * The bodies the help page shows, as SHAPE KEYS rather than pictures.
	 *
	 * <p>The page used to be handed baked GIFs of these. It is the viewer's own
	 * renderer that decides what a creature looks like — it stamps the server's
	 * colour-neutral atlas and tints it — so a GIF baked down a second path was a
	 * picture of what the art ought to be rather than of what anyone sees. These
	 * are registered so an atlas is servable for each, and the page draws them the
	 * way the live world does.
	 *
	 * <p>Every plan appears, including the two no clade selects: a reference that
	 * shows only what happens to be alive is a census, not a reference.
	 */
	static java.util.List<java.util.Map<String, Object>> referenceBodies() {
		java.util.List<java.util.Map<String, Object>> out = new java.util.ArrayList<>();
		String[] planNames = { "grazer", "parasite", "wedge", "scavenger", "hunter", "ragged" };
		boolean[] worn = { true, true, false, true, true, false };
		for (int f = 0; f < planNames.length; f++) {
			Genome g = sample(11, 0.05, false, 0, new double[] { 0.5, 0.6, 0.4 });
			ProcCreature.Phenotype ph = ProcCreature.phenotype(g);
			ph.form = f; // reach the plans the clade mapping cannot express
			out.add(body("plan", "plan " + f + " — " + planNames[f], ph, worn[f], 0x9BB8A0));
		}
		// Every body each clade can wear: the eight variants of its plan, at the
		// middle art radius, in one colour per clade so the only thing differing
		// down a row is the outline. Reached through the genome, not by poking the
		// phenotype: the third marker is what picks a variant in the world, and a
		// reference that took a shortcut the world cannot would show bodies the
		// world cannot grow.
		Genome.Clade[] clades = { Genome.Clade.HERBIVORE, Genome.Clade.PREDATOR,
				Genome.Clade.SCAVENGER, Genome.Clade.PARASITE };
		int[] cladeRgb = { 0x8FD046, 0xE0507A, 0xA070D0, 0x54C0A0 };
		for (int c = 0; c < clades.length; c++) {
			String clade = clades[c].wireName();
			for (int v = 0; v < ProcCreature.VARIANTS; v++) {
				Genome g = sample(9, 0.06, false, clades[c] == Genome.Clade.PREDATOR ? 0.9 : 0,
						clades[c], new double[] { 0.4, 0.5, (v + 0.5) / ProcCreature.VARIANTS });
				ProcCreature.Phenotype ph = ProcCreature.phenotype(g);
				out.add(body("variant:" + clade, ProcCreature.variantName(ph.form, ph.variant),
						ph, true, cladeRgb[c]));
			}
		}
		addSample(out, "founder grazer", 6, false, Genome.Clade.HERBIVORE,
				new double[] { 0.20, 0.50, 0.80 }, 0x5A9BD8);
		addSample(out, "tiny darter", 3, false, Genome.Clade.HERBIVORE,
				new double[] { 0.90, 0.10, 0.40 }, 0xE0507A);
		addSample(out, "bulky armoured", 14, false, Genome.Clade.HERBIVORE,
				new double[] { 0.50, 0.90, 0.20 }, 0x8FD046);
		addSample(out, "herd mother", 8, false, Genome.Clade.HERBIVORE,
				new double[] { 0.35, 0.70, 0.55 }, 0x54C0A0);
		addSample(out, "carrion eater", 7, false, Genome.Clade.SCAVENGER,
				new double[] { 0.45, 0.25, 0.65 }, 0xA070D0);
		addSample(out, "parasite", 4, false, Genome.Clade.PARASITE,
				new double[] { 0.70, 0.15, 0.30 }, 0xB07FE0);
		addSample(out, "apex predator", 11, false, Genome.Clade.PREDATOR,
				new double[] { 0.05, 0.05, 0.90 }, 0x4050E0);
		addSample(out, "flier", 5, true, Genome.Clade.HERBIVORE,
				new double[] { 0.60, 0.30, 0.10 }, 0xC07830);
		addSample(out, "winged hunter", 9, true, Genome.Clade.PREDATOR,
				new double[] { 0.15, 0.60, 0.35 }, 0x30C060);
		return out;
	}

	private static void addSample(java.util.List<java.util.Map<String, Object>> out,
			String label, double size, boolean flying, Genome.Clade clade, double[] markers, int rgb) {
		Genome g = sample(size, 0.06, flying, clade == Genome.Clade.PREDATOR ? 0.9 : 0,
				clade, markers);
		out.add(body("creature", label, ProcCreature.phenotype(g), true, rgb));
	}

	private static java.util.Map<String, Object> body(String group, String label,
			ProcCreature.Phenotype ph, boolean worn, int rgb) {
		java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
		m.put("group", group);
		m.put("label", label);
		m.put("pheno", net.hedinger.prototype.sim.PhenoRegistry.register(ph));
		m.put("worn", worn);
		m.put("rgb", rgb);
		return m;
	}

	private static Genome sample(double size, double speed, boolean flying,
			double predatory, double[] markers) {
		return sample(size, speed, flying, predatory, Genome.Clade.HERBIVORE, markers);
	}

	/** As above, for a sample whose trophic level is the point of it. Diet is what
	 *  the body plan is drawn from, so a predator sample has to say it is one --
	 *  passing a high {@code predatory} never did, and the "apex_predator" entry was
	 *  drawing a grazer under a hunter's name. */
	private static Genome sample(double size, double speed, boolean flying,
			double predatory, Genome.Clade clade, double[] markers) {
		Genome g = Genome.phenotype(size, speed, 5, 6, Math.PI / 2, 100000);
		g.flying = flying;
		g.predatory = predatory;
		g.clade = clade;
		for (int i = 0; i < g.markers.length && i < markers.length; i++) {
			g.markers[i] = markers[i];
		}
		return g;
	}

	// ---- staging & encoding ------------------------------------------------

	private static World stage(int cols, int rows) {
		World w = new World(cols, rows, 1);
		fill(w, Tile.TileType.TYPE_FLOOR);
		return w;
	}

	private static void fill(World w, Tile.TileType type) {
		for (int x = 1; x < w.getColums() - 1; x++) {
			for (int y = 1; y < w.getRows() - 1; y++) {
				w.setTile(x, y, 0, type);
			}
		}
	}

	private static BufferedImage frame(World w, LayerRenderer lr) {
		return LayerBaker.bakeLevelImage(w, lr, 0);
	}


	private static byte[] png(BufferedImage img) {
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 14);
			ImageIO.write(img, "png", out);
			return out.toByteArray();
		} catch (Exception e) {
			throw new IllegalStateException("catalog png encode failed", e);
		}
	}



	// ---- the /tiles catalog -------------------------------------------------

	/** The finished /tiles page, built once at boot beside the sprite bakes. */
	private String tilesHtml;

	String tilesPage() {
		return tilesHtml;
	}

	/**
	 * The help pages' quick navigation, as this page carries it: the same list,
	 * in the same order, that every client help page has in its HTML, with this
	 * page marked current. client/src/helpnav.css is the client's copy of the
	 * look; TheHelpPagesShareOneQuickNav holds the two lists together.
	 */
	static final String HELP_NAV = "<nav class=\"helpnav\" aria-label=\"Help\"><ul>"
			+ "<li><a href=\"/\">world</a></li><li><a href=\"/help\">help</a></li>"
			+ "<li><a href=\"/help/energy\">energy</a></li>"
			+ "<li><a href=\"/tiles\" aria-current=\"page\">tiles</a></li>"
			+ "<li><a href=\"/help/design\">design system</a></li></ul></nav>";

	/** helpnav.css, for a page that does not load the client's sheets. The bar is
	 *  not sticky: this page's own section nav is. */
	private static final String HELP_NAV_CSS = "nav.helpnav{position:static;display:block;background:none;"
			+ "backdrop-filter:none;margin:0 0 1rem;padding:0 0 .5rem;border-bottom:1px solid #2a2e36}"
			+ "nav.helpnav ul{list-style:none;margin:0;padding:0;display:flex;flex-wrap:wrap;gap:.3rem 1rem;"
			+ "font:500 13px/1.6 system-ui,sans-serif}"
			+ "nav.helpnav a{color:#7aa2f7;text-decoration:none}"
			+ "nav.helpnav a:hover{text-decoration:underline}"
			+ "nav.helpnav a:focus-visible{outline:2px solid #7aa2f7;outline-offset:2px}"
			+ "nav.helpnav a[aria-current=page]{color:#d6b16a;text-decoration:underline;"
			+ "text-underline-offset:4px;text-decoration-thickness:2px}";

	/**
	 * The functional grouping of every tile type, in page order. This is the
	 * catalog's table of contents AND its completeness gate: the method walks
	 * the whole enum and throws if any type is missing or listed twice, so a
	 * new tile cannot ship without deciding where it belongs — the same
	 * mechanism that keeps the ground painters from silently skipping one.
	 */
	static java.util.LinkedHashMap<String, Tile.TileType[]> tileGroups() {
		java.util.LinkedHashMap<String, Tile.TileType[]> g = new java.util.LinkedHashMap<>();
		g.put("Open country", new Tile.TileType[] {
				Tile.TileType.TYPE_FLOOR, Tile.TileType.TYPE_SAND, Tile.TileType.TYPE_ROCKY,
				Tile.TileType.TYPE_MUD, Tile.TileType.TYPE_RUBBLE, Tile.TileType.TYPE_BONES });
		g.put("Water", new Tile.TileType[] {
				Tile.TileType.TYPE_WATER, Tile.TileType.TYPE_SHALLOWS, Tile.TileType.TYPE_REEDS });
		g.put("Bog", new Tile.TileType[] {
				Tile.TileType.TYPE_PEAT, Tile.TileType.TYPE_SPHAGNUM, Tile.TileType.TYPE_SEDGE,
				Tile.TileType.TYPE_MIRE, Tile.TileType.TYPE_POOL });
		g.put("Flora & cover", new Tile.TileType[] {
				Tile.TileType.TYPE_TALLGRASS, Tile.TileType.TYPE_COVER,
				Tile.TileType.TYPE_SCRUB, Tile.TileType.TYPE_CACTUS });
		g.put("Rock & caves", new Tile.TileType[] {
				Tile.TileType.TYPE_WALL, Tile.TileType.TYPE_MESA, Tile.TileType.TYPE_STONE,
				Tile.TileType.TYPE_FUNGUS, Tile.TileType.TYPE_CRYSTAL,
				Tile.TileType.TYPE_CRYSTAL_BED, Tile.TileType.TYPE_CRYSTAL_SPARSE,
				Tile.TileType.TYPE_STALAGMITE, Tile.TileType.TYPE_VENT,
				Tile.TileType.TYPE_BASALT, Tile.TileType.TYPE_MAGMA,
				Tile.TileType.TYPE_LICHEN, Tile.TileType.TYPE_SALT });
		g.put("Hazardous ground", new Tile.TileType[] {
				Tile.TileType.TYPE_QUICKSAND, Tile.TileType.TYPE_SLUDGE });
		g.put("Vertical travel", new Tile.TileType[] {
				Tile.TileType.TYPE_RAMPUP, Tile.TileType.TYPE_RAMPDOWN,
				Tile.TileType.TYPE_HOLE, Tile.TileType.TYPE_SHAFT, Tile.TileType.TYPE_LIFT,
				Tile.TileType.TYPE_VOID });
		g.put("Built walls & glazing", new Tile.TileType[] {
				Tile.TileType.TYPE_WALL_BUILT, Tile.TileType.TYPE_WALL_CONCRETE,
				Tile.TileType.TYPE_WALL_STEEL, Tile.TileType.TYPE_WINDOW });
		g.put("Facility floors", new Tile.TileType[] {
				Tile.TileType.TYPE_PAVED, Tile.TileType.TYPE_PLATE,
				Tile.TileType.TYPE_TREADPLATE, Tile.TileType.TYPE_LIGHTGRATE,
				Tile.TileType.TYPE_CATWALK, Tile.TileType.TYPE_COLLAPSE,
				Tile.TileType.TYPE_HAZARD });
		g.put("Runs & lines", new Tile.TileType[] {
				Tile.TileType.TYPE_RAIL, Tile.TileType.TYPE_PIPES, Tile.TileType.TYPE_COOLANT,
				Tile.TileType.TYPE_CONVEYOR, Tile.TileType.TYPE_DUCT,
				Tile.TileType.TYPE_AIRVENT });
		g.put("Machines & fixtures", new Tile.TileType[] {
				Tile.TileType.TYPE_SWITCH, Tile.TileType.TYPE_DOCK,
				Tile.TileType.TYPE_EXCHANGER, Tile.TileType.TYPE_SERVER,
				Tile.TileType.TYPE_TURBINE, Tile.TileType.TYPE_CONSOLE });
		g.put("Furniture & remains", new Tile.TileType[] {
				Tile.TileType.TYPE_DESK, Tile.TileType.TYPE_BUNK, Tile.TileType.TYPE_WRECK });

		java.util.Set<Tile.TileType> seen = java.util.EnumSet.noneOf(Tile.TileType.class);
		for (Tile.TileType[] members : g.values()) {
			for (Tile.TileType t : members) {
				if (!seen.add(t)) {
					throw new IllegalStateException("/tiles lists " + t + " twice");
				}
			}
		}
		for (Tile.TileType t : Tile.TileType.values()) {
			if (!seen.contains(t)) {
				throw new IllegalStateException("/tiles is missing " + t
						+ " — every tile type must choose a group");
			}
		}
		return g;
	}

	private void tileCatalog() {
		StringBuilder nav = new StringBuilder();
		nav.append("<a href=\"#rules\">How tiles fit</a>");
		StringBuilder sections = new StringBuilder();
		for (java.util.Map.Entry<String, Tile.TileType[]> e : tileGroups().entrySet()) {
			String id = e.getKey().toLowerCase(java.util.Locale.ROOT)
					.replaceAll("[^a-z]+", "-");
			nav.append("<a href=\"#").append(id).append("\">")
					.append(e.getKey()).append("</a>");
			sections.append("<h2 id=\"").append(id).append("\">")
					.append(e.getKey()).append("</h2>\n<div class=tgrid>\n");
			for (Tile.TileType t : e.getValue()) {
				sections.append(tileCard(t));
			}
			sections.append("</div>\n");
		}
		tilesHtml = "<!doctype html><html><head><meta charset=utf-8>"
				+ "<meta name=viewport content=\"width=device-width, initial-scale=1\">"
				+ "<title>tiles</title><style>"
				+ "body{background:#14161a;color:#cfd3da;font:14px/1.5 system-ui,sans-serif;"
				+ "margin:0 auto;max-width:1100px;padding:16px}"
				+ "h1{font-size:22px}h2{margin-top:28px;border-bottom:1px solid #2a2e36;"
				+ "padding-bottom:4px}"
				+ "nav{position:sticky;top:0;background:#14161acc;backdrop-filter:blur(4px);"
				+ "padding:8px 0;display:flex;flex-wrap:wrap;gap:4px 12px;z-index:2}"
				+ "nav a{color:#8fb8e8;text-decoration:none;white-space:nowrap}"
				+ ".note{color:#8b909a;max-width:70ch}"
				+ ".tgrid{display:grid;grid-template-columns:repeat(auto-fill,minmax(250px,1fr));"
				+ "gap:12px}"
				+ ".tile{background:#191c22;border:1px solid #262a32;border-radius:6px;"
				+ "padding:10px}"
				+ ".tile b{font-size:15px}"
				+ ".code{color:#7d828c;font:12px ui-monospace,monospace;margin:2px 0 6px}"
				+ ".flags{display:flex;flex-wrap:wrap;gap:4px;margin-bottom:8px}"
				+ ".flag{background:#232833;border-radius:3px;padding:1px 6px;font-size:11.5px;"
				+ "color:#aab2c0}"
				+ ".flag.warn{background:#3a2a1a;color:#d8b028}"
				+ ".vrow{display:flex;flex-wrap:wrap;gap:8px}"
				+ "figure{margin:0;text-align:center}"
				+ "figure img{width:96px;height:96px;image-rendering:pixelated;"
				+ "border-radius:3px;background:#0d0e11}"
				+ "figcaption{font-size:11px;color:#8b909a}"
				+ HELP_NAV_CSS
				+ "</style></head><body>"
				+ HELP_NAV
				+ "<h1>The tile catalog</h1>"
				+ "<p class=note>Every ground type in the world, baked by the same renderer "
				+ "as the map. Each entry gives the tile's name, code name and wire value, "
				+ "its flags and its variants. A see-through swatch is an opening: the live "
				+ "client shows the level below through it. Creatures, furniture and "
				+ "mechanics are in <a href=\"/help\">help</a>.</p>"
				+ "<nav>" + nav + "</nav>"
				+ "<p class=note><b>Flags.</b> <i>walkable</i>: a body can stand here. "
				+ "<i>solid</i>: it cannot. <i>see-through</i>: solid to a body, open to "
				+ "the eye. <i>blocks sight</i>: cover or mass in the line of sight. "
				+ "<i>drops</i>: an unsupported body falls to the level below. "
				+ "<i>water</i>: open to flyers, closed to walkers. <i>slows</i>: drag "
				+ "on a reference-size body. <i>wounds</i>: "
				+ "standing here costs health. <i>grows</i>: hosts regrowing vegetation. "
				+ "<i>small bodies only</i>: a clearance gate, not a wall.</p>"
				+ tileRules()
				+ sections
				+ "</body></html>";
	}

	private String tileCard(Tile.TileType t) {
		Tile probe = new Tile(0, 0, 0, t, 0); // no-draw: the bake runs beside the live sim
		StringBuilder flags = new StringBuilder();
		if (probe.isWalkable()) {
			flag(flags, "walkable", false);
		} else if (probe.isSolid()) {
			flag(flags, "solid", false);
		}
		if (probe.isSolid() && !probe.blocksSight()) {
			flag(flags, "see-through", false);
		} else if (probe.blocksSight() && !probe.isSolid()) {
			flag(flags, "blocks sight", false);
		}
		if (probe.isDrop()) {
			flag(flags, "drops", true);
		}
		if (probe.isWater()) {
			flag(flags, "water", false);
		}
		double drag = probe.speedFactorFor(8);
		if (drag < 1.0) {
			flag(flags, "slows \u00d7" + String.format(java.util.Locale.ROOT, "%.2f", drag),
					drag < 0.35);
		}
		if (probe.isCorrosive()) {
			flag(flags, "wounds", true);
		}
		if (probe.growsVegetation()) {
			flag(flags, "grows", false);
		}
		if (t == Tile.TileType.TYPE_DUCT || t == Tile.TileType.TYPE_CRYSTAL_BED) {
			flag(flags, "small bodies only", false);
		}
		if (t == Tile.TileType.TYPE_RAMPUP) {
			flag(flags, "climbs a level", false);
		}
		if (t == Tile.TileType.TYPE_RAMPDOWN) {
			flag(flags, "descends a level", false);
		}

		StringBuilder variants = new StringBuilder();
		tileVariants(t, variants);
		return "<div class=tile><b>" + t.label() + "</b>"
				+ "<div class=code>" + t.name() + " \u00b7 " + t.getValue() + "</div>"
				+ "<div class=flags>" + flags + "</div>"
				+ "<div class=vrow>" + variants + "</div></div>\n";
	}

	private static void flag(StringBuilder out, String label, boolean warn) {
		out.append("<span class=\"flag").append(warn ? " warn" : "").append("\">")
				.append(label).append("</span>");
	}


	/**
	 * Which variants a tile shows, and how each is staged. Fertility-driven
	 * ground shows both ends of its range; autotiled runs show the shapes the
	 * mask can take; fixtures stand alone on the floor they live on; walls
	 * stand as a mass over open ground so the face and the raised read show;
	 * everything else is a plain field swatch.
	 */
	private void tileVariants(Tile.TileType t, StringBuilder out) {
		switch (t) {
		case TYPE_FLOOR:
			fieldVariant(out, t, "fertile", 1.0);
			fieldVariant(out, t, "poor", 0.25);
			return;
		case TYPE_ROCKY:
			fieldVariant(out, t, "fertile", 0.9);
			fieldVariant(out, t, "poor", 0.3);
			return;
		case TYPE_FUNGUS:
			fieldVariant(out, t, "rich bed", 0.8);
			fieldVariant(out, t, "thin bed", 0.2);
			return;
		// The two cover tiles read off SLOW world-space fields, so what they look
		// like depends on where in the world you are standing. One swatch would
		// show one stand and quietly claim it was the tile — so each is staged at
		// a place chosen for where those fields sit there. The coordinates are
		// the catalog's own staged world, not a live one; the fields are pure
		// functions of position, so the same place always bakes the same stand.
		case TYPE_REEDS:
			standVariant(out, t, "one stand of the bed — stalk carpet, cattails where they gather", 33, 26);
			standVariant(out, t, "another stand — the carpet thicker or thinner", 10, 19);
			return;
		case TYPE_COVER:
			standVariant(out, t, "a stand in fruit", 7, 13);
			standVariant(out, t, "a stand bearing nothing", 22, 27);
			return;
		case TYPE_TALLGRASS:
			standVariant(out, t, "standing sward — close blades, lit tips", 4, 28);
			standVariant(out, t, "trodden — gaps where the sward shows", 37, 39);
			return;
		case TYPE_SCRUB:
			standVariant(out, t, "thorn thicket — clumps nearly touching", 32, 4);
			standVariant(out, t, "bare pan — a clump every few paces", 19, 12);
			return;
		case TYPE_RAIL:
		case TYPE_PIPES:
		case TYPE_COOLANT:
			runVariant(out, t, "straight", RUN_STRAIGHT);
			runVariant(out, t, "elbow", RUN_ELBOW);
			runVariant(out, t, "tee", RUN_TEE);
			runVariant(out, t, "crossing", RUN_CROSS);
			return;
		case TYPE_CONVEYOR:
			// Four, not two. A belt carries one way, and the catalog showed
			// two entries only because the art could not draw the other two.
			beltVariant(out, t, "carries north", Tile.DIR_N);
			beltVariant(out, t, "carries east", Tile.DIR_E);
			beltVariant(out, t, "carries south", Tile.DIR_S);
			beltVariant(out, t, "carries west", Tile.DIR_W);
			return;
		case TYPE_CATWALK:
			// The axis is stated by the builder, and a deck wider than one
			// tile keeps its rails on its outer edges only.
			deckVariant(out, t, "one wide, east-west", 1, Tile.DIR_E);
			deckVariant(out, t, "one wide, north-south", 1, Tile.DIR_N);
			deckVariant(out, t, "three wide, east-west", 3, Tile.DIR_E);
			deckVariant(out, t, "three wide, north-south", 3, Tile.DIR_N);
			return;
		case TYPE_DUCT:
			// A duct stays two: it is a crawl-space, and a crawl-space is the
			// same passage whichever way you go along it.
			runVariant(out, t, "east-west", RUN_STRAIGHT);
			runVariant(out, t, "north-south", RUN_VERT);
			return;
		case TYPE_WALL:
			blockVariant(out, t, "mass over meadow", Tile.TileType.TYPE_FLOOR);
			return;
		case TYPE_MESA:
			blockVariant(out, t, "mass over sand", Tile.TileType.TYPE_SAND);
			return;
		case TYPE_WALL_BUILT:
		case TYPE_WALL_CONCRETE:
		case TYPE_WALL_STEEL:
		case TYPE_WINDOW:
			blockVariant(out, t, "run over paving", Tile.TileType.TYPE_PAVED);
			return;
		case TYPE_SERVER:
			blockVariant(out, t, "rack row on deck", Tile.TileType.TYPE_PLATE);
			return;
		case TYPE_STALAGMITE:
			fixtureVariant(out, t, "on cave stone", Tile.TileType.TYPE_STONE);
			return;
		case TYPE_CACTUS:
			// The ground under a cactus is sand, and that is all this page can
			// honestly show: the plant moved to the vegetation sprite layer, so
			// it is drawn by the client over this bake rather than into it. The
			// five ages it grows through are in the sprite section of /help,
			// beside the mushroom, drawn by the same code the viewer runs.
			fieldVariant(out, t, "sand — the plant is drawn live, over this", 0);
			return;
		case TYPE_SWITCH:
			fixtureVariant(out, t, "seat on deck", Tile.TileType.TYPE_PLATE);
			return;
		case TYPE_DOCK:
			fixtureVariant(out, t, "berth on deck", Tile.TileType.TYPE_PLATE);
			return;
		case TYPE_DESK:
			fixtureVariant(out, t, "on paving", Tile.TileType.TYPE_PAVED);
			return;
		case TYPE_BUNK:
			fixtureVariant(out, t, "on deck", Tile.TileType.TYPE_PLATE);
			return;
		case TYPE_WRECK:
			fixtureVariant(out, t, "in its debris", Tile.TileType.TYPE_RUBBLE);
			return;
		case TYPE_TURBINE:
			fixtureVariant(out, t, "on deck", Tile.TileType.TYPE_PLATE);
			return;
		case TYPE_CONSOLE:
			fixtureVariant(out, t, "on deck", Tile.TileType.TYPE_PLATE);
			return;
		case TYPE_LIFT:
			fieldVariant(out, t, "open lift shaft, no car", 1.0);
			return;
		case TYPE_RAMPUP:
			rampVariant(out, t, "cut into rock, climbing west");
			return;
		case TYPE_RAMPDOWN:
			rampVariant(out, t, "cut into rock, descending east");
			return;
		case TYPE_HOLE:
			fieldVariant(out, t, "bottomless opening", 1.0);
			return;
		case TYPE_SHAFT:
			fieldVariant(out, t, "open shaft", 1.0);
			return;
		case TYPE_VOID:
			// Drawn as nothing, on purpose, and the swatch says so by being
			// empty. A pit's swatch has a rim and a shaded throat because a pit
			// is an opening cut in a floor; open air was never a floor, so
			// there is no edge to draw and the catalog would be lying if it
			// invented one.
			fieldVariant(out, t, "nothing at all — the level below shows through", 1.0);
			return;
		default:
			fieldVariant(out, t, t.label(), 1.0);
		}
	}

	private static final int RUN_STRAIGHT = 0, RUN_ELBOW = 1, RUN_TEE = 2, RUN_CROSS = 3,
			RUN_VERT = 4;

	private void fieldVariant(StringBuilder out, Tile.TileType t, String cap, double fert) {
		World w = stage(8, 8);
		fill(w, t);
		for (int x = 0; x < 8; x++) {
			for (int y = 0; y < 8; y++) {
				w.getTile(x, y, 0).setFertility(fert);
			}
		}
		bakeVariant(out, w, t, cap);
	}

	/**
	 * A field swatch taken from a NAMED PLACE rather than from the origin.
	 *
	 * <p>{@link #fieldVariant} always stages an 8x8 world and crops the middle,
	 * so every swatch samples the same corner of world space. That is fine for a
	 * texture whose only variable is fertility, and wrong for one that reads a
	 * world-space field: cover and reeds would each show whichever stand happens
	 * to grow at the origin, labelled as the tile.
	 */
	private void standVariant(StringBuilder out, Tile.TileType t, String cap, int atX, int atY) {
		World w = stage(atX + 6, atY + 6);
		fill(w, t);
		w.alignTiles();
		BufferedImage img = frame(w, LayerBaker.chunkRenderer(w));
		int ts = ResourceManager.tileSize;
		String file = "tile_" + t.name().toLowerCase(java.util.Locale.ROOT) + "_"
				+ cap.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-") + ".png";
		assets.put(file, png(img.getSubimage(atX * ts, atY * ts, 4 * ts, 4 * ts)));
		out.append("<figure><img src=\"/tiles/").append(file)
				.append("\" loading=lazy><figcaption>").append(cap)
				.append("</figcaption></figure>");
	}

	private void runVariant(StringBuilder out, Tile.TileType t, String cap, int shape) {
		World w = stage(8, 8);
		fill(w, Tile.TileType.TYPE_PLATE);
		if (shape == RUN_VERT) {
			for (int y = 1; y <= 6; y++) {
				w.setTile(3, y, 0, t);
			}
		} else {
			if (shape != RUN_ELBOW) {
				for (int x = 1; x <= 6; x++) {
					w.setTile(x, 3, 0, t); // the through run
				}
			} else {
				for (int x = 1; x <= 3; x++) {
					w.setTile(x, 3, 0, t); // the arm that turns
				}
			}
			if (shape != RUN_STRAIGHT) {
				int y0 = shape == RUN_CROSS ? 1 : 3;
				for (int y = y0; y <= 6; y++) {
					w.setTile(3, y, 0, t); // the branch
				}
			}
		}
		bakeVariant(out, w, t, cap);
	}

	/** A straight belt laid on the axis it carries along, and told which way it
	 *  carries — so the four entries differ by the one thing that makes a belt
	 *  a belt rather than a track. */
	private void beltVariant(StringBuilder out, Tile.TileType t, String cap, int dir) {
		World w = stage(8, 8);
		fill(w, Tile.TileType.TYPE_PLATE);
		boolean vertical = (dir & 1) == 0;
		for (int i = 1; i <= 6; i++) {
			int bx = vertical ? 3 : i;
			int by = vertical ? i : 3;
			w.setTile(bx, by, 0, t);
			w.getTile(bx, by, 0).setBeltRun(dir);
		}
		bakeVariant(out, w, t, cap);
	}

	/** A straight catwalk deck, {@code width} lanes wide, laid along
	 *  {@code dir} and told so: the bridge as its builder lays it. */
	private void deckVariant(StringBuilder out, Tile.TileType t, String cap, int width, int dir) {
		World w = stage(8, 8);
		fill(w, Tile.TileType.TYPE_PLATE);
		boolean vertical = (dir & 1) == 0;
		for (int i = 1; i <= 6; i++) {
			for (int k = 0; k < width; k++) {
				int lane = 4 - width / 2 + k - (width == 1 ? 1 : 0);
				int bx = vertical ? lane : i;
				int by = vertical ? i : lane;
				w.setTile(bx, by, 0, t);
				w.getTile(bx, by, 0).setCatwalkRun(dir);
			}
		}
		bakeVariant(out, w, t, cap);
	}

	private void blockVariant(StringBuilder out, Tile.TileType t, String cap,
			Tile.TileType base) {
		World w = stage(8, 8);
		fill(w, base);
		for (int x = 2; x <= 5; x++) {
			for (int y = 2; y <= 3; y++) {
				w.setTile(x, y, 0, t); // two courses, so the face fronts open ground
			}
		}
		bakeVariant(out, w, t, cap);
	}

	private void fixtureVariant(StringBuilder out, Tile.TileType t, String cap,
			Tile.TileType base) {
		World w = stage(8, 8);
		fill(w, base);
		w.setTile(3, 3, 0, t);
		bakeVariant(out, w, t, cap);
	}

	private void rampVariant(StringBuilder out, Tile.TileType t, String cap) {
		World w = stage(8, 8);
		fill(w, Tile.TileType.TYPE_FLOOR);
		for (int x = 1; x <= 3; x++) {
			for (int y = 1; y <= 6; y++) {
				w.setTile(x, y, 0, Tile.TileType.TYPE_WALL); // the mass the cut is in
			}
		}
		w.setTile(3, 3, 0, t);
		w.getTile(3, 3, 0).setRampUphill(3); // uphill west, into the rock
		bakeVariant(out, w, t, cap);
	}

	/** Bakes the staged world and appends the variant figure. Every variant
	 *  crops the same centre 4x4 so the swatches sit side by side honestly. */
	private void bakeVariant(StringBuilder out, World w, Tile.TileType t, String cap) {
		w.alignTiles();
		BufferedImage img = frame(w, LayerBaker.chunkRenderer(w));
		int ts = ResourceManager.tileSize;
		String file = "tile_" + t.name().toLowerCase(java.util.Locale.ROOT) + "_"
				+ cap.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
				+ ".png";
		assets.put(file, png(img.getSubimage(2 * ts, 2 * ts, 4 * ts, 4 * ts)));
		out.append("<figure><img src=\"/tiles/").append(file)
				.append("\" loading=lazy><figcaption>").append(cap)
				.append("</figcaption></figure>");
	}


	/**
	 * How tiles fit together: the general rules of the grid, each stated and
	 * then demonstrated with a staged bake. The prose is written against the
	 * engine's actual behaviour, and where a rule is a number or an ordering,
	 * the page reads it off the running code rather than transcribing it —
	 * the lapping order comes from {@code Grid.edgeRankOf}, the clearances
	 * from the tile's own constants.
	 */
	private String tileRules() {
		StringBuilder out = new StringBuilder();
		out.append("<h2 id=\"rules\">How tiles fit together</h2>");

		// ---- one mass, and the seam between materials ----
		out.append("<p class=note><b>Same type, one mass.</b> Wall tiles of one "
				+ "material join into one mass, with rounded corners, a lit brow to "
				+ "the north and a carved face to the south. Two materials never "
				+ "merge: they meet at a seam.</p><div class=vrow>");
		StringBuilder demo = new StringBuilder();
		{
			World w = stage(8, 8);
			for (int x = 2; x <= 5; x++) {
				w.setTile(x, 2, 0, Tile.TileType.TYPE_WALL);
			}
			for (int y = 2; y <= 5; y++) {
				w.setTile(2, y, 0, Tile.TileType.TYPE_WALL);
			}
			bakeRule(demo, w, 0, "rule_mass_corner", "one material, one mass");
		}
		{
			World w = stage(8, 8);
			for (int y = 2; y <= 4; y++) {
				w.setTile(2, y, 0, Tile.TileType.TYPE_WALL);
				w.setTile(3, y, 0, Tile.TileType.TYPE_WALL);
				w.setTile(4, y, 0, Tile.TileType.TYPE_WALL_CONCRETE);
				w.setTile(5, y, 0, Tile.TileType.TYPE_WALL_CONCRETE);
			}
			bakeRule(demo, w, 0, "rule_material_seam", "two materials, one seam");
		}
		out.append(demo).append("</div>");

		// ---- ramps ----
		out.append("<p class=note><b>A ramp is floor that spans two levels.</b> "
				+ "A body that walks off its top goes up one level, off its foot "
				+ "down one. An up ramp joins the rock it climbs into, with no cliff "
				+ "face at its head. A stairwell is four tiles: a hole, a down ramp "
				+ "beside it, a landing below and an up ramp back. Both floors of "
				+ "one stairwell:</p><div class=vrow>");
		demo = new StringBuilder();
		{
			World w = new World(8, 8, 2);
			for (int x = 1; x < 7; x++) {
				for (int y = 1; y < 7; y++) {
					w.setTile(x, y, 0, Tile.TileType.TYPE_PLATE);
					w.setTile(x, y, 1, Tile.TileType.TYPE_PLATE);
				}
			}
			w.setTile(2, 3, 1, Tile.TileType.TYPE_HOLE);
			w.setTile(3, 3, 1, Tile.TileType.TYPE_RAMPDOWN);
			w.getTile(3, 3, 1).setRampUphill(1);
			w.setTile(2, 3, 0, Tile.TileType.TYPE_PLATE);
			w.setTile(4, 3, 0, Tile.TileType.TYPE_RAMPUP);
			w.getTile(4, 3, 0).setRampUphill(1);
			bakeRule(demo, w, 1, "rule_stair_upper", "the floor above: hole + down ramp");
			bakeRule(demo, w, 0, "rule_stair_lower", "the floor below: landing + up ramp");
		}
		out.append(demo).append("</div>");

		// ---- edge lapping, ranked ----
		StringBuilder order = new StringBuilder();
		java.util.List<Tile.TileType> ranked = new java.util.ArrayList<>();
		for (Tile.TileType t : Tile.TileType.values()) {
			if (net.hedinger.prototype.engine.Grid.edgeRankOf(t) >= 0) {
				ranked.add(t);
			}
		}
		ranked.sort(java.util.Comparator.comparingInt(
				net.hedinger.prototype.engine.Grid::edgeRankOf));
		for (int i = 0; i < ranked.size(); i++) {
			if (i > 0) {
				order.append(" &lt; ");
			}
			order.append(ranked.get(i).label());
		}
		out.append("<p class=note><b>Open ground laps by rank.</b> Where two open "
				+ "terrains meet, the higher rank laps one to three pixels into the "
				+ "lower. The ranking, lowest first: <i>" + order
				+ "</i>. The pit is lowest, so every terrain overhangs a pit's "
				+ "mouth. Ground not in the list, such as paving, deck, walls and "
				+ "shafts, takes a hard edge.</p><div class=vrow>");
		demo = new StringBuilder();
		{
			World w = stage(8, 8);
			for (int y = 1; y < 7; y++) {
				w.setTile(1, y, 0, Tile.TileType.TYPE_WATER);
				w.setTile(2, y, 0, Tile.TileType.TYPE_WATER);
				w.setTile(3, y, 0, Tile.TileType.TYPE_SHALLOWS);
				w.setTile(4, y, 0, Tile.TileType.TYPE_SAND);
				w.setTile(5, y, 0, Tile.TileType.TYPE_ROCKY);
				w.setTile(6, y, 0, Tile.TileType.TYPE_STONE);
			}
			bakeRule(demo, w, 0, "rule_lapping", "water to rock, lapped in rank order");
		}
		out.append(demo).append("</div>");

		// ---- openings ----
		out.append("<p class=note><b>An opening is a hole, not a picture of one.</b> "
				+ "A pit or shaft bakes see-through, and the live client shows the "
				+ "level below through it. A body over an opening falls to the first "
				+ "walkable floor below. If rock or nothing is below, it falls out "
				+ "of the world. Both floors:</p><div class=vrow>");
		demo = new StringBuilder();
		{
			World w = new World(8, 8, 2);
			for (int x = 1; x < 7; x++) {
				for (int y = 1; y < 7; y++) {
					w.setTile(x, y, 0, Tile.TileType.TYPE_FUNGUS);
					w.getTile(x, y, 0).setFertility(0.6);
					w.setTile(x, y, 1, Tile.TileType.TYPE_STONE);
				}
			}
			for (int x = 3; x <= 4; x++) {
				for (int y = 3; y <= 4; y++) {
					w.setTile(x, y, 1, Tile.TileType.TYPE_HOLE);
				}
			}
			bakeRule(demo, w, 1, "rule_opening_upper", "the opening, baked see-through");
			bakeRule(demo, w, 0, "rule_opening_lower", "the cavern floor a viewer sees in it");
		}
		out.append(demo).append("</div>");

		// ---- runs and clearances ----
		out.append("<p class=note><b>Runs work out their own shapes.</b> Rail, "
				+ "pipe and coolant tiles join their neighbours of the same kind: "
				+ "one makes a stub, two a straight or an elbow, three a tee, four "
				+ "a crossing (see <a href=\"#runs-lines\">Runs &amp; lines</a>)."
				+ "</p>");
		out.append("<p class=note><b>Clearance gates.</b> Two grounds admit by "
				+ "body size: a crawl duct passes "
				+ "bodies up to " + (int) Tile.DUCT_CLEARANCE
				+ " px, a shard bed up to " + (int) Tile.CRYSTAL_CLEARANCE
				+ " px. To a larger body they are walls.</p>");
		return out.toString();
	}

	/** Bakes one level of a staged world and appends the rule figure. */
	private void bakeRule(StringBuilder out, World w, int z, String file, String cap) {
		w.alignTiles();
		BufferedImage img = LayerBaker.bakeLevelImage(w, LayerBaker.chunkRenderer(w), z);
		int ts = ResourceManager.tileSize;
		assets.put(file + ".png", png(img.getSubimage(2 * ts, 2 * ts, 4 * ts, 4 * ts)));
		out.append("<figure><img src=\"/tiles/").append(file)
				.append(".png\" loading=lazy><figcaption>").append(cap)
				.append("</figcaption></figure>");
	}

	// ---- page --------------------------------------------------------------

	private void section(String title, String note) {
		if (body.length() > 0) {
			body.append("</div>\n");
		}
		body.append("<h2>").append(title).append("</h2>\n<p class=note>").append(note)
				.append("</p>\n<div class=grid>\n");
	}

	private void add(String file, byte[] bytes, String label, int displayPx) {
		assets.put(file, bytes);
		body.append("<figure><img src=\"/sprites/").append(file)
				.append("\" style=\"width:").append(displayPx).append("px\" loading=lazy>")
				.append("<figcaption>").append(label).append("</figcaption></figure>\n");
	}

}
