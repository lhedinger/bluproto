package net.hedinger.prototype.simtest;

import net.hedinger.prototype.engine.StopWatch;
import net.hedinger.prototype.engine.Tile;
import net.hedinger.prototype.engine.Utils;
import net.hedinger.prototype.engine.World;

/**
 * Base class for simulation scenario tests.
 *
 * <p>A scenario is a deterministic, self-contained simulation experiment: it
 * seeds the RNG, builds a small hardcoded world, places entities at exact
 * positions, advances the simulation a fixed number of ticks, and asserts on
 * observable outcomes (positions, alive/removed state, counts). Because the
 * simulation is fully reproducible from its seed, scenarios are exact: a
 * failure means behaviour actually changed.
 *
 * <p>Scenarios are discovered and run by {@link SimTests}. They use no test
 * framework so they compile and run with the plain JDK, same as the app.
 */
public abstract class Scenario {

	/** Short name shown in the runner output. */
	public String name() {
		return getClass().getSimpleName();
	}

	/** Runs the scenario; throws AssertionError on failure. */
	public abstract void run();

	/**
	 * What kind of claim a scenario makes. The kind also predicts its cost,
	 * so a run can take one kind alone ({@code --args=kind=behaviour}).
	 * Measured on the whole suite: behaviour and rule scenarios run in a
	 * few milliseconds each; worldgen scenarios take about a second each,
	 * because each builds the full generated world.
	 */
	public enum Kind {
		/** A pure rule gives the right value: a function call, no world. */
		RULE,
		/** One creature or mechanic acts correctly in a small room built by
		 *  hand, over a few ticks. The default. */
		BEHAVIOUR,
		/** Energy, food or water balances over a life: a room ticked for
		 *  thousands of ticks. */
		ECONOMY,
		/** The generated map has the right shape: the full demo world, read
		 *  and not run. */
		WORLDGEN,
		/** A population lives, is seeded, is held by the steward or evolves. */
		POPULATION,
		/** Art follows the ramps, the cells and the light. */
		RENDERING,
		/** The same seed or command log gives the same world; what rides the
		 *  wire and the save. */
		DETERMINISM,
	}

	/** This scenario's kind; {@link Kind#BEHAVIOUR} unless it says otherwise. */
	public Kind kind() {
		return Kind.BEHAVIOUR;
	}

	// ---- world building ---------------------------------------------------

	/**
	 * Seeds the RNG and prepares globals every scenario needs. Call first.
	 */
	protected void seed(long seed) {
		Utils.seed(seed);
		net.hedinger.prototype.engine.Perf.stopwatch = new StopWatch();
	}

	/**
	 * Builds a single-level world of the given size whose entire interior is
	 * open floor (the engine forces the 1-tile border to walls). No RNG is
	 * consumed: with one level, world construction is fully deterministic.
	 */
	protected World room(int cols, int rows) {
		return room(cols, rows, 1);
	}

	/**
	 * Multi-level variant: every level's interior is carved to open floor, so
	 * the map is fully determined even though multi-level construction consumes
	 * RNG for its random holes (the seed pins that anyway). Punch holes or
	 * ramps explicitly with {@code w.setTile(x, y, z, type)} afterwards.
	 */
	protected World room(int cols, int rows, int lvls) {
		World w = new World(cols, rows, lvls);
		for (int z = 0; z < lvls; z++) {
			for (int x = 1; x < cols - 1; x++) {
				for (int y = 1; y < rows - 1; y++) {
					w.setTile(x, y, z, Tile.TileType.TYPE_FLOOR);
				}
			}
		}
		return w;
	}

	/** Advances the simulation n ticks. */
	protected void tick(World w, int n) {
		for (int i = 0; i < n; i++) {
			w.think();
		}
	}

	// ---- assertions --------------------------------------------------------

	protected void assertTrue(String what, boolean cond) {
		if (!cond) {
			throw new AssertionError(what);
		}
	}

	protected void assertEquals(String what, long expected, long actual) {
		if (expected != actual) {
			throw new AssertionError(what + ": expected " + expected + " but was " + actual);
		}
	}

	protected void assertNear(String what, double expected, double actual, double tolerance) {
		if (Math.abs(expected - actual) > tolerance) {
			throw new AssertionError(what + ": expected " + expected + " +/- " + tolerance + " but was " + actual);
		}
	}

	protected void assertLess(String what, double actual, double lessThan) {
		if (!(actual < lessThan)) {
			throw new AssertionError(what + ": expected < " + lessThan + " but was " + actual);
		}
	}

	protected void assertGreater(String what, double actual, double greaterThan) {
		if (!(actual > greaterThan)) {
			throw new AssertionError(what + ": expected > " + greaterThan + " but was " + actual);
		}
	}
}
