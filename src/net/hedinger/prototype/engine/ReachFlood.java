package net.hedinger.prototype.engine;

/**
 * Whether a walk reaches a tile, and by which tiles: a flood of step counts
 * out from where a body stands.
 *
 * <p>A body walks a straight bearing, and a straight line is the first test
 * of a target ({@code TestNPC.lineTo}). This is the second, asked only when
 * the line fails: the flood spreads from the body's tile one step at a time,
 * to the four neighbours a walk can enter, and a target is reachable when the
 * flood gets to its tile. The count on that tile is the length of the walk,
 * and the counts back down to zero are the route.
 *
 * <p>The flood grows only as far as the question needs. It spreads in step
 * order, so it stops at the first answer and takes up again from there for
 * the next target of the same body in the same tick: one flood serves every
 * candidate of a scan. A target near at hand costs a few tiles. One that no
 * walk reaches costs the whole disc, {@link #RANGE} tiles out, which is the
 * dear case and the one {@link #TILES_PER_TICK} is there for.
 *
 * <p>The step rule is the line's rule (the two must agree, or a body is sent
 * round a corner its own walk then refuses): a neighbour that is not solid,
 * with no closed door between, and for a body on foot not water, magma or a
 * hole ({@link Tile#stopsWalker}). Tiles are read live. One level only: a
 * ramp is ground on its own level and the flood does not climb it.
 *
 * <p>One per world, used from the tick thread only.
 */
public final class ReachFlood {
	/** How far from the body, in a straight line, the flood spreads. A walk
	 *  that has to leave this disc to get to its target is no walk. */
	@Unit("tiles")
	public static final int RANGE = 32;

	/** No walk inside {@link #RANGE} gets there, or none within the step cap asked. */
	public static final int UNREACHABLE = -1;
	/** This tick's {@link #TILES_PER_TICK} are spent: not answered, ask again
	 *  on a later tick. */
	public static final int DEFERRED = -2;

	/**
	 * How many tiles the floods of one world spread over in one tick, all
	 * bodies together, before the rest of the work is put off. Past it a
	 * question that needs more spreading is {@link #DEFERRED} and the body
	 * asks again on a later tick. The limit is tested when a question starts
	 * and not while it spreads, so one that starts is always answered: a tick
	 * goes past the limit by one disc at most, and no walk is too long to be
	 * found. A whole disc is about 2,300 tiles of open ground, so this is
	 * some 25 of the dearest floods, about 1.5 ms of a 30 ms tick. Measured
	 * on the seed 7 demo world over 6,000 ticks (3 min) with 600 bodies: 7
	 * floods and 2,400 tiles in a mean tick, 23,600 tiles in the worst, and
	 * nothing deferred.
	 */
	@Unit("tiles/tick")
	public static int TILES_PER_TICK = 60_000;

	private static final int SIDE = 2 * RANGE + 1;
	private static final int[] DC = { 1, -1, 0, 0 };
	private static final int[] DR = { 0, 0, 1, -1 };

	private final World w;
	private final short[] steps = new short[SIDE * SIDE];
	private final int[] stamp = new int[SIDE * SIDE];
	private final short[] queue = new short[SIDE * SIDE];
	private final int[] route = new int[SIDE * SIDE];
	private int gen = 0, head = 0, tail = 0;
	private int oc = Integer.MIN_VALUE, or = 0, ol = 0;
	private boolean oFly = false;
	private long oTick = Long.MIN_VALUE;
	private long budgetTick = Long.MIN_VALUE;
	private int spent = 0;

	/** Floods begun, tiles spread over and questions deferred, since the world
	 *  began: what a probe reads to see what the reach test costs. */
	public long floods = 0, tiles = 0, deferred = 0;

	ReachFlood(World w) {
		this.w = w;
	}

	/**
	 * The steps of the shortest walk from tile {@code (c, r)} to tile
	 * {@code (tc, tr)} on level {@code l}, {@link #UNREACHABLE} when there is
	 * none within {@link #RANGE} and {@code maxSteps}, or {@link #DEFERRED}.
	 *
	 * <p>With {@code toEdge}, a target tile the body cannot stand on -- water
	 * it was told to find, rock -- is reached at its edge: the walk is to the
	 * nearest tile beside it, and that is the tile {@link #route} ends on.
	 * Without it such a tile is not reached at all, which is the answer for a
	 * body on it: a bird over a pond is not in a walker's reach.
	 */
	public int steps(int c, int r, int l, boolean flying, int tc, int tr, int maxSteps, boolean toEdge) {
		long now = w.getTick();
		if (now != budgetTick) {
			budgetTick = now;
			spent = 0;
		}
		if (c != oc || r != or || l != ol || flying != oFly || now != oTick) {
			oc = c;
			or = r;
			ol = l;
			oFly = flying;
			oTick = now;
			gen++;
			head = 0;
			tail = 0;
			int o = RANGE * SIDE + RANGE;
			stamp[o] = gen;
			steps[o] = 0;
			queue[tail++] = (short) o;
			floods++;
		}
		int dc = tc - c, dr = tr - r;
		if (dc * dc + dr * dr > RANGE * RANGE || !w.isValid(tc, tr, l)) {
			return UNREACHABLE;
		}
		int goal = (dr + RANGE) * SIDE + dc + RANGE;
		Tile target = w.getTile(tc, tr, l);
		boolean edge = toEdge && (target.isSolid() || (!flying && target.stopsWalker()));
		reached = -1;
		if (!arrived(goal, dc, dr, edge) && head < tail && steps[queue[head]] < maxSteps
				&& spent >= TILES_PER_TICK) {
			deferred++;
			return DEFERRED; // there is spreading to do and this tick has done its share
		}
		while (!arrived(goal, dc, dr, edge)) {
			if (head >= tail) {
				return UNREACHABLE; // the flood is whole and never got there
			}
			int i = queue[head];
			if (steps[i] >= maxSteps) {
				return UNREACHABLE; // every tile left is further than the walk is worth
			}
			head++;
			spent++;
			tiles++;
			spread(i);
		}
		return steps[reached] <= maxSteps ? steps[reached] : UNREACHABLE;
	}

	/** The window cell the last {@link #steps} call got to: the target, or
	 *  the tile beside it for a target reached at its edge. -1 for none. */
	private int reached = -1;

	/** Whether the flood has got to the target, noting where in {@link #reached}. */
	private boolean arrived(int goal, int dc, int dr, boolean edge) {
		if (!edge) {
			if (stamp[goal] == gen) {
				reached = goal;
			}
			return reached >= 0;
		}
		// The flood spreads in step order, so the first neighbour it gets to
		// is the nearest. More than one in the same pass: the fewest steps.
		for (int k = 0; k < 4; k++) {
			int nc = dc + DC[k], nr = dr + DR[k];
			if (nc * nc + nr * nr > RANGE * RANGE) {
				continue;
			}
			int n = (nr + RANGE) * SIDE + nc + RANGE;
			if (stamp[n] == gen && (reached < 0 || steps[n] < steps[reached])) {
				reached = n;
			}
		}
		return reached >= 0;
	}

	/** Stamps the neighbours of window cell {@code i} a walk can step to. */
	private void spread(int i) {
		int wc = i % SIDE - RANGE, wr = i / SIDE - RANGE;
		Tile a = w.getTile(oc + wc, or + wr, ol);
		for (int k = 0; k < 4; k++) {
			int nc = wc + DC[k], nr = wr + DR[k];
			if (nc * nc + nr * nr > RANGE * RANGE) {
				continue;
			}
			int n = (nr + RANGE) * SIDE + nc + RANGE;
			if (stamp[n] == gen || !w.isValid(oc + nc, or + nr, ol)) {
				continue;
			}
			if (!open(a, w.getTile(oc + nc, or + nr, ol), k)) {
				continue;
			}
			stamp[n] = gen;
			steps[n] = (short) (steps[i] + 1);
			queue[tail++] = (short) n;
		}
	}

	/** Whether a walk steps from {@code a} to its neighbour {@code b}, which
	 *  lies in direction {@code k} of {@link #DC}/{@link #DR}: the rule of
	 *  {@link Tile#isConnected} for two tiles of one level, and the walker's
	 *  ground rule on top. */
	private boolean open(Tile a, Tile b, int k) {
		if (b.isSolid()) {
			return false;
		}
		switch (k) {
		case 0: // east
			if (a.door_E || b.door_W) {
				return false;
			}
			break;
		case 1: // west
			if (a.door_W || b.door_E) {
				return false;
			}
			break;
		case 2: // south
			if (a.door_S || b.door_N) {
				return false;
			}
			break;
		default: // north
			if (a.door_N || b.door_S) {
				return false;
			}
			break;
		}
		return oFly || !b.stopsWalker();
	}

	/**
	 * Lays out the walk the last {@link #steps} call found and gives its
	 * length in tiles: tile 0 is where the body stands and the last one is
	 * the target (or the tile beside it, for a target reached at its edge).
	 * 0 when that call found no walk.
	 */
	public int route() {
		int at = reached;
		if (at < 0 || stamp[at] != gen) {
			return 0;
		}
		int n = steps[at] + 1;
		route[n - 1] = at;
		for (int s = n - 2; s >= 0; s--) {
			int wc = at % SIDE - RANGE, wr = at / SIDE - RANGE;
			Tile here = w.getTile(oc + wc, or + wr, ol);
			int from = -1;
			for (int k = 0; k < 4 && from < 0; k++) {
				int pc = wc - DC[k], pr = wr - DR[k];
				if (pc * pc + pr * pr > RANGE * RANGE) {
					continue;
				}
				int p = (pr + RANGE) * SIDE + pc + RANGE;
				// The step p -> here runs in direction k.
				if (stamp[p] == gen && steps[p] == s && open(w.getTile(oc + pc, or + pr, ol), here, k)) {
					from = p;
				}
			}
			if (from < 0) {
				return 0; // a tile changed under the flood: no route this tick
			}
			at = from;
			route[s] = at;
		}
		return n;
	}

	/** Column of tile {@code i} of the walk {@link #route} laid out. */
	public int routeCol(int i) {
		return oc + route[i] % SIDE - RANGE;
	}

	/** Row of tile {@code i} of the walk {@link #route} laid out. */
	public int routeRow(int i) {
		return or + route[i] / SIDE - RANGE;
	}
}
