package net.hedinger.prototype.engine;

/**
 * A pheromone deposit as a first-class entity: a soft cloud with a centre, a
 * {@link #getStrength() strength} that evaporates every tick, and a radius that
 * grows with strength. It replaces the old per-tile scalar field -- instead of
 * marking whole tiles, a deposit reinforces the nearest cloud (or spawns a new
 * one), and the world sums nearby clouds when something senses pheromone.
 *
 * <p>Graphically it renders as a chunky stipple haze -- translucent
 * art-pixel blocks whose scattered density falls off with radius -- rather
 * than a coloured tile, so trails and nests read as organic smells drifting
 * over the ground while staying inside the render's pixel-art grammar.
 *
 * <p>It draws no RNG (it is built through the direction-taking {@link Entity}
 * constructor) and never moves or collides, so scattering clouds through a
 * simulation does not perturb the deterministic actor stream.
 */
public class PheromoneCloud extends Entity {

	/** Fraction of strength retained per tick (matches the old field decay). */
	public static final double DECAY = 0.99;
	/** Below this strength the cloud has effectively evaporated and is removed. */
	public static final double MIN_STRENGTH = 0.05;
	/** Deposits within this many tiles of a cloud reinforce it instead of
	 *  spawning a new one -- keeps a nest one coherent cloud (roughly a cloud
	 *  radius wide), not a scattered ring of them. */
	public static final double MERGE_RADIUS = 2.5;

	public static final double BASE_RADIUS = 1.4; // tiles, at negligible strength
	public static final double MAX_RADIUS = 4.0;  // tiles

	private double strength;
	/** The depositors' clade, as its ordinal; -1 for a scent no body laid. */
	private final int clade;
	/** The depositors' markers, blended by the strength each laid; null for a
	 *  scent no body laid. */
	private final double[] markers;

	public PheromoneCloud(double x, double y, double z, double amount) {
		this(x, y, z, amount, -1, null);
	}

	/** A cloud laid by a body of {@code clade} (an ordinal, -1 for none)
	 *  wearing {@code markers}. */
	public PheromoneCloud(double x, double y, double z, double amount, int clade, double[] markers) {
		super(x, y, z, 0.0); // direction-taking ctor: no RNG draw
		this.strength = amount;
		this.clade = clade;
		this.markers = markers == null ? null : markers.clone();
		updateRadius();
	}

	/** The depositors' clade ordinal, -1 for a scent no body laid. */
	public int clade() {
		return clade;
	}

	/** The depositors' blended markers (a copy), or null. */
	public double[] markers() {
		return markers == null ? null : markers.clone();
	}

	/** Whether a deposit by {@code clade} joins this cloud rather than laying its
	 *  own: only the same clade's scent pools, so a hunter's puff beside a herd's
	 *  nest stays the hunter's. */
	public boolean pools(int clade) {
		return this.clade == clade;
	}

	public double getStrength() {
		return strength;
	}

	/** Adds to this cloud (a repeated deposit at the same spot builds a peak). */
	public void reinforce(double amount) {
		reinforce(amount, null);
	}

	/** Adds to this cloud and blends the depositor's markers in by the share of
	 *  the strength it adds. */
	public void reinforce(double amount, double[] by) {
		if (markers != null && by != null && strength + amount > 0) {
			double w = amount / (strength + amount);
			for (int i = 0; i < markers.length && i < by.length; i++) {
				markers[i] += (by[i] - markers[i]) * w;
			}
		}
		strength += amount;
		updateRadius();
	}

	private void updateRadius() {
		size = (float) Math.min(MAX_RADIUS, BASE_RADIUS + Math.log1p(strength) * 0.7);
	}

	/**
	 * Concentration this cloud contributes at a world point: its strength with a
	 * smooth radial falloff to zero at the edge (so the centre reads full
	 * strength, matching what the old tile field returned underfoot).
	 */
	public double concentrationAt(double px, double py) {
		double dx = px - X, dy = py - Y;
		double d = Math.sqrt(dx * dx + dy * dy);
		double r = size;
		if (r <= 0 || d >= r) {
			return 0;
		}
		double f = 1.0 - d / r;
		return strength * f * f;
	}

	@Override
	protected void think() {
		strength *= DECAY;
		if (strength <= MIN_STRENGTH) {
			remove();
			return;
		}
		updateRadius();
	}

	@Override
	public String getEntityTypeName() {
		return "pheromone";
	}
}
