package net.hedinger.prototype.sim;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.hedinger.prototype.engine.Tile;
import net.hedinger.prototype.engine.Utils;
import net.hedinger.prototype.engine.World;

/**
 * Simplified pictures of the generated terrain, one panel per seed, to judge
 * by eye whether a change to the generator made it better. Not the game's
 * art: flat colours, so the shape is all there is to look at.
 *
 * <pre>
 *   java -cp engine/build/classes/java/main net.hedinger.prototype.sim.WorldgenSamples \
 *        rivers out.png [seed ...]
 * </pre>
 *
 * <p>The rivers view shows, from above, the highest ground at each tile:
 * the surface in pale sand, each table a storey up a shade darker, rock in
 * grey, deep water blue, shallows pale blue, and the elevation field the
 * rivers walk down ({@code noise2(x, y, 0.055)}) as faint contours every
 * 0.05. Colours are Okabe-Ito, apart under the common colour blindnesses:
 * springs are vermillion, falls white, and the end of each river a black
 * ring. It also prints one line of measures per seed.
 */
public final class WorldgenSamples {

	static final long[] SEEDS = { 1, 3, 7, 9, 25, 42, 415, 777 };
	static final int SCALE = 2;

	public static void main(String[] args) throws Exception {
		String view = args.length > 0 ? args[0] : "rivers";
		String out = args.length > 1 ? args[1] : "rivers.png";
		long[] seeds = SEEDS;
		if (args.length > 2) {
			seeds = new long[args.length - 2];
			for (int i = 2; i < args.length; i++) {
				seeds[i - 2] = Long.parseLong(args[i]);
			}
		}
		if (!view.equals("rivers") && !view.equals("terrain") && !view.equals("caves") && !view.equals("deep")) {
			throw new IllegalArgumentException("views: rivers, terrain, caves, deep");
		}
		List<BufferedImage> panels = new ArrayList<>();
		for (long seed : seeds) {
			World w = Worlds.demoTerrain(seed);
			if (view.equals("terrain")) {
				System.out.println(String.format(Locale.ROOT, "seed %4d  %s", seed, terrainSummary(w)));
				panels.add(terrainPanel(w, seed));
			} else if (view.equals("caves")) {
				System.out.println(String.format(Locale.ROOT, "seed %4d  %s", seed, caveSummary(w)));
				panels.add(cavePanel(w, seed, Worlds.CAVE_Z));
			} else if (view.equals("deep")) {
				System.out.println(String.format(Locale.ROOT, "seed %4d  %s", seed, deepSummary(w)));
				panels.add(cavePanel(w, seed, Worlds.DEEP_Z));
			} else {
				Rivers r = traceRivers(w);
				System.out.println(String.format(Locale.ROOT, "seed %4d  %s", seed, r.summary()));
				panels.add(riversPanel(w, r, seed));
			}
		}
		BufferedImage s = sheet(panels, 2);
		write(view.equals("terrain") ? withLegend(s, TERRAIN_KEY)
				: view.equals("caves") ? withCaveLegend(s, CAVE_KEY)
				: view.equals("deep") ? withCaveLegend(s, DEEP_KEY) : s, out);
	}

	// ---- measures ----------------------------------------------------------

	/** One river, from its spring to where its flow stops. */
	public record River(int sx, int sy, int sz, int ex, int ey, int ez, int length, double straight, int falls, String end) {
		double sinuosity() {
			return straight < 1 ? 1 : length / straight;
		}
	}

	public record Rivers(List<River> rivers, int waterTiles, int riverTiles, int land) {
		String summary() {
			int n = rivers.size();
			int total = 0, longest = 0, falls = 0;
			double sin = 0;
			java.util.Map<String, Integer> ends = new java.util.TreeMap<>();
			for (River r : rivers) {
				total += r.length();
				longest = Math.max(longest, r.length());
				falls += r.falls();
				sin += r.sinuosity();
				ends.merge(r.end(), 1, Integer::sum);
			}
			int g = 0, gTotal = 0, gJoin = 0;
			for (River r : rivers) {
				if (r.sz() == Worlds.SURFACE_Z) {
					g++;
					gTotal += r.length();
					gJoin += r.end().equals("join") ? 1 : 0;
				}
			}
			return String.format(Locale.ROOT, "ground %2d (mean %3d, joins %2d)  all ", g, g == 0 ? 0 : gTotal / g, gJoin)
					+ String.format(Locale.ROOT,
					"rivers %2d  length mean %3d max %3d  sinuosity %.2f  falls %2d  river tiles %4.1f%%  water %4.1f%%  ends %s",
					n, n == 0 ? 0 : total / n, longest, n == 0 ? 0 : sin / n, falls,
					100.0 * riverTiles / land, 100.0 * waterTiles / land, ends);
		}
	}

	/** Follows every spring's flow to its end. A step into still water is a
	 *  lake, onto another river's flow a join, off the map's working area the
	 *  rim; a fall drops a storey and the trace goes on from the pool. */
	public static Rivers traceRivers(World w) {
		int cols = w.getColums(), rows = w.getRows();
		List<River> out = new ArrayList<>();
		boolean[][] claimed = new boolean[w.getLevels()][cols * rows];
		for (int z = w.getLevels() - 1; z >= Worlds.SURFACE_Z; z--) {
			for (int y = 0; y < rows; y++) {
				for (int x = 0; x < cols; x++) {
					if (World.flowSpring(w.getFlow(x, y, z))) {
						out.add(trace(w, x, y, z, claimed));
					}
				}
			}
		}
		int water = 0, river = 0, land = 0;
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				int z = topZ(w, x, y);
				Tile.TileType t = w.getTile(x, y, z).getType();
				if (t != Tile.TileType.TYPE_WALL) {
					land++;
				}
				if (isWater(t)) {
					water++;
					if (w.getFlow(x, y, z) != 0) {
						river++;
					}
				}
			}
		}
		return new Rivers(out, water, river, land);
	}

	private static River trace(World w, int sx, int sy, int sz, boolean[][] claimed) {
		int cols = w.getColums(), rows = w.getRows();
		int x = sx, y = sy, z = sz, length = 0, falls = 0;
		String end = "dry";
		java.util.Set<Long> seen = new java.util.HashSet<>();
		while (true) {
			int f = w.getFlow(x, y, z);
			if (!seen.add(((long) z * rows + y) * cols + x)) {
				end = "loop";
				break;
			}
			claimed[z][y * cols + x] = true;
			int d = World.flowDirOf(f);
			int nx = x + World.FLOW_DX[d], ny = y + World.FLOW_DY[d];
			length++;
			if (World.flowFalls(f)) {
				falls++;
				// Over the lip: the pool lies a storey down, beyond the edge.
				z--;
				x = nx;
				y = ny;
				int[] out = leavePool(w, x, y, z, d);
				if (out == null) {
					end = "pool";
					break;
				}
				x = out[0];
				y = out[1];
				continue;
			}
			if (nx < 3 || ny < 3 || nx >= cols - 3 || ny >= rows - 3) {
				end = "rim";
				x = nx;
				y = ny;
				break;
			}
			int g = w.getFlow(nx, ny, z);
			Tile.TileType t = w.getTile(nx, ny, z).getType();
			if (g == 0) {
				end = isWater(t) ? "lake" : "pond";
				break;
			}
			if (claimed[z][ny * cols + nx] && !seen.contains(((long) z * rows + ny) * cols + nx)) {
				end = "join";
				x = nx;
				y = ny;
				break;
			}
			x = nx;
			y = ny;
		}
		return new River(sx, sy, sz, x, y, z, length, Math.hypot(x - sx, y - sy), falls, end);
	}

	/** From a plunge pool, the moving water that leaves it: the pool's tiles
	 *  are searched outward from where the fall lands, and the first river
	 *  tile beside them is where the river walks on. */
	private static int[] leavePool(World w, int x, int y, int z, int d) {
		java.util.ArrayDeque<int[]> open = new java.util.ArrayDeque<>();
		java.util.Set<Long> seen = new java.util.HashSet<>();
		open.add(new int[] { x, y });
		seen.add(((long) y << 20) | x);
		while (!open.isEmpty() && seen.size() < 40) {
			int[] p = open.poll();
			for (int k = 0; k < 8; k++) {
				int px = p[0] + World.FLOW_DX[k], py = p[1] + World.FLOW_DY[k];
				if (!seen.add(((long) py << 20) | px)) {
					continue;
				}
				int f = w.getFlow(px, py, z);
				if (f == 0) {
					continue;
				}
				if (!World.flowPlunge(f) && !World.flowFalls(f)) {
					return new int[] { px, py };
				}
				if (World.flowPlunge(f)) {
					open.add(new int[] { px, py });
				}
			}
		}
		return null;
	}

	// ---- pictures ----------------------------------------------------------

	private static final Color SAND = new Color(0xe6dcc0), ROCK = new Color(0x6e6a64),
			DEEP = new Color(0x0072B2), SHALLOW = new Color(0x56B4E9), BOG = new Color(0x8f8a5a),
			SPRING = new Color(0xD55E00), FALL = Color.WHITE, CONTOUR = new Color(0, 0, 0, 28);

	static BufferedImage riversPanel(World w, Rivers r, long seed) {
		int cols = w.getColums(), rows = w.getRows(), head = 18;
		BufferedImage img = new BufferedImage(cols * SCALE, rows * SCALE + head, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, img.getWidth(), img.getHeight());
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				int z = topZ(w, x, y);
				g.setColor(colour(w.getTile(x, y, z).getType(), z - Worlds.SURFACE_Z));
				g.fillRect(x * SCALE, head + y * SCALE, SCALE, SCALE);
			}
		}
		// The field the rivers walk down, as contours on dry ground.
		g.setColor(CONTOUR);
		for (int y = 0; y < rows - 1; y++) {
			for (int x = 0; x < cols - 1; x++) {
				int b = band(x, y);
				if (b != band(x + 1, y) || b != band(x, y + 1)) {
					Tile.TileType t = w.getTile(x, y, topZ(w, x, y)).getType();
					if (!isWater(t)) {
						g.fillRect(x * SCALE, head + y * SCALE, SCALE, SCALE);
					}
				}
			}
		}
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		for (River v : r.rivers()) {
			g.setColor(SPRING);
			g.fillOval(v.sx() * SCALE - 3, head + v.sy() * SCALE - 3, 7, 7);
			g.setColor(Color.BLACK);
			g.drawOval(v.ex() * SCALE - 4, head + v.ey() * SCALE - 4, 9, 9);
		}
		g.setColor(FALL);
		for (int z = Worlds.SURFACE_Z; z < w.getLevels(); z++) {
			for (int y = 0; y < rows; y++) {
				for (int x = 0; x < cols; x++) {
					if (World.flowFalls(w.getFlow(x, y, z))) {
						g.fillRect(x * SCALE - 1, head + y * SCALE - 1, SCALE + 2, SCALE + 2);
					}
				}
			}
		}
		g.setColor(Color.BLACK);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
		int n = r.rivers().size();
		int longest = 0;
		for (River v : r.rivers()) {
			longest = Math.max(longest, v.length());
		}
		g.drawString(String.format(Locale.ROOT, "seed %d   rivers %d   longest %d   river %.1f%%", seed, n, longest,
				100.0 * r.riverTiles() / r.land()), 4, 14);
		g.dispose();
		return img;
	}

	private static int band(int x, int y) {
		return (int) Math.floor(Utils.noise2(x, y, 0.055) / 0.05);
	}

	private static Color colour(Tile.TileType t, int level) {
		switch (t) {
		case TYPE_WATER:
			return DEEP;
		case TYPE_SHALLOWS:
			return SHALLOW;
		case TYPE_MUD:
		case TYPE_QUICKSAND:
		case TYPE_REEDS:
			return BOG;
		case TYPE_WALL:
			return ROCK;
		default:
			// Each storey up a shade darker, so a table reads as a step.
			float k = Math.max(0.55f, 1f - 0.12f * Math.max(0, level));
			return new Color((int) (SAND.getRed() * k), (int) (SAND.getGreen() * k), (int) (SAND.getBlue() * k));
		}
	}

	private static boolean isWater(Tile.TileType t) {
		return t == Tile.TileType.TYPE_WATER || t == Tile.TileType.TYPE_SHALLOWS;
	}

	/** The highest level, from the surface up, that has ground at (x, y). */
	static int topZ(World w, int x, int y) {
		for (int z = w.getLevels() - 1; z > Worlds.SURFACE_Z; z--) {
			if (w.getTile(x, y, z).getType() != Tile.TileType.TYPE_HOLE) {
				return z;
			}
		}
		return Worlds.SURFACE_Z;
	}

	// ---- the terrain view ---------------------------------------------------

	/** What the ground is, in eight classes: enough to read a region's
	 *  character, few enough to tell apart. Colours are Okabe-Ito and greys. */
	enum Ground {
		WATER(0x0072B2, "deep water"), SHALLOWS(0x56B4E9, "shallows"), WET(0xCC79A7, "reeds, mud, bog"), MEADOW(0xF1ECDD, "meadow"),
		TALL(0xD9CF8F, "tall grass"), THICKET(0x009E73, "thicket"), DRY(0xE69F00, "sand, scrub, cactus"),
		STONY(0xA8A29A, "rocky ground, scree"), ROCK(0x55514B, "rock"), BUILT(0x1A1A1A, "built");

		final Color colour;
		final String label;

		Ground(int rgb, String label) {
			this.colour = new Color(rgb);
			this.label = label;
		}
	}

	static final Ground[] TERRAIN_KEY = Ground.values();

	static Ground ground(Tile.TileType t) {
		switch (t) {
		case TYPE_WATER:
			return Ground.WATER;
		case TYPE_SHALLOWS:
			return Ground.SHALLOWS;
		case TYPE_REEDS:
		case TYPE_MUD:
		case TYPE_POOL:
		case TYPE_MIRE:
		case TYPE_PEAT:
		case TYPE_SEDGE:
		case TYPE_SPHAGNUM:
			return Ground.WET;
		case TYPE_TALLGRASS:
			return Ground.TALL;
		case TYPE_COVER:
			return Ground.THICKET;
		case TYPE_SAND:
		case TYPE_SCRUB:
		case TYPE_CACTUS:
		case TYPE_QUICKSAND:
		case TYPE_MESA:
		case TYPE_SALT:
			return Ground.DRY;
		case TYPE_ROCKY:
		case TYPE_STONE:
		case TYPE_RUBBLE:
			return Ground.STONY;
		case TYPE_WALL:
		case TYPE_BASALT:
			return Ground.ROCK;
		case TYPE_FLOOR:
		case TYPE_FUNGUS:
		case TYPE_LICHEN:
		case TYPE_RAMPUP:
		case TYPE_RAMPDOWN:
			return Ground.MEADOW;
		default:
			return Ground.BUILT;
		}
	}

	/** The highest ground at each tile in its class, each storey up a shade
	 *  darker, the biome borders as dark lines and each biome named at the
	 *  middle of each large patch of it. */
	static BufferedImage terrainPanel(World w, long seed) {
		int cols = w.getColums(), rows = w.getRows(), head = 18;
		BufferedImage img = new BufferedImage(cols * SCALE, rows * SCALE + head, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, img.getWidth(), img.getHeight());
		Worlds.BiomeMap map = Worlds.BiomeMap.of(cols, rows);
		String[] biome = new String[cols * rows];
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				biome[y * cols + x] = map.coreAt(x, y).name;
				int z = topZ(w, x, y);
				Color c = ground(w.getTile(x, y, z).getType()).colour;
				float k = 1f - 0.13f * (z - Worlds.SURFACE_Z);
				g.setColor(new Color((int) (c.getRed() * k), (int) (c.getGreen() * k), (int) (c.getBlue() * k)));
				g.fillRect(x * SCALE, head + y * SCALE, SCALE, SCALE);
			}
		}
		g.setColor(Color.BLACK);
		for (int y = 0; y < rows - 1; y++) {
			for (int x = 0; x < cols - 1; x++) {
				String b = biome[y * cols + x];
				if (!b.equals(biome[y * cols + x + 1]) || !b.equals(biome[(y + 1) * cols + x])) {
					g.fillRect(x * SCALE, head + y * SCALE, SCALE, SCALE);
				}
			}
		}
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
		// Each biome named once per patch of it worth naming, at its middle.
		boolean[] seen = new boolean[cols * rows];
		for (int i = 0; i < cols * rows; i++) {
			if (seen[i]) {
				continue;
			}
			java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
			q.add(i);
			seen[i] = true;
			long sx = 0, sy = 0;
			int count = 0;
			while (!q.isEmpty()) {
				int c = q.poll();
				count++;
				sx += c % cols;
				sy += c / cols;
				for (int k = 0; k < 4; k++) {
					int nx = c % cols + Tile.dirDx(k), ny = c / cols + Tile.dirDy(k), j = ny * cols + nx;
					if (nx >= 0 && ny >= 0 && nx < cols && ny < rows && !seen[j] && biome[j].equals(biome[i])) {
						seen[j] = true;
						q.add(j);
					}
				}
			}
			if (count < 700 || Worlds.escarpment((int) (sx / count), (int) (sy / count), cols, rows) > 0) {
				continue;
			}
			String name = biome[i];
			int tw = g.getFontMetrics().stringWidth(name);
			int px = Math.max(2, Math.min(img.getWidth() - tw - 4, (int) (sx / count) * SCALE - tw / 2));
			int py = head + (int) (sy / count) * SCALE;
			g.setColor(new Color(255, 255, 255, 210));
			g.fillRect(px - 3, py - 12, tw + 6, 16);
			g.setColor(Color.BLACK);
			g.drawString(name, px, py);
		}
		g.drawString("seed " + seed, 4, 14);
		g.dispose();
		return img;
	}

	/** Each class's share of the surface, and the biomes the regions carry. */
	static String terrainSummary(World w) {
		int cols = w.getColums(), rows = w.getRows();
		int[] n = new int[Ground.values().length];
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				n[ground(w.getTile(x, y, topZ(w, x, y)).getType()).ordinal()]++;
			}
		}
		StringBuilder sb = new StringBuilder();
		for (Ground gr : Ground.values()) {
			sb.append(String.format(Locale.ROOT, "%s %4.1f%%  ", gr.name().toLowerCase(Locale.ROOT),
					100.0 * n[gr.ordinal()] / (cols * rows)));
		}
		// How much of the wetland's water can be waded.
		Worlds.BiomeMap sites = Worlds.BiomeMap.of(cols, rows);
		int wet = 0, waded = 0;
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				Tile.TileType t = w.getTile(x, y, Worlds.SURFACE_Z).getType();
				if (topZ(w, x, y) == Worlds.SURFACE_Z && isWater(t)
						&& sites.at(x, y).name.equals("wetland")) {
					wet++;
					waded += t == Tile.TileType.TYPE_SHALLOWS ? 1 : 0;
				}
			}
		}
		sb.append(String.format(Locale.ROOT, "wetland water waded %3.0f%% of %4d  ", wet == 0 ? 0 : 100.0 * waded / wet, wet));
		// Each biome's share of the open ground, as laid.
		java.util.Map<String, Integer> biomes = new java.util.TreeMap<>();
		int open = 0;
		for (int y = 2; y < rows - 2; y++) {
			for (int x = 2; x < cols - 2; x++) {
				if (Worlds.escarpment(x, y, cols, rows) == 0) {
					biomes.merge(sites.at(x, y).name, 1, Integer::sum);
					open++;
				}
			}
		}
		final int all = open;
		biomes.replaceAll((k, v) -> (int) Math.round(100.0 * v / all));
		return sb.append(biomes).toString();
	}

	/** A key above the sheet: one swatch and label per class. */
	static BufferedImage withLegend(BufferedImage sheet, Ground[] key) {
		int h = 34;
		BufferedImage o = new BufferedImage(sheet.getWidth(), sheet.getHeight() + h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = o.createGraphics();
		g.setColor(new Color(0x30302c));
		g.fillRect(0, 0, o.getWidth(), h);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
		int x = 8;
		for (Ground gr : key) {
			g.setColor(gr.colour);
			g.fillRect(x, 9, 16, 16);
			g.setColor(Color.WHITE);
			g.drawString(gr.label, x + 21, 22);
			x += 21 + g.getFontMetrics().stringWidth(gr.label) + 16;
		}
		g.drawImage(sheet, 0, h, null);
		g.dispose();
		return o;
	}

	// ---- the caves view ------------------------------------------------------

	/** What the cave floor is, in a few classes. Okabe-Ito and greys. */
	enum Cave {
		ROCK(0x3d3a36, "rock"), STONE(0xcfc8bb, "stone floor"), WATER(0x0072B2, "water"),
		SHALLOWS(0x56B4E9, "shallows"), FUNGUS(0x009E73, "fungus"), CRYSTAL(0xCC79A7, "crystal"),
		DRY(0xE69F00, "sand, salt"), DROP(0x000000, "pit, vent"), BUILT(0xa0a0a0, "built"),
		LICHEN(0x56B4E9, "lichen"), BASALT(0x8a6a50, "basalt"), MAGMA(0xD55E00, "magma");

		final Color colour;
		final String label;

		Cave(int rgb, String label) {
			this.colour = new Color(rgb);
			this.label = label;
		}
	}

	static final Cave[] CAVE_KEY = { Cave.ROCK, Cave.STONE, Cave.WATER, Cave.SHALLOWS, Cave.FUNGUS, Cave.CRYSTAL,
			Cave.DRY, Cave.DROP, Cave.BUILT };
	static final Cave[] DEEP_KEY = { Cave.ROCK, Cave.STONE, Cave.WATER, Cave.FUNGUS, Cave.LICHEN, Cave.CRYSTAL,
			Cave.DRY, Cave.BASALT, Cave.MAGMA, Cave.BUILT };

	/** Cave floor open to the sky: under a sinkhole, a gorge or a station's mouth. */
	static final Color SKYLIGHT = new Color(0xF0E442);

	static Cave cave(Tile.TileType t) {
		switch (t) {
		case TYPE_WALL:
			return Cave.ROCK;
		case TYPE_BASALT:
			return Cave.BASALT;
		case TYPE_LICHEN:
			return Cave.LICHEN;
		case TYPE_MAGMA:
			return Cave.MAGMA;
		case TYPE_STONE:
		case TYPE_RUBBLE:
		case TYPE_STALAGMITE:
		case TYPE_RAMPUP:
		case TYPE_RAMPDOWN:
			return Cave.STONE;
		case TYPE_WATER:
		case TYPE_POOL:
			return Cave.WATER;
		case TYPE_SHALLOWS:
		case TYPE_MUD:
			return Cave.SHALLOWS;
		case TYPE_FUNGUS:
			return Cave.FUNGUS;
		case TYPE_CRYSTAL:
		case TYPE_CRYSTAL_BED:
		case TYPE_CRYSTAL_SPARSE:
			return Cave.CRYSTAL;
		case TYPE_SAND:
		case TYPE_SALT:
			return Cave.DRY;
		case TYPE_HOLE:
		case TYPE_VENT:
			return Cave.DROP;
		default:
			return Cave.BUILT;
		}
	}

	/** A level below ground, floor by class, under the borders of what
	 *  decides it: the surface biomes for the caves, the deep kinds for the
	 *  underdark. */
	static BufferedImage cavePanel(World w, long seed, int z) {
		int cols = w.getColums(), rows = w.getRows(), head = 18;
		boolean deep = z == Worlds.DEEP_Z;
		BufferedImage img = new BufferedImage(cols * SCALE, rows * SCALE + head, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, img.getWidth(), img.getHeight());
		Worlds.BiomeMap map = Worlds.BiomeMap.of(cols, rows);
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				boolean open = w.getTile(x, y, z + 1).getType() == Tile.TileType.TYPE_HOLE
						&& w.getTile(x, y, z).isWalkable();
				g.setColor(open ? SKYLIGHT : cave(w.getTile(x, y, z).getType()).colour);
				g.fillRect(x * SCALE, head + y * SCALE, SCALE, SCALE);
			}
		}
		g.setColor(new Color(255, 255, 255, 170));
		for (int y = 0; y < rows - 1; y++) {
			for (int x = 0; x < cols - 1; x++) {
				Object b = deep ? Worlds.deepAt(map, cols, rows, x, y) : map.coreAt(x, y);
				if (b != (deep ? Worlds.deepAt(map, cols, rows, x + 1, y) : map.coreAt(x + 1, y))
						|| b != (deep ? Worlds.deepAt(map, cols, rows, x, y + 1) : map.coreAt(x, y + 1))) {
					g.fillRect(x * SCALE, head + y * SCALE, SCALE, SCALE);
				}
			}
		}
		g.setColor(Color.BLACK);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
		g.drawString("seed " + seed + (deep ? "   level -2, white: deep biome borders"
				: "   level -1, white: surface biome borders"), 4, 14);
		g.dispose();
		return img;
	}

	/** Each class's share of the cave level's open floor, by the surface biome above. */
	static String caveSummary(World w) {
		int cols = w.getColums(), rows = w.getRows(), z = Worlds.CAVE_Z;
		Worlds.BiomeMap map = Worlds.BiomeMap.of(cols, rows);
		java.util.Map<String, int[]> by = new java.util.TreeMap<>();
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				Cave c = cave(w.getTile(x, y, z).getType());
				int[] n = by.computeIfAbsent(map.coreAt(x, y).name, k -> new int[Cave.values().length + 1]);
				n[c.ordinal()]++;
				n[Cave.values().length]++;
			}
		}
		StringBuilder sb = new StringBuilder();
		for (var e : by.entrySet()) {
			int[] n = e.getValue();
			int all = n[Cave.values().length];
			sb.append(String.format(Locale.ROOT, "%s: open %2.0f%% water %2.0f fungus %2.0f crystal %2.0f dry %2.0f | ",
					e.getKey(), 100.0 * (all - n[Cave.ROCK.ordinal()]) / all, 100.0 * (n[Cave.WATER.ordinal()]
							+ n[Cave.SHALLOWS.ordinal()]) / all, 100.0 * n[Cave.FUNGUS.ordinal()] / all,
					100.0 * n[Cave.CRYSTAL.ordinal()] / all, 100.0 * n[Cave.DRY.ordinal()] / all));
		}
		return sb.toString();
	}

	/** Each class's share of the underdark's floor, by its deep kind. */
	static String deepSummary(World w) {
		int cols = w.getColums(), rows = w.getRows(), z = Worlds.DEEP_Z, k = Cave.values().length;
		Worlds.BiomeMap map = Worlds.BiomeMap.of(cols, rows);
		java.util.Map<String, int[]> by = new java.util.TreeMap<>();
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				Cave c = cave(w.getTile(x, y, z).getType());
				int[] n = by.computeIfAbsent(Worlds.deepAt(map, cols, rows, x, y).name, q -> new int[k + 1]);
				n[c.ordinal()]++;
				n[k]++;
			}
		}
		StringBuilder sb = new StringBuilder();
		for (var e : by.entrySet()) {
			int[] n = e.getValue();
			int all = n[k];
			sb.append(String.format(Locale.ROOT, "%s %2.0f%%: open %2.0f water %2.0f fungus %2.0f lichen %2.0f salt %2.0f"
					+ " basalt %2.0f magma %2.0f | ", e.getKey(), 100.0 * all / (cols * rows),
					100.0 * (all - n[Cave.ROCK.ordinal()]) / all, 100.0 * n[Cave.WATER.ordinal()] / all,
					100.0 * n[Cave.FUNGUS.ordinal()] / all, 100.0 * n[Cave.LICHEN.ordinal()] / all,
					100.0 * n[Cave.DRY.ordinal()] / all, 100.0 * n[Cave.BASALT.ordinal()] / all,
					100.0 * n[Cave.MAGMA.ordinal()] / all));
		}
		return sb.toString();
	}

	static BufferedImage withCaveLegend(BufferedImage sheet, Cave[] key) {
		int h = 34;
		BufferedImage o = new BufferedImage(sheet.getWidth(), sheet.getHeight() + h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = o.createGraphics();
		g.setColor(new Color(0x30302c));
		g.fillRect(0, 0, o.getWidth(), h);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
		int x = 8;
		for (Cave c : key) {
			g.setColor(c.colour);
			g.fillRect(x, 9, 16, 16);
			g.setColor(Color.WHITE);
			g.drawString(c.label, x + 21, 22);
			x += 21 + g.getFontMetrics().stringWidth(c.label) + 16;
		}
		g.setColor(SKYLIGHT);
		g.fillRect(x, 9, 16, 16);
		g.setColor(Color.WHITE);
		g.drawString("open above", x + 21, 22);
		g.drawImage(sheet, 0, h, null);
		g.dispose();
		return o;
	}

	static BufferedImage sheet(List<BufferedImage> panels, int across) {
		int pw = panels.get(0).getWidth(), ph = panels.get(0).getHeight(), gap = 8;
		int down = (panels.size() + across - 1) / across;
		BufferedImage s = new BufferedImage(across * pw + (across + 1) * gap, down * ph + (down + 1) * gap,
				BufferedImage.TYPE_INT_RGB);
		Graphics2D g = s.createGraphics();
		g.setColor(new Color(0x30302c));
		g.fillRect(0, 0, s.getWidth(), s.getHeight());
		for (int i = 0; i < panels.size(); i++) {
			g.drawImage(panels.get(i), gap + (i % across) * (pw + gap), gap + (i / across) * (ph + gap), null);
		}
		g.dispose();
		return s;
	}

	static void write(BufferedImage img, String path) throws java.io.IOException {
		javax.imageio.ImageIO.write(img, "png", new File(path));
	}

	private WorldgenSamples() {
	}
}
