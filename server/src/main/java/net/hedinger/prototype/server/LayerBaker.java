package net.hedinger.prototype.server;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import net.hedinger.prototype.engine.LayerRenderer;
import net.hedinger.prototype.engine.ResourceManager;
import net.hedinger.prototype.engine.View;
import net.hedinger.prototype.engine.World;

/**
 * Bakes a world's <em>static</em> visuals — tiles, pixel ground, shrubs — into
 * one PNG per level, using the existing Java renderer against an
 * entity-free terrain twin of the live world (see {@code Worlds.demoTerrain}).
 * This is the MODERNIZATION.md render split in action: the style-defining art
 * is never ported, it is served; the client only composites entities on top.
 *
 * <p>Baked once per world. The bake is a pure function of the terrain: ground
 * pixels read tile type plus the static fertility potential (grassland's
 * sward), and the live tall-grass tufts are disabled here (see
 * {@link #loadResourcesOnce}), so nothing state-dependent is frozen into
 * the chunks — growth and depletion are the client's vegetation sprite layer.
 */
final class LayerBaker {

	/** Pixels per tile in the ENCODED chunks: the art-pixel grid (Grid draws
	 *  12 art-px to a tile). Announced to the client in hello as chunkPx so
	 *  its chunk-space maths match the served resolution. */
	static final int CHUNK_PX = 12;

	private static boolean resourcesLoaded = false;

	/** One-time render setup for every server-side bake: load the shared sprite
	 *  resources, and disable the live tall-grass tufts — they follow the
	 *  vegetation at render time, and a bake frozen at one arbitrary regrowth
	 *  moment would contradict the sprite vegetation layer drawn on top. The
	 *  server renders nothing but bakes, so the flag is simply left off. */
	private static void loadResourcesOnce() {
		synchronized (LayerBaker.class) {
			if (!resourcesLoaded) {
				ResourceManager.loadResources();
				net.hedinger.prototype.engine.RenderFx.grassTufts = false;
				resourcesLoaded = true;
			}
		}
	}

	/** Renders level {@code z} of the terrain world to one full-size image
	 *  (1 tile = tileSize px). The caller slices it into chunks; the image is
	 *  transient and freed once sliced. */
	static BufferedImage renderLevelImage(World terrain, int z) {
		loadResourcesOnce();
		terrain.alignTiles();
		LayerRenderer lr = new LayerRenderer(terrain);
		lr.build(terrain);
		View view = new View(terrain, lr);

		int ts = ResourceManager.tileSize;
		int w = terrain.getColums() * ts;
		int h = terrain.getRows() * ts;
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setClip(0, 0, w, h);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		// Camera centred on the level: with the image sized to the world,
		// pixel = tile * tileSize, which is the mapping the client assumes.
		// Compose only the world passes — ground, foliage, the film-grain
		// effect — and skip View.render()'s HUD (minimap, entity counter),
		// which would be baked into the ground for every viewer forever.
		//
		// NO clearScreen: a level is baked onto nothing, so the art-pixels the
		// ground pass declines to paint — a pit's open scatter — stay genuinely
		// transparent and the client can show the level below through them.
		// Everything else covers its own tile, so the alpha channel ends up
		// meaning exactly "you can see down here" (pinned in ServerTests).
		view.think(g, 0, 0, z - view.getCamZ(), 0, 0);
		view.renderWorld(g);
		view.renderEffects(g);
		g.dispose();
		return img;
	}

	/**
	 * Renders a whole level once into a single image, using the cheap per-tile
	 * base renderer ({@link #chunkRenderer}) rather than {@code build()}'s
	 * full-level compositor + downsized pyramid. Peak memory is one level image
	 * plus the shared (cached) tile sprites — so a large map bakes fast (one render
	 * pass per level, not one per chunk) and within a small heap. The caller slices
	 * it into chunks with {@link #chunkPng} and drops it before the next level.
	 *
	 * <p>Same passes and order as {@link #renderChunk}, so each sliced chunk is
	 * pixel-identical to the per-chunk bake.
	 */
	static BufferedImage bakeLevelImage(World terrain,
			net.hedinger.prototype.engine.LayerRenderer lr, int z) {
		return bakeRegionImage(terrain, lr, z, 0, terrain.getRows());
	}

	/**
	 * Renders a horizontal BAND of level {@code z} — tile rows
	 * {@code [y0Tile, y0Tile + hTiles)} — into an image whose pixel (0,0) is
	 * world tile {@code (0, y0Tile)}.
	 *
	 * <p>This exists because peak heap must not be a function of map area. The
	 * whole-level bake allocates {@code cols * rows * tileSize^2} ARGB pixels:
	 * about 207 MB at 144x88, and about 830 MB once the map's sides double —
	 * past the deploy VPS's 512 MB heap, so the world could not grow without
	 * the bake growing with it. A band caps the allocation at
	 * {@code cols * hTiles * tileSize^2} whatever the map's height, which is
	 * the one dimension that was unbounded.
	 *
	 * <p>It renders through the SAME path as the whole-level bake (which now
	 * delegates here for the full extent), so a band and a full image cannot
	 * drift apart: the clip is set to the whole level while the view sets its
	 * camera up — so overlays that bleed across tile boundaries stay seamless
	 * at the seam — and only then is the drawing translated and clipped to the
	 * band, exactly as {@link #renderChunk} does for a single chunk.
	 */
	static BufferedImage bakeBandImage(World terrain,
			net.hedinger.prototype.engine.LayerRenderer lr, int z, int y0Tile, int hTiles) {
		return bakeRegionImage(terrain, lr, z, y0Tile, hTiles);
	}

	private static BufferedImage bakeRegionImage(World terrain,
			net.hedinger.prototype.engine.LayerRenderer lr, int z, int y0Tile, int hTiles) {
		int ts = ResourceManager.tileSize;
		int cols = terrain.getColums(), rows = terrain.getRows();
		int band = Math.min(hTiles, rows - y0Tile);
		int w = cols * ts, h = band * ts;
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		// Full-level clip while the view sets up, so its camera aligns tile (0,0)
		// to pixel (0,0) exactly as a whole-level bake does; the translate below
		// then moves the band's top-left onto the image origin.
		g.setClip(0, 0, w, rows * ts);
		View view = new View(terrain, lr);
		view.think(g, 0, 0, z - view.getCamZ(), 0, 0);
		g.translate(0, -y0Tile * ts);
		g.setClip(0, y0Tile * ts, w, h);
		// This level's art alone. renderWorld composites the whole stack with a
		// dimming scrim per floor, which is the DESKTOP view; a served chunk is
		// one level, and its alpha means "you can see down" — the client draws
		// the floor below itself, at parallax. See World.renderLevel.
		view.renderLevelOnly(g, z); // no clearScreen: see renderLevelImage
		view.renderEffects(g);
		g.dispose();
		hangRoots(img, terrain, z, y0Tile);
		lightUnderground(img, terrain, z, y0Tile);
		return img;
	}

	/** Steps the underground light is drawn in. Six flat steps were chosen over a
	 *  smooth glow (which needs colours between the ramp's) and over a dithered
	 *  one (which read as speckle). */
	static final int LIGHT_STEPS = 6;
	/** What unlit rock keeps of its colour, and the most a shaft adds toward white. */
	static final double DARK = 0.42, LIFT = 0.3;
	/** A shaft's column of lines: how far it rises north and how far it reaches either side, in art-px. */
	static final int SHAFT_RISE = 26, SHAFT_HALF = 6, SHAFT_FOOT = 4;
	/** How sharply a pool falls off: the light field raised to this power. */
	static final double POOL = 4;
	/** The faint wide pool around it: the field's full reach, at this fraction. */
	static final double GLOW = 0.5;

	/**
	 * Lights a level below the ground by the world's own light field
	 * ({@link net.hedinger.prototype.engine.Climate}): rock falls into the dark,
	 * and where light gets in -- through a hole, a shaft or open air in the floor
	 * above, at a ramp's mouth, from a lit grating -- the floor is lit in
	 * {@link #LIGHT_STEPS} flat steps, the field read smoothly between tile
	 * centres. Under each opening a column of vertical lines rises north, the
	 * middle ones longest: light falling through a shaft, seen at a slant.
	 *
	 * <p>Light is ADDED to what is painted, not painted over it, so the floor's
	 * own texture shows through a lit patch -- painted on, the first versions
	 * read as a solid object standing on the floor. Bodies are not baked and keep
	 * their full brightness: a creature has to be visible first.
	 *
	 * <p>Per art-pixel, from the world-absolute art grid, so a band and a whole
	 * level bake the same pixels.
	 */
	static void lightUnderground(BufferedImage img, World w, int z, int y0Tile) {
		if (z >= w.getSurfaceZ()) {
			return;
		}
		int ts = ResourceManager.tileSize, cols = w.getColums(), rows = w.getRows();
		double[] light = w.climate().light(z);
		// where light falls in from the floor above: the openings, by tile
		boolean[] open = new boolean[cols * rows];
		if (z + 1 < w.getLevels()) {
			for (int y = 0; y < rows; y++) {
				for (int x = 0; x < cols; x++) {
					// a drop in the floor above, or a ramp up: a ramp's top is always open to the floor above
					boolean mouth = w.getTile(x, y, z + 1).isDrop()
							|| w.getTile(x, y, z).getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPUP;
					if (mouth && !w.getTile(x, y, z).isSolid() && light[y * cols + x] > 0) {
						open[y * cols + x] = true;
					}
				}
			}
		}
		int artCols = cols * CHUNK_PX;
		double[] row = new double[artCols], shafts = new double[artCols];
		int lastAy = Integer.MIN_VALUE;
		for (int py = 0; py < img.getHeight(); py++) {
			int ay = (int) Math.floor((py + y0Tile * ts) * (double) CHUNK_PX / ts);
			if (ay != lastAy) {
				lastAy = ay;
				for (int ax = 0; ax < artCols; ax++) {
					row[ax] = Math.max(lightAtArt(w, z, light, ax, ay), glowAtArt(w, z, ax, ay));
					shafts[ax] = shaftsAtArt(w, light, open, ax, ay);
				}
			}
			for (int px = 0; px < img.getWidth(); px++) {
				int argb = img.getRGB(px, py);
				if ((argb >>> 24) == 0) {
					continue; // a see-down: the floor below is drawn by the client
				}
				int ax = Math.min(artCols - 1, (int) Math.floor(px * (double) CHUNK_PX / ts));
				// The floor's light only takes away the dark: lit rock is as bright as
				// it is on the surface and never brighter. The shafts alone add light --
				// they are the air lit, not the ground.
				double q = Math.round(row[ax] * LIGHT_STEPS) / (double) LIGHT_STEPS;
				double sq = Math.round(shafts[ax] * LIGHT_STEPS) / (double) LIGHT_STEPS;
				double m = DARK + (1 - DARK) * q, a = LIFT * sq;
				if (emissive(w, z, ax, ay)) {
					m = 1; // molten rock is its own light, at full
				}
				int r = lit((argb >> 16) & 255, m, a), g = lit((argb >> 8) & 255, m, a), b = lit(argb & 255, m, a);
				img.setRGB(px, py, (argb & 0xFF000000) | (r << 16) | (g << 8) | b);
			}
		}
	}

	/** Whether the art-pixel lies on ground that is its own light: magma. */
	private static boolean emissive(World w, int z, int ax, int ay) {
		int tx = Math.floorDiv(ax, CHUNK_PX), ty = Math.floorDiv(ay, CHUNK_PX);
		return tx >= 0 && ty >= 0 && tx < w.getColums() && ty < w.getRows()
				&& w.getTile(tx, ty, z).getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_MAGMA;
	}

	/** Roots: a lighter brown than the surface's wood, since the cave's dark takes 0.42 of it. */
	static final int[] ROOT = { 0x5a4430, 0x7c5c3e, 0x9e7a52 };

	/**
	 * Hanging roots on the cave level: under every tree on the surface a tangle
	 * of strands hangs from the ceiling, seen from above as lines falling south
	 * (the way the shafts fall north: a thing in the air, drawn at a slant), each
	 * with its own place, length and wander, and a shadow a pixel south-east on
	 * the floor. Painted before the light, so the dark takes them too. Only over
	 * open cave floor; never over a see-down.
	 */
	static void hangRoots(BufferedImage img, World w, int z, int y0Tile) {
		if (z != w.getSurfaceZ() - 1) {
			return;
		}
		int ts = ResourceManager.tileSize;
		int ay0 = y0Tile * CHUNK_PX, ay1 = ay0 + img.getHeight() * CHUNK_PX / ts;
		for (net.hedinger.prototype.engine.Flora f : w.flora(w.getSurfaceZ())) {
			if (!f.kind.isTree()) {
				continue;
			}
			if (f.gy + ROOT_REACH < ay0 || f.gy - CHUNK_PX > ay1) {
				continue;
			}
			int strands = 4 + (int) (net.hedinger.prototype.engine.Hash.unit(f.gx, f.gy, 7301) * 4);
			for (int i = 0; i < strands; i++) {
				int x = f.gx - 8 + (int) (net.hedinger.prototype.engine.Hash.unit(f.gx + i, f.gy, 7302) * 17);
				int y = f.gy - 6 + (int) (net.hedinger.prototype.engine.Hash.unit(f.gx, f.gy + i, 7303) * 8);
				int len = 8 + (int) (net.hedinger.prototype.engine.Hash.unit(f.gx + i, f.gy + i, 7304) * (ROOT_REACH - 8));
				for (int s = 0; s < len; s++) {
					if (net.hedinger.prototype.engine.Hash.unit(x * 31 + i, y + s, 7305) < 0.3) {
						x += net.hedinger.prototype.engine.Hash.unit(x, y + s, 7306) < 0.5 ? -1 : 1;
					}
					int k = s < len * 0.3 ? 2 : s < len * 0.75 ? 1 : 0;
					shadeArt(img, w, z, x + 1, y + s + 1, y0Tile, 0.55); // its shadow on the floor
					paintArt(img, w, z, x, y + s, y0Tile, ROOT[k]);
					if (net.hedinger.prototype.engine.Hash.unit(x, y + s, 7307) < 0.15) { // a rootlet
						paintArt(img, w, z, x + (net.hedinger.prototype.engine.Hash.unit(x, y + s, 7308) < 0.5 ? -1 : 1), y + s + 1, y0Tile, ROOT[0]);
					}
				}
			}
		}
	}

	/** How far below its tree a root may hang, in art-px. */
	static final int ROOT_REACH = 26;

	private static void paintArt(BufferedImage img, World w, int z, int ax, int ay, int y0Tile, int rgb) {
		forArt(img, w, z, ax, ay, y0Tile, (px, py, argb) -> (argb & 0xFF000000) | rgb);
	}

	private static void shadeArt(BufferedImage img, World w, int z, int ax, int ay, int y0Tile, double f) {
		forArt(img, w, z, ax, ay, y0Tile, (px, py, argb) -> (argb & 0xFF000000)
				| ((int) (((argb >> 16) & 255) * f) << 16) | ((int) (((argb >> 8) & 255) * f) << 8) | (int) ((argb & 255) * f));
	}

	private interface PixelOp {
		int apply(int px, int py, int argb);
	}

	/** Every render pixel of art-pixel (ax, ay) inside this band, on open floor that is not a see-down. */
	private static void forArt(BufferedImage img, World w, int z, int ax, int ay, int y0Tile, PixelOp op) {
		int ts = ResourceManager.tileSize, tx = Math.floorDiv(ax, CHUNK_PX), ty = Math.floorDiv(ay, CHUNK_PX);
		if (tx < 0 || ty < 0 || tx >= w.getColums() || ty >= w.getRows() || w.getTile(tx, ty, z).isSolid()) {
			return;
		}
		int x0 = (int) Math.floor(ax * (double) ts / CHUNK_PX), x1 = (int) Math.floor((ax + 1) * (double) ts / CHUNK_PX);
		int y0 = (int) Math.floor(ay * (double) ts / CHUNK_PX) - y0Tile * ts, y1 = (int) Math.floor((ay + 1) * (double) ts / CHUNK_PX) - y0Tile * ts;
		for (int py = Math.max(0, y0); py < Math.min(img.getHeight(), y1); py++) {
			for (int px = Math.max(0, x0); px < Math.min(img.getWidth(), x1); px++) {
				int argb = img.getRGB(px, py);
				if ((argb >>> 24) != 0) {
					img.setRGB(px, py, op.apply(px, py, argb));
				}
			}
		}
	}

	/**
	 * The glow of what shines on its own below the ground: fungus beds and
	 * crystals. Like the light from above it only lifts the dark -- no colour,
	 * nothing added -- the tinted versions read as coloured haze, and a tight
	 * tinted square read as a square. Each source lights its own tile at
	 * {@code s} and fades over {@code r} tiles round it; rock does not catch it,
	 * but a crystal cluster, solid itself, is its own light.
	 */
	private static double glowAtArt(World w, int z, int ax, int ay) {
		int cols = w.getColums(), rows = w.getRows(), tx = Math.floorDiv(ax, CHUNK_PX), ty = Math.floorDiv(ay, CHUNK_PX);
		if (tx < 0 || ty < 0 || tx >= cols || ty >= rows) {
			return 0;
		}
		net.hedinger.prototype.engine.Tile here = w.getTile(tx, ty, z);
		if (here.isSolid() && here.getType() != net.hedinger.prototype.engine.Tile.TileType.TYPE_CRYSTAL) {
			return 0;
		}
		double best = 0;
		for (int y = ty - GLOW_REACH; y <= ty + GLOW_REACH; y++) {
			for (int x = tx - GLOW_REACH; x <= tx + GLOW_REACH; x++) {
				if (x < 0 || y < 0 || x >= cols || y >= rows) {
					continue;
				}
				double s, r;
				switch (w.getTile(x, y, z).getType()) {
				case TYPE_FUNGUS -> { s = 0.5; r = 1.5; }
				case TYPE_LICHEN -> { s = 0.35; r = 1.2; } // fainter than the fungus: a crust, not a bed
				case TYPE_CRYSTAL -> { s = 0.75; r = 2.5; }
				case TYPE_CRYSTAL_BED -> { s = 0.45; r = 1.3; }
				default -> { continue; }
				}
				double fx = (ax + 0.5) / CHUNK_PX - (x + 0.5), fy = (ay + 0.5) / CHUNK_PX - (y + 0.5);
				double d = Math.max(0, Math.max(Math.abs(fx), Math.abs(fy)) - 0.5); // 0 on the source tile
				best = Math.max(best, s * Math.max(0, 1 - d / r));
			}
		}
		return best;
	}

	/** How many tiles round a source its glow can reach: the widest r, rounded up. */
	static final int GLOW_REACH = 3;

	private static int lit(int c, double m, double a) {
		double v = c * m;
		return (int) Math.round(Math.min(255, v + (255 - v) * a));
	}

	/** The light on one art-pixel: the field between tile centres, and the shaft columns. */
	/** The floor's light at one art-pixel: the field read smoothly between tile centres. */
	private static double lightAtArt(World w, int z, double[] light, int ax, int ay) {
		int cols = w.getColums(), rows = w.getRows();
		double fx = (ax + 0.5) / CHUNK_PX - 0.5, fy = (ay + 0.5) / CHUNK_PX - 0.5;
		int x0 = (int) Math.floor(fx), y0 = (int) Math.floor(fy);
		double tx = fx - x0, ty = fy - y0, v = 0;
		for (int j = 0; j <= 1; j++) {
			for (int i = 0; i <= 1; i++) {
				int x = Math.max(0, Math.min(cols - 1, x0 + i)), y = Math.max(0, Math.min(rows - 1, y0 + j));
				v += light[y * cols + x] * (i == 0 ? 1 - tx : tx) * (j == 0 ? 1 - ty : ty);
			}
		}
		int tileX = Math.floorDiv(ax, CHUNK_PX), tileY = Math.floorDiv(ay, CHUNK_PX);
		if (tileX < 0 || tileY < 0 || tileX >= cols || tileY >= rows || w.getTile(tileX, tileY, z).isSolid()) {
			return 0; // rock is not lit -- only floor catches it
		}
		// The field carries light five tiles along open floor; drawn as is, one hole
		// lit a room. Raised to a power it keeps its shape and loses its reach -- a
		// core about two tiles across -- and the whole reach comes back at a
		// fraction, a faint wide pool.
		return Math.min(1, Math.max(Math.pow(v, POOL), GLOW * v));
	}

	/** The shaft columns at one art-pixel: only an opening a little south of it can reach it. */
	private static double shaftsAtArt(World w, double[] light, boolean[] open, int ax, int ay) {
		int cols = w.getColums(), rows = w.getRows(), tileX = Math.floorDiv(ax, CHUNK_PX), tileY = Math.floorDiv(ay, CHUNK_PX);
		double v = 0;
		for (int oy = tileY; oy <= tileY + SHAFT_RISE / CHUNK_PX + 1; oy++) {
			for (int ox = tileX - 1; ox <= tileX + 1; ox++) {
				// a wide opening rises from its north edge only: a column from every
				// tile of it stacked into one striped block
				if (ox >= 0 && oy >= 0 && ox < cols && oy < rows && open[oy * cols + ox]
						&& (oy == 0 || !open[(oy - 1) * cols + ox])) {
					v = Math.max(v, shaft(light[oy * cols + ox], ox, oy, ax, ay));
				}
			}
		}
		return Math.min(1, v);
	}

	/**
	 * One opening's column at an art-pixel: a faint haze, and vertical lines on
	 * alternate columns, both fading as they rise north. Each line fades over its
	 * own length (hashed per line), so the column's top is ragged: with one shared
	 * length every line of a row of openings ended on the same horizontal.
	 */
	private static double shaft(double s, int ox, int oy, int ax, int ay) {
		int dx = ax - (ox * CHUNK_PX + CHUNK_PX / 2), up = oy * CHUNK_PX + CHUNK_PX / 2 - ay, d = Math.abs(dx);
		if (up <= -SHAFT_FOOT || d >= SHAFT_HALF) {
			return 0;
		}
		// The foot is ragged too: each line lands at its own depth, up to
		// SHAFT_FOOT art-px either side of the opening's middle, and the haze
		// fades in over the same band. With one shared foot every line of an
		// opening's edge came down on the same horizontal.
		double haze = 0.55 * (1 - d / (double) SHAFT_HALF) * Math.max(0, 1 - up / (double) SHAFT_RISE)
				* Math.min(1, (up + SHAFT_FOOT) / (2.0 * SHAFT_FOOT));
		double line = 0;
		if ((dx & 1) == 0) {
			int foot = (int) Math.floor((net.hedinger.prototype.engine.Hash.unit(ax, oy, 7179) * 2 - 1) * SHAFT_FOOT);
			double len = SHAFT_RISE * (0.65 + 0.5 * net.hedinger.prototype.engine.Hash.unit(ax, oy, 7177));
			if (up > foot) {
				// and its own strength, so the column reads as light through air
				// rather than a row of equal bars
				double strength = 0.55 + 0.45 * net.hedinger.prototype.engine.Hash.unit(ax, oy, 7181);
				line = strength * (1.0 - d * 0.1) * Math.max(0, 1 - (up - foot) / len);
			}
		}
		return s * Math.max(haze, line);
	}



	/**
	 * Encodes a sub-rectangle of {@code full} (a map chunk) to PNG bytes.
	 *
	 * <p>Why PNG stays the wire format (a decision, not an accident): the
	 * payload is lossless flat-colour pixel art, which PNG's palette+filter
	 * pipeline compresses to ~19 KB a chunk at art resolution; the browser
	 * decodes it natively off the main thread and the client copies it into a
	 * canvas ONCE, so no PNG is ever touched again at render time — GPU
	 * textures upload from those canvases. Raw RGBA would be ~4x the bytes,
	 * and WebP-lossless's ~25% would cost a Java-side encoder dependency for
	 * a payload that is already far below the page's other traffic.
	 */
	static byte[] chunkPng(BufferedImage full, int x0, int y0, int w, int h) {
		// Encode at ART resolution, not render resolution: the bake draws
		// art-pixels as (tileSize/CHUNK_PX)-square blocks, so the full-res
		// slice carries 16x more pixels than the art holds — the whole level's
		// chunks were ~18 MB of PNG, alone putting the first paint tens of
		// seconds out on an ordinary connection. Nearest sampling keeps exactly
		// one sample per art-pixel (lossless for everything on the art grid;
		// the decorative shrubs get snapped onto it). The client
		// upscales nearest-neighbour, so the screen shows the same art.
		int ts = ResourceManager.tileSize;
		int aw = w / ts * CHUNK_PX, ah = h / ts * CHUNK_PX;
		BufferedImage sub = new BufferedImage(aw, ah, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = sub.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
				RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		g.drawImage(full, 0, 0, aw, ah, x0, y0, x0 + w, y0 + h, null);
		g.dispose();
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
			ImageIO.write(sub, "png", out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException("chunk encode failed", e);
		}
	}

	/** Pixels per tile in the low map: the whole level in one small picture.
	 *  Two, not the three of the client's far-zoom mirror: a phone fits the
	 *  288-tile world into some 400 CSS pixels, under two per tile, and at
	 *  three the JPEG was 77 KB against 35 at two. The bytes are the point. */
	static final int LOW_PX = 2;

	/** JPEG quality of the low map. As a PNG the same picture was five times
	 *  the size -- the film grain the bake lays over every tile is noise, and
	 *  noise is what PNG cannot compress. */
	static final float LOW_QUALITY = 0.6f;

	/**
	 * The whole level small, {@link #LOW_PX} pixels per tile: the 288x176 world
	 * comes out at 576x352, against the several megabytes its two hundred
	 * chunks weigh. The client paints it first, so the map is on screen after
	 * one request, and the chunks replace it as they arrive. A phone on a
	 * mobile link used to sit on a black world for as long as the chunk queue
	 * took behind the entity stream -- ten seconds and more on a thousand-body
	 * world -- with nothing to look at but the dots.
	 *
	 * <p>Bilinear from the render-resolution bands, which is exactly what the
	 * client's {@code refreshGroundLow} does to the chunks it has, so the
	 * placeholder and the real mirror are the same picture.
	 *
	 * <p>It keeps its alpha, and ships it in two parts: the colour as a JPEG
	 * ({@link #lowJpeg}) and the alpha as a small greyscale PNG
	 * ({@link #lowAlpha}), which the client puts back together. Alpha was
	 * dropped once, on the understanding that a pit would be painted over the
	 * page background only for the second before its chunk landed. That
	 * stopped being true when chunks came to be fetched at near zoom only: at
	 * the zoom a world opens at, the low map is the ground for as long as the
	 * viewer stays there, and the sky -- nearly all open air -- was a black sheet
	 * with the plateaus on it. Colour is noise and wants JPEG; alpha is a
	 * handful of flat values (opaque, the pit veil, the lip between) and
	 * compresses to a few kilobytes as a PNG, where the whole picture as a
	 * PNG with alpha is five to eight times the JPEG.
	 */
	static BufferedImage lowCanvas(int cols, int rows) {
		// Cleared to nothing: ARGB starts transparent, and whatever the bands
		// leave unpainted is a window, exactly as in a chunk.
		return new BufferedImage(cols * LOW_PX, rows * LOW_PX, BufferedImage.TYPE_INT_ARGB);
	}

	/** Draws one baked band (its top at tile row {@code tileY0}) into its strip
	 *  of the low map, bilinear. */
	static void lowBand(BufferedImage low, BufferedImage band, int tileY0) {
		int ts = ResourceManager.tileSize;
		int y0 = tileY0 * LOW_PX, h = band.getHeight() / ts * LOW_PX;
		Graphics2D g = low.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(band, 0, y0, low.getWidth(), y0 + h, 0, 0, band.getWidth(), band.getHeight(), null);
		g.dispose();
	}

	/** Encodes a finished low map's colour, alpha dropped (see {@link #lowAlpha}). */
	static byte[] lowJpeg(BufferedImage low) {
		BufferedImage rgb = new BufferedImage(low.getWidth(), low.getHeight(), BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < low.getHeight(); y++) {
			for (int x = 0; x < low.getWidth(); x++) {
				rgb.setRGB(x, y, low.getRGB(x, y) & 0xFFFFFF);
			}
		}
		try {
			javax.imageio.ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
			javax.imageio.ImageWriteParam prm = w.getDefaultWriteParam();
			prm.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
			prm.setCompressionQuality(LOW_QUALITY);
			ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 15);
			w.setOutput(new javax.imageio.stream.MemoryCacheImageOutputStream(out));
			w.write(null, new javax.imageio.IIOImage(rgb, null, null), prm);
			w.dispose();
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException("low map encode failed", e);
		}
	}

	/** Encodes a finished low map's alpha as a greyscale PNG, grey = alpha. */
	static byte[] lowAlpha(BufferedImage low) {
		BufferedImage mask = new BufferedImage(low.getWidth(), low.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
		for (int y = 0; y < low.getHeight(); y++) {
			for (int x = 0; x < low.getWidth(); x++) {
				mask.getRaster().setSample(x, y, 0, low.getRGB(x, y) >>> 24);
			}
		}
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 12);
			ImageIO.write(mask, "png", out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException("low map alpha encode failed", e);
		}
	}

	/** Builds a chunked-bake renderer: per-tile base sprites only, no whole-level
	 *  image. Built once and reused across every chunk of every level. */
	static net.hedinger.prototype.engine.LayerRenderer chunkRenderer(World terrain) {
		loadResourcesOnce();
		terrain.alignTiles();
		net.hedinger.prototype.engine.LayerRenderer lr = new net.hedinger.prototype.engine.LayerRenderer(terrain);
		lr.buildTilesOnly(terrain);
		return lr;
	}

	/**
	 * Renders one map chunk (level {@code z}, chunk {@code (cx,cy)} of
	 * {@code chunkTiles}-square tiles) to PNG bytes in <em>bounded</em> memory:
	 * only a chunk-sized image is ever allocated, regardless of world size. Each
	 * chunk renders the whole level clipped to its region — so overlays that
	 * bleed across tile boundaries (grass feathering, water shores) stay seamless
	 * — then translates so the chunk's top-left maps to pixel (0,0).
	 */
	static byte[] renderChunk(World terrain, net.hedinger.prototype.engine.LayerRenderer lr,
			int z, int cx, int cy, int chunkTiles) {
		int ts = ResourceManager.tileSize;
		int cols = terrain.getColums(), rows = terrain.getRows();
		int x0 = cx * chunkTiles, y0 = cy * chunkTiles;
		int cw = Math.min(chunkTiles, cols - x0), ch = Math.min(chunkTiles, rows - y0);
		int wpx = cw * ts, hpx = ch * ts;
		BufferedImage img = new BufferedImage(wpx, hpx, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		// Full-level clip while the view sets up, so its camera aligns tile (0,0)
		// to pixel (0,0) exactly as the whole-level bake does (drawing outside the
		// chunk image is harmlessly discarded).
		g.setClip(0, 0, cols * ts, rows * ts);
		View view = new View(terrain, lr);
		view.think(g, 0, 0, z - view.getCamZ(), 0, 0);
		g.translate(-x0 * ts, -y0 * ts); // world tile (x0,y0) -> image pixel (0,0)
		g.setClip(x0 * ts, y0 * ts, wpx, hpx);
		// Same passes and order as the whole-level bake, so the chunk is
		// pixel-identical to the corresponding slice (grain/effects included).
		// This level's art alone. renderWorld composites the whole stack with a
		// dimming scrim per floor, which is the DESKTOP view; a served chunk is
		// one level, and its alpha means "you can see down" — the client draws
		// the floor below itself, at parallax. See World.renderLevel.
		view.renderLevelOnly(g, z); // no clearScreen: see renderLevelImage
		view.renderEffects(g);
		g.dispose();
		// Encode at ART resolution, not render resolution. The bake draws
		// art-pixels as (tileSize/12)-square blocks, so the full-res image
		// carries 16x more pixels than the art actually holds — and the whole
		// level's chunks were ~18 MB of PNG, which alone put the first paint
		// tens of seconds out on an ordinary connection. A nearest downscale
		// keeps exactly one sample per art-pixel (lossless for everything on
		// the art grid; the decorative shrubs get snapped onto it, which
		// the design system counts as a feature). The client upscales
		// nearest-neighbour, so what reaches the screen is the same art.
		int aw = cw * CHUNK_PX, ah = ch * CHUNK_PX;
		BufferedImage art = new BufferedImage(aw, ah, BufferedImage.TYPE_INT_ARGB);
		Graphics2D ag = art.createGraphics();
		ag.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
				RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		ag.drawImage(img, 0, 0, aw, ah, null);
		ag.dispose();
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
			ImageIO.write(art, "png", out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException("chunk encode failed", e);
		}
	}

	private LayerBaker() {
	}
}
