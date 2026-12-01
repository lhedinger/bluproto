package net.hedinger.prototype.sim;

import net.hedinger.prototype.engine.Unit;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import net.hedinger.prototype.engine.World;

/**
 * Drives a {@link World} at the canonical fixed timestep (33 ticks/s — the
 * cadence the whole project's "real time" is defined against) without any
 * window or wall-clock coupling inside the engine itself. This is the
 * headless replacement for the Swing paint-loop's time gate, and the single
 * place where the two halves of the observation seam meet:
 *
 * <ul>
 *   <li><b>Commands in</b> — anything may {@link #enqueue} a {@link SimCommand}
 *       from any thread; the sim thread drains the queue at the next tick
 *       boundary, applies in FIFO order, and records each in the
 *       {@link CommandLog}.</li>
 *   <li><b>Snapshots out</b> — after every tick an immutable
 *       {@link WorldSnapshot} is captured and handed to listeners; the latest
 *       is always available from {@link #snapshot()}. Listeners run on the sim
 *       thread and must be quick; slow consumers must hand off.</li>
 * </ul>
 *
 * <p>Pause and speed shape only <em>when</em> ticks happen in wall-clock time,
 * never how the world evolves per tick — so they need no place in the command
 * log and cannot affect determinism.
 *
 * <p>Tests and replays drive the runner synchronously ({@link #advance});
 * the live server runs {@link #start} on a dedicated thread.
 */
public final class SimulationRunner {

	/** The project's canonical simulation rate (see Scenario.REALTIME_FPS). */
	@Unit("ticks/s")
	public static final int TICKS_PER_SECOND = 33;
	private static final long TICK_NANOS = 1_000_000_000L / TICKS_PER_SECOND;

	/** Receives every tick's snapshot, on the sim thread. */
	public interface SnapshotListener {
		void onTick(WorldSnapshot snapshot);
	}

	private final World world;
	private final CommandLog log = new CommandLog();
	private final Queue<SimCommand> pending = new ConcurrentLinkedQueue<SimCommand>();
	private final List<SnapshotListener> listeners = new CopyOnWriteArrayList<SnapshotListener>();

	private volatile WorldSnapshot latest;
	private volatile boolean paused = false;
	private volatile double speed = 1.0;
	private volatile boolean running = false;
	private Thread loop;

	/**
	 * What a tick threw, if one ever did, and how many have since. The loop used
	 * to call tickOnce() bare: an exception out of a tick ended the thread, and
	 * because it is a daemon with no uncaught handler, nothing else noticed.
	 * {@code running} stayed true, the HTTP server kept answering, and
	 * /api/health went on serving the last snapshot -- the tick frozen, and
	 * tickMillis frozen with it at whatever the world managed in the instant
	 * before it died. A dead world advertised keepingUp: true for a day and a
	 * half. Measured on the live server: tick 2141088, exactly eighteen hours of
	 * a two-day uptime, with tickMillis reading a healthy 28.2.
	 */
	private volatile Throwable tickError;
	private final java.util.concurrent.atomic.AtomicLong tickErrors =
			new java.util.concurrent.atomic.AtomicLong();
	private int consecutiveErrors;

	/** How many ticks a world is allowed to throw in a row before the loop gives
	 *  up on it. One bad tick may be a blip worth surviving; a world that cannot
	 *  complete a tick at all is not going to fix itself, and spinning on it
	 *  fills the log and burns the box. */
	private static final int MAX_CONSECUTIVE_TICK_ERRORS = 60;

	public SimulationRunner(World world) {
		this.world = world;
		this.latest = WorldSnapshot.of(world);
	}

	public World world() {
		return world;
	}

	// ---- the tick (the seam itself) ---------------------------------------

	/** One tick: drain+apply+log queued commands, step the world, snapshot. */
	public synchronized void tickOnce() {
		long entry = System.nanoTime();
		if (callNanos != 0) { // the loop's own ticks: how long the lock kept it out
			stalls.record(entry, entry - callNanos, LOCK);
			callNanos = 0;
		}
		if (lastEntry != 0) {
			stalls.record(entry, entry - lastEntry, GAP);
		}
		lastEntry = entry;
		SimCommand c;
		while ((c = pending.poll()) != null) {
			c.apply(world);
			log.append(world.getTick(), c);
		}
		long t0 = System.nanoTime();
		world.think();
		long t1 = System.nanoTime();
		WorldSnapshot s = WorldSnapshot.of(world);
		long cost = System.nanoTime() - t0;
		recordTickTime(cost);
		stalls.record(t0, cost, TICK);
		if (cost >= SLOW_TICK_NANOS) {
			recordSlow(world.lastProfile(), System.nanoTime() - t1, cost, s.entities().size());
		}
		latest = s;
		for (SnapshotListener l : listeners) {
			l.onTick(s);
		}
	}

	// ---- metrics (rolling per-tick cost) ----------------------------------

	private static final int TICK_WINDOW = 64;
	private final long[] tickNanos = new long[TICK_WINDOW];
	private int tickIdx = 0;
	private long ticksTimed = 0;

	// ---- stalls (worst case over the last minute) --------------------------
	//
	// The mean above hides what a viewer sees as lag: a world can average 33
	// ticks a second and still stop for a second at a time, catching up after.
	// So the worst of three things, per second, over the last minute: the gap
	// between one tick's start and the next (anything that stopped the world),
	// a tick's own cost (the sim being slow), and how long the loop waited for
	// the runner's lock (another thread holding the world). A gap with neither a
	// long tick nor a long wait behind it is the JVM -- a collection, or the CPU
	// given to another thread.

	static final int GAP = 0, TICK = 1, LOCK = 2;
	private volatile long callNanos = 0;
	private long lastEntry = 0;
	private final Worst stalls = new Worst();

	// ---- slow ticks (where a long one spent its time) -----------------------

	/** A tick this long is kept with its profile: eight budgets' worth. */
	static final long SLOW_TICK_NANOS = 250_000_000L;
	private static final int SLOW_KEPT = 10;
	private final java.util.ArrayDeque<java.util.Map<String, Object>> slow = new java.util.ArrayDeque<>();

	private static double ms(long nanos) {
		return Math.round(nanos / 100_000.0) / 10.0;
	}

	private void recordSlow(World.TickProfile p, long snapshotNanos, long cost, int entities) {
		java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
		m.put("at", java.time.Instant.now().toString());
		m.put("tick", p == null ? world.getTick() : p.tick());
		m.put("ms", ms(cost));
		m.put("entities", entities);
		if (p != null) {
			m.put("censusMs", ms(p.censusNanos()));
			m.put("entitiesMs", ms(p.entitiesNanos()));
			m.put("worstEntityMs", ms(p.worstEntityNanos()));
			m.put("worstEntity", p.worstEntity());
			m.put("bookkeepingMs", ms(p.bookkeepingNanos()));
			m.put("levelsMs", ms(p.levelsNanos()));
			m.put("closingCensusMs", ms(p.closingCensusNanos()));
		}
		m.put("snapshotMs", ms(snapshotNanos));
		synchronized (slow) {
			if (slow.size() == SLOW_KEPT) {
				slow.removeFirst();
			}
			slow.addLast(m);
		}
	}

	/** The last few ticks that ran past {@link #SLOW_TICK_NANOS}, oldest first, by phase. */
	public java.util.List<java.util.Map<String, Object>> slowTicks() {
		synchronized (slow) {
			return new java.util.ArrayList<>(slow);
		}
	}

	/** Worst gap, tick and lock wait of the last minute, in milliseconds. */
	public double[] worstMillis() {
		return stalls.worst(System.nanoTime());
	}

	/** Per-second maxima of the three measures, kept for 60 seconds. */
	static final class Worst {
		private final long[] second = new long[60];
		private final long[][] max = new long[60][3];

		synchronized void record(long at, long nanos, int kind) {
			long s = at / 1_000_000_000L;
			int i = (int) (s % 60);
			if (second[i] != s) {
				second[i] = s;
				max[i] = new long[3];
			}
			max[i][kind] = Math.max(max[i][kind], nanos);
		}

		synchronized double[] worst(long now) {
			long s = now / 1_000_000_000L;
			double[] out = new double[3];
			for (int i = 0; i < 60; i++) {
				if (s - second[i] < 60) {
					for (int k = 0; k < 3; k++) {
						out[k] = Math.max(out[k], max[i][k] / 1_000_000.0);
					}
				}
			}
			return out;
		}
	}

	private void recordTickTime(long nanos) {
		tickNanos[tickIdx] = nanos;
		tickIdx = (tickIdx + 1) % TICK_WINDOW;
		ticksTimed++;
	}

	/** Mean wall time of the last window of ticks, in milliseconds. */
	public double avgTickMillis() {
		int n = (int) Math.min(ticksTimed, TICK_WINDOW);
		if (n == 0) {
			return 0;
		}
		long sum = 0;
		for (int i = 0; i < n; i++) {
			sum += tickNanos[i];
		}
		return sum / (double) n / 1_000_000.0;
	}

	/** Advances n ticks synchronously (tests, replays, fast-forward). */
	public void advance(int n) {
		for (int i = 0; i < n; i++) {
			tickOnce();
		}
	}

	// ---- observation ------------------------------------------------------

	public WorldSnapshot snapshot() {
		return latest;
	}

	public void addListener(SnapshotListener l) {
		listeners.add(l);
	}

	public void removeListener(SnapshotListener l) {
		listeners.remove(l);
	}

	public CommandLog commandLog() {
		return log;
	}

	// ---- command intake ---------------------------------------------------

	/**
	 * Queues a command for the next tick boundary (thread-safe). Returns the
	 * tick it will apply at, assuming no pause — an ack for the client.
	 */
	public long enqueue(SimCommand command) {
		pending.add(command);
		return world.getTick();
	}

	// ---- live pacing ------------------------------------------------------

	public void pause() {
		paused = true;
	}

	public void resume() {
		paused = false;
	}

	public boolean isPaused() {
		return paused;
	}

	/** Wall-clock multiplier (0.25 .. 8 sensible); 1.0 = real time. */
	public void setSpeed(double s) {
		speed = Math.max(0.05, Math.min(16.0, s));
	}

	public double getSpeed() {
		return speed;
	}

	/** Starts the real-time loop on its own thread (idempotent). */
	public synchronized void start() {
		if (running) {
			return;
		}
		running = true;
		loop = new Thread(this::runLoop, "sim-loop");
		loop.setDaemon(true);
		loop.start();
	}

	/** Stops the loop and waits for it to exit. */
	public void stop() {
		running = false;
		Thread t = loop;
		if (t != null) {
			try {
				t.join(2000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	public boolean isRunning() {
		return running;
	}

	/**
	 * One tick, with whatever it throws caught and recorded rather than allowed
	 * to end the thread. Returns false when the loop should stop.
	 *
	 * <p>An Error -- OutOfMemoryError above all, on a 512 MB heap -- stops it at
	 * once: the world's state after one is not worth advancing, and the useful
	 * thing is that it is visible. An exception is survivable often enough to be
	 * worth surviving, so those are counted and the loop carries on until
	 * {@link #MAX_CONSECUTIVE_TICK_ERRORS} in a row say otherwise.
	 *
	 * <p>Either way the throwable is kept, so {@link #tickError} can say what
	 * happened and the health endpoint can stop calling a stopped world healthy.
	 */
	private boolean tickGuarded() {
		try {
			callNanos = System.nanoTime();
			tickOnce();
			consecutiveErrors = 0;
			return true;
		} catch (Throwable e) {
			tickError = e;
			long n = tickErrors.incrementAndGet();
			consecutiveErrors++;
			// The first one in full, then sparingly: a tick that throws every
			// tick would otherwise write thirty-three stack traces a second.
			if (n == 1 || consecutiveErrors == MAX_CONSECUTIVE_TICK_ERRORS) {
				System.err.println("sim tick " + world.getTick() + " threw (" + n + " so far)");
				e.printStackTrace();
			}
			if (e instanceof Error || consecutiveErrors >= MAX_CONSECUTIVE_TICK_ERRORS) {
				System.err.println("sim loop stopping after " + n + " failed tick(s)");
				running = false;
				return false;
			}
			return true;
		}
	}

	/** What the last failing tick threw, or null if none ever has. */
	public Throwable tickError() {
		return tickError;
	}

	/** How many ticks have thrown over this run. */
	public long tickErrorCount() {
		return tickErrors.get();
	}

	/** Whether the loop is actually still advancing the world. False once it has
	 *  stopped or been stopped -- which is the question /api/health exists to
	 *  answer and could not, because every figure it served came from the last
	 *  snapshot and stayed plausible forever. */
	public boolean ticking() {
		return running && loop != null && loop.isAlive();
	}

	/**
	 * Fixed-timestep accumulator: wall-clock elapsed (scaled by speed) is
	 * banked and spent in whole ticks, so the tick rate stays honest even when
	 * a tick occasionally runs long. The bank is capped to avoid a spiral of
	 * death after a stall (better to slip than to freeze catching up).
	 */
	private void runLoop() {
		long prev = System.nanoTime();
		double bank = 0;
		while (running) {
			long now = System.nanoTime();
			if (!paused) {
				bank += (now - prev) * speed;
				long cap = TICK_NANOS * TICKS_PER_SECOND; // at most 1 s of catch-up
				if (bank > cap) {
					bank = cap;
				}
				while (bank >= TICK_NANOS && running) {
					if (!tickGuarded()) {
						return; // the world is not going to recover; see tickGuarded
					}
					bank -= TICK_NANOS;
				}
			}
			prev = now;
			try {
				Thread.sleep(2);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	// ---- replay -----------------------------------------------------------

	/**
	 * Re-runs a recorded session against a fresh world: each logged command is
	 * applied at exactly the tick it originally ran at, interleaved with the
	 * same number of ticks. Given a world built from the same seed by the same
	 * factory, the end state is bit-identical to the original run — the
	 * scenario suite pins this.
	 */
	public static void replay(World fresh, CommandLog log, long ticks) {
		// Tunables are JVM-global: replay from defaults, hand the caller's
		// tuning back afterwards (see Tuning).
		var live = Tuning.snapshot();
		Tuning.restoreDefaults();
		try {
			List<CommandLog.Entry> entries = log.entries();
			int i = 0;
			for (long t = 0; t < ticks; t++) {
				while (i < entries.size() && entries.get(i).tick() == fresh.getTick()) {
					entries.get(i).command().apply(fresh);
					i++;
				}
				fresh.think();
			}
		} finally {
			Tuning.restore(live);
		}
	}
}
