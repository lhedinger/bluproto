package net.hedinger.prototype.engine;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.PriorityQueue;
import java.util.Stack;
import java.util.TreeMap;

import net.hedinger.prototype.entities.NPC;

public class World {

	Grid[] levels;
	int cols;
	int rows;
	int lvls;
	/** Which level is the ground — see {@link #getSurfaceZ()}. */
	int surfaceZ;
	int spawnCounter = 0;

	// Monotonic simulation clock, advanced once per think(). Drives lazy
	// vegetation regrowth (and, later, day/night and field dynamics).
	private long tick = 0;

	public long getTick() {
		return tick;
	}

	/** Puts every queued spawn into the world now. A tick does this after its
	 *  entities have run; a restored world does it at once, so the first thing
	 *  that runs in it -- the steward counting heads -- sees its population. */
	public void admitSpawns() {
		if (spawnQueue.size() > 0) {
			for (Entity e : spawnQueue) {
				// An entity removed while still queued must not claim a tile
				// slot -- its markRemoved() purge already ran (or never will).
				if (e != null && !e.isRemoved()) {
					entities.put(e.getID(), e);
					getTile(e.getX(), e.getY(), e.getZ()).addEntity(e.getID());
				}
			}
			spawnQueue = new LinkedHashSet<Entity>();
		}
	}

	/** Takes every entity {@code gone} accepts out of this world at once,
	 *  queued or admitted, freeing its tile and its id. */
	public void discard(java.util.function.Predicate<Entity> gone) {
		IntObjectMap<Entity> keep = new IntObjectMap<Entity>();
		for (Entity e : entities.values()) {
			if (e == null) {
				continue;
			}
			if (gone.test(e)) {
				e.remove();
			} else {
				keep.put(e.getID(), e);
			}
		}
		entities = keep;
		spawnQueue.removeIf(gone);
	}

	/** Sets the clock of a world being restored from a save, before it first
	 *  ticks, so ages, vegetation and births written against the old clock
	 *  read the same here. */
	public void resumeAt(long t) {
		tick = t;
	}

	/** The spawn index the next entity gets: part of every id, so a restored
	 *  world continues the count instead of reusing ids its records name. */
	public int spawnCount() {
		return spawnCounter;
	}

	/** Continues the spawn count of a restored world from {@code n}, never
	 *  backwards. */
	public void continueSpawnCount(int n) {
		spawnCounter = Math.max(spawnCounter, n);
	}

	boolean fogofwar = false;

	int max_view_depth = 3;

	IntObjectMap<Entity> entities;
	LinkedHashSet<Entity> spawnQueue;

	/** A named built area on level {@code z}: tiles x0..x1, y0..y1, ends
	 *  included. The generator records one for each building it stamps, so
	 *  the viewer can say whose rooms these are. */
	public record Place(String name, int z, int x0, int y0, int x1, int y1) {
	}

	private final java.util.List<Place> places = new java.util.ArrayList<>();

	/** Records a named area (see {@link Place}). */
	public void addPlace(String name, int z, int x0, int y0, int x1, int y1) {
		places.add(new Place(name, z, x0, y0, x1, y1));
	}

	/** The named areas, in the order they were built. */
	public java.util.List<Place> places() {
		return java.util.Collections.unmodifiableList(places);
	}

	public World(int c, int r, int l) {

		if (c < 1 || r < 1 || l < 1) {
			return;
		}

		cols = c;
		rows = r;
		lvls = l;
		surfaceZ = l - 1; // until told otherwise: the ground is the top floor

		entities = new IntObjectMap<Entity>();

		levels = new Grid[l];
		for (int z = 0; z < l; z++) {
			levels[z] = new Grid(this, c, r, z);
		}

		spawnQueue = new LinkedHashSet<Entity>();

		init();
	}

	private void init() {
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				for (int z = 0; z < lvls; z++) {
					if (z > 0 && Utils.random() * 3 < 1) {
						setTile(x, y, z, Tile.TileType.TYPE_HOLE);
					} else {
						setTile(x, y, z, Tile.TileType.TYPE_WALL);
					}
				}
			}
		}
	}

	/**
	 * Per-tick role census: the entity table bucketed once per tick by level
	 * and ecological guild, so a creature's perception scans walk a dozen
	 * predators (or the corpses, or the switches) instead of the whole world.
	 * The full-table scans this replaces were O(population) per scanning
	 * creature — the sim's dominant cost once herds passed a few hundred.
	 *
	 * <p>Rebuilt at the top of {@link #think()} and read-only for the rest of
	 * the tick. A body that dies mid-tick is caught by the per-candidate
	 * liveness checks every consumer already makes; a body spawned mid-tick
	 * enters the world (and the census) at the next tick boundary anyway.
	 */
	public static final class Census {
		private final java.util.List<java.util.List<NPC>> creatures = new java.util.ArrayList<>();
		private final java.util.List<java.util.List<NPC>> predators = new java.util.ArrayList<>();
		private final java.util.List<java.util.List<NPC>> prey = new java.util.ArrayList<>();
		private final java.util.List<java.util.List<NPC>> corpses = new java.util.ArrayList<>();
		private final java.util.List<java.util.List<NPC>> items = new java.util.ArrayList<>();
		private final java.util.List<java.util.List<PheromoneCloud>> clouds = new java.util.ArrayList<>();
		private final java.util.List<java.util.List<net.hedinger.prototype.entities.Switch>> switches =
				new java.util.ArrayList<>();
		private final java.util.List<Buckets<NPC>> creatureBuckets = new java.util.ArrayList<>();
		private final java.util.List<Buckets<NPC>> predatorBuckets = new java.util.ArrayList<>();
		private final java.util.List<Buckets<NPC>> preyBuckets = new java.util.ArrayList<>();
		private final java.util.List<Buckets<NPC>> corpseBuckets = new java.util.ArrayList<>();
		private final java.util.List<Buckets<NPC>> itemBuckets = new java.util.ArrayList<>();
		private final java.util.List<Buckets<PheromoneCloud>> cloudBuckets = new java.util.ArrayList<>();
		/** The pheromone field, one concentration per tile per level. */
		private final java.util.List<double[]> phero = new java.util.ArrayList<>();
		private final int cols, rows;

		private Census(int levels, int cols, int rows) {
			this.cols = cols;
			this.rows = rows;
			for (int z = 0; z < levels; z++) {
				creatures.add(new java.util.ArrayList<>());
				predators.add(new java.util.ArrayList<>());
				prey.add(new java.util.ArrayList<>());
				corpses.add(new java.util.ArrayList<>());
				items.add(new java.util.ArrayList<>());
				clouds.add(new java.util.ArrayList<>());
				switches.add(new java.util.ArrayList<>());
			}
		}

		static Census build(World w) {
			Census c = new Census(w.getLevels(), w.cols, w.rows);
			w.rasterFlip ^= 1; // this census stamps into the other set of fields
			for (Entity e : w.entities.values()) {
				if (e == null || e.isRemoved()) {
					continue;
				}
				int z = e.getLvl();
				if (z < 0 || z >= c.creatures.size()) {
					continue;
				}
				if (e instanceof net.hedinger.prototype.entities.Switch sw) {
					c.switches.get(z).add(sw);
					continue;
				}
				if (e instanceof PheromoneCloud pc) {
					c.clouds.get(z).add(pc);
					continue;
				}
				if (e instanceof net.hedinger.prototype.entities.Item it) {
					c.items.get(z).add(it); // things to pick up: their own list, never a creature
					continue;
				}
				if (!(e instanceof NPC n)) {
					continue;
				}
				if (n.isDead()) {
					c.corpses.get(z).add(n); // scavengeable while it lasts
					continue;
				}
				c.creatures.get(z).add(n);
				String role = n.ecoRole();
				if ("predator".equals(role)) {
					c.predators.get(z).add(n);
				} else if ("herbivore".equals(role)) {
					c.prey.get(z).add(n);
				}
			}
			for (int z = 0; z < c.creatures.size(); z++) {
				// Each list in cell order (stable, so ids still break ties within
				// a cell): a near scan's gather then comes out already in census
				// order and needs no sort -- see Buckets.near.
				Buckets.orderByCell(c.creatures.get(z), w.cols, w.rows);
				Buckets.orderByCell(c.predators.get(z), w.cols, w.rows);
				Buckets.orderByCell(c.prey.get(z), w.cols, w.rows);
				Buckets.orderByCell(c.corpses.get(z), w.cols, w.rows);
				Buckets.orderByCell(c.items.get(z), w.cols, w.rows);
				Buckets.orderByCell(c.clouds.get(z), w.cols, w.rows);
				c.creatureBuckets.add(new Buckets<>(c.creatures.get(z), w.cols, w.rows));
				c.predatorBuckets.add(new Buckets<>(c.predators.get(z), w.cols, w.rows));
				c.preyBuckets.add(new Buckets<>(c.prey.get(z), w.cols, w.rows));
				c.corpseBuckets.add(new Buckets<>(c.corpses.get(z), w.cols, w.rows));
				c.itemBuckets.add(new Buckets<>(c.items.get(z), w.cols, w.rows));
				c.cloudBuckets.add(new Buckets<>(c.clouds.get(z), w.cols, w.rows));
				c.phero.add(rasterise(c.clouds.get(z), w.cols, w.rows, w.rasterBuffer(z)));
			}
			return c;
		}

		/** Live non-item bodies on the level (every guild, minded included). */
		public java.util.List<NPC> creatures(int z) {
			return creatures.get(z);
		}

		public java.util.List<NPC> predators(int z) {
			return predators.get(z);
		}

		public java.util.List<NPC> prey(int z) {
			return prey.get(z);
		}

		public java.util.List<NPC> corpses(int z) {
			return corpses.get(z);
		}

		/** The pheromone clouds on the level, in entity order. */
		public java.util.List<PheromoneCloud> clouds(int z) {
			return clouds.get(z);
		}

		/** The clouds in the cells within r, in entity order (a superset). */
		public java.util.List<PheromoneCloud> cloudsNear(int z, double x, double y, double r) {
			return cloudBuckets.get(z).near(x, y, r);
		}

		// ---- the pheromone field ----------------------------------------------
		//
		// Pheromone is sensed as a FIELD: one concentration per tile, the sum at
		// the tile's centre of every cloud whose radius reaches it, rasterised
		// once per census. A cloud is a few tiles across, so stamping the whole
		// level costs a few dozen tile writes per cloud however many bodies
		// then sniff it, and a body's sniff is one array read whatever the
		// cloud count -- where it used to sum every cloud on the level, per
		// body, per tick. The price is precision: a body reads its tile's
		// centre, not its own point, so within a tile the field is flat. Many
		// clouds may cover one tile; they add, as they always did.

		static double[] rasterise(java.util.List<PheromoneCloud> clouds, int cols, int rows, double[] f) {
			java.util.Arrays.fill(f, 0.0);
			for (PheromoneCloud c : clouds) {
				if (c.isRemoved()) {
					continue;
				}
				double r = c.getSize();
				int x0 = Math.max(0, (int) Math.floor(c.getX() - r)), x1 = Math.min(cols - 1, (int) Math.floor(c.getX() + r));
				int y0 = Math.max(0, (int) Math.floor(c.getY() - r)), y1 = Math.min(rows - 1, (int) Math.floor(c.getY() + r));
				for (int ty = y0; ty <= y1; ty++) {
					for (int tx = x0; tx <= x1; tx++) {
						double v = c.concentrationAt(tx + 0.5, ty + 0.5);
						if (v > 0) {
							f[ty * cols + tx] += v;
						}
					}
				}
			}
			return f;
		}

		/** The field's reading at the tile under a world point; 0 off the map. */
		public double pheromoneAt(int z, double x, double y) {
			int tx = (int) Math.floor(x), ty = (int) Math.floor(y);
			if (z < 0 || z >= phero.size() || tx < 0 || ty < 0 || tx >= cols || ty >= rows) {
				return 0;
			}
			return phero.get(z)[ty * cols + tx];
		}

		// ---- the near scans ---------------------------------------------------
		//
		// Every consumer of these lists asks the same question -- who is within
		// r of me -- and used to answer it by walking the whole level, which made
		// a tick quadratic in bodies: on a thousand-body world the line-of-sight
		// sense pass alone was forty percent of the tick, and most of it was
		// range checks that failed. Each near scan returns the bodies of the
		// cells a radius touches, a SUPERSET of the disc, in exactly the order
		// the full list holds them -- so a consumer that filters by its own
		// range, as every one of them does, sees the same bodies in the same
		// order and computes the same answer to the last bit. A nearest found by
		// strict less-than keeps its tie-break; a kin centroid summed in floating
		// point keeps its rounding. That is what makes this a cut and not a
		// change: NearScansAreTheCensusScansCut pins it against the full walk.

		public java.util.List<NPC> creaturesNear(int z, double x, double y, double r) {
			return creatureBuckets.get(z).near(x, y, r);
		}

		public java.util.List<NPC> predatorsNear(int z, double x, double y, double r) {
			return predatorBuckets.get(z).near(x, y, r);
		}

		public java.util.List<NPC> preyNear(int z, double x, double y, double r) {
			return preyBuckets.get(z).near(x, y, r);
		}

		public java.util.List<NPC> corpsesNear(int z, double x, double y, double r) {
			return corpseBuckets.get(z).near(x, y, r);
		}

		/** Items (food, crates, tools) on the level within r, in census order. */
		public java.util.List<NPC> itemsNear(int z, double x, double y, double r) {
			return itemBuckets.get(z).near(x, y, r);
		}

		/** How many creatures / predators / prey the cells within r hold -- a
		 *  superset count, never an undercount, and no allocation: the per-tick
		 *  situation check every minded body makes before deciding whether to
		 *  spend a full sense pass. */
		public int creaturesNearCount(int z, double x, double y, double r) {
			return creatureBuckets.get(z).countNear(x, y, r);
		}

		public int predatorsNearCount(int z, double x, double y, double r) {
			return predatorBuckets.get(z).countNear(x, y, r);
		}

		public int preyNearCount(int z, double x, double y, double r) {
			return preyBuckets.get(z).countNear(x, y, r);
		}

		public java.util.List<net.hedinger.prototype.entities.Switch> switches(int z) {
			return switches.get(z);
		}
	}

	/**
	 * One level's bodies binned into square cells, in list order: a counting
	 * sort by cell, so the bodies of any cell are a run of ascending list
	 * indices. A query gathers the runs of the cells a square of radius r
	 * touches and sorts the indices once, which restores list order across
	 * cells; sorting a few dozen ints is nothing next to the walk it replaces.
	 * Rebuilt with the census every tick, O(bodies).
	 */
	static final class Buckets<T extends Entity> {
		/** Cell side in tiles. Sense ranges run from 3 to 24; at 8 a long look
		 *  touches at most 7x7 cells and a short one usually 1x1 or 2x2. */
		static final int CELL = 8;
		private final java.util.List<T> all;
		private final int cw, ch;
		private final int[] start; // start[c]..start[c+1] is cell c's run in idx
		private final int[] idx;   // list indices, ascending within a cell

		Buckets(java.util.List<T> all, int cols, int rows) {
			this.all = all;
			cw = Math.max(1, (cols + CELL - 1) / CELL);
			ch = Math.max(1, (rows + CELL - 1) / CELL);
			int n = all.size();
			int[] cellOf = new int[n];
			start = new int[cw * ch + 1];
			for (int i = 0; i < n; i++) {
				T b = all.get(i);
				cellOf[i] = cell(b.getX(), b.getY());
				start[cellOf[i] + 1]++;
			}
			for (int c = 0; c < cw * ch; c++) {
				start[c + 1] += start[c];
			}
			idx = new int[n];
			int[] fill = start.clone();
			for (int i = 0; i < n; i++) {
				idx[fill[cellOf[i]]++] = i;
			}
		}

		/** Puts a list in cell order, row-major, keeping the order it had
		 *  within a cell. The census lists are held this way so that a
		 *  gather over a box of cells -- rows ascending, cells ascending
		 *  within a row -- is ascending in list index without a sort. */
		static <T extends Entity> void orderByCell(java.util.List<T> list, int cols, int rows) {
			int cw = Math.max(1, (cols + CELL - 1) / CELL);
			int ch = Math.max(1, (rows + CELL - 1) / CELL);
			int n = list.size();
			if (n < 2) {
				return;
			}
			int[] cellOf = new int[n];
			int[] start = new int[cw * ch + 1];
			for (int i = 0; i < n; i++) {
				T b = list.get(i);
				int x = (int) Math.floor(b.getX() / CELL), y = (int) Math.floor(b.getY() / CELL);
				x = x < 0 ? 0 : (x >= cw ? cw - 1 : x);
				y = y < 0 ? 0 : (y >= ch ? ch - 1 : y);
				cellOf[i] = y * cw + x;
				start[cellOf[i] + 1]++;
			}
			for (int c = 0; c < cw * ch; c++) {
				start[c + 1] += start[c];
			}
			java.util.ArrayList<T> sorted = new java.util.ArrayList<>(java.util.Collections.nCopies(n, (T) null));
			for (int i = 0; i < n; i++) {
				sorted.set(start[cellOf[i]]++, list.get(i));
			}
			for (int i = 0; i < n; i++) {
				list.set(i, sorted.get(i));
			}
		}

		private int cx(double x) {
			int c = (int) Math.floor(x / CELL);
			return c < 0 ? 0 : (c >= cw ? cw - 1 : c);
		}

		private int cy(double y) {
			int c = (int) Math.floor(y / CELL);
			return c < 0 ? 0 : (c >= ch ? ch - 1 : c);
		}

		private int cell(double x, double y) {
			return cy(y) * cw + cx(x);
		}

		/** The bodies in the cells a radius touches, counted without gathering. */
		int countNear(double x, double y, double r) {
			if (all.isEmpty()) {
				return 0;
			}
			int x0 = cx(x - r), x1 = cx(x + r), y0 = cy(y - r), y1 = cy(y + r);
			int count = 0;
			for (int yy = y0; yy <= y1; yy++) {
				for (int xx = x0; xx <= x1; xx++) {
					int c = yy * cw + xx;
					count += start[c + 1] - start[c];
				}
			}
			return count;
		}

		java.util.List<T> near(double x, double y, double r) {
			if (all.isEmpty()) {
				return all;
			}
			int x0 = cx(x - r), x1 = cx(x + r), y0 = cy(y - r), y1 = cy(y + r);
			int count = 0;
			for (int yy = y0; yy <= y1; yy++) {
				for (int xx = x0; xx <= x1; xx++) {
					int c = yy * cw + xx;
					count += start[c + 1] - start[c];
				}
			}
			if (count == all.size()) {
				return all; // the whole level: the list itself, in its own order
			}
			int[] got = new int[count];
			int k = 0;
			for (int yy = y0; yy <= y1; yy++) {
				for (int xx = x0; xx <= x1; xx++) {
					int c = yy * cw + xx;
					for (int j = start[c]; j < start[c + 1]; j++) {
						got[k++] = idx[j];
					}
				}
			}
			// No sort: the list is in cell order (orderByCell) and the box was
			// walked rows ascending, cells ascending, so got[] is ascending.
			java.util.ArrayList<T> out = new java.util.ArrayList<>(count);
			for (int i : got) {
				out.add(all.get(i));
			}
			return out;
		}
	}

	private Census census;

	// Two sets of pheromone fields, one per level each, that the census
	// stamps into turn and turn about: the field is cols x rows doubles per
	// level, and allocating it afresh for every census was a megabyte and a
	// half of garbage a tick at four levels. A census always stamps into the
	// set the previous census did not use, so a reader still holding that
	// census reads a field nobody is writing; only a reader two censuses
	// behind -- the viewer's overlay at worst -- could see one mid-stamp,
	// and the sim itself reads the current census only.
	private double[][][] rasterPool;
	private int rasterFlip;

	double[] rasterBuffer(int z) {
		if (rasterPool == null) {
			rasterPool = new double[2][getLevels()][];
		}
		double[] f = rasterPool[rasterFlip][z];
		if (f == null || f.length != cols * rows) {
			f = rasterPool[rasterFlip][z] = new double[cols * rows];
		}
		return f;
	}

	/** This tick's census; built lazily for callers that poke a freshly
	 *  constructed world before its first tick. */
	public Census census() {
		if (census == null) {
			census = Census.build(this);
		}
		return census;
	}

	public void think() {
		long t0 = System.nanoTime();
		tick++;
		census = Census.build(this);
		long t1 = System.nanoTime();
		int removecount = 0;
		long worst = 0;
		Entity worstEntity = null;
		for (Entity e : entities.values()) {
			if (e != null) {
				long s = System.nanoTime();
				if (!e.run()) {
					removecount++;
				}
				long d = System.nanoTime() - s;
				if (d > worst) {
					worst = d;
					worstEntity = e;
				}
			}
		}
		long t2 = System.nanoTime();

		for (Entity e : entities.values()) {
			if (e != null) {
				e.unmark();
			}
		}

		if (removecount * 2 > entities.size()) {
			IntObjectMap<Entity> clone = new IntObjectMap<Entity>();
			for (Entity e : entities.values()) {
				if (e != null && !e.isRemoved()) {
					clone.put(e.getID(), e);
				}
			}
			entities = clone;
		}

		admitSpawns();
		long t3 = System.nanoTime();

		for (int z = 0; z < lvls; z++) {
			levels[z].think(this);
		}
		long t4 = System.nanoTime();
		// The census again, now the tick is over: a reader between ticks -- the
		// viewer's pheromone field, a scenario that deposits and looks -- sees
		// what the world holds, not what it held at the tick's start; the
		// pheromone field in particular is stamped from the clouds AFTER they
		// have decayed this tick, which is what the next tick's noses sniff. In
		// the next tick this is exactly the census its start would build, and
		// the start still builds one so a body killed or moved between ticks
		// by a hand outside the world is counted where it now stands.
		census = Census.build(this);
		long t5 = System.nanoTime();
		profile = new TickProfile(tick, t1 - t0, t2 - t1, worst,
				worstEntity == null ? "" : worstEntity.getClass().getSimpleName() + " #" + worstEntity.getID(),
				t3 - t2, t4 - t3, t5 - t4);
	}

	/**
	 * Where the last tick's time went, by phase: the census, the entities' run
	 * (and the one costliest body in it), the bookkeeping after, the levels'
	 * own think, and the closing census. Kept so a tick that runs long can be
	 * put down to a phase from outside -- the live world stood still for a
	 * second at a time with no other thread holding it and no collector pause.
	 */
	public record TickProfile(long tick, long censusNanos, long entitiesNanos, long worstEntityNanos,
			String worstEntity, long bookkeepingNanos, long levelsNanos, long closingCensusNanos) {
	}

	private TickProfile profile;

	/** The last tick's profile, or null before the first. */
	public TickProfile lastProfile() {
		return profile;
	}

	/**
	 * Paints a coherent fertility field over every tile so vegetation grows
	 * patchy -- lush blobs separated by poor ground. {@code frequency} sets the
	 * patch scale (~0.15 gives blobs a handful of tiles across). Deterministic
	 * from the seed and consumes no RNG state, so it does not perturb the order
	 * in which the rest of world generation draws from the RNG.
	 */
	public void generateFertility(double frequency) {
		for (int z = 0; z < lvls; z++) {
			for (int x = 0; x < cols; x++) {
				for (int y = 0; y < rows; y++) {
					getTile(x, y, z).setFertility(Utils.noise2(x, y, frequency));
				}
			}
		}
	}

	public void render(Graphics g, View view, LayerRenderer layerRenderer) {
		Graphics2D g2 = (Graphics2D) g;

		for (int z = 0; z < lvls; z++) {
			levels[z].render(g, view, layerRenderer);
			g2.setStroke(new BasicStroke(0));
			g2.setColor(new Color(0, 0, 0, 150));
			if (z < view.getCamZ()) {
				g2.fillRect(0, 0, (int) g2.getClipBounds().getWidth(), (int) g2.getClipBounds().getHeight());
			}
		}

	}

	/**
	 * One level's art and nothing else — no floors beneath it, and none of the
	 * black scrims {@link #render} lays between them.
	 *
	 * <p>{@link #render} composites the whole stack because that is what the
	 * desktop view is: every floor drawn bottom-up, each one below the camera
	 * dimmed by a 59% scrim so depth reads. The SERVED chunks are not that.
	 * A chunk is one level, and its alpha channel carries a single meaning —
	 * "you can see down here" — with the client compositing the floor below at
	 * its own parallax. Baking the composite into the chunk gives the client a
	 * second, unparallaxed copy of the lower floors to draw its own copy on top
	 * of.
	 *
	 * <p>That went unnoticed for as long as every level's own art was opaque:
	 * the stack underneath was painted over and only showed through pits, where
	 * the pit's 70% veil hid it. Open air is what made it visible. On a level
	 * that is mostly VOID almost nothing is painted over, so three stacked
	 * scrims came through as the whole world at 93% black — {@code 1-(1-150/255)³}
	 * — and a sky read as a nearly solid sheet.
	 */
	public void renderLevel(Graphics g, View view, LayerRenderer layerRenderer, int z) {
		if (z >= 0 && z < lvls) {
			levels[z].render(g, view, layerRenderer);
		}
	}

	public void alignTiles() {
		for (int z = 0; z < lvls; z++) {
			levels[z].alignTiles();
		}
	}

	/**
	 * Entity Spawner NOTE: make sure to instantiate the Entity Class in
	 * parameter
	 *
	 * @param e
	 *            new Enity to be spawned
	 * @return if entity was spawned successfully
	 */

	// ---- the birth registry ------------------------------------------------
	//
	// Who came from whom. Ancestry is a fact that exists for exactly one tick —
	// the tick a child is spawned, while both parents are known — and then it
	// is gone unless somebody writes it down; no walk of the living can ever
	// recover it, which is why the lineage Sankey can show flows between
	// species but not a single creature's family line. Recorded here, by the
	// breeding code, at the moment it is true.
	//
	// The registry is bounded: the oldest record is dropped past the cap, so a
	// long-lived world's memory of its earliest families fades rather than
	// growing without limit. A chain walked past the horizon ends with "records
	// fade here", which is the truth.

	/** One birth: who, from whom (parentB -1 for an asexual birth; both -1 for
	 *  a FOUNDER the steward landed, which is the record that lets a reseed be
	 *  told from a line that bred), when, and what the child was at birth. The
	 *  species is stored because it is the one fact that can change afterwards:
	 *  markers drift, and the label a creature DIED under is not always the one
	 *  it was born under. */
	public record Birth(int child, int parentA, int parentB, long tick, int generation,
			String species) { }

	/** How many births the world remembers. At the demo world's birth rate this
	 *  is weeks of ancestry; the cap exists so it is not "forever". */
	@Unit("births")
	public static final int BIRTHS_KEPT = 100_000;

	private final java.util.LinkedHashMap<Integer, Birth> births =
			new java.util.LinkedHashMap<Integer, Birth>(1024, 0.75f, false) {
				@Override
				protected boolean removeEldestEntry(java.util.Map.Entry<Integer, Birth> e) {
					return size() > BIRTHS_KEPT;
				}
			};

	/** Writes one birth down. Called by the breeding code AFTER the child is
	 *  spawned (ids are assigned at spawn). Pure bookkeeping: no RNG, no
	 *  effect on the sim — the world just gains a memory. */
	public void recordBirth(int child, int parentA, int parentB, int generation, String species) {
		synchronized (births) {
			births.put(child, new Birth(child, parentA, parentB, getTick(), generation, species));
		}
	}

	/** Every remembered birth, oldest first: what a save carries. */
	public java.util.List<Birth> births() {
		synchronized (births) {
			return new java.util.ArrayList<Birth>(births.values());
		}
	}

	/** Replaces the registry with a saved one, in its order (oldest first). */
	public void restoreBirths(java.util.List<Birth> saved) {
		synchronized (births) {
			births.clear();
			for (Birth b : saved) {
				births.put(b.child(), b);
			}
		}
	}

	/** The birth record of {@code id}, or null: world-seeded at the start, or
	 *  the record has aged out of the registry. A steward reseed HAS a record,
	 *  parentless (see {@link Birth}). */
	public Birth birthOf(int id) {
		synchronized (births) {
			return births.get(id);
		}
	}

	/** Every remembered child of {@code id}, oldest first. A scan, on purpose:
	 *  it runs when a viewer opens one creature's lineage, not per tick, and a
	 *  second index would be a second thing that can disagree. */
	public java.util.List<Birth> childrenOf(int id) {
		java.util.ArrayList<Birth> out = new java.util.ArrayList<Birth>();
		synchronized (births) {
			for (Birth b : births.values()) {
				if (b.parentA() == id || b.parentB() == id) {
					out.add(b);
				}
			}
		}
		return out;
	}

	/**
	 * Spawns {@code e} under the id it had in a saved world, so the birth
	 * registry and the viewer's lineage keep naming it. False, and nothing
	 * spawned, when the id is taken here or the spot is off the map.
	 */
	public boolean spawnEntityAs(Entity e, int id) {
		if (e == null || id == Entity.NO_ID || entities.get(id) != null) {
			return false;
		}
		for (Entity q : spawnQueue) {
			if (q.getID() == id) {
				return false;
			}
		}
		if (!isValid(e.getCol(), e.getRow(), e.getLvl())) {
			return false;
		}
		e.presetID(id);
		e.buildID(this, id); // keeps the preset id; binds the world
		checkIds = true;
		spawnQueue.add(e);
		return true;
	}

	/**
	 * The next free id: the spawn count, which only goes up, so ids are never
	 * reused while anything could still name them. After Integer.MAX_VALUE
	 * spawns it starts again at 0, never negative (so never {@link
	 * Entity#NO_ID}), and skips any id still in use. By then the birth
	 * registry, which keeps the last {@link #BIRTHS_KEPT} births, has long
	 * forgotten whoever first held it.
	 */
	private int nextId() {
		while (true) {
			int id = spawnCounter;
			spawnCounter = spawnCounter == Integer.MAX_VALUE ? 0 : spawnCounter + 1;
			if (spawnCounter == 0) {
				checkIds = true;
			}
			if (!checkIds || idFree(id)) {
				return id;
			}
		}
	}

	/** Set once ids can clash with the count: after the count has wrapped, or
	 *  once a body has been spawned under an id it brought with it (a save
	 *  restored, whose ids may be from an older rule). From then on a new id
	 *  is checked against the living before it is handed out. */
	private boolean checkIds = false;

	private boolean idFree(int id) {
		if (entities.get(id) != null) {
			return false;
		}
		for (Entity q : spawnQueue) {
			if (q.getID() == id) {
				return false;
			}
		}
		return true;
	}

	public boolean spawnEntity(Entity e) {
		if (e == null) {
			return false;
		}
		if (!isValid(e.getCol(), e.getRow(), e.getLvl())) {
			return false;
		}

		e.buildID(this, nextId());

		spawnQueue.add(e);

		return true;
	}

	public boolean hasFog() {
		return fogofwar;
	}

	/** Read-only view over all entities currently in the world. */
	/** The entity with this id, or null if none: the way from a tile's
	 *  occupant list back to the body standing there. */
	public Entity entityById(int id) {
		return entities.get(id);
	}

	public Iterable<Entity> getEntities() {
		return entities.values();
	}

	/**
	 * What has been spawned this tick and not yet stepped into the world: a
	 * body is queued by {@link #spawnEntity} and joins {@link #getEntities}
	 * on the next tick. A founding that places each group by its food has to
	 * see the herd it landed a moment ago, before anything has ticked.
	 */
	public Iterable<Entity> getArrivals() {
		return spawnQueue;
	}

	/** Registers a door. Doors are ordinary non-living entities (like crates):
	 *  they ride the entity stream -- think, snapshot, wire -- so a web viewer
	 *  sees them slide instead of meeting an invisible barrier. Perception
	 *  ignores them (every scan filters to NPCs). False if out of bounds. */
	public boolean addDoor(net.hedinger.prototype.entities.Door d) {
		return spawnEntity(d);
	}

	// ---- Pheromone: clouds are entities, not a per-tile scalar field --------

	/**
	 * Lays pheromone at a world point. If a {@link PheromoneCloud} on this level
	 * is already within {@link PheromoneCloud#MERGE_RADIUS}, it is reinforced (so
	 * repeated deposits build one growing peak); otherwise a fresh cloud spawns.
	 * This scent carries no identity: no body laid it.
	 */
	public void depositPheromone(double x, double y, int z, double amount) {
		depositPheromone(x, y, z, amount, -1, null);
	}

	/**
	 * Lays pheromone laid by a body of {@code clade} (its ordinal) wearing
	 * {@code markers}. It reinforces the nearest cloud within {@link
	 * PheromoneCloud#MERGE_RADIUS} only if that cloud is the same clade's
	 * ({@link PheromoneCloud#pools}), blending its markers in; otherwise it lays
	 * its own cloud, so two clades' scents never mix.
	 */
	public void depositPheromone(double x, double y, int z, double amount, int clade, double[] markers) {
		PheromoneCloud nearest = null;
		double best = PheromoneCloud.MERGE_RADIUS * PheromoneCloud.MERGE_RADIUS;
		// The census's nearby clouds, in entity order: the same nearest with the
		// same tie-break as walking every entity, without the walk.
		for (PheromoneCloud c : census().cloudsNear(z, x, y, PheromoneCloud.MERGE_RADIUS)) {
			if (!c.isRemoved() && c.pools(clade)) {
				double dx = c.getX() - x, dy = c.getY() - y, d = dx * dx + dy * dy;
				if (d < best) {
					best = d;
					nearest = c;
				}
			}
		}
		if (nearest != null) {
			nearest.reinforce(amount, markers);
		} else {
			spawnEntity(new PheromoneCloud(x, y, z, amount, clade, markers));
		}
	}

	/**
	 * Pheromone sensed at a world point with each cloud weighed by {@code weight}
	 * (0..1): the field's rule -- every cloud reaching the tile's centre, summed
	 * -- asked of the clouds one at a time, so a sniff can ask whose scent it
	 * is. With a weight of 1 it reads what {@link #pheromoneAt} reads, from the
	 * clouds as they stand now rather than as of the last census.
	 */
	public double pheromoneAt(double x, double y, int z,
			java.util.function.ToDoubleFunction<PheromoneCloud> weight) {
		double cx = Math.floor(x) + 0.5, cy = Math.floor(y) + 0.5, sum = 0;
		for (PheromoneCloud c : census().cloudsNear(z, cx, cy, PheromoneCloud.MAX_RADIUS)) {
			if (c.isRemoved()) {
				continue;
			}
			double v = c.concentrationAt(cx, cy);
			if (v > 0) {
				sum += v * weight.applyAsDouble(c);
			}
		}
		return sum;
	}

	/** Pheromone concentration sensed at a world point: the field's reading at
	 *  that tile (Census.rasterise) -- the sum of every cloud reaching the
	 *  tile's centre, as of the last census. A deposit made this tick shows
	 *  from the next tick's field. */
	public double pheromoneAt(double x, double y, int z) {
		return census().pheromoneAt(z, x, y);
	}

	/**
	 * Heading from a point toward the strongest pheromone cloud whose centre is
	 * within {@code radius} tiles, for homing to a nest. Returns {@code NaN} when
	 * nothing is in range or the point is already essentially at that cloud's
	 * centre ("you are at the nest").
	 */
	public double pheromoneDirection(double x, double y, int z, double radius) {
		PheromoneCloud best = null;
		double bestStr = 0, rr = radius * radius;
		for (PheromoneCloud c : census().cloudsNear(z, x, y, radius)) {
			if (!c.isRemoved()) {
				double dx = c.getX() - x, dy = c.getY() - y;
				if (dx * dx + dy * dy <= rr && c.getStrength() > bestStr) {
					bestStr = c.getStrength();
					best = c;
				}
			}
		}
		if (best == null) {
			return Double.NaN;
		}
		double dx = best.getX() - x, dy = best.getY() - y;
		if (dx * dx + dy * dy < 0.36) {
			return Double.NaN; // already at the nest (~0.6 tile)
		}
		return Math.atan2(dy, dx);
	}

	/**
	 * Count of living actors (NPCs that are not dead), used by the HUD overlay.
	 * Excludes transient effects (bullets, explosions, sounds, grenades),
	 * structural entities (doors) and corpses in their death-span.
	 */
	public int getAliveCount() {
		int n = 0;
		for (Entity e : entities.values()) {
			if (e != null && e instanceof NPC && !e.isDead()) {
				n++;
			}
		}
		return n;
	}

	/**
	 * Looks for any visible Entity (follows LOS protocols)
	 *
	 * @param x
	 *            vectorized position of Searcher
	 * @param y
	 *            vectorized position of Searcher
	 * @param z
	 *            vectorized position of Searcher
	 * @param dir
	 *            direction of Searcher (radians)
	 * @param range
	 *            maxium search range for of Searcher (-1 = infinite)
	 * @param fov
	 *            field of view of Searcher (PI = 360 degree search, -1 = See
	 *            through walls)
	 * @param types
	 *            Entity types Searcher will look for ONLY
	 * @param ID
	 *            unique id of the Searcher
	 * @return TreeMap of all found Entities (empty if none are found)
	 */
	public TreeMap<Double, Entity> searchEntity(double x, double y, double z, double dir, double range, double fov,
			String[] types, boolean include, int ID) {
		if (!isValid(x, y, z)) {
			return new TreeMap<Double, Entity>();
		}

		if (types == null) {
			return new TreeMap<Double, Entity>();
		}

		// Restrict the candidate set to entities bucketed in nearby tiles
		// instead of scanning every entity in the world. hasLOS() still applies
		// the exact Euclidean range filter, so widening the tile box by one
		// guarantees we never miss an in-range entity (identical results, O(k)
		// instead of O(n)). A negative range means "unbounded" -> full scan.
		if (range < 0) {
			return levels[(int) z].searchEntity(x, y, dir, range, fov, types, include, ID);
		}

		// Gather candidates straight from the tile box around the searcher --
		// each entity lives in exactly one tile, so there is nothing to dedup.
		// hasLOS() (inside considerEntity) applies the exact range filter.
		// floor(range)+1 rings are a provable superset of everything within
		// Euclidean range (|ex-x| <= range implies a tile-index delta of at
		// most floor(range)+1), so fractional ranges -- bullets search with
		// range = velocity <= 0.4 -- scan 3x3 instead of 5x5.
		TreeMap<Double, Entity> result = new TreeMap<Double, Entity>();
		int r = (int) Math.floor(range) + 1;
		for (int dx = -r; dx <= r; dx++) {
			for (int dy = -r; dy <= r; dy++) {
				Tile t = getTile(x + dx, y + dy, z);
				if (t == null) {
					continue;
				}
				int n = t.getEntityCount();
				for (int i = 0; i < n; i++) {
					considerEntity(t.getEntityId(i), x, y, z, dir, range, fov, types, include, ID, result);
				}
			}
		}
		return result;
	}

	/**
	 * Files a found entity under its distance, keeping ties instead of losing
	 * them.
	 *
	 * <p>Every radial query here returns a {@code TreeMap} keyed by distance,
	 * which callers rely on: the nearest thing is {@code firstEntry}, and
	 * iteration is near-to-far. What the key silently also does is deduplicate.
	 * Two bodies at <i>exactly</i> the same distance produce the same Double, and
	 * the second {@code put} evicts the first — so the query drops an entity that
	 * was in range, and nothing reports it.
	 *
	 * <p>Exact ties are not the rare curiosity floating point makes them sound.
	 * The world is built on a grid and bodies sit at tile midpoints, so anything
	 * symmetric about the query point ties to the last bit: two creatures either
	 * side of a scream, a pair flanking a predator at equal range. It showed up
	 * as a listener that heard nothing while its mirror image across the sound
	 * heard it clearly, both of them three tiles from a kill with twelve tiles of
	 * earshot.
	 *
	 * <p>Ties break by probing to the next representable double, so both entities
	 * survive and the loser sorts immediately behind the winner. Which one wins is
	 * the order the tile-box gather reached them, which is fixed — so this stays
	 * deterministic, as replay requires.
	 */
	private static <T> void putByDistance(TreeMap<Double, T> result, double d, T e) {
		while (result.containsKey(d)) {
			d = Math.nextUp(d);
		}
		result.put(d, e);
	}

	/**
	 * Everything within a Euclidean radius, <b>ignoring line of sight</b> and
	 * facing — the query a sound needs.
	 *
	 * <p>{@link #searchEntity} is a <i>sight</i> query: it runs every candidate
	 * through {@link #hasLOS}, so a wall between the searcher and the target hides
	 * it. That is right for eyes and wrong for ears. Hearing that stopped at walls
	 * would be nothing but short-range omnidirectional sight, and the one thing
	 * that makes the channel worth its slot — that a scream reaches you from
	 * somewhere you cannot see — would silently not happen.
	 *
	 * <p>Same tile-box gather as the sighted search, so it stays O(k) in local
	 * density rather than scanning the world.
	 */
	public TreeMap<Double, Entity> entitiesWithin(double x, double y, double z, double range, int ID) {
		TreeMap<Double, Entity> result = new TreeMap<Double, Entity>();
		if (!isValid(x, y, z) || range < 0) {
			return result;
		}
		int r = (int) Math.floor(range) + 1;
		for (int dx = -r; dx <= r; dx++) {
			for (int dy = -r; dy <= r; dy++) {
				Tile t = getTile(x + dx, y + dy, z);
				if (t == null) {
					continue;
				}
				int n = t.getEntityCount();
				for (int i = 0; i < n; i++) {
					Entity e = entities.get(t.getEntityId(i));
					if (e == null || e.getLvl() != (int) z || e.isDead() || e.getID() == ID) {
						continue;
					}
					double d = distance(x, y, z, e.getX(), e.getY(), e.getZ());
					if (d <= range) {
						putByDistance(result, d, e);
					}
				}
			}
		}
		return result;
	}

	// Shared per-candidate test for searchEntity's two gather paths, so both
	// produce identical results.
	private void considerEntity(int i, double x, double y, double z, double dir, double range, double fov,
			String[] types, boolean include, int ID, TreeMap<Double, Entity> result) {
		Entity e = entities.get(i);
		if (e != null && e.getLvl() == (int) z && !e.isDead() && ID != e.getID()) {
			if (filterType(e.getEntityTypeName(), types, include)) {
				if (hasLOS(x, y, z, dir, e.getX(), e.getY(), e.getZ(), range, fov)) {
					putByDistance(result, distance(x, y, z, e.getX(), e.getY(), e.getZ()), e);
				}
			}
		}
	}

	// Tiles of the 3x3 neighbourhood, nearest-first (centre, then the ring).
	private static final int[][] NEIGHBOUR_ORDER = { { 0, 0 }, { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 }, { 1, 1 },
			{ 1, -1 }, { -1, 1 }, { -1, -1 } };

	/**
	 * Nearest-K neighbour search that bounds cost to O(k) regardless of local
	 * density. It walks the surrounding tiles nearest-first and stops once it has
	 * k results and has examined a fixed candidate budget -- so a dense pile-up
	 * costs the same as a light crowd. Because the centre tile (closest entities)
	 * is visited first, the budget is spent on the nearest candidates, making
	 * this a close approximation of the true nearest-k. At low density (fewer
	 * than the budget of candidates) it returns exactly what a full radial scan
	 * would.
	 */
	public TreeMap<Double, NPC> searchNearestNPC(double x, double y, double z, double dir, double range, double fov,
			int ID, int k) {
		TreeMap<Double, NPC> result = new TreeMap<Double, NPC>();
		if (!isValid(x, y, z) || k <= 0) {
			return result;
		}
		// Collect the nearest k in primitive insertion-sorted arrays; the boxed
		// TreeMap is built once at the end (<= k inserts) instead of paying an
		// insert-plus-evict of boxed keys per candidate.
		double[] dist = new double[k];
		NPC[] found = new NPC[k];
		int count = 0;
		int budget = k * 8; // density-independent cap on candidates examined
		int examined = 0;
		for (int[] d : NEIGHBOUR_ORDER) {
			Tile t = getTile(x + d[0], y + d[1], z);
			if (t == null) {
				continue;
			}
			int occ = t.getEntityCount();
			for (int oi = 0; oi < occ; oi++) {
				if (examined >= budget && count >= k) {
					return buildResult(result, dist, found, count);
				}
				examined++;
				Entity e = entities.get(t.getEntityId(oi));
				if (e == null || e.getLvl() != (int) z || !(e instanceof NPC) || e.isDead() || ID == e.getID()) {
					continue;
				}
				if (!hasLOS(x, y, z, dir, e.getX(), e.getY(), e.getZ(), range, fov)) {
					continue;
				}
				double dd = distance(x, y, z, e.getX(), e.getY(), e.getZ());
				if (count == k && dd >= dist[k - 1]) {
					continue; // farther than the current k nearest
				}
				int pos = count < k ? count : k - 1; // slot to place/overwrite
				while (pos > 0 && dist[pos - 1] > dd) {
					dist[pos] = dist[pos - 1];
					found[pos] = found[pos - 1];
					pos--;
				}
				dist[pos] = dd;
				found[pos] = (NPC) e;
				if (count < k) {
					count++;
				}
			}
		}
		return buildResult(result, dist, found, count);
	}

	private static TreeMap<Double, NPC> buildResult(TreeMap<Double, NPC> result, double[] dist, NPC[] found,
			int count) {
		for (int i = 0; i < count; i++) {
			putByDistance(result, dist[i], found[i]);
		}
		return result;
	}

	/**
	 * Checks to see if there is a clean line of sight between Searcher and
	 * Target
	 *
	 * @param x
	 *            vectorized position of Searcher
	 * @param y
	 *            vectorized position of Searcher
	 * @param z
	 *            vectorized position of Searcher
	 * @param dir
	 *            direction fo Searcher
	 * @param x2
	 *            vectorized position of Target
	 * @param y2
	 *            vectorized position of Target
	 * @param z2
	 *            vectorized position of Target
	 * @param range
	 *            maxium search range for of Searcher (-1 = infinite)
	 * @param fov
	 *            field of view of Searcher (PI = 360 degree search)
	 * @return if there is a line of sight (LOS)
	 */
	/**
	 * Line of sight from one point to another, within {@code range} and inside a
	 * cone of {@code fov} either side of {@code dir}.
	 *
	 * <p>A floor is opaque. This used to trace within the SOURCE level's plane
	 * and ignore {@code tz} altogether, so anything one storey away was answered
	 * as though it were standing in the same room — a body under your feet read
	 * as in plain view. That is what let the steward's drone shoot an animal
	 * through the deck plate: the strike asks for sight, sight said yes, and the
	 * floor between them was never consulted by anything.
	 *
	 * <p>The exceptions are the openings, and this world has two: a ramp joining
	 * the two floors, and a hole or drop-shaft cut through the upper one. A
	 * slope between storeys is a gap in the ceiling you can see up and down; a
	 * pit is a gap that is nothing but gap. Either has to be within the same
	 * radius the sighting itself is bounded by — far from a stairwell that is a
	 * floor, beside one it is a stairwell.
	 *
	 * <p>Holes were left out when floors were first made opaque, and the
	 * omission put the simulation at odds with its own renderer: the chunk bake
	 * punches real transparency through a pit and the client draws the floor
	 * below through it, so the world was showing what it would not admit to
	 * seeing. Read off the UPPER level, since that is the deck the hole is cut
	 * in; from underneath you are looking up through the same gap.
	 *
	 * <p>{@code NPC.canTouch} draws the same distinction and draws it tighter:
	 * reaching through a hole means standing at it, where seeing through one only
	 * means being near it. Same openings, different distances, and the difference
	 * is the point rather than drift.
	 *
	 * <p>Adjacent floors only. Ramps join a level to the one above or below, so
	 * two storeys of separation is two floors and no amount of ramp helps.
	 *
	 * <p>Movement was the thing to check before landing this, because {@code
	 * isValidMoveDestination} asks for sight of the tile a body is stepping onto
	 * and a staircase is a destination on another level — opaque floors looked
	 * like they would stop every creature in the world from climbing anything.
	 * They do not: a body's level turns over as it crosses the ramp's edge, so
	 * the destination it asks about is still on its own floor when it asks.
	 * Checked rather than assumed, by disabling the exception and watching
	 * {@code RampsRunWhicheverWayTheyAreLaid} keep passing. The exception is
	 * here because a stairwell is a hole, not to prop up movement.
	 */
	public boolean hasLOS(double x, double y, double z, double dir, double tx, double ty, double tz, double range,
			double fov) {
		if (!isValid(x, y, z)) {
			return false;
		}
		if (!isValid(tx, ty, tz)) {
			return false;
		}
		if ((int) z != (int) tz && !openBetweenFloors(x, y, (int) z, (int) tz, range)) {
			return false;
		}

		return levels[(int) z].hasLOS(x, y, dir, tx, ty, range, fov);
	}

	/**
	 * Whether a ramp joining these two floors stands within {@code range} of
	 * (x, y) — the one way sight passes between storeys.
	 *
	 * <p>Answered off a per-level list of ramp tiles rather than by sweeping the
	 * radius, because the radius can be ninety-nine and the ramps are a handful.
	 * A negative range means unbounded, as everywhere else here.
	 */
	private boolean openBetweenFloors(double x, double y, int z, int tz, double range) {
		if (Math.abs(z - tz) != 1) {
			return false; // an opening reaches one floor, not two
		}
		// A ramp on this floor whose far end is the other one...
		if (near(openings(tz > z ? RAMP_UP : RAMP_DOWN, z), x, y, range)) {
			return true;
		}
		// ...or a hole in the upper floor, which is the one place a floor is not
		// there. Read off the UPPER level, because that is the deck the hole is
		// cut in: from below you are looking up through the same gap.
		return near(openings(DROP, Math.max(z, tz)), x, y, range);
	}

	/** Whether any of these packed tiles is within {@code range} of (x, y). A
	 *  negative range means unbounded, as everywhere else here. */
	private boolean near(int[] packed, double x, double y, double range) {
		if (packed.length == 0) {
			return false;
		}
		if (range < 0) {
			return true;
		}
		double rr = range * range;
		for (int p : packed) {
			double dx = (p >>> 16) + 0.5 - x;
			double dy = (p & 0xffff) + 0.5 - y;
			if (dx * dx + dy * dy <= rr) {
				return true;
			}
		}
		return false;
	}

	/** The kinds of opening a floor can hold: a ramp climbing to the level
	 *  above, one descending to the level below, and a hole or drop-shaft cut
	 *  through the deck itself. */
	private static final int RAMP_UP = 0, RAMP_DOWN = 1, DROP = 2;

	/**
	 * Every opening of one {@code kind} on level {@code l}, packed
	 * {@code col<<16|row}.
	 *
	 * <p>Built lazily and dropped whenever a tile is written, which is the same
	 * bargain the water fields make further down this file — terrain barely
	 * moves once a world is generated, and the cost of being wrong about that
	 * would be a stale answer about a staircase.
	 */
	private int[] openings(int kind, int l) {
		if (openings == null) {
			openings = new int[3][][];
			for (int k = 0; k < openings.length; k++) {
				openings[k] = new int[levels.length][];
			}
		}
		if (openings[kind][l] == null) {
			java.util.List<Integer> found = new java.util.ArrayList<Integer>();
			for (int c = 0; c < cols; c++) {
				for (int r = 0; r < rows; r++) {
					Tile t = getTile(c, r, l);
					if (t == null) {
						continue;
					}
					boolean want = kind == DROP ? t.isDrop()
							: t.getType() == (kind == RAMP_UP ? Tile.TileType.TYPE_RAMPUP
									: Tile.TileType.TYPE_RAMPDOWN);
					if (want) {
						found.add((c << 16) | r);
					}
				}
			}
			int[] out = new int[found.size()];
			for (int i = 0; i < out.length; i++) {
				out[i] = found.get(i);
			}
			openings[kind][l] = out;
		}
		return openings[kind][l];
	}

	/** Openings per kind per level, for {@link #openBetweenFloors}. Null until
	 *  asked for, and thrown away whenever a tile is written. */
	private int[][][] openings;

	public boolean isOpen(double x, double y, double z) {
		if (!isValid(x, y, z)) {
			return false;
		}
		return !getTile(x, y, z).isSolid();
	}

	/**
	 * The level a step from {@code (x, y, z)} to {@code (nx, ny)} lands on — the
	 * one rule for ramps, which movement and every probe of "can I step there"
	 * share.
	 *
	 * <p>A ramp is floor that spans two levels: its foot joins the level it sits
	 * on, its top the level above. Walk off the top and you come out one level up;
	 * walk off the foot of a down ramp and you come out one level down. A ramp may
	 * run along any cardinal: the tile carries which way its high side faces
	 * ({@link Tile#getRampUphill}), and the step climbs when it carries the body up
	 * that slope and descends when it carries it down. The change lands at the
	 * tile edge, so a step that stays on the ramp's tile stays on its level.
	 *
	 * <p>Every probe needs this and not the plain level. On its own floor, the tile
	 * past a ramp's edge is the rock the ramp climbs out of or the hole it pours
	 * into — that is how worldgen lays every one of them — so a probe that asks
	 * the same floor sees a wall where the body would in fact walk on. Roam, the
	 * explore walker and the body's blocked-ahead senses all asked that way once,
	 * and so nothing steered by them ever took a ramp.
	 */
	public int stepLevel(double x, double y, double z, double nx, double ny) {
		int lvl = (int) z;
		Tile here = getTile(x, y, z);
		if (here == null) {
			return lvl;
		}
		int sx = (int) nx - (int) x, sy = (int) ny - (int) y;
		if (sx == 0 && sy == 0) {
			return lvl; // still on this tile: the level only turns over at its edge
		}
		// How far the step carries along the slope: positive is uphill.
		int up = here.getRampUphill();
		int along = sx * Tile.dirDx(up) + sy * Tile.dirDy(up);
		if (here.getType() == Tile.TileType.TYPE_RAMPUP && along > 0) {
			return lvl + 1;
		}
		if (here.getType() == Tile.TileType.TYPE_RAMPDOWN && along < 0) {
			return lvl - 1;
		}
		return lvl;
	}

	/** Whether a step from {@code (x, y, z)} to {@code (nx, ny)} is open ground
	 *  to move into, on whichever level {@link #stepLevel} says it lands. */
	public boolean isStepConnected(double x, double y, double z, double nx, double ny) {
		return isConnectedSpace(x, y, z, nx, ny, stepLevel(x, y, z, nx, ny));
	}

	public boolean isConnectedSpace(double x, double y, double z, double x2, double y2, double z2) {
		Tile t = getTile(x, y, z);
		if (t == null) {
			return false;
		}
		return t.isConnected(this, x2, y2, z2, false, false);
	}

	public boolean isValid(int c, int r, int l) {
		if (c < 0 || c >= cols) {
			return false;
		}
		if (r < 0 || r >= rows) {
			return false;
		}
		if (l < 0 || l >= lvls) {
			return false;
		}
		if (levels[l] == null) {
			return false;
		}
		return true;
	}

	public boolean isValid(double x, double y, double z) {
		if (x < 0 || x >= cols) {
			return false;
		}
		if (y < 0 || y >= rows) {
			return false;
		}
		if (z < 0 || z >= lvls) {
			return false;
		}
		if (levels[(int) (z)] == null) {
			return false;
		}
		return true;
	}

	public boolean setTile(int h, Tile.TileType t) {
		return setTile(hashCol(h), hashRow(h), hashLvl(h), t);
	}

	public boolean setTile(int c, int r, int l, Tile.TileType t) {
		if (!this.isValid(c, r, l)) {
			return false;
		}
		openings = null; // a written tile may have been, or become, a way through
		sightEpoch++;
		terrainEpoch++;
		return levels[l].setTile(c, r, l, t);
	}

	public void setTile(int c, int r, int l) {
		sightEpoch++;
		terrainEpoch++;
		levels[l].setTile(c, r, l);
	}

	/** Which terrain the climate was read off. Advances on every tile written,
	 *  so the fields are rebuilt on their next read and never on a tick. */
	private int terrainEpoch = 0;
	private Climate climate;
	private int climateEpoch = -1;

	/**
	 * The light, temperature and humidity over every tile -- a function of the
	 * terrain, built the first time anyone asks and again only after a tile has
	 * been written since. Nothing that ticks reads it yet, so a world that is
	 * never looked at never pays for it.
	 */
	public Climate climate() {
		if (climate == null || climateEpoch != terrainEpoch) {
			climate = new Climate(this);
			climateEpoch = terrainEpoch;
		}
		return climate;
	}

	// ---- moving water --------------------------------------------------------
	/**
	 * Which way, and how fast, the water on a tile is moving: one byte a tile
	 * a level, written by whoever lays the water (the river carver today) and
	 * read only by the art. Zero is still water -- a lake, a pond, a pool.
	 *
	 * <p>STORED, for the reason a ramp's uphill side and a belt's run are
	 * stored (see {@link Tile#getBeltRun}): a channel has an upstream end and
	 * a downstream end, and no arrangement of the water around a tile can say
	 * which is which. Held here rather than on the Tile because a tile is
	 * replaced whenever it is written, and the passes after the rivers (the
	 * shore fringe, a later river crossing) would wipe it.
	 *
	 * <p>Packed {@code speed | dir << 2 | step << 5 | marks}: speed one of the
	 * {@code FLOW_*} tiers, dir the eight compass points clockwise from east
	 * ({@link #FLOW_DX}, {@link #FLOW_DY}), step set where the bed drops
	 * sharply enough to break the surface across the channel (a cascade).
	 * The marks say where water changes level: {@link #FLOW_FALL} on the lip
	 * a river pours over, {@link #FLOW_PLUNGE} on the pool it lands in a
	 * storey down (still water, so a plunge tile may have speed 0). On a
	 * plunge pool the step bit marks the core, where the column lands; the
	 * core's dir is the way the fall was travelling, and since a pool never
	 * moves its speed field is free to say {@link #FLOW_FACE}: rock stands
	 * under the lip, so the fall comes down that rock's face. Both marks
	 * together are a third, {@link #FLOW_SPRING}: the tile a river rises on,
	 * which a fall's lip and a pool never are -- water leaves a lip and
	 * arrives in a pool, and a spring is where it comes from.
	 */
	private byte[][] flow;
	public static final int FLOW_STILL = 0, FLOW_SLOW = 1, FLOW_STREAM = 2, FLOW_RAPIDS = 3;
	/** Flow marks (see {@link #flow}): the lip of a fall, a plunge pool, and
	 *  both together a river's spring. */
	public static final int FLOW_FALL = 1 << 6, FLOW_PLUNGE = 1 << 7, FLOW_SPRING = FLOW_FALL | FLOW_PLUNGE;
	/** A plunge core's speed field where its fall comes down a rock face. */
	public static final int FLOW_FACE = 1;
	/** Unit steps of the eight flow directions, clockwise from east (y down). */
	public static final int[] FLOW_DX = { 1, 1, 0, -1, -1, -1, 0, 1 };
	public static final int[] FLOW_DY = { 0, 1, 1, 1, 0, -1, -1, -1 };

	/** The direction index of a unit step, or -1 for (0, 0). */
	public static int flowDir(int dx, int dy) {
		for (int i = 0; i < 8; i++) {
			if (FLOW_DX[i] == Integer.signum(dx) && FLOW_DY[i] == Integer.signum(dy)) {
				return i;
			}
		}
		return -1;
	}

	/** Sets the water on a tile moving {@code dir} at {@code speed}; a speed of
	 *  {@link #FLOW_STILL} makes it still. */
	public void setFlow(int c, int r, int l, int dir, int speed, boolean step) {
		setFlow(c, r, l, dir, speed, step, 0);
	}

	/** As {@link #setFlow(int, int, int, int, int, boolean)}, with flow marks
	 *  ({@link #FLOW_FALL}, {@link #FLOW_PLUNGE}, {@link #FLOW_SPRING}); a marked
	 *  tile keeps its byte even when still. */
	public void setFlow(int c, int r, int l, int dir, int speed, boolean step, int marks) {
		if (!isValid(c, r, l)) {
			return;
		}
		if (flow == null) {
			flow = new byte[levels.length][];
		}
		if (flow[l] == null) {
			flow[l] = new byte[cols * rows];
		}
		flow[l][r * cols + c] = (byte) (speed == FLOW_STILL && marks == 0 ? 0
				: (speed & 3) | (dir & 7) << 2 | (step ? 1 << 5 : 0) | (marks & (FLOW_FALL | FLOW_PLUNGE)));
	}

	/** The packed flow of a tile (0 still; see {@link #flow}). Moving water
	 *  needs water: a tile written over since the river was laid -- a ramp cut
	 *  into the bank, a slab -- has no flow, whatever its byte still says. */
	public int getFlow(int c, int r, int l) {
		if (flow == null || !isValid(c, r, l) || flow[l] == null) {
			return 0;
		}
		Tile.TileType t = levels[l].getTile(c, r).getType();
		return t == Tile.TileType.TYPE_WATER || t == Tile.TileType.TYPE_SHALLOWS
				? flow[l][r * cols + c] & 0xff : 0;
	}

	public static int flowSpeed(int packed) {
		return packed & 3;
	}

	public static int flowDirOf(int packed) {
		return (packed >> 2) & 7;
	}

	public static boolean flowStep(int packed) {
		return (packed & (1 << 5)) != 0;
	}

	/** The lip of a fall: this water pours over into the open drop ahead. */
	public static boolean flowFalls(int packed) {
		return (packed & FLOW_SPRING) == FLOW_FALL;
	}

	/** A plunge pool: still water a fall lands in from the storey above. */
	public static boolean flowPlunge(int packed) {
		return (packed & FLOW_SPRING) == FLOW_PLUNGE;
	}

	/** A spring: the tile a river rises on, moving off the way the river goes. */
	public static boolean flowSpring(int packed) {
		return (packed & FLOW_SPRING) == FLOW_SPRING;
	}

	/** A plunge pool's core whose fall comes down a rock face (see {@link #flow}). */
	public static boolean flowDownFace(int packed) {
		return flowPlunge(packed) && flowStep(packed) && flowSpeed(packed) == FLOW_FACE;
	}

	/** The large plants standing on each level (see {@link Flora}), in the order placed. */
	private final java.util.List<Flora> flora = new java.util.ArrayList<Flora>();

	public void addFlora(Flora f) {
		flora.add(f);
	}

	/** The large plants on one level, unmodifiable. */
	public java.util.List<Flora> flora(int l) {
		java.util.ArrayList<Flora> out = new java.util.ArrayList<Flora>();
		for (Flora f : flora) {
			if (f.z == l) {
				out.add(f);
			}
		}
		return java.util.Collections.unmodifiableList(out);
	}

	/** A copy of one level's flow bytes, row-major (all zero where nothing moves). */
	public byte[] flowLevel(int l) {
		byte[] out = new byte[cols * rows];
		if (flow != null && l >= 0 && l < levels.length && flow[l] != null) {
			for (int r = 0; r < rows; r++) {
				for (int c = 0; c < cols; c++) {
					out[r * cols + c] = (byte) getFlow(c, r, l);
				}
			}
		}
		return out;
	}

	/**
	 * Which map the sightlines were traced on. Advances on every change to
	 * what a ray can cross -- a tile written, a door swung -- so a sightline
	 * remembered from before the change is traced afresh (see
	 * {@link Grid#sightBetween}). Anything that alters what blocks sight
	 * outside those two paths must call {@link #sightChanged()}.
	 */
	private int sightEpoch = 0;

	public int sightEpoch() {
		return sightEpoch;
	}

	public void sightChanged() {
		sightEpoch++;
	}

	/**
	 * Per-level route-to-water lookup, built lazily by one multi-source BFS out
	 * from every water tile. For each tile it holds the water it should head for
	 * and how many steps away that water is, so a thirsty creature gets an answer
	 * in O(1) — the per-tick tile scans this replaces were quadratic misery, and
	 * terrain never changes during a run, so one build serves the world's life.
	 *
	 * <p>The flood only crosses ground the body could actually cross. That is the
	 * whole point: the old field spread through solid rock, so a creature with a
	 * lake on the far side of a wall was told the lake was near and walked into
	 * the wall — measured, between 15 and 28 per cent of every thirsty tick was
	 * spent pressed against terrain, going nowhere. A tile that genuinely cannot
	 * reach water now says so, and the creature searches instead of shoving.
	 *
	 * <p>Keeping the step count is what lets a body walk AROUND an obstacle rather
	 * than at it: the neighbouring tile with a smaller count is always a step
	 * closer along a real path, so following that gradient is a route.
	 */
	private static final class WaterField {
		final int[][] source; // packed x<<16|y of the water this tile heads for, or -1
		final int[][] steps; // BFS steps to it along passable ground, or -1

		WaterField(int[][] source, int[][] steps) {
			this.source = source;
			this.steps = steps;
		}
	}

	private WaterField[] waterWalk, waterFly;

	private ReachFlood reach;

	/** This world's reach test: whether a walk gets to a tile, and by which
	 *  tiles. See {@link ReachFlood}. */
	public ReachFlood reach() {
		if (reach == null) {
			reach = new ReachFlood(this);
		}
		return reach;
	}

	/** Packed (x&lt;&lt;16|y) of the nearest water/shallows tile a walking body could
	 *  reach from {@code (x,y,z)}, or -1 when none is reachable. */
	public int nearestWaterTile(double x, double y, double z) {
		return nearestWaterTile(x, y, z, false);
	}

	/** As {@link #nearestWaterTile(double, double, double)}, for a body that may
	 *  or may not fly — a flyer crosses water and drops that would stop a walker. */
	public int nearestWaterTile(double x, double y, double z, boolean flying) {
		WaterField f = isValid(x, y, z) ? waterField(z, flying) : null;
		return f == null ? -1 : f.source[(int) x][(int) y];
	}

	/** Steps along passable ground from {@code (x,y,z)} to the water it should head
	 *  for, or -1 when none is reachable. This is path length, not a straight line:
	 *  water just past a wall is correctly reported as the long way round. */
	public int waterStepDistance(double x, double y, double z, boolean flying) {
		WaterField f = isValid(x, y, z) ? waterField(z, flying) : null;
		return f == null ? -1 : f.steps[(int) x][(int) y];
	}

	/**
	 * Heading from {@code (x,y,z)} toward the neighbouring tile that is one step
	 * closer to water, or NaN when no water is reachable (or this tile is already
	 * at it). Following this each tick walks a real route, corners and all.
	 *
	 * <p>Neighbours are tried in a fixed order and only a strictly smaller step
	 * count wins, so ties break identically on every replay.
	 */
	public double waterFlowDirection(double x, double y, double z, boolean flying) {
		WaterField f = isValid(x, y, z) ? waterField(z, flying) : null;
		if (f == null) {
			return Double.NaN;
		}
		int cx = (int) x, cy = (int) y;
		int here = f.steps[cx][cy];
		if (here <= 0) {
			return Double.NaN; // no route, or standing at the water already
		}
		int c = getColums(), r = getRows();
		int bx = -1, by = -1, best = here;
		for (int k = 0; k < 4; k++) {
			int nx = cx + (k == 0 ? 1 : k == 1 ? -1 : 0);
			int ny = cy + (k == 2 ? 1 : k == 3 ? -1 : 0);
			if (nx < 0 || ny < 0 || nx >= c || ny >= r) {
				continue;
			}
			int d = f.steps[nx][ny];
			if (d >= 0 && d < best) {
				best = d;
				bx = nx;
				by = ny;
			}
		}
		if (bx < 0) {
			return Double.NaN;
		}
		return Math.atan2(by + 0.5 - y, bx + 0.5 - x);
	}

	private WaterField waterField(double z, boolean flying) {
		int l = (int) z;
		if (l < 0 || l >= levels.length) {
			return null;
		}
		WaterField[] cache = flying ? waterFly : waterWalk;
		if (cache == null) {
			cache = new WaterField[levels.length];
			if (flying) {
				waterFly = cache;
			} else {
				waterWalk = cache;
			}
		}
		if (cache[l] == null) {
			cache[l] = buildWaterField(l, flying);
		}
		return cache[l];
	}

	private WaterField buildWaterField(int l, boolean flying) {
		int c = getColums(), r = getRows();
		int[][] near = new int[c][r];
		int[][] steps = new int[c][r];
		java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<int[]>();
		for (int x = 0; x < c; x++) {
			for (int y = 0; y < r; y++) {
				Tile tile = getTile(x, y, l);
				boolean wet = tile.isWater() || tile.getType() == Tile.TileType.TYPE_SHALLOWS;
				near[x][y] = wet ? (x << 16 | y) : -1;
				steps[x][y] = wet ? 0 : -1;
				if (wet) {
					q.add(new int[] { x, y });
				}
			}
		}
		while (!q.isEmpty()) {
			int[] p = q.poll();
			int source = near[p[0]][p[1]];
			int d = steps[p[0]][p[1]];
			for (int k = 0; k < 4; k++) {
				int nx = p[0] + (k == 0 ? 1 : k == 1 ? -1 : 0);
				int ny = p[1] + (k == 2 ? 1 : k == 3 ? -1 : 0);
				if (nx < 0 || ny < 0 || nx >= c || ny >= r || near[nx][ny] != -1) {
					continue;
				}
				// Only spread onto ground this kind of body could stand on or cross.
				// A tile the creature cannot enter is not a route to anywhere.
				Tile t = getTile(nx, ny, l);
				if (!(flying ? t.isFlyable() : t.isWalkable())) {
					continue;
				}
				near[nx][ny] = source;
				steps[nx][ny] = d + 1;
				q.add(new int[] { nx, ny });
			}
		}
		return new WaterField(near, steps);
	}

	public Tile getTile(double x, double y, double z) {
		if (!isValid(x, y, z)) {
			// Out of bounds reads as solid rock. Built with the no-draw
			// constructor: this fallback fires inside perception scans and can
			// be reached from server threads, and a query must not touch the
			// seeded stream.
			return new Tile(toCol(x), toRow(y), toLvl(z), Tile.TileType.TYPE_WALL, 0);
		}
		return getTile((int) x, (int) y, (int) z);
	}

	public Tile getTile(int c, int r, int l) {
		if (!isValid(c, r, l)) {
			// See the double-coordinate overload: a query draws nothing.
			return new Tile(c, r, l, Tile.TileType.TYPE_WALL, 0);
		}
		return levels[l].getTile(c, r);
	}

	public static int toCol(double x) {
		if (x < 0) {
			return (int) (x - 1);
		}
		return (int) (x);
	}

	public static int toRow(double y) {
		if (y < 0) {
			return (int) (y - 1);
		}
		return (int) (y);
	}

	public static int toLvl(double z) {
		if (z < 0) {
			return 0;
		}
		return (int) (z);
	}

	public HashSet<Integer> getNeighbors(int hash) {
		return getNeighbors(hash, false);
	}

	/** As above, planning as though every door on the way were open — see
	 *  {@link Tile#calcConnected(World, boolean, boolean)}. */
	public HashSet<Integer> getNeighbors(int hash, boolean throughDoors) {
		return getNeighbors(hash, throughDoors, 0);
	}

	/** As above, for a body of {@code clearance} pixels — 0 asks for the
	 *  clearance-blind graph. */
	public HashSet<Integer> getNeighbors(int hash, boolean throughDoors, int clearance) {
		int c = hashCol(hash);
		int r = hashRow(hash);
		int l = hashLvl(hash);
		Tile t = getTile(c, r, l);
		if (t == null) {
			return new HashSet<Integer>();
		}
		return t.calcConnected(this, false, throughDoors, clearance);
	}

	public Stack<Integer> findPath(double x, double y, double z, double tx, double ty, double tz) {
		return findPath(x, y, z, tx, ty, tz, false);
	}

	/**
	 * A* over the tile graph, from one world point to another. Crosses levels
	 * where a ramp joins them (see {@link Tile#calcConnected(World, boolean,
	 * boolean)}), so a goal on another floor is reachable if a body could walk
	 * there.
	 *
	 * <p>{@code throughDoors} plans as though the doors on the way were open —
	 * the map as it looks to something that opens them by arriving. Everything
	 * else gets the default: a shut door is impassable and the route goes
	 * round it or nowhere.
	 */
	public Stack<Integer> findPath(double x, double y, double z, double tx, double ty, double tz,
			boolean throughDoors) {
		return findPath(x, y, z, tx, ty, tz, throughDoors, 0);
	}

	/** As above, for a body of {@code clearance} pixels: ground too tight for
	 *  it (a crawl duct, a shard bed) is left out of the graph, so the route
	 *  returned is one this body can actually fly. 0 is clearance-blind. */
	public Stack<Integer> findPath(double x, double y, double z, double tx, double ty, double tz,
			boolean throughDoors, int clearance) {
		if (!isValid(x, y, z) || !isValid(tx, ty, tz)) {
			return new Stack<Integer>();
		}
		int start = hashCode(x, y, z);
		int goal = hashCode(tx, ty, tz);
		if (start == -1) {
			return new Stack<Integer>();
		}
		if (goal == -1) {
			return new Stack<Integer>();
		}
		if (start != goal && sealedOff(start, goal, throughDoors, clearance)) {
			return new Stack<Integer>();
		}
		HashSet<Integer> closedset = new HashSet<Integer>();
		HashSet<Integer> openset = new HashSet<Integer>();
		HashMap<Integer, Integer> camefrom = new HashMap<Integer, Integer>();
		HashMap<Integer, Double> fdist = new HashMap<Integer, Double>();
		HashMap<Integer, Double> gdist = new HashMap<Integer, Double>();
		HashMap<Integer, Double> hdist = new HashMap<Integer, Double>();
		// Order the frontier by f-score with a binary heap instead of rescanning
		// the whole open set for the minimum on every step (O(E log V) vs the
		// former O(V^2)). Improved nodes are re-pushed; the closed set skips the
		// resulting stale duplicates when they surface.
		PriorityQueue<Integer> frontier = new PriorityQueue<Integer>((a, b) -> Double.compare(fdist.get(a), fdist.get(b)));
		gdist.put(start, 0.0);
		hdist.put(start, distance(x, y, z, tx, ty, tz)); // estimate of
		// distance
		fdist.put(start, hdist.get(start)); // = hdist[start]
		openset.add(start);// add start node
		frontier.add(start);
		while (!frontier.isEmpty()) {
			int hash = frontier.poll();
			if (closedset.contains(hash)) {
				continue; // stale duplicate from an earlier decrease-key
			}
			if (hash == goal) {
				// drawPath(camefrom, goal);
				return buildStack(camefrom, goal);
			}
			openset.remove(hash);
			closedset.add(hash);
			for (Integer i : getNeighbors(hash, throughDoors, clearance)) {
				if (!closedset.contains(i)) {
					double tempdist = gdist.get(hash) + distance(hash, i);
					boolean tempisbetter = false;
					if (!openset.contains(i)) {
						openset.add(i);
						tempisbetter = true;
					} else if (tempdist < gdist.get(i)) {
						tempisbetter = true;
					}
					if (tempisbetter) {
						camefrom.put(i, hash);
						gdist.put(i, tempdist);
						hdist.put(i, distance(i, goal));
						fdist.put(i, gdist.get(i) + hdist.get(i));
						frontier.add(i);
					}
				}
			}
		}
		return new Stack<Integer>();
	}

	/**
	 * How many tiles {@link #sealedOff} may visit before it stops looking: a
	 * pocket bigger than this is searched by the full A* as before.
	 */
	static final int POCKET = 600;

	/** Tiles the last {@link #sealedOff} visited: for tests. */
	public int lastPocketVisits;

	/**
	 * Whether the goal sits in a small pocket of the tile graph that the start
	 * cannot get into: a flood BACK from the goal over the edges that lead into
	 * it, capped at {@link #POCKET} tiles, that runs out of ways in first.
	 *
	 * <p>A failed A* has to prove a negative, and its only proof is to search
	 * everything reachable from the start -- on the live world, every floor of a
	 * 2,500-body map, half a second a time. A body out of reach is nearly always
	 * in a SMALL place: a crawl duct, a shard bed, a room whose only way in is a
	 * duct. Flooding from that side exhausts the pocket in a few hundred tiles
	 * and says so. Measured: the steward's drone routed three times, on three
	 * consecutive ticks, at each animal it could not reach, and the live world
	 * stood still for a second and a half each time.
	 *
	 * <p>Back over the edges INTO each tile, because the graph is directed: a
	 * ramp is an edge up from its foot with no edge back (the way down is the
	 * RAMPDOWN beside it), and a body can step out of a wall it is caught in but
	 * not into one. A tile leads in if it is one of the eight around on the same
	 * floor, or a ramp on the floor above or below, and lists this tile among
	 * its own neighbours -- the same rule the A* walks forward.
	 */
	private boolean sealedOff(int start, int goal, boolean throughDoors, int clearance) {
		HashSet<Integer> seen = new HashSet<Integer>();
		java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<Integer>();
		seen.add(goal);
		queue.add(goal);
		while (!queue.isEmpty()) {
			if (seen.size() > POCKET) {
				lastPocketVisits = seen.size();
				return false; // a big place: let the A* decide
			}
			int h = queue.poll();
			int c = hashCol(h), r = hashRow(h), l = hashLvl(h);
			for (int dz = -1; dz <= 1; dz++) {
				for (int dy = -1; dy <= 1; dy++) {
					for (int dx = -1; dx <= 1; dx++) {
						int nc = c + dx, nr = r + dy, nl = l + dz;
						if ((dx == 0 && dy == 0 && dz == 0) || !isValid(nc, nr, nl)) {
							continue;
						}
						if (dz != 0) {
							Tile.TileType ty = getTile(nc, nr, nl).getType();
							if (ty != (dz < 0 ? Tile.TileType.TYPE_RAMPUP : Tile.TileType.TYPE_RAMPDOWN)) {
								continue; // only a ramp joins two floors
							}
						}
						int n = hashCode(nc, nr, nl);
						if (seen.contains(n) || !getNeighbors(n, throughDoors, clearance).contains(h)) {
							continue;
						}
						if (n == start) {
							lastPocketVisits = seen.size();
							return false;
						}
						seen.add(n);
						queue.add(n);
					}
				}
			}
		}
		lastPocketVisits = seen.size();
		return true;
	}

	private Stack<Integer> buildStack(HashMap<Integer, Integer> camefrom, int node) {
		Stack<Integer> stack = new Stack<Integer>();
		Integer i = node;
		if (i == null) {
			return null;
		}

		stack.push(i);
		while (i != null) {
			stack.push(i);
			i = camefrom.get(i);
			if (!camefrom.containsKey(i)) {
				i = null;
			}
		}

		return stack;
	}

	public double distance(int node1, int node2) {
		int c1 = hashCol(node1);
		int r1 = hashRow(node1);
		int l1 = hashLvl(node1);
		int c2 = hashCol(node2);
		int r2 = hashRow(node2);
		int l2 = hashLvl(node2);
		if (!isValid(c1, r1, l1) || !isValid(c2, r2, l2)) {
			return 0;
		}

		return distance(c1, r1, l1, c2, r2, l2);
	}

	public double distance(double dx, double dy, double dz) {
		return Math.sqrt(dx * dx + dy * dy + dz * dz); // squares by multiplication: pow() is a library call per axis
	}

	public double distance(double x1, double y1, double z1, double x2, double y2, double z2) {
		return distance(Math.abs(x1 - x2), Math.abs(y1 - y2), Math.abs(z1 - z2));
	}

	public int hashCode(int c, int r, int l) {
		if (!isValid(c, r, l)) {
			return -1;
		}
		return c + r * cols + l * rows * cols;
	}

	public int hashCode(double x, double y, double z) {
		if (!isValid(x, y, z)) {
			return -1;
		}
		return hashCode((int) (x), (int) (y), (int) (z));
	}

	public int hashCol(int hc) {
		return hc - hashLvl(hc) * rows * cols - hashRow(hc) * cols;
	}

	public int hashRow(int hc) {
		return (hc - hashLvl(hc) * rows * cols) / cols;
	}

	public int hashLvl(int hc) {
		return hc / (rows * cols);
	}

	public int getColums() {
		return cols;
	}

	public int getRows() {
		return rows;
	}

	public int getLevels() {
		return lvls;
	}

	/**
	 * Which level is the ground — the one a viewer opens on and the one every
	 * other floor is named relative to ("level -1" is one below THIS, not one
	 * below the top of the array).
	 *
	 * <p>It is STORED rather than taken as {@code lvls - 1}, which is what
	 * every reader used to do. That worked only while the ground happened to be
	 * the highest floor in the array, and it silently stops being true the
	 * moment a world has open air above it: the top index would become "the
	 * surface" and the actual ground would be renamed "level -1" without
	 * anything failing. Which floor is the ground is a fact about the world,
	 * the same kind of fact as which way a ramp climbs, so the world carries it
	 * instead of every reader re-deriving it from the array's shape.
	 *
	 * <p>Defaults to the top level, which is exactly the old convention — a
	 * world that never mentions a surface behaves as every world did before.
	 */
	public int getSurfaceZ() {
		return surfaceZ;
	}

	/** Names the ground floor. Set by whoever generates the world, before
	 *  anyone reads it; clamped, because a surface outside the array would
	 *  make every level label nonsense rather than merely wrong. */
	public void setSurfaceZ(int z) {
		surfaceZ = Math.max(0, Math.min(lvls - 1, z));
	}

	/** How far {@code z} sits above (+) or below (-) the ground. The one place
	 *  the world's vertical naming is written down. */
	public int depthOf(int z) {
		return z - surfaceZ;
	}

	/**
	 * Case-insensitive substring test with no String allocation (ASCII-safe).
	 * Type names and filters are constant ASCII strings, so this matches
	 * {@code a.toLowerCase().contains(b.toLowerCase())} without the per-call
	 * allocations that dominated a dense-tick profile.
	 */
	static boolean containsIgnoreCase(String haystack, String needle) {
		int n = needle.length();
		if (n == 0) {
			return true;
		}
		int max = haystack.length() - n;
		for (int i = 0; i <= max; i++) {
			if (haystack.regionMatches(true, i, needle, 0, n)) {
				return true;
			}
		}
		return false;
	}

	public static boolean filterType(String type, String[] filter, boolean include) {
		if (include) {
			return includesType(type, filter);
		}

		return excludesType(type, filter);
	}

	public static boolean includesType(String type, String[] filter) {
		for (int i = 0; i < filter.length; i++) {
			if (containsIgnoreCase(filter[i], type)) {
				return true;
			}
		}
		return false;
	}

	public static boolean excludesType(String type, String[] filter) {
		for (int i = 0; i < filter.length; i++) {
			if (containsIgnoreCase(filter[i], type)) {
				return false;
			}
		}
		return true;
	}
}
