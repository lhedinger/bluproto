package net.hedinger.prototype.entities;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ToDoubleFunction;

import net.hedinger.prototype.engine.Utils;

/**
 * The genome's numeric genes, declared once.
 *
 * <p>Every heritable magnitude a lineage carries is one {@link Gene} in this
 * list: a key, a unit, the bounds it lives inside, how it drifts under
 * mutation, and an accessor pair onto the {@link Genome}'s field. The point is
 * that a gene exists in exactly ONE place. Before this registry the same gene
 * appeared five times — in {@code copy}, in {@code mutate}, in each
 * {@code child} overload, and in the codec — kept in step by hand, so a gene
 * could drift out of one of them (perception did: {@code losFov} mutated but
 * was never expressed) and nothing noticed. Now {@code copy}, {@code mutate},
 * crossover, serialization and enumeration are each a single loop over this
 * list, and a gene that is added here is added to all of them at once.
 *
 * <p>The declaration order IS the mutation draw order, and mutation draws
 * exactly one seeded random per {@link Drift#MULT}/{@link Drift#ADD} gene in
 * that order — so the order is load-bearing for determinism and genes are only
 * ever appended, never reordered. {@link Drift#NONE} genes (locomotion mode)
 * draw nothing, matching a trait that is inherited but never jittered.
 *
 * <p>A flat, bounded, typed vector is also what the gradient-optimisation half
 * of the design wants: {@link #values(Genome)} and {@link #apply(Genome,
 * double[])} turn a genome into a sweepable array and back, so a genome can be
 * perturbed and probed mechanically without any gene being named in the caller.
 */
public final class GeneSchema {

	/** How a gene moves under mutation. */
	public enum Drift {
		/** Multiplicative: {@code v *= 1 + jitter}. For magnitudes, so the step
		 *  is proportional to size and a big value is not nudged by a small
		 *  lineage's-worth of noise. */
		MULT,
		/** Additive: {@code v += jitter}. For bounded traits and anything that
		 *  can legitimately sit at zero — a multiplicative step could never
		 *  carry a gene back off a bound it had reached. */
		ADD,
		/** No drift and no draw: inherited exactly, jittered never. */
		NONE,
		/** A rare small step: with probability {@code rate} the value moves by
		 *  up to {@link #NUDGE_STEP} either way, otherwise it is inherited
		 *  exactly. For the colour markers, so a lineage keeps its colour
		 *  through most births and drifts a shade at a time. */
		NUDGE,
	}

	/**
	 * The largest step a {@link Drift#NUDGE} gene takes when it moves: 0.04
	 * of a colour channel's 0..1. A founder starts grey (0.5 in each).
	 *
	 * <p>Picked so a line of descent shows a colour of its own after 100 to
	 * 200 generations, though not yet a new named colour (those are 0.15 to
	 * 0.27 from grey). Measured over 2,000 asexual lines through
	 * {@link Genome#child}: at 0.04, 68% of lines at generation 100 and 88% at
	 * 200 have moved at least two display shades (1/16) in some channel, a
	 * mean 0.11 to 0.15 from grey. At the former 0.02 it was 18% and 46%: a
	 * world of grey bodies long after their lines had diverged.
	 *
	 * <p>The cost: colour is also the mate signal ({@link Genome#mateReach},
	 * 0.10 to 0.30), so lines that stop meeting now part as species about
	 * four times sooner -- around generation 100 for a choosy line rather
	 * than 400. The mate reach was left as it was on purpose.
	 *
	 * <p>Those figures were taken when a channel moved with the mutation rate
	 * alone. It now moves about as often as the mind changes
	 * ({@link #nudgeChance}), some seven times as often at a typical rate,
	 * so lines show their colour, and part as species, sooner than this says.
	 *
	 * <p>The live world was reset when this step shipped, so every lineage
	 * there has drifted at 0.04 from its founder: read its colours against
	 * generation counts from that reset.
	 */
	@net.hedinger.prototype.engine.Unit("of a colour channel")
	public static final double NUDGE_STEP = 0.04;

	/** One heritable magnitude: its identity, its bounds, its drift, and the
	 *  window onto the genome field that stores it. */
	public static final class Gene {
		public final String key;
		public final String unit;
		public final Drift drift;
		public final double lo, hi;
		public final boolean integral;
		private final ToDoubleFunction<Genome> get;
		private final ObjDoubleConsumer<Genome> set;

		Gene(String key, String unit, Drift drift, double lo, double hi,
				boolean integral, ToDoubleFunction<Genome> get, ObjDoubleConsumer<Genome> set) {
			this.key = key;
			this.unit = unit;
			this.drift = drift;
			this.lo = lo;
			this.hi = hi;
			this.integral = integral;
			this.get = get;
			this.set = set;
		}

		public double get(Genome g) {
			return get.applyAsDouble(g);
		}

		/** Writes a value onto the genome, rounding an integral gene and clamping
		 *  into the gene's bounds — so nothing can set a gene outside the range the
		 *  schema declares for it, whoever the caller is. */
		public void set(Genome g, double v) {
			if (integral) {
				v = Math.round(v); // half-up, matching the hand-written mutate this replaced
			}
			set.accept(g, clamp(v));
		}

		/** Writes a value verbatim, without the biology clamp or rounding —
		 *  serialization's path, so a savefile is a lossless transport that
		 *  reproduces exactly what was stored rather than re-imposing the living
		 *  bounds on a value that is only passing through. */
		public void setRaw(Genome g, double v) {
			set.accept(g, v);
		}

		private double clamp(double v) {
			return v < lo ? lo : (v > hi ? hi : v);
		}
	}

	private static final double INF = Double.POSITIVE_INFINITY;
	private static final List<Gene> GENES = new ArrayList<>();

	private static Gene add(String key, String unit, Drift drift, double lo, double hi,
			boolean integral, ToDoubleFunction<Genome> get, ObjDoubleConsumer<Genome> set) {
		Gene gene = new Gene(key, unit, drift, lo, hi, integral, get, set);
		GENES.add(gene);
		return gene;
	}

	// Declaration order == mutation draw order. Matches the hand-written mutate()
	// this replaced, tick for tick, so the deterministic stream is unchanged:
	// size, speed, turn, los, fov, sexuality, metab, maxAge, [flying: no draw],
	// markers x3, predatory, xenophobia, gregariousness, boldness, mate, greed,
	// determination. Append new genes; never reorder these.
	static {
		add("size", "px radius", Drift.MULT, Genome.SIZE_MIN, Genome.SIZE_MAX, false,
				g -> g.size, (g, v) -> g.size = v);
		add("speed", "tiles/tick", Drift.MULT, 0, Genome.SPEED_MAX, false,
				g -> g.speed, (g, v) -> g.speed = v);
		add("turn", "", Drift.MULT, 1, INF, true,
				g -> g.turnRate, (g, v) -> g.turnRate = (int) v);
		add("los", "tiles", Drift.MULT, 0, INF, false,
				g -> g.losRange, (g, v) -> g.losRange = v);
		add("fov", "radians", Drift.MULT, 0, 2 * Math.PI, false,
				g -> g.losFov, (g, v) -> g.losFov = v);
		add("sex", "", Drift.ADD, 0, 1, false,
				g -> g.sexuality, (g, v) -> g.sexuality = v);
		add("metab", "gene = pace 1", Drift.MULT, 0, INF, false,
				g -> g.metabolism, (g, v) -> g.metabolism = v);
		// Bounded at both ends. Below the floor a lineage dies before it can
		// breed -- which is selection's business and not a bound's, but 5 days is
		// low enough to be that edge rather than a number with no meaning. The
		// CEILING is the load-bearing one: nothing here charges for living
		// longer, so a long-lived genome strictly dominates and the gene would
		// ratchet to whatever it is allowed to reach. Fifty days is that limit
		// until age costs something real.
		add("maxAge", "ticks", Drift.MULT, 10000, 100000, true,
				g -> g.maxAge, (g, v) -> g.maxAge = (int) v);
		add("flying", "", Drift.NONE, 0, 1, true,
				g -> g.flying ? 1 : 0, (g, v) -> g.flying = v != 0);
		for (int i = 0; i < Genome.MARKER_DIMS; i++) {
			final int idx = i;
			add("m" + i, "marker", Drift.NUDGE, 0, 1, false,
					g -> g.markers[idx], (g, v) -> g.markers[idx] = v);
		}
		add("pred", "", Drift.ADD, 0, INF, false,
				g -> g.predatory, (g, v) -> g.predatory = v);
		add("xeno", "", Drift.ADD, 0, INF, false,
				g -> g.xenophobia, (g, v) -> g.xenophobia = v);
		add("greg", "", Drift.ADD, 0, INF, false,
				g -> g.gregariousness, (g, v) -> g.gregariousness = v);
		add("bold", "", Drift.ADD, 0, INF, false,
				g -> g.boldness, (g, v) -> g.boldness = v);
		add("greed", "value exponent", Drift.ADD, 0, Genome.GREED_MAX, false,
				g -> g.greed, (g, v) -> g.greed = v);
		add("det", "x incumbent", Drift.ADD, 1, Genome.DETERMINATION_MAX, false,
				g -> g.determination, (g, v) -> g.determination = v);
		// Life history — the r/K axis and evolvability, appended so older draws are
		// unshifted (a new gene only ever adds a draw at the end of the stream).
		add("reproF", "of glycogen", Drift.ADD, 0.3, 0.95, false,
				g -> g.reproFraction, (g, v) -> g.reproFraction = v);
		add("reproC", "of glycogen", Drift.ADD, 0.1, 0.9, false,
				g -> g.reproCostFraction, (g, v) -> g.reproCostFraction = v);
		add("mut", "per gene", Drift.ADD, Genome.MUT_FLOOR, Genome.MUT_MAX, false,
				g -> g.mutationRate, (g, v) -> g.mutationRate = v);
		add("inst", "forage drive", Drift.ADD, 0, 1, false,
				g -> g.instinct, (g, v) -> g.instinct = v);
		// How big a lineage builds its young. Bounded below where the 1px floor in
		// beginGrowth would flatten the gene out for every body in the world, and
		// above well short of 1: a child born its parents' size would be a body
		// bought entirely out of stored fat, which no amount of fat can cover.
		add("born", "of the adult body", Drift.ADD, 0.12, 0.6, false,
				g -> g.birthSize, (g, v) -> g.birthSize = v);
		// The drain's pace. Multiplicative over a fortyfold range, where an
		// additive step sized for the fast end would carry the slow end straight
		// through zero and out the other side.
		// The range sits around the host's mending pace (a point every 160
		// ticks, 0.00625): a lineage can drink at a sixth of that and be carried
		// for life, or at six times it and bleed a host out in a few days.
		// Nothing in it is free: at the fast end the host dies and the rider
		// dries out, at the slow end a rider lives on a thin trickle.
		add("drain", "host hp/tick", Drift.MULT, 0.001, 0.04, false,
				g -> g.drainRate, (g, v) -> g.drainRate = v);
		// How a lineage looks for what it cannot see: the spread of its explore
		// draw. Additive and floored AT zero: a dead straight searcher is a
		// strategy, not a degenerate case, and a multiplicative step could never
		// carry a lineage back off that bound once it reached it. (A leg gene
		// sat before this one until the body stopped holding headings.)
		add("cast", "radians", Drift.ADD, 0, Genome.SEARCH_CAST_MAX, false,
				g -> g.searchCast, (g, v) -> g.searchCast = v);
		// How a lineage stands the air: its comfort band, how much of its warmth
		// it makes, how much coat it wears. Appended, so every draw before them is
		// unshifted. The optimum drifts additively, since a degree is a degree
		// wherever the band sits; the band multiplicatively, being a magnitude;
		// the two shares additively and floored at zero, since a pure ectotherm
		// and a bare body are strategies and not degenerate cases.
		add("topt", "degrees C", Drift.ADD, Genome.THERMAL_OPT_MIN, Genome.THERMAL_OPT_MAX, false,
				g -> g.thermalOptimum, (g, v) -> g.thermalOptimum = v);
		add("tband", "degrees C", Drift.MULT, Genome.THERMAL_BAND_MIN, Genome.THERMAL_BAND_MAX, false,
				g -> g.thermalBreadth, (g, v) -> g.thermalBreadth = v);
		add("thermo", "", Drift.ADD, 0, 1, false,
				g -> g.thermogenesis, (g, v) -> g.thermogenesis = v);
		add("coat", "", Drift.ADD, 0, 1, false,
				g -> g.insulation, (g, v) -> g.insulation = v);
		// The form of a newborn's endowment: how much of it is a meal in the gut
		// and how much is glycogen. Additive over the whole unit range, both
		// corners reachable, because both corners are strategies that lose for
		// a reason the world can teach.
		add("milk", "of the endowment", Drift.ADD, 0, 1, false,
				g -> g.milk, (g, v) -> g.milk = v);
		// How much light the eye needs. A magnitude, so it drifts
		// multiplicatively, between a floor above zero (the law divides by it)
		// and a ceiling where even the open sky is dim. Appended, so every
		// draw before it is unshifted.
		add("dark", "share of the sky", Drift.MULT, Genome.NIGHT_EYE_MIN, Genome.NIGHT_EYE_MAX, false,
				g -> g.nightEye, (g, v) -> g.nightEye = v);
		// How many young a budder bears at once (Genome.litter). Appended.
		add("litter", "young", Drift.ADD, Genome.LITTER_MIN, Genome.LITTER_MAX, false,
				g -> g.litter, (g, v) -> g.litter = v);
		// How hard it walks, as a share of top speed (Genome.pace). Appended.
		// A magnitude, so it drifts multiplicatively. It drifted additively:
		// a step was as large as the mutation rate itself (0.17 to 0.33 in
		// the born bodies of the demo world) against a founder pace of 0.1 to
		// 0.5, so a slow line threw a share of each litter onto the floor --
		// and a body at the floor does not walk at all (the walk asks for a
		// pace above 0.02). On seeds 7, 3 and 11, 30 minutes each, 6 to 7% of
		// born grazers, up to 11% of born hunters and up to 36% of born
		// scavengers sat at the floor, and none of them grew up.
		add("pace", "of top speed", Drift.MULT, 0.02, 1, false,
				g -> g.pace, (g, v) -> g.pace = v);
	}

	/** Clamps {@code v} into the declared bounds of the gene named {@code key},
	 *  so a DERIVED starting value cannot be seeded outside the range drift is
	 *  allowed to reach. An unknown key passes the value through. */
	public static double clampTo(String key, double v) {
		for (Gene g : GENES) {
			if (g.key.equals(key)) {
				return Math.max(g.lo, Math.min(g.hi, v));
			}
		}
		return v;
	}

	/** The genes, in declaration (and mutation-draw) order. */
	public static List<Gene> genes() {
		return GENES;
	}

	/**
	 * The chance that one colour channel moves at a birth: set so the colour
	 * as a whole changes about as often as the mind does.
	 *
	 * <p>The mind is rewritten line by line: each of its L lines takes a hit
	 * with probability {@code rate}, and a line is inserted or deleted with
	 * {@code 1.5 * rate} each ({@link Brain#mutate}). So a birth leaves the
	 * program unchanged with probability {@code (1-rate)^L (1-1.5 rate)^2}.
	 * The colour has {@link Genome#MARKER_DIMS} channels; each moves with the
	 * chance q that leaves all of them unchanged with that same probability.
	 *
	 * <p>When the channel moved with {@code rate} alone, a 27-line herbivore
	 * changed its mind at 78% of births and its colour at 16%. After 100
	 * generations two random herbivores shared 4% of their program, while
	 * all of them were still one grey cloud (0.09 from grey, every one
	 * "ashen"). Colour was meant to show how far a line had gone, and it
	 * showed a fifth of it. The step a channel takes ({@link #NUDGE_STEP})
	 * is unchanged; only how often it is taken.
	 *
	 * <p>A genome without a program (the network substrate, or none) is
	 * counted at {@link #REF_PROGRAM_LINES}. The draw count is unchanged:
	 * one coin per channel, and one step draw if it moves.
	 */
	public static double nudgeChance(Genome g, double rate) {
		if (rate <= 0) {
			return 0;
		}
		double r = Math.min(1, rate);
		int lines = g.brain != null ? g.brain.length() : REF_PROGRAM_LINES;
		double keep = Math.pow(1 - r, lines) * Math.pow(Math.max(0, 1 - 1.5 * r), 2);
		return 1 - Math.pow(keep, 1.0 / Genome.MARKER_DIMS);
	}

	/** The program length a genome without one is counted at in
	 *  {@link #nudgeChance}: the median of the live herbivores and hunters,
	 *  measured at 27 lines (25 to 30). */
	public static final int REF_PROGRAM_LINES = 27;

	/**
	 * Mutates every gene of {@code g} in place, drawing one seeded random per
	 * drifting gene in declaration order. The single point where a genome's
	 * magnitudes move; the drift mode and bounds come from the gene, never the
	 * call site.
	 */
	public static void mutate(Genome g, double rate) {
		for (Gene gene : GENES) {
			switch (gene.drift) {
			case MULT -> gene.set(g, gene.get(g) * (1 + jitter(rate)));
			case ADD -> gene.set(g, gene.get(g) + jitter(rate));
			case NUDGE -> {
				if (Utils.random() < nudgeChance(g, rate)) {
					gene.set(g, gene.get(g) + (Utils.random() * 2 - 1) * NUDGE_STEP);
				}
			}
			case NONE -> { /* inherited exactly: no draw, no change */ }
			}
		}
	}

	/**
	 * Per-gene crossover of two parents into {@code child}, drawing one coin per
	 * drifting gene. A {@link Drift#NONE} gene is taken from {@code a} without a
	 * draw — locomotion is a fact about a lineage, and a pair shares it. Does not
	 * mutate; the caller does, so crossover-then-mutate stays one decision.
	 */
	public static void crossover(Genome child, Genome a, Genome b) {
		for (Gene gene : GENES) {
			if (gene.drift == Drift.NONE) {
				gene.set(child, gene.get(a));
			} else {
				gene.set(child, Utils.random() < 0.5 ? gene.get(a) : gene.get(b));
			}
		}
	}

	/** The genome as a flat vector in schema order — for gradient sweeps and
	 *  mechanical perturbation, where naming a gene is exactly what the caller
	 *  wants to avoid. */
	public static double[] values(Genome g) {
		double[] v = new double[GENES.size()];
		for (int i = 0; i < v.length; i++) {
			v[i] = GENES.get(i).get(g);
		}
		return v;
	}

	/** Writes a schema-order vector back onto a genome, clamping each gene into
	 *  its bounds. The inverse of {@link #values(Genome)}. */
	public static void apply(Genome g, double[] v) {
		int n = Math.min(v.length, GENES.size());
		for (int i = 0; i < n; i++) {
			GENES.get(i).set(g, v[i]);
		}
	}

	private static double jitter(double rate) {
		return (Utils.random() * 2 - 1) * rate;
	}

	private GeneSchema() {
	}
}
