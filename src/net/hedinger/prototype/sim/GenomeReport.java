package net.hedinger.prototype.sim;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.hedinger.prototype.entities.Brain;
import net.hedinger.prototype.entities.AgentIO;
import net.hedinger.prototype.entities.GeneSchema;
import net.hedinger.prototype.entities.Genome;
import net.hedinger.prototype.entities.GenomeCodec;

/**
 * A plain-text report on saved genomes ({@code .genome} files, as the
 * inspector's save button writes them), for the genome skill to read:
 * <pre>java -cp engine/build/classes/java/main net.hedinger.prototype.sim.GenomeReport a.genome [b.genome ...]</pre>
 *
 * <p>For each file: the clade and strategy, every numeric gene against the
 * spread its clade's founders draw from (so "how far from the founder" has
 * an answer, though no one founder is on record), the colour's distance from
 * founder grey, which seed program the mind descends from and how much of it
 * is left, and the mind disassembled. Given several files in order (a line
 * of descent, oldest first), it also lists what changed from each to the next.
 *
 * <p>Founders are random within ranges ({@link Worlds#founderGenome}), so a
 * gene is compared with {@value #SAMPLES} founder draws of the same clade:
 * inside the middle 95% is founder-like, outside it is a change selection or
 * drift has made, beyond every draw is a place no founder starts.
 */
public final class GenomeReport {

	private static final int SAMPLES = 2000;

	private GenomeReport() {
	}

	public static void main(String[] args) throws Exception {
		// The disassembly prints "≠" and "≤": UTF-8 whatever the platform says.
		System.setOut(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true,
				java.nio.charset.StandardCharsets.UTF_8));
		if (args.length == 0) {
			System.out.println("usage: GenomeReport <file.genome> [more files, oldest first]");
			return;
		}
		List<Genome> all = new ArrayList<>();
		for (String a : args) {
			Genome g = GenomeCodec.decode(Files.readString(Path.of(a)).trim());
			all.add(g);
			report(a, g);
		}
		for (int i = 1; i < all.size(); i++) {
			drift(args[i - 1], all.get(i - 1), args[i], all.get(i));
		}
	}

	private static void report(String name, Genome g) {
		System.out.println("== " + name);
		System.out.printf("clade %s · %s · mutation rate %.3f%n", g.clade.wireName(),
				g.isSexual() ? "sexual" : "asexual", g.mutationRate);

		// Every gene against its clade's founder spread.
		List<Genome> founders = new ArrayList<>();
		for (int i = 0; i < SAMPLES; i++) {
			founders.add(Worlds.founderGenome(g.clade));
		}
		System.out.println("-- genes (value | founder p2.5 / median / p97.5 | verdict)");
		for (GeneSchema.Gene gene : GeneSchema.genes()) {
			if (gene.key.matches("m[0-9]")) {
				continue; // the colour has its own line below
			}
			double v = gene.get(g);
			double[] f = new double[SAMPLES];
			for (int i = 0; i < SAMPLES; i++) {
				f[i] = gene.get(founders.get(i));
			}
			Arrays.sort(f);
			double lo = f[(int) (SAMPLES * 0.025)], mid = f[SAMPLES / 2], hi = f[(int) (SAMPLES * 0.975)];
			String verdict;
			// Past the founders by more than rounding (0.05% of the edge).
			double slack = 5e-4 * Math.max(Math.abs(f[0]), Math.abs(f[SAMPLES - 1]));
			if (v < f[0] - slack || v > f[SAMPLES - 1] + slack) {
				// How far past the founders, as a share of where they reach.
				double edge = v < f[0] ? f[0] : f[SAMPLES - 1];
				double scale = Math.max(Math.abs(edge), 1e-9);
				verdict = String.format("beyond all founders (%+.1f%%)", 100 * (v - edge) / scale);
			} else {
				verdict = v < lo ? "low" : v > hi ? "high" : lo == hi ? "as founded" : "founder-like";
			}
			System.out.printf("%-20s %10.4f | %10.4f / %10.4f / %10.4f | %s%n", gene.key, v, lo, mid, hi, verdict);
		}

		double grey = 0;
		for (double m : g.markers) {
			grey += (m - Worlds.FOUNDER_GREY) * (m - Worlds.FOUNDER_GREY);
		}
		System.out.printf("-- colour %.3f %.3f %.3f · distance from founder grey %.3f · mate reach %.3f%n",
				g.markers[0], g.markers[1], g.markers[2], Math.sqrt(grey), g.mateReach());

		if (g.brain == null) {
			System.out.println("-- mind " + (g.mlp != null ? "network (weights, no program to list)" : "none"));
			return;
		}
		String[] lines = g.brain.disassemble(AgentIO.SENSOR_NAMES, AgentIO.ACT_NAMES);
		String[][] seeds = {
				Worlds.starterBrain().disassemble(AgentIO.SENSOR_NAMES, AgentIO.ACT_NAMES),
				Worlds.hunterBrain().disassemble(AgentIO.SENSOR_NAMES, AgentIO.ACT_NAMES),
				Worlds.hitchhikerBrain().disassemble(AgentIO.SENSOR_NAMES, AgentIO.ACT_NAMES) };
		String[] seedNames = { "forager", "hunter", "hitch-hiker" };
		int best = 0, bestKept = -1;
		for (int i = 0; i < seeds.length; i++) {
			int kept = lcs(seeds[i], lines);
			if (kept > bestKept) {
				bestKept = kept;
				best = i;
			}
		}
		System.out.printf("-- mind program · %d lines (max %d) · nearest seed %s: %d of its %d lines kept in order%s%n",
				lines.length, Brain.MAX_LEN, seedNames[best], bestKept, seeds[best].length,
				g.clade == Genome.Clade.PARASITE ? " (a parasite founder starts all random)" : "");
		for (String line : lines) {
			System.out.println(line); // numbered by the disassembler
		}
	}

	/** What changed from one saved genome to the next in a line of descent. */
	private static void drift(String an, Genome a, String bn, Genome b) {
		System.out.println("== drift " + an + " -> " + bn);
		for (GeneSchema.Gene gene : GeneSchema.genes()) {
			double va = gene.get(a), vb = gene.get(b);
			if (va != vb) {
				System.out.printf("%-20s %10.4f -> %10.4f%n", gene.key, va, vb);
			}
		}
		if (a.brain != null && b.brain != null) {
			String[] la = a.brain.disassemble(AgentIO.SENSOR_NAMES, AgentIO.ACT_NAMES);
			String[] lb = b.brain.disassemble(AgentIO.SENSOR_NAMES, AgentIO.ACT_NAMES);
			System.out.printf("mind: %d -> %d lines, %d kept in order%n", la.length, lb.length, lcs(la, lb));
		}
	}

	/** Longest common subsequence of two listings: lines kept, in order. */
	private static int lcs(String[] x, String[] y) {
		int[][] t = new int[x.length + 1][y.length + 1];
		for (int i = 1; i <= x.length; i++) {
			for (int j = 1; j <= y.length; j++) {
				t[i][j] = x[i - 1].equals(y[j - 1]) ? t[i - 1][j - 1] + 1 : Math.max(t[i - 1][j], t[i][j - 1]);
			}
		}
		return t[x.length][y.length];
	}
}
