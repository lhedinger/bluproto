package net.hedinger.prototype.sim;

import net.hedinger.prototype.engine.Flora;
import net.hedinger.prototype.engine.GroundTextures;
import net.hedinger.prototype.engine.Perf;
import net.hedinger.prototype.engine.StopWatch;
import net.hedinger.prototype.engine.Tile;
import net.hedinger.prototype.engine.Utils;
import net.hedinger.prototype.engine.World;
import net.hedinger.prototype.entities.Item;
import net.hedinger.prototype.simtest.TestNPC;

/**
 * Deterministic world factories for headless hosting: seed in, living world
 * out. The demo world the web server serves is a living, evolving ecosystem —
 * a fertile grassland grazed by breeding herbivores, hunted by predators, kept
 * inside sane population bounds by a {@link WorldSteward} so a public,
 * always-on world never dies out or swarms.
 *
 * <p>Uses {@code TestNPC} fixtures for the population — deliberately: the
 * roadmap retires the legacy bestiary in favour of genome-driven species, and
 * the fixtures are today's cleanest bodies. When real species graduate out of
 * the fixture package, this factory swaps them in.
 */
public final class Worlds {

	private Worlds() {
	}


	/** One founder minded genome: random dispositions, markers and body inside the
	 *  sane size band, and the hand-written {@link #starterBrain()} — a minimal
	 *  forager that mutation and survivor-seeding then refine. A fully-random brain
	 *  was tried first (Phase 3/4): it never stumbled onto feeding, so selection had
	 *  no gradient to climb. Seeding a viable-but-crude brain gives evolution a
	 *  foothold to improve from, while every other gene stays random. */
	/**
	 * One founder body and mind: random dispositions, markers and a body inside
	 * the sane size band, and the {@link #starterBrain() forager} at a drawn pace.
	 *
	 * <p>Every third founder used to be a {@link #hitchhikerBrain() hitch-hiker},
	 * so both strategies were in the world from the first tick. The hitch-hiker
	 * seed never drank: it has no drink intent, so a third of every grazer,
	 * scavenger and parasite cohort could only find water by riding to it, and
	 * died of thirst when the ride did not go there. Riding is still in the
	 * instruction set and the body, for a lineage to find.
	 *
	 * <p>Programs only, for now. The MLP substrate is still in the code and still
	 * runs behind the same seam ({@code Genome.mlp}), but the world no longer
	 * seeds it: a network drives all fourteen actuators from raw weights every
	 * tick, so a founder sprays pheromone, grabs and latches by arithmetic
	 * accident, and its policy cannot be read in the inspector. The program
	 * cohort is the one being watched, so it is the one being seeded.
	 */
	static net.hedinger.prototype.entities.Genome mindedGenome() {
		net.hedinger.prototype.entities.Genome g = net.hedinger.prototype.entities.Genome.random();
		// The whole legal size range (it was 5..17): room for grazer and hunter builds.
		g.size = net.hedinger.prototype.entities.Genome.SIZE_MIN + Utils.random()
				* (net.hedinger.prototype.entities.Genome.SIZE_MAX - net.hedinger.prototype.entities.Genome.SIZE_MIN);
		g.speed = 0.04 + Utils.random() * 0.03;
		g.metabolism = 0.02;
		// The walking pace is a gene, drawn in Genome.random (Genome.pace).
		g.brain = starterBrain();
		return g;
	}

	/**
	 * A minimal hand-written forager brain — the warm seed the minded cohort starts
	 * from, so it survives long enough for selection to have something to work on.
	 *
	 * <p>It is written as <b>intents</b>, and that is what makes it short. The whole
	 * of its living is one actuator: {@code A_SEEK = forage} sends it looking for
	 * grass, walks it there at a cheap pace, and grazes when it arrives — steering,
	 * searching, throttle and eating, from one instruction. When something bigger
	 * comes close the same slot flips to {@code -threat} and the identical machinery
	 * runs it away flat out. It breeds when it can afford to.
	 *
	 * <p>Nine instructions where the motor-level version needed fourteen, and under
	 * one-instruction-per-tick that is not a tidiness win: it is a third off the
	 * lineage's reaction time. That is the trade intents exist to offer — see
	 * {@link net.hedinger.prototype.entities.AgentIO#A_SEEK}.
	 *
	 * <p>Still crude on purpose. Mutation and survivor-seeding are meant to sharpen
	 * it — a better threat threshold, hunting, using the waypoint it never marks —
	 * which is the whole experiment.
	 */
	public static net.hedinger.prototype.entities.Brain starterBrain() {
		final int SET = net.hedinger.prototype.entities.Brain.SET;
		final int SENSE = net.hedinger.prototype.entities.Brain.SENSE;
		final int WRITE = net.hedinger.prototype.entities.Brain.WRITE;
		final int GT = net.hedinger.prototype.entities.Brain.GT;
		final int SKIPZ = net.hedinger.prototype.entities.Brain.SKIPZ;
		final int SEEKWATER = net.hedinger.prototype.entities.Brain.SEEKWATER;
		int[][] code = {
				{ SET, 1, 6, 0 }, // r1 = 0.1 (const[6]) -- the forage intent
				{ SET, 8, 9, 0 }, // r8 = 1.0 (const[9]) -- drink to full; SEEKWATER's tolerance makes it "from the drink onset"
				{ SENSE, 2, net.hedinger.prototype.entities.AgentIO.S_THREAT_PROX, 0 },
				{ SET, 3, 7, 0 }, // r3 = 0.25 (const[7]) threat threshold
				{ GT, 4, 2, 3 }, // r4 = something bigger is close?
				{ SKIPZ, 4, 0, 0 }, // nothing near -> keep foraging
				{ SET, 1, 1, 0 }, // r1 = -1 (const[1]) -- flee the threat
				{ SKIPZ, 4, 0, 0 }, // ...and only then
				{ SET, 8, 1, 0 }, // r8 = -1 (const[1]) -- no thirst outranks a threat
				// The drink reflex: one intent. Under the line in r8 it steers to
				// water and leaves r9 = 0, which skips the seek write below; over
				// it, r9 = 1 and the forage (or flee) intent is written as before.
				{ SEEKWATER, 9, 8, 0 },
				{ SKIPZ, 9, 0, 0 }, // drinking -> keep the water seek
				{ WRITE, net.hedinger.prototype.entities.AgentIO.A_SEEK, 1, 0 }, // where, and what to do there
				{ SET, 6, 9, 0 }, // r6 = 1.0 (const[9])
				{ WRITE, net.hedinger.prototype.entities.AgentIO.A_MATE, 6, 0 }, // breed when well-fed
		};
		return new net.hedinger.prototype.entities.Brain(code);
	}

	/**
	 * A founder hunter's pace, in tiles per tick: drawn above the herd's rather
	 * than from the cohort's shared 0.04..0.07 band. A hunter slower than its
	 * prey cannot hunt at any throttle -- the founder recipe drew 0.041 against a
	 * herd at 0.05 and landed no kills in six thousand ticks where the same
	 * hunter at 0.052 landed six -- and the live herd has already evolved to
	 * 0.055..0.062, so the band starts above its fastest grazer. Whether a
	 * lineage stays faster than the herd is the arms race
	 * selection runs from here; a founder only has to start on the right side
	 * of it.
	 */
	@net.hedinger.prototype.engine.Unit("tiles/tick")
	public static final double HUNTER_SPEED_LO = 0.065, HUNTER_SPEED_HI = 0.085;


	/**
	 * Sets what a founder asks per child, and the line it banks to before it
	 * will: the price is what raising that child actually costs (see
	 * {@link net.hedinger.prototype.simtest.TestNPC#childhoodCost}), as a
	 * fraction of the founder's own glycogen, and the line sits far enough above
	 * the price that paying it leaves the parent above the exhaustion floor
	 * rather than collapsed the moment it has a newborn beside it.
	 *
	 * <p>This replaces a pair of per-clade constants. Hunters had their own
	 * price (0.8 of glycogen against a cohort that drew 0.35..0.65) because a
	 * hunter's child born on the cohort draw starved -- nine of nine died in
	 * the live world -- and the number was arrived at by measuring that
	 * childhood and rounding. Measuring the childhood is the part worth
	 * keeping, so it is done here from the body's own arithmetic, for every
	 * clade, and no clade needs a number of its own. Both remain genes and
	 * drift from the first birth; this only says where a lineage starts.
	 *
	 * <p>Public because the price is read off the BODY: anything that changes
	 * a founder's size after {@link #founderGenome} has priced it is holding a
	 * price for a body it no longer has, and has to re-price.
	 */
	public static net.hedinger.prototype.entities.Genome pricedFounder(
			net.hedinger.prototype.entities.Genome g) {
		double cap = net.hedinger.prototype.entities.NPC.GLYCOGEN_PER_MASS * g.size
				/ net.hedinger.prototype.entities.NPC.REF_SIZE;
		double price = net.hedinger.prototype.simtest.TestNPC.endowmentCost(
				g.size, g) / cap;
		g.reproCostFraction = net.hedinger.prototype.entities.GeneSchema.clampTo("reproC", price);
		g.reproFraction = net.hedinger.prototype.entities.GeneSchema.clampTo("reproF",
				g.reproCostFraction + 2 * net.hedinger.prototype.entities.NPC.EXHAUSTION);
		// The litter was drawn against the unpriced endowment; held to what the
		// priced one can pay for, so no founder carries a litter it can never bear.
		g.litter = Math.min(g.litter, net.hedinger.prototype.entities.Genome.affordableLitter(g));
		return g;
	}

	/** Makes {@code g} a founder hunter: the hunter seed for a mind and a
	 *  hunter's pace for a body. What it charges per child is priced from the
	 *  childhood like every other clade's ({@link #pricedFounder}). The clade
	 *  is the caller's to set. */
	static net.hedinger.prototype.entities.Genome hunterFounder(net.hedinger.prototype.entities.Genome g) {
		g.brain = hunterBrain();
		g.speed = HUNTER_SPEED_LO + Utils.random() * (HUNTER_SPEED_HI - HUNTER_SPEED_LO);
		net.hedinger.prototype.entities.Genome.spreadHunterSight(g); // a hunter sees twice as far
		return g;
	}

	/**
	 * The hunter's seed: the {@link #starterBrain() starter}, unchanged. It was
	 * the starter plus a chase -- sense prey, skip if there is none, raise the
	 * throttle to 1.0 -- because a hunter ambling after quarry never caught
	 * any. Speed is the body's now: it runs flat out after living quarry in
	 * sight by itself and walks at its pace gene otherwise, so the chase lines
	 * have nothing left to do. The forage intent is all a hunter needs, since
	 * a hunter's forage is its quarry.
	 */
	public static net.hedinger.prototype.entities.Brain hunterBrain() {
		return starterBrain();
	}

	/**
	 * A hitch-hiker: the forager's mirror image. Where the forager turns AWAY from
	 * anything bigger than itself, this one turns TOWARDS it and clings on — the
	 * same two sensors, read with the opposite sign.
	 *
	 * <p>Riding is a real strategy rather than a novelty. A voluntary passenger
	 * pays half metabolism, pays nothing at all for movement (the host covers the
	 * ground, and a load is billed to whoever is carrying it), and is not frozen —
	 * it keeps grazing and breeding while aboard. The catch is that "bigger than
	 * me" includes predators, so a hitch-hiker courts exactly the creatures most
	 * likely to eat it, and it feeds only from whatever tile its host happens to
	 * be standing on.
	 *
	 * <p>Boarding needs contact: {@code attachTo} refuses a host further away than
	 * the two bodies touching, which is why this steers toward its target instead
	 * of merely holding the actuator down and hoping.
	 *
	 * <p>Note that a juvenile is 35% of its adult size, so a young hitch-hiker's
	 * own parent counts as "bigger" — a lineage running this brain will be seen
	 * riding its mothers until it grows out of them.
	 */
	public static net.hedinger.prototype.entities.Brain hitchhikerBrain() {
		final int ADD = net.hedinger.prototype.entities.Brain.ADD;
		final int SET = net.hedinger.prototype.entities.Brain.SET;
		final int SENSE = net.hedinger.prototype.entities.Brain.SENSE;
		final int WRITE = net.hedinger.prototype.entities.Brain.WRITE;
		final int GT = net.hedinger.prototype.entities.Brain.GT;
		final int MOV = net.hedinger.prototype.entities.Brain.MOV;
		final int SKIPZ = net.hedinger.prototype.entities.Brain.SKIPZ;
		int[][] code = {
				// Seek the BIGGER channel: 4+4+4 = 12 from the const pool names it
				// (SEEK_BIGGER sits past water on the scale). It used to read the
				// threat channel, which meant "bigger" then; a threat is now what
				// would bite, and a lift is simply something bigger.
				{ SET, 1, 11, 0 }, // r1 = 4 (const[11])
				{ ADD, 1, 1, 1 }, // r1 = 8
				{ SET, 2, 11, 0 }, // r2 = 4
				{ ADD, 1, 1, 2 }, // r1 = 12 -- seek what is bigger, i.e.
				{ WRITE, net.hedinger.prototype.entities.AgentIO.A_SEEK, 1, 0 }, // ...ride what's bigger
				{ WRITE, net.hedinger.prototype.entities.AgentIO.A_THROTTLE, 1, 0 }, // chase it down
				{ WRITE, net.hedinger.prototype.entities.AgentIO.A_EAT, 1, 0 }, // graze, aboard or not:
				{ WRITE, net.hedinger.prototype.entities.AgentIO.A_MATE, 1, 0 }, // a seek-threat doesn't feed you
				{ SENSE, 2, net.hedinger.prototype.entities.AgentIO.S_BIGGER_PROX, 0 }, // r2 = how close
				{ SET, 3, 7, 0 }, // r3 = 0.25 (const[7]) boarding threshold
				{ GT, 4, 2, 3 }, // r4 = something bigger is within reach?
				{ WRITE, net.hedinger.prototype.entities.AgentIO.A_ATTACH, 4, 0 }, // cling; 0 lets go
		};
		return new net.hedinger.prototype.entities.Brain(code);
	}

	/**
	 * A founder-recipe genome for a reseed of {@code clade}: exactly what the world
	 * seeds a minded cohort with at tick zero -- random dispositions and markers, a
	 * body inside the sane band, and one of the hand-written starter programs. A
	 * hunter always gets the {@link #hunterBrain() hunter seed} -- the forager
	 * program at full throttle, never the hitch-hiker, which closes on what is
	 * BIGGER than it, the wrong end of every encounter for a hunter; the rest
	 * draw forager or hitch-hiker in the founding cohort's proportion.
	 *
	 * <p>A reseed used to descend from the clade's champion -- its oldest living
	 * body -- with a founder as a fifth of the mix. Longevity was the fitness, and
	 * it selected for the wrong thing. The longest-lived hunter on the live world
	 * was one whose mate instruction had mutated away: it never paid for a child,
	 * so it never died of the cost, so it outlived every hunter that bred, and the
	 * steward cloned it into six of the nine hunters standing. A reseed is now a
	 * founder every time. What persists in a clade is whatever breeds, because
	 * breeding is the only way left for a genome to outlast the body carrying it;
	 * the steward keeps the niche occupied and takes no view on who deserves to.
	 */
	public static net.hedinger.prototype.entities.Genome founderGenome(
			net.hedinger.prototype.entities.Genome.Clade clade) {
		net.hedinger.prototype.entities.Genome g;
		if (clade == net.hedinger.prototype.entities.Genome.Clade.PREDATOR) {
			g = pricedFounder(hunterFounder(mindedGenome()));
		} else {
			g = pricedFounder(mindedGenome());
		}
		g.clade = clade;
		if (clade == net.hedinger.prototype.entities.Genome.Clade.PARASITE) {
			// A parasite starts from no idea at all: every line random, at the
			// length a padded seed has, so it begins as long as its neighbours
			// and has to find its living by selection from nothing.
			g.brain = net.hedinger.prototype.entities.Brain.random(2 * g.brain.length());
		} else {
			g.brain = padded(g.brain);
		}
		if (net.hedinger.prototype.simtest.TestNPC.v2(clade)) {
			// The v2 trial: a blank mind, every line a NOP, so every act is left to
			// the body's reflexes and selection finds any override from nothing.
			g.brain = new net.hedinger.prototype.entities.Brain(new int[g.brain.length()][4]);
		}
		java.util.Arrays.fill(g.markers, FOUNDER_GREY);
		return g;
	}

	/**
	 * The colour every founder starts in, each marker channel at 0.5: grey,
	 * the same for every clade and every reseed. A colour is a lineage's
	 * distance from where it began, so a coloured creature is one whose line
	 * has bred for a long time, and a grey one is new, or has stayed close to
	 * the steward's stock. Founders used to draw their markers at random,
	 * which named a reseed a species before it had done anything.
	 */
	public static final double FOUNDER_GREY = 0.5;

	/**
	 * A seed program followed by as many random lines as it has: the working
	 * lines are the seed's, in its order and in one block, and each pad is a
	 * whole random instruction, opcode and operands alike, as {@link
	 * net.hedinger.prototype.entities.Brain#randomInstruction} draws one.
	 *
	 * <p>Founders are noisy seeding, and this is noise put where selection can
	 * use it. The pads were inert NOPs with random operands: room to mutate
	 * in, but every founder of a seed ran the same program, so a reseed began
	 * with no variation in behaviour at all. A random pad runs: it may read a
	 * sensor into a register, write an actuator, or skip the line after it, so
	 * no two founders behave quite alike. That some founders are unviable is
	 * accepted -- the steward reseeds a clade that falls below its floor, and
	 * what persists is whatever breeds.
	 *
	 * <p>The pads sit after the seed, not between its lines. Interleaved, a pad
	 * landed between a test and the skip that reads it, or between a register
	 * the seed sets and the line that uses it, and half the herd's founders
	 * could not feed: of 2000 grazer founders, hungry with food in view and no
	 * threat, 49% sought it, 16% fled a threat that was not there and 18% sought
	 * nothing; on the live world a restock's searching grazers stood at hunger
	 * 1.0 in full grass. The seed sets every register it reads at the top of a
	 * pass, so a block of pads after it can change a register only between
	 * passes, and a pad's skip can only jump a pad or the seed's first line.
	 * In one block, 93% forage, and 96% flee a threat in sight (57% before).
	 * What still breaks a founder is a pad that writes an actuator.
	 *
	 * <p>Before random pads, run to ten generations on three seeds, NOP-padded
	 * lineages carried more lines with opcodes no seed uses on five clade-seed
	 * pairs of six, and every guild stayed alive.
	 *
	 * <p>Length is not free, and the padding pays for it like any other line: a
	 * longer brain reacts slower at a fixed budget of instructions per tick, and
	 * holds more targets at once. Selection can shed it -- a deletion is as
	 * likely as an insertion.
	 */
	public static net.hedinger.prototype.entities.Brain padded(net.hedinger.prototype.entities.Brain b) {
		if (b == null) {
			return null;
		}
		int[][] code = b.code();
		java.util.List<int[]> out = new java.util.ArrayList<int[]>(code.length * 2);
		java.util.List<int[]> pads = new java.util.ArrayList<int[]>(code.length);
		for (int[] ins : code) {
			out.add(ins.clone());
			pads.add(net.hedinger.prototype.entities.Brain.randomInstruction());
		}
		out.addAll(pads);
		return new net.hedinger.prototype.entities.Brain(out.toArray(new int[0][]));
	}

	/**
	 * How far from its food a founding group of body-eaters lands: within a
	 * founder's sight of a living grazer, so a hunter, a scavenger or a parasite
	 * begins where its living is and not wherever the map happened to be
	 * walkable. The herd anchors on pasture for the same reason, and has since
	 * seeding landed in clusters; the three clades that eat the herd anchored on
	 * any open ground, and so did every reseed of them. Measured at tick one on
	 * four seeds: founder hunters 38..98 tiles from the nearest grazer, with
	 * 4..16 tiles of sight, and 28% of them never ate. A reseed is a founder
	 * every time, so nothing a lineage learned about finding the herd ever
	 * reached the next one -- the placement had to be the world's to fix.
	 */
	@net.hedinger.prototype.engine.Unit("tiles")
	public static final double FOOD_REACH = 8.0;

	/**
	 * Founds {@code count} bodies of {@code clade} on level {@code z}, in whole
	 * kin groups of {@link WorldSteward#RESEED_GROUP} -- rounded up, so a count
	 * that is not a multiple of the group still lands complete groups. Returns
	 * how many landed.
	 */
	public static int found(World w, net.hedinger.prototype.entities.Genome.Clade clade, int z,
			int count) {
		int groups = (count + WorldSteward.RESEED_GROUP - 1) / WorldSteward.RESEED_GROUP;
		for (int i = 0; i < groups; i++) {
			foundGroup(w, clade, z);
		}
		return groups * WorldSteward.RESEED_GROUP;
	}

	/**
	 * One kin group of {@code clade}, the one way anything is ever put into the
	 * world: a {@link #founderGenome founder recipe} drawn once, and
	 * {@link WorldSteward#RESEED_GROUP} bodies that are each a small mutation of
	 * it, landed together within {@link #SEED_CLUSTER_RADIUS} of an anchor
	 * {@link #anchorFor placed by its food}. Kin because a group of unrelated
	 * founders is five strangers who cannot breed with each other; a founder's
	 * markers are drawn at random, and a mate has to be alike. Together because
	 * a body of any clade lives on what is near it, and a sexual lineage on who
	 * is.
	 *
	 * <p>The world at tick zero and a steward reseed come through here alike.
	 * They used to be three recipes -- species pools with a hand-picked body
	 * and every disposition at its default, a random minded genome, and the
	 * same genome priced for its young -- the first two at founding and the
	 * third ever after, each patched where the cohort under the microscope
	 * needed it. One recipe means a founding is what the warden would have put
	 * there, and the warden puts back what was founded.
	 *
	 * <p>Each body arrives grown, with the glycogen to make a living
	 * ({@code TestNPC.FOUNDER_FRACTION}) and no fat: the fat it breeds from is
	 * fat it has to win, so what a founder leaves behind is what it could
	 * earn. Founders used to land with a full fat store, enough to bud about
	 * ten young of the median size without eating; measured over 75 world days
	 * on three seeds, 64% of founder hunters' offspring came from founders
	 * that never made a kill, and 97% of the young they flooded the world
	 * with died before growing up. A founder is also signed into the birth
	 * registry as one: no parents,
	 * generation zero, the tick it landed. A founder used to write nothing,
	 * which made a reseed indistinguishable from a record that had aged out --
	 * and "did this line breed, or did the warden keep putting it back" is the
	 * one question the lineage diagram exists to answer.
	 */
	public static void foundGroup(World w, net.hedinger.prototype.entities.Genome.Clade clade, int z) {
		// Never onto a drop, on any level. Underground a pit is bottomless and a
		// body seeded into one is wasted; on the surface a hole only moves it a
		// level down -- but away from the food it was placed by, which is the
		// whole of the placement. Measured on seed 11: whole scavenger groups
		// anchored on a grazer that fell through at tick one.
		boolean avoidDrops = true;
		double[] anchor = anchorFor(w, clade, z);
		net.hedinger.prototype.entities.Genome founder = founderGenome(clade);
		for (int i = 0; i < WorldSteward.RESEED_GROUP; i++) {
			double[] p = spotNear(w, anchor[0], anchor[1], z, avoidDrops);
			if (p == null) {
				p = anchor; // nothing walkable within reach of the anchor: pile on it
			}
			net.hedinger.prototype.entities.Genome g =
					net.hedinger.prototype.entities.Genome.child(founder, KIN_RATE);
			// A colour moves at a birth by its own step (GeneSchema.NUDGE_STEP),
			// larger than KIN_RATE and, since the colour changes as often as the
			// mind does, at about a quarter of births per channel: two siblings
			// came out 0.063 apart on one axis, out of each other's kin. They are
			// held within KIN_RATE of the recipe, as this group's promise says.
			for (int m = 0; m < g.markers.length; m++) {
				g.markers[m] = Math.max(founder.markers[m] - KIN_RATE,
						Math.min(founder.markers[m] + KIN_RATE, g.markers[m]));
			}
			TestNPC body = switch (clade) {
			case HERBIVORE -> TestNPC.mindedForager(p[0], p[1], z, g);
			case PREDATOR -> TestNPC.mindedPredator(p[0], p[1], z, g);
			case SCAVENGER -> TestNPC.mindedScavenger(p[0], p[1], z, g);
			case PARASITE -> TestNPC.mindedParasite(p[0], p[1], z, g);
			};
			w.spawnEntity(body.grown()); // no fat: it has to win the fat it breeds from
			if (body.getID() != net.hedinger.prototype.engine.Entity.NO_ID && body.getGenome() != null) {
				w.recordBirth(body.getID(), -1, -1, 0,
						net.hedinger.prototype.entities.Species.of(body.getGenome()).key());
			}
		}
	}

	/**
	 * Where a founding group of {@code clade} lands on level {@code z}: a grazer
	 * on the richest pasture of a handful of probes (underground, on any cave
	 * floor), and anything that eats bodies within {@link #FOOD_REACH} of a
	 * living grazer on that level -- or where a grazer would land, when there
	 * is none to be near. The warden only restores a body-eater into a world
	 * that can feed it, so that last case is a founding order's, not a reseed's.
	 */
	static double[] anchorFor(World w, net.hedinger.prototype.entities.Genome.Clade clade, int z) {
		if (clade != net.hedinger.prototype.entities.Genome.Clade.HERBIVORE) {
			double[] p = nearFood(w, z);
			if (p != null) {
				return p;
			}
		}
		return z == SURFACE_Z ? pastureSpot(w) : caveSpot(w, z);
	}

	/** A walkable spot within {@link #FOOD_REACH} of a living grazer on level
	 *  {@code z} -- the grazer's own spot when a fair number of tries finds
	 *  none -- or null when the level has no grazer on it. */
	private static double[] nearFood(World w, int z) {
		java.util.List<TestNPC> herd = new java.util.ArrayList<>();
		// The herd in the world and the herd landed this tick alike: at tick
		// zero the grazers a hunter is placed by have not stepped in yet.
		for (Iterable<net.hedinger.prototype.engine.Entity> some : java.util.List.of(w.getEntities(), w.getArrivals())) {
			for (net.hedinger.prototype.engine.Entity e : some) {
				if (e instanceof TestNPC t && !t.isDead() && !t.isRemoved() && t.getGenome() != null
						&& t.getGenome().clade == net.hedinger.prototype.entities.Genome.Clade.HERBIVORE
						&& (int) t.getZ() == z) {
					herd.add(t);
				}
			}
		}
		if (herd.isEmpty()) {
			return null;
		}
		TestNPC grazer = herd.get((int) (Utils.random() * herd.size()));
		for (int tries = 0; tries < 40; tries++) {
			double x = grazer.getX() + (Utils.random() * 2 - 1) * FOOD_REACH;
			double y = grazer.getY() + (Utils.random() * 2 - 1) * FOOD_REACH;
			if (x < 2 || y < 2 || x >= w.getColums() - 2 || y >= w.getRows() - 2) {
				continue;
			}
			Tile t = w.getTile(x, y, z);
			if (t.isWalkable() && !t.isDrop()) {
				return new double[] { x, y };
			}
		}
		return new double[] { grazer.getX(), grazer.getY() };
	}

	/**
	 * Default world size (tiles). Large enough for real biomes and a proper
	 * underground network; {@link WorldAudit} verifies the whole space stays
	 * connected and that the sim keeps far more than real-time headroom here.
	 * {@code WORLD_COLS}/{@code WORLD_ROWS} (see {@code ServerMain}) override
	 * this without a rebuild.
	 *
	 * <p>The one-time startup bake of the ground layers fits the deploy VPS's
	 * small ({@code -Xmx512m}) heap because the procedural tile sprites are
	 * shared/cached (see {@code ProcTiles}) and each level is rendered one
	 * chunk-row BAND at a time (see {@code LayerBaker}) -- so bake memory is
	 * bounded by distinct tile shapes and map width, not map area. That is what
	 * made this size affordable: a whole-level image here would be 830 MB.
	 */
	static final int COLS = 288, ROWS = 176;

	/**
	 * The map area the founder counts and steward bounds below were tuned at.
	 *
	 * <p>Populations scale with map area, and the reference has to be a FIXED
	 * area rather than {@code COLS * ROWS} -- otherwise growing the default map
	 * silently divides its density by the growth, spreading the same headcount
	 * over four times the ground and leaving a world that reads as empty
	 * everywhere. Pinning it here means the same numbers mean the same density
	 * at any size, and enlarging the map adds inhabitants instead of thinning
	 * them.
	 */
	private static final double DENSITY_AREA = 144 * 88;

	/**
	 * The reseed floor the three consumer clades share: no niche is left standing
	 * with fewer than this many bodies (scaled down with map area for the small
	 * worlds the suite builds). The floors are about the niche existing at all,
	 * not about its natural headcount, and ten is enough of a scatter to be a
	 * breeding population rather than a token occupant. The predator, scavenger
	 * and parasite floors stay conditional on their food being present (prey,
	 * carrion, hosts): a floor reseeds a cohort into a world that can feed it,
	 * never one that starves it on arrival.
	 */
	private static final int CLADE_FLOOR = 10;
	/**
	 * How many hunters a new world starts with, in floors: 80 on the live map,
	 * which is also what the warden puts back when the clade falls under its
	 * floor ({@link WorldSteward#RESEED_BOOST}). The other clades start at one
	 * floor. The floor itself does not move, so the warden steps in at the
	 * same count as before.
	 */
	public static final int HUNTER_FOUNDING = 2;
	/**
	 * The herd's own floor, four times the consumers'. The herd is what the other
	 * three live on, and every one of them boosts to twice its floor the moment
	 * it dips: with all four floors at ten, thirty hunters and thirty parasites
	 * were living on twenty grazers, the herd crashed to its floor and was eaten
	 * back down from thirty within the hour, every clade boosting in turn and
	 * every hunter starving in a crowd. Measured on the live world at tick 76k.
	 * A floor of forty, boosting to eighty, restores prey in proportion to the
	 * mouths the other floors put back.
	 */
	private static final int HERD_FLOOR = 40;
	/**
	 * The scavengers' and parasites' floor, a quarter of the hunters': 10 on
	 * the live map, restocked as 20 in four kin groups. Every restock of
	 * either lands on the surface beside a grazer, 80 at a time at the shared
	 * floor, and on the live world 82 of its 92 parasites stood on the surface
	 * while 440 of its 448 grazers lived below it. A smaller floor keeps the
	 * niche from going empty and puts a fifth of the bodies on the herd.
	 */
	private static final double SCAV_PARA_FLOOR = CLADE_FLOOR / 4.0;

	/** Level indices. The engine treats a HIGHER index as physically UP (a HOLE
	 *  drops you to the level below, index-1; a RAMPUP climbs to index+1), so the
	 *  open-air surface must sit ABOVE the cave: surface is the higher index. */
	/**
	 * The three floors, bottom to top.
	 *
	 * <p>They are numbered rather than named in the engine, and the numbering
	 * only runs upward — {@code lvl + 1} is up, and there is no index below
	 * zero. So a floor UNDER the caves cannot be appended; it has to take index
	 * zero and push the other two up, which is why these constants changed
	 * together and why nothing else had to. Every reference in the world builder
	 * already went through these names, so the renumbering is the constants and
	 * the world's depth, and no coordinate anywhere needed touching.
	 */
	static final int DEEP_Z = 0, CAVE3_Z = 1, CAVE2_Z = 2, CAVE_Z = 3, SURFACE_Z = 4;

	/**
	 * The plant's floor: the one directly under the halls. The works used to
	 * sit on the underdark, when the underdark was the floor under the caves;
	 * with three cave floors between the ground and the underdark, a works on
	 * the bottom would need a stair through two floors of wild cave. The
	 * installation's two floors stay adjacent, so every stairwell it cuts
	 * still joins the two it was written for.
	 */
	static final int WORKS_Z = CAVE2_Z;

	/** The cave floors, top down: the three between the ground and the underdark. */
	static final int[] CAVE_FLOORS = { CAVE_Z, CAVE2_Z, CAVE3_Z };

	/**
	 * The open air above the ground. Adding it is the first time a floor sits
	 * ABOVE the surface, which is why {@link World#getSurfaceZ()} had to become
	 * a stored fact: with a sky in the array the top index is no longer the
	 * ground, and every reader that derived "the surface" from {@code levels-1}
	 * would quietly have renamed the world's floors by one.
	 *
	 * <p>It is mostly a drop: one big hole onto the surface below (see
	 * {@link #openTheSky}). What stands in it is what the surface's
	 * own elevation says should stand there — the highland outcrops and the mesa
	 * buttes, whose tops carry on up past the ground plane. A viewer on this
	 * level sees a scatter of summits over an otherwise open drop onto the
	 * surface below.
	 *
	 * <p>The tallest of those summits are TABLES rather than blocks: flat
	 * ground, with a ramp cut up the hillside onto each. For a long time nothing
	 * up here was walkable at all, which made the sky the one floor of the world
	 * no animal could reach — a level that existed to be looked at. It is a
	 * place now, thin pasture and all.
	 */
	static final int SKY_Z = SURFACE_Z + 1;

	/**
	 * Storeys of sky, each a floor of the engine: {@link #SKY_Z} is the first,
	 * {@link #TOP_Z} the last. A rock outcrop on the ground is a storey tall
	 * and carries a table on the first; where the elevation runs higher still
	 * the outcrop carries on up, rock through the storeys below its summit and
	 * a table on the storey it tops out on. So the sky is the ground's relief
	 * three times over: mesas, and on the tallest of them a higher mesa, and
	 * rarely a third.
	 */
	static final int SKY_STOREYS = 3;
	static final int TOP_Z = SKY_Z + SKY_STOREYS - 1;
	static final int LEVELS = TOP_Z + 1;

	/** Elevation above which a surface outcrop stands two storeys tall, and
	 *  three. The outcrop itself begins at 0.87 (the surface pass); the noise
	 *  means about 0.67, so each step up is rarer than the one below it, and a
	 *  three-storey summit is the exception a skyline wants. */
	private static final double RELIEF_TWO = 0.95, RELIEF_THREE = 0.98;

	/**
	 * The escarpment: the high country, rising in three steps of one storey
	 * each, so a body crossing it climbs the whole height of the sky and
	 * comes down it again.
	 *
	 * <p>It was the east side of the world on every seed: each step a fixed
	 * share of the width from the east edge, its cliff line wandering along
	 * it. Every map had its plateaus on the right and its plain on the left.
	 * Now the high country is wherever a slow massif field ({@link
	 * #MASSIF_FREQ}) runs highest: a block of tables in the middle of one map,
	 * a ridge along the north of another, two shoulders at the corners of a
	 * third. Each step is still the same share of the map, outermost first
	 * ({@link #ESCARPMENT_STEPS}), set per map as a level of that field, so
	 * the high country is as large as it was wherever it lies.
	 *
	 * <p>Each step reads the field with its own wander added -- a long swell
	 * and a short chop -- so the lines are not parallel: a step is broad here
	 * and a ledge there, and where a higher step's line swings out past the
	 * one below it the two drops stack into one sheer cliff two or three
	 * storeys tall, straight from the plain. There is no way up such a face
	 * and none is cut: a climb spans one storey and needs floor at its foot,
	 * and the floor there is air.
	 *
	 * <p>The step is land, not scenery: the ground under it is rock, which is
	 * what lifts the tables onto the storeys the way an outcrop lifts a mesa,
	 * and the rivers read the lift as height and flow away from it rather
	 * than pooling against a cliff. All of it comes off coordinate noise, so
	 * it draws no RNG.
	 */
	private static final double[] ESCARPMENT_STEPS = { 0.25, 0.167, 0.083 };
	/** How far each step's line wanders off the massif field, in the field's
	 *  own units: the swell, and the chop on top of it. The swell is enough
	 *  to let the lines cross. */
	private static final double ESCARPMENT_SWELL = 0.08, ESCARPMENT_CHOP = 0.025;
	/** Each step's swell has its own wavelength, so the lines are shapes of
	 *  their own rather than three copies of one wave at different offsets. */
	private static final double[] ESCARPMENT_WAVELENGTH = { 0.009, 0.014, 0.021 };
	/** How fast the massif field turns: the high country comes in blocks
	 *  about 1/this tiles across. */
	static final double MASSIF_FREQ = 0.007;

	/** How many storeys the escarpment lifts the ground at (x, y): none on the
	 *  plain, and inside each step's cliff line the height of that step --
	 *  the highest line crossed wins, so a higher step reaching out past a
	 *  lower one lifts the ground its own height. */
	public static int escarpment(int x, int y, int cols, int rows) {
		if (x < 0 || y < 0 || x >= cols || y >= rows) {
			return 0;
		}
		return Escarpment.of(cols, rows).lift[y * cols + x];
	}

	/** The escarpment of one map size and seed, worked out once: its levels
	 *  are shares of the whole map, so each needs the whole field. */
	private static final class Escarpment {
		final int cols, rows;
		final byte[] lift;

		private Escarpment(int cols, int rows) {
			this.cols = cols;
			this.rows = rows;
			int n = cols * rows;
			lift = new byte[n];
			for (int k = 0; k < ESCARPMENT_STEPS.length; k++) {
				double[] f = new double[n];
				for (int y = 0; y < rows; y++) {
					for (int x = 0; x < cols; x++) {
						f[y * cols + x] = Utils.noise2(x + 33000, y + 29000, MASSIF_FREQ)
								+ ESCARPMENT_SWELL * (Utils.noise2(x + 7000 + k * 3100, y + 40 + k * 300,
										ESCARPMENT_WAVELENGTH[k]) - 0.5) * 2
								+ ESCARPMENT_CHOP * (Utils.noise2(x + 9100 + k * 1700, y + 80 + k * 500, 0.05)
										- 0.5) * 2;
					}
				}
				double[] sorted = f.clone();
				java.util.Arrays.sort(sorted);
				double line = sorted[(int) ((1 - ESCARPMENT_STEPS[k]) * (n - 1))];
				for (int i = 0; i < n; i++) {
					if (f[i] >= line) {
						lift[i] = (byte) (k + 1);
					}
				}
			}
		}

		private static Escarpment cached;
		private static long cachedSeed;

		static synchronized Escarpment of(int cols, int rows) {
			long seed = Utils.getSeed();
			if (cached == null || cached.cols != cols || cached.rows != rows || cachedSeed != seed) {
				cached = new Escarpment(cols, rows);
				cachedSeed = seed;
			}
			return cached;
		}
	}

	/** A cliff is climbed by its length, not its area: one climb per this many
	 *  tiles of edge, so a herd pressed against the foot of the escarpment is
	 *  never far from a way up, and nothing on the step is far from a way
	 *  down. A mesa keeps its own, sparser figure ({@link #TILES_PER_SKY_RAMP}):
	 *  it is a destination, a cliff is a crossing. */
	private static final int CLIFF_TILES_PER_RAMP = 6;

	/** The sward a step of the escarpment keeps: a wind-scoured shelf of
	 *  rock with grass in the hollows, not a pasture lifted a storey. A
	 *  table's own figure is {@link #PLATEAU_FERTILITY}; a step gets this
	 *  where its ground holds any soil and nothing at all where it does not
	 *  ({@link #STEP_BARE}), so the top reads as rock with tufts. */
	private static final double STEP_FERTILITY = 0.12;
	/** The share of a step that is bare rock, read off coordinate noise. */
	private static final double STEP_BARE = 0.55;

	/** What a tile of table grows: a mesa's thin pasture, or a step's thinner
	 *  and patchier one. */
	private static double tableFertility(int x, int y, int cols, int rows) {
		if (escarpment(x, y, cols, rows) == 0) {
			return PLATEAU_FERTILITY;
		}
		return Utils.noise2(x + 8800, y + 1200, 0.2) > STEP_BARE ? 0 : STEP_FERTILITY;
	}

	/** The closest two climbs up a cliff may stand -- half a mesa's figure,
	 *  because a cliff's climbs are spread along a line and a mesa's round a
	 *  shape, and at the mesa's gap a long cliff could not take the climbs its
	 *  length asks for. */
	private static final int CLIFF_RAMP_GAP = 4;

	/** How many drones the facility berths, and therefore how many charge pads
	 *  are cut into its deck. They share one standing order rather than dividing
	 *  the work: the steward recounts every tick and drops the order the moment
	 *  the target is met, so four machines converge on it four times as fast and
	 *  stop together. Splitting the cohorts between them would need a second
	 *  scoreboard, which is the one thing the order was designed not to have. */
	public static final int DRONE_RANK = 4;

	/**
	 * The demo world's terrain — same seed, same tiles, same fertility, no
	 * creatures: an exact twin of {@link #demo}'s ground, from which the
	 * server bakes the static layer images (one per level). The only entities
	 * are the buried installation's doors (structural furniture, part of the
	 * terrain's story rather than its population). Two levels:
	 *
	 * <ul>
	 *   <li><b>Level 0 — the surface:</b> a patchwork of biomes inside a rocky
	 *       rim — meadow, reed-fringed water, marsh, dry badlands with sand
	 *       pans, sight-blocking thickets, and stone-and-scree highlands — laid
	 *       out from coordinate noise.</li>
	 *   <li><b>Level 1 — underground:</b> solid rock with carved caverns,
	 *       subterranean pools, and bioluminescent fungus beds skirting
	 *       them.</li>
	 * </ul>
	 *
	 * The levels are linked by a few two-way ramps and a few open pits (holes).
	 * Layout is sampled from {@link Utils#noise2} (deterministic, draws no RNG),
	 * so the terrain is fully reproducible and does not perturb the entity RNG.
	 */
	public static World demoTerrain(long seed) {
		return demoTerrain(seed, COLS, ROWS);
	}

	/**
	 * A region of the surface: the numbers that bend the one terrain rule into
	 * somewhere with a character of its own, and the few hard rules that make
	 * the character unmistakable.
	 *
	 * <p>The surface used to be a single global blend — one elevation field,
	 * one moisture field, one ladder of thresholds — with variety at the scale
	 * of a few tiles and none at the scale of a journey. The first cut at
	 * regions only shifted the blend's inputs per region, and it read as a
	 * patchwork: six tints of the same place, because every region could still
	 * have a lake, a thicket and a sand pan wherever its noise said so.
	 *
	 * <p>So a biome is now two things. The biases still bend the shared ladder,
	 * which keeps the regions blending at their borders. And a handful of
	 * per-biome thresholds decide what a region simply DOES NOT HAVE: the
	 * badlands have no water and no thicket, the wetland has no sand and no
	 * outcrops, the woodland is thicket first and clearing second. Absence is
	 * what makes a place recognisable; a desert with a pond in it is a meadow
	 * that happens to be dry.
	 */
	static final class Biome {
		final String name;
		/** Added to the elevation field: up for uplands, down for basins. Also
		 *  read by {@link #raiseSkyline}, so a stony region carries a skyline
		 *  and a marsh does not — one opinion about how high the land is. */
		final double elevBias;
		/** Added to the moisture field. */
		final double moistBias;
		/** The meadow fertility line, {@code fertBase + fertGain * moisture}. */
		final double fertBase, fertGain;
		/** Thicket: detail noise above {@code coverCut} on ground moister than
		 *  {@code coverMoist}. A cut above 1 means no thicket at all. */
		final double coverCut, coverMoist;
		/** Open water: moisture above {@code waterMoist} on ground lower than
		 *  {@code waterElev}. Reed and marsh rings hang off the same numbers.
		 *  A moisture above 1 means no water at all. */
		final double waterMoist, waterElev;
		/** The bog: peat flats on ground moister than {@code bogMoist} and not
		 *  much higher than the water table, where the bog field says so. A
		 *  moisture above 1 means no bog at all. */
		final double bogMoist;
		/** Sand pans: ground higher than {@code sandElev} and drier than
		 *  {@code sandMoist}. An elevation above 1 means no sand. */
		final double sandElev, sandMoist;
		/** Bare dirt: high ground drier than this grows nothing. */
		final double dustMoist;

		Biome(String name, double elevBias, double moistBias, double fertBase, double fertGain,
				double coverCut, double coverMoist, double waterMoist, double waterElev,
				double bogMoist, double sandElev, double sandMoist, double dustMoist) {
			this.name = name;
			this.elevBias = elevBias;
			this.moistBias = moistBias;
			this.fertBase = fertBase;
			this.fertGain = fertGain;
			this.coverCut = coverCut;
			this.coverMoist = coverMoist;
			this.waterMoist = waterMoist;
			this.waterElev = waterElev;
			this.bogMoist = bogMoist;
			this.sandElev = sandElev;
			this.sandMoist = sandMoist;
			this.dustMoist = dustMoist;
		}
	}

	/** Never: a threshold no sample can clear. */
	private static final double NEVER = 9;

	/** The meadow is the world exactly as it was before regions existed, so
	 *  the temperate parts of the map still read as the world these thresholds
	 *  were tuned for. Everything else is defined by its distance from it. */
	private static final Biome MEADOW = new Biome("meadow",
			0, 0, 0.15, 1.25, 0.62, 0.55, 0.70, 0.45, NEVER, 0.58, 0.30, 0.40);
	/** Dry open grass: thin, few features, the odd copse and pond. */
	private static final Biome STEPPE = new Biome("steppe",
			0.01, -0.08, 0.10, 0.90, 0.86, 0.60, 0.84, 0.40, NEVER, 0.62, 0.28, 0.42);
	/** Sand pans, bare dust, quicksand and mesas. No water, no thicket. */
	private static final Biome BADLANDS = new Biome("badlands",
			0.05, -0.20, 0.03, 0.60, NEVER, NEVER, NEVER, 0, NEVER, 0.50, 0.48, 0.62);
	/** Rock, scree and rocky pasture; most of the skyline stands over it. */
	private static final Biome UPLAND = new Biome("upland",
			0.14, -0.04, 0.08, 0.80, 0.82, 0.60, 0.86, 0.35, NEVER, NEVER, 0, 0.30);
	/** Thicket first and clearing second: the one region that hides things. */
	private static final Biome WOODLAND = new Biome("woodland",
			-0.02, 0.08, 0.22, 1.10, 0.33, 0.30, 0.76, 0.45, NEVER, NEVER, 0, 0.25);
	/** Lakes, reed beds and marsh, on the richest ground there is, and the
	 *  one region with a bog. No sand, and it sits too low to carry outcrops. */
	private static final Biome WETLAND = new Biome("wetland",
			-0.08, 0.16, 0.28, 1.30, 0.62, 0.62, 0.60, 0.52, 0.40, NEVER, 0, 0.20);

	/** How far out from the shore, in tiles, a wetland's standing water can
	 *  be waded; past that a large mere is deep. */
	static final int WETLAND_WADE = 5;

	/**
	 * Where each biome lies, read off the land rather than dealt to it.
	 *
	 * <p>The map was eight Voronoi cells on a four-by-two grid, each dealt a
	 * biome from a shuffled deck, and the biome then bent the ground: an
	 * upland's bias raised it, a wetland's sank it. That is the wrong way
	 * round. In the world, and in Dwarf Fortress's generator, the ground comes
	 * first and the biome is what that ground and its water make of it: the
	 * high country is upland because it is high, a wetland lies where the
	 * land is low and the rain gathers, a badland where it is dry. Dealt, the
	 * biomes came out in the same two rows on every seed, and a third of the
	 * deck fell on the escarpment, where nothing of the biome shows -- a map
	 * without its wetland or its woodland.
	 *
	 * <p>So the map reads two broad fields: the lie of the land (the height
	 * field the tiles are built from, averaged over {@link #BROAD} tiles, so a
	 * hill is not a mountain) and the rain (the damp field, averaged the
	 * same way). Each biome takes the tiles where its fields say so, and its
	 * border is where those fields cross a line: a contour of the land, not a
	 * polygon edge. The lines are set per map, as shares of its open ground
	 * ({@link #UPLAND_SHARE} and the rest), so every biome has room on every
	 * map wherever its land happens to lie, and the escarpment, where nothing
	 * shows, is left out of the count. A shared patch field jitters both
	 * fields near a line, so two biomes interleave there in patches.
	 *
	 * <p>The biome still bends the ground (its height and damp biases), but
	 * now in the direction the land already leans, and blurred over the same
	 * {@link #BROAD} tiles, so the bend has no step in it.
	 */
	static final class BiomeMap {
		final int cols, rows;
		/** Each tile's biome before the patches are dealt: what borders are drawn on. */
		final Biome[] core;
		/** Each tile's biome as laid: the core, with the patches near a line dealt. */
		final Biome[] laid;
		/** The biome biases, blurred: {elevation, moisture} per tile. */
		final double[] elevBias, moistBias;
		/** The broad rain, and what the lowland's lines were set at: kept to
		 *  read the high country's biomes ({@link #highAt}). */
		private final double[] rain;
		private final double midLand, upLine, wetLine, dryLine, woodLine, steppeLine;

		private BiomeMap(int cols, int rows) {
			this.cols = cols;
			this.rows = rows;
			int n = cols * rows;
			double[] land = new double[n], rain = new double[n];
			for (int y = 0; y < rows; y++) {
				for (int x = 0; x < cols; x++) {
					land[y * cols + x] = relief(x, y);
					rain[y * cols + x] = rain(x, y);
				}
			}
			int broad = broad(cols);
			land = blur(land, cols, rows, broad);
			rain = blur(rain, cols, rows, broad);
			// The open ground the lines are set on: off the rim, off the steps.
			java.util.List<Integer> open = new java.util.ArrayList<>();
			for (int y = 2; y < rows - 2; y++) {
				for (int x = 2; x < cols - 2; x++) {
					if (escarpment(x, y, cols, rows) == 0) {
						open.add(y * cols + x);
					}
				}
			}
			if (open.isEmpty()) {
				for (int i = 0; i < n; i++) {
					open.add(i);
				}
			}
			// Upland: the highest of the land. Wetland: the lowest and wettest
			// of what is left. Badland: the driest. Woodland: the wettest of
			// the rest, steppe the drier; meadow between.
			double upLine = quantile(open, land, 1 - UPLAND_SHARE);
			double[] lowWet = new double[n], dry = new double[n];
			for (int i = 0; i < n; i++) {
				lowWet[i] = rain[i] - land[i];
				dry[i] = land[i] * 0.5 - rain[i];
			}
			java.util.List<Integer> below = new java.util.ArrayList<>();
			for (int i : open) {
				if (land[i] < upLine) {
					below.add(i);
				}
			}
			double wetLine = quantile(below, lowWet, 1 - WETLAND_SHARE / (1 - UPLAND_SHARE));
			double dryLine = quantile(below, dry, 1 - BADLANDS_SHARE / (1 - UPLAND_SHARE));
			double woodLine = quantile(below, rain, 1 - WOODLAND_SHARE / (1 - UPLAND_SHARE));
			double steppeLine = quantile(below, rain, STEPPE_SHARE / (1 - UPLAND_SHARE));
			this.rain = rain;
			this.upLine = upLine;
			this.wetLine = wetLine;
			this.dryLine = dryLine;
			this.woodLine = woodLine;
			this.steppeLine = steppeLine;
			this.midLand = quantile(below, land, 0.5);
			core = new Biome[n];
			laid = new Biome[n];
			for (int y = 0; y < rows; y++) {
				for (int x = 0; x < cols; x++) {
					int i = y * cols + x;
					core[i] = classify(land[i], rain[i], upLine, wetLine, dryLine, woodLine, steppeLine);
					double j = BORDER_JITTER * (Utils.noise2(x + 7300, y + 8100, BORDER_PATCH_FREQ) - 0.5);
					double k = BORDER_JITTER * (Utils.noise2(x + 9100, y + 4700, BORDER_PATCH_FREQ) - 0.5);
					laid[i] = classify(land[i] + j, rain[i] + k, upLine, wetLine, dryLine, woodLine, steppeLine);
				}
			}
			double[] e = new double[n], m = new double[n];
			for (int i = 0; i < n; i++) {
				e[i] = core[i].elevBias;
				m[i] = core[i].moistBias;
			}
			elevBias = blur(e, cols, rows, broad);
			moistBias = blur(m, cols, rows, broad);
		}

		private static Biome classify(double land, double rain, double upLine, double wetLine, double dryLine,
				double woodLine, double steppeLine) {
			if (land >= upLine) {
				return UPLAND;
			}
			if (rain - land >= wetLine) {
				return WETLAND;
			}
			if (land * 0.5 - rain >= dryLine) {
				return BADLANDS;
			}
			if (rain >= woodLine) {
				return WOODLAND;
			}
			if (rain <= steppeLine) {
				return STEPPE;
			}
			return MEADOW;
		}

		Biome at(int x, int y) {
			return laid[y * cols + x];
		}

		Biome coreAt(int x, int y) {
			return core[y * cols + x];
		}

		/** The biome of the high country at (x, y): what its rain would make
		 *  of land of middling height. Up on the tables the land is high
		 *  everywhere, so height cannot tell one plateau from the next and it
		 *  would be upland throughout; the rain still can. */
		Biome highAt(int x, int y) {
			int i = y * cols + x;
			double k = BORDER_JITTER * (Utils.noise2(x + 9100, y + 4700, BORDER_PATCH_FREQ) - 0.5);
			return classify(midLand, rain[i] + k, upLine, wetLine, dryLine, woodLine, steppeLine);
		}

		private static double quantile(java.util.List<Integer> over, double[] v, double q) {
			if (over.isEmpty()) {
				return 0.5; // a map too small to have ground to share out
			}
			double[] s = new double[over.size()];
			for (int k = 0; k < s.length; k++) {
				s[k] = v[over.get(k)];
			}
			java.util.Arrays.sort(s);
			return s[Math.max(0, Math.min(s.length - 1, (int) (q * (s.length - 1))))];
		}

		/** A box blur of radius {@code r}, run twice: near enough a soft mean. */
		private static double[] blur(double[] v, int cols, int rows, int r) {
			for (int pass = 0; pass < 2; pass++) {
				double[] h = new double[v.length], out = new double[v.length];
				for (int y = 0; y < rows; y++) {
					for (int x = 0; x < cols; x++) {
						double sum = 0;
						int c = 0;
						for (int d = -r; d <= r; d++) {
							int xx = x + d;
							if (xx >= 0 && xx < cols) {
								sum += v[y * cols + xx];
								c++;
							}
						}
						h[y * cols + x] = sum / c;
					}
				}
				for (int y = 0; y < rows; y++) {
					for (int x = 0; x < cols; x++) {
						double sum = 0;
						int c = 0;
						for (int d = -r; d <= r; d++) {
							int yy = y + d;
							if (yy >= 0 && yy < rows) {
								sum += h[yy * cols + x];
								c++;
							}
						}
						out[y * cols + x] = sum / c;
					}
				}
				v = out;
			}
			return v;
		}

		private static BiomeMap cached;
		private static long cachedSeed;

		/** This seed's map at this size, built once and kept for the next
		 *  caller: the fields are coordinate noise of the current seed. */
		static synchronized BiomeMap of(int cols, int rows) {
			long seed = Utils.getSeed();
			if (cached == null || cached.cols != cols || cached.rows != rows || cachedSeed != seed) {
				cached = new BiomeMap(cols, rows);
				cachedSeed = seed;
			}
			return cached;
		}
	}

	/** A surface region smaller than this, in tiles, with nowhere clear of
	 *  water for a station, is an islet: sealed as rock, not given a way down. */
	static final int ISLET = 80;

	/**
	 * What the cave level grows under each surface biome. The caves were one
	 * blend of rock, pools, fungus and crystal from end to end of every map,
	 * with nothing to say what lay overhead. Water and roots come down, rock
	 * hardens under high ground, and dust and salt leach out of dry land, so
	 * under a wetland the caves flood, under a woodland they are rich with
	 * fungus, under the high ground they are narrow and full of crystal, and
	 * under the badlands they are sand with little to eat.
	 *
	 * <p>Each has its own shape (see the fields). {@code water}, {@code fungus}: the pool field above
	 * which there is water, and fungus round it. {@code crystal}: the pool
	 * field below which crystal stands. {@code dry}: below which, past the
	 * crystal, the floor is sand. {@code vent}: the depth field above
	 * which a vent opens.
	 */
	static final class CaveBiome {
		/** {@code base}: the half-width of the passages every cave biome shares,
		 *  wider in soft rock and narrower in hard. {@code rooms}: hollow where its own field runs high, as chambers;
		 *  otherwise a band round the field's middle, as winding passages.
		 *  {@code freq}: how fast that field turns -- the size of a chamber,
		 *  the length of a passage. {@code open}: the chamber's line, or the
		 *  passage's half-width. */
		final String name;
		final boolean rooms;
		final double base, freq, open, water, fungus, crystal, dry, vent;

		CaveBiome(String name, double base, boolean rooms, double freq, double open, double water, double fungus,
				double crystal, double dry, double vent) {
			this.name = name;
			this.base = base;
			this.rooms = rooms;
			this.freq = freq;
			this.open = open;
			this.water = water;
			this.fungus = fungus;
			this.crystal = crystal;
			this.dry = dry;
			this.vent = vent;
		}

		/** Whether (x, y) is hollow. The limestone halls read the cave field
		 *  as the caves always did; the others read a field of their own, so
		 *  each has a shape and not only a floor. */
		boolean hollow(int x, int y, double cave) {
			// The shared passages first, narrower or wider by the rock, so a
			// cave biome's own shape is reached from the rest and not sealed
			// as a pocket no stairwell found.
			if (Math.abs(cave - 0.52) < base) {
				return true;
			}
			if (this == HALLS) {
				return false;
			}
			double f = Utils.noise2(x + 2470 + (int) (freq * 10000), y + 3810, freq);
			return rooms ? f > open : Math.abs(f - 0.5) < open;
		}

		/** Flooded grottoes: few, wide chambers, wet, a broad damp band of fungus. */
		static final CaveBiome GROTTO = new CaveBiome("flooded grottoes", 0.12, true, 0.07, 0.56, 0.60, 0.50, 0.05, 0, 0.92);
		/** Root hollows: many small chambers, the richest fungus, little crystal. */
		static final CaveBiome HOLLOWS = new CaveBiome("root hollows", 0.11, true, 0.14, 0.56, 0.74, 0.55, 0.10, 0, 0.88);
		/** Limestone halls: the caves as they always were. */
		static final CaveBiome HALLS = new CaveBiome("limestone halls", 0.14, false, 0.11, 0.14, 0.72, 0.62, 0.18, 0, 0.85);
		/** Dry galleries: long, narrow, winding; little water, sand here and there. */
		static final CaveBiome GALLERIES = new CaveBiome("dry galleries", 0.08, false, 0.05, 0.08, 0.80, 0.72, 0.15, 0.24, 0.85);
		/** Sand caves: broad open floors of sand, a rare pool, almost nothing to eat. */
		static final CaveBiome SAND_CAVES = new CaveBiome("sand caves", 0.10, true, 0.09, 0.50, 0.88, 0.82, 0.20, 0.40, 0.82);
		/** Crystal caverns: hard rock split by narrow fissures; crystal and vents. */
		static final CaveBiome CRYSTAL_CAVERNS = new CaveBiome("crystal caverns", 0.08, false, 0.16, 0.07, 0.80, 0.72, 0.32, 0, 0.76);

		static CaveBiome under(Biome b) {
			return b == WETLAND ? GROTTO
					: b == WOODLAND ? HOLLOWS
					: b == STEPPE ? GALLERIES
					: b == BADLANDS ? SAND_CAVES
					: b == UPLAND ? CRYSTAL_CAVERNS
					: HALLS;
		}
	}

	/**
	 * What the underdark is under each surface biome. Two levels down the
	 * surface says less: water still seeps down from wet country, the hot
	 * roots of the high country still lie under it, and the dry land's salt
	 * still leaches down, but that is all. So four kinds, not six, with
	 * borders far more ragged than the caves' (see {@link #deepAt}):
	 * a sunless sea under wetland and woodland, salt deeps under the
	 * badlands, a fire deep under the high ground, and lichen deeps, the
	 * underdark as it always was, under meadow and steppe.
	 *
	 * <p>{@code half}: the half-width of the cavern band round the cave
	 * field's middle. {@code room}: the line above which a slow field of its
	 * own is hollow too, as broad caverns (above 1, none). {@code water}, {@code fungus}, {@code crystal}: as for
	 * the caves, on the pool field. {@code salt}, {@code lichen}: the slow
	 * fields above which bare stone is a salt pan or a lichen crust.
	 * {@code heat}: added to the heat field, so basalt and magma come where
	 * the deep runs hot and the sea's cold quenches them. Each kind keeps a
	 * little of every ground: the fields are biased, not switched off.
	 */
	static final class DeepBiome {
		final String name;
		final double half, room, water, fungus, crystal, salt, lichen, heat;

		DeepBiome(String name, double half, double room, double water, double fungus, double crystal,
				double salt, double lichen, double heat) {
			this.name = name;
			this.half = half;
			this.room = room;
			this.water = water;
			this.fungus = fungus;
			this.crystal = crystal;
			this.salt = salt;
			this.lichen = lichen;
			this.heat = heat;
		}

		/** Wide caverns round broad cold lakes, fungus on their shores. */
		static final DeepBiome SUNLESS_SEA = new DeepBiome("sunless sea", 0.12, 0.64, 0.60, 0.53, 0.09, 0.86, 0.66, -0.12);
		/** The underdark as it always was: lichen on bare stone, some of all. */
		static final DeepBiome LICHEN_DEEP = new DeepBiome("lichen deep", 0.10, 2, 0.74, 0.64, 0.15, 0.76, 0.64, -0.02);
		/** Dry pans of salt where lakes were; a rare pool, little to eat. */
		static final DeepBiome SALT_DEEP = new DeepBiome("salt deep", 0.10, 0.68, 0.84, 0.78, 0.13, 0.60, 0.76, 0.02);
		/** Narrow caverns over hot roots: basalt fields, magma, crystal. */
		static final DeepBiome FIRE_DEEP = new DeepBiome("fire deep", 0.08, 2, 0.86, 0.80, 0.21, 0.84, 0.76, 0.16);

		static DeepBiome under(Biome b) {
			return b == WETLAND || b == WOODLAND ? SUNLESS_SEA
					: b == BADLANDS ? SALT_DEEP
					: b == UPLAND ? FIRE_DEEP
					: LICHEN_DEEP;
		}
	}

	/** How far, in tiles, the underdark reads the surface off from straight
	 *  above: two levels of rock smear a border that far either way. */
	static final int DEEP_SMEAR = 12;

	/** The underdark's kind at (x, y): the surface biome at a point displaced
	 *  by a slow field up to {@link #DEEP_SMEAR} tiles, so the deep's borders
	 *  wander well off the surface's and lobes of one kind reach into the next. */
	static DeepBiome deepAt(BiomeMap regions, int cols, int rows, int x, int y) {
		int dx = (int) Math.round(2 * DEEP_SMEAR * (Utils.noise2(x + 8300, y + 2900, 0.018) - 0.5));
		int dy = (int) Math.round(2 * DEEP_SMEAR * (Utils.noise2(x + 1900, y + 7700, 0.018) - 0.5));
		int sx = Math.max(0, Math.min(cols - 1, x + dx)), sy = Math.max(0, Math.min(rows - 1, y + dy));
		return DeepBiome.under(regions.coreAt(sx, sy));
	}

	/** How far, in tiles, the broad fields average the land and the rain on
	 *  the full map: the scale at which a biome is decided. A smaller map
	 *  averages over less, in proportion, so it has as many biomes in it. */
	static final int BROAD = 28;

	static int broad(int cols) {
		return Math.max(6, (int) Math.round(BROAD * cols / (double) COLS));
	}
	/** Each biome's share of a map's open ground, the steps left out. The
	 *  meadow takes what the others leave, about a quarter. */
	static final double UPLAND_SHARE = 0.14, WETLAND_SHARE = 0.13, BADLANDS_SHARE = 0.12,
			WOODLAND_SHARE = 0.16, STEPPE_SHARE = 0.18;
	/** How far the patch field moves the broad fields near a border, in their
	 *  own units: how wide the band where two biomes interleave. */
	static final double BORDER_JITTER = 0.05;

	/** The name of the biome a tile of this world's surface was laid by --
	 *  for anything checking what grew where without re-deriving the map. */
	public static String biomeNameAt(World w, int x, int y) {
		return BiomeMap.of(w.getColums(), w.getRows()).at(x, y).name;
	}

	/** The biomes' names, surface, caves and underdark, in the order
	 *  {@link #biomeGrid} numbers them from 1 (0 is "no biome"). */
	public static String[] biomeNames() {
		return new String[] { WETLAND.name, BADLANDS.name, UPLAND.name, WOODLAND.name, MEADOW.name,
				STEPPE.name, CaveBiome.GROTTO.name, CaveBiome.HOLLOWS.name, CaveBiome.HALLS.name,
				CaveBiome.GALLERIES.name, CaveBiome.SAND_CAVES.name, CaveBiome.CRYSTAL_CAVERNS.name,
				DeepBiome.SUNLESS_SEA.name, DeepBiome.LICHEN_DEEP.name, DeepBiome.SALT_DEEP.name,
				DeepBiome.FIRE_DEEP.name };
	}

	/** The biome of every tile of the level {@code depth} below the surface
	 *  (0 the surface, 1 the caves, 2 the underdark), row by row: an index
	 *  into {@link #biomeNames} plus one, or all 0 for a level with none. The
	 *  same maps the levels were laid by, so the viewer names the ground it
	 *  shows. */
	public static byte[] biomeGrid(int cols, int rows, int depth) {
		BiomeMap map = BiomeMap.of(cols, rows);
		java.util.List<String> names = java.util.Arrays.asList(biomeNames());
		byte[] out = new byte[cols * rows];
		int deepest = SURFACE_Z - DEEP_Z;
		if (depth < 0 || depth > deepest) {
			return out;
		}
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				String name = depth == 0 ? map.at(x, y).name
						: depth < deepest ? CaveBiome.under(map.at(x, y)).name
						: deepAt(map, cols, rows, x, y).name;
				out[y * cols + x] = (byte) (names.indexOf(name) + 1);
			}
		}
		return out;
	}

	/** How fast the field that deals a border's patches changes: the size of
	 *  a patch, about 1/this tiles across. */
	static final double BORDER_PATCH_FREQ = 0.18;
	/** How far the water table wanders off the height, in the height's own
	 *  units: what breaks a lake into meres and islands. */
	static final double LAKE_PATCH = 0.30;
	/** The same for a hollow a river fills: deeper than a biome's lakes, so a
	 *  rougher table, or the islands only ever stand at its rim. */
	static final double HOLLOW_PATCH = 0.30;
	/** How fast it wanders: the size of a mere or an island. */
	static final double LAKE_PATCH_FREQ = 0.11;

	/**
	 * The height of the land at (x, y) before any biome bends it: the hills
	 * the map always had, on ranges and valleys that cross the whole map.
	 *
	 * <p>The height was one field at hill scale (0.055: a rise every twenty
	 * tiles or so), with nothing larger, so a map was an even scatter of
	 * hills and hollows: biomes came as medium patches, and rivers ran a few
	 * dozen tiles to the nearest hollow. Land has a grain at the scale of a
	 * journey -- ranges, and the long valleys between them where the water
	 * gathers. The ranges are the crests of a slow field ({@link #RANGE_FREQ}),
	 * where it crosses its middle: long, winding lines, raised by
	 * {@link #RANGE}; the valleys are what lies between them.
	 */
	public static double relief(double x, double y) {
		double r = 1 - Math.abs(2 * Utils.noise2(x + 21000, y + 17000, RANGE_FREQ) - 1);
		return Utils.noise2(x, y, 0.055) + RANGE * (Math.pow(r, RANGE_SHARP) - RANGE_MEAN);
	}

	/**
	 * The rain at (x, y): the damp field the map always had, wetted where the
	 * wind climbs and dried in the lee of high ground.
	 *
	 * <p>The wind blows from the west ({@link #WIND_REACH} tiles of it are
	 * read). Air pushed up a slope drops its rain there ({@link #LIFT}); air
	 * that has crossed higher ground upwind has lost it ({@link #SHADOW}, by
	 * how far that ground stands over this tile, fading with distance). So a
	 * range has a wet side and a dry side, and the dry side is where the
	 * steppe and the badlands go -- which the biome map reads off this, not
	 * off the bare damp field.
	 */
	static double rain(double x, double y) {
		double here = relief(x, y);
		double lee = 0;
		for (int d = 4; d <= WIND_REACH; d += 3) {
			double over = (relief(x - d, y) - here) * (1 - d / (WIND_REACH + 8.0));
			lee = Math.max(lee, over);
		}
		double climb = Math.max(0, here - relief(x - 6, y));
		return Utils.noise2(x + 500, y + 300, 0.075) - SHADOW * lee + LIFT * climb;
	}

	/** How far upwind, in tiles, high ground still casts a rain shadow. */
	static final int WIND_REACH = 40;
	/** How much of the rain the lee of high ground takes, per unit of height
	 *  that ground stands over the tile. */
	static final double SHADOW = 0.6;
	/** How much rain a climb of the wind adds, per unit of height climbed
	 *  over six tiles. */
	static final double LIFT = 0.8;

	/** How high the ranges stand over the valleys, in the height's own units. */
	static final double RANGE = 0.50;
	/** How narrow a range's crest is: the power the ridge field is raised
	 *  to, so it stands as a line rather than a broad swell. */
	static final double RANGE_SHARP = 6;
	/** How fast the range field turns: a range every 1/this tiles or so. */
	static final double RANGE_FREQ = 0.012;
	/** The range term's mean over a map, taken off so the land's mean height,
	 *  which every threshold on the ladder is set against, stays where it was. */
	static final double RANGE_MEAN = 0.22;

	/** Clamps a biased noise sample back into the [0, 1] the thresholds
	 *  ladder assumes. */
	private static double clamp01(double v) {
		return v < 0 ? 0 : (v > 1 ? 1 : v);
	}

	/**
	 * The demo terrain at an arbitrary size. Biomes are sampled from the same
	 * coordinate noise (so a bigger map is more of the same world, not a
	 * different one), and the two levels are wired together by
	 * {@link #connectLevels} — which places underground links adaptively so the
	 * whole walkable space stays one connected region at any size (verified by
	 * {@link WorldAudit}).
	 */
	public static World demoTerrain(long seed, int cols, int rows) {
		Utils.seed(seed);
		Perf.stopwatch = new StopWatch();

		World w = new World(cols, rows, LEVELS);
		// Said, not inferred. The ground is no longer the top of the array —
		// SKY_Z sits above it — so every reader that wants "the surface" has to
		// be told which floor that is instead of taking the highest index.
		w.setSurfaceZ(SURFACE_Z);

		// ---- the surface: regions inside a rocky boundary ----
		BiomeMap regions = BiomeMap.of(cols, rows);
		double[][] elevation = new double[cols][rows]; // kept for the skyline's relief
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				boolean border = x < 2 || y < 2 || x >= cols - 2 || y >= rows - 2;
				double detail = Utils.noise2(x + 950, y + 640, 0.16);
				Biome b = regions.at(x, y);
				// The height and the damp are blended across a border, so the
				// ground has no step where one region gives way to the next; what
				// a tile can BE is its patch's biome's ({@link #biomeAt}).
				double[] bias = { regions.elevBias[y * cols + x], regions.moistBias[y * cols + x] };
				double elev = clamp01(relief(x, y) + bias[0]);
				elevation[x][y] = elev;
				double moist = clamp01(rain(x, y) + bias[1]);
				// The water table, read on a rougher field than the height, so a
				// lake comes as a scatter of meres and bays round islands rather
				// than one smooth blob, and its reed and mud rings follow.
				double wet = elev + LAKE_PATCH * (Utils.noise2(x + 6300, y + 2900, LAKE_PATCH_FREQ) - 0.5);
				Tile.TileType t;
				double fert;
				if (border || elev > 0.87 || escarpment(x, y, cols, rows) > 0) {
					t = Tile.TileType.TYPE_WALL;
					fert = 0; // rocky rim + highland outcrops + the escarpment's steps (the elevation noise
					// means ~0.67, so this high threshold keeps highlands an accent
					// everywhere but the upland, whose bias is what earns it more)
				} else if (elev > 0.845) {
					t = Tile.TileType.TYPE_RUBBLE;
					fert = 0; // scree collar hugging the outcrops
				} else if (elev > 0.82) {
					t = Tile.TileType.TYPE_STONE;
					fert = 0; // bare rock apron outside the scree
				} else if (elev > 0.74) {
					// The skirt where the highlands come apart into the meadow:
					// bedrock breaking the surface as slabs, thin grit between
					// them, and only what sward that grit can keep. Sparse by
					// nature — this is the poorest ground a grazer can still
					// make a living on, so it reads as a real frontier rather
					// than a texture swap.
					t = Tile.TileType.TYPE_ROCKY;
					fert = 0.10 + 0.30 * moist;
				} else if (moist > b.waterMoist && wet < b.waterElev) {
					t = Tile.TileType.TYPE_WATER;
					fert = 0; // lakes in the low, wet ground
				} else if (moist > b.waterMoist - 0.03 && wet < b.waterElev + 0.01) {
					t = Tile.TileType.TYPE_REEDS;
					fert = 0; // reed beds fringing the water: slow, sight-blocking
				} else if (moist > b.bogMoist && wet < b.waterElev + 0.14
						&& Utils.noise2(x + 1700, y + 880, 0.045) > 0.50) {
					// The bog: peat flats where the wetland's ground is wet but
					// not under water. Cut from a SLOW field so it comes as a
					// few flats rather than a band round every lake, and tested
					// BEFORE the mud band so a flat takes the marsh it lies in
					// -- a bog is what a marsh becomes when the peat builds up,
					// and placed after the mud it was only a thin shell outside
					// the shore that no body would ever have to cross.
					// Inside, one hollow field lays the whole mosaic: pools in
					// the lowest hollows with a ring of mire round each (so a
					// pool is never stepped straight into), the moss mat on the
					// hummocks, cotton grass where the detail noise tufts it,
					// and bare peat between. Only the two plants grow anything,
					// and little: the bog is poor ground that is hard to cross,
					// which is its whole offer -- a small body's refuge, not a
					// pasture.
					double hollow = Utils.noise2(x + 2600, y + 1500, 0.13);
					if (hollow < 0.30) {
						t = Tile.TileType.TYPE_POOL;
						fert = 0;
					} else if (hollow < 0.37) {
						t = Tile.TileType.TYPE_MIRE;
						fert = 0;
					} else if (hollow > 0.62) {
						t = Tile.TileType.TYPE_SPHAGNUM;
						fert = 0.35;
					} else if (detail > 0.60) {
						t = Tile.TileType.TYPE_SEDGE;
						fert = 0.30;
					} else {
						t = Tile.TileType.TYPE_PEAT;
						fert = 0;
					}
				} else if (moist > b.waterMoist - 0.10 && wet < b.waterElev + 0.07) {
					t = Tile.TileType.TYPE_MUD;
					fert = 0.30; // marshy shore, slows movement
				} else if (moist > b.coverMoist && detail > b.coverCut) {
					t = Tile.TileType.TYPE_COVER;
					fert = 0.90; // thickets: lush, and they block line of sight
				} else if (elev > b.sandElev && moist < b.sandMoist) {
					// A sand pan, with treacherous quicksand pockets where the
					// detail noise peaks — and, in the band between, the thorn
					// scrub that is the dry country's only cover. The desert
					// had none at all: a hunter there had nowhere to wait, and
					// the cactus is by its own description too narrow to hide
					// behind. Which regions get a pan at all is theirs to say:
					// the badlands are mostly this, and the wetland has none.
					t = detail > 0.78 ? Tile.TileType.TYPE_QUICKSAND
							: detail > 0.44 && detail < 0.58 ? Tile.TileType.TYPE_SCRUB
							: Tile.TileType.TYPE_SAND;
					// And the cactus, which until now existed everywhere except in
					// the world: it had a tile type, a painter, a ramp row and a
					// catalog entry, and demo() never placed one. Four seeds
					// checked, not a single cactus in any of them -- the desert's
					// one STANDING plant was art nobody had ever seen.
					//
					// Scattered on a FAST field rather than carved out of `detail`
					// like its neighbours. A cactus is a specimen where the scrub
					// is a field, so it wants a thin slice -- and a thin slice of a
					// slow noise is an isoline, which is to say a contour: the
					// first attempt put them in tidy rows across the pan and read
					// as an orchard someone had planted. A fast field thresholded
					// high scatters instead of contouring. Only plain sand is
					// eligible, so a cactus never displaces the pan's cover or
					// stands in quicksand.
					if (t == Tile.TileType.TYPE_SAND
							&& Utils.noise2(x + 2200, y + 60, 0.95) > 0.72) {
						t = Tile.TileType.TYPE_CACTUS;
					}
					fert = 0;
				} else if (elev > 0.58 && moist < b.dustMoist) {
					t = Tile.TileType.TYPE_FLOOR;
					fert = 0.0; // dry high ground: bare dirt, no grass, no food
				} else {
					// Meadow, and its richness is the story the ground tells:
					// fertility runs the whole band from thin scrub on the dry
					// margins to prime pasture in the damp hollows, following
					// the same moisture that decides where water and thicket
					// go — so a walk toward the lakes is a walk into greener
					// ground. The band starts at the art's bare threshold
					// (GroundTextures.SWARD_BARE), so the poorest living
					// pasture is exactly where the baked sward begins to close
					// over the earth, and a little detail noise breaks the
					// gradient up so richness reads as patches, not as bands.
					// Kept mean-neutral against the old narrow band, so the
					// world holds as much food as before — just spread far more
					// unevenly, which is what makes a habitat worth choosing.
					fert = b.fertBase + b.fertGain * moist + 0.08 * (detail - 0.5);
					fert = fert < 0 ? 0 : (fert > 1 ? 1 : fert);
					// The damp, rank end of the meadow stands up into tall
					// grass: the step the surface was missing between open
					// ground and a closed thicket. It keeps the fertility this
					// band would have given it and grazes exactly like the
					// meadow, so the herd's food is where it was — only now
					// some of it is somewhere a body can lie down.
					t = moist > 0.48 && detail > 0.56
							? Tile.TileType.TYPE_TALLGRASS : Tile.TileType.TYPE_FLOOR;
				}
				w.setTile(x, y, SURFACE_Z, t);
				w.getTile(x, y, SURFACE_Z).setFertility(fert);
				w.getTile(x, y, SURFACE_Z).setFlora(surfaceFlora(t, x, y, moist));
			}
		}

		// ---- rivers: droplet walks down the same elevation field the biomes
		// read, so water runs out of the highlands, through the meadows, and
		// into the lakes (WORLDGEN-RESEARCH.md #2) ----
		carveRivers(w, cols, rows, elevation, regions);

		// ---- the floors under the first cave start as solid rock: the world's
		// own fill leaves a third of every floor above the bottom as holes,
		// and only the floors a pass writes in full are rid of them ----
		for (int z = DEEP_Z + 1; z < CAVE_Z; z++) {
			for (int x = 0; x < cols; x++) {
				for (int y = 0; y < rows; y++) {
					w.setTile(x, y, z, Tile.TileType.TYPE_WALL);
				}
			}
		}

		// ---- cave: underground caverns carved from solid rock ----
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				double cave = Utils.noise2(x + 210, y + 770, 0.11);
				double pool = Utils.noise2(x + 1300, y + 90, 0.13);
				CaveBiome cb = CaveBiome.under(regions.at(x, y));
				Tile.TileType t;
				if (x < 1 || y < 1 || x >= cols - 1 || y >= rows - 1) {
					t = Tile.TileType.TYPE_WALL; // sealed edge
				} else if (cb.hollow(x, y, cave)) {
					// Pool cores are water; the damp ground skirting a pool grows
					// bioluminescent fungus beds (the caves' only food); the
					// driest stone sprouts crystal clusters and, in the odd
					// geothermal pocket, vent mouths; the rest is bare stone.
					// What the cave grows is the surface's to say (CaveBiome).
					double deep = Utils.noise2(x + 40, y + 1500, 0.3);
					if (pool > cb.water) {
						t = Tile.TileType.TYPE_WATER;
					} else if (pool > cb.fungus) {
						t = Tile.TileType.TYPE_FUNGUS;
					} else if (pool < cb.crystal) {
						// Crystal fields grade by density from the core out: a
						// blocking formation spine, a packed bed that slows a
						// wader, then loose shards on ordinary stone.
						t = pool < cb.crystal * 0.39 ? Tile.TileType.TYPE_CRYSTAL
								: pool < cb.crystal * 0.7 ? Tile.TileType.TYPE_CRYSTAL_BED
								: Tile.TileType.TYPE_CRYSTAL_SPARSE;
					} else if (pool < cb.dry) {
						// A dry cave's floor is the sand the surface above it is
						// made of, sifted down. (Salt pans are the underdark's.)
						t = Tile.TileType.TYPE_SAND;
					} else if (deep > cb.vent) {
						t = Tile.TileType.TYPE_VENT;
					} else {
						// No pits by chance: a way down is a formation with a
						// reason and a landing (cutVerticalFormations).
						t = Tile.TileType.TYPE_STONE;
					}
				} else {
					t = Tile.TileType.TYPE_WALL; // solid rock
				}
				w.setTile(x, y, CAVE_Z, t);
				// Fungus beds hold moderate food; nothing else grows underground.
				w.getTile(x, y, CAVE_Z).setFertility(
						t == Tile.TileType.TYPE_FUNGUS ? 0.6 : 0);
			}
		}

		// ---- cellular-automata polish: a couple of rounds over the cave's
		// wall/floor boundary rounds cavern edges organically and merges
		// near-touching pockets, so less ends up sealed later. Only plain rock
		// and plain stone flip; pools, fungus, crystal, vents and pits keep
		// their ground truth (WORLDGEN-RESEARCH.md #3). ----
		smoothCave(w, cols, rows);

		// ---- wire the levels together so every area is reachable ----
		connectLevels(w, cols, rows);

		// ---- a buried installation: someone built down here, once ----
		int[] facility = buryInstallation(w, cols, rows, regions);

		// ---- the underdark: natural caverns on the bottom level, so the rock
		// under the caves is a place and not a backstop. Carved only from
		// virgin rock (the plant floor and its stairwell are already down
		// there and are not touched), then tied into the world with cut
		// stairwells wherever cave floor sits over cavern floor ----
		// ---- the two cave floors under the first: caves of the same kind as
		// the one above them (the surface decides what a cave grows), carved
		// from virgin rock round the plant, which is already down there ----
		carveMiddleCaves(w, cols, rows, regions, CAVE2_Z);
		carveMiddleCaves(w, cols, rows, regions, CAVE3_Z);
		carveDeepCaverns(w, cols, rows, regions);
		// Top down, so each floor is tied to the one above before the one
		// below is tied to it.
		linkCaverns(w, cols, rows, CAVE_Z, CAVE2_Z);
		linkCaverns(w, cols, rows, CAVE2_Z, CAVE3_Z);
		linkDeepCaverns(w, cols, rows);
		if (facility != null) {
			layDeepLine(w, cols, rows, facility[0], facility[1], regions);
		}

		// ---- the ravine: a gorge torn through the surface, with the caves
		// showing through it -- carved last so it can keep clear of everything
		// the passes above placed. Where the cave under the cut is solid rock
		// the gorge keeps going, through both levels, down to the underdark ----
		carveRavine(w, cols, rows);

		// ---- sinkholes and chasms: the ways down that the rock itself makes ----
		cutVerticalFormations(w, cols, rows, regions);

		// ---- final connectivity repair: the underdark and the gorge were
		// carved after connectLevels' seal, so flood the world once more from
		// the (single, certified) mainland and seal whatever the new terrain
		// left unreachable — a cavern no stairwell found is rock again ----
		resealFromSurface(w, cols, rows);

		// ---- shallows: every shore-touching STANDING water tile becomes a
		// walkable, wading fringe, so lakes have fords instead of hard edges.
		// Moving water is a river: its brook, the reach the carver lays at a
		// brook's pace, is wadeable the whole way, and the channel below it
		// keeps its depth with the fords the carver laid across it. Fringed
		// like a lake, a two-tile channel was shallows end to end. Done here,
		// after the gorge and the links between floors, rather than by the
		// carver: a brook that was wadeable when the floors were linked moved
		// the links, and with them everything drawn after ----
		for (int z = CAVE3_Z; z <= SURFACE_Z; z++) {
			java.util.ArrayList<int[]> shore = new java.util.ArrayList<int[]>();
			for (int x = 1; x < cols - 1; x++) {
				for (int y = 1; y < rows - 1; y++) {
					if (w.getTile(x, y, z).getType() != Tile.TileType.TYPE_WATER) {
						continue;
					}
					int f = w.getFlow(x, y, z);
					boolean brook = (f & 3) != 0 && World.flowSpeed(f) == World.FLOW_STREAM
							&& !World.flowFalls(f) && !World.flowPlunge(f);
					if ((f & 3) != 0 && !brook) {
						continue; // the channel keeps its depth
					}
					// A brook is waded where it touches walkable ground, as a lake
					// is fringed: a stub of brook locked in rock stays deep, or the
					// skyline would cut a ramp down onto a pocket with no way out.
					for (int k = 0; k < 4; k++) {
						int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0);
						int ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
						Tile.TileType n = w.getTile(nx, ny, z).getType();
						if (n != Tile.TileType.TYPE_WATER && n != Tile.TileType.TYPE_SHALLOWS
								&& w.getTile(nx, ny, z).isWalkable()) {
							shore.add(new int[] { x, y });
							break;
						}
					}
				}
			}
			for (int[] p : shore) {
				w.setTile(p[0], p[1], z, Tile.TileType.TYPE_SHALLOWS);
				w.getTile(p[0], p[1], z).setFertility(0);
			}
		}
		// ---- the wetland's meres: wide, standing and shallow, deep only in
		// the middle of a large one. A wetland was lakes with a one-tile
		// wading fringe, as deep as any lake: the region read as water to go
		// round. Now its water is waded up to WETLAND_WADE tiles out from the
		// shore, so a mere narrower than twice that can be crossed anywhere ----
		{
			int[] out = new int[cols * rows];
			java.util.Arrays.fill(out, Integer.MAX_VALUE);
			java.util.ArrayDeque<Integer> front = new java.util.ArrayDeque<Integer>();
			for (int x = 0; x < cols; x++) {
				for (int y = 0; y < rows; y++) {
					// Measured from ground a body stands on, not from any shore:
					// out from a bog pool's or a rock's edge, the wading led
					// nowhere, and a mere ringed by pools became shallows no one
					// could reach -- on seed 1 a table's ramp stood on one.
					Tile.TileType t = w.getTile(x, y, SURFACE_Z).getType();
					if (t != Tile.TileType.TYPE_WATER && t != Tile.TileType.TYPE_SHALLOWS
							&& w.getTile(x, y, SURFACE_Z).isWalkable()) {
						out[y * cols + x] = 0;
						front.add(y * cols + x);
					}
				}
			}
			while (!front.isEmpty()) {
				int i = front.poll();
				int x = i % cols, y = i / cols;
				for (int k = 0; k < 4; k++) {
					int nx = x + Tile.dirDx(k), ny = y + Tile.dirDy(k);
					if (nx >= 0 && ny >= 0 && nx < cols && ny < rows && out[ny * cols + nx] > out[i] + 1
							&& isWet(w, nx, ny, SURFACE_Z)) {
						out[ny * cols + nx] = out[i] + 1;
						front.add(ny * cols + nx);
					}
				}
			}
			for (int x = 1; x < cols - 1; x++) {
				for (int y = 1; y < rows - 1; y++) {
					if (w.getTile(x, y, SURFACE_Z).getType() == Tile.TileType.TYPE_WATER
							&& w.getFlow(x, y, SURFACE_Z) == 0 && regions.at(x, y) == WETLAND
							&& out[y * cols + x] <= WETLAND_WADE) {
						w.setTile(x, y, SURFACE_Z, Tile.TileType.TYPE_SHALLOWS);
						w.getTile(x, y, SURFACE_Z).setFertility(0);
					}
				}
			}
		}
		// Last, so it reads the FINAL surface: every pass that could carve a
		// hilltop away (the ravine, the installation's shell, both seals) has
		// already run, and a summit is only raised where rock actually survived
		// under it.
		raiseSkyline(w, cols, rows, elevation);
		raiseSprings(w, cols, rows, elevation);
		// ---- fords: no stretch of river is far from a place to wade it ----
		// After the springs, whose rivers and pools change where a river can
		// be waded; the skyline never reads water, so it can come before.
		// After every pass that shapes the water or builds across it, so every
		// river end they left pointing at ground is stilled; before the fords,
		// which only wade what is there and measure the river as it will stay.
		stillDeadEnds(w, cols, rows);
		// And every reach of river rises somewhere: one built across has its
		// lower reach rise past the cut.
		everyRiverRises(w, cols, rows);
		// And no spring rises at the lip of a drop the passes after it opened.
		springsClearOfDrops(w, cols, rows);
		layFords(w, cols, rows, SURFACE_Z);
		joinAcrossWater(w, cols, rows, SURFACE_Z);
		drownSurfacePockets(w, cols, rows);
		sealSkyPockets(w, cols, rows);
		// Last of all: the trees and big shrubs stand on the finished ground.
		dressTheTables(w, cols, rows);
		plantFlora(w, cols, rows, SURFACE_Z);
		return w;
	}

	/**
	 * Which large plants each ground grows, and how readily: per tile, before the
	 * grove field and the spacing thin them. Meadow is broadleaf country with the
	 * odd shrub; the thicket is dark oak, and monstera where it is humid; rocky
	 * grassland and bare stone carry conifers; sand and scrub the flat-topped
	 * acacia; the wet margins monstera; the bog the flytrap, which grows nowhere
	 * else. Fractions of a tile -- a few in a hundred -- because a tree is a
	 * landmark, not a texture.
	 */
	private static Object[][] floraFor(Tile.TileType t, boolean humid) {
		switch (t) {
		case TYPE_FLOOR:
			return new Object[][] { { Flora.Kind.BROADLEAF, 0.022 }, { Flora.Kind.SHRUB, 0.010 }, { Flora.Kind.BERRY, 0.006 } };
		case TYPE_TALLGRASS:
			return new Object[][] { { Flora.Kind.SHRUB, 0.025 }, { Flora.Kind.BROADLEAF, 0.010 }, { Flora.Kind.BERRY, 0.006 } };
		case TYPE_COVER:
			return humid ? new Object[][] { { Flora.Kind.MONSTERA, 0.035 }, { Flora.Kind.OAK, 0.040 } }
					: new Object[][] { { Flora.Kind.OAK, 0.070 }, { Flora.Kind.SHRUB, 0.010 } };
		case TYPE_ROCKY:
			return new Object[][] { { Flora.Kind.CONIFER, 0.030 }, { Flora.Kind.SHRUB, 0.010 } };
		case TYPE_STONE:
		case TYPE_RUBBLE:
			return new Object[][] { { Flora.Kind.CONIFER, 0.010 } };
		case TYPE_SAND:
			return new Object[][] { { Flora.Kind.ACACIA, 0.010 } };
		case TYPE_SCRUB:
			return new Object[][] { { Flora.Kind.ACACIA, 0.020 } };
		case TYPE_MUD:
		case TYPE_REEDS:
			return new Object[][] { { Flora.Kind.MONSTERA, 0.025 } };
		case TYPE_PEAT:
		case TYPE_SPHAGNUM:
		case TYPE_SEDGE:
		case TYPE_MIRE:
			return new Object[][] { { Flora.Kind.FLYTRAP, 0.050 } };
		default:
			return null;
		}
	}

	/** Natural open ground a plant's crown may stand over: none of it built,
	 *  open water, a drop, rock, or a climb. */
	private static boolean floraGround(Tile.TileType t) {
		switch (t) {
		case TYPE_FLOOR, TYPE_TALLGRASS, TYPE_COVER, TYPE_ROCKY, TYPE_STONE, TYPE_RUBBLE, TYPE_SAND, TYPE_SCRUB,
				TYPE_MUD, TYPE_REEDS, TYPE_PEAT, TYPE_SPHAGNUM, TYPE_SEDGE, TYPE_MIRE:
			return true;
		default:
			return false;
		}
	}

	/** How far apart two feet must stand, in art-px: a tree claims three tiles
	 *  of ground, anything lower two. Two plants keep the mean of their claims. */
	public static final int FLORA_TREE_SPACING = 36, FLORA_LOW_SPACING = 22;
	/** The grove field's scale: one swell of woodland and clearing every
	 *  dozen tiles or so, so trees gather rather than sprinkle. */
	private static final double FLORA_GROVE_FREQ = 0.085;
	/** Where on the grove field woodland begins, and how much denser it is
	 *  there: a steep edge, so trees stand in woods with clearings between
	 *  rather than sprinkled evenly at a lower density. */
	private static final double FLORA_GROVE_EDGE = 0.5, FLORA_GROVE_GAIN = 3.0;

	/**
	 * The trees and big shrubs, placed on one level by its ground.
	 *
	 * <p>Each candidate tile asks its ground what grows there ({@link #floraFor})
	 * and draws one hash: under the summed chances, scaled by the grove field --
	 * a smooth noise that makes woods and clearings -- it grows the kind its share
	 * of the sum points to. A plant needs its whole footprint on natural ground
	 * (a tree's crown overhangs the row north of its foot and a tile either side)
	 * and nothing within two tiles of a climb, whose foot it would hide. Then the
	 * candidates are taken in a hashed order and kept only where nothing already
	 * kept stands too close. All of it is coordinate hashes: no RNG is drawn, so
	 * nothing generated before this sees a different world for it.
	 */
	static void plantFlora(World w, int cols, int rows, int z) {
		int A = GroundTextures.ART;
		java.util.ArrayList<long[]> cand = new java.util.ArrayList<long[]>(); // {priority, x, y, kind}
		for (int y = 3; y < rows - 3; y++) {
			for (int x = 3; x < cols - 3; x++) {
				Tile.TileType t = w.getTile(x, y, z).getType();
				boolean humid = false;
				for (int dy = -3; dy <= 3 && !humid; dy++) {
					for (int dx = -3; dx <= 3; dx++) {
						Tile.TileType n = w.getTile(x + dx, y + dy, z).getType();
						if (n == Tile.TileType.TYPE_WATER || n == Tile.TileType.TYPE_SHALLOWS
								|| n == Tile.TileType.TYPE_REEDS) {
							humid = true;
							break;
						}
					}
				}
				Object[][] grows = floraFor(t, humid);
				if (grows == null) {
					continue;
				}
				double sum = 0;
				for (Object[] g : grows) {
					sum += (Double) g[1];
				}
				double grove = Math.max(0, Math.min(1,
						(Utils.noise2(x + 4100, y + 7300, FLORA_GROVE_FREQ) - FLORA_GROVE_EDGE) / 0.15)) * FLORA_GROVE_GAIN;
				double u = GroundTextures.hash01(x, y, 211);
				if (grove <= 0 || u >= sum * grove) {
					continue;
				}
				// which kind: where the hash falls within the summed chances
				double at = u / grove, acc = 0;
				Flora.Kind kind = (Flora.Kind) grows[grows.length - 1][0];
				for (Object[] g : grows) {
					acc += (Double) g[1];
					if (at < acc) {
						kind = (Flora.Kind) g[0];
						break;
					}
				}
				if (!floraFootprintClear(w, x, y, z, kind.isTree())) {
					continue;
				}
				long pri = (long) (GroundTextures.hash01(x, y, 223) * 1e9);
				cand.add(new long[] { pri, x, y, kind.ordinal() });
			}
		}
		cand.sort((a, b) -> Long.compare(a[0], b[0]));
		java.util.ArrayList<Flora> kept = new java.util.ArrayList<Flora>();
		for (long[] c : cand) {
			int x = (int) c[1], y = (int) c[2];
			Flora.Kind kind = Flora.Kind.values()[(int) c[3]];
			// the foot wanders within its tile, on the lattice
			int gx = x * A + 3 + (int) (GroundTextures.hash01(x, y, 227) * 6);
			int gy = y * A + 4 + (int) (GroundTextures.hash01(x, y, 229) * 5);
			int mine = kind.isTree() ? FLORA_TREE_SPACING : FLORA_LOW_SPACING;
			boolean clear = true;
			for (Flora f : kept) {
				int theirs = f.kind.isTree() ? FLORA_TREE_SPACING : FLORA_LOW_SPACING;
				long need = (mine + theirs) / 2, dx = f.gx - gx, dy = f.gy - gy;
				if (dx * dx + dy * dy < need * need) {
					clear = false;
					break;
				}
			}
			if (clear) {
				kept.add(new Flora(kind, z, gx, gy, GroundTextures.hash01(x, y, 233) < 0.5 ? 0 : 1,
						GroundTextures.hash01(x, y, 239) < 0.5, floraStage(GroundTextures.hash01(x, y, 241))));
			}
		}
		for (Flora f : kept) {
			w.addFlora(f);
		}
	}

	/** How the stages share a stand, seedling to young; the rest are mature. */
	public static final double[] FLORA_STAGE_SHARE = { 0.08, 0.12, 0.22 };

	/** The growth stage a hash in [0, 1) falls on: mostly mature, a tail of young. */
	static int floraStage(double u) {
		double acc = 0;
		for (int s = 0; s < FLORA_STAGE_SHARE.length; s++) {
			acc += FLORA_STAGE_SHARE[s];
			if (u < acc) {
				return s;
			}
		}
		return Flora.STAGES - 1;
	}

	/** Whether a plant footed on tile (x, y) has natural ground under all of
	 *  it, and no climb within two tiles. */
	private static boolean floraFootprintClear(World w, int x, int y, int z, boolean tree) {
		int r = tree ? 1 : 0;
		for (int dy = -1; dy <= 0; dy++) {
			for (int dx = -r; dx <= r; dx++) {
				if (!floraGround(w.getTile(x + dx, y + dy, z).getType())) {
					return false;
				}
			}
		}
		for (int dy = -2; dy <= 2; dy++) {
			for (int dx = -2; dx <= 2; dx++) {
				Tile.TileType t = w.getTile(x + dx, y + dy, z).getType();
				if (t == Tile.TileType.TYPE_RAMPUP || t == Tile.TileType.TYPE_RAMPDOWN) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * The skyline: the storeys above the ground, which are the ground's own
	 * relief.
	 *
	 * <p>A rock wall on the surface is rock a full storey tall, so its top is
	 * floor on the level above -- the same stacking every other pair of floors
	 * has, where the surface's ground stands on the caves' rock. So wherever the
	 * surface is rock, the first storey is a table of rocky ground, and wherever
	 * it is not, the storey is one big hole onto it ({@link #openTheSky}). The
	 * world's border carries up as rock, because the world is bounded by cliffs
	 * and a cliff does not stop at the ground plane.
	 *
	 * <p>The storeys above repeat the rule on the storey below them. An outcrop
	 * whose elevation runs past {@link #RELIEF_TWO} is rock two storeys tall: its
	 * first storey is wall, and the table is on the second; past
	 * {@link #RELIEF_THREE} the same again. Every storey is built in turn, bottom
	 * up -- laid, climbed, joined, opened -- so the climbs onto a storey are cut
	 * from the finished floor of the one below it.
	 *
	 * <p>It used to be a second opinion about the land's height -- summits
	 * where the elevation noise ran past a threshold just above the outcrops',
	 * eroded by one into a table and a ring of rock-wall rim. The two opinions
	 * almost agreed, and every place they did not was wrong: the rim drew as a
	 * masonry wall where a cliff edge belonged, and turned into a hole it put a
	 * hole over rock, which a body falls into and lands on nothing. Reading the
	 * ground directly has neither: a table's edge stands exactly over the
	 * rock's edge, so the drop off it always lands on open ground below.
	 *
	 * <p>Nothing floats, by construction: a table is only ever laid over rock.
	 * And no hole stands over rock: a table that could not be climbed is not
	 * left as a lid with open air above it, it is put back as rock all the way
	 * to the top of the world ({@code column}), a stack a body walks round
	 * rather than a pit it falls into.
	 */
	private static void raiseSkyline(World w, int cols, int rows, double[][] elevation) {
		int[][] height = rockHeight(w, cols, rows, elevation);
		boolean[][] column = new boolean[cols][rows];
		for (int k = 1; k <= SKY_STOREYS; k++) {
			int z = SKY_Z + k - 1;
			layStorey(w, cols, rows, z, k, height, column);
			rampTheSkyline(w, cols, rows, z, column);
			joinTheTables(w, cols, rows, z, k, height, column);
			openTheSky(w, cols, rows, z);
		}
	}

	/**
	 * How many storeys of rock stand over each tile of the ground: none where
	 * the surface is not rock, one for an outcrop, two and three where the
	 * elevation that raised the outcrop runs higher, and the full height at the
	 * world's border. Read off the elevation, not the tiles, so a storey can
	 * tell a base it should build on from rock the lower storey left standing
	 * for its own reasons.
	 */
	private static int[][] rockHeight(World w, int cols, int rows, double[][] elevation) {
		int[][] h = new int[cols][rows];
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				boolean border = x < 2 || y < 2 || x >= cols - 2 || y >= rows - 2;
				if (border) {
					h[x][y] = SKY_STOREYS;
				} else if (w.getTile(x, y, SURFACE_Z).getType() == Tile.TileType.TYPE_WALL) {
					double e = elevation[x][y];
					int relief = 1 + (e > RELIEF_TWO ? 1 : 0) + (e > RELIEF_THREE ? 1 : 0);
					// An outcrop on a step stands its own height above the step.
					int lift = escarpment(x, y, cols, rows);
					h[x][y] = Math.min(SKY_STOREYS, lift > 0 ? lift + relief - 1 : relief);
				}
			}
		}
		return h;
	}

	/**
	 * Lays one storey over the finished storey below it: rock where the
	 * outcrop under this tile is taller still, a table where it tops out here,
	 * open air over everything that is not rock below. Read off the tiles
	 * below rather than the height alone, so a summit is only raised where
	 * rock actually survived under it -- every pass that could carve a
	 * hilltop away has already run.
	 */
	private static void layStorey(World w, int cols, int rows, int z, int k,
			int[][] height, boolean[][] column) {
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				boolean border = x < 2 || y < 2 || x >= cols - 2 || y >= rows - 2;
				boolean rockBelow = w.getTile(x, y, z - 1).getType() == Tile.TileType.TYPE_WALL;
				if (border || column[x][y]) {
					setBare(w, x, y, z, Tile.TileType.TYPE_WALL);
				} else if (!rockBelow) {
					setBare(w, x, y, z, Tile.TileType.TYPE_VOID);
				} else if (height[x][y] > k) {
					setBare(w, x, y, z, Tile.TileType.TYPE_WALL); // the base of a higher table
				} else {
					setBare(w, x, y, z, Tile.TileType.TYPE_ROCKY);
					w.getTile(x, y, z).setFertility(tableFertility(x, y, cols, rows));
				}
			}
		}
	}

	/**
	 * Rock left standing that touches a climbed table on a side is part of it.
	 *
	 * <p>The climbs are cut one table at a time, so a table too small to get a
	 * climb of its own can be put back to rock and then find a later table's
	 * climb laid right beside it -- a spur of walkable ground with a rock stack
	 * against its flank, which is a floor over rock that anything could step
	 * onto, drawn as a wall. Every table still standing after
	 * {@link #rampTheSkyline} has a way up, so whatever touches one is reachable
	 * too: it is floor. What is left is rock that touches no table at all.
	 */
	private static void joinTheTables(World w, int cols, int rows, int z, int k,
			int[][] height, boolean[][] column) {
		boolean grew = true;
		while (grew) {
			grew = false;
			for (int x = 2; x < cols - 2; x++) {
				for (int y = 2; y < rows - 2; y++) {
					if (w.getTile(x, y, z).getType() != Tile.TileType.TYPE_WALL
							|| height[x][y] > k) {
						continue; // not rock, or rock that is the base of a higher table
					}
					for (int d = 0; d < 4; d++) {
						if (w.getTile(x + Tile.dirDx(d), y + Tile.dirDy(d), z).getType()
								== Tile.TileType.TYPE_ROCKY) {
							setBare(w, x, y, z, Tile.TileType.TYPE_ROCKY);
							w.getTile(x, y, z).setFertility(tableFertility(x, y, cols, rows));
							column[x][y] = false; // floor again: nothing stacks over it
							grew = true;
							break;
						}
					}
				}
			}
		}
	}

	/**
	 * The sky is one big hole: every tile of it that is not a table, a climb or
	 * rock is finished as a pit onto the surface.
	 *
	 * <p>Up to here the level is built as open air ({@code TYPE_VOID}), which
	 * the passes above read as "nothing stands here". Open air is drawn by
	 * drawing nothing, so a table met it with no edge at all. The edge of a
	 * mesa is ground breaking off over a drop, and that is the treatment a
	 * pit's mouth already gets -- the land ranks above it and overhangs it in
	 * scalloped laps -- so a hole is what the drop is made of. The floor below
	 * reads through all of it under the pit veil, dark with the height.
	 *
	 * <p>A hole and open air fall the same way ({@link Tile#isDrop}); what
	 * changes for a body is that a hole is a hazard it can SEE, on the channel
	 * that reports pits and water ahead. And because a table covers all the
	 * rock under it, no hole here stands over rock: a body that walks off a
	 * table's edge falls onto the ground at the foot of the cliff.
	 */
	private static void openTheSky(World w, int cols, int rows, int z) {
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				if (w.getTile(x, y, z).getType() == Tile.TileType.TYPE_VOID) {
					setBare(w, x, y, z, Tile.TileType.TYPE_HOLE);
				}
			}
		}
	}

	/** The smallest table that keeps a spring, and how much more table buys
	 *  another; the closest two springs on one table stand. */
	private static final int SPRING_TABLE = 80, SPRING_TILES = 1500, SPRING_GAP = 30, MAX_SPRINGS = 4;
	/** The shortest brook worth a spring, in tiles from it to the lip. */
	private static final int MIN_SPRING_RUN = 5;
	/** What a lip off any edge but the south costs over one off the south, in
	 *  tiles of brook: only a south face is drawn (§4), so a fall down one is
	 *  seen from the ground as well as from the table. */
	private static final double SPRING_FACE_BIAS = 6;

	/**
	 * The rivers that rise on the tables: a spring on a mesa or a step of the
	 * escarpment, a brook across it to the edge, a fall off the cliff into a
	 * plunge pool at the foot, and from the pool a river across the plain --
	 * the same river the ground's own springs feed, carved by the same walker
	 * ({@link #runRiver}). Here because the tables are only raised with the
	 * skyline, near the end; the ground's rivers are carved with the surface.
	 *
	 * <p>Where a table's springs rise and the way each one runs to its lip are
	 * chosen here. The springs go on the tiles farthest from any lip, spaced
	 * apart. The way is the cheapest to a lip, over a cost field with a
	 * smooth noise in it so it meanders, and prefers a south edge: there the
	 * cliff has a face (§4), and the fall is seen running down it from the
	 * ground. A lip needs open ground a storey down to land on, natural and
	 * clear of any climb, or a pool would drown the foot of the ramp up. A
	 * later spring that reaches an earlier one's brook joins it.
	 *
	 * <p>Up on the table it is shallows bar the pool's core, so it walls
	 * nothing off up there; on the plain it keeps a river's depth, and the
	 * fords pass after it guarantees a crossing within reach, as on any river.
	 * Everything is chosen off coordinate noise, never the random stream.
	 */
	private static void raiseSprings(World w, int cols, int rows, double[][] elevation) {
		for (int z = TOP_Z; z >= SKY_Z; z--) {
			boolean[][] seen = new boolean[cols][rows];
			java.util.ArrayList<java.util.ArrayList<int[]>> tables = new java.util.ArrayList<>();
			for (int sx = 0; sx < cols; sx++) {
				for (int sy = 0; sy < rows; sy++) {
					if (!seen[sx][sy] && w.getTile(sx, sy, z).getType() == Tile.TileType.TYPE_ROCKY) {
						java.util.ArrayList<int[]> t = new java.util.ArrayList<int[]>();
						floodPlateau(w, seen, cols, rows, sx, sy, t, z);
						tables.add(t);
					}
				}
			}
			for (java.util.ArrayList<int[]> t : tables) {
				if (t.size() >= SPRING_TABLE) {
					springsOn(w, cols, rows, z, t, elevation);
				}
			}
		}
	}

	private static void springsOn(World w, int cols, int rows, int z, java.util.List<int[]> table,
			double[][] elevation) {
		double[] cost = new double[cols * rows];
		int[][] course = tableCourse(w, cols, rows, z, java.util.Collections.<Integer>emptySet(), cost);
		int[] toward = course[0], lipDir = course[1];
		// The springs: the tiles farthest from any lip, spaced apart.
		java.util.ArrayList<int[]> sites = new java.util.ArrayList<int[]>(table);
		sites.removeIf(p -> cost[p[1] * cols + p[0]] == Double.MAX_VALUE);
		sites.sort((a, b) -> Double.compare(cost[b[1] * cols + b[0]], cost[a[1] * cols + a[0]]));
		int want = Math.min(MAX_SPRINGS, 1 + (table.size() - SPRING_TABLE) / SPRING_TILES);
		java.util.ArrayList<int[]> springs = new java.util.ArrayList<int[]>();
		for (int[] p : sites) {
			if (springs.size() >= want) {
				break;
			}
			boolean clear = true;
			for (int[] s : springs) {
				clear &= (p[0] - s[0]) * (p[0] - s[0]) + (p[1] - s[1]) * (p[1] - s[1]) >= SPRING_GAP * SPRING_GAP;
			}
			int run = 0;
			for (int i = p[1] * cols + p[0]; toward[i] >= 0; i = toward[i]) {
				run++;
			}
			// And not within reach of an edge, or its brook would go straight over;
			// nor beside any drop at all, where water could not rise.
			if (clear && run >= MIN_SPRING_RUN
					&& nearestLip(w, cols, p[0], p[1], z, java.util.Collections.<Integer>emptySet()) == null
					&& !dropNear(w, p[0], p[1], z, SPRING_CLEARANCE)) {
				springs.add(p);
			}
		}
		for (int[] s : springs) {
			runRiver(w, cols, rows, s[0], s[1], z, toward, lipDir);
		}
	}

	/** How near an edge, in steps across a table, a river is drawn straight
	 *  over it rather than on along its table's own way to a lip. */
	private static final int EDGE_REACH = 2;

	/**
	 * A table's own way down: for every tile of the tables on level {@code z}
	 * (rocky ground, or a plunge pool laid on it, {@code pool}), the next step
	 * on the cheapest way to a lip, and at a lip the way over the edge. A lip
	 * is a table tile with open drop beside it and ground a storey down to land
	 * on, natural and clear of any climb; one off a south edge is cheaper, since
	 * only a south face is drawn (§4). The way meanders over a smooth noise.
	 * Returns {toward, lipDir}; {@code cost} is filled with each tile's cost.
	 */
	private static int[][] tableCourse(World w, int cols, int rows, int z, java.util.Set<Integer> pool,
			double[] cost) {
		int[] toward = new int[cols * rows], lipDir = new int[cols * rows];
		java.util.Arrays.fill(cost, Double.MAX_VALUE);
		java.util.Arrays.fill(toward, -1);
		java.util.Arrays.fill(lipDir, -1);
		java.util.PriorityQueue<double[]> q = new java.util.PriorityQueue<double[]>(
				(a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0]) : Double.compare(a[1], b[1]));
		for (int i = 0; i < cols * rows; i++) {
			int x = i % cols, y = i / cols;
			if (w.getTile(x, y, z).getType() != Tile.TileType.TYPE_ROCKY) {
				continue; // a pool is crossed, never poured from
			}
			for (int u = 0; u < 4; u++) {
				if (!lipOver(w, x, y, z, u)) {
					continue;
				}
				double c = Tile.dirDy(u) > 0 ? 0 : SPRING_FACE_BIAS;
				if (c < cost[i]) {
					cost[i] = c;
					lipDir[i] = World.flowDir(Tile.dirDx(u), Tile.dirDy(u));
				}
			}
			if (lipDir[i] >= 0) {
				q.add(new double[] { cost[i], i });
			}
		}
		while (!q.isEmpty()) {
			double[] e = q.poll();
			int i = (int) e[1];
			if (e[0] > cost[i]) {
				continue;
			}
			int x = i % cols, y = i / cols;
			for (int u = 0; u < 4; u++) {
				int nx = x + Tile.dirDx(u), ny = y + Tile.dirDy(u), j = ny * cols + nx;
				if (!onTable(w, nx, ny, z, pool, cols)) {
					continue;
				}
				double c = cost[i] + 1 + 2 * Utils.noise2(nx + 5100, ny + 2300, 0.15);
				if (c < cost[j]) {
					cost[j] = c;
					toward[j] = i;
					q.add(new double[] { c, j });
				}
			}
		}
		return new int[][] { toward, lipDir };
	}

	/** A tile a river crosses a table on: its rocky ground, or the pool it fell into. */
	private static boolean onTable(World w, int x, int y, int z, java.util.Set<Integer> pool, int cols) {
		return w.getTile(x, y, z).getType() == Tile.TileType.TYPE_ROCKY || pool.contains(y * cols + x);
	}

	/** Whether water at (x, y, z) could pour over an edge beside it: the rule a
	 *  river on a table goes over by ({@link #lipOver}), and the one its check
	 *  reads. Without {@code ontoWater} only an edge onto ground counts: still
	 *  water at a cliff's foot can still after a river has passed (a reach
	 *  stilled where it ran into a ramp), but ground never becomes a landing
	 *  later, so only the ground half can be checked in a finished world. */
	public static boolean edgeBeside(World w, int x, int y, int z, boolean ontoWater) {
		for (int u = 0; u < 4; u++) {
			int hx = x + Tile.dirDx(u), hy = y + Tile.dirDy(u);
			if (lipOver(w, x, y, z, u) && (ontoWater || !isWet(w, hx, hy, z - 1))) {
				return true;
			}
		}
		return false;
	}

	/** Whether water at (x, y, z) can pour over the edge in direction {@code u}:
	 *  open drop beside it, and somewhere a storey down for it to land. */
	private static boolean lipOver(World w, int x, int y, int z, int u) {
		int hx = x + Tile.dirDx(u), hy = y + Tile.dirDy(u);
		return w.getTile(hx, hy, z).getType() == Tile.TileType.TYPE_HOLE && fallLands(w, hx, hy, z - 1);
	}

	/**
	 * Where a fall may land: still water -- a lake at the cliff's foot takes it
	 * as it is, and is no more in anyone's way than it was -- or any ground the
	 * surface grows by nature, bog and scrub included, so long as it is not a
	 * climb or right beside one. Held to {@link #pourable}'s eight kinds of
	 * ground two tiles off every ramp, an escarpment with a ramp every few
	 * tiles had hardly an edge a river could go over, and a table's river ran
	 * thirty tiles along one. What two tiles guarded against is kept another
	 * way: near a climb the pool's core is shallows ({@link #layPlungePool}),
	 * so a pool on a ramp's approach is waded, never a wall across it.
	 */
	private static boolean fallLands(World w, int x, int y, int z) {
		Tile.TileType t = w.getTile(x, y, z).getType();
		if (t == Tile.TileType.TYPE_WATER || t == Tile.TileType.TYPE_SHALLOWS) {
			return w.getFlow(x, y, z) == 0; // still water; not across a river's current
		}
		return naturalGround(t) && !nearClimb(w, x, y, z, 1);
	}

	/**
	 * The shortest way over an edge within {@link #EDGE_REACH} steps of (x, y)
	 * across its table, or null if there is none: {next tile, or -1 to pour
	 * from here; the way over the edge from the lip}. Nearest first; at one
	 * distance a south edge first, whose face is drawn (§4).
	 */
	private static int[] nearestLip(World w, int cols, int x, int y, int z, java.util.Set<Integer> pool) {
		java.util.HashMap<Integer, Integer> first = new java.util.HashMap<Integer, Integer>(); // tile -> first step
		java.util.ArrayList<Integer> ring = new java.util.ArrayList<Integer>();
		int here = y * cols + x;
		first.put(here, -1);
		ring.add(here);
		for (int depth = 0; depth <= EDGE_REACH && !ring.isEmpty(); depth++) {
			int[] best = null;
			for (int c : ring) {
				int cx = c % cols, cy = c / cols;
				if (pool.contains(c) || c != here && w.getTile(cx, cy, z).getType() != Tile.TileType.TYPE_ROCKY) {
					continue; // a pool is crossed, never poured from; the river's own tile is already water
				}
				for (int u = 0; u < 4; u++) {
					if (!lipOver(w, cx, cy, z, u)) {
						continue;
					}
					boolean south = Tile.dirDy(u) > 0;
					if (best == null || south && best[2] == 0) { // the first found, unless a south edge is as near
						best = new int[] { first.get(c), World.flowDir(Tile.dirDx(u), Tile.dirDy(u)), south ? 1 : 0 };
					}
				}
			}
			if (best != null) {
				return new int[] { best[0], best[1] };
			}
			java.util.ArrayList<Integer> nextRing = new java.util.ArrayList<Integer>();
			for (int c : ring) {
				int cx = c % cols, cy = c / cols;
				for (int u = 0; u < 4; u++) {
					int nx = cx + Tile.dirDx(u), ny = cy + Tile.dirDy(u), j = ny * cols + nx;
					if (!first.containsKey(j) && onTable(w, nx, ny, z, pool, cols)) {
						first.put(j, c == here ? j : first.get(c));
						nextRing.add(j);
					}
				}
			}
			ring = nextRing;
		}
		return null;
	}

	/**
	 * A plunge pool where a fall lands at (hx, hy, z): water at the core -- or
	 * shallows, where a climb is near or the fall lands on shallows already --
	 * and shallows round it wherever the ground can take them. The core carries
	 * the way the fall travelled, and the face flag where rock stands under
	 * the lip -- the fall comes down that rock's face.
	 */
	private static void layPlungePool(World w, int hx, int hy, int z, int d) {
		for (int dy = -1; dy <= 1; dy++) {
			for (int dx = -1; dx <= 1; dx++) {
				int px = hx + dx, py = hy + dy;
				boolean core = dx == 0 && dy == 0;
				if (!core && (!pourable(w, px, py, z) || w.getFlow(px, py, z) != 0)) {
					continue;
				}
				// The core is deep, unless a climb is near: there it is shallows, waded
				// like the ring, so a pool on a ramp's approach never closes it.
				Tile.TileType was = w.getTile(px, py, z).getType();
				boolean deep = core && (was == Tile.TileType.TYPE_WATER
						|| was != Tile.TileType.TYPE_SHALLOWS && !nearClimb(w, px, py, z, 2));
				setBare(w, px, py, z, deep ? Tile.TileType.TYPE_WATER : Tile.TileType.TYPE_SHALLOWS);
				if (core) {
					boolean face = w.getTile(hx - World.FLOW_DX[d], hy - World.FLOW_DY[d], z).getType()
							== Tile.TileType.TYPE_WALL;
					w.setFlow(px, py, z, d, face ? World.FLOW_FACE : World.FLOW_STILL, true, World.FLOW_PLUNGE);
				} else {
					w.setFlow(px, py, z, 0, World.FLOW_STILL, false, World.FLOW_PLUNGE);
				}
			}
		}
	}

	/** Natural open ground a fall can land on or a brook run over: not water,
	 *  not built, and nowhere near a climb, whose foot it would drown. */
	private static boolean pourable(World w, int x, int y, int z) {
		switch (w.getTile(x, y, z).getType()) {
		case TYPE_FLOOR, TYPE_MUD, TYPE_SAND, TYPE_ROCKY, TYPE_STONE, TYPE_COVER, TYPE_RUBBLE, TYPE_REEDS:
			return !nearClimb(w, x, y, z, 2);
		default:
			return false;
		}
	}

	/** Ground a river walked after the world was built may carve: whatever the
	 *  surface grows by nature -- meadow, scrub, bog, sand, scree -- but not
	 *  water, rock, a drop or anything built, and nowhere near a climb. Wider
	 *  than where a fall may land ({@link #pourable}): a river crossing the
	 *  plain meets every kind of ground, and walled in by tall grass and
	 *  scrub, one fell from its table and stood in a pond two tiles on. */
	private static boolean riverable(World w, int x, int y, int z) {
		return naturalGround(w.getTile(x, y, z).getType()) && !nearClimb(w, x, y, z, 2);
	}

	/** Ground the surface grows by nature: not water, rock, a drop or anything built. */
	private static boolean naturalGround(Tile.TileType t) {
		switch (t) {
		case TYPE_FLOOR, TYPE_MUD, TYPE_SAND, TYPE_ROCKY, TYPE_STONE, TYPE_COVER, TYPE_RUBBLE, TYPE_REEDS,
				TYPE_QUICKSAND, TYPE_CACTUS, TYPE_TALLGRASS, TYPE_SCRUB, TYPE_PEAT, TYPE_SPHAGNUM, TYPE_POOL,
				TYPE_MIRE, TYPE_SEDGE:
			return true;
		default:
			return false;
		}
	}

	/** A ramp within {@code r} tiles, on this level or the one above: water
	 *  laid here would drown the foot of a climb, or lap the head of one. */
	private static boolean nearClimb(World w, int x, int y, int z, int r) {
		for (int l = z; l <= z + 1; l++) {
			for (int dy = -r; dy <= r; dy++) {
				for (int dx = -r; dx <= r; dx++) {
					Tile.TileType t = w.getTile(x + dx, y + dy, l).getType();
					if (t == Tile.TileType.TYPE_RAMPUP || t == Tile.TileType.TYPE_RAMPDOWN) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/** The thin sward a wind-scoured mesa top keeps — well under the meadows
	 *  below, so the climb buys grazing that is real but never better than
	 *  staying down. */
	private static final double PLATEAU_FERTILITY = 0.45;

	/** The smallest table worth a climb. A handful of tiles up a ramp is a
	 *  landing, not a place, and every one of them costs a ramp cut through the
	 *  rim. */
	private static final int MIN_PLATEAU = 8;

	/**
	 * Ramps from the surface up onto the plateaus, and the demolition of every
	 * plateau that could not get one.
	 *
	 * <p>The sky was previously walls and void alone: there was nothing up
	 * there to stand on, so the level existed only as the thing that cast the
	 * skyline. Giving summits tables is half the change; this is the half that
	 * makes them part of the world, because a table with no way onto it is
	 * scenery with a floor texture. Any plateau that ends up without a ramp is
	 * put back to rim stone rather than left hanging — an unreachable walkable
	 * region is exactly what {@code WorldAudit.connectivity} exists to catch,
	 * and it would be right to.
	 */
	private static void rampTheSkyline(World w, int cols, int rows, int z, boolean[][] column) {
		boolean[][] seen = new boolean[cols][rows];
		for (int sx = 0; sx < cols; sx++) {
			for (int sy = 0; sy < rows; sy++) {
				if (seen[sx][sy] || w.getTile(sx, sy, z).getType() != Tile.TileType.TYPE_ROCKY) {
					continue;
				}
				java.util.ArrayList<int[]> table = new java.util.ArrayList<int[]>();
				floodPlateau(w, seen, cols, rows, sx, sy, table, z);
				int want = table.size() < MIN_PLATEAU ? 0
						: Math.max(1, table.size() / TILES_PER_SKY_RAMP);
				boolean cliff = false;
				for (int[] p : table) {
					if (escarpment(p[0], p[1], cols, rows) >= z - SKY_Z + 1) {
						cliff = true; // this table is (at least partly) a step of the escarpment
						break;
					}
				}
				int cut = 0;
				if (want > 0) {
					cut = climbPlateau(w, cols, rows, seen, table, want, z, cliff);
				}
				if (cut == 0) {
					// Too small, or nowhere round it to cut a climb: left as the
					// rock it stands on. Rock over rock, never a hole over rock,
					// and never a floor nothing can walk onto.
					for (int[] p : table) {
						setBare(w, p[0], p[1], z, Tile.TileType.TYPE_WALL);
						column[p[0]][p[1]] = true; // and rock on every storey above
					}
				}
			}
		}
	}

	/** How much table buys another way up. A plateau is a destination rather
	 *  than a corridor, so this is far more generous than the underdark's
	 *  figure — two ramps onto a big mesa is enough for it not to be a trap. */
	private static final int TILES_PER_SKY_RAMP = 45;

	/** Collects one plateau's tiles, four-connected. */
	private static void floodPlateau(World w, boolean[][] seen, int cols, int rows,
			int sx, int sy, java.util.List<int[]> out, int z) {
		java.util.Deque<int[]> q = new java.util.ArrayDeque<int[]>();
		q.add(new int[] { sx, sy });
		seen[sx][sy] = true;
		while (!q.isEmpty()) {
			int[] p = q.poll();
			out.add(p);
			for (int d = 0; d < 4; d++) {
				int nx = p[0] + Tile.dirDx(d), ny = p[1] + Tile.dirDy(d);
				if (nx < 0 || ny < 0 || nx >= cols || ny >= rows || seen[nx][ny]) {
					continue;
				}
				if (w.getTile(nx, ny, z).getType() != Tile.TileType.TYPE_ROCKY) {
					continue;
				}
				seen[nx][ny] = true;
				q.add(new int[] { nx, ny });
			}
		}
	}

	/**
	 * Cuts up to {@code want} ramps onto one plateau and returns how many
	 * landed. Sites are taken farthest-apart-first, the same spreading rule the
	 * underdark's stairs use, so two ways up a mesa are on two sides of it.
	 */
	private static int climbPlateau(World w, int cols, int rows, boolean[][] seen,
			java.util.List<int[]> table, int want, int z, boolean cliff) {
		if (cliff) {
			int edge = 0; // the tiles a climb could be cut from: the cliff's length
			for (int[] p : table) {
				for (int u = 0; u < 4; u++) {
					if (hillRun(w, cols, rows, p[0], p[1], u, z) >= 0) {
						edge++;
						break;
					}
				}
			}
			want = Math.max(want, edge / CLIFF_TILES_PER_RAMP);
		}
		java.util.ArrayList<int[]> cut = new java.util.ArrayList<int[]>();
		while (cut.size() < want) {
			int[] bestSite = null;
			long best = Long.MIN_VALUE;
			for (int[] p : table) {
				for (int u = 0; u < 4; u++) {
					int run = hillRun(w, cols, rows, p[0], p[1], u, z);
					if (run < 0) {
						continue;
					}
					long near = 0; // no climb yet: every site is equally far from none
					for (int[] q : cut) {
						long d = (long) (p[0] - q[0]) * (p[0] - q[0])
								+ (long) (p[1] - q[1]) * (p[1] - q[1]);
						near = cut.get(0) == q ? d : Math.min(near, d);
					}
					int gap = cliff ? CLIFF_RAMP_GAP : MIN_SKY_RAMP_GAP;
					if (!cut.isEmpty() && near < (long) gap * gap) {
						continue;
					}
					// Farthest from the climbs already cut; among equals, the
					// shortest spur, so a mesa is entered where its hillside is
					// thinnest rather than wherever the scan reached first.
					long rank = near * 8 - run;
					if (rank > best) {
						best = rank;
						bestSite = new int[] { p[0], p[1], u, run };
					}
				}
			}
			if (bestSite == null) {
				break;
			}
			// A cliff's climbs come in widths: one lane, or two to four, so a
			// herd pressed against the foot goes up as a herd rather than in
			// single file. Which width is hashed off the site, so it is a
			// property of the world and not of the order the sites were found.
			int lanes = cliff ? 1 + (int) (net.hedinger.prototype.engine.GroundTextures.hash01(
					bestSite[0], bestSite[1], 83) * 4) : 1;
			raiseStair(w, cols, rows, seen, bestSite[0], bestSite[1], bestSite[2], bestSite[3], z,
					lanes);
			cut.add(bestSite);
		}
		return cut.size();
	}

	/** The closest two ways up the same mesa may stand. */
	private static final int MIN_SKY_RAMP_GAP = 8;

	/**
	 * How much hillside stands between the plateau tile (px, py) and walkable
	 * ground along {@code -u}, or -1 where no climb can be cut arriving from
	 * that direction.
	 *
	 * <p>What is measured is the run of SOLID SURFACE under open sky. Since the
	 * sky became the ground's own relief -- a table over every tile of rock --
	 * that run is normally zero: a table's edge stands right over the rock's
	 * edge, and the climb's ramp is laid on the open ground at its foot. It was
	 * the band of rock between a summit and the plain when the sky was a second
	 * elevation opinion narrower than the ground's, and a hill of up to
	 * {@link #MAX_HILL_RUN} is still climbed if one turns up.
	 *
	 * <p>Past the hill there must be two tiles of open air over walkable
	 * ground — the slope itself, and the foot it is stepped onto from.
	 */
	private static int hillRun(World w, int cols, int rows, int px, int py, int u, int z) {
		int ax = Tile.dirDx(u), ay = Tile.dirDy(u);
		int run = 0;
		while (run < MAX_HILL_RUN) {
			int ex = px - (run + 1) * ax, ey = py - (run + 1) * ay;
			if (ex < 4 || ey < 4 || ex >= cols - 4 || ey >= rows - 4) {
				return -1;
			}
			if (!w.getTile(ex, ey, z - 1).isSolid()) {
				break; // (ex, ey) is the first open ground: the hill ended one back
			}
			Tile.TileType sky = w.getTile(ex, ey, z).getType();
			if (sky != Tile.TileType.TYPE_WALL && sky != Tile.TileType.TYPE_VOID) {
				return -1; // a climb already cut through here
			}
			run++;
		}
		if (run >= MAX_HILL_RUN) {
			return -1;
		}
		for (int k = 1; k <= 2; k++) {
			int qx = px - (run + k) * ax, qy = py - (run + k) * ay;
			if (qx < 2 || qy < 2 || qx >= cols - 2 || qy >= rows - 2) {
				return -1;
			}
			if (w.getTile(qx, qy, z).getType() != Tile.TileType.TYPE_VOID) {
				return -1;
			}
			Tile.TileType g = w.getTile(qx, qy, z - 1).getType();
			if (!w.getTile(qx, qy, z - 1).isWalkable() || g == Tile.TileType.TYPE_RAMPUP
					|| g == Tile.TileType.TYPE_RAMPDOWN || g == Tile.TileType.TYPE_HOLE) {
				return -1;
			}
		}
		return run;
	}

	/** The longest hillside a climb will run up. Past this the spur stops
	 *  reading as a notch in the mesa's edge and starts reading as a causeway. */
	private static final int MAX_HILL_RUN = 6;

	/**
	 * The climb from the ground up onto a plateau: {@link #sinkStairwell}'s cut
	 * turned the other way up, with the surface as the lower floor and the sky
	 * as the upper one.
	 *
	 * <p>Reading inward along {@code u} from the open plain: the foot, open
	 * ground under open sky; then the slope, one tile that is a climbing ramp
	 * on the ground and a descending ramp in the sky, because a slope is one
	 * piece of ground seen from two floors; then the spur it steps out onto —
	 * the hillside between the slope and the table, raised into walkable
	 * stone — or, where the table's edge stands right over the rock's edge,
	 * the table itself. Nothing overhangs anything: the slope stands over
	 * open ground and the spur over the rock it is the top of. The sky above
	 * the foot is open air, which {@link #openTheSky} finishes as the hole
	 * the drop falls through.
	 */
	private static void raiseStair(World w, int cols, int rows, boolean[][] seen, int px, int py,
			int u, int run, int z, int lanes) {
		int ax = Tile.dirDx(u), ay = Tile.dirDy(u);
		int cx = Tile.dirDx((u + 1) & 3), cy = Tile.dirDy((u + 1) & 3); // across the slope
		// Lanes are laid outward from the site, either side in turn, and a
		// lane is laid only where the hillside is the same as the site's: the
		// same table tile at the top, the same run of rock, open ground past
		// it. A lane the hillside refuses ends the widening on that side.
		int[] order = { 0, 1, -1, 2, -2, 3, -3 };
		boolean plusOk = true, minusOk = true;
		int laid = 0;
		for (int i = 0; i < order.length && laid < lanes; i++) {
			int r = order[i];
			if ((r > 0 && !plusOk) || (r < 0 && !minusOk)) {
				continue;
			}
			int lx = px + r * cx, ly = py + r * cy;
			boolean ok = r == 0 || (lx >= 2 && ly >= 2 && lx < cols - 2 && ly < rows - 2
					&& w.getTile(lx, ly, z).getType() == Tile.TileType.TYPE_ROCKY
					&& hillRun(w, cols, rows, lx, ly, u, z) == run);
			if (!ok) {
				if (r > 0) {
					plusOk = false;
				} else {
					minusOk = false;
				}
				continue;
			}
			laid++;
			int sx = lx - (run + 1) * ax, sy = ly - (run + 1) * ay; // the slope
			setBare(w, sx, sy, z, Tile.TileType.TYPE_RAMPDOWN);
			w.getTile(sx, sy, z).setRampUphill(u);
			setBare(w, sx, sy, z - 1, Tile.TileType.TYPE_RAMPUP);
			w.getTile(sx, sy, z - 1).setRampUphill(u);
			// The spur: the hill's own top, laid as floor from the slope's head
			// to the table. Zero tiles long in the common case, where the climb
			// exits straight onto the table's edge.
			for (int k = 1; k <= run; k++) {
				int nx = lx - k * ax, ny = ly - k * ay;
				setBare(w, nx, ny, z, Tile.TileType.TYPE_ROCKY);
				w.getTile(nx, ny, z).setFertility(tableFertility(nx, ny, cols, rows));
				// Claimed, so the sweep that is still running does not come
				// back and flood the spur as a table of its own — which, being
				// three tiles long, would fail the size test and be demolished,
				// taking the only way onto the mesa with it.
				seen[nx][ny] = true;
			}
		}
	}

	/**
	 * The facility: a two-storey installation buried in the rock, with tram
	 * lines running out of it across both underground levels through the
	 * other sectors.
	 *
	 * <p>Two authored floors on one origin. The HALLS on the cave level are the
	 * entrance — a concourse behind a blast door, the drone rank, the vault,
	 * and an atrium whose floor is open void crossed by gantries, looking down
	 * onto the WORKS on the level below. The works are the plant the halls
	 * keep referring to: the reactor and its coolant loop, the condensers, the
	 * turbine hall under the atrium, the shard workings, and the tram run.
	 * Reading the building means walking it in three dimensions, which is the
	 * one thing a drawing of a floor cannot show.
	 *
	 * <p>This replaced three plans chosen by pocket size — a 22x15 station, an
	 * 18x13 base and a 15x9 annex, each placed arithmetically off its corner
	 * and each requiring a rectangle of solid rock. The rock never offers one
	 * bigger than about 26x17 whatever the map size, so the building could not
	 * grow that way; and a building that may only stand where nothing else is
	 * is a building that stands in the least interesting place. The facility
	 * is sited where it buries the LEAST, and where it does bury a cavern it
	 * lets the cavern in: every stretch of wall a cavern touches gets a
	 * doorway. The buildings are hubs the caves pass through, not obstacles
	 * they stop at.
	 *
	 * <p>Returns the origin, or null on a map too small to hold it. Runs after
	 * {@link #connectLevels}, so the entrance gallery attaches to ground that
	 * is already part of the connected world.
	 */
	private static int[] buryInstallation(World w, int cols, int rows, BiomeMap regions) {
		int[] site = findFacilitySite(w, cols, rows, regions);
		if (site == null) {
			return null;
		}
		int x0 = site[0], y0 = site[1], W = FACILITY_W, H = FACILITY_H;
		stampPlan(w, CAVE_Z, x0, y0, HALLS, true);

		// The vault's steel ring in the halls' plan, and the mouth row: the
		// concourse's second row, so the blast door opens onto the platform.
		int vx = x0 + 1 + 34, vy = y0 + 1 + 1, vh = 6;
		if (!finishBase(w, cols, rows, x0, y0, W, H, vx, vy, vh, y0 + 3)) {
			return null; // un-carved: no way out through the rock
		}
		punchDoors(w, CAVE_Z, x0, y0, W, H);
		w.addPlace(sectorName(HALLS), CAVE_Z, x0, y0, x0 + W - 1, y0 + H - 1);

		// Furnishing: the stack the loader marshals to, on the marshalling
		// deck; the vault's cache, and the hazard standing guard over it.
		for (int i = 0; i < 4; i++) {
			w.spawnEntity(Item.crate(x0 + 1 + 18 + i + 0.5, y0 + 1 + 24 + 0.5, CAVE_Z));
		}
		w.spawnEntity(Item.crate(x0 + 1 + 19 + 0.5, y0 + 1 + 23 + 0.5, CAVE_Z));
		w.spawnEntity(Item.food(x0 + 1 + 36 + 0.5, y0 + 1 + 2 + 0.5, CAVE_Z));
		w.spawnEntity(Item.food(x0 + 1 + 41 + 0.5, y0 + 1 + 4 + 0.5, CAVE_Z));
		w.spawnEntity(Item.hazard(x0 + 1 + 39 + 0.5, y0 + 1 + 4 + 0.5, CAVE_Z));

		// The ceiling: a ventilation shaft from the surface over the concourse,
		// so gravity is the building's third entrance.
		dropShaft(w, x0 + 2, x0 + 28, y0 + 2, y0 + 7);

		// The floor below, joined to this one by every stairwell the two plans
		// can agree on.
		if (sinkWorks(w, cols, rows, x0, y0, W, H)) {
			w.addPlace(sectorName(WORKS), WORKS_Z, x0, y0, x0 + W - 1, y0 + H - 1);
		}

		// The campus: the two sectors that belong to the halls themselves,
		// packed against them and against each other, sharing walls where
		// they can and standing off a corridor's width where they cannot. A
		// site plan of a real complex of this kind is a cluster of boxes with
		// a ragged outline, administration hard up against the labs and the
		// stores tucked beside both.
		Leg[] spilt = packCampus(w, cols, rows, CAVE_Z, x0, y0, W, H, new Leg[] {
				new Leg(0, 0, ADMIN, null), new Leg(0, 0, WAREHOUSE, null) });

		// And the sectors that serve the plant go where the ground serves
		// them, out on track: the coolant reserve by standing water, the
		// biodome under the wetland. See siteSector.
		int[] core = { x0, y0, W, H };
		siteSector(w, cols, rows, CAVE_Z, regions, COOLANT, core);
		siteSector(w, cols, rows, CAVE_Z, regions, BIODOME, core);
		for (Leg a : spilt) {
			siteSector(w, cols, rows, CAVE_Z, regions, a.stop, core);
		}
		return site;
	}

	/** What heat is worth to the plant's site: a footprint whose whole
	 *  surround stands over the fire deep scores this much less, about the
	 *  cost of burying a third of its area in cavern. So the reactor goes to
	 *  the heat unless the heat is under a lake of caves. */
	static final double HEAT_PULL = 420;

	/** How far round its footprint the plant looks for heat below it. */
	static final int HEAT_REACH = 12;

	/** A summed-area table of the tiles that stand over the fire deep, the
	 *  one underdark with magma in it, so the plant's site search can ask
	 *  how much heat lies under any window in four reads. Read off the
	 *  regions, not the tiles: the underdark is carved after the plant. */
	private static int[][] heatTable(BiomeMap regions, int cols, int rows) {
		int[][] t = new int[cols + 1][rows + 1];
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				int f = deepAt(regions, cols, rows, x, y) == DeepBiome.FIRE_DEEP ? 1 : 0;
				t[x + 1][y + 1] = f + t[x][y + 1] + t[x + 1][y] - t[x][y];
			}
		}
		return t;
	}

	/** The share, 0 to 1, of the ground round a footprint that lies over the
	 *  fire deep. */
	static double heatNear(int[][] t, int cols, int rows, int x0, int y0, int W, int H) {
		int ax = Math.max(0, x0 - HEAT_REACH), ay = Math.max(0, y0 - HEAT_REACH);
		int bx = Math.min(cols, x0 + W + HEAT_REACH), by = Math.min(rows, y0 + H + HEAT_REACH);
		int n = t[bx][by] - t[ax][by] - t[bx][ay] + t[ax][ay];
		return n / (double) ((bx - ax) * (by - ay));
	}

	/**
	 * A sector sent out to the ground that suits it, and joined to the
	 * network on its floor by track that finds its own way there.
	 *
	 * <p>The old lines walked straight out of a portal and dropped each stop
	 * at the first place it fitted past thirty tiles. That put every sector a
	 * fixed distance down one heading from the core, so the layout was the
	 * same drawing on every seed and the land had no say in it: a coolant
	 * reserve in dry rock, a biodome under the badlands. The biomes already
	 * say where water stands and where the wet ground is; the buildings
	 * that need those things should stand there.
	 *
	 * <p>So the site is scored first and the track found second. Every
	 * window on the floor where the plan fits clear of other buildings is
	 * scored by what the sector wants nearby ({@link #sectorPull}), less
	 * the cavern it would bury and the distance from the core; then, from
	 * the best site down, the first one track can reach is built, and the
	 * track is laid along the cheapest way to whatever track the floor
	 * already has. Joined to the nearest track and not to the core, the
	 * lines on a floor come out a tree, which is the shortest set of tunnels
	 * that links them all.
	 *
	 * <p>Returns whether it was built. A sector with nowhere to stand is left
	 * out, as a line that ran out of map always left it out.
	 */
	private static boolean siteSector(World w, int cols, int rows, int z, BiomeMap regions,
			String[] plan, int[] core) {
		double ccx = core[0] + core[2] * 0.5, ccy = core[1] + core[3] * 0.5;
		java.util.List<double[]> cands = new java.util.ArrayList<double[]>();
		for (int o = 0; o < 2; o++) {
			Leg leg = o == 0 ? new Leg(1, 0, plan, null) : new Leg(0, 1, plan, null);
			String[] or = oriented(plan, leg);
			int sw = or[0].length() + 2, sh = or.length + 2;
			int t = trackAt(or, o == 1);
			for (int x0 = SITE_MARGIN; x0 + sw <= cols - SITE_MARGIN; x0 += 3) {
				for (int y0 = SITE_MARGIN; y0 + sh <= rows - SITE_MARGIN; y0 += 3) {
					int gap = Math.max(Math.max(core[0] - (x0 + sw), x0 - (core[0] + core[2])),
							Math.max(core[1] - (y0 + sh), y0 - (core[1] + core[3])));
					if (gap < SITE_MIN_GAP || crowded(w, z, x0, y0, sw, sh)) {
						continue;
					}
					int ex = o == 0 ? x0 - 1 : x0 + 1 + t, ey = o == 0 ? y0 + 1 + t : y0 - 1;
					if (!stopFits(w, cols, rows, z, ex, ey, leg, null)
							|| !upperFits(w, z, x0, y0, sw, sh)) {
						continue;
					}
					int buried = 0;
					for (int x = x0; x < x0 + sw; x++) {
						for (int y = y0; y < y0 + sh; y++) {
							if (w.getTile(x, y, z).getType() != Tile.TileType.TYPE_WALL) {
								buried++;
							}
						}
					}
					double d = Math.hypot(x0 + sw * 0.5 - ccx, y0 + sh * 0.5 - ccy);
					double score = buried + d * SITE_DISTANCE
							- sectorPull(w, cols, rows, z, regions, plan, x0, y0, sw, sh)
							+ Utils.noise2(x0 * 5 + 300, y0 * 3 + 800, 0.37) * 10.0;
					cands.add(new double[] { score, o, x0, y0 });
				}
			}
		}
		cands.sort((p, q) -> Double.compare(p[0], q[0]));
		for (int i = 0; i < Math.min(SITE_TRIES, cands.size()); i++) {
			double[] c = cands.get(i);
			int o = (int) c[1], x0 = (int) c[2], y0 = (int) c[3];
			if (buildSited(w, cols, rows, z, plan, core, o, x0, y0)) {
				return true;
			}
		}
		return false;
	}

	/** Whether a window comes within {@link #SITE_SPACING} of a building
	 *  already standing on its floor. */
	private static boolean crowded(World w, int z, int x0, int y0, int sw, int sh) {
		for (World.Place p : w.places()) {
			if (p.z() == z && x0 - SITE_SPACING <= p.x1() && p.x0() <= x0 + sw - 1 + SITE_SPACING
					&& y0 - SITE_SPACING <= p.y1() && p.y0() <= y0 + sh - 1 + SITE_SPACING) {
				return true;
			}
		}
		return false;
	}

	/**
	 * What a sector wants round it, in the same units as cavern buried:
	 * standing water for the coolant reserve, wet ground overhead for the
	 * biodome, crystal for the mine head. Anything else wants nothing and so
	 * stands where it is cheapest and nearest.
	 */
	private static double sectorPull(World w, int cols, int rows, int z, BiomeMap regions,
			String[] plan, int x0, int y0, int sw, int sh) {
		int r = PULL_REACH;
		int ax = Math.max(0, x0 - r), ay = Math.max(0, y0 - r);
		int bx = Math.min(cols, x0 + sw + r), by = Math.min(rows, y0 + sh + r);
		int n = 0, area = (bx - ax) * (by - ay);
		for (int x = ax; x < bx; x++) {
			for (int y = ay; y < by; y++) {
				if (plan == COOLANT) {
					if (w.getTile(x, y, z).getType() == Tile.TileType.TYPE_WATER) {
						n++;
					}
				} else if (plan == BIODOME) {
					if (regions.at(x, y) == WETLAND) {
						n++;
					}
				} else if (plan == MINEHEAD) {
					Tile.TileType t = w.getTile(x, y, z).getType();
					if (t == Tile.TileType.TYPE_CRYSTAL || t == Tile.TileType.TYPE_CRYSTAL_BED
							|| t == Tile.TileType.TYPE_CRYSTAL_SPARSE) {
						n++;
					}
				} else {
					return 0;
				}
			}
		}
		// Water and crystal are sparse, the wetland broad: each is scored by
		// its share of the surround against the share it reaches where it is
		// rich, so one weight serves all three.
		double rich = plan == BIODOME ? 1.0 : plan == COOLANT ? 0.25 : 0.12;
		return SITE_PULL * Math.min(1.0, n / (area * rich));
	}

	/**
	 * Builds a sector on a scored window if track can reach it: the cheapest
	 * route from either end of its own track to the floor's network is found
	 * with the window held as built, then the stop is stamped and the route
	 * laid. False, and nothing touched, where no route exists.
	 */
	private static boolean buildSited(World w, int cols, int rows, int z, String[] plan, int[] core,
			int o, int x0, int y0) {
		Leg east = o == 0 ? new Leg(1, 0, plan, null) : new Leg(0, 1, plan, null);
		String[] or = oriented(plan, east);
		int sw = or[0].length() + 2, sh = or.length + 2;
		int t = trackAt(or, o == 1);
		// The two approaches: the tile outside each portal, and the way the
		// line runs INTO the stop from there.
		int[][] ends = o == 0
				? new int[][] { { x0 - 1, y0 + 1 + t, 1, 0 }, { x0 + sw, y0 + 1 + t, -1, 0 } }
				: new int[][] { { x0 + 1 + t, y0 - 1, 0, 1 }, { x0 + 1 + t, y0 + sh, 0, -1 } };

		// The network: track already laid on this floor outside every
		// building, and the tile outside each of the core's portals.
		boolean[][] net = new boolean[cols][rows];
		java.util.Map<Integer, int[]> portals = new java.util.HashMap<Integer, int[]>();
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				Tile.TileType ty = w.getTile(x, y, z).getType();
				if ((ty == Tile.TileType.TYPE_RAIL || ty == Tile.TileType.TYPE_CATWALK) && !inPlace(w, z, x, y, 0)
						&& railNear(w, z, x, y)) {
					net[x][y] = true;
				}
			}
		}
		for (int d = 0; d < 4; d++) {
			int[] pt = portalOn(d, core[0], core[1], core[2], core[3]);
			int ox = pt[0] + Tile.dirDx(d), oy = pt[1] + Tile.dirDy(d);
			if (inPlace(w, z, ox, oy, 0) || !railOk(w, cols, rows, z, ox, oy)) {
				continue; // that wall has an annex against it, or a stair
			}
			net[ox][oy] = true;
			portals.put(ox * rows + oy, pt);
		}

		java.util.List<int[]> path = null;
		int[] from = null;
		for (int[] e : ends) {
			if (net[e[0]][e[1]]) {
				path = new java.util.ArrayList<int[]>();
				from = e;
				break;
			}
		}
		if (path == null) {
			path = routeRail(w, cols, rows, z, ends, net, x0, y0, sw, sh);
			if (path == null) {
				return false;
			}
			from = ends[path.get(0)[2]];
		}
		Leg leg = new Leg(from[2], from[3], plan, null);
		stampStop(w, z, from[0], from[1], leg, null);
		// The route, from the stop out to the network, and a stub out of the
		// far portal so the line reads as running through.
		int px = from[0], py = from[1];
		layRail(w, z, px, py);
		for (int i = 0; i < path.size(); i++) {
			int[] s0 = i == 0 ? new int[] { from[0], from[1] } : path.get(i - 1);
			int[] s1 = path.get(i);
			int dx = Integer.signum(s1[0] - s0[0]), dy = Integer.signum(s1[1] - s0[1]);
			Leg step = new Leg(dx, dy, null, null);
			shoulder(w, z, s0[0], s0[1], step);
			int[] pt = portals.get(s1[0] * rows + s1[1]);
			if (i == path.size() - 1 && pt != null) {
				layRail(w, z, s1[0], s1[1]);
				shoulder(w, z, s1[0], s1[1], step);
				setBare(w, pt[0], pt[1], z, Tile.TileType.TYPE_RAIL);
			} else if (i < path.size() - 1) {
				layRail(w, z, s1[0], s1[1]);
			}
		}
		int[] far = from == ends[0] ? ends[1] : ends[0];
		for (int k = 0, fx = far[0], fy = far[1]; k < TURN_CLEARANCE; k++) {
			if (fx < SITE_MARGIN || fy < SITE_MARGIN || fx >= cols - SITE_MARGIN || fy >= rows - SITE_MARGIN
					|| !layRail(w, z, fx, fy)) {
				break;
			}
			shoulder(w, z, fx, fy, new Leg(-far[2], -far[3], null, null));
			fx -= far[2];
			fy -= far[3];
		}
		return true;
	}

	/** Whether a tile of track has another beside it: a line, not a lone
	 *  portal tile or a catwalk across a pool. */
	private static boolean railNear(World w, int z, int x, int y) {
		for (int d = 0; d < 4; d++) {
			if (w.getTile(x + Tile.dirDx(d), y + Tile.dirDy(d), z).getType() == Tile.TileType.TYPE_RAIL) {
				return true;
			}
		}
		return false;
	}

	/** Whether a tile lies inside a building on its floor, or within
	 *  {@code pad} of one. */
	private static boolean inPlace(World w, int z, int x, int y, int pad) {
		for (World.Place p : w.places()) {
			if (p.z() == z && x >= p.x0() - pad && x <= p.x1() + pad && y >= p.y0() - pad && y <= p.y1() + pad) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The cheapest track from either end of a stop to the network: a
	 * Dijkstra over tile and heading, where open cave is cheapest, rock is
	 * tunnelled at a little more, water is crossed on trestle at a good deal
	 * more, and each turn costs as much as a few tiles, so the line runs
	 * straight unless the ground gives it a reason not to. Never through a
	 * building, a link between floors, or magma. Returns the tiles from the
	 * first step out of the stop to the network tile it meets, the first
	 * entry's third value naming which end it left from; or null.
	 */
	private static java.util.List<int[]> routeRail(World w, int cols, int rows, int z, int[][] ends,
			boolean[][] net, int bx0, int by0, int bw, int bh) {
		boolean[][] blocked = new boolean[cols][rows];
		for (World.Place p : w.places()) {
			if (p.z() != z) {
				continue;
			}
			for (int x = Math.max(0, p.x0() - 1); x <= Math.min(cols - 1, p.x1() + 1); x++) {
				for (int y = Math.max(0, p.y0() - 1); y <= Math.min(rows - 1, p.y1() + 1); y++) {
					blocked[x][y] = true;
				}
			}
		}
		for (int x = Math.max(0, bx0 - 1); x <= Math.min(cols - 1, bx0 + bw); x++) {
			for (int y = Math.max(0, by0 - 1); y <= Math.min(rows - 1, by0 + bh); y++) {
				blocked[x][y] = true;
			}
		}
		int n = cols * rows * 4;
		double[] dist = new double[n];
		int[] prev = new int[n];
		java.util.Arrays.fill(dist, Double.MAX_VALUE);
		java.util.Arrays.fill(prev, -1);
		java.util.PriorityQueue<double[]> q = new java.util.PriorityQueue<double[]>(
				(p, r) -> Double.compare(p[0], r[0]));
		int[] startOf = new int[n];
		for (int e = 0; e < ends.length; e++) {
			int[] s = ends[e];
			// Leaving the stop: the heading is away from it.
			int d = dirOf(-s[2], -s[3]);
			int id = (s[0] * rows + s[1]) * 4 + d;
			if (!railOk(w, cols, rows, z, s[0], s[1])) {
				continue;
			}
			dist[id] = 0;
			startOf[id] = e;
			q.add(new double[] { 0, id });
		}
		int goal = -1;
		while (!q.isEmpty()) {
			double[] top = q.poll();
			int id = (int) top[1];
			if (top[0] > dist[id]) {
				continue;
			}
			int cell = id / 4, d = id % 4, x = cell / rows, y = cell % rows;
			for (int nd = 0; nd < 4; nd++) {
				if (nd == ((d + 2) & 3)) {
					continue;
				}
				int nx = x + Tile.dirDx(nd), ny = y + Tile.dirDy(nd);
				if (nx < 0 || ny < 0 || nx >= cols || ny >= rows) {
					continue;
				}
				int nid = (nx * rows + ny) * 4 + nd;
				if (net[nx][ny]) {
					prev[nid] = id;
					startOf[nid] = startOf[id];
					goal = nid;
					break;
				}
				if (blocked[nx][ny] || !railOk(w, cols, rows, z, nx, ny)) {
					continue;
				}
				double c = top[0] + railCost(w.getTile(nx, ny, z).getType()) + (nd == d ? 0 : RAIL_TURN);
				if (c < dist[nid]) {
					dist[nid] = c;
					prev[nid] = id;
					startOf[nid] = startOf[id];
					q.add(new double[] { c, nid });
				}
			}
			if (goal >= 0) {
				break;
			}
		}
		if (goal < 0) {
			return null;
		}
		java.util.ArrayList<int[]> out = new java.util.ArrayList<int[]>();
		int e = startOf[goal];
		for (int id = goal; prev[id] >= 0; id = prev[id]) {
			int cell = id / 4;
			out.add(new int[] { cell / rows, cell % rows, e });
		}
		java.util.Collections.reverse(out);
		out.get(0)[2] = e;
		return out;
	}

	private static int dirOf(int dx, int dy) {
		for (int d = 0; d < 4; d++) {
			if (Tile.dirDx(d) == dx && Tile.dirDy(d) == dy) {
				return d;
			}
		}
		throw new IllegalArgumentException();
	}

	/** Whether track may be laid on a tile at all. */
	private static boolean railOk(World w, int cols, int rows, int z, int x, int y) {
		if (x < SITE_MARGIN || y < SITE_MARGIN || x >= cols - SITE_MARGIN || y >= rows - SITE_MARGIN) {
			return false;
		}
		Tile.TileType ty = w.getTile(x, y, z).getType();
		return ty != Tile.TileType.TYPE_WALL_CONCRETE && ty != Tile.TileType.TYPE_WALL_STEEL
				&& ty != Tile.TileType.TYPE_MAGMA && ty != Tile.TileType.TYPE_POOL
				&& ty != Tile.TileType.TYPE_DUCT && !isRampOrDrop(ty) && !mustStay(w, z, x, y);
	}

	/** What a tile of track costs on this ground. */
	private static double railCost(Tile.TileType ty) {
		return ty == Tile.TileType.TYPE_WATER ? 5.0
				: ty == Tile.TileType.TYPE_WALL || ty == Tile.TileType.TYPE_CRYSTAL ? 2.0
				: ty == Tile.TileType.TYPE_RAIL ? 0.5
				: 1.0;
	}

	/** How far in from the map's edge a sited sector and its track keep. */
	private static final int SITE_MARGIN = 4;

	/** The least a sited sector stands off the core: further than the
	 *  campus's corridor, so it reads as out on the line, not one more box
	 *  on the cluster. */
	private static final int SITE_MIN_GAP = 16;

	/** The least clear rock between a sited sector and any other building. */
	private static final int SITE_SPACING = 6;

	/** What a tile of distance from the core costs a site, in cavern buried.
	 *  Enough that a sector does not cross the map for a little more water,
	 *  small enough that it will cross a good part of it for a lot more. */
	private static final double SITE_DISTANCE = 1.2;

	/** What a sector's ideal surround is worth, in cavern buried. */
	private static final double SITE_PULL = 260;

	/** How far round a sector it looks for what it wants. */
	private static final int PULL_REACH = 10;

	/** How many of the best sites are tried for a route before giving up. */
	private static final int SITE_TRIES = 16;

	/** What a turn costs track, in tiles of open cave. */
	private static final double RAIL_TURN = 4.0;

	/** What the viewer calls a building, by the plan it was stamped from. */
	static String sectorName(String[] plan) {
		return plan == HALLS ? "research halls"
				: plan == WORKS ? "reactor complex"
				: plan == COOLANT ? "coolant reserve"
				: plan == ADMIN ? "administration"
				: plan == WAREHOUSE ? "freight warehouse"
				: plan == BIODOME ? "biodome"
				: plan == MINEHEAD ? "mine head"
				: plan == LAMBDA_LOWER || plan == LAMBDA_UPPER ? "gate complex"
				: "facility";
	}

	/** The facility's shell, both floors: the plans' interior plus one. */
	static final int FACILITY_W = 44 + 2, FACILITY_H = 26 + 2;

	/**
	 * Where the facility stands: the window on the cave level that buries the
	 * fewest tiles anyone can walk on, nearest the middle of the map among
	 * equals.
	 *
	 * <p>Scored rather than required. The old search demanded solid rock and
	 * so could only ever find a pocket the caves happened to leave; this asks
	 * what a site would cost and takes the cheapest, so the building can be as
	 * big as its drawing. Links between floors inside the footprint are built
	 * round rather than refused -- see
	 * {@link #stampPlan(World, int, int, int, String[], boolean)}.
	 */
	private static int[] findFacilitySite(World w, int cols, int rows, BiomeMap regions) {
		int W = FACILITY_W, H = FACILITY_H;
		if (cols < W + 6 || rows < H + 6) {
			return null;
		}
		// The middle two thirds of the map first, so there is always a side for
		// a line to leave by -- scoring alone put the building on the rim on
		// one seed in six, and the rim is solid rock, which buries nothing.
		// Then the whole map, because a band that HAS no site is worse than a
		// site out at the edge: measured, the band alone left half the small
		// maps with no facility at all, which is not a building on the rim, it
		// is no building.
		int[][] heat = heatTable(regions, cols, rows);
		int[] best = siteIn(w, cols, rows, W, H,
				Math.max(3, cols / 6), Math.min(cols - 3 - W, cols * 5 / 6 - W),
				Math.max(3, rows / 6), Math.min(rows - 3 - H, rows * 5 / 6 - H), heat);
		return best != null ? best
				: siteIn(w, cols, rows, W, H, 3, cols - 3 - W, 3, rows - 3 - H, heat);
	}

	/** The cheapest site in a window, or null if nothing in it can hold the
	 *  building. Cost is walkable tiles buried; distance from the middle is
	 *  half a tile each, so a site has to save a good deal of cavern to be
	 *  worth being far out. */
	private static int[] siteIn(World w, int cols, int rows, int W, int H,
			int xLo, int xHi, int yLo, int yHi, int[][] heat) {
		int[] best = null;
		double bestScore = Double.MAX_VALUE;
		for (int x0 = Math.max(3, xLo); x0 <= xHi; x0 += 2) {
			for (int y0 = Math.max(3, yLo); y0 <= yHi; y0 += 2) {
				int cost = 0;
				for (int x = x0; x < x0 + W; x++) {
					for (int y = y0; y < y0 + H; y++) {
						Tile.TileType t = w.getTile(x, y, CAVE_Z).getType();
						// A link station inside the footprint is built ROUND,
						// not refused. Refusing left a quarter of maps with no
						// facility at all: a forty-six by twenty-eight window
						// laid anywhere on the cave level covers one of the
						// link stations more often than not, whatever the map
						// size, because the stations scale with the map too.
						// A station surfacing inside the building is a way in.
						if (t != Tile.TileType.TYPE_WALL) {
							cost++;
						}
					}
				}
				double d = Math.hypot(x0 + W * 0.5 - cols * 0.5, y0 + H * 0.5 - rows * 0.5);
				double score = cost + d * 0.5 - HEAT_PULL * heatNear(heat, cols, rows, x0, y0, W, H);
				// The entrance gallery has to find open cave from the west
				// wall's mouth. The old centre-most site nearly always could;
				// a site chosen for the heat under it is sometimes walled in
				// by water or the map's rim, and a facility with no way out is
				// thrown away whole. So it is asked here, of the best only.
				if (score < bestScore && carveGallery(w, cols, rows, x0 - 1, y0 + 3,
						new int[][] { { x0, y0 + 3 }, { x0, y0 + 4 } }, new int[] { x0, y0, W, H }) != null) {
					bestScore = score;
					best = new int[] { x0, y0 };
				}
			}
		}
		return best;
	}

	/**
	 * A tile that must be left exactly as it is: one end of a link between
	 * floors, something wired, the ROCK a ramp climbs into, or the FLOOR a
	 * ramp steps out onto.
	 *
	 * <p>The rock is not decoration. An up ramp whose high side is open
	 * floor is a staircase into a ceiling -- it climbs to a surface tile
	 * resting on nothing, and the art has no mass to disappear into, which is
	 * why {@code DemoLevelsLinkSurfaceAndCave} asserts it. The ramp tile
	 * itself was always preserved; the rock it climbs into was not, so a
	 * building set against a link station took the mass out from over it and
	 * left the ramp climbing into air. It took packing the sectors against the
	 * core to find it -- the campus puts several times as much wall next to
	 * the link stations as a line of distant stops ever did.
	 *
	 * <p>The floor is the other end of the same lesson. A link is three tiles
	 * on each floor -- foot, slope, head -- and only the slope was its own
	 * tile type; the landings were plain floor that happened to be where a
	 * ramp let out, and a building stamped over one turned a link into a
	 * ramp that walked into concrete and a hole that dropped bodies onto it.
	 * The landings are found from the ramps that use them: the foot sits
	 * downhill of a descending ramp on the floor above, the head uphill of a
	 * climbing ramp on the floor below.
	 */
	private static boolean mustStay(World w, int z, int x, int y) {
		Tile t = w.getTile(x, y, z);
		if (isRampOrDrop(t.getType())) {
			return true;
		}
		for (int d = 0; d < 4; d++) {
			int dx = Tile.dirDx(d), dy = Tile.dirDy(d);
			if (t.isSolid()) {
				Tile n = w.getTile(x - dx, y - dy, z);
				if (n.getType() == Tile.TileType.TYPE_RAMPUP && n.getRampUphill() == d) {
					return true; // the rock at a climb's head
				}
			}
			if (z + 1 < w.getLevels() && w.isValid(x + dx, y + dy, z + 1)) {
				Tile n = w.getTile(x + dx, y + dy, z + 1);
				if (n.getType() == Tile.TileType.TYPE_RAMPDOWN && n.getRampUphill() == d) {
					return true; // the foot a descent steps down onto
				}
			}
			if (z - 1 >= 0 && w.isValid(x - dx, y - dy, z - 1)) {
				Tile n = w.getTile(x - dx, y - dy, z - 1);
				if (n.getType() == Tile.TileType.TYPE_RAMPUP && n.getRampUphill() == d) {
					return true; // the landing a climb steps out onto
				}
			}
		}
		return false;
	}

	/** A tile that must never be built over: it is one end of a link between
	 *  two floors, or a control that something is wired to. */
	private static boolean isRampOrDrop(Tile.TileType t) {
		return t == Tile.TileType.TYPE_RAMPUP || t == Tile.TileType.TYPE_RAMPDOWN
				|| t == Tile.TileType.TYPE_HOLE || t == Tile.TileType.TYPE_SWITCH
				|| t == Tile.TileType.TYPE_DOCK;
	}

	/**
	 * Stamps a drawn plan onto level {@code z} at (x0, y0): a concrete shell
	 * around it, deck plate under it, and the plan's own tiles over that.
	 */
	private static void stampPlan(World w, int z, int x0, int y0, String[] plan) {
		stampPlan(w, z, x0, y0, plan, false);
	}

	/**
	 * As above, optionally BUILDING ROUND whatever was already there that has
	 * to stay: the ends of links between floors, and anything wired.
	 *
	 * <p>For the second floor of a two-storey stop. The cave level carries
	 * fifty-odd link stations, and a twenty-six by eighteen footprint laid
	 * anywhere on it covers one about seven times in eight -- so a floor that
	 * refused to stand over one never stood at all, and Lambda came out a
	 * basement on every seed measured. Preserving them instead costs a tile
	 * here and there out of the drawing and buys the building back, and it is
	 * the same thing the doorways already say: the facility is something the
	 * caves pass through. A ramp to the surface coming up inside the complex
	 * is a way in, not a defect.
	 */
	private static void stampPlan(World w, int z, int x0, int y0, String[] plan,
			boolean preserve) {
		int W = plan[0].length() + 2, H = plan.length + 2;
		for (int x = x0; x < x0 + W; x++) {
			for (int y = y0; y < y0 + H; y++) {
				if (preserve && mustStay(w, z, x, y)) {
					continue;
				}
				boolean shell = x == x0 || y == y0 || x == x0 + W - 1 || y == y0 + H - 1;
				setBare(w, x, y, z, shell
						? Tile.TileType.TYPE_WALL_CONCRETE : Tile.TileType.TYPE_PLATE);
			}
		}
		for (int j = 0; j < plan.length; j++) {
			for (int i = 0; i < plan[j].length(); i++) {
				if (preserve && mustStay(w, z, x0 + 1 + i, y0 + 1 + j)) {
					continue;
				}
				Tile.TileType t = plantTile(plan[j].charAt(i));
				if (t != null) {
					setBare(w, x0 + 1 + i, y0 + 1 + j, z, t);
					// The biodome's habitats are the one LIVING ground a plan
					// lays, and they have to grow what the same ground grows
					// outside or they are a picture of a habitat. setBare
					// zeroes fertility, because built ground grows nothing --
					// so these three put it back.
					Tile laid = w.getTile(x0 + 1 + i, y0 + 1 + j, z);
					if (t == Tile.TileType.TYPE_FUNGUS) {
						laid.setFertility(0.6);
					} else if (t == Tile.TileType.TYPE_COVER) {
						laid.setFertility(0.9);
					} else if (t == Tile.TileType.TYPE_MUD) {
						laid.setFertility(0.3);
					}
				}
			}
		}
	}

	/**
	 * Doorways wherever the world outside a building's wall is walkable and so
	 * is the room inside — one every few tiles along such a stretch, so a
	 * cavern the building landed across is reconnected through it rather than
	 * cut in two.
	 *
	 * <p>This is what lets a building stand anywhere. The old plans could only
	 * stand in solid rock because a shell dropped across a cavern severed it,
	 * and the severed half was quietly resealed for want of a way in; with a
	 * door at every contact the shell severs nothing. It also happens to be
	 * how a facility that was actually used would look — cut into the caves,
	 * with the caves coming in.
	 */
	private static void punchDoors(World w, int z, int x0, int y0, int W, int H) {
		int[][] walls = {
				{ x0, y0 + 1, 0, 1, 1, 0, H - 2 },          // west wall, walking south; outside is x-1
				{ x0 + W - 1, y0 + 1, 0, 1, -1, 0, H - 2 }, // east wall; outside is x+1
				{ x0 + 1, y0, 1, 0, 0, 1, W - 2 },          // north wall, walking east; outside is y-1
				{ x0 + 1, y0 + H - 1, 1, 0, 0, -1, W - 2 }, // south wall; outside is y+1
		};
		for (int[] wall : walls) {
			int x = wall[0], y = wall[1], dx = wall[2], dy = wall[3];
			int ix = wall[4], iy = wall[5]; // inward
			int since = DOOR_SPACING;
			for (int k = 0; k < wall[6]; k++, x += dx, y += dy, since++) {
				Tile shell = w.getTile(x, y, z);
				if (shell.getType() != Tile.TileType.TYPE_WALL_CONCRETE) {
					since = 0; // an opening already: a mouth, a portal, a duct
					continue;
				}
				Tile out = w.getTile(x - ix, y - iy, z), in = w.getTile(x + ix, y + iy, z);
				if (out == null || in == null || !out.isWalkable() || !in.isWalkable()
						|| since < DOOR_SPACING) {
					continue;
				}
				setBare(w, x, y, z, Tile.TileType.TYPE_PAVED);
				since = 0;
			}
		}
	}

	/** The closest two punched doorways stand along one wall. */
	private static final int DOOR_SPACING = 5;

	/**
	 * A tram line out of a portal in a building's wall: rails on the centre
	 * and paved shoulders either side, tunnelled through rock, laid straight
	 * across whatever floor it meets and carried over water and shafts on
	 * grated trestle. It runs THROUGH its stops in order -- each a sector
	 * stamped across the line with a portal in both end walls, so the track
	 * enters one side and leaves by the other -- and ends when it runs out of
	 * stops, of room, or of reach.
	 *
	 * <p>Lines are what make the underground a network rather than a set of
	 * rooms. The caves were carved and linked long before there was a
	 * facility, and a building sitting in them was a place the caves happened
	 * to reach; a line that runs sixty tiles out through three caverns and a
	 * lake to the coolant reserve is the facility reaching into the caves,
	 * which is a different thing to look at and to live beside.
	 *
	 * <p>They run through their stops rather than ending at one because that
	 * is the difference between a network and three sidings. A line that
	 * terminates at its outpost says the outpost is the end of the world; a
	 * line that carries on out the far wall says there is somewhere else.
	 *
	 * <p>A jog every so often, one tile at a time, so the run is a line
	 * somebody surveyed and not a ruler laid across the map. The bend is two
	 * tiles of rail, so the track stays joined through it.
	 *
	 * <p>A stop goes at the first point past a minimum run where its footprint
	 * is inside the map and clear of anything that must not be built over. A
	 * fixed length landed on a link station's hole two times in three -- the
	 * cave level has fifty-odd of them -- and a stop that will not fit is a
	 * stop that is not there. Where the map runs out before the stops do, the
	 * later ones simply do not exist on that seed.
	 *
	 * <p>{@code above}, when given, is a second plan stamped on the level over
	 * each stop on the same origin -- Lambda's upper floor -- and joined to it
	 * by every stairwell the two plans can agree on. It is taken back down if
	 * none can be cut.
	 */
	/**
	 * The annexes packed around what is already built, each joined to it by a
	 * doorway or a corridor rather than by a journey.
	 *
	 * <p>A line is the wrong tool for most of a complex. Sent down one, every
	 * sector stands alone in the rock with {@link #LINE_MIN_RUN} tiles of
	 * nothing between it and the next, and the result reads as stations rather
	 * than as a place. A site plan of a complex of this kind reads the other
	 * way round: a dense cluster of boxes of different sizes, abutting and
	 * overlapping, the outline ragged because each was added against whatever
	 * was already there -- with one or two genuine outliers far off, reached
	 * by track, precisely because they are the exception.
	 *
	 * <p>So the annexes go here and the outliers stay on {@link #layLine}.
	 * Each annex is tried against every side of every box already standing --
	 * the core first, then whatever has since been added to it, which is what
	 * lets the third one tuck into the corner the first two made. It takes the
	 * cheapest site that buries the least cavern, prefers to share a wall over
	 * standing off one, and prefers to be somewhere the other annexes are not,
	 * so the cluster grows round the core instead of down one side of it.
	 */
	private static Leg[] packCampus(World w, int cols, int rows, int z,
			int x0, int y0, int cw, int ch, Leg[] annexes) {
		int[][] boxes = new int[annexes.length + 1][];
		int nb = 0;
		boxes[nb++] = new int[] { x0, y0, cw, ch };
		double cx = x0 + cw * 0.5, cy = y0 + ch * 0.5;
		Leg[] spilt = new Leg[annexes.length];
		int ns = 0;
		for (Leg a : annexes) {
			int[] at = null;
			Leg best = null;
			int[] from = null;
			double bestScore = Double.MAX_VALUE;
			for (int bi = 0; bi < nb; bi++) {
				int[] b = boxes[bi];
				for (int d = 0; d < 4; d++) {
					Leg leg = new Leg(Tile.dirDx(d), Tile.dirDy(d), a.stop, a.above);
					int lo = (leg.dx != 0 ? b[1] : b[0]) - CAMPUS_SLIDE;
					int hi = (leg.dx != 0 ? b[1] + b[3] : b[0] + b[2]) + CAMPUS_SLIDE;
					for (int along = lo; along <= hi; along++) {
						for (int gap = 0; gap <= CAMPUS_GAP; gap++) {
							int ex = leg.dx != 0
									? (leg.dx > 0 ? b[0] + b[2] - 1 + gap : b[0] - gap) : along;
							int ey = leg.dy != 0
									? (leg.dy > 0 ? b[1] + b[3] - 1 + gap : b[1] - gap) : along;
							double score = campusScore(w, cols, rows, z, ex, ey, leg,
									a.above, boxes, nb, gap, cx, cy);
							if (score < bestScore) {
								bestScore = score;
								at = new int[] { ex, ey };
								best = leg;
								from = b;
							}
						}
					}
				}
			}
			if (at == null) {
				spilt[ns++] = a; // no room on the campus: it goes out on track
				continue;
			}
			joinTo(w, z, from, best, at[0], at[1]);
			stampStop(w, z, at[0], at[1], best, a.above);
			boxes[nb++] = stopBox(at[0], at[1], best, best.stop);
		}
		Leg[] out = new Leg[ns];
		System.arraycopy(spilt, 0, out, 0, ns);
		return out;
	}

	/**
	 * What an annex would cost standing here, or {@code MAX_VALUE} where it
	 * cannot stand at all: cavern buried, plus a penalty for every tile it
	 * stands off what it joins, less a bonus for being clear of the annexes
	 * already placed.
	 */
	private static double campusScore(World w, int cols, int rows, int z, int ex, int ey,
			Leg leg, String[] above, int[][] boxes, int nb, int gap, double cx, double cy) {
		if (!stopFits(w, cols, rows, z, ex, ey, leg, above)) {
			return Double.MAX_VALUE;
		}
		int[] box = stopBox(ex, ey, leg, leg.stop);
		// An annex abuts what is already built; it does not stand ON it. This
		// is the same test the upper floors use, asked of its own level.
		if (!upperFits(w, z, box[0], box[1], box[2], box[3])) {
			return Double.MAX_VALUE;
		}
		int cost = 0;
		for (int x = box[0]; x < box[0] + box[2]; x++) {
			for (int y = box[1]; y < box[1] + box[3]; y++) {
				if (w.getTile(x, y, z).getType() != Tile.TileType.TYPE_WALL) {
					cost++;
				}
			}
		}
		// Clear of the OTHER annexes, not of the core -- the core is the thing
		// they are all meant to be against. Index zero is the core.
		double bx = box[0] + box[2] * 0.5, by = box[1] + box[3] * 0.5;
		double clear = CAMPUS_SPREAD;
		int crowd = 0;
		for (int i = 1; i < nb; i++) {
			int[] o = boxes[i];
			double ox = o[0] + o[2] * 0.5, oy = o[1] + o[3] * 0.5;
			clear = Math.min(clear, Math.hypot(bx - ox, by - oy));
			// And on a different side of the CORE, which distance alone does
			// not buy: three annexes in a row all clear each other by a full
			// footprint and still come out as one arm off one wall, because
			// the far side of the core is more cavern and so always scores
			// worse on cost. A complex wraps what it grew from.
			if (quadrant(bx - cx, by - cy) == quadrant(ox - cx, oy - cy)) {
				crowd++;
			}
		}
		return cost + gap * 6.0 - clear * 2.0 + crowd * CAMPUS_CROWD
				+ Utils.noise2(box[0] * 5 + 900, box[1] * 3 + 400, 0.37) * 10.0;
	}

	/** Which way a box lies from the middle of the campus, as one of four. */
	private static int quadrant(double dx, double dy) {
		return Math.abs(dx) >= Math.abs(dy) ? (dx >= 0 ? 0 : 1) : (dy >= 0 ? 2 : 3);
	}

	/**
	 * The way in: a doorway punched through the wall of the box being joined,
	 * and track across whatever gap is left to the annex's own portal. The
	 * annex's near wall is opened by {@link #stampStop}, so this meets it.
	 */
	private static void joinTo(World w, int z, int[] b, Leg leg, int ex, int ey) {
		int wx = leg.dx != 0 ? (leg.dx > 0 ? b[0] + b[2] - 1 : b[0]) : ex;
		int wy = leg.dy != 0 ? (leg.dy > 0 ? b[1] + b[3] - 1 : b[1]) : ey;
		setBare(w, wx, wy, z, Tile.TileType.TYPE_RAIL);
		for (int x = wx + leg.dx, y = wy + leg.dy;
				leg.dx != 0 ? (leg.dx > 0 ? x <= ex : x >= ex) : (leg.dy > 0 ? y <= ey : y >= ey);
				x += leg.dx, y += leg.dy) {
			if (!layRail(w, z, x, y)) {
				break;
			}
			shoulder(w, z, x, y, leg);
		}
	}

	/**
	 * The wall a line can actually leave a core by: the one with the longest
	 * clear run out of it, east on a tie because that is the end the tram
	 * shed's own track runs to.
	 *
	 * <p>Measured rather than inferred. The first version asked which walls
	 * the campus had built against and took one of the others, and that is
	 * the wrong question twice over: an annex set against the east wall but
	 * slid well north of it does not block a line leaving eastward on the
	 * shed's row, while one nominally to the north can sit squarely across
	 * it. Walking the tiles answers what the bookkeeping only guessed at --
	 * two seeds in twenty-four laid sixteen tiles of track into the side of
	 * the mine head they had just built and stopped there.
	 */
	private static int freeSide(World w, int cols, int rows, int z,
			int x0, int y0, int cw, int ch) {
		int best = Tile.DIR_E, far = -1;
		for (int d : new int[] { Tile.DIR_E, Tile.DIR_W, Tile.DIR_S, Tile.DIR_N }) {
			int[] pt = portalOn(d, x0, y0, cw, ch);
			int run = 0;
			while (run < LINE_REACH) {
				int nx = pt[0] + Tile.dirDx(d) * (run + 1), ny = pt[1] + Tile.dirDy(d) * (run + 1);
				if (nx < 4 || ny < 4 || nx >= cols - 4 || ny >= rows - 4
						|| !railable(w, z, nx, ny)) {
					break;
				}
				run++;
			}
			if (run > far) {
				far = run;
				best = d;
			}
		}
		return best;
	}

	/** Where a line leaves a core by a given wall: on the tram shed's own row
	 *  where that wall is an end of it, on its middle column where it is a
	 *  side. */
	private static int[] portalOn(int d, int x0, int y0, int cw, int ch) {
		return new int[] {
				d == Tile.DIR_E ? x0 + cw - 1 : d == Tile.DIR_W ? x0 : x0 + 1 + 21,
				d == Tile.DIR_S ? y0 + ch - 1 : d == Tile.DIR_N ? y0 : y0 + 1 + 21 };
	}

	/** How far an annex may slide past the end of the side it is set against,
	 *  so a campus comes out with a ragged outline rather than a flush one. */
	private static final int CAMPUS_SLIDE = 6;

	/** The most an annex may stand off what it joins. Zero is a shared wall;
	 *  past four it stops reading as one complex. */
	private static final int CAMPUS_GAP = 4;

	/** How far apart annexes are worth keeping. Past this they are simply on
	 *  different sides of the core and no further bonus is owed. */
	private static final int CAMPUS_SPREAD = 34;

	/** What it costs an annex to be on the same side of the core as one that
	 *  is already there. Enough to outweigh the cavern the far side buries,
	 *  which is the only reason every annex wanted the same wall. */
	private static final double CAMPUS_CROWD = 120.0;

	private static void layLine(World w, int cols, int rows, int z, int px, int py, Leg[] route) {
		if (walkLine(w, cols, rows, z, px, py, route, true) < route.length && anyPaired(route)) {
			// A leg could not place its stop with both its floors, so run the
			// route again taking ground floors. A two-storey Lambda is the
			// better building and a Lambda is better than none: insisting on
			// the pair left three seeds in eight with no complex at all,
			// because an upper floor may not stand on another building and the
			// cave line's stops get first call on the ground above.
			//
			// Asked as "placed nothing at all" this never fired once Lambda
			// sat behind a mine head on the same line -- the mine head places,
			// the count is one, and the retry the last leg needed was skipped.
			// The line is short enough that laying it twice costs nothing, and
			// every stop is placed at the same first fit both times.
			walkLine(w, cols, rows, z, px, py, route, false);
		}
	}

	/** Whether any leg of a route asks for a second floor. */
	private static boolean anyPaired(Leg[] route) {
		for (Leg leg : route) {
			if (leg.above != null) {
				return true;
			}
		}
		return false;
	}

	/**
	 * One leg of a route: a direction to travel, the stop to put at the end of
	 * it, and optionally a second floor to stand over that stop.
	 *
	 * <p>A route is a list of these, and the line TURNS between them. That is
	 * the whole difference between a transit system and a spine: the first
	 * version stepped only in x, every line left the facility on the same row
	 * of its tram shed, and every stop a line could meet had to be drawn with
	 * a horizontal row of track — so five sectors came out in a single
	 * east-west band across the middle of the map, which is not a network, it
	 * is a corridor with rooms off it.
	 */
	private static final class Leg {
		/** The plan to put at the end of this leg, or null for a RUN: a leg
		 *  that lays track and then simply turns.
		 *
		 *  <p>A route needs corners more often than it needs sectors at them.
		 *  Lambda sent straight out of the works spends its whole reach on one
		 *  axis, and on a seed where that axis runs under the campus above it
		 *  the upper floor never finds room -- the complex comes out a
		 *  basement, which is the single largest thing in the world quietly
		 *  half-built. Behind a mine head it had its corner, but the mine head
		 *  cost it thirty tiles and a footprint of reach, and on a map that
		 *  sites the works west that put the head on the rim with no room to
		 *  turn at all. A run is the corner without the price. */
		final int dx, dy;
		final String[] stop;
		final String[] above;

		Leg(int dx, int dy, String[] stop, String[] above) {
			this.dx = dx;
			this.dy = dy;
			this.stop = stop;
			this.above = above;
		}
	}

	/**
	 * One pass of a route, returning how many stops it managed to place. A leg
	 * that cannot place its stop ends the line: the legs after it are places
	 * this seed's map had no room for.
	 */
	private static int walkLine(World w, int cols, int rows, int z, int px, int py,
			Leg[] route, boolean paired) {
		setBare(w, px, py, z, Tile.TileType.TYPE_RAIL); // the portal through the shell
		int x = px, y = py;
		int placed = 0;
		for (int li = 0; li < route.length; li++) {
			Leg drawn = route[li];
			String[] above = paired ? drawn.above : null;
			// A TURN's direction is a preference and the map gets a veto:
			// pointed somewhere with no room for its stop, it turns the other
			// way instead.
			//
			// The veto used to be measured in MAP EDGES -- is there further to
			// go this way than that -- and that asks the wrong question. What
			// stops a stop is almost never the rim; it is the campus on the
			// floor above, which an upper floor may not stand on and which the
			// distance to the edge knows nothing about. Four seeds in
			// twenty-four sent Lambda down an axis with room to spare and no
			// site on it, and it came out a basement or not at all.
			//
			// So ask the real question instead, by walking the heading and
			// asking stopFits at each step. Nothing is laid, so it costs only
			// the scan -- and it subsumes the old test, since running out of
			// map is one of the ways a heading has no site on it.
			//
			// The FIRST leg still never flips. Its direction is which portal
			// of the shed the line leaves by, and two lines that both consult
			// the map both leave by the same one and run down each other.
			Leg leg = drawn;
			if (li > 0 && drawn.stop != null) {
				Leg back = new Leg(-drawn.dx, -drawn.dy, drawn.stop, drawn.above);
				// And it overrides only when the drawn way genuinely CANNOT
				// hold the stop, not merely when the other way holds it
				// sooner. Flipping on "sooner" sent both of a level's branches
				// the same way whenever the facility sat slightly off centre,
				// which throws away the one thing the route is drawn to decide.
				if (reachToFit(w, cols, rows, z, x, y, drawn, above) < 0
						&& reachToFit(w, cols, rows, z, x, y, back, above) >= 0) {
					leg = back;
				}
			}
			int laid = 0;
			boolean done = false;
			for (int i = 1; i <= LINE_REACH && !done; i++) {
				int nx = x + leg.dx, ny = y + leg.dy;
				if (nx < 4 || ny < 4 || nx >= cols - 4 || ny >= rows - 4) {
					break;
				}
				// The jog is ACROSS the run, so a line that turns wanders the
				// same way whichever way it is pointing.
				if (i % 13 == 0) {
					double turn = Utils.noise2(nx * 3 + 5000, ny * 7 + 1200, 0.31);
					int step = turn > 0.6 ? 1 : turn < 0.4 ? -1 : 0;
					int jx = nx + step * leg.dy, jy = ny + step * leg.dx;
					if (step != 0 && jx >= 4 && jy >= 4 && jx < cols - 4 && jy < rows - 4
							&& layRail(w, z, nx, ny)) {
						shoulder(w, z, nx, ny, leg);
						nx = jx;
						ny = jy;
					}
				}
				if (!layRail(w, z, nx, ny)) {
					break; // another building: the line stops at its wall
				}
				shoulder(w, z, nx, ny, leg);
				x = nx;
				y = ny;
				laid++;
				if (laid >= LINE_MIN_RUN && leg.stop == null) {
					// A RUN: a leg with nowhere to go, which exists only so the
					// route can change axis. See the Leg doc comment. So it
					// ends where the route can ACTUALLY change axis, not after
					// a fixed thirty tiles: stopping at the first thirty put
					// the corner wherever it happened to land, and where that
					// was hard against a wall on both perpendiculars the leg
					// after it had nowhere at all to go. Walking on costs
					// nothing -- track is the cheapest thing here -- and the
					// corner lands somewhere a complex can stand.
					Leg nxt = li + 1 < route.length ? route[li + 1] : null;
					if (nxt != null && nxt.stop != null) {
						String[] na = paired ? nxt.above : null;
						Leg alt = new Leg(-nxt.dx, -nxt.dy, nxt.stop, nxt.above);
						if (reachToFit(w, cols, rows, z, x, y, nxt, na) < 0
								&& reachToFit(w, cols, rows, z, x, y, alt, na) < 0) {
							continue;
						}
					}
					placed++;
					done = true;
					continue;
				}
				if (laid >= LINE_MIN_RUN && leg.stop != null
						&& stopFits(w, cols, rows, z, x, y, leg, above)) {
					int[] exit = stampStop(w, z, x, y, leg, above);
					x = exit[0];
					y = exit[1];
					// Clear the building before the next leg turns. A portal
					// sits IN a wall, so the tile beside it on the turn is the
					// stop's own shell -- and a line that turns there stops
					// dead against it. Every second stop on every line went
					// missing that way, which reads as the map being too
					// small and is nothing of the kind.
					for (int k = 0; k < TURN_CLEARANCE; k++) {
						int cx = x + leg.dx, cy = y + leg.dy;
						if (cx < 4 || cy < 4 || cx >= cols - 4 || cy >= rows - 4
								|| !layRail(w, z, cx, cy)) {
							break;
						}
						shoulder(w, z, cx, cy, leg);
						x = cx;
						y = cy;
					}
					placed++;
					done = true;
				}
			}
			if (!done) {
				break;
			}
		}
		return placed;
	}

	/**
	 * How far along a heading the first site its stop would fit is, or -1 if
	 * there is none within reach. A pure query -- nothing is laid — so a route
	 * can ask which way to turn before it commits to turning.
	 */
	private static int reachToFit(World w, int cols, int rows, int z, int x, int y,
			Leg leg, String[] above) {
		for (int i = 1; i <= LINE_REACH; i++) {
			int nx = x + leg.dx * i, ny = y + leg.dy * i;
			// Where the LINE can get to, not merely where a stop would fit:
			// asked without this, a heading that has a site sixty tiles out
			// behind a wall at forty reads as open, the veto does not fire,
			// and the line walks into the wall. Which is how a route turned
			// back into its own campus.
			if (nx < 4 || ny < 4 || nx >= cols - 4 || ny >= rows - 4
					|| !railable(w, z, nx, ny)) {
				return -1;
			}
			if (i >= LINE_MIN_RUN && stopFits(w, cols, rows, z, nx, ny, leg, above)) {
				return i;
			}
		}
		return -1;
	}

	/** Whether track could be laid here at all. The read-only half of
	 *  {@link #layRail}: everything else it meets, it builds over or bridges. */
	private static boolean railable(World w, int z, int x, int y) {
		Tile.TileType ty = w.getTile(x, y, z).getType();
		return ty != Tile.TileType.TYPE_WALL_CONCRETE && ty != Tile.TileType.TYPE_WALL_STEEL;
	}

	/** The paved shoulders either side of a tile of track, across the run. */
	private static void shoulder(World w, int z, int x, int y, Leg leg) {
		layShoulder(w, z, x + leg.dy, y + leg.dx);
		layShoulder(w, z, x - leg.dy, y - leg.dx);
	}

	/** How far a line runs past its last stop before it simply ends. */
	private static final int LINE_REACH = 220;

	/** How far a line runs on past a stop before it is allowed to turn: enough
	 *  to be clear of the shell the portal is set in, corner included. */
	private static final int TURN_CLEARANCE = 3;

	/** The least a line runs between stops. A stop is somewhere the line goes
	 *  TO, and thirty tiles is about the shortest journey that reads as one. */
	private static final int LINE_MIN_RUN = 30;

	/**
	 * One tile of track, or false where track cannot go. Rock is tunnelled;
	 * open floor is crossed; water and shafts are bridged on catwalk; the
	 * ends of links between floors and anything wired are left exactly as
	 * they are, because a rail laid over a ramp is a ramp that no longer
	 * climbs. A built wall stops the line.
	 */
	private static boolean layRail(World w, int z, int x, int y) {
		Tile t = w.getTile(x, y, z);
		Tile.TileType ty = t.getType();
		if (ty == Tile.TileType.TYPE_WALL_CONCRETE || ty == Tile.TileType.TYPE_WALL_STEEL) {
			return false;
		}
		if (isRampOrDrop(ty) || ty == Tile.TileType.TYPE_DUCT) {
			return true; // left alone, and the line carries on past it
		}
		if (mustStay(w, z, x, y)) {
			// The rock over a ramp's high side. Track cannot pass through it
			// without leaving the ramp climbing into air, so the line stops
			// here exactly as it stops at a wall.
			return false;
		}
		if (ty == Tile.TileType.TYPE_WATER || ty == Tile.TileType.TYPE_SHAFT) {
			setBare(w, x, y, z, Tile.TileType.TYPE_CATWALK);
			return true;
		}
		setBare(w, x, y, z, Tile.TileType.TYPE_RAIL);
		return true;
	}

	/** The shoulder beside the track: paved through rock, trestle over water,
	 *  and whatever it already was where it was already ground. */
	private static void layShoulder(World w, int z, int x, int y) {
		if (mustStay(w, z, x, y)) {
			return; // see mustStay: a shoulder is not worth a ramp
		}
		Tile.TileType ty = w.getTile(x, y, z).getType();
		if (ty == Tile.TileType.TYPE_WALL || ty == Tile.TileType.TYPE_CRYSTAL) {
			setBare(w, x, y, z, Tile.TileType.TYPE_PAVED);
		} else if (ty == Tile.TileType.TYPE_WATER || ty == Tile.TileType.TYPE_SHAFT) {
			setBare(w, x, y, z, Tile.TileType.TYPE_CATWALK);
		}
	}

	/**
	 * A plan turned a quarter turn clockwise, so a sector drawn along an
	 * east-west track can stand on a north-south one. A ninety-degree lattice
	 * rotation is lossless on a square grid (ART-STYLE section 5), which is
	 * why the sectors are drawn once and turned rather than drawn twice.
	 */
	private static String[] turned(String[] plan) {
		int h = plan.length, wd = plan[0].length();
		String[] out = new String[wd];
		for (int i = 0; i < wd; i++) {
			StringBuilder sb = new StringBuilder(h);
			for (int j = 0; j < h; j++) {
				sb.append(plan[h - 1 - j].charAt(i));
			}
			out[i] = sb.toString();
		}
		return out;
	}

	/** The plan as the line meets it: drawn for an east-west run, turned for a
	 *  north-south one. */
	private static String[] oriented(String[] plan, Leg leg) {
		return leg.dx != 0 ? plan : turned(plan);
	}

	/**
	 * Where the track runs through a plan: the index of the one line of it that
	 * is nothing but rail -- a row for a stop on an east-west run, a column for
	 * one on a north-south run.
	 *
	 * <p>Read off the drawing rather than written down beside it, so a sector
	 * redrawn with its track one row over still meets its line.
	 */
	private static int trackAt(String[] plan, boolean vertical) {
		int n = vertical ? plan[0].length() : plan.length;
		outer: for (int k = 0; k < n; k++) {
			if (!vertical) {
				if (plan[k].chars().allMatch(ch -> ch == 'r')) {
					return k;
				}
				continue;
			}
			for (String row : plan) {
				if (row.charAt(k) != 'r') {
					continue outer;
				}
			}
			return k;
		}
		throw new IllegalArgumentException("a stop needs a line of rail");
	}

	/** A stop's shell corner, given the tile the line has reached and the leg
	 *  it is travelling: {x0, y0, width, height}. */
	private static int[] stopBox(int ex, int ey, Leg leg, String[] plan) {
		String[] o = oriented(plan, leg);
		int sw = o[0].length() + 2, sh = o.length + 2;
		int t = trackAt(o, leg.dy != 0);
		if (leg.dx != 0) {
			return new int[] { leg.dx > 0 ? ex + 1 : ex - sw, ey - 1 - t, sw, sh };
		}
		return new int[] { ex - 1 - t, leg.dy > 0 ? ey + 1 : ey - sh, sw, sh };
	}

	/** Whether a stop could stand where a line has reached (ex, ey) on this
	 *  leg: inside the map, and on nothing that must not be built over. */
	private static boolean stopFits(World w, int cols, int rows, int z, int ex, int ey, Leg leg,
			String[] above) {
		int[] box = stopBox(ex, ey, leg, leg.stop);
		int x0 = box[0], y0 = box[1], sw = box[2], sh = box[3];
		if (x0 < 2 || y0 < 2 || x0 + sw > cols - 2 || y0 + sh > rows - 2) {
			return false;
		}
		// Links between floors inside the footprint are built ROUND, not
		// refused -- the same rule the facility and the upper floors already
		// follow. Refusing does not scale with the stop: the underdark's
		// stairwells scale with the map, so an eighteen by twenty-six
		// footprint covers one about six times in seven, and Lambda's ground
		// floor stopped landing on three seeds in eight the moment its line
		// was turned to reach somewhere the cave line had not already taken.
		// A stairwell surfacing inside the complex is a way in.
		//
		// A two-floor stop has to fit on BOTH floors, and the test belongs
		// HERE rather than after the lower floor is stamped. Checked
		// afterwards, the line commits to a position the upper floor cannot
		// use and Lambda comes out a basement: measured across eight seeds,
		// the cave level over a twenty-six by eighteen footprint holds one of
		// the fifty-odd link stations about seven times in eight, so the
		// upper floor landed exactly never. Asked here, the line simply walks
		// on until it finds somewhere both floors can stand.
		return above == null || !matched(leg.stop, above)
				|| upperFits(w, z + 1, x0, y0, sw, sh);
	}

	/** Whether a paired plan is drawn to the same extent as the one it sits
	 *  over -- the two floors share an origin, so a mismatch is a drawing
	 *  error rather than something to accommodate. */
	private static boolean matched(String[] plan, String[] above) {
		return above.length == plan.length && above[0].length() == plan[0].length();
	}

	/**
	 * A stop across the line: the plan stamped -- turned a quarter if the line
	 * is running north-south -- so its track meets the rail where the line
	 * arrived, a portal through each of the two walls the track crosses, and
	 * doors wherever a cavern meets it. Returns the far portal, which is where
	 * the line resumes. The caller has already checked it fits.
	 */
	private static int[] stampStop(World w, int z, int ex, int ey, Leg leg, String[] above) {
		// The plan's OWN size, not one figure for every stop: the sectors are
		// twenty by twelve, the mine head twelve by eight and Lambda
		// twenty-four by sixteen, and a portal placed at a fixed width lands
		// outside the smaller ones' walls -- which is a stop the line enters
		// and never leaves.
		int[] box = stopBox(ex, ey, leg, leg.stop);
		int x0 = box[0], y0 = box[1], sw = box[2], sh = box[3];
		stampPlan(w, z, x0, y0, oriented(leg.stop, leg), true);
		w.addPlace(sectorName(leg.stop), z, x0, y0, x0 + sw - 1, y0 + sh - 1);
		// The two portals, on the walls the track runs through.
		if (leg.dx != 0) {
			setBare(w, x0, ey, z, Tile.TileType.TYPE_RAIL);
			setBare(w, x0 + sw - 1, ey, z, Tile.TileType.TYPE_RAIL);
		} else {
			setBare(w, ex, y0, z, Tile.TileType.TYPE_RAIL);
			setBare(w, ex, y0 + sh - 1, z, Tile.TileType.TYPE_RAIL);
		}
		punchDoors(w, z, x0, y0, sw, sh);
		if (above != null && matched(leg.stop, above) && z + 1 < w.getLevels()) {
			stampPlan(w, z + 1, x0, y0, oriented(above, leg), true);
			punchDoors(w, z + 1, x0, y0, sw, sh);
			if (stairsBetween(w, x0, y0, sw, sh, z + 1, z) == 0) {
				// An upper floor no stair reaches is a room nothing can enter:
				// back to rock, and the lower floor stands on its own.
				for (int x = x0; x < x0 + sw; x++) {
					for (int y = y0; y < y0 + sh; y++) {
						setBare(w, x, y, z + 1, Tile.TileType.TYPE_WALL);
					}
				}
			} else {
				w.addPlace(sectorName(above), z + 1, x0, y0, x0 + sw - 1, y0 + sh - 1);
			}
		}
		if (leg.dx != 0) {
			return new int[] { leg.dx > 0 ? x0 + sw - 1 : x0, ey };
		}
		return new int[] { ex, leg.dy > 0 ? y0 + sh - 1 : y0 };
	}

	/** Whether a paired upper floor can stand over a stop: on no OTHER
	 *  building. Links between floors are built round rather than refused --
	 *  see {@link #stampPlan(World, int, int, int, String[], boolean)}. */
	private static boolean upperFits(World w, int z, int x0, int y0, int sw, int sh) {
		if (z >= w.getLevels()) {
			return false;
		}
		for (int x = x0; x < x0 + sw; x++) {
			for (int y = y0; y < y0 + sh; y++) {
				Tile.TileType t = w.getTile(x, y, z).getType();
				if (t == Tile.TileType.TYPE_WALL_CONCRETE
						|| t == Tile.TileType.TYPE_WALL_STEEL || t == Tile.TileType.TYPE_PLATE) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * The underdark: a mine head packed against the works, and the long line
	 * out to the Lambda complex. Laid after the underdark's caverns are carved
	 * and linked, so the line crosses them rather than being carved around,
	 * and so its stops can stand among them.
	 *
	 * <p>Lambda is the ONE sector meant to be far away -- a separate complex
	 * with its own bunker, reached across open ground -- so it is the one that
	 * gets a line to itself. Everything else on this floor belongs to the
	 * works and stands against it.
	 *
	 * <p>It used to ride behind a mine head on the same line, and that cost it
	 * {@link #LINE_MIN_RUN} tiles plus the mine head's own footprint before it
	 * could even start looking. On a map that sites the works well west, the
	 * mine head landed on the rim and there was no room left to turn: Lambda
	 * did not exist at all, which is the largest thing in the world missing
	 * without a word. The mine head packs into the campus now, so the line
	 * spends its whole reach on the complex it is for.
	 */
	private static void layDeepLine(World w, int cols, int rows, int x0, int y0, BiomeMap regions) {
		// Out of a wall the mine head is not against, and turning at the far
		// end, so Lambda's upper floor comes down somewhere the cave campus
		// has not already built: an upper floor may not stand on another
		// building, and sent along one axis it spends its whole reach walking
		// out from under the sectors above.
		int d = freeSide(w, cols, rows, WORKS_Z, x0, y0, FACILITY_W, FACILITY_H);
		int[] pt = portalOn(d, x0, y0, FACILITY_W, FACILITY_H);
		// And it turns toward the LARGER half of the map. Lambda wants
		// LINE_MIN_RUN tiles plus its own twenty-six before it can stand, and
		// a works sited in the southern third has barely forty rows south of
		// it -- turned that way by a constant, the complex had nowhere to go
		// on a map with a hundred and fifteen rows the other way. There is
		// only one line on this floor, so nothing else can be sent into.
		int t = d == Tile.DIR_E || d == Tile.DIR_W
				? (y0 + FACILITY_H / 2 > rows / 2 ? Tile.DIR_N : Tile.DIR_S)
				: (x0 + FACILITY_W / 2 > cols / 2 ? Tile.DIR_W : Tile.DIR_E);
		layLine(w, cols, rows, WORKS_Z, pt[0], pt[1], new Leg[] {
				new Leg(Tile.dirDx(d), Tile.dirDy(d), null, null),
				new Leg(Tile.dirDx(t), Tile.dirDy(t), LAMBDA_LOWER, LAMBDA_UPPER) });
		// The mine head goes to the crystal, after Lambda has its line, so
		// it cannot stand in the line's way; its track joins whichever is
		// nearer, the works or Lambda's line.
		siteSector(w, cols, rows, WORKS_Z, regions, MINEHEAD, new int[] { x0, y0, FACILITY_W, FACILITY_H });
	}

	/**
	 * The works' plan, in its own interior coordinates: forty-four tiles wide
	 * by twenty-six tall, with the concrete shell added around it.
	 *
	 * <pre>
	 *   .  deck plate      C  coolant run     S  waste sump     P  pipe run
	 *   X  heat exchanger  w  catwalk         R  collapsed deck V  vent grille
	 *   T  loading deck    L  lit grating     B  shard bed      b  loose shards
	 *   s  steel bulkhead  #  concrete wall   p  paved aisle    r  tram rail
	 *   d  crawl duct      D  charge dock     E  server bank    H  drop shaft
	 *   F  fungus bed      K  crystal cluster  t  turbine         c  control panel
	 *   l  lift shaft      G  window wall      k  desk            u  bunk
	 *   z  hazard stripe   v  conveyor         W  dead machine
	 *   ~  water           M  mud              Y  reed bed        Q  thicket
	 * </pre>
	 *
	 * <p>Drawn rather than computed, and that is the whole of the method. An
	 * earlier version placed each feature by arithmetic off the room's centre —
	 * exchangers at cx+-2, coolant at cy+-3, a sump four in from the corner —
	 * and the features quietly wrote over one another in the order they
	 * happened to be listed. The loading walk erased the coolant loop's entire
	 * south leg, so the loop was three sides of a rectangle; the collapse ate
	 * its east end; the stairwell landed in the sump and cut it from three
	 * tiles to one. None of that is visible in the source, all of it is
	 * obvious in a render, and none of it could fail a test. ART-STYLE.md
	 * section 5 already says authored beats computed for discrete things, and a
	 * building is a discrete thing. At this size it is also the only way the
	 * drawing stays readable at all.
	 *
	 * <pre>
	 *   rows  0..8    reactor hall | pump gallery | store and vault
	 *   row   9       partition, with doorways and a crawl duct
	 *   rows 10..17   the turbine hall, under the halls' atrium | the workings
	 *   row  18       partition
	 *   rows 19..25   the lower spine: tram run, drain, marshalling deck
	 * </pre>
	 *
	 * <p>The building is one fixed size rather than the station's, because it
	 * is cut into virgin rock and nothing up there constrains it — which is
	 * also why it is far bigger than any station above it. The caves never
	 * leave a rock pocket larger than about 26x17 whatever the map size, so the
	 * shell up there cannot grow; down here there is no pocket to find and
	 * nothing to displace, and the rooms that would not fit are simply here.
	 * The plan is centred under whichever shell it is handed and pushed back
	 * inside the map if that would hang it off an edge.
	 *
	 * <p>What is down here is the plant the rooms above keep referring to. The
	 * machine wing has a coolant run and an exchanger dumping heat, and they
	 * used to come from nowhere: the run started at a wall. Now it starts
	 * somewhere, and the somewhere has a second stage — a condenser block on
	 * its own closed loop, the settling sumps it drains through, and the
	 * gallery walk between them. Past that, a shard-bed working lit from below,
	 * a shaft bay crossed by gantries, and a tram run down the whole length of
	 * the level tying the three halls together.
	 *
	 * <p>Every tile it uses already existed. The point of the rooms is not new
	 * terrain but somewhere for the terrain to mean something: the crystal bed
	 * has been in the caves all along, and putting lit grating and a walkway
	 * around one says a facility was studying it.
	 */
	static final String[] WORKS = {
			"PV..CCCCCCCw.RRR#PPPPPPPPPPPPPP#p...........",
			"P...CXXXXXCw.RRR#......CCCCCCCC#pssssssssss.",
			"P...CXXXXXCwsTTT#.SSwSSCXXXXXXC#ps....B...s.",
			"P...CXXXXXCwsTTT#.SSwSSCXXXXXXC.p..EE.LEE.s.",
			"P...CCCCCCCwsTTT..SSwSSCCCCCCCC#ps.EE..EE.s.",
			"PLLL.......w....#.SSwSS........#ps....L...s.",
			"PLBL.TTTTTTTT...#.V..........V.dpssssssssss.",
			"PLLL...SSS......d.TTTTTTTTTTTT.#p..........V",
			"P..V...SSSV.....#.......RR.....#p.DDDDDDDD..",
			"##dddp######p#######p#########p######p###p##",
			"..LLLLLLLLLLLLLLLLLLLLLLLL.#.LLLLww.LLLL.FF.",
			".VLCCCCCCCCCCCCLLTTLLLSSLL.d.BBBBww.BBBB.FFV",
			"..LCBBBBBBBBBBCLLTTLLLSSLL.#.BBBBww.BBBB.FF.",
			"..LCBBBBBBBBBBCLLTTLLLLLLV...LLLLww.LLLL.FF.",
			"..LCCCCCCCCCCCCLLTTLLLLLLL.#.....ww.........",
			".VLLLLLLLLLLLLLLLLLLLLLLLL.#TTTTTTTTTTTTTTT.",
			"..LLLLLLLLLLLLLLLLLLLLLLLL.#.Sb..ww.........",
			"...........................#.Sb..ww.........",
			"#######p###ddd#p########p########p######p###",
			".PPPPPPPP.V......................V..........",
			".pppppppppppppppppppppppppppppppppppppppppp.",
			"rrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrr",
			".pppppppppppppppppppppppppppppppppppppppppp.",
			"...vvvvvvvvvv............EE..........HHHHH..",
			"...SSSS..RRRR..TTTTTTTT..EE..LLLLLL.wwwwww..",
			"...SSSS..RRRR..TTTTTTTT..EE..LLBLLL..HHHHH..",
	};

	/** The plan's interior extent, and the shell around it. */
	static final int WORKS_W = FACILITY_W, WORKS_H = FACILITY_H;

	/**
	 * The halls' plan: the facility's upper floor, on the cave level, in the
	 * same interior coordinates as the works beneath it and on the same origin.
	 *
	 * <pre>
	 *   rows  0..7    the concourse, the platform, the drone rank, the vault
	 *   row   8       partition
	 *   rows  9..17   the ATRIUM | the machine wing
	 *   row  18       partition
	 *   rows 19..25   the tram shed: the line wall to wall, and the stores
	 * </pre>
	 *
	 * <p>The atrium is the reason the two floors share an origin. Its floor is
	 * open void — {@code H}, the same drop shaft the storage bay below used to
	 * be — crossed by a ring of gantries and a cross of them meeting at a
	 * landing, and what you see through the grating is the turbine hall of the
	 * works directly beneath, whose floor is deliberately nothing but deck,
	 * coolant and grille so that a body stepping off a gantry lands on
	 * something. It is the one room in the world that has to be walked on two
	 * floors to be understood, and the client draws the floor below through
	 * every opening at parallax, so from above it reads as depth.
	 *
	 * <p>What the drone rank, the vault, the stores and the tram shed are for,
	 * the works' plan explains. Same legend.
	 */
	static final String[] HALLS = {
			".PPPPPPPPPPPPPPPPPPPPPPPPPPP................",
			"....EE...EE...........V.......DD..sssssssss.",
			"....EE...EE...V.........LLLL..DD..s..EE.B.s.",
			"........................LLLL......s..EE.L.s.",
			"..........................................s.",
			".TTTTTTTTTTTTTTTTTTTTTTTTTTT......s.......s.",
			"..................................ssssdssss.",
			".TTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTT",
			"#####p#######p#######p##ddd###p#######p#####",
			".wwwwwwwwwwwwwwwwwwwwwwwwww#.....G.PPPPPPPP.",
			".wHHHHHHHHHHHwHHHHHHHHHHHHwGc.cc.G.CCCCCCV..",
			".wHHHHHHHHHHHLHHHHHHHHHHHHwGc......CttttC...",
			".wHHHHHHHHHHTTTHHHHHHHHHHHwGc.kk.G.CttttC...",
			".wwwwwwLwwwwTTTwwwwLwwwwwww........CCCCCCSS.",
			".wHHHHHHHHHHTTTHHHHHHHHHHHw#.EE..........SS.",
			".wHHHHHHHHHHHLHHHHHHHHHHHHwd.RR.............",
			".wHHHHHHHHHHHwHHHHHHHHHHHHw#.RR.TTTTTTTTTV..",
			".wwwwwwwwwwwwwwwwwwwwwwwwww#................",
			"###p####ddd##p#########p#######p########p###",
			"..........V......................V..........",
			"pppppppppppppppppppppppppppppppppppppppppppp",
			"rrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrrr",
			"pppppppppppppppppppppppppppppppppppppppppppp",
			".SSS.............TTTTTTTT...EE..............",
			".SSS...RRR.......TTTTTTTT...EE...LLLLwwwww..",
			".SSS...RRR.......TTTTTTTT...EE...LLBLLL.....",
	};

	/**
	 * The sectors, one to a stop on the lines, in the same legend as the halls
	 * and the works. Each is twenty by twelve inside with the track across its
	 * sixth row, which is the row the line arrives on and leaves by.
	 *
	 * <p>Lettered after a certain New Mexico facility's, and built on the same
	 * plan: a transit system strung between sectors that each do one thing.
	 * B the coolant reserve, C the test labs (the halls and the works
	 * themselves), D administration and the dormitories, E the biodome and its
	 * freight warehouse, F the Lambda complex at the end of the lower line. A
	 * training facility and a hydro plant are the two left for later.
	 */
	static final String[] COOLANT = {
			"PPPPPPPPPPPPPPPPPPPP",
			".CCCCCCC..ssssssss..",
			".CXXXXXC..s~~~~~~s..",
			".CXXXXXC..wwwwwwws..",
			".CCCCCCC..ssssssss..",
			"rrrrrrrrrrrrrrrrrrrr",
			"pppppppppppppppppppp",
			".SS..tt..VV...cc....",
			".SS..tt.......cc....",
			"...LLLL...ssssssss..",
			"...LLLL...w~~~~~~s..",
			"..........ssssssss..",
	};
	static final String[] ADMIN = {
			"kk.kk.kk.G.uu.uu.uu.",
			"kk.kk.kk.G.uu.uu.uu.",
			".........G..........",
			"GGGGGGGGGG.GGGGGGGGG",
			"..cc.........EE.....",
			"rrrrrrrrrrrrrrrrrrrr",
			"pppppppppppppppppppp",
			".kk.kk..GG..kk.kk...",
			".kk.kk..GG..kk.kk...",
			"........GG..........",
			".uu.uu.uu...EE..cc..",
			".uu.uu.uu...........",
	};
	static final String[] BIODOME = {
			"GGGGGGGGGGGGGGGGGGGG",
			"GFFFFGQQQQQG~~~~YYYG",
			"GFFFFGQQQQQG~~~~YYYG",
			"GFFFFGQQQQQGMM~~YYYG",
			"G....G.....G.......G",
			"rrrrrrrrrrrrrrrrrrrr",
			"pppppppppppppppppppp",
			"wwwwwwwwwwwwwwwwwwww",
			"GFFFFGYYYYYG.cc....G",
			"GFFFFGYYYYYGMMMM...G",
			"GFFFFGYYMMYG~~~~...G",
			"GGGGGGGGGGGGGGGGGGGG",
	};
	static final String[] WAREHOUSE = {
			"TTTTTTTTTTTTTTTTTTTT",
			"...vvvvvvvvvvvv...E.",
			"...............vv.E.",
			"..EE.EE.EE.....vv...",
			"..EE.EE.EE.....vv...",
			"rrrrrrrrrrrrrrrrrrrr",
			"pppppppppppppppppppp",
			".vvvvvvvvvvvvvv.....",
			"....................",
			".TTTTTTTT..cc..WW...",
			".TTTTTTTT.....SS....",
			".TTTTTTTT.....SS....",
	};
	/** The mine head: the small stop on the lower line before Lambda, where
	 *  the shards the teleport chamber runs on were cut. */
	static final String[] MINEHEAD = {
			"LLLL.BBBB.FF",
			".BB..BKKB.FF",
			"LLLL.BBBB.FF",
			"rrrrrrrrrrrr",
			"pppppppppppp",
			"pppppppppppp",
			"bbbb.LLLL.KK",
			"bbbb.LBBL.KK",
	};

	/**
	 * Sector F, the Lambda complex: two floors on one origin at the end of the
	 * lower line, the way the halls stand over the works. Below, the reactor
	 * core -- generator sets inside their own coolant loop -- and the teleport
	 * chamber, a shard floor under lit grating. Above, a control room behind
	 * glass, and an opening ringed by catwalk directly over the chamber with a
	 * lift shaft down its middle: the way into the chamber that is not the
	 * stairs.
	 */
	static final String[] LAMBDA_LOWER = {
			"PPPPPPPPPPPPPPPPPPPPPPPP",
			".CCCCCCCCCC.LLLLLLLLLLL.",
			".CttttttttC.LLLLLLLLLLL.",
			".CttttttttC.LLLLBBBLLLL.",
			".CCCCCCCCCC.LLLLBBBLLLL.",
			".cc......cc.LLLLLLLLLLL.",
			"............LLLLLLLLLLL.",
			"........................",
			"rrrrrrrrrrrrrrrrrrrrrrrr",
			"pppppppppppppppppppppppp",
			".ttt.ttt.ttt.ccc........",
			".ttt.ttt.ttt............",
			".SSS....VV...LLLLLLL....",
			".SSS.........LLLLLLL....",
			"..........EE.LLLLLLL....",
			"..........EE............",
	};
	static final String[] LAMBDA_UPPER = {
			"........................",
			".cccccccc...wwwwwwwwwww.",
			".kk.kk.kk...wHHHHHHHHHw.",
			".kk.kk.kk...wHHHllHHHHw.",
			".GGGGGGGG...wHHHllHHHHw.",
			".cccccccc...wHHHHHHHHHw.",
			"............wwwwwwwwwww.",
			"........................",
			"........................",
			"..EE..EE..EE............",
			"..EE..EE..EE..cc..cc....",
			"........................",
			".ttt.ttt................",
			".ttt.ttt....LLLLLLL.....",
			"............LLLLLLL.....",
			"........................",
	};

	/** The halls' plan, for the scenarios. Copied, like the works'. */
	public static String[] hallsPlan() {
		return HALLS.clone();
	}

	/** The works' plan, for the scenarios: the drawing the deep level is
	 *  supposed to be, so a scenario can ask whether it still is one. Copied,
	 *  so nobody can edit the rooms in place. */
	public static String[] worksPlan() {
		return WORKS.clone();
	}

	/**
	 * Cuts the works into the virgin rock under a station shell of W x H at
	 * (x0, y0), centred on it, and joins the two floors with stairwells.
	 *
	 * <p>Returns whether the works survived. It is un-carved back to rock when
	 * no stairwell could be cut: a floor with no stairs is a thousand walkable
	 * tiles nothing in the world can reach, and the connectivity audit is right
	 * to call that a broken world rather than an empty room.
	 *
	 * <p>The works is far bigger than any station above it — that is the whole
	 * design. The caves never leave a rock pocket larger than about 26x17, so
	 * the building up there cannot grow; measured across eight seeds at the
	 * doubled map size, not one offered a 30x20. Under it there is no pocket to
	 * find and nothing to displace, so the rooms that would not fit are down
	 * here and the station above is their entrance rather than their whole.
	 */
	private static boolean sinkWorks(World w, int cols, int rows, int x0, int y0, int W, int H) {
		int px0 = x0, py0 = y0; // the same origin as the halls above: see HALLS
		stampPlan(w, WORKS_Z, px0, py0, WORKS, true);
		if (stairsIntoTheWorks(w, x0, y0, W, H) > 0) {
			return true;
		}
		for (int x = px0; x < px0 + WORKS_W; x++) {
			for (int y = py0; y < py0 + WORKS_H; y++) {
				setBare(w, x, y, WORKS_Z, Tile.TileType.TYPE_WALL);
			}
		}
		return false;
	}

	/**
	 * Cuts every stairwell the station and the works can agree on, and returns
	 * how many landed.
	 *
	 * <p>Searched rather than written down, which is the change that let the
	 * works grow. The stair sites used to be two constants per station plan,
	 * chosen by eye against a plant floor that was centred under the shell and
	 * barely larger than it — so which room a stair came up in, and which deck
	 * plate it came down on, were facts about two drawings that had to be kept
	 * in step by hand. They were not, twice. A search asks the two floors
	 * instead: open station deck above, blank works plate below, four tiles of
	 * each in a row. Either drawing can then be redrawn freely, and the stairs
	 * move to wherever the buildings still agree.
	 */
	private static int stairsIntoTheWorks(World w, int x0, int y0, int W, int H) {
		return stairsBetween(w, x0, y0, W, H, CAVE_Z, WORKS_Z);
	}

	/** As above, between any two adjacent floors: {@code upper} is the floor
	 *  the stairs come down from, {@code lower} the one they land on. */
	private static int stairsBetween(World w, int x0, int y0, int W, int H, int upper, int lower) {
		java.util.ArrayList<int[]> cut = new java.util.ArrayList<int[]>();
		for (int hy = y0 + 1; hy < y0 + H - 1 && cut.size() < STAIRS_PER_STATION; hy++) {
			for (int hx = x0 + 1; hx < x0 + W - 3 && cut.size() < STAIRS_PER_STATION; hx++) {
				if (!stationStairFits(w, hx, hy, upper, lower)) {
					continue;
				}
				boolean crowded = false;
				for (int[] q : cut) {
					crowded |= Math.abs(q[0] - hx) < MIN_STATION_STAIR_GAP
							&& Math.abs(q[1] - hy) < MIN_STATION_STAIR_GAP;
				}
				if (crowded) {
					continue;
				}
				// Two lanes wherever the row below fits as well.
				sinkStairwell(w, hx, hy, stationStairFits(w, hx, hy + 1, upper, lower) ? 2 : 1,
						upper, lower, Tile.DIR_E);
				cut.add(new int[] { hx, hy });
			}
		}
		return cut.size();
	}

	/** How many ways down the station offers into the works. One was the old
	 *  number and it was the number for a room a tenth this size; the works is
	 *  three floors' worth of building reached through one small station, and a
	 *  single stair into it is a queue. */
	private static final int STAIRS_PER_STATION = 4;

	/** How far apart two of those stairs must stand, so four ways down are four
	 *  places rather than one wide one. */
	private static final int MIN_STATION_STAIR_GAP = 4;

	/** Whether {@link #sinkStairwell} can cut one lane from the halls at
	 *  (hx, hy) down into the works: three tiles of blank deck plate on each
	 *  floor for the foot, the slope and its head to occupy. */
	private static boolean stationStairFits(World w, int hx, int hy, int upper, int lower) {
		for (int k = 0; k <= 2; k++) {
			// Blank deck plate on BOTH floors: the halls are a drawing too now,
			// and a stair cut through a drawn tile is a drawn tile that is not
			// there any more.
			if (w.getTile(hx + k, hy, upper).getType() != Tile.TileType.TYPE_PLATE) {
				return false;
			}
			if (w.getTile(hx + k, hy, lower).getType() != Tile.TileType.TYPE_PLATE) {
				return false;
			}
		}
		return true;
	}

	/** Keeps a coordinate inside {@code [lo, hi]}. */
	private static int clampTo(int v, int lo, int hi) {
		return v < lo ? lo : (v > hi ? hi : v);
	}

	private static Tile.TileType plantTile(char ch) {
		switch (ch) {
		case 'P':
			return Tile.TileType.TYPE_PIPES;
		case 'C':
			return Tile.TileType.TYPE_COOLANT;
		case 'X':
			return Tile.TileType.TYPE_EXCHANGER;
		case 'w':
			return Tile.TileType.TYPE_CATWALK;
		case 's':
			return Tile.TileType.TYPE_WALL_STEEL;
		case 'T':
			return Tile.TileType.TYPE_TREADPLATE;
		case 'L':
			return Tile.TileType.TYPE_LIGHTGRATE;
		case 'B':
			return Tile.TileType.TYPE_CRYSTAL_BED;
		case 'S':
			return Tile.TileType.TYPE_SLUDGE;
		case 'R':
			return Tile.TileType.TYPE_COLLAPSE;
		case 'V':
			return Tile.TileType.TYPE_AIRVENT;
		case '#':
			return Tile.TileType.TYPE_WALL_CONCRETE;
		case 'p':
			return Tile.TileType.TYPE_PAVED;
		case 'r':
			return Tile.TileType.TYPE_RAIL;
		case 'd':
			return Tile.TileType.TYPE_DUCT;
		case 'D':
			return Tile.TileType.TYPE_DOCK;
		case 'E':
			return Tile.TileType.TYPE_SERVER;
		case 'H':
			return Tile.TileType.TYPE_SHAFT;
		case 'F':
			return Tile.TileType.TYPE_FUNGUS;
		case 'b':
			return Tile.TileType.TYPE_CRYSTAL_SPARSE;
		case 'K':
			return Tile.TileType.TYPE_CRYSTAL;
		case 't':
			return Tile.TileType.TYPE_TURBINE;
		case 'c':
			return Tile.TileType.TYPE_CONSOLE;
		case 'l':
			return Tile.TileType.TYPE_LIFT;
		case 'G':
			return Tile.TileType.TYPE_WINDOW;
		case 'k':
			return Tile.TileType.TYPE_DESK;
		case 'u':
			return Tile.TileType.TYPE_BUNK;
		case 'z':
			return Tile.TileType.TYPE_HAZARD;
		case 'v':
			return Tile.TileType.TYPE_CONVEYOR;
		case '~':
			return Tile.TileType.TYPE_WATER;
		case 'M':
			return Tile.TileType.TYPE_MUD;
		case 'Y':
			return Tile.TileType.TYPE_REEDS;
		case 'Q':
			return Tile.TileType.TYPE_COVER;
		case 'W':
			return Tile.TileType.TYPE_WRECK;
		case '.':
			return null; // the shell pass already laid deck plate
		default:
			throw new IllegalArgumentException("no such works tile: " + ch);
		}
	}

	/**
	 * The stairwell from the cave level down to the plant floor, {@code lanes}
	 * of it side by side running south from (hx, hy).
	 *
	 * <p>The link copies the surface-to-cave pattern exactly, one level down:
	 * a foot, a slope, a head (see {@link #linkStation} for the shape).
	 * Written out rather than reusing {@code linkStation} because that carves
	 * cave and surface by name, and this joins the two floors underneath them
	 * — the geometry is the same, the levels are not.
	 *
	 * <p>Two lanes where the room above allows it, so a body coming down does
	 * not have to wait for one going up; one where it does not.
	 *
	 * <p>The hole beside each ramp is scenery for connectivity purposes: a pit
	 * is not walkable, so nothing routes through one and the flood never
	 * enters it.
	 */
	private static void sinkStairwell(World w, int hx, int hy, int lanes, int u) {
		sinkStairwell(w, hx, hy, lanes, CAVE_Z, WORKS_Z, u);
	}

	/** As above, between any two adjacent floors, climbing toward {@code u};
	 *  the lanes lie side by side across the slope, the first at (hx, hy). */
	private static void sinkStairwell(World w, int hx, int hy, int lanes, int upper, int lower,
			int u) {
		int ax = Tile.dirDx(u), ay = Tile.dirDy(u);                     // up the slope
		int cx = Tile.dirDx((u + 1) & 3), cy = Tile.dirDy((u + 1) & 3); // across it
		for (int r = 0; r < lanes; r++) {
			int bx = hx + r * cx, by = hy + r * cy;      // the foot
			int sx = bx + ax, sy = by + ay;              // the slope, on both floors
			int lx = bx + 2 * ax, ly = by + 2 * ay;      // the head

			setBare(w, bx, by, upper, Tile.TileType.TYPE_HOLE);
			setBare(w, bx, by, lower, Tile.TileType.TYPE_PLATE); // landing below

			setBare(w, sx, sy, upper, Tile.TileType.TYPE_RAMPDOWN);
			w.getTile(sx, sy, upper).setRampUphill(u);
			setBare(w, sx, sy, lower, Tile.TileType.TYPE_RAMPUP);
			w.getTile(sx, sy, lower).setRampUphill(u);
			// Under the upper landing stands the mass the climb rises into.
			// This has flipped twice, so the reasoning in full: the first
			// version walled it as "rock under", the second removed it as "a
			// lone concrete block holding up a deck plate that did not need
			// holding up" — and bare, the ramp read as attached to nothing, a
			// bright band ending in open floor (an up ramp climbs into
			// something; that is the difference between a stair and a plank).
			// The block is not scenery under the landing, it is the stair's
			// own housing: in the deep station it merges into the east shell
			// it abuts, and mid-room it reads as the masonry core the stair
			// wraps, which is what real stairwells have. The engine never
			// walks it — the climb exits one level up, on the landing.
			setBare(w, lx, ly, lower, Tile.TileType.TYPE_WALL_CONCRETE);
			setBare(w, lx, ly, upper, Tile.TileType.TYPE_PLATE); // landing above
		}
	}

	/**
	 * As above, with the mouth row given rather than assumed.
	 *
	 * <p>The assumed row is the shell's midpoint, which is the spine's middle
	 * in a plan whose spine is in the middle. It is not in every plan: put four
	 * bands under one shell and the midpoint lands on a partition wall, and the
	 * mouth is cut through the one row that was holding two rooms apart.
	 *
	 * <p>Returns whether the base survived. A site with no way out through the
	 * rock is un-carved back to wall here, and a caller that has built anything
	 * else — another floor, say — has to know to take it back down too.
	 */
	private static boolean finishBase(World w, int cols, int rows, int x0, int y0,
			int W, int H, int vx, int vy, int vh, int my) {
		setBare(w, x0, my, CAVE_Z, Tile.TileType.TYPE_PAVED);
		setBare(w, x0, my + 1, CAVE_Z, Tile.TileType.TYPE_PAVED);
		java.util.List<int[]> gallery = carveGallery(w, cols, rows, x0 - 1, my,
				new int[][] { { x0, my }, { x0, my + 1 } });
		if (gallery == null) {
			// No way out through the rock (a sealed map corner): un-carve, a
			// walled-off installation would fail the connectivity audit.
			for (int x = x0; x < x0 + W; x++) {
				for (int y = y0; y < y0 + H; y++) {
					setBare(w, x, y, CAVE_Z, Tile.TileType.TYPE_WALL);
				}
			}
			return false;
		}
		// The doors themselves: a two-tile blast door across the mouth and a
		// grate on the vault. Doors are ordinary non-living entities (they
		// ride the entity stream to the web client, which draws their sliding
		// leaves) -- with the vault duct as the constant small-body way in.
		net.hedinger.prototype.entities.Door blast = new net.hedinger.prototype.entities.Door(
				x0, my, CAVE_Z, 1, net.hedinger.prototype.entities.Door.BLAST, 2);
		net.hedinger.prototype.entities.Door grate = new net.hedinger.prototype.entities.Door(
				vx, vy + vh / 2, CAVE_Z, 1, net.hedinger.prototype.entities.Door.GRATE);
		w.addDoor(blast);
		w.addDoor(grate);

		// Switches on both sides of each door, wired to it, so a body is
		// never trapped on either side -- and deliberately NOT beside their
		// doors: the indicator trail from switch to door is the thing that
		// says what operates what, so give it distance to say it. The blast
		// door runs on weight-driven pressure plates -- anything crossing
		// them parts the leaves. The vault runs on intent-driven buttons: a
		// body must deliberately press (the A_INTERACT actuator), so only a mind
		// that has learned to use them opens the grate -- everything else
		// takes the crawl duct. Wiring also stops the doors' idle cycling.
		int[] outer = gallery.get(Math.min(3, gallery.size() - 1));
		wireSwitch(w, outer[0], outer[1], blast,
				net.hedinger.prototype.entities.Switch.PLATE); // down the gallery
		wireSwitch(w, x0 + 3, my, blast,
				net.hedinger.prototype.entities.Switch.PLATE); // out on the hall deck
		wireSwitch(w, vx - 3, vy + vh / 2, grate,
				net.hedinger.prototype.entities.Switch.BUTTON); // mid-hall, facing the vault
		wireSwitch(w, vx + 2, vy + vh - 2, grate,
				net.hedinger.prototype.entities.Switch.BUTTON); // the vault's far corner
		return true;
	}

	/**
	 * A ventilation shaft dropping from the surface into the base: the third
	 * way in -- one-way, by gravity, hazard-striped up top and open to the
	 * base's lights below. Scans the given window (base-interior tiles, in
	 * both levels' shared coordinates) for a surface tile that is plain open
	 * ground with all eight neighbours walkable -- removing such an interior
	 * tile cannot sever a surface path, and bodies can actually reach the
	 * lip -- and converts the first fit. Skips quietly when the surface
	 * overhead refuses (water, rock, or a link station's ramps).
	 */
	private static void dropShaft(World w, int lx0, int lx1, int ly0, int ly1) {
		for (int x = lx0; x <= lx1; x++) {
			for (int y = ly0; y <= ly1; y++) {
				Tile s = w.getTile(x, y, SURFACE_Z);
				if (!s.isWalkable() || s.getType() == Tile.TileType.TYPE_RAMPUP
						|| s.getType() == Tile.TileType.TYPE_RAMPDOWN) {
					continue;
				}
				boolean interior = true;
				for (int dx = -1; dx <= 1 && interior; dx++) {
					for (int dy = -1; dy <= 1; dy++) {
						if (!w.getTile(x + dx, y + dy, SURFACE_Z).isWalkable()) {
							interior = false;
							break;
						}
					}
				}
				if (interior) {
					w.setTile(x, y, SURFACE_Z, Tile.TileType.TYPE_SHAFT);
					w.getTile(x, y, SURFACE_Z).setFertility(0);
					return;
				}
			}
		}
	}

	/** One switch: the floor tile with the baked pedestal base, plus the
	 *  Switch entity that senses (and wires) its door. */
	private static void wireSwitch(World w, int x, int y,
			net.hedinger.prototype.entities.Door door, int mode) {
		setBare(w, x, y, CAVE_Z, Tile.TileType.TYPE_SWITCH);
		w.spawnEntity(new net.hedinger.prototype.entities.Switch(x, y, CAVE_Z, door, mode));
	}

	/**
	 * Tunnel a 2-wide paved entrance gallery from an installation mouth to
	 * the nearest already-walkable cave tile, breadth-first through solid
	 * rock only -- so the gallery meets the world exactly once, at its far
	 * end, and cannot nick a pool or cavern on the way. {@code startX,startY}
	 * is the first rock tile beyond the mouth; {@code mouths} are the mouth
	 * tiles themselves (marked visited, so the search cannot turn around and
	 * call its own doorway daylight), with the first one also setting the
	 * preferred initial digging direction. Deterministic: derived neighbour
	 * order, no RNG.
	 */
	private static java.util.List<int[]> carveGallery(World w, int cols, int rows,
			int startX, int startY, int[][] mouths) {
		return carveGallery(w, cols, rows, startX, startY, mouths, null);
	}

	/** As above; with {@code dryBox} given ({x0, y0, w, h}), only asks
	 *  whether a gallery could be dug from outside that box, digging nothing
	 *  and never through the box, and returns an empty list for yes. */
	private static java.util.List<int[]> carveGallery(World w, int cols, int rows,
			int startX, int startY, int[][] mouths, int[] dryBox) {
		if (startX < 1 || startY < 1 || startX >= cols - 1 || startY >= rows - 1) {
			return null;
		}
		int[][] prev = new int[cols][rows];
		for (int[] c : prev) {
			java.util.Arrays.fill(c, -1);
		}
		java.util.Deque<int[]> q = new java.util.ArrayDeque<int[]>();
		prev[startX][startY] = startX * rows + startY; // start marks itself
		// The mouth tiles are walkable but they're where we CAME from -- mark
		// them visited so the search can't turn around and call them daylight.
		for (int[] m : mouths) {
			prev[m[0]][m[1]] = startX * rows + startY;
		}
		q.add(new int[] { startX, startY });
		// Prefer digging straight out from the mouth before wandering.
		int[] away = { Integer.signum(startX - mouths[0][0]),
				Integer.signum(startY - mouths[0][1]) };
		int[][] dirs = { away, { away[1], away[0] }, { -away[1], -away[0] },
				{ -away[0], -away[1] } };
		while (!q.isEmpty()) {
			int[] p = q.poll();
			for (int[] d : dirs) {
				int nx = p[0] + d[0], ny = p[1] + d[1];
				if (nx < 1 || ny < 1 || nx >= cols - 1 || ny >= rows - 1
						|| prev[nx][ny] != -1) {
					continue;
				}
				if (dryBox != null && nx >= dryBox[0] && ny >= dryBox[1] && nx < dryBox[0] + dryBox[2]
						&& ny < dryBox[1] + dryBox[3]) {
					continue;
				}
				Tile t = w.getTile(nx, ny, CAVE_Z);
				if (t.isWalkable() && dryBox != null) {
					return new java.util.ArrayList<int[]>();
				}
				if (t.isWalkable()) {
					// Found daylight: pave the path back to the mouth, and
					// hand the caller the mouth-first path (real paved tiles,
					// where a switch can safely stand).
					java.util.List<int[]> path = new java.util.ArrayList<int[]>();
					int cx = p[0], cy = p[1];
					while (!(cx == startX && cy == startY)) {
						paveGalleryTile(w, cx, cy, cols, rows);
						path.add(new int[] { cx, cy });
						int code = prev[cx][cy];
						cx = code / rows;
						cy = code % rows;
					}
					paveGalleryTile(w, startX, startY, cols, rows);
					path.add(new int[] { startX, startY });
					java.util.Collections.reverse(path);
					return path;
				}
				if (t.getType() == Tile.TileType.TYPE_WALL) {
					prev[nx][ny] = p[0] * rows + p[1];
					q.add(new int[] { nx, ny });
				}
			}
		}
		return null;
	}

	/** One gallery step: a 2x2 brush of paved floor through rock only (built
	 *  walls and open ground stand), clamped inside the rim -- so the gallery
	 *  runs body-wide like the cave backbone's corridors. */
	private static void paveGalleryTile(World w, int x, int y, int cols, int rows) {
		for (int dx = 0; dx <= 1; dx++) {
			for (int dy = 0; dy <= 1; dy++) {
				int cx = x + dx, cy = y + dy;
				if (cx < 1 || cy < 1 || cx >= cols - 1 || cy >= rows - 1) {
					continue;
				}
				if (w.getTile(cx, cy, CAVE_Z).getType() == Tile.TileType.TYPE_WALL) {
					setBare(w, cx, cy, CAVE_Z, Tile.TileType.TYPE_PAVED);
				}
			}
		}
	}

	/** Sets a tile with zero fertility: nothing grows on built ground. */
	private static void setBare(World w, int x, int y, int z, Tile.TileType t) {
		w.setTile(x, y, z, t);
		w.getTile(x, y, z).setFertility(0);
	}

	/**
	 * The ravine: one long gorge torn through the surface, dozens of hole
	 * tiles in a wandering band two to three wide, with the cave level
	 * reading through the pit veil down its whole length. The stations'
	 * one-tile pits prove there is a world below; the ravine is where that
	 * fact becomes geography — a thing you walk along, plan around, and see
	 * the caves slide beneath as you pan.
	 *
	 * <p>Two causeways of untouched ground cross it at the third points, so
	 * the banks stay one walkable surface: a gorge with no crossing would cut
	 * the world in half AFTER {@link #connectLevels} certified it whole, and
	 * whatever lived on the smaller side would starve against an audit that
	 * no longer runs. The hole art rims each causeway's flanks by itself —
	 * a pit rims every side it meets ground.
	 *
	 * <p>Sited like the rivers: probe candidate spans from the seeded RNG and
	 * take the first that fits. A span fits only on natural open ground —
	 * margin from the map rim, nothing man-made or already sunken within
	 * three tiles (station ramps, aprons' pits, the drop shaft), and no water
	 * within one (a gorge swallowing a river's middle would leave its lower
	 * half flowing from nowhere). A world whose surface never offers such a
	 * span simply goes without; nothing downstream depends on one existing.
	 */
	private static void carveRavine(World w, int cols, int rows) {
		// Two passes over candidate spans: first for one that swallows a river
		// (see pourIntoGorge), then, if none fits, for one that keeps clear of
		// water as the gorge always did.
		for (int pass = 0; pass < 2; pass++) {
			if (carveRavine(w, cols, rows, pass == 0)) {
				return;
			}
		}
	}

	private static boolean carveRavine(World w, int cols, int rows, boolean swallow) {
		// To swallow a river the gorge is aimed: at a river tile with open cave
		// floor under it, the band laid so the river crosses it mid-gorge, well
		// clear of both causeways. Random spans almost never cross a river over
		// open cave -- one world in five, measured.
		java.util.ArrayList<int[]> aims = new java.util.ArrayList<int[]>();
		if (swallow) {
			for (int y = 8; y < rows - 8; y++) {
				for (int x = 8; x < cols - 8; x++) {
					if (w.getFlow(x, y, SURFACE_Z) != 0 && w.getTile(x, y, CAVE_Z).isWalkable()) {
						aims.add(new int[] { x, y });
					}
				}
			}
			if (aims.isEmpty()) {
				return false;
			}
		}
		// Aimed at a river, the cut must also keep clear of every spring, which
		// refuses more spans: on seed 42 all of the first sixty. Unaimed, sixty
		// is as many as it ever was.
		for (int attempt = 0; attempt < (swallow ? 200 : 60); attempt++) {
			boolean horizontal = (attempt & 1) == 0;
			int len = 26 + Utils.random(8);
			int along = horizontal ? cols : rows;
			int across = horizontal ? rows : cols;
			if (along < len + 12 || across < 20) {
				return true; // a map too small for a gorge: nothing to retry
			}
			int s0 = 6 + Utils.random(along - len - 12);
			int c0 = 8 + Utils.random(across - 16);
			int[] aim = null;
			if (swallow) {
				aim = aims.get(Utils.random(aims.size()));
				int ra = horizontal ? aim[0] : aim[1], rc = horizontal ? aim[1] : aim[0];
				s0 = Math.max(6, Math.min(along - len - 6, ra - len / 2));
				c0 = rc;
			}

			// The band, precomputed so fitting and carving see the same tiles.
			// The drift is a clamped random walk — one tile of sideways wander
			// per step at most — so the gorge meanders instead of staggering,
			// and the band stays 4-connected at every width: a jumpier drift
			// left runs touching only at corners, which reads as separate pits
			// rather than one cut.
			int[][] band = new int[len][2]; // {edge offset, width} per step
			int off = 0;
			for (int t = 0; t < len; t++) {
				double turn = Utils.noise2(s0 * 3 + t * 2, c0 * 5 + 900, 0.16);
				off += turn > 0.6 ? 1 : turn < 0.4 ? -1 : 0;
				off = Math.max(-4, Math.min(4, off));
				int width = Utils.noise2(s0 + t, c0 + 1700, 0.15) > 0.62 ? 3 : 2;
				band[t][0] = c0 + off;
				band[t][1] = width;
			}
			if (aim != null) {
				// Shift the whole band across so it covers the aimed tile where
				// it passes it: the wander is the noise's, the place is the aim's.
				int ta = (horizontal ? aim[0] : aim[1]) - s0;
				if (ta < 0 || ta >= len) {
					continue;
				}
				int shift = (horizontal ? aim[1] : aim[0]) - band[ta][0];
				for (int t = 0; t < len; t++) {
					band[t][0] += shift;
				}
			}
			int c1 = len / 3, c2 = 2 * len / 3; // the causeways, two tiles each
			boolean fits = true;
			int swallowed = 0, landings = 0;
			for (int t = 0; t < len && fits; t++) {
				boolean causeway = t == c1 || t == c1 + 1 || t == c2 || t == c2 + 1;
				for (int d = 0; d < band[t][1] && fits; d++) {
					int x = horizontal ? s0 + t : band[t][0] + d;
					int y = horizontal ? band[t][0] + d : s0 + t;
					if (swallow && w.getFlow(x, y, SURFACE_Z) != 0) {
						// The river may cross the cut, but not on a causeway (it
						// would cut the banks' crossing); somewhere under it the
						// cave must be open floor for the fall to land on.
						fits = !causeway;
						swallowed++;
						landings += w.getTile(x, y, CAVE_Z).isWalkable() ? 1 : 0;
					} else {
						fits = ravineCarvable(w, cols, rows, x, y, swallow);
					}
					// Nor where a river rises: a spring stands clear of every drop.
					// Checked last, so a span that keeps clear is the one it always was.
					fits &= causeway || !springNear(w, x, y, SURFACE_Z, SPRING_CLEARANCE);
					// And over natural cave only: rock the cut goes on down through,
					// or floor and water it lands on. Over the buried installation's
					// concrete, a river's fall poured onto a roof it could neither
					// go through nor land on.
					fits &= causeway || naturalCave(w.getTile(x, y, CAVE_Z).getType());
				}
			}
			if (!fits || swallow && (landings == 0 || !aRiverPoursIn(w, cols, rows, band, horizontal, s0, len, c1, c2))) {
				continue;
			}
			for (int t = 0; t < len; t++) {
				if (t == c1 || t == c1 + 1 || t == c2 || t == c2 + 1) {
					continue; // the untouched ground the banks cross on
				}
				for (int d = 0; d < band[t][1]; d++) {
					int x = horizontal ? s0 + t : band[t][0] + d;
					int y = horizontal ? band[t][0] + d : s0 + t;
					setBare(w, x, y, SURFACE_Z, Tile.TileType.TYPE_HOLE);
					// Where the cave under the cut is solid rock, the gorge
					// keeps going: a second hole below the first, so the eye
					// (and a falling body) carries on to the underdark. Where
					// the cave is open — a cavern, a pool — that floor is the
					// gorge's bed and the cut stops on it.
					if (w.getTile(x, y, CAVE_Z).getType() == Tile.TileType.TYPE_WALL) {
						setBare(w, x, y, CAVE_Z, Tile.TileType.TYPE_HOLE);
					}
				}
			}
			if (swallow) {
				pourIntoGorge(w, cols, rows, horizontal, len);
			}
			return true;
		}
		return false;
	}

	/**
	 * Whether a river would pour into the gorge laid as {@code band}: a moving
	 * tile outside the cut flowing into one of its holes, with cave floor under
	 * that hole to land on, and the river it belongs to still running back to
	 * its spring. Crossing a river was not enough: aimed near a river's head,
	 * the cut took the whole reach above it and nothing poured in; aimed across
	 * a short reach, what was left above it was a remnant the rising pass then
	 * stilled -- either way a gorge sited to swallow a river had no fall.
	 */
	private static boolean aRiverPoursIn(World w, int cols, int rows, int[][] band, boolean horizontal,
			int s0, int len, int c1, int c2) {
		java.util.HashSet<Integer> cut = new java.util.HashSet<Integer>();
		for (int t = 0; t < len; t++) {
			if (t == c1 || t == c1 + 1 || t == c2 || t == c2 + 1) {
				continue;
			}
			for (int d = 0; d < band[t][1]; d++) {
				int x = horizontal ? s0 + t : band[t][0] + d, y = horizontal ? band[t][0] + d : s0 + t;
				cut.add(y * cols + x);
			}
		}
		for (int c : cut) {
			int hx = c % cols, hy = c / cols;
			if (!w.getTile(hx, hy, CAVE_Z).isWalkable()) {
				continue; // nowhere for a fall here to land
			}
			for (int dy = -1; dy <= 1; dy++) {
				for (int dx = -1; dx <= 1; dx++) {
					int lx = hx + dx, ly = hy + dy, f = w.getFlow(lx, ly, SURFACE_Z);
					if (cut.contains(ly * cols + lx) || World.flowSpeed(f) == World.FLOW_STILL
							|| lx + World.FLOW_DX[World.flowDirOf(f)] != hx || ly + World.FLOW_DY[World.flowDirOf(f)] != hy) {
						continue;
					}
					// Up its own river, outside the cut, to a spring.
					java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
					java.util.HashSet<Integer> seen = new java.util.HashSet<Integer>(cut);
					q.add(ly * cols + lx);
					seen.add(ly * cols + lx);
					while (!q.isEmpty()) {
						int r = q.poll(), rx = r % cols, ry = r / cols;
						if (World.flowSpring(w.getFlow(rx, ry, SURFACE_Z))) {
							return true;
						}
						// Upstream only: water flowing into this tile, or the river's
						// other lane beside it running the same way.
						int rd = World.flowDirOf(w.getFlow(rx, ry, SURFACE_Z));
						for (int ey = -1; ey <= 1; ey++) {
							for (int ex = -1; ex <= 1; ex++) {
								int nx = rx + ex, ny = ry + ey, n = ny * cols + nx, nf = w.getFlow(nx, ny, SURFACE_Z);
								if (nx < 0 || ny < 0 || nx >= cols || ny >= rows || World.flowSpeed(nf) == World.FLOW_STILL
										&& !World.flowSpring(nf) || seen.contains(n)) {
									continue;
								}
								int nd = World.flowDirOf(nf);
								boolean into = nx + World.FLOW_DX[nd] == rx && ny + World.FLOW_DY[nd] == ry;
								boolean beside = nd == rd && (ex == 0) != (ey == 0)
										&& (ex * World.FLOW_DX[rd] + ey * World.FLOW_DY[rd]) == 0;
								if (into || beside) {
									seen.add(n);
									q.add(n);
								}
							}
						}
					}
				}
			}
		}
		return false;
	}

	/**
	 * The river the gorge was sited across falls into it.
	 *
	 * <p>Before the gorge was allowed near water, a gorge cutting a river's
	 * middle "would leave its lower half flowing from nowhere". That half is
	 * now the point: the water goes DOWN. Every river tile whose next step is
	 * the drop becomes a lip ({@link World#FLOW_FALL}, at rapids), and on the
	 * cave floor under the drop the fall lands in a plunge pool
	 * ({@link World#FLOW_PLUNGE}, its core under the lip), from which the
	 * river carries on as a stream along the gorge's bed. The surface reach
	 * past the gorge, which nothing feeds any more, is a dry bed of mud --
	 * stopping where any other water still flows into it, so a confluence
	 * downstream keeps the river that joins it.
	 *
	 * <p>Called before the reseal and the shallows pass, so the cave's new
	 * water gets its wading fringe and anything it cut off is sealed.
	 */
	private static void pourIntoGorge(World w, int cols, int rows, boolean horizontal, int len) {
		java.util.ArrayList<int[]> lips = new java.util.ArrayList<int[]>();
		java.util.ArrayDeque<Integer> dry = new java.util.ArrayDeque<Integer>();
		java.util.HashSet<Integer> dried = new java.util.HashSet<Integer>();
		for (int y = 1; y < rows - 1; y++) {
			for (int x = 1; x < cols - 1; x++) {
				int f = w.getFlow(x, y, SURFACE_Z);
				if (f == 0) {
					continue;
				}
				int d = World.flowDirOf(f);
				if (w.getTile(x + World.FLOW_DX[d], y + World.FLOW_DY[d], SURFACE_Z).getType()
						== Tile.TileType.TYPE_HOLE) {
					w.setFlow(x, y, SURFACE_Z, d, World.FLOW_RAPIDS, false, World.FLOW_FALL);
					lips.add(new int[] { x, y, d });
					continue;
				}
				// Beside the drop but flowing away from it: the far bank's reach.
				for (int k = 0; k < 4; k++) {
					int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
					if (w.getTile(nx, ny, SURFACE_Z).getType() == Tile.TileType.TYPE_HOLE) {
						if (dried.add(y * cols + x)) {
							dry.add(y * cols + x);
						}
						break;
					}
				}
			}
		}
		// Follow the dry reach downstream while nothing else feeds it.
		while (!dry.isEmpty()) {
			int c = dry.poll(), cx = c % cols, cy = c / cols;
			int d = World.flowDirOf(w.getFlow(cx, cy, SURFACE_Z));
			int nx = cx + World.FLOW_DX[d], ny = cy + World.FLOW_DY[d];
			int n = ny * cols + nx;
			if (dried.contains(n) || w.getFlow(nx, ny, SURFACE_Z) == 0) {
				continue;
			}
			boolean onlyUs = true;
			for (int dy = -1; dy <= 1 && onlyUs; dy++) {
				for (int dx = -1; dx <= 1 && onlyUs; dx++) {
					int mx = nx + dx, my = ny + dy, mf = w.getFlow(mx, my, SURFACE_Z);
					if ((dx != 0 || dy != 0) && mf != 0
							&& mx + World.FLOW_DX[World.flowDirOf(mf)] == nx
							&& my + World.FLOW_DY[World.flowDirOf(mf)] == ny
							&& !dried.contains(my * cols + mx)) {
						onlyUs = false; // another river runs in here: it keeps the bed
					}
				}
			}
			if (onlyUs) {
				dried.add(n);
				dry.add(n);
			}
		}
		for (int c : dried) {
			int x = c % cols, y = c / cols;
			w.setFlow(x, y, SURFACE_Z, 0, World.FLOW_STILL, false);
			setBare(w, x, y, SURFACE_Z, Tile.TileType.TYPE_MUD);
		}
		// The plunge pools, and the stream each one feeds along the gorge bed.
		for (int[] lip : lips) {
			int hx = lip[0] + World.FLOW_DX[lip[2]], hy = lip[1] + World.FLOW_DY[lip[2]];
			if (!landing(w, hx, hy)) {
				continue; // the cut went on down here; nowhere for this fall to land
			}
			for (int dy = -1; dy <= 1; dy++) {
				for (int dx = -1; dx <= 1; dx++) {
					int px = hx + dx, py = hy + dy;
					if (w.getTile(px, py, SURFACE_Z).getType() == Tile.TileType.TYPE_HOLE
							&& landing(w, px, py)) {
						// A wide river has lips side by side, and their pools overlap:
						// a core stays a core whichever lip's pool is laid over it.
						int had = w.getFlow(px, py, CAVE_Z);
						setBare(w, px, py, CAVE_Z, Tile.TileType.TYPE_WATER);
						if (dx == 0 && dy == 0) {
							boolean face = w.getTile(hx - World.FLOW_DX[lip[2]], hy - World.FLOW_DY[lip[2]], CAVE_Z)
									.getType() == Tile.TileType.TYPE_WALL;
							w.setFlow(px, py, CAVE_Z, lip[2], face ? World.FLOW_FACE : World.FLOW_STILL, true,
									World.FLOW_PLUNGE);
						} else if (!(World.flowPlunge(had) && World.flowStep(had))) {
							w.setFlow(px, py, CAVE_Z, 0, World.FLOW_STILL, false, World.FLOW_PLUNGE);
						}
					}
				}
			}
		}
		if (!lips.isEmpty()) {
			int[] lip = lips.get(0);
			runGorgeStream(w, cols, rows, lip[0] + World.FLOW_DX[lip[2]], lip[1] + World.FLOW_DY[lip[2]],
					horizontal, len);
		}
	}

	/** Open cave floor under the drop, or water on it -- a neighbouring lip's
	 *  pool, or a cave lake the fall lands in, which is its pool. A lake was
	 *  not a landing, so a fall over one kept its lip with nothing under it
	 *  (seed 5, once a river came to the gorge on a diagonal). */
	private static boolean landing(World w, int x, int y) {
		Tile.TileType t = w.getTile(x, y, CAVE_Z).getType();
		return w.getTile(x, y, CAVE_Z).isWalkable() || World.flowPlunge(w.getFlow(x, y, CAVE_Z))
				|| t == Tile.TileType.TYPE_WATER;
	}

	/** The river's way on from its plunge pool: a one-tile stream along the
	 *  gorge's bed (the cave floor under the cut), toward whichever end of the
	 *  gorge is farther, ending in a small pond where the bed does. Stays
	 *  under the drop by stepping sideways with the gorge's own wander. */
	private static void runGorgeStream(World w, int cols, int rows, int x, int y, boolean horizontal, int len) {
		int ax = horizontal ? 1 : 0, ay = horizontal ? 0 : 1; // along the gorge
		int px = ay, py = ax; // across it
		int ahead = 0, behind = 0;
		for (int k = 1; k < len && underGorge(w, x + k * ax, y + k * ay); k++) {
			ahead++;
		}
		for (int k = 1; k < len && underGorge(w, x - k * ax, y - k * ay); k++) {
			behind++;
		}
		if (behind > ahead) {
			ax = -ax;
			ay = -ay;
		}
		int dir = World.flowDir(ax, ay);
		java.util.HashSet<Integer> been = new java.util.HashSet<Integer>();
		been.add(y * cols + x);
		for (int step = 0; step < len; step++) {
			int nx = -1, ny = -1;
			for (int side : new int[] { 0, 1, -1 }) {
				int cx = x + ax + side * px, cy = y + ay + side * py;
				int cf = w.getFlow(cx, cy, CAVE_Z);
				// on through the plunge pool's own water, never back over the stream
				if (underGorge(w, cx, cy) && !been.contains(cy * cols + cx)
						&& (cf == 0 || World.flowPlunge(cf))) {
					nx = cx;
					ny = cy;
					break;
				}
			}
			if (nx < 0) {
				break;
			}
			if (w.getFlow(x, y, CAVE_Z) == 0 || !World.flowPlunge(w.getFlow(x, y, CAVE_Z))) {
				w.setFlow(x, y, CAVE_Z, World.flowDir(nx - x, ny - y), World.FLOW_STREAM, false);
			}
			if (!World.flowPlunge(w.getFlow(nx, ny, CAVE_Z))) {
				setBare(w, nx, ny, CAVE_Z, Tile.TileType.TYPE_WATER);
			}
			been.add(ny * cols + nx);
			x = nx;
			y = ny;
		}
		if (!World.flowPlunge(w.getFlow(x, y, CAVE_Z))) {
			w.setFlow(x, y, CAVE_Z, dir, World.FLOW_STILL, false); // the stream's end pools, still
		}
	}

	/** Open cave floor under the surface's drop. */
	private static boolean underGorge(World w, int x, int y) {
		return w.getTile(x, y, SURFACE_Z).getType() == Tile.TileType.TYPE_HOLE
				&& (w.getTile(x, y, CAVE_Z).isWalkable()
				|| w.getTile(x, y, CAVE_Z).getType() == Tile.TileType.TYPE_WATER);
	}

	/**
	 * Natural caverns for the bottom level, from the same kind of coordinate
	 * noise as the caves above but a different fold of it — sparser, with
	 * pools, fungus beds and crystal, and no pits: the bottom of the world
	 * has nothing to open onto. Its shape and its ground are the deep kind's
	 * to say ({@link DeepBiome}). Only virgin rock is carved, so the plant
	 * floor, its shell and its stairwell come through untouched. No polish
	 * pass: the underdark is allowed to be rougher than the caves.
	 */
	/** The underdark's heat field: above this the floor is basalt; above
	 *  {@link #MAGMA_POOL} it is molten; and within {@link #MAGMA_CHANNEL} of
	 *  the lane field's mid-line, inside the basalt, a magma channel runs. */
	static final double BASALT_FIELD = 0.64, MAGMA_POOL = 0.8, MAGMA_CHANNEL = 0.02;
	/** What a lichen crust can hold: a little over half a fungus bed's. */
	static final double LICHEN_FERTILITY = 0.35;

	/**
	 * A cave floor under the first: the first cave's rule (CaveBiome, the
	 * surface's region deciding what the cave grows), read off fields offset
	 * by the floor, so each floor's caverns lie somewhere else. Carved only
	 * from virgin rock, and not within two tiles of anything built, so the
	 * plant on the floor under the halls keeps its walls.
	 */
	private static void carveMiddleCaves(World w, int cols, int rows, BiomeMap regions, int z) {
		int k = CAVE_Z - z; // 1 for the second floor, 2 for the third
		int ox = 3700 * k, oy = 2900 * k;
		for (int x = 1; x < cols - 1; x++) {
			for (int y = 1; y < rows - 1; y++) {
				if (w.getTile(x, y, z).getType() != Tile.TileType.TYPE_WALL || builtNear(w, x, y, z, 2)) {
					continue;
				}
				double cave = Utils.noise2(x + 210 + ox, y + 770 + oy, 0.11);
				double pool = Utils.noise2(x + 1300 + ox, y + 90 + oy, 0.13);
				CaveBiome cb = CaveBiome.under(regions.at(x, y));
				if (!cb.hollow(x + ox, y + oy, cave)) {
					continue;
				}
				double deep = Utils.noise2(x + 40 + ox, y + 1500 + oy, 0.3);
				Tile.TileType t;
				if (pool > cb.water) {
					t = Tile.TileType.TYPE_WATER;
				} else if (pool > cb.fungus) {
					t = Tile.TileType.TYPE_FUNGUS;
				} else if (pool < cb.crystal) {
					t = pool < cb.crystal * 0.39 ? Tile.TileType.TYPE_CRYSTAL
							: pool < cb.crystal * 0.7 ? Tile.TileType.TYPE_CRYSTAL_BED
							: Tile.TileType.TYPE_CRYSTAL_SPARSE;
				} else if (pool < cb.dry) {
					t = Tile.TileType.TYPE_SAND;
				} else if (deep > cb.vent) {
					t = Tile.TileType.TYPE_VENT;
				} else {
					t = Tile.TileType.TYPE_STONE;
				}
				w.setTile(x, y, z, t);
				w.getTile(x, y, z).setFertility(t == Tile.TileType.TYPE_FUNGUS ? 0.6 : 0);
			}
		}
		smoothCave(w, cols, rows, z);
	}

	/** Whether anything other than natural rock and cave ground stands within
	 *  {@code r} of (x, y) on floor z. */
	private static boolean builtNear(World w, int x, int y, int z, int r) {
		for (int dx = -r; dx <= r; dx++) {
			for (int dy = -r; dy <= r; dy++) {
				int nx = x + dx, ny = y + dy;
				if (!w.isValid(nx, ny, z)) {
					continue;
				}
				Tile.TileType t = w.getTile(nx, ny, z).getType();
				if (!(t == Tile.TileType.TYPE_WALL || t == Tile.TileType.TYPE_WATER || t == Tile.TileType.TYPE_CRYSTAL
						|| t == Tile.TileType.TYPE_CRYSTAL_BED || t == Tile.TileType.TYPE_VENT || caveFloor(t))) {
					return true;
				}
			}
		}
		return false;
	}

	private static void carveDeepCaverns(World w, int cols, int rows, BiomeMap regions) {
		for (int x = 1; x < cols - 1; x++) {
			for (int y = 1; y < rows - 1; y++) {
				if (w.getTile(x, y, DEEP_Z).getType() != Tile.TileType.TYPE_WALL) {
					continue; // someone built here; the rock stops being ours
				}
				DeepBiome db = deepAt(regions, cols, rows, x, y);
				double cave = Utils.noise2(x + 910, y + 2400, 0.11);
				if (Math.abs(cave - 0.52) >= db.half && Utils.noise2(x + 4400, y + 5200, 0.06) <= db.room) {
					continue;
				}
				double pool = Utils.noise2(x + 2100, y + 610, 0.13);
				Tile.TileType t;
				if (pool > db.water) {
					t = Tile.TileType.TYPE_WATER;
				} else if (pool > db.fungus) {
					t = Tile.TileType.TYPE_FUNGUS;
				} else if (pool < db.crystal) {
					t = pool < db.crystal * 0.4 ? Tile.TileType.TYPE_CRYSTAL
							: pool < db.crystal * 0.73 ? Tile.TileType.TYPE_CRYSTAL_BED
							: Tile.TileType.TYPE_CRYSTAL_SPARSE;
				} else if (Utils.noise2(x + 7100, y + 300, 0.09) > db.salt) {
					t = Tile.TileType.TYPE_SALT; // a pan that dried: crust where a lake was
				} else if (Utils.noise2(x + 6200, y + 4100, 0.15) > db.lichen) {
					t = Tile.TileType.TYPE_LICHEN; // the deep's slow second food, on bare rock
				} else {
					t = Tile.TileType.TYPE_STONE;
				}
				// The volcanic deep: where a slow heat field runs high the cavern
				// floor is basalt, cooled lava in columns, and at its hottest it
				// is still molten -- magma pools, and narrow magma channels winding
				// through the basalt along a second field's mid-line. It takes the
				// ground whatever the pool field said: there is no lake or fungus
				// bed beside molten rock. The deep's kind moves the basalt's line
				// both ways, and the magma's only down: hot roots spread cooled
				// rock wide but no more molten rock than anywhere, so a walker
				// can still cross a fire deep, and a cold sea quenches both.
				double heat = Utils.noise2(x + 3300, y + 1700, 0.07) + Math.min(0, db.heat);
				double lane = Utils.noise2(x + 5000, y + 800, 0.05);
				if (heat > MAGMA_POOL || (heat > BASALT_FIELD && Math.abs(lane - 0.5) < MAGMA_CHANNEL)) {
					t = Tile.TileType.TYPE_MAGMA;
				} else if (heat + Math.max(0, db.heat) > BASALT_FIELD) {
					t = Tile.TileType.TYPE_BASALT;
				}
				w.setTile(x, y, DEEP_Z, t);
				w.getTile(x, y, DEEP_Z).setFertility(
						t == Tile.TileType.TYPE_FUNGUS ? 0.6 : t == Tile.TileType.TYPE_LICHEN ? LICHEN_FERTILITY : 0);
			}
		}
	}

	/**
	 * Stairwells from the cave level down into the underdark: the same cut
	 * {@link #sinkStairwell} the plant floor uses, one per cavern. Without
	 * these every cavern is sealed again by {@link #resealFromSurface} —
	 * falling down the gorge reaches the underdark, but a way IN that is not
	 * a way BACK leaves whatever took it starving in the dark, so the flood
	 * only counts what the stairs tie in properly.
	 *
	 * <p>This used to throw two darts: up to two hundred attempts at a random
	 * pair of coordinates, keeping the first two that happened to fit, thirty
	 * tiles apart. Two was the right number for one cavern and the wrong
	 * number for what is actually down there. The carve leaves 3894 tiles, of
	 * which 742 are water — and the underdark never gets the shallows pass
	 * that softens the lakes above (it runs {@code CAVE_Z..SURFACE_Z}), so
	 * that water is hard edge. It cuts the level into THIRTY-ONE separate
	 * caverns, seventeen of them twenty tiles or more, and those seventeen
	 * hold 96% of the walkable rock. Two darts can reach two of seventeen.
	 * The reseal then deleted the rest, which cost 44% of the underdark on
	 * average across twelve seeds and 84% at the worst of them — carved,
	 * populated with pools and fungus and crystal, and then quietly turned
	 * back into rock for want of a way in.
	 *
	 * <p>So: enumerate the caverns and give each one a stair, instead of
	 * guessing at coordinates and hoping. A cavern under twenty tiles is left
	 * alone deliberately — a pocket that small is not worth cutting a
	 * stairwell into, and the reseal is welcome to it.
	 *
	 * <p>Placement inside a cavern is the fitting site nearest its centroid,
	 * which is a tie-break with a reason: scanning order alone would put every
	 * stair at its cavern's north-west edge, a bias you would see on the map
	 * as soon as you looked. Nothing here draws from the RNG — the caverns are
	 * where they are, and the choice is fully determined by them.
	 */
	private static void linkDeepCaverns(World w, int cols, int rows) {
		linkCaverns(w, cols, rows, CAVE3_Z, DEEP_Z);
	}

	/** As {@link #linkDeepCaverns}, between any floor and the one under it:
	 *  every cavern of {@code lower} big enough for a stair gets its share of
	 *  stairwells up into cave floor on {@code upper}. */
	private static void linkCaverns(World w, int cols, int rows, int upper, int lower) {
		boolean[][] seen = new boolean[cols][rows];
		for (int sx = 0; sx < cols; sx++) {
			for (int sy = 0; sy < rows; sy++) {
				if (seen[sx][sy] || !w.getTile(sx, sy, lower).isWalkable()) {
					continue;
				}
				java.util.ArrayList<int[]> cavern = new java.util.ArrayList<int[]>();
				boolean alreadyLinked = floodCavern(w, seen, cols, rows, sx, sy, cavern, lower);
				if (alreadyLinked || cavern.size() < MIN_CAVERN_FOR_STAIRS) {
					continue;
				}
				stairCavern(w, cols, rows, cavern, upper, lower);
			}
		}
	}

	/**
	 * Cuts one cavern's share of stairwells: enough of them for its size, and
	 * spread across it rather than clustered.
	 *
	 * <p>The first stair goes at the fitting site nearest the centroid, which
	 * is where a single stair belongs and is exactly what a small cavern still
	 * gets. Every stair after that goes at the fitting site FARTHEST from the
	 * stairs already cut — farthest-point sampling, which spreads a handful of
	 * points over an arbitrary shape without needing to know the shape. Both
	 * choices are fully determined by the cavern; nothing here draws from the
	 * RNG.
	 *
	 * <p>Sites already cut exclude themselves on the next pass without any
	 * bookkeeping: {@link #stairwellFits} demands unbroken stone above, and a
	 * sunk stairwell leaves a hole and a ramp there. {@link #MIN_STAIR_GAP}
	 * does the rest, keeping two stairs from landing a few tiles apart in a
	 * long cavern where the farthest free site happens to be next door.
	 */
	private static void stairCavern(World w, int cols, int rows,
			java.util.List<int[]> cavern, int upper, int lower) {
		long cx = 0, cy = 0;
		for (int[] p : cavern) {
			cx += p[0];
			cy += p[1];
		}
		cx /= cavern.size();
		cy /= cavern.size();
		int want = Math.min(MAX_STAIRS_PER_CAVERN,
				Math.max(1, cavern.size() / TILES_PER_STAIRWELL));
		// Stairs take their facing in turn, as the link stations above do:
		// every cavern with four or more faces each way by construction, and
		// a cavern with one has it facing whichever way its centroid hashes
		// to, so the underdark as a whole does not lean one way. They all
		// climbed east before -- the one place the four-direction freedom the
		// engine has was not used in the world.
		int dirOffset = (int) (net.hedinger.prototype.engine.GroundTextures.hash01(
				(int) cx, (int) cy, 67) * 4) & 3;
		java.util.ArrayList<int[]> cut = new java.util.ArrayList<int[]>();
		while (cut.size() < want) {
			int u = (cut.size() + dirOffset) & 3;
			int bestX = -1, bestY = -1;
			long best = cut.isEmpty() ? Long.MAX_VALUE : Long.MIN_VALUE;
			for (int[] p : cavern) {
				if (!stairwellFits(w, cols, rows, p[0], p[1], u, upper, lower)) {
					continue;
				}
				if (cut.isEmpty()) {
					// The first: nearest the centroid, so a cavern with one
					// stair has it in the middle rather than at its north-west
					// edge, which is all scanning order would ever give.
					long d = (p[0] - cx) * (p[0] - cx) + (p[1] - cy) * (p[1] - cy);
					if (d < best) {
						best = d;
						bestX = p[0];
						bestY = p[1];
					}
					continue;
				}
				long near = Long.MAX_VALUE;
				for (int[] q : cut) {
					near = Math.min(near,
							(long) (p[0] - q[0]) * (p[0] - q[0]) + (long) (p[1] - q[1]) * (p[1] - q[1]));
				}
				if (near >= (long) MIN_STAIR_GAP * MIN_STAIR_GAP && near > best) {
					best = near;
					bestX = p[0];
					bestY = p[1];
				}
			}
			if (bestX < 0) {
				break; // the cavern has no room left that fits
			}
			// Two lanes wherever the tile beside the foot, across the slope,
			// also fits, so a body coming down does not have to wait for one
			// going up. This is the common case in a roomy cavern and the
			// reason the old one-lane-everywhere stairs felt like bottlenecks.
			int lanes = stairwellFits(w, cols, rows, bestX + Tile.dirDx((u + 1) & 3),
					bestY + Tile.dirDy((u + 1) & 3), u, upper, lower) ? 2 : 1;
			sinkStairwell(w, bestX, bestY, lanes, upper, lower, u);
			cut.add(new int[] { bestX, bestY });
		}
	}

	/** How much cavern buys another stairwell down from the caves.
	 *
	 *  <p>One per cavern was enough to stop the reseal deleting the underdark,
	 *  which is what that rule was for, but it is not enough to make the
	 *  underdark somewhere bodies move THROUGH: a single stair in a
	 *  three-hundred-tile cavern is a single door, and everything crossing
	 *  between the two floors queues at it. Sixty tiles is roughly an
	 *  eight-by-eight room per stair, near enough that a body in the dark is
	 *  usually within sight of a way up. */
	private static final int TILES_PER_STAIRWELL = 60;

	/** A ceiling on stairs per cavern, so one enormous connected underdark on
	 *  an unlucky seed does not turn into a colander. */
	private static final int MAX_STAIRS_PER_CAVERN = 12;

	/** The closest two stairwells in the same cavern may stand. Below this they
	 *  read as one wide stair rather than two ways up, which is not what the
	 *  count was spent on. */
	private static final int MIN_STAIR_GAP = 9;

	/** The smallest cavern worth cutting a stairwell into. Twenty tiles is
	 *  where the measured size distribution turns: caverns at or above it hold
	 *  96% of the underdark's walkable rock between them, and everything below
	 *  is a pocket of a dozen tiles that the reseal can have. */
	private static final int MIN_CAVERN_FOR_STAIRS = 20;

	/**
	 * Floods one cavern on the bottom level, collecting its tiles into
	 * {@code out}. Returns whether it already has a way in — the plant floor
	 * arrives here with its own two-lane stairwell already sunk, and cutting a
	 * second one into the same space would be a stair to nowhere new.
	 */
	private static boolean floodCavern(World w, boolean[][] seen, int cols, int rows,
			int sx, int sy, java.util.ArrayList<int[]> out, int lower) {
		boolean linked = false;
		java.util.Deque<int[]> q = new java.util.ArrayDeque<int[]>();
		q.add(new int[] { sx, sy });
		seen[sx][sy] = true;
		while (!q.isEmpty()) {
			int[] p = q.poll();
			out.add(p);
			Tile.TileType t = w.getTile(p[0], p[1], lower).getType();
			if (t == Tile.TileType.TYPE_RAMPUP || t == Tile.TileType.TYPE_RAMPDOWN) {
				linked = true;
			}
			int[][] card = { { p[0] + 1, p[1] }, { p[0] - 1, p[1] },
					{ p[0], p[1] + 1 }, { p[0], p[1] - 1 } };
			for (int[] n : card) {
				if (n[0] >= 0 && n[1] >= 0 && n[0] < cols && n[1] < rows
						&& !seen[n[0]][n[1]]
						&& w.getTile(n[0], n[1], lower).isWalkable()) {
					seen[n[0]][n[1]] = true;
					q.add(n);
				}
			}
		}
		return linked;
	}

	/**
	 * Whether a stairwell with its foot at {@code (bx, by)}, climbing toward
	 * {@code u}, lands in clean ground on both levels: plain cave floor above
	 * with a one-tile skirt, so the head does not open through a wall or into
	 * a lake, and carved cavern floor below for the landing and the climb.
	 * Measured in the slope's own frame -- {@code t} up it, {@code r} across
	 * -- so the same footprint is asked for whichever way the stair faces.
	 */
	private static boolean stairwellFits(World w, int cols, int rows, int bx, int by, int u,
			int upper, int lower) {
		int ax = Tile.dirDx(u), ay = Tile.dirDy(u);
		int cx = Tile.dirDx((u + 1) & 3), cy = Tile.dirDy((u + 1) & 3);
		for (int t = -1; t <= 3; t++) {
			for (int r = -1; r <= 1; r++) {
				int x = bx + t * ax + r * cx, y = by + t * ay + r * cy;
				// The world's own size, not COLS/ROWS: demoTerrain builds
				// 72x44 and 96x120 too. A margin of four keeps the cut off
				// the border rock on every side.
				if (x < 4 || y < 4 || x >= cols - 4 || y >= rows - 4) {
					return false;
				}
				if (w.getTile(x, y, upper).getType() != Tile.TileType.TYPE_STONE) {
					return false;
				}
			}
		}
		for (int t = 0; t <= 2; t++) {
			Tile.TileType d = w.getTile(bx + t * ax, by + t * ay, lower).getType();
			if (d != Tile.TileType.TYPE_STONE && d != Tile.TileType.TYPE_CRYSTAL_SPARSE
					&& d != Tile.TileType.TYPE_FUNGUS) {
				return false;
			}
		}
		return true;
	}

	/** One more {@link #sealUnreachable} flood, seeded from any mainland
	 *  surface tile — after the first seal the surface's walkable space IS the
	 *  mainland, so any walkable tile serves. */
	private static void resealFromSurface(World w, int cols, int rows) {
		for (int x = 2; x < cols - 2; x++) {
			for (int y = 2; y < rows - 2; y++) {
				if (w.getTile(x, y, SURFACE_Z).isWalkable()) {
					sealUnreachable(w, cols, rows, new int[] { x, y });
					return;
				}
			}
		}
	}

	/**
	 * Which plant the sward at (x, y) is drawn as (see {@link Tile#getFlora}).
	 *
	 * <p>The species follows the same moisture that decides where water and
	 * thicket go, so a walk toward the lakes passes from heather through flowers
	 * into fern -- the meadow reads as one gradient rather than a random tiling
	 * of four looks. Within its band each plant comes in STANDS, cut from a slow
	 * patch noise, because a fern bed is a place and a fern every fourth tile is
	 * confetti. Rocky ground grows moss on about half its grit and keeps its
	 * thin tufts on the rest, and the sphagnum mat is moss outright. Tall grass
	 * stays grass: it is what it says it is.
	 *
	 * <p>None of this moves food. The plant is a look on the same crop, at the
	 * fertility the band already gave the tile.
	 */
	public static int surfaceFlora(Tile.TileType t, int x, int y, double moist) {
		double patch = Utils.noise2(x + 3100, y + 450, 0.09);
		if (t == Tile.TileType.TYPE_ROCKY) {
			return patch > 0.50 ? Tile.FLORA_MOSS : Tile.FLORA_GRASS;
		}
		if (t == Tile.TileType.TYPE_SPHAGNUM) {
			return Tile.FLORA_MOSS; // the mat IS moss; its crop is drawn as moss
		}
		if (t != Tile.TileType.TYPE_FLOOR) {
			return Tile.FLORA_GRASS;
		}
		if (moist > 0.50) {
			return patch > 0.60 ? Tile.FLORA_FERN : Tile.FLORA_GRASS;
		}
		if (moist > 0.36) {
			return patch > 0.62 ? Tile.FLORA_FLOWERS : Tile.FLORA_GRASS;
		}
		return patch > 0.58 ? Tile.FLORA_HEATHER : Tile.FLORA_GRASS;
	}

	/** Whether the surface at (x, y) may become ravine: natural open ground,
	 *  well inside the rim, nothing man-made or already sunken within three
	 *  tiles, no water within one. */
	/** Whether a surface tile is a ramp's head, or the ground one out from it:
	 *  one or two steps uphill of a descending ramp. */
	private static boolean rampHead(World w, int x, int y) {
		for (int d = 0; d < 4; d++) {
			for (int k = 1; k <= 2; k++) {
				int rx = x - k * Tile.dirDx(d), ry = y - k * Tile.dirDy(d);
				Tile t = w.getTile(rx, ry, SURFACE_Z);
				if (t.getType() == Tile.TileType.TYPE_RAMPDOWN && t.getRampUphill() == d) {
					return true;
				}
			}
		}
		return false;
	}

	/** Whether a descending ramp stands within five tiles: a hole that near is
	 *  part of a station's opening. */
	private static boolean stationNear(World w, int x, int y) {
		for (int dx = -5; dx <= 5; dx++) {
			for (int dy = -5; dy <= 5; dy++) {
				if (w.getTile(x + dx, y + dy, SURFACE_Z).getType() == Tile.TileType.TYPE_RAMPDOWN) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean ravineCarvable(World w, int cols, int rows, int x, int y) {
		return ravineCarvable(w, cols, rows, x, y, false);
	}

	/** As above; with {@code riverOk}, moving water (a river) may lie beside
	 *  the cut -- it is what the gorge is sited to swallow -- while still
	 *  water (a lake, a pond) keeps its distance as before. */
	private static boolean ravineCarvable(World w, int cols, int rows, int x, int y, boolean riverOk) {
		if (x < 4 || y < 4 || x >= cols - 4 || y >= rows - 4) {
			return false;
		}
		switch (w.getTile(x, y, SURFACE_Z).getType()) {
		case TYPE_FLOOR:
		case TYPE_STONE:
		case TYPE_ROCKY:
		case TYPE_SAND:
		case TYPE_MUD:
		case TYPE_COVER:
		case TYPE_REEDS:
		case TYPE_TALLGRASS:
		case TYPE_SCRUB:
			break;
		default:
			return false;
		}
		// A gorge may run hard by a way down into the caves -- the ramp's side and
		// its opening's pits are no worse for a drop beside them -- but never
		// across the ramp's head or the ground just out from it, which is the
		// only way onto the ramp from the surface.
		if (rampHead(w, x, y)) {
			return false;
		}
		for (int dx = -3; dx <= 3; dx++) {
			for (int dy = -3; dy <= 3; dy++) {
				Tile.TileType n = w.getTile(x + dx, y + dy, SURFACE_Z).getType();
				boolean near = Math.abs(dx) <= 1 && Math.abs(dy) <= 1;
				if (n == Tile.TileType.TYPE_HOLE && stationNear(w, x + dx, y + dy)) {
					continue; // a station's opening: the gorge may meet it
				}
				if (n == Tile.TileType.TYPE_HOLE || n == Tile.TileType.TYPE_SHAFT
						|| n == Tile.TileType.TYPE_PAVED || n == Tile.TileType.TYPE_PLATE
						|| n == Tile.TileType.TYPE_DOCK || n == Tile.TileType.TYPE_RAIL) {
					return false;
				}
				if (near && (n == Tile.TileType.TYPE_WATER
						|| n == Tile.TileType.TYPE_SHALLOWS)
						&& !(riverOk && w.getFlow(x + dx, y + dy, SURFACE_Z) != 0)) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * Wire the surface and cave into a single connected space, at any size.
	 *
	 * <ol>
	 *   <li>Label the surface's walkable regions. Tiny walled-off nooks (fewer
	 *       than {@code MIN_REGION} tiles) are sealed to rock — they'd be
	 *       unreachable dead space otherwise.</li>
	 *   <li>Place a spread of underground link stations (grid-sampled, scaled to
	 *       the map's area), guaranteeing at least one inside every surviving
	 *       surface region — so no region is stranded on the surface.</li>
	 *   <li>Carve a cave backbone: connect the station landings with corridors,
	 *       so the underground is one traversable tunnel network linking the
	 *       regions.</li>
	 *   <li>Seal any cave pocket the backbone doesn't reach, so there are no
	 *       isolated underground areas.</li>
	 * </ol>
	 *
	 * The result is a world where any walkable tile can be reached from any other
	 * by land or by tunnel — which {@link WorldAudit#connectivity} verifies.
	 */
	private static void connectLevels(World w, int cols, int rows) {
		// 1. Label surface walkable regions (4-neighbour flood fill).
		int[][] label = new int[cols][rows];
		for (int[] c : label) {
			java.util.Arrays.fill(c, -1);
		}
		java.util.List<java.util.List<int[]>> regions = new java.util.ArrayList<java.util.List<int[]>>();
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				if (label[x][y] != -1 || !w.getTile(x, y, SURFACE_Z).isWalkable()) {
					continue;
				}
				java.util.List<int[]> members = new java.util.ArrayList<int[]>();
				int id = regions.size();
				java.util.Deque<int[]> q = new java.util.ArrayDeque<int[]>();
				label[x][y] = id;
				q.add(new int[] { x, y });
				while (!q.isEmpty()) {
					int[] p = q.poll();
					members.add(p);
					int[][] card = { { p[0] + 1, p[1] }, { p[0] - 1, p[1] },
							{ p[0], p[1] + 1 }, { p[0], p[1] - 1 } };
					for (int[] n : card) {
						if (n[0] >= 0 && n[1] >= 0 && n[0] < cols && n[1] < rows
								&& label[n[0]][n[1]] == -1 && w.getTile(n[0], n[1], SURFACE_Z).isWalkable()) {
							label[n[0]][n[1]] = id;
							q.add(n);
						}
					}
				}
				regions.add(members);
			}
		}

		// The largest surface region is the world's mainland: the connectivity
		// repair floods from here, so the main surface is never what gets sealed.
		java.util.List<int[]> mainland = null;
		for (java.util.List<int[]> members : regions) {
			if (mainland == null || members.size() > mainland.size()) {
				mainland = members;
			}
		}

		// 2 + 3. Where the stations go is the terrain's to say. A station is where
		// the bedrock opens -- the climb is cut into rock -- so it stands near rock
		// and well away from water, and as many stand as the rock offers room
		// for. Once they were a grid laid over the map, a point every forty tiles
		// snapped to the nearest walkable tile: a third of them rose out of open
		// meadow with no rock for fifteen tiles, one in six stood at a lake's
		// edge, and their aprons paved over lakes, rivers, bog and quicksand.
		final int MIN_REGION = 12;
		int[] rockDist = distanceTo(w, cols, rows, (x, y) -> rockAround(w, cols, rows, x, y));
		int[] lakeDist = distanceTo(w, cols, rows, (x, y) -> isWet(w, x, y, SURFACE_Z) && w.getFlow(x, y, SURFACE_Z) == 0);
		int[] riverDist = distanceTo(w, cols, rows, (x, y) -> isWet(w, x, y, SURFACE_Z) && w.getFlow(x, y, SURFACE_Z) != 0);
		boolean[] sealed = new boolean[regions.size()];
		java.util.List<int[]> cands = new java.util.ArrayList<int[]>();
		for (int id = 0; id < regions.size(); id++) {
			java.util.List<int[]> members = regions.get(id);
			if (members.size() < MIN_REGION) {
				sealed[id] = true;
				continue;
			}
			for (int[] p : members) {
				int i = p[1] * cols + p[0];
				int cliff = cliffFacing(w, cols, rows, p[0], p[1], lakeDist, riverDist);
				if (cliff >= 0) {
					// At a cliff's foot, the ramp leading in under it: these first,
					// and of them those under a south face, the face that is drawn.
					cands.add(new int[] { p[0], p[1], cliff == Tile.DIR_S ? -2 : -1, cliff });
				} else if (rockDist[i] <= STATION_ROCK_REACH && stationClear(w, cols, rows, p[0], p[1], lakeDist, riverDist)) {
					cands.add(new int[] { p[0], p[1], rockDist[i], stationFacing(w, cols, rows, p[0], p[1], rockDist) });
				}
			}
		}
		// Nearest the rock first; a fixed hash breaks ties, so the choice is the seed's.
		cands.sort((p, q) -> p[2] != q[2] ? Integer.compare(p[2], q[2])
				: Double.compare(net.hedinger.prototype.engine.GroundTextures.hash01(p[0], p[1], 67),
						net.hedinger.prototype.engine.GroundTextures.hash01(q[0], q[1], 67)));
		java.util.List<int[]> sites = new java.util.ArrayList<int[]>();
		for (int[] c : cands) {
			if (clearOfStations(c[0], c[1], sites, STATION_GAP)) {
				sites.add(new int[] { c[0], c[1], c[3] });
			}
		}
		// Every substantial region still gets a way down: where it has no rock to
		// cut into, its station goes at its clear site nearest rock; where no site
		// is clear of water, at its dry site farthest from any; failing that at
		// its centre, as before; where it cannot host one at all, it is sealed
		// rather than left stranded.
		for (int id = 0; id < regions.size(); id++) {
			if (sealed[id]) {
				continue;
			}
			boolean has = false;
			for (int[] st : sites) {
				has |= label[st[0]][st[1]] == id;
			}
			if (has) {
				continue;
			}
			int[] best = null;
			for (int[] p : regions.get(id)) {
				int i = p[1] * cols + p[0];
				if (stationClear(w, cols, rows, p[0], p[1], lakeDist, riverDist)
						&& clearOfStations(p[0], p[1], sites, 6)
						&& (best == null || rockDist[i] < rockDist[best[1] * cols + best[0]])) {
					best = p;
				}
			}
			if (best == null && regions.get(id).size() < ISLET) {
				// A small region with no site clear of water is an islet in a
				// lake: it stands as rock in the water rather than taking a
				// stairwell at the water's edge. Patchy lakes made many.
				sealed[id] = true;
				continue;
			}
			if (best == null) {
				int far = -1;
				for (int[] p : regions.get(id)) {
					int i = p[1] * cols + p[0], wet = Math.min(lakeDist[i], riverDist[i]);
					if (wet > far && stationFits(p[0], p[1], cols, rows) && dryApron(w, p[0], p[1])
							&& clearOfStations(p[0], p[1], sites, 6)) {
						far = wet;
						best = p;
					}
				}
			}
			if (best == null) {
				best = bestFittingSite(regions.get(id), cols, rows, sites);
			}
			if (best != null) {
				sites.add(new int[] { best[0], best[1], stationFacing(w, cols, rows, best[0], best[1], rockDist) });
			} else {
				sealed[id] = true;
			}
		}
		for (int id = 0; id < regions.size(); id++) {
			if (sealed[id]) {
				for (int[] p : regions.get(id)) {
					w.setTile(p[0], p[1], SURFACE_Z, Tile.TileType.TYPE_WALL);
					w.getTile(p[0], p[1], SURFACE_Z).setFertility(0);
				}
			}
		}
		if (sites.isEmpty()) {
			int fx = Math.min(cols - 5, Math.max(4, cols / 2)), fy = Math.min(rows - 5, Math.max(4, rows / 2));
			sites.add(new int[] { fx, fy, stationFacing(w, cols, rows, fx, fy, rockDist) });
		}
		// The tunnels link the stations nearest first, so each runs to a
		// neighbour and not across the map to wherever the list happened to go.
		java.util.List<int[]> chain = new java.util.ArrayList<int[]>();
		java.util.List<int[]> left = new java.util.ArrayList<int[]>(sites);
		chain.add(left.remove(0));
		while (!left.isEmpty()) {
			int[] last = chain.get(chain.size() - 1);
			int bi = 0;
			for (int k = 1; k < left.size(); k++) {
				int[] c = left.get(k), b = left.get(bi);
				if ((c[0] - last[0]) * (c[0] - last[0]) + (c[1] - last[1]) * (c[1] - last[1])
						< (b[0] - last[0]) * (b[0] - last[0]) + (b[1] - last[1]) * (b[1] - last[1])) {
					bi = k;
				}
			}
			chain.add(left.remove(bi));
		}
		sites = chain;

		// 4. Carve a station at each site, its ramp leading down toward the rock
		//    -- in under the cliff, where it stands at one -- then link the cave
		//    landings.
		for (int[] st : sites) {
			linkStation(w, st[0], st[1], st[2]);
		}
		for (int i = 1; i < sites.size(); i++) {
			carveCaveCorridor(w, sites.get(i - 1), sites.get(i), cols, rows);
		}

		// 5. Connectivity repair: flood the whole walkable space from the mainland
		//    (crossing levels exactly as a body does), and seal anything it can't
		//    reach — on either level. Whatever survives is, by construction, a
		//    single connected region: mainland + tunnel network + every surface
		//    region and cavern the tunnels tie in. Isolated pockets become rock.
		// Seeded from a mainland tile that is still walkable now: its first
		// tile was, when the regions were counted, but a station's apron or
		// stairwell can have been cut over it since -- and a seal seeded on
		// rock floods nothing and turns the whole surface to rock (seed 42,
		// once the biomes were read off the land: 45,000 of 50,000 tiles).
		int[] mainSeed = null;
		if (mainland != null) {
			for (int[] p : mainland) {
				if (w.getTile(p[0], p[1], SURFACE_Z).isWalkable()) {
					mainSeed = p;
					break;
				}
			}
		}
		sealUnreachable(w, cols, rows, mainSeed != null ? mainSeed : sites.get(0));
	}

	/** How near rock a station is cut, in tiles from its site. */
	private static final int STATION_ROCK_REACH = 4;
	/** How far a station stands from still water (a lake, a pond) and from a
	 *  river, in tiles from its site: its apron reaches two. */
	private static final int STATION_LAKE_CLEAR = 6, STATION_RIVER_CLEAR = 4;
	/** The least room between two stations along the rock, in tiles. */
	private static final int STATION_GAP = 28;

	/** Rock a station can be cut into: a cliff or outcrop, or the scree, stone
	 *  and rocky ground round it -- not the wall at the edge of the world. */
	private static boolean rockAround(World w, int cols, int rows, int x, int y) {
		if (x < 2 || y < 2 || x >= cols - 2 || y >= rows - 2) {
			return false;
		}
		switch (w.getTile(x, y, SURFACE_Z).getType()) {
		case TYPE_WALL, TYPE_RUBBLE, TYPE_STONE, TYPE_ROCKY:
			return true;
		default:
			return false;
		}
	}

	/** Each surface tile's distance, any way round, to the nearest tile {@code is}
	 *  holds for (a large number where there is none). */
	private static int[] distanceTo(World w, int cols, int rows, java.util.function.BiPredicate<Integer, Integer> is) {
		int[] d = new int[cols * rows];
		java.util.Arrays.fill(d, Integer.MAX_VALUE / 2);
		java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
		for (int i = 0; i < d.length; i++) {
			if (is.test(i % cols, i / cols)) {
				d[i] = 0;
				q.add(i);
			}
		}
		while (!q.isEmpty()) {
			int c = q.poll(), cx = c % cols, cy = c / cols;
			for (int dy = -1; dy <= 1; dy++) {
				for (int dx = -1; dx <= 1; dx++) {
					int nx = cx + dx, ny = cy + dy;
					if (nx >= 0 && ny >= 0 && nx < cols && ny < rows && d[ny * cols + nx] > d[c] + 1) {
						d[ny * cols + nx] = d[c] + 1;
						q.add(ny * cols + nx);
					}
				}
			}
		}
		return d;
	}

	/** Whether a station may stand at (x, y): inside the map, clear of still
	 *  water and rivers, and its apron on dry ground -- never a lake's water, a
	 *  bog pool or mire, or quicksand -- whichever way it faces. */
	private static boolean stationClear(World w, int cols, int rows, int x, int y, int[] lakeDist, int[] riverDist) {
		if (!stationFits(x, y, cols, rows)) {
			return false;
		}
		int i = y * cols + x;
		return lakeDist[i] > STATION_LAKE_CLEAR && riverDist[i] > STATION_RIVER_CLEAR && dryApron(w, x, y);
	}

	/** Whether a station's apron at (x, y), whichever way it faces, lies on dry
	 *  open ground: no water, no bog pool or mire, no quicksand under it, and no
	 *  cliff. A station stands beside the rock it is cut into, never quarries
	 *  it: the tables are raised over the rock that is left, and an apron that
	 *  paved a notch into a mesa's foot split its first storey, leaving the ramp
	 *  to the storeys above on a pocket nothing could reach. */
	private static boolean dryApron(World w, int x, int y) {
		for (int dy = -2; dy <= 2; dy++) {
			for (int dx = -2; dx <= 2; dx++) {
				switch (w.getTile(x + dx, y + dy, SURFACE_Z).getType()) {
				case TYPE_WATER, TYPE_SHALLOWS, TYPE_POOL, TYPE_MIRE, TYPE_QUICKSAND, TYPE_WALL:
					return false;
				default:
					break;
				}
			}
		}
		return true;
	}

	private static boolean clearOfStations(int x, int y, java.util.List<int[]> sites, int gap) {
		for (int[] st : sites) {
			if ((st[0] - x) * (st[0] - x) + (st[1] - y) * (st[1] - y) < gap * gap) {
				return false;
			}
		}
		return true;
	}

	/** The way a station at (x, y) faces where no cliff stands at its foot: its
	 *  ramp leads down toward the nearest rock, as one at a cliff's foot leads
	 *  in under the cliff -- so the climb from the cave rises away from it. */
	private static int stationFacing(World w, int cols, int rows, int x, int y, int[] rockDist) {
		int best = 0, bestD = Integer.MAX_VALUE;
		for (int u = 0; u < 4; u++) {
			int bx = x - Tile.dirDx(u), by = y - Tile.dirDy(u); // just past the ramp's foot
			if (bx < 0 || by < 0 || bx >= cols || by >= rows) {
				continue;
			}
			if (rockDist[by * cols + bx] < bestD) {
				bestD = rockDist[by * cols + bx];
				best = u;
			}
		}
		return best;
	}

	/**
	 * The way a station at (x, y) can face to stand at a cliff's foot, its ramp
	 * leading down in under the cliff, or -1 if it cannot: the cliff -- rock,
	 * not the world's border -- right behind the ramp's foot across both lanes,
	 * and before it, the foot, the slope, the head and the apron beside them,
	 * dry open ground, with no still water or river near. A south face first,
	 * the face the cliff is drawn with (§4). The rock behind the foot stays
	 * rock; only the cave under it is opened, which is where the ramp goes.
	 */
	private static int cliffFacing(World w, int cols, int rows, int x, int y, int[] lakeDist, int[] riverDist) {
		int i = y * cols + x;
		if (!stationFits(x, y, cols, rows) || lakeDist[i] <= STATION_LAKE_CLEAR || riverDist[i] <= STATION_RIVER_CLEAR) {
			return -1;
		}
		for (int u : new int[] { Tile.DIR_S, Tile.DIR_E, Tile.DIR_W, Tile.DIR_N }) {
			int ax = Tile.dirDx(u), ay = Tile.dirDy(u), cx = Tile.dirDx((u + 1) & 3), cy = Tile.dirDy((u + 1) & 3);
			boolean fits = true;
			for (int t = -2; t <= 2 && fits; t++) {
				for (int r = -1; r <= 2 && fits; r++) {
					int tx = x + t * ax + r * cx, ty = y + t * ay + r * cy;
					Tile.TileType ty0 = w.getTile(tx, ty, SURFACE_Z).getType();
					boolean wall = ty0 == Tile.TileType.TYPE_WALL && rockAround(w, cols, rows, tx, ty);
					if (t == -1 && (r == 0 || r == 1)) {
						fits = wall; // the cliff, behind the foot
					} else if (t < 0) {
						fits = wall || openDry(ty0); // under or along the cliff: rock, or dry ground
					} else {
						fits = openDry(ty0); // where the station stands
					}
				}
			}
			if (fits) {
				return u;
			}
		}
		return -1;
	}

	/** Dry open ground an apron may be paved on: not water, bog pool, mire,
	 *  quicksand or rock. */
	/**
	 * Whether opening a surface tile would part the walkable ground round it:
	 * whether its walkable side neighbours fall into more than one group once
	 * it is gone, joined only through walkable corners. A tile whose loss keeps
	 * its own neighbourhood in one piece keeps the whole world in one piece.
	 */
	private static boolean splitsGround(World w, int x, int y) {
		int[] rx = { 0, 1, 1, 1, 0, -1, -1, -1 }, ry = { -1, -1, 0, 1, 1, 1, 0, -1 };
		boolean[] on = new boolean[8];
		for (int i = 0; i < 8; i++) {
			on[i] = w.getTile(x + rx[i], y + ry[i], SURFACE_Z).isWalkable();
		}
		int groups = 0;
		for (int i = 0; i < 8; i += 2) { // each side neighbour starting a run round the ring
			if (on[i] && !(on[(i + 7) & 7] && on[(i + 6) & 7])) {
				groups++;
			}
		}
		if (groups == 0) {
			for (int i = 0; i < 8; i += 2) {
				if (on[i]) {
					return false; // the four sides join all the way round
				}
			}
		}
		return groups > 1;
	}

	/** Whether any of a surface tile's four neighbours is open water. */
	private static boolean besideWater(World w, int x, int y) {
		for (int d = 0; d < 4; d++) {
			switch (w.getTile(x + Tile.dirDx(d), y + Tile.dirDy(d), SURFACE_Z).getType()) {
			case TYPE_WATER, TYPE_SHALLOWS, TYPE_POOL:
				return true;
			default:
			}
		}
		return false;
	}

	private static boolean openDry(Tile.TileType t) {
		switch (t) {
		case TYPE_WATER, TYPE_SHALLOWS, TYPE_POOL, TYPE_MIRE, TYPE_QUICKSAND, TYPE_WALL:
			return false;
		default:
			return true;
		}
	}

	/** Any station-fitting tile in the region nearest its centroid (no distance
	 *  cap), avoiding crowding — the fallback when a region has no site clear of
	 *  water anywhere. Null
	 *  only when the region can host no station at all. */
	private static int[] bestFittingSite(java.util.List<int[]> members, int cols, int rows,
			java.util.List<int[]> taken) {
		double cx = 0, cy = 0;
		for (int[] p : members) {
			cx += p[0];
			cy += p[1];
		}
		cx /= members.size();
		cy /= members.size();
		int[] best = null;
		double bestD = Double.MAX_VALUE;
		for (int[] p : members) {
			int sx = p[0], sy = p[1];
			if (!stationFits(sx, sy, cols, rows)) {
				continue;
			}
			boolean crowded = false;
			for (int[] t : taken) {
				if (Math.abs(t[0] - sx) < 6 && Math.abs(t[1] - sy) < 6) {
					crowded = true;
					break;
				}
			}
			if (crowded) {
				continue;
			}
			double d = (sx - cx) * (sx - cx) + (sy - cy) * (sy - cy);
			if (d < bestD) {
				bestD = d;
				best = new int[] { sx, sy };
			}
		}
		return best;
	}

	/**
	 * The rivers that rise on the ground, as one drainage network: every open
	 * tile sheds its rain downhill, the water gathers, and wherever enough of
	 * it has gathered there is a river. A river starts where its catchment
	 * first passes {@link #RIVER_CATCHMENT}, joins the larger river it runs
	 * into, and ends in a lake or at the rim.
	 *
	 * <p>This replaced one droplet walk per spring: 30 to 45 short rivers a
	 * map (mean 21 to 41 tiles on a 288-wide map), of which only 1 to 9
	 * ever met another, a third ending in a pond at the first hollow. Water
	 * does not do that: it finds a way out of a hollow, and small streams
	 * meet and make big ones.
	 *
	 * <p>How: a priority flood from the outlets (the rim and the lakes) over
	 * the height the biomes read, so every open tile gets one way down that
	 * leads out, through a hollow if it must; then each tile's rain (more on
	 * damp ground) is added along that way. The height has a slow wander added
	 * ({@link #MEANDER}), so a river bends instead of running the field's
	 * straight fall line. A river grows from a brook to a two-tile channel as
	 * its catchment grows ({@link #RIVER_WIDE}).
	 *
	 * <p>Crossable by construction, as before: every ninth tile along the way
	 * to the outlet is a ford of shallows, counted from the outlet so the fords
	 * of a tributary and its river agree; the shore pass makes the brooks
	 * wadeable, and the fords pass guarantees a crossing within
	 * {@link #FORD_GAP} wherever these fell short.
	 */
	private static void carveRivers(World w, int cols, int rows, double[][] elevation, BiomeMap regions) {
		int z = SURFACE_Z, n = cols * rows;
		boolean[] open = new boolean[n];
		boolean[] lake = new boolean[n];
		double[] h = new double[n];
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				int i = y * cols + x;
				Tile.TileType t = w.getTile(x, y, z).getType();
				open[i] = x >= 2 && y >= 2 && x < cols - 2 && y < rows - 2 && t != Tile.TileType.TYPE_WALL;
				lake[i] = t == Tile.TileType.TYPE_WATER || t == Tile.TileType.TYPE_SHALLOWS;
				h[i] = elevation[x][y] + MEANDER * (Utils.noise2(x + 3100, y + 4100, MEANDER_FREQ) - 0.5);
			}
		}
		// A lake lies in low ground, and the ground falls toward it: within
		// LAKE_DRAW steps of one the height is drawn down toward its level, so
		// a river that comes near a lake runs into it rather than past it.
		int[] toLake = new int[n];
		java.util.Arrays.fill(toLake, Integer.MAX_VALUE);
		java.util.ArrayDeque<Integer> near = new java.util.ArrayDeque<>();
		for (int i = 0; i < n; i++) {
			if (lake[i]) {
				toLake[i] = 0;
				near.add(i);
			}
		}
		while (!near.isEmpty()) {
			int i = near.poll();
			if (toLake[i] >= LAKE_DRAW) {
				continue;
			}
			for (int k = 0; k < 8; k += 2) {
				int j = i + World.FLOW_DY[k] * cols + World.FLOW_DX[k];
				if (j >= 0 && j < n && open[j] && toLake[j] > toLake[i] + 1) {
					toLake[j] = toLake[i] + 1;
					near.add(j);
				}
			}
		}
		for (int i = 0; i < n; i++) {
			if (toLake[i] > 0 && toLake[i] <= LAKE_DRAW) {
				h[i] -= LAKE_PULL * (LAKE_DRAW + 1 - toLake[i]) / (LAKE_DRAW + 1);
				// And the wander fades out toward the shore: it is there to bend
				// a river, not to lift the ground between a river and the lake it
				// is running down to, which sent rivers past lakes they stood above.
				int x = i % cols, y = i / cols;
				double wander = MEANDER * (Utils.noise2(x + 3100, y + 4100, MEANDER_FREQ) - 0.5);
				h[i] -= wander * (LAKE_DRAW + 1 - toLake[i]) / (LAKE_DRAW + 1.0);
			}
		}
		// The flood: from every outlet inward, lowest first. A tile is reached
		// from the neighbour that got there first, which is its way down.
		int[] down = new int[n];
		int[] dist = new int[n]; // tiles along the way to the outlet
		double[] fill = new double[n];
		boolean[] done = new boolean[n];
		java.util.PriorityQueue<double[]> pq = new java.util.PriorityQueue<>(
				(p, q) -> p[0] != q[0] ? Double.compare(p[0], q[0]) : Double.compare(p[1], q[1]));
		java.util.Arrays.fill(down, -1);
		for (int y = 0; y < rows; y++) {
			for (int x = 0; x < cols; x++) {
				int i = y * cols + x;
				boolean rim = x < 3 || y < 3 || x >= cols - 3 || y >= rows - 3;
				if (open[i] && (rim || lake[i])) {
					done[i] = true;
					fill[i] = h[i];
					pq.add(new double[] { fill[i], i });
				}
			}
		}
		int[] order = new int[n];
		int reached = 0;
		while (!pq.isEmpty()) {
			int i = (int) pq.poll()[1];
			order[reached++] = i;
			int x = i % cols, y = i / cols;
			for (int k = 0; k < 8; k++) {
				int dx = World.FLOW_DX[k], dy = World.FLOW_DY[k];
				int j = (y + dy) * cols + x + dx;
				if (!open[j] || done[j]) {
					continue;
				}
				if (dx != 0 && dy != 0 && (!open[y * cols + x + dx] || !open[(y + dy) * cols + x])) {
					continue; // water does not squeeze through a corner of rock
				}
				done[j] = true;
				// Across a hollow the ground is level once filled, and a river laid
				// on a dead level runs as a ruled line from the lip. A whisper of
				// wander in how the level rises lets it bend there too.
				int jx = x + dx, jy = y + dy;
				fill[j] = Math.max(h[j], fill[i] + 1e-6
						+ FLAT_WANDER * Utils.noise2(jx + 5200, jy + 6100, 0.15));
				down[j] = i;
				dist[j] = dist[i] + 1;
				pq.add(new double[] { fill[j], j });
			}
		}
		// The rain, gathered: upstream first, each tile hands what it holds on.
		double[] acc = new double[n];
		int[] main = new int[n]; // each tile's largest inflow, or -1
		java.util.Arrays.fill(main, -1);
		for (int k = reached - 1; k >= 0; k--) {
			int i = order[k];
			int x = i % cols, y = i / cols;
			acc[i] += 0.5 + clamp01(rain(x, y));
			int d = down[i];
			if (d >= 0) {
				acc[d] += acc[i];
				if (main[d] < 0 || acc[i] > acc[main[d]]) {
					main[d] = i;
				}
			}
		}
		// A hollow a river runs through fills to its brim: a lake, which the
		// river enters and leaves at the lip. Without it the flood crosses the
		// hollow on a dead flat, and the river drew a ruled line across it.
		boolean[] pond = new boolean[n];
		java.util.ArrayDeque<Integer> grow = new java.util.ArrayDeque<>();
		for (int k = 0; k < reached; k++) {
			int i = order[k];
			// Only where the ground's biome keeps standing water at all: a
			// badland's hollow stays dry, and the river runs across it.
			if (!lake[i] && acc[i] >= RIVER_CATCHMENT && fill[i] - h[i] > HOLLOW_DEPTH
					&& regions.at(i % cols, i / cols).waterMoist <= 1) {
				pond[i] = true;
				grow.add(i);
			}
		}
		while (!grow.isEmpty()) {
			int i = grow.poll();
			int x = i % cols, y = i / cols;
			for (int k = 0; k < 8; k += 2) {
				int j = (y + World.FLOW_DY[k]) * cols + x + World.FLOW_DX[k];
				int jx = j % cols, jy = j / cols;
				// The same rough water table the biomes' lakes are cut on, so a
				// filled hollow comes with islands and bays, not as one blob.
				// Only inside the hollow: where the ground there rises near the
				// brim, it stands out of the water as an island.
				if (open[j] && !pond[j] && !lake[j] && regions.at(jx, jy).waterMoist <= 1
						&& fill[j] - h[j] > Math.max(0,
						HOLLOW_PATCH * (Utils.noise2(jx + 6300, jy + 2900, LAKE_PATCH_FREQ) - 0.5))) {
					pond[j] = true;
					grow.add(j);
				}
			}
		}
		for (int i = 0; i < n; i++) {
			if (pond[i]) {
				w.setTile(i % cols, i / cols, z, Tile.TileType.TYPE_WATER);
				w.getTile(i % cols, i / cols, z).setFertility(0);
			}
		}
		// The rivers, smallest first, so where two meet the larger one's
		// channel and flow are the ones left.
		java.util.List<Integer> river = new java.util.ArrayList<>();
		for (int k = 0; k < reached; k++) {
			int i = order[k];
			if (down[i] >= 0 && !lake[i] && !pond[i] && acc[i] >= RIVER_CATCHMENT) {
				river.add(i);
			}
		}
		river.sort((p, q) -> Double.compare(acc[p], acc[q]));
		boolean[] carved = new boolean[n];
		for (int i : river) {
			int x = i % cols, y = i / cols, d = down[i];
			int width = acc[i] >= RIVER_WIDE ? 2 : 1;
			boolean ford = dist[i] % 9 == 0;
			double drop = elevation[x][y] - elevation[d % cols][d / cols];
			int up = main[i];
			boolean outflow = up >= 0 && pond[up]; // leaves a lake: no spring
			boolean source = !outflow && (up < 0 || acc[up] < RIVER_CATCHMENT);
			boolean steep = drop > STEP_DROP;
			boolean steepAbove = !source && elevation[up % cols][up / cols] - elevation[x][y] > STEP_DROP;
			int speed = drop > RAPIDS_DROP ? World.FLOW_RAPIDS
					: width == 1 ? World.FLOW_STREAM : World.FLOW_SLOW;
			int dir = World.flowDir(d % cols - x, d / cols - y);
			for (int dx = 0; dx < width; dx++) {
				for (int dy = 0; dy < width; dy++) {
					int cx = x + dx, cy = y + dy, c = cy * cols + cx;
					if (!open[c] || (lake[c] || pond[c]) && !carved[c]) {
						continue; // rock stays rock, and a lake is not the river's to lay
					}
					w.setTile(cx, cy, z, ford ? Tile.TileType.TYPE_SHALLOWS : Tile.TileType.TYPE_WATER);
					w.getTile(cx, cy, z).setFertility(0);
					w.setFlow(cx, cy, z, dir, speed, steep && !steepAbove && dx == 0 && dy == 0,
							source && dx == 0 && dy == 0 ? World.FLOW_SPRING : 0);
					carved[c] = true;
				}
			}
			// A stream one tile wide that steps on a diagonal touches its next
			// tile only at a corner: it reads as a string of separate pools, and
			// nothing swims down it. So it takes the lower of the two tiles
			// round the corner as well, and runs on into the next one from there.
			int ddx = d % cols - x, ddy = d / cols - y;
			if (width == 1 && ddx != 0 && ddy != 0) {
				int ax = x + ddx, by = y + ddy;
				boolean side = elevation[ax][y] <= elevation[x][by];
				int cx = side ? ax : x, cy = side ? y : by, c = cy * cols + cx;
				if (open[c] && !((lake[c] || pond[c]) && !carved[c])) {
					w.setTile(cx, cy, z, ford ? Tile.TileType.TYPE_SHALLOWS : Tile.TileType.TYPE_WATER);
					w.getTile(cx, cy, z).setFertility(0);
					w.setFlow(cx, cy, z, World.flowDir(d % cols - cx, d / cols - cy), speed, false, 0);
					carved[c] = true;
				}
			}
		}
		// The new lakes take the shore the biomes give theirs: reeds at the
		// water's edge, then a band of mud. A lake cut out of dry grass read as
		// a hole in the map.
		int[] shore = new int[n];
		java.util.ArrayDeque<Integer> ring = new java.util.ArrayDeque<>();
		for (int i = 0; i < n; i++) {
			if (pond[i]) {
				ring.add(i);
			} else {
				shore[i] = Integer.MAX_VALUE;
			}
		}
		while (!ring.isEmpty()) {
			int i = ring.poll();
			if (shore[i] >= 2) {
				continue;
			}
			for (int k = 0; k < 8; k++) {
				int j = i + World.FLOW_DY[k] * cols + World.FLOW_DX[k];
				if (j < 0 || j >= n || shore[j] <= shore[i] + 1) {
					continue;
				}
				shore[j] = shore[i] + 1;
				ring.add(j);
				int x = j % cols, y = j / cols;
				Tile.TileType t = w.getTile(x, y, z).getType();
				if (!open[j] || carved[j] || lake[j] || t == Tile.TileType.TYPE_WATER
						|| t == Tile.TileType.TYPE_SHALLOWS) {
					continue; // rock, a river, another lake
				}
				boolean reeds = shore[j] == 1;
				w.setTile(x, y, z, reeds ? Tile.TileType.TYPE_REEDS : Tile.TileType.TYPE_MUD);
				w.getTile(x, y, z).setFertility(reeds ? 0 : 0.30);
				w.getTile(x, y, z).setFlora(0);
			}
		}
	}

	/** The rain, in tiles' worth (a tile sheds 0.5 to 1.5 by how damp it is),
	 *  that has to gather above a tile before it runs as a river. Lower
	 *  makes more, shorter rivers. */
	static final double RIVER_CATCHMENT = 420;
	/** How deep a hollow on a river's way must be, in the height's own
	 *  units, before it fills as a lake. */
	static final double HOLLOW_DEPTH = 0.24;
	/** How far the ground falls toward a lake within {@link #LAKE_REACH} of
	 *  it, at its shore, in the height's own units. */
	static final double LAKE_PULL = 0.12;
	/** How far, in steps over open ground, the ground falls toward a lake. */
	static final int LAKE_DRAW = 5;
	/** How much the level of a filled hollow wanders, so the river across it
	 *  bends; small enough that it never lifts a hollow out of being one. */
	static final double FLAT_WANDER = 2e-4;
	/** The catchment at which a brook becomes a two-tile river. */
	static final double RIVER_WIDE = 900;
	/** How far the height a river runs down wanders off the biomes' height,
	 *  so a river bends instead of running straight down the fall line. */
	static final double MEANDER = 0.16;
	/** How fast that wander changes across the map: the size of a bend. */
	static final double MEANDER_FREQ = 0.07;

	/** The farthest, in tiles along a river, that any reach may be from a
	 *  crossing. A herd driven to the bank is never more than this from a way
	 *  over, and a hunter is never more than this from the far side. */
	public static final int FORD_GAP = 8;

	/**
	 * Guarantees the crossings the carver's fords only make likely.
	 *
	 * <p>The carver lays a ford every ninth step, and the shallows pass makes
	 * the brook wadeable the whole way, so a river can be waded here and
	 * there. But a ford can be carved over by the next step, a reach can
	 * widen into a pool whose middle stays deep, and "likely" is how seed 42
	 * came to have a 29-tile reach with no way across it at all -- found by
	 * measuring, once rivers ran the length they were meant to.
	 *
	 * <p>A tile is a crossing when the whole width of the water through it,
	 * across the flow, can be walked. Every river tile is measured by its
	 * distance along the river to the nearest crossing; wherever that is more
	 * than {@link #FORD_GAP}, or there is none at all, that tile's whole width
	 * becomes shallows and the river is measured again -- unless the water
	 * there runs between rock, where a ford has no banks to join. Pure: draws
	 * nothing from the random stream.
	 */
	private static void layFords(World w, int cols, int rows, int z) {
		// Every tile is tried once -- waded where a crossing can be laid, set
		// aside where it cannot -- so each round settles one, and the pass ends
		// only when no reach is left far from a crossing it could have. A fixed
		// number of rounds spent most of them on the tiles between rock a long
		// reach is made of, and quit with a plain reach still fifteen tiles
		// from a ford.
		java.util.HashSet<Integer> tried = new java.util.HashSet<Integer>();
		for (;;) {
			int[] dist = fordDistances(w, cols, rows, z);
			int worst = -1, at = -1;
			for (int i = 0; i < dist.length; i++) {
				if (w.getFlow(i % cols, i / cols, z) == 0 || tried.contains(i)) {
					continue;
				}
				int d = dist[i] < 0 ? Integer.MAX_VALUE : dist[i];
				if (d > FORD_GAP && d > worst) {
					worst = d;
					at = i;
				}
			}
			if (at < 0) {
				return;
			}
			tried.add(at);
			int x = at % cols, y = at / cols;
			if (!crossable(w, x, y, z)) {
				continue;
			}
			int dir = World.flowDirOf(w.getFlow(x, y, z));
			int px = -World.FLOW_DY[dir], py = World.FLOW_DX[dir];
			wade(w, x, y, z);
			for (int s = -1; s <= 1; s += 2) {
				for (int k = 1; k < 8 && isWet(w, x + s * k * px, y + s * k * py, z); k++) {
					wade(w, x + s * k * px, y + s * k * py, z);
				}
			}
		}
	}

	/**
	 * Guarantees what the fords only make likely: that no walkable ground is
	 * cut off from the rest by water. A river that keeps its depth can close
	 * the one way out of a pocket -- a few tiles of bank between rock and the
	 * rim with a mesa's ramp landing on them, which the fringed river used to
	 * join to the plain -- and a ford every eight tiles along the river says
	 * nothing about a bank that can only be left across it. Every walkable
	 * region of the floor that is not the mainland and touches water gets
	 * the shortest wet path from it to the mainland waded. A region water
	 * cannot reach is left as it is; the world was whole before the rivers
	 * kept their depth, so there is none.
	 */
	private static void joinAcrossWater(World w, int cols, int rows, int z) {
		for (int round = 0; round < 64; round++) {
			int[] comp = new int[cols * rows];
			int n = 0, main = 0, mainSize = 0;
			java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
			for (int i = 0; i < comp.length; i++) {
				if (comp[i] != 0 || !w.getTile(i % cols, i / cols, z).isWalkable()) {
					continue;
				}
				int size = 0;
				comp[i] = ++n;
				q.add(i);
				while (!q.isEmpty()) {
					int c = q.poll();
					size++;
					int cx = c % cols, cy = c / cols;
					for (int k = 0; k < 4; k++) {
						int nx = cx + Tile.dirDx(k), ny = cy + Tile.dirDy(k);
						if (nx < 0 || ny < 0 || nx >= cols || ny >= rows) {
							continue;
						}
						int j = ny * cols + nx;
						if (comp[j] == 0 && w.getTile(nx, ny, z).isWalkable()) {
							comp[j] = n;
							q.add(j);
						}
					}
				}
				if (size > mainSize) {
					mainSize = size;
					main = n;
				}
			}
			if (n <= 1) {
				return;
			}
			// The shortest wet path from any stranded tile to the mainland: a
			// flood through water from every stranded region at once, parents
			// kept, stopped at the first mainland tile reached.
			int[] from = new int[cols * rows];
			java.util.Arrays.fill(from, -1);
			for (int i = 0; i < comp.length; i++) {
				if (comp[i] != 0 && comp[i] != main) {
					from[i] = i;
					q.add(i);
				}
			}
			int reached = -1;
			while (!q.isEmpty() && reached < 0) {
				int c = q.poll();
				int cx = c % cols, cy = c / cols;
				for (int k = 0; k < 4 && reached < 0; k++) {
					int nx = cx + Tile.dirDx(k), ny = cy + Tile.dirDy(k);
					if (nx < 1 || ny < 1 || nx >= cols - 1 || ny >= rows - 1) {
						continue;
					}
					int j = ny * cols + nx;
					if (from[j] >= 0) {
						continue;
					}
					if (comp[j] == main) {
						from[j] = c;
						reached = j;
					} else if (isWet(w, nx, ny, z) && !World.flowFalls(w.getFlow(nx, ny, z))
							&& !World.flowPlunge(w.getFlow(nx, ny, z))) {
						from[j] = c;
						q.add(j);
					}
				}
			}
			if (reached < 0) {
				return; // nothing left that water can join
			}
			for (int c = from[reached]; from[c] != c; c = from[c]) {
				wade(w, c % cols, c / cols, z);
			}
		}
	}

	/** Whether a crossing could be laid at a river tile: ground to stand on
	 *  across both banks, and nothing across the channel that must stay deep.
	 *  A ford joins two banks; where the river runs between rock -- cut
	 *  through the rim, or a gorge wall -- there is nothing to cross to, and
	 *  wading the water there only made an island no body could reach. A
	 *  fall's lip and a plunge pool's core are deep by nature, and a tile in
	 *  line with one would be waded without ever becoming a way across. */
	public static boolean crossable(World w, int x, int y, int z) {
		int f = w.getFlow(x, y, z);
		if (World.flowFalls(f) || World.flowPlunge(f)) {
			return false;
		}
		int dir = World.flowDirOf(f);
		int px = -World.FLOW_DY[dir], py = World.FLOW_DX[dir];
		return bankWalkable(w, x, y, z, px, py) && bankWalkable(w, x, y, z, -px, -py)
				&& wadeable(w, x, y, z, px, py) && wadeable(w, x, y, z, -px, -py);
	}

	/** Whether every wet tile from (x, y) along (dx, dy), as far as a ford
	 *  reaches, can be waded or already is: none is a lip or a pool's core
	 *  still deep. */
	private static boolean wadeable(World w, int x, int y, int z, int dx, int dy) {
		for (int k = 1; k < 8 && isWet(w, x + k * dx, y + k * dy, z); k++) {
			int f = w.getFlow(x + k * dx, y + k * dy, z);
			if ((World.flowFalls(f) || World.flowPlunge(f))
					&& !w.getTile(x + k * dx, y + k * dy, z).isWalkable()) {
				return false;
			}
		}
		return true;
	}

	/** Whether the first dry tile beyond the water, from (x, y) along (dx, dy),
	 *  is ground a body can stand on. */
	private static boolean bankWalkable(World w, int x, int y, int z, int dx, int dy) {
		for (int k = 1; k < 9; k++) {
			int bx = x + k * dx, by = y + k * dy;
			if (!isWet(w, bx, by, z)) {
				return w.getTile(bx, by, z).isWalkable();
			}
		}
		return false;
	}

	private static void wade(World w, int x, int y, int z) {
		int f = w.getFlow(x, y, z);
		if (World.flowFalls(f) || World.flowPlunge(f)) {
			return; // a lip, or a plunge pool: deep by its nature, and marked for the art
		}
		if (w.getTile(x, y, z).getType() == Tile.TileType.TYPE_WATER) {
			w.setTile(x, y, z, Tile.TileType.TYPE_SHALLOWS);
			w.getTile(x, y, z).setFertility(0);
		}
	}

	private static boolean isWet(World w, int x, int y, int z) {
		Tile.TileType t = w.getTile(x, y, z).getType();
		return t == Tile.TileType.TYPE_WATER || t == Tile.TileType.TYPE_SHALLOWS;
	}

	/** Each river tile's distance, along the river, to the nearest crossing
	 *  (-1 where none is reachable): see {@link #layFords}. */
	public static int[] fordDistances(World w, int cols, int rows, int z) {
		int[] dist = new int[cols * rows];
		java.util.Arrays.fill(dist, -1);
		java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
		for (int y = 2; y < rows - 2; y++) {
			for (int x = 2; x < cols - 2; x++) {
				int f = w.getFlow(x, y, z);
				if (f == 0 || !w.getTile(x, y, z).isWalkable()) {
					continue;
				}
				int d = World.flowDirOf(f), px = -World.FLOW_DY[d], py = World.FLOW_DX[d];
				boolean across = true;
				for (int s = -1; s <= 1 && across; s += 2) {
					for (int k = 1; k < 8 && isWet(w, x + s * k * px, y + s * k * py, z); k++) {
						if (!w.getTile(x + s * k * px, y + s * k * py, z).isWalkable()) {
							across = false;
							break;
						}
					}
				}
				if (across) {
					dist[y * cols + x] = 0;
					q.add(y * cols + x);
				}
			}
		}
		while (!q.isEmpty()) {
			int c = q.poll(), cx = c % cols, cy = c / cols;
			for (int dy = -1; dy <= 1; dy++) {
				for (int dx = -1; dx <= 1; dx++) {
					int nx = cx + dx, ny = cy + dy;
					if (nx < 0 || ny < 0 || nx >= cols || ny >= rows) {
						continue;
					}
					int j = ny * cols + nx;
					if (dist[j] < 0 && w.getFlow(nx, ny, z) != 0) {
						dist[j] = dist[c] + 1;
						q.add(j);
					}
				}
			}
		}
		return dist;
	}

	/** How close to the map's edge a river's head may lie and still be water
	 *  coming in from beyond it, which rises nowhere in the world. */
	private static final int RIM_INFLOW = 4;

	/**
	 * Every river rises somewhere a body can see it rise. The carver marks a
	 * spring where each river starts, but the passes after it can build across
	 * a channel -- a station's apron, the ground relaid round a ramp -- and the
	 * reach below the cut then ran out of the grass. A reach whose head has no
	 * water upstream of it, along its own flow or flowing into it, rises at a
	 * spring there: the river sinks under what was built and comes up past it.
	 * A lip with nothing above it is a gorge's far-bank remnant, pouring water
	 * from nowhere into the drop, and is stilled. The one head left as it is
	 * lies at the edge of the world, where the water comes in from beyond it.
	 */
	private static void everyRiverRises(World w, int cols, int rows) {
		int z = SURFACE_Z;
		// Until none is left: stilling a lip can leave the water that ran into it
		// a head of its own. Each round marks a spring or stills moving water, so
		// it ends.
		for (java.util.List<Integer> heads = risingNowhere(w); !heads.isEmpty(); heads = risingNowhere(w)) {
			for (int head : heads) {
				int x = head % cols, y = head / cols, f = w.getFlow(x, y, z), d = World.flowDirOf(f);
				if (World.flowFalls(f)) {
					w.setFlow(x, y, z, d, World.FLOW_STILL, false);
				} else {
					w.setFlow(x, y, z, d, World.flowSpeed(f), World.flowStep(f), World.FLOW_SPRING);
				}
			}
		}
	}

	/**
	 * The heads of the surface's reaches of moving water that rise nowhere:
	 * no spring or plunge pool in the reach, no water upstream of any of its
	 * heads, and its head not at the edge of the world, where water comes in
	 * from beyond it. One head per reach, the highest. A finished world has
	 * none; this is the rule {@link #everyRiverRises} makes true and the check
	 * that it is.
	 */
	public static java.util.List<Integer> risingNowhere(World w) {
		int z = w.getSurfaceZ(), cols = w.getColums(), rows = w.getRows();
		java.util.ArrayList<Integer> out = new java.util.ArrayList<Integer>();
		boolean[] seen = new boolean[cols * rows];
		java.util.ArrayList<Integer> reach = new java.util.ArrayList<Integer>();
		for (int i = 0; i < seen.length; i++) {
			if (seen[i] || w.getFlow(i % cols, i / cols, z) == 0) {
				continue;
			}
			// One reach: moving or marked water joined across its own width.
			reach.clear();
			reach.add(i);
			seen[i] = true;
			boolean rises = false;
			for (int k = 0; k < reach.size(); k++) {
				int c = reach.get(k), cx = c % cols, cy = c / cols, f = w.getFlow(cx, cy, z);
				rises |= World.flowSpring(f) || World.flowPlunge(f);
				for (int dy = -1; dy <= 1; dy++) {
					for (int dx = -1; dx <= 1; dx++) {
						int nx = cx + dx, ny = cy + dy;
						if (nx >= 0 && ny >= 0 && nx < cols && ny < rows && !seen[ny * cols + nx]
								&& w.getFlow(nx, ny, z) != 0) {
							seen[ny * cols + nx] = true;
							reach.add(ny * cols + nx);
						}
					}
				}
			}
			if (rises) {
				continue;
			}
			// Its heads: moving water nothing in the reach flows into, and
			// nothing of it lies upstream of. Fed if any head has water above it
			// -- a lake it leaves, a stilled tile of its own channel.
			java.util.HashSet<Integer> in = new java.util.HashSet<Integer>(reach);
			int head = -1;
			double highest = -1;
			boolean fed = false;
			for (int c : reach) {
				int cx = c % cols, cy = c / cols, f = w.getFlow(cx, cy, z);
				if (World.flowSpeed(f) == World.FLOW_STILL && !World.flowFalls(f)) {
					continue;
				}
				int d = World.flowDirOf(f), ux = cx - World.FLOW_DX[d], uy = cy - World.FLOW_DY[d];
				if (in.contains(uy * cols + ux) || flowsInto(w, cx, cy, z, in, cols)) {
					continue;
				}
				fed |= isWet(w, ux, uy, z);
				double e = relief(cx, cy);
				if (e > highest) {
					highest = e;
					head = c;
				}
			}
			if (fed || head < 0) {
				continue;
			}
			int x = head % cols, y = head / cols;
			if (x < RIM_INFLOW || y < RIM_INFLOW || x >= cols - RIM_INFLOW || y >= rows - RIM_INFLOW) {
				continue; // from beyond the edge of the world
			}
			out.add(head);
		}
		return out;
	}

	/** How many tiles of ground stand between a spring and the nearest drop --
	 *  a hole, a pit, a shaft, the open edge of a table -- at the least. */
	@net.hedinger.prototype.engine.Unit("tiles")
	public static final int SPRING_CLEARANCE = 2;

	/** Cave the gorge may open onto: rock it cuts on down through, or the
	 *  cave's own floor, water, beds and pits it comes to rest on. */
	private static boolean naturalCave(Tile.TileType t) {
		switch (t) {
		case TYPE_WALL, TYPE_STONE, TYPE_WATER, TYPE_FUNGUS, TYPE_CRYSTAL_BED, TYPE_CRYSTAL_SPARSE, TYPE_VENT, TYPE_HOLE:
			return true;
		default:
			return false;
		}
	}

	/** Whether a spring lies within {@code r} tiles of (x, y, z), any way round. */
	private static boolean springNear(World w, int x, int y, int z, int r) {
		for (int dy = -r; dy <= r; dy++) {
			for (int dx = -r; dx <= r; dx++) {
				if (World.flowSpring(w.getFlow(x + dx, y + dy, z))) {
					return true;
				}
			}
		}
		return false;
	}

	/** Whether a drop lies within {@code r} tiles of (x, y, z), any way round. */
	public static boolean dropNear(World w, int x, int y, int z, int r) {
		for (int dy = -r; dy <= r; dy++) {
			for (int dx = -r; dx <= r; dx++) {
				if (w.getTile(x + dx, y + dy, z).isDrop()) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * No spring on the ground rises at the lip of a drop. The ground's rivers
	 * are carved before anything opens the surface, and the station pits, the
	 * shafts and the gorge laid after them can land two tiles from a river's
	 * head: water welling up at the edge of a pit. Such a spring rises lower
	 * down instead, at the first tile of its own river clear of every drop by
	 * {@link #SPRING_CLEARANCE}, and the brook above it goes back to the bank
	 * it was cut through -- the ground beside it, so the bank closes over
	 * seamlessly. Fixing the carver instead would mean moving the pits and the
	 * gorge, and every pass after them with them. (The gorge itself keeps its
	 * cut clear of the springs there are when it is cut.)
	 *
	 * <p>A spring with no tile of its river clear of the drop is a remnant: a
	 * few tiles of a river the gorge cut through, left at its rim with a
	 * spring the rising pass gave them. It is no river, and becomes still
	 * water, a pool at the rim ({@link #stillRemnant}).
	 */
	private static void springsClearOfDrops(World w, int cols, int rows) {
		int z = SURFACE_Z;
		for (int y = 1; y < rows - 1; y++) {
			for (int x = 1; x < cols - 1; x++) {
				int f = w.getFlow(x, y, z);
				if (!World.flowSpring(f) || !dropNear(w, x, y, z, SPRING_CLEARANCE)) {
					continue;
				}
				// Down the river to the first tile clear of drops.
				java.util.ArrayList<Integer> above = new java.util.ArrayList<Integer>();
				int cx = x, cy = y, g = f, at = -1;
				for (int k = 0; k < 2 * SPRING_CLEARANCE + 4; k++) {
					if (World.flowSpeed(g) == World.FLOW_STILL || World.flowFalls(g) || World.flowPlunge(g)) {
						break; // the river stops, or goes over, before it clears the drop
					}
					if (!dropNear(w, cx, cy, z, SPRING_CLEARANCE)) {
						at = cy * cols + cx;
						break;
					}
					above.add(cy * cols + cx);
					int d = World.flowDirOf(g);
					cx += World.FLOW_DX[d];
					cy += World.FLOW_DY[d];
					g = w.getFlow(cx, cy, z);
				}
				if (at < 0) {
					stillRemnant(w, cols, rows, x, y);
					continue;
				}
				int ax = at % cols, ay = at / cols, af = w.getFlow(ax, ay, z);
				w.setFlow(ax, ay, z, World.flowDirOf(af), World.flowSpeed(af), World.flowStep(af), World.FLOW_SPRING);
				for (int c : above) {
					int bx = c % cols, by = c / cols;
					w.setFlow(bx, by, z, 0, World.FLOW_STILL, false);
					Tile bank = null;
					for (int k = 0; k < 8 && bank == null; k++) {
						Tile n = w.getTile(bx + World.FLOW_DX[k], by + World.FLOW_DY[k], z);
						if (naturalGround(n.getType()) && !isWet(w, bx + World.FLOW_DX[k], by + World.FLOW_DY[k], z)) {
							bank = n;
						}
					}
					w.setTile(bx, by, z, bank != null ? bank.getType() : Tile.TileType.TYPE_FLOOR);
					w.getTile(bx, by, z).setFertility(bank != null ? bank.getFertility() : 0);
					// And the bank's plant with it: a fresh tile is drawn as grass,
					// and a reach dried back into a bog came out sphagnum of grass.
					w.getTile(bx, by, z).setFlora(bank != null ? bank.getFlora() : Tile.FLORA_GRASS);
				}
			}
		}
	}

	/**
	 * Stills the reach of moving water a remnant spring at (x, y) heads: its
	 * water stays, a pool at the rim, but nothing moves, rises or goes over.
	 * A lip of it that was the only fall into its plunge pool takes the pool's
	 * marks with it, or the pool a storey down would churn under a fall that
	 * is not there.
	 */
	private static void stillRemnant(World w, int cols, int rows, int x, int y) {
		int z = SURFACE_Z;
		java.util.ArrayList<Integer> reach = new java.util.ArrayList<Integer>();
		java.util.HashSet<Integer> seen = new java.util.HashSet<Integer>();
		reach.add(y * cols + x);
		seen.add(y * cols + x);
		for (int k = 0; k < reach.size(); k++) {
			int c = reach.get(k), cx = c % cols, cy = c / cols;
			for (int dy = -1; dy <= 1; dy++) {
				for (int dx = -1; dx <= 1; dx++) {
					int nx = cx + dx, ny = cy + dy, n = ny * cols + nx;
					int nf = w.getFlow(nx, ny, z);
					if (nf != 0 && !World.flowPlunge(nf) && seen.add(n)) {
						reach.add(n);
					}
				}
			}
		}
		for (int c : reach) {
			int cx = c % cols, cy = c / cols, f = w.getFlow(cx, cy, z);
			w.setFlow(cx, cy, z, 0, World.FLOW_STILL, false);
			if (!World.flowFalls(f)) {
				continue;
			}
			int d = World.flowDirOf(f), hx = cx + World.FLOW_DX[d], hy = cy + World.FLOW_DY[d];
			boolean another = false; // does any other fall still land in this pool?
			for (int dy = -2; dy <= 2 && !another; dy++) {
				for (int dx = -2; dx <= 2 && !another; dx++) {
					int lf = w.getFlow(hx + dx, hy + dy, z);
					if (World.flowFalls(lf)) {
						int lx = hx + dx + World.FLOW_DX[World.flowDirOf(lf)], ly = hy + dy + World.FLOW_DY[World.flowDirOf(lf)];
						another = Math.abs(lx - hx) <= 1 && Math.abs(ly - hy) <= 1;
					}
				}
			}
			if (!another) {
				for (int dy = -1; dy <= 1; dy++) {
					for (int dx = -1; dx <= 1; dx++) {
						int pf = w.getFlow(hx + dx, hy + dy, z - 1);
						if (World.flowPlunge(pf)) {
							w.setFlow(hx + dx, hy + dy, z - 1, 0, World.FLOW_STILL, false);
						}
					}
				}
			}
		}
	}

	/** Whether any tile of a reach flows into (x, y). */
	private static boolean flowsInto(World w, int x, int y, int z, java.util.Set<Integer> reach, int cols) {
		for (int dy = -1; dy <= 1; dy++) {
			for (int dx = -1; dx <= 1; dx++) {
				int nf = w.getFlow(x + dx, y + dy, z);
				if ((dx != 0 || dy != 0) && reach.contains((y + dy) * cols + x + dx)
						&& World.flowSpeed(nf) != World.FLOW_STILL
						&& dx + World.FLOW_DX[World.flowDirOf(nf)] == 0 && dy + World.FLOW_DY[World.flowDirOf(nf)] == 0) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * A river's last reach is still water wherever the channel stops short:
	 * at the rim, in a basin, against a causeway or a landing a later pass
	 * laid across it. Left moving, its marks would slide into the bank it ends
	 * against. Runs after every pass that shapes the water or builds across
	 * it, because a channel built over keeps the flow the carver gave it:
	 * water flowing into a wall, or still carrying a current on a tile that is
	 * now stone. Before the fords pass, which only wades and measures each
	 * reach of river as it will stay: a head-on meeting stilled after the
	 * fords splits a reach from the crossing it was measured by. A fall is not a dead end: water pointing at a drop leaves over
	 * the edge, and a lip or a plunge pool's core carries its mark and its
	 * way whatever lies beyond it. Two rivers meeting head-on in one valley are stilled at the
	 * meeting. One pass: stilling a cell leaves the one upstream pointing
	 * into still water, which is right -- water flows into still water.
	 */
	private static void stillDeadEnds(World w, int cols, int rows) {
		for (int y = 1; y < rows - 1; y++) {
			for (int x = 1; x < cols - 1; x++) {
				int f = w.getFlow(x, y, SURFACE_Z);
				if (f == 0) {
					continue;
				}
				if (World.flowFalls(f) || World.flowPlunge(f)) {
					continue; // a lip, or the pool's core under one: marked, and pointing where the fall goes
				}
				Tile.TileType here = w.getTile(x, y, SURFACE_Z).getType();
				if (here != Tile.TileType.TYPE_WATER && here != Tile.TileType.TYPE_SHALLOWS) {
					w.setFlow(x, y, SURFACE_Z, 0, World.FLOW_STILL, false); // built over: no water here now
					continue;
				}
				int d = World.flowDirOf(f);
				int nx = x + World.FLOW_DX[d], ny = y + World.FLOW_DY[d];
				Tile next = w.getTile(nx, ny, SURFACE_Z);
				if (next.isDrop()) {
					continue; // a fall
				}
				Tile.TileType t = next.getType();
				int nf = w.getFlow(nx, ny, SURFACE_Z);
				boolean headOn = nf != 0 && nx + World.FLOW_DX[World.flowDirOf(nf)] == x
						&& ny + World.FLOW_DY[World.flowDirOf(nf)] == y;
				if ((t != Tile.TileType.TYPE_WATER && t != Tile.TileType.TYPE_SHALLOWS) || headOn) {
					// A spring that goes nowhere is still a spring: the water rises and stands.
					w.setFlow(x, y, SURFACE_Z, d, World.FLOW_STILL, false,
							World.flowSpring(f) ? World.FLOW_SPRING : 0);
				}
			}
		}
	}

	/**
	 * How steep a step down the elevation field has to be before the river runs
	 * fast over it, and before its bed breaks the surface clean across the
	 * channel (a cascade). In units of the field's own value per tile; set off
	 * the distribution of steps the carver actually takes (seeds 42, 3 and 7:
	 * p83 and p97 of the drop), so rapids are one stretch in six, cascades one in thirty.
	 */
	static final double RAPIDS_DROP = 0.040, STEP_DROP = 0.052;

	/**
	 * One river, from its spring to wherever its water stops: the one walker
	 * every river in the world is carved by, whether it rises on the ground
	 * or on a table in the sky.
	 *
	 * <p>It rises at a spring ({@link World#FLOW_SPRING}), the first tile it
	 * lays. On the ground it walks downhill with a light meander, carving as it
	 * goes: a brook near the spring, a slow river two tiles wide lower down,
	 * rapids and cascades where the ground falls away under it, a ford every
	 * ninth step, until it joins standing water or an earlier river, ponds in a
	 * basin with no way down, or reaches the rim. Each tile it lays is given
	 * the way it flows -- the step the walk takes next -- and how fast;
	 * recording that draws on no random stream.
	 *
	 * <p>A table is flat, so its downhill is the way to its lip: {@code toward}
	 * gives each table tile its next step there and {@code lipDir} the way over
	 * the edge ({@link #tableCourse}). Within {@link #EDGE_REACH} steps of an
	 * edge it can go over, though, it goes over by the shortest way
	 * ({@link #nearestLip}) rather than on along the edge to the lip its table
	 * would choose. Up there the river is a brook of shallows, so it walls
	 * nothing off on a table a ramp or two serve. At the lip it falls a storey
	 * into a plunge pool. On a lower table it crosses that table the same way,
	 * from the pool, and falls again; it steps down storey by storey until it
	 * lands on the ground, and walks on from the pool's far side as the same
	 * river, at its own age: as wide, as deep and forded as any river that far
	 * from its spring. Only a pool on a table with no edge to go over is the
	 * river's end, a tarn.
	 *
	 * <p>A river that rises on the ground is carved with the surface, before
	 * anything is built: there it is the ground's own shape, and the passes
	 * after it build around it. One that falls from a table walks the ground
	 * after the floors are linked and the skyline raised, so it keeps to
	 * natural ground ({@link #riverable}) and is not stopped by water it
	 * laid itself; the shallows pass has run by then, so its brook is laid as
	 * shallows and its ponds with their fringe, as that pass would have left
	 * them.
	 */
	private static void runRiver(World w, int cols, int rows, int x, int y, int z, int[] toward, int[] lipDir) {
		int prevDx = 0, prevDy = 0, sinceFord = 0, steps = 0;
		boolean late = toward != null; // walked after the world was built around the ground's rivers
		// Every tile this river has laid. Arriving on water ends a river only
		// if the water was someone else's -- a lake, an earlier river. A two-wide
		// channel's next step east or south lands on a cell it carved itself
		// that same step, and the bare type test took that for a lake, so every
		// river ended at its first such step: about fifty tiles each, the rest
		// of the map dry.
		java.util.HashSet<Integer> own = new java.util.HashSet<Integer>();
		java.util.HashMap<Integer, Boolean> lakes = new java.util.HashMap<Integer, Boolean>(); // still water -> is it a lake
		if (toward != null) {
			// Across the table to its lip: a brook of shallows, rising at the spring
			// -- and from each table it falls onto, on down to the ground.
			java.util.Set<Integer> pool = new java.util.HashSet<Integer>(); // the pool it fell into on this table
			int i = y * cols + x;
			for (int guard = 0; guard < cols * rows; guard++) {
				boolean inPool = pool.contains(i);
				if (!inPool) {
					setBare(w, x, y, z, Tile.TileType.TYPE_SHALLOWS);
				}
				int marks = steps == 0 ? World.FLOW_SPRING : 0;
				steps++;
				// An edge within reach is gone over by the shortest way; else the
				// table's own way to its lip.
				int[] near = nearestLip(w, cols, x, y, z, pool);
				int next = near != null ? near[0] : toward[i];
				int d = near != null ? near[1] : lipDir[i];
				if (next < 0) {
					if (d < 0) {
						return; // a pool with no way off its table: a tarn
					}
					// The lip: over the edge, and down into the pool a storey below.
					w.setFlow(x, y, z, d, World.FLOW_RAPIDS, false, World.FLOW_FALL);
					int hx = x + World.FLOW_DX[d], hy = y + World.FLOW_DY[d];
					z--;
					layPlungePool(w, hx, hy, z, d);
					// The pool is the river's own water: arriving back on it is not
					// joining a lake. Only what the pool laid -- the ground round a
					// fall's foot can be the rock the table stands on, and a channel
					// laid there as its own would cut the table out from under it.
					pool = new java.util.HashSet<Integer>();
					for (int dy = -1; dy <= 1; dy++) {
						for (int dx = -1; dx <= 1; dx++) {
							if (World.flowPlunge(w.getFlow(hx + dx, hy + dy, z))) {
								pool.add((hy + dy) * cols + hx + dx);
							}
						}
					}
					if (z != SURFACE_Z) {
						// Onto a lower table: across it the same way, from the pool.
						int[][] course = tableCourse(w, cols, rows, z, pool, new double[cols * rows]);
						toward = course[0];
						lipDir = course[1];
						x = hx;
						y = hy;
						i = hy * cols + hx;
						continue;
					}
					own.addAll(pool);
					// Out of the pool's far side and away from the cliff.
					x = hx + World.FLOW_DX[d];
					y = hy + World.FLOW_DY[d];
					prevDx = World.FLOW_DX[d];
					prevDy = World.FLOW_DY[d];
					if (!World.flowPlunge(w.getFlow(x, y, z))) {
						return; // no ground past the pool to run on: the pool is the river's end
					}
					break;
				}
				int nx = next % cols, ny = next / cols;
				if (!inPool) {
					w.setFlow(x, y, z, World.flowDir(nx - x, ny - y), World.FLOW_STREAM, false, marks);
				}
				if (w.getFlow(nx, ny, z) != 0 && !pool.contains(next)) {
					return; // into an earlier spring's brook
				}
				i = next;
				x = nx;
				y = ny;
			}
			if (z != SURFACE_Z) {
				return;
			}
		}
		boolean steepBefore = false; // the step before this one already broke the surface
		int[] cell = new int[8]; // the channel cells this step laid, as x,y pairs
		for (int walked = 0; walked < cols + rows; walked++, steps++) {
			if (x < 3 || y < 3 || x >= cols - 3 || y >= rows - 3) {
				return; // reached the rim
			}
			Tile.TileType at = w.getTile(x, y, SURFACE_Z).getType();
			if (!own.contains(y * cols + x) && (steps > 4 && (at == Tile.TileType.TYPE_WATER
					|| late && at == Tile.TileType.TYPE_SHALLOWS) || stillWater(w, x, y))) {
				return; // joined a lake (or an earlier river)
			}
			// The channel: a brook near the spring, two tiles wide lower down.
			boolean ford = ++sinceFord >= 9;
			int width = steps < 12 ? 1 : 2;
			int laid = 0;
			for (int dx = 0; dx < width; dx++) {
				for (int dy = 0; dy < width; dy++) {
					int cx = x + dx, cy = y + dy;
					if (cx < 2 || cy < 2 || cx >= cols - 2 || cy >= rows - 2) {
						continue;
					}
					if (late && (own.contains(cy * cols + cx) ? World.flowPlunge(w.getFlow(cx, cy, SURFACE_Z))
							: !riverable(w, cx, cy, SURFACE_Z))) {
						continue; // built, or someone else's water, or its own plunge pool
					}
					w.setTile(cx, cy, SURFACE_Z, ford || late && width == 1
							? Tile.TileType.TYPE_SHALLOWS : Tile.TileType.TYPE_WATER);
					w.getTile(cx, cy, SURFACE_Z).setFertility(0);
					cell[laid++] = cx;
					cell[laid++] = cy;
					own.add(cy * cols + cx);
				}
			}
			if (ford) {
				sinceFord = 0;
			}
			// A lake within reach draws the river in, by the shortest way.
			int[] lake = lakeWithin(w, cols, rows, x, y, own, late, lakes);
			// Descend: the lowest of the four neighbours, with a whisper of
			// deterministic jitter so parallel rivers don't run identical rails,
			// and never straight back uphill the way we came.
			int bx = 0, by = 0;
			double bestE = Double.MAX_VALUE;
			for (int k = 0; k < 4 && lake == null; k++) {
				int dx = k == 0 ? 1 : k == 1 ? -1 : 0;
				int dy = k == 2 ? 1 : k == 3 ? -1 : 0;
				if (dx == -prevDx && dy == -prevDy && (dx != 0 || dy != 0)) {
					continue; // no immediate backtrack
				}
				if (late && !lateStep(w, x + dx, y + dy, own, cols)) {
					continue;
				}
				double e = relief(x + dx, y + dy)
						+ 0.06 * GroundTextures.hash01(x + dx, y + dy, 71)
						+ 0.5 * escarpment(x + dx, y + dy, cols, rows); // a step is a storey uphill
				if (e < bestE) {
					bestE = e;
					bx = dx;
					by = dy;
				}
			}
			if (lake != null) {
				bx = lake[0];
				by = lake[1];
			} else if (bestE == Double.MAX_VALUE) {
				return; // hemmed in by what was built: the water stands where it got to
			}
			double here = relief(x, y);
			if (lake == null && bestE >= here + 0.045) {
				// A true basin with no lake: the river ponds and ends here.
				for (int dx = -1; dx <= 1; dx++) {
					for (int dy = -1; dy <= 1; dy++) {
						int cx = x + dx, cy = y + dy;
						if (cx >= 2 && cy >= 2 && cx < cols - 2 && cy < rows - 2
								&& (!late || riverable(w, cx, cy, SURFACE_Z))) {
							// Laid late, the pond takes the fringe the shallows pass gave the others.
							w.setTile(cx, cy, SURFACE_Z, late && (dx != 0 || dy != 0)
									? Tile.TileType.TYPE_SHALLOWS : Tile.TileType.TYPE_WATER);
							w.getTile(cx, cy, SURFACE_Z).setFertility(0);
						}
					}
				}
				return;
			}
			// The water just laid moves the way the walk goes next, as fast as
			// the ground falls: the field's own drop, not the jittered and
			// cliff-weighted score the walk chose by.
			double drop = here - relief(x + bx, y + by);
			int speed = drop > RAPIDS_DROP ? World.FLOW_RAPIDS
					: steps < 12 ? World.FLOW_STREAM : World.FLOW_SLOW;
			int dir = World.flowDir(bx, by);
			// A cascade is one lip across the channel, where the bed first
			// breaks the surface: the field often stays steep for several
			// steps, and a step flag on every cell of every steep block drew a
			// staircase of lips a tile apart. Only the first steep step of a
			// run carries it, and only one row or column of the block. Blocks
			// overlap by half, the next one relaying the cells on this one's
			// downstream side, so the lip goes on the cells this block keeps:
			// its trailing edge, whose own downstream edge is where the bed
			// drops into the block below.
			boolean steep = drop > STEP_DROP;
			boolean lip = steep && !steepBefore;
			steepBefore = steep;
			for (int i = 0; i < laid; i += 2) {
				int cx = cell[i], cy = cell[i + 1];
				boolean kept = bx > 0 ? cx == x : bx < 0 ? cx == x + width - 1
						: by > 0 ? cy == y : cy == y + width - 1;
				w.setFlow(cx, cy, SURFACE_Z, dir, speed, lip && kept, steps == 0 ? World.FLOW_SPRING : 0);
			}
			prevDx = bx;
			prevDy = by;
			x += bx;
			y += by;
		}
	}

	/** How far a lake draws a river, in steps over open ground. */
	private static final int LAKE_REACH = 5;
	/** The least still water that is a lake rather than a puddle: a basin's pond. */
	private static final int LAKE_TILES = 9;

	/**
	 * The first step of the shortest way from a river's head at (x, y) to a lake
	 * within {@link #LAKE_REACH} steps, or null if none is that near: {dx, dy}.
	 * A river does not run past a lake a few tiles off and on to somewhere
	 * else; water finds the low ground the lake is lying in. The way goes over
	 * open ground or the river's own channel -- never through rock, a drop or
	 * another river -- and, laid late, only where the river may carve
	 * ({@link #lateStep}). Of the ways as short, the one whose first step is
	 * lowest.
	 */
	private static int[] lakeWithin(World w, int cols, int rows, int x, int y, java.util.Set<Integer> own,
			boolean late, java.util.Map<Integer, Boolean> lakes) {
		java.util.HashMap<Integer, Integer> first = new java.util.HashMap<Integer, Integer>();
		java.util.ArrayList<Integer> ring = new java.util.ArrayList<Integer>();
		int here = y * cols + x;
		first.put(here, -1);
		ring.add(here);
		for (int depth = 1; depth <= LAKE_REACH && !ring.isEmpty(); depth++) {
			int best = -1;
			double bestE = Double.MAX_VALUE;
			java.util.ArrayList<Integer> next = new java.util.ArrayList<Integer>();
			for (int c : ring) {
				int cx = c % cols, cy = c / cols;
				for (int u = 0; u < 4; u++) {
					int nx = cx + Tile.dirDx(u), ny = cy + Tile.dirDy(u), j = ny * cols + nx;
					if (nx < 3 || ny < 3 || nx >= cols - 3 || ny >= rows - 3 || first.containsKey(j)) {
						continue;
					}
					int step = c == here ? j : first.get(c);
					if (!own.contains(j) && stillWater(w, nx, ny) && isLake(w, cols, rows, j, lakes)) {
						double e = relief(step % cols, step / cols);
						if (e < bestE) {
							bestE = e;
							best = step;
						}
						continue;
					}
					// Across open ground, or across the river's own channel: a
					// two-wide river's far lane is no wall between it and a lake.
					Tile t = w.getTile(nx, ny, SURFACE_Z);
					boolean open = own.contains(j) ? !World.flowPlunge(w.getFlow(nx, ny, SURFACE_Z))
							: late ? riverable(w, nx, ny, SURFACE_Z)
							: t.getType() != Tile.TileType.TYPE_WALL && !t.isDrop() && !isWet(w, nx, ny, SURFACE_Z);
					if (open) {
						first.put(j, step);
						next.add(j);
					}
				}
			}
			if (best >= 0) {
				return new int[] { best % cols - x, best / cols - y };
			}
			ring = next;
		}
		return null;
	}

	/** Water that does not move: a lake, a pond, a river's stilled end. */
	private static boolean stillWater(World w, int x, int y) {
		return isWet(w, x, y, SURFACE_Z) && w.getFlow(x, y, SURFACE_Z) == 0;
	}

	/** Whether the still water at {@code i} is part of a lake ({@link #LAKE_TILES}
	 *  or more still tiles together), remembered for the walk. */
	private static boolean isLake(World w, int cols, int rows, int i, java.util.Map<Integer, Boolean> lakes) {
		Boolean known = lakes.get(i);
		if (known != null) {
			return known;
		}
		java.util.ArrayList<Integer> body = new java.util.ArrayList<Integer>();
		java.util.HashSet<Integer> seen = new java.util.HashSet<Integer>();
		body.add(i);
		seen.add(i);
		for (int k = 0; k < body.size() && body.size() < LAKE_TILES; k++) {
			int c = body.get(k), cx = c % cols, cy = c / cols;
			for (int u = 0; u < 4; u++) {
				int nx = cx + Tile.dirDx(u), ny = cy + Tile.dirDy(u), j = ny * cols + nx;
				if (nx >= 0 && ny >= 0 && nx < cols && ny < rows && stillWater(w, nx, ny) && seen.add(j)) {
					body.add(j);
				}
			}
		}
		boolean lake = body.size() >= LAKE_TILES;
		for (int c : body) {
			lakes.put(c, lake);
		}
		return lake;
	}

	/** Where a river walked late may step: natural open ground, or water --
	 *  someone else's, which it joins, or its own channel -- but never back
	 *  into its own plunge pool, and never over a drop. */
	private static boolean lateStep(World w, int x, int y, java.util.Set<Integer> own, int cols) {
		if (own.contains(y * cols + x)) {
			return !World.flowPlunge(w.getFlow(x, y, SURFACE_Z));
		}
		return riverable(w, x, y, SURFACE_Z) || isWet(w, x, y, SURFACE_Z)
				&& !World.flowPlunge(w.getFlow(x, y, SURFACE_Z));
	}

	/**
	 * Cellular-automata smoothing over the cave's rock/floor boundary
	 * (WORLDGEN-RESEARCH.md #3): a wall spur with almost no rock around it
	 * opens, a floor sliver walled nearly all round closes. Special ground
	 * (pools, fungus, crystals, vents, pits) is fixed truth — it neither
	 * flips nor counts as more than what it is (crystal counts as rock, all
	 * else as open), so the pass only rounds edges, never rewrites features.
	 */
	private static void smoothCave(World w, int cols, int rows) {
		smoothCave(w, cols, rows, CAVE_Z);
	}

	/** As above on any floor. A tile within two of anything built is left as
	 *  it is, so the polish never opens a cave into the plant's walls. */
	private static void smoothCave(World w, int cols, int rows, int z) {
		for (int round = 0; round < 2; round++) {
			Tile.TileType[][] snap = new Tile.TileType[cols][rows];
			for (int x = 0; x < cols; x++) {
				for (int y = 0; y < rows; y++) {
					snap[x][y] = w.getTile(x, y, z).getType();
				}
			}
			for (int x = 1; x < cols - 1; x++) {
				for (int y = 1; y < rows - 1; y++) {
					Tile.TileType t = snap[x][y];
					if (t != Tile.TileType.TYPE_WALL && t != Tile.TileType.TYPE_STONE) {
						continue;
					}
					if (z != CAVE_Z && builtNear(w, x, y, z, 2)) {
						continue;
					}
					int rock = 0;
					for (int dx = -1; dx <= 1; dx++) {
						for (int dy = -1; dy <= 1; dy++) {
							if (dx == 0 && dy == 0) {
								continue;
							}
							Tile.TileType nt = snap[x + dx][y + dy];
							if (nt == Tile.TileType.TYPE_WALL
									|| nt == Tile.TileType.TYPE_CRYSTAL) {
								rock++;
							}
						}
					}
					if (t == Tile.TileType.TYPE_WALL && rock <= 3) {
						w.setTile(x, y, z, Tile.TileType.TYPE_STONE);
						w.getTile(x, y, z).setFertility(0);
					} else if (t == Tile.TileType.TYPE_STONE && rock >= 6) {
						w.setTile(x, y, z, Tile.TileType.TYPE_WALL);
						w.getTile(x, y, z).setFertility(0);
					}
				}
			}
		}
	}

	/**
	 * Carve a wandering 2-wide tunnel between two station landings: a directed
	 * random walker with heading persistence, so the backbone meanders like a
	 * worm-bore instead of an L of hallways (WORLDGEN-RESEARCH.md #4). The odd
	 * bulge opens a small chamber. The walk is biased toward the target and
	 * hard-capped; whatever distance remains when the cap hits is closed with
	 * the old straight carve, so the corridor contract — the two landings end
	 * up connected — is unconditional.
	 */
	private static void carveCaveCorridor(World w, int[] a, int[] b, int cols, int rows) {
		int x = a[0], y = a[1];
		int dx = Integer.signum(b[0] - a[0]), dy = 0;
		if (dx == 0) {
			dy = Integer.signum(b[1] - a[1]) == 0 ? 1 : Integer.signum(b[1] - a[1]);
		}
		int cap = 3 * (Math.abs(b[0] - a[0]) + Math.abs(b[1] - a[1])) + 40;
		for (int s = 0; s < cap && (x != b[0] || y != b[1]); s++) {
			carveCaveTile(w, x, y, cols, rows);
			if (Utils.random() < 0.05) {
				// A bulge: the tunnel balloons into a small chamber.
				carveCaveTile(w, x - 1, y - 1, cols, rows);
				carveCaveTile(w, x + 1, y + 1, cols, rows);
			}
			int tx = Integer.signum(b[0] - x), ty = Integer.signum(b[1] - y);
			boolean wayward = (dx != 0 && tx != 0 && dx != tx) || (dy != 0 && ty != 0 && dy != ty);
			if (wayward || Utils.random() < 0.35) {
				// Re-aim at the target: pick the axis weighted by remaining
				// distance, so long legs still meander but converge.
				int rx = Math.abs(b[0] - x), ry = Math.abs(b[1] - y);
				if (rx + ry > 0 && Utils.random(rx + ry) < rx) {
					dx = tx;
					dy = 0;
				} else {
					dx = 0;
					dy = ty;
				}
				if (dx == 0 && dy == 0) {
					dx = tx != 0 ? tx : 1; // degenerate: already on the target axis
				}
			}
			x = Math.max(1, Math.min(cols - 2, x + dx));
			y = Math.max(1, Math.min(rows - 2, y + dy));
		}
		// Close any remainder (the cap hit): the old deterministic straight carve.
		while (x != b[0]) {
			carveCaveTile(w, x, y, cols, rows);
			x += Integer.signum(b[0] - x);
		}
		while (y != b[1]) {
			carveCaveTile(w, x, y, cols, rows);
			y += Integer.signum(b[1] - y);
		}
		carveCaveTile(w, b[0], b[1], cols, rows);
	}

	/** A 2x2 brush of cave floor (clamped inside the sealed rim), so corridors are
	 *  wide enough for a body to pass. */
	private static void carveCaveTile(World w, int x, int y, int cols, int rows) {
		for (int dx = 0; dx <= 1; dx++) {
			for (int dy = 0; dy <= 1; dy++) {
				int cx = x + dx, cy = y + dy;
				if (cx < 1 || cy < 1 || cx >= cols - 1 || cy >= rows - 1) {
					continue;
				}
				Tile.TileType at = w.getTile(cx, cy, CAVE_Z).getType();
				if (at == Tile.TileType.TYPE_RAMPUP || at == Tile.TileType.TYPE_RAMPDOWN) {
					// A corridor that meets a ramp JOINS it — a ramp is walkable
					// floor already. Paving over it would leave the station's two
					// levels tied together by nothing but the pit beside it, and
					// silently: the corridor is stone either way, so the map looks
					// right and only the route up is gone. That stayed hidden
					// while every ramp pointed east and the corridors mostly ran
					// the other way; now that a station faces the next station,
					// the tunnel arrives along the slope every time.
					continue;
				}
				if (rampLanding(w, cx, cy)) {
					// Nor the rock at the head of the cut. An up ramp that runs
					// out into open floor climbs to nothing: the slope is a
					// staircase into a ceiling, and the surface tile it should
					// have arrived at is left resting on air. Measured before
					// this guard: three of eight stations had lost their landing
					// rock to a passing corridor.
					continue;
				}
				w.setTile(cx, cy, CAVE_Z, Tile.TileType.TYPE_STONE);
				w.getTile(cx, cy, CAVE_Z).setFertility(0);
			}
		}
	}

	/** Flood the whole walkable space from a surface seed, crossing levels the way
	 *  a land body does (walk onto a HOLE to fall; walk off a ramp's far edge to
	 *  change level), then seal every walkable tile the flood never reaches — on
	 *  either level. What remains is a single connected region. Mirrors
	 *  {@link WorldAudit#connectivity}'s traversal, so the audit agrees by
	 *  construction. */
	private static void sealUnreachable(World w, int cols, int rows, int[] surfaceSeed) {
		boolean[][][] seen = reachableFrom(w, cols, rows, surfaceSeed);
		for (int z = 0; z < w.getLevels(); z++) {
			for (int x = 0; x < cols; x++) {
				for (int y = 0; y < rows; y++) {
					if (w.getTile(x, y, z).isWalkable() && !seen[z][x][y]) {
						w.setTile(x, y, z, Tile.TileType.TYPE_WALL);
						w.getTile(x, y, z).setFertility(0);
					}
				}
			}
		}
	}

	/**
	 * The last of the ground's cleanup: a walkable tile on the surface that
	 * nothing can reach becomes still water.
	 *
	 * <p>The passes after the reseal -- the springs' rivers walking down off
	 * the tables, the fords -- can cut a tile or two off the mainland: on
	 * seed 36 at 144x88, once a rain shadow moved the water, one tile of sand
	 * between a river and two cacti. Sealing it as rock, as the reseals do,
	 * put rock under open air where no storey stands on it, which a mesa's
	 * rule forbids; a drowned tile is only more of the river it stands in.
	 * Seeded from the largest walkable stretch of the surface, the mainland.
	 */
	private static void drownSurfacePockets(World w, int cols, int rows) {
		boolean[] mark = new boolean[cols * rows];
		int[] best = null;
		int bestSize = 0;
		for (int x = 2; x < cols - 2; x++) {
			for (int y = 2; y < rows - 2; y++) {
				if (mark[y * cols + x] || !w.getTile(x, y, SURFACE_Z).isWalkable()) {
					continue;
				}
				int size = 0;
				java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
				q.add(y * cols + x);
				mark[y * cols + x] = true;
				while (!q.isEmpty()) {
					int c = q.poll();
					size++;
					for (int k = 0; k < 4; k++) {
						int nx = c % cols + Tile.dirDx(k), ny = c / cols + Tile.dirDy(k), j = ny * cols + nx;
						if (nx >= 0 && ny >= 0 && nx < cols && ny < rows && !mark[j]
								&& w.getTile(nx, ny, SURFACE_Z).isWalkable()) {
							mark[j] = true;
							q.add(j);
						}
					}
				}
				if (size > bestSize) {
					bestSize = size;
					best = new int[] { x, y };
				}
			}
		}
		if (best == null) {
			return;
		}
		boolean[][][] seen = reachableFrom(w, cols, rows, best);
		for (int x = 0; x < cols; x++) {
			for (int y = 0; y < rows; y++) {
				if (w.getTile(x, y, SURFACE_Z).isWalkable() && !seen[SURFACE_Z][x][y]) {
					setBare(w, x, y, SURFACE_Z, Tile.TileType.TYPE_WATER);
				}
			}
		}
	}

	/**
	 * The tables wear the biome their rain makes of high ground.
	 *
	 * <p>Every table top was the same rocky ground with thin grass, whatever
	 * lay round it: the biome map was read on the ground and the skyline built
	 * its tables after, out of rock alone. Now a table's ground is read off its
	 * rain as the ground's is ({@link BiomeMap#highAt}), thinned with height:
	 * a wet plateau is moor -- moss, cotton grass, peat and a few tarns to
	 * wade -- a damp one wooded heath, a mild one upland pasture, a dry one
	 * grass and scrub, a badland one bare rock and sand; the upland's stays
	 * rock. Each storey up is barer than the one below ({@link
	 * #TABLE_THINNING}), and the third is mostly rock whatever its rain.
	 *
	 * <p>The last pass but the flora, so every pass that reads a table top
	 * as rock -- the climbs, the springs' courses to the lip, the joins
	 * between tables -- has run on the ground it was written for. Only table
	 * rock is re-dressed, and only into ground a body can walk.
	 */
	private static void dressTheTables(World w, int cols, int rows) {
		BiomeMap map = BiomeMap.of(cols, rows);
		for (int z = SKY_Z; z < w.getLevels(); z++) {
			int storey = z - SKY_Z + 1;
			double keep = 1 - TABLE_THINNING * (storey - 1);
			for (int x = 2; x < cols - 2; x++) {
				for (int y = 2; y < rows - 2; y++) {
					if (w.getTile(x, y, z).getType() != Tile.TileType.TYPE_ROCKY) {
						continue;
					}
					double detail = Utils.noise2(x + 950 + z * 70, y + 640, 0.16);
					double bare = Utils.noise2(x + 4100 + z * 90, y + 7300, 0.09);
					if (bare > 0.35 + 0.45 * keep) {
						continue; // a scoured patch: the rock the table is
					}
					Biome b = map.highAt(x, y);
					Tile.TileType t;
					double fert;
					if (b == WETLAND) {
						double hollow = Utils.noise2(x + 2600, y + 1500 + z * 40, 0.13);
						t = hollow < 0.28 ? Tile.TileType.TYPE_SHALLOWS
								: hollow > 0.6 ? Tile.TileType.TYPE_SPHAGNUM
								: detail > 0.55 ? Tile.TileType.TYPE_SEDGE : Tile.TileType.TYPE_PEAT;
						fert = t == Tile.TileType.TYPE_SPHAGNUM ? 0.35 : t == Tile.TileType.TYPE_SEDGE ? 0.30 : 0;
					} else if (b == WOODLAND) {
						t = detail > 0.6 ? Tile.TileType.TYPE_COVER
								: detail > 0.45 ? Tile.TileType.TYPE_TALLGRASS : Tile.TileType.TYPE_FLOOR;
						fert = t == Tile.TileType.TYPE_COVER ? 0.6 : 0.4;
					} else if (b == MEADOW) {
						t = detail > 0.58 ? Tile.TileType.TYPE_TALLGRASS : Tile.TileType.TYPE_FLOOR;
						fert = 0.4;
					} else if (b == STEPPE) {
						t = detail > 0.6 ? Tile.TileType.TYPE_SCRUB : Tile.TileType.TYPE_FLOOR;
						fert = 0.2;
					} else if (b == BADLANDS) {
						t = detail > 0.6 ? Tile.TileType.TYPE_SAND
								: detail < 0.4 ? Tile.TileType.TYPE_SCRUB : Tile.TileType.TYPE_ROCKY;
						fert = 0;
					} else {
						continue; // the upland: rock, as it was
					}
					setBare(w, x, y, z, t);
					w.getTile(x, y, z).setFertility(fert * keep);
				}
			}
		}
	}

	/** How much barer each storey of table is than the one below it. */
	static final double TABLE_THINNING = 0.3;

	/**
	 * The ways down the rock makes for itself: sinkholes from the surface into
	 * the caves, and chasms from the caves into the underdark.
	 *
	 * <p>The caves had pits by chance -- the odd floor tile where a noise
	 * field ran low, three in a hundred -- and a pit is a way in that is not a
	 * way back. Now a way down is a formation with a reason. A sinkhole opens
	 * where soft rock (under a meadow or a wetland) lies over a cave chamber:
	 * the ground falls in over it, and under a wetland the water follows and
	 * the cave floor beneath is a pool to wade (a cenote). A chasm opens where
	 * the caves are cut deepest -- crystal fissures under high ground, and the
	 * floors of the flooded grottoes -- over a cavern of the underdark.
	 *
	 * <p>A drop is cut only over floor a body can land on that is already tied
	 * into the world, so whatever falls can climb back out by the stairs that
	 * reached it. They are few ({@link #SINKHOLES}, {@link #CHASMS} per
	 * 50,000 tiles of map) and far apart ({@link #FORMATION_SPACING}), sited
	 * where a slow field peaks, so the layout of each level stays readable.
	 */
	private static void cutVerticalFormations(World w, int cols, int rows, BiomeMap biomes) {
		int[] seed = mainlandSeed(w, cols, rows);
		if (seed == null) {
			return;
		}
		boolean[][][] reach = reachableFrom(w, cols, rows, seed);
		double scale = cols * rows / 50000.0;
		// Sinkholes: surface over a reachable cave chamber, in soft rock.
		java.util.List<int[]> sinks = sites(cols, rows, (int) Math.max(1, Math.round(SINKHOLES * scale)), 15000,
				(x, y) -> {
					Biome b = biomes.at(x, y);
					Tile up = w.getTile(x, y, SURFACE_Z);
					return (b == MEADOW || b == WETLAND) && up.isWalkable() && naturalGround(up.getType())
							&& chamber(w, reach, x, y, CAVE_Z, 2) >= 12;
				});
		for (int[] c : sinks) {
			boolean wet = biomes.at(c[0], c[1]) == WETLAND;
			for (int dy = -2; dy <= 2; dy++) {
				for (int dx = -2; dx <= 2; dx++) {
					int x = c[0] + dx, y = c[1] + dy;
					if (dx * dx + dy * dy > 5 || !reach[CAVE_Z][x][y]
							|| !naturalGround(w.getTile(x, y, SURFACE_Z).getType())
							|| !caveFloor(w.getTile(x, y, CAVE_Z).getType())) {
						continue; // over natural cave floor only: never into what was built
					}
					setBare(w, x, y, SURFACE_Z, Tile.TileType.TYPE_HOLE);
					if (wet) {
						setBare(w, x, y, CAVE_Z, Tile.TileType.TYPE_SHALLOWS);
					}
				}
			}
		}
		// Chasms: the caves' deepest floors over a reachable cavern below.
		// One set per cave floor, each over the floor under it.
		for (int up : CAVE_FLOORS) {
			int down = up - 1;
			java.util.List<int[]> chasms = sites(cols, rows, (int) Math.max(1, Math.round(CHASMS * scale)),
					23000 + 1000 * (CAVE_Z - up),
					(x, y) -> {
						Biome b = biomes.at(x, y);
						return (b == UPLAND || b == WETLAND) && reach[up][x][y]
								&& w.getTile(x, y, up).isWalkable()
								&& chamber(w, reach, x, y, down, 1) >= 6;
					});
			for (int[] c : chasms) {
				for (int dy = -1; dy <= 1; dy++) {
					for (int dx = -1; dx <= 1; dx++) {
						int x = c[0] + dx, y = c[1] + dy;
						Tile.TileType t = w.getTile(x, y, up).getType();
						if (reach[up][x][y] && reach[down][x][y] && w.getTile(x, y, down).isWalkable()
								&& caveFloor(t) && caveFloor(w.getTile(x, y, down).getType())) {
							setBare(w, x, y, up, Tile.TileType.TYPE_HOLE);
						}
					}
				}
			}
		}
	}

	/** Natural cave floor a formation may open through: never a built floor. */
	private static boolean caveFloor(Tile.TileType t) {
		switch (t) {
		case TYPE_STONE, TYPE_FUNGUS, TYPE_CRYSTAL_SPARSE, TYPE_SAND, TYPE_SHALLOWS, TYPE_LICHEN, TYPE_SALT,
				TYPE_BASALT:
			return true;
		default:
			return false;
		}
	}

	/** Sinkholes per 50,000 tiles of map. */
	static final int SINKHOLES = 3;
	/** Chasms per 50,000 tiles of map. */
	static final int CHASMS = 4;
	/** The least distance, in tiles, between two formations of a kind. */
	static final int FORMATION_SPACING = 36;

	/** How many reachable, walkable tiles of level {@code z} lie within
	 *  {@code r} of (x, y): the floor a drop there lands on. */
	private static int chamber(World w, boolean[][][] reach, int x, int y, int z, int r) {
		int n = 0;
		for (int dy = -r; dy <= r; dy++) {
			for (int dx = -r; dx <= r; dx++) {
				int nx = x + dx, ny = y + dy;
				if (nx >= 0 && ny >= 0 && nx < w.getColums() && ny < w.getRows() && reach[z][nx][ny]
						&& w.getTile(nx, ny, z).isWalkable()) {
					n++;
				}
			}
		}
		return n;
	}

	/** Up to {@code want} sites that pass {@code fits}, best first by a slow
	 *  field (offset by {@code salt}), each {@link #FORMATION_SPACING} from
	 *  the others. Coordinate noise only: no RNG. */
	private static java.util.List<int[]> sites(int cols, int rows, int want, int salt,
			java.util.function.BiPredicate<Integer, Integer> fits) {
		java.util.List<double[]> cand = new java.util.ArrayList<>();
		for (int x = 6; x < cols - 6; x++) {
			for (int y = 6; y < rows - 6; y++) {
				// Two fields of unrelated scales: value noise alone peaks on its
				// lattice, and every site fell on a twelve-and-a-half-tile grid.
				double score = (Utils.noise2(x + salt, y + salt, 0.071)
						+ 0.6 * Utils.noise2(x + salt * 2, y + 977, 0.193)) / 1.6;
				if (score > 0.55 && fits.test(x, y)) {
					cand.add(new double[] { score, x, y });
				}
			}
		}
		cand.sort((a, b) -> Double.compare(b[0], a[0]));
		java.util.List<int[]> out = new java.util.ArrayList<>();
		for (double[] c : cand) {
			if (out.size() >= want) {
				break;
			}
			boolean clear = true;
			for (int[] o : out) {
				clear &= Math.hypot(o[0] - c[1], o[1] - c[2]) >= FORMATION_SPACING;
			}
			if (clear) {
				out.add(new int[] { (int) c[1], (int) c[2] });
			}
		}
		return out;
	}

	/** A tile of the largest walkable stretch of the surface: the mainland. */
	private static int[] mainlandSeed(World w, int cols, int rows) {
		boolean[] mark = new boolean[cols * rows];
		int[] best = null;
		int bestSize = 0;
		for (int x = 2; x < cols - 2; x++) {
			for (int y = 2; y < rows - 2; y++) {
				if (mark[y * cols + x] || !w.getTile(x, y, SURFACE_Z).isWalkable()) {
					continue;
				}
				int size = 0;
				java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
				q.add(y * cols + x);
				mark[y * cols + x] = true;
				while (!q.isEmpty()) {
					int c = q.poll();
					size++;
					for (int k = 0; k < 4; k++) {
						int nx = c % cols + Tile.dirDx(k), ny = c / cols + Tile.dirDy(k), j = ny * cols + nx;
						if (nx >= 0 && ny >= 0 && nx < cols && ny < rows && !mark[j]
								&& w.getTile(nx, ny, SURFACE_Z).isWalkable()) {
							mark[j] = true;
							q.add(j);
						}
					}
				}
				if (size > bestSize) {
					bestSize = size;
					best = new int[] { x, y };
				}
			}
		}
		return best;
	}

	/**
	 * A table top nothing can reach is rock, and so is everything over it.
	 *
	 * <p>The skyline demolishes a table it cut no climb onto, but a climb
	 * can land on a ledge that is itself cut off -- on seed 1 at 144x88, once
	 * the high country left the map's edge, a three-storey summit's one climb
	 * came down onto seven tiles of the storey below, which led nowhere: 314
	 * tiles of table no body could reach. Left as rock to the top, as the
	 * skyline leaves the tables it gives up on: rock over rock, never a hole
	 * over rock.
	 */
	private static void sealSkyPockets(World w, int cols, int rows) {
		int[] seed = null;
		for (int x = 2; x < cols - 2 && seed == null; x++) {
			for (int y = 2; y < rows - 2; y++) {
				if (w.getTile(x, y, SURFACE_Z).isWalkable()) {
					seed = new int[] { x, y };
					break;
				}
			}
		}
		if (seed == null) {
			return;
		}
		boolean[][][] seen = reachableFrom(w, cols, rows, seed);
		for (int z = SURFACE_Z + 1; z < w.getLevels(); z++) {
			for (int x = 0; x < cols; x++) {
				for (int y = 0; y < rows; y++) {
					if (w.getTile(x, y, z).isWalkable() && !seen[z][x][y]) {
						for (int up = z; up < w.getLevels(); up++) {
							setBare(w, x, y, up, Tile.TileType.TYPE_WALL);
						}
					}
				}
			}
		}
	}

	/** Every tile a body can reach from {@code surfaceSeed}, crossing levels
	 *  as it does: by land, down a drop, and up or down a ramp's own side. */
	private static boolean[][][] reachableFrom(World w, int cols, int rows, int[] surfaceSeed) {
		boolean[][][] seen = new boolean[w.getLevels()][cols][rows];
		java.util.Deque<int[]> q = new java.util.ArrayDeque<int[]>();
		if (w.getTile(surfaceSeed[0], surfaceSeed[1], SURFACE_Z).isWalkable()) {
			seen[SURFACE_Z][surfaceSeed[0]][surfaceSeed[1]] = true;
			q.add(new int[] { surfaceSeed[0], surfaceSeed[1], SURFACE_Z });
		}
		while (!q.isEmpty()) {
			int[] p = q.poll();
			int x = p[0], y = p[1], z = p[2];
			int[][] card = { { x + 1, y }, { x - 1, y }, { x, y + 1 }, { x, y - 1 } };
			for (int[] n : card) {
				floodVisit(w, seen, q, n[0], n[1], z, cols, rows); // land
				// Descend: a cardinal HOLE drops to the tile directly below it.
				if (n[0] >= 0 && n[1] >= 0 && n[0] < cols && n[1] < rows && z - 1 >= 0
						&& w.getTile(n[0], n[1], z).isDrop()) {
					floodVisit(w, seen, q, n[0], n[1], z - 1, cols, rows);
				}
			}
			// Ramps: stepping off the slope's own side lands a level up (RAMPUP)
			// or down (RAMPDOWN). Which side that is comes from the tile, so
			// this follows a ramp facing any cardinal — the same rule
			// Tile.isConnected enforces for a body actually walking it.
			Tile.TileType rt = w.getTile(x, y, z).getType();
			if (rt == Tile.TileType.TYPE_RAMPUP || rt == Tile.TileType.TYPE_RAMPDOWN) {
				int exit = w.getTile(x, y, z).rampExit();
				int nx = x + Tile.dirDx(exit), ny = y + Tile.dirDy(exit);
				int nz = rt == Tile.TileType.TYPE_RAMPUP ? z + 1 : z - 1;
				if (nz >= 0 && nz < w.getLevels() && nx >= 0 && ny >= 0 && nx < cols && ny < rows) {
					floodVisit(w, seen, q, nx, ny, nz, cols, rows);
				}
			}
		}
		return seen;
	}

	private static void floodVisit(World w, boolean[][][] seen, java.util.Deque<int[]> q,
			int x, int y, int z, int cols, int rows) {
		if (x >= 0 && y >= 0 && x < cols && y < rows && !seen[z][x][y]
				&& w.getTile(x, y, z).isWalkable()) {
			seen[z][x][y] = true;
			q.add(new int[] { x, y, z });
		}
	}

	/**
	 * Whether a station fits inside the map at {@code (sx, sy)}. Its apron
	 * reaches two tiles every way, whichever way it is turned, and must stay
	 * off the world's two-tile border: paved, the border under the sky was
	 * stone with the sky's rock standing over it, and a fall from a table
	 * could land there. Once stations went where the grid put them this was
	 * three tiles in, and none came near enough the edge to show it; following
	 * the rock, they go to the escarpment, which runs along the edge.
	 */
	private static boolean stationFits(int sx, int sy, int cols, int rows) {
		return sx >= 4 && sy >= 4 && sx < cols - 4 && sy < rows - 4;
	}

	/**
	 * A working two-way link between the surface and the cave, built to match the
	 * engine's movement rules: a ramp is floor spanning two levels, so stepping
	 * off a RAMPUP's high side lands a level up and off a RAMPDOWN's foot a level
	 * down. A HOLE is not a route at all, just a pit that drops whatever stands on
	 * it — kept here because a second way down costs nothing.
	 *
	 * <p>The whole station is laid out in the RAMP'S OWN FRAME: {@code t} runs
	 * up the slope and {@code r} across it, and both are mapped to the map's
	 * axes through the direction this site faces. So the same station is built
	 * whichever way it points, and there is one description of it rather than
	 * four. The run is two tiles wide ({@code r} of 0 and 1) so bodies pass each
	 * other on it instead of queueing on a one-tile thread. Per row, three
	 * tiles up the slope:
	 * <ul>
	 *   <li><b>The foot</b>, {@code t=0}: the cave landing, with a HOLE in the
	 *       surface over it that falls onto the same tile.</li>
	 *   <li><b>The slope</b>, {@code t=1}: a RAMPUP in the cave and a RAMPDOWN
	 *       on the surface, on the SAME tile. A slope is one piece of ground
	 *       seen from two floors — its foot on the lower one, its top on the
	 *       upper — so the two ramps stand over each other; the earlier layout
	 *       put them a tile apart, which was two slopes, and which way the
	 *       pair leaned depended on the station's facing.</li>
	 *   <li><b>The head</b>, {@code t=2}: the surface landing the climb steps
	 *       out onto, on the WALL that is the rock the climb rises into.</li>
	 * </ul>
	 */
	private static void linkStation(World w, int sx, int sy, int u) {
		int ax = Tile.dirDx(u), ay = Tile.dirDy(u);          // up the slope
		int cx = Tile.dirDx((u + 1) & 3), cy = Tile.dirDy((u + 1) & 3); // across it

		// A small open patch on both levels so creatures can reach the link,
		// carved in the station's frame so it covers the run whichever way the
		// slope points.
		for (int t = -2; t <= 2; t++) {
			for (int r = -1; r <= 2; r++) {
				carveTile(w, sx + t * ax + r * cx, sy + t * ay + r * cy, CAVE_Z);
			}
		}
		// On the ground, one of a handful of drawn layouts, picked and mirrored by
		// the site: stone round the opening ragged with scree, and pits where the
		// ground has given way round the ramp's foot, each over the cave floor
		// just opened. Never on the way in -- every pit is at or behind the foot
		// -- and never on rock or water: the cliff a ramp leads under stays a
		// cliff. A paved box with two pits in it was a hatch, not a place where
		// the bedrock opens.
		String[] layout = STATION_LAYOUTS[(int) (net.hedinger.prototype.engine.GroundTextures.hash01(sx, sy, 73)
				* STATION_LAYOUTS.length) % STATION_LAYOUTS.length];
		boolean flip = net.hedinger.prototype.engine.GroundTextures.hash01(sx, sy, 79) < 0.5;
		java.util.List<int[]> pits = new java.util.ArrayList<int[]>();
		int ft = 0, fr = 0; // where the foot is drawn: the first F
		while (layout[ft].indexOf('F') < 0) {
			ft++;
		}
		fr = layout[ft].indexOf('F');
		for (int row = 0; row < layout.length; row++) {
			for (int col = 0; col < layout[row].length(); col++) {
				int t = row - ft, r = flip ? fr + 1 - col : col - fr;
				char ch = layout[row].charAt(col);
				int x = sx + t * ax + r * cx, y = sy + t * ay + r * cy;
				if (ch == '.' || x < 2 || y < 2 || x >= w.getColums() - 2 || y >= w.getRows() - 2
						|| !openDry(w.getTile(x, y, SURFACE_Z).getType())) {
					continue;
				}
				if (ch == 'O' && besideWater(w, x, y)) {
					ch = 's'; // a pit's lip is dry ground: water does not spill into the cave
				}
				carveTile(w, x, y, SURFACE_Z); // stone, until a pit opens here
				if (ch == 'O') {
					pits.add(new int[] { x, y });
				} else {
					if (ch == 'b') {
						w.setTile(x, y, SURFACE_Z, Tile.TileType.TYPE_RUBBLE);
						w.getTile(x, y, SURFACE_Z).setFertility(0);
					}
				}
			}
		}

		for (int r = 0; r <= 1; r++) {
			int bx = sx + r * cx, by = sy + r * cy;
			int x0 = bx, y0 = by;                       // t = 0: the foot
			int x1 = bx + ax, y1 = by + ay;             // t = 1: the slope
			int x2 = bx + 2 * ax, y2 = by + 2 * ay;     // t = 2: the head

			// The foot: the cave landing, and over it the pit that drops onto it.
			w.setTile(x0, y0, SURFACE_Z, Tile.TileType.TYPE_HOLE);
			w.setTile(x0, y0, CAVE_Z, Tile.TileType.TYPE_STONE);
			w.getTile(x0, y0, CAVE_Z).setFertility(0);

			// The slope: the climb from the cave and the descent from the
			// surface are the one tile.
			w.setTile(x1, y1, CAVE_Z, Tile.TileType.TYPE_RAMPUP);
			w.getTile(x1, y1, CAVE_Z).setRampUphill(u);
			w.setTile(x1, y1, SURFACE_Z, Tile.TileType.TYPE_RAMPDOWN);
			w.getTile(x1, y1, SURFACE_Z).setRampUphill(u);

			// The head: the surface landing on the rock the climb rises into.
			w.setTile(x2, y2, CAVE_Z, Tile.TileType.TYPE_WALL);
			w.setTile(x2, y2, SURFACE_Z, Tile.TileType.TYPE_STONE);
			w.getTile(x2, y2, SURFACE_Z).setFertility(0);
		}

		// The ground gives way outward from the foot, a pit at a time, each one
		// beside a pit already open, so the opening is one hole; where rock or
		// water kept a pit from being laid (at a cliff's foot the rock behind is
		// never broken) whatever the layout drew beyond it stays stone. And no
		// pit cuts the ground it stands in two: a strip of stone between a pit
		// and the cliff, walled off by the pits round it, would be a ledge no
		// creature could ever walk onto again.
		java.util.Set<Long> drawn = new java.util.HashSet<Long>();
		for (int[] p : pits) {
			drawn.add(((long) p[0] << 32) | p[1]);
		}
		java.util.ArrayDeque<int[]> reach = new java.util.ArrayDeque<int[]>();
		for (int r = 0; r <= 1; r++) {
			reach.add(new int[] { sx + r * cx, sy + r * cy });
		}
		while (!reach.isEmpty()) {
			int[] p = reach.poll();
			for (int d = 0; d < 4; d++) {
				int x = p[0] + Tile.dirDx(d), y = p[1] + Tile.dirDy(d);
				if (drawn.remove(((long) x << 32) | y) && !splitsGround(w, x, y)) {
					w.setTile(x, y, SURFACE_Z, Tile.TileType.TYPE_HOLE);
					carveTile(w, x, y, CAVE_Z); // the floor it opens onto
					reach.add(new int[] { x, y });
				}
			}
		}
	}

	/**
	 * How a station's ground lies round its opening, drawn in the station's
	 * frame: a row for each step {@code t} up the slope, from behind the foot
	 * (toward the rock) to out past the head, and a column for each step
	 * {@code r} across it; the two {@code F}s are the foot's pits, so they fix
	 * where the ramp's two lanes are, and the rest is read off them.
	 * {@code s} stone, {@code b} scree, {@code O} a pit onto the cave floor,
	 * {@code .} the ground as it was. The foot's two pits, the ramp and its
	 * head are laid over this by {@link #linkStation} whatever it says. Pits
	 * only at or behind the foot, never on the head's row or past it, so the
	 * way in from the open ground is always clear; every pit touches the
	 * foot's or another that does, so the opening is one hole; and each
	 * layout opens to both sides of the ramp alike, reaching up to three or four
	 * tiles out rather than a single ring round the foot. A pit beside water
	 * stays stone, so no lake or river runs over the lip.
	 * <p>
	 * And the hole is a blob, not a drawing: no more than four pits in a line
	 * either way, no ground left standing inside it, no gap wider than four in
	 * any row, and the stone round it hugs its edge rather than the frame's.
	 * A layout of arms reaching back from an eight-pit row read on the live
	 * world as a trench round a moat, and one wide bowl as a paved slab; the
	 * scenario StationOpeningsAreRaggedBlobs holds the layouts to these rules.
	 */
	private static final String[][] STATION_LAYOUTS = {
		{ // a lopsided bowl, deepest on one side, reaching back over the other
			"..bssb....",
			".bsOOsbsb.",
			".sOOOOsOs.",
			".bsbOOOOb.",
			"..sOFFOsb.",
			"..bsRRsb..",
			"...shhb...",
			"...bssb...",
		},
		{ // ground fallen in to both sides, a lobe off each
			"..........",
			"bbsb..bsb.",
			"sOOsbssOsb",
			"sOOOsOOOOs",
			"bssOFFOsOb",
			"..bsRRsbsb",
			"...shhb...",
			"...bssb...",
		},
		{ // a throat winding back into the rock
			"..sOObbsb.",
			"..sOOObOs.",
			".bbssOOOs.",
			".sOOOOsOb.",
			".bsOFFsOs.",
			"..bsRRssb.",
			"...shhb...",
			"...bssb...",
		},
		{ // two lobes, back on one side and out on the other
			"bssb......",
			"sOOsb.bssb",
			"sOOOsbsOOs",
			"bsOOOsOOOs",
			".bsOFFOssb",
			"..bsRRsb..",
			"...shhb...",
			"...bssb...",
		},
	};

	/** The drawn station layouts, for the scenarios that hold them to their rules. */
	public static String[][] stationLayouts() {
		String[][] out = new String[STATION_LAYOUTS.length][];
		for (int i = 0; i < out.length; i++) {
			out[i] = STATION_LAYOUTS[i].clone();
		}
		return out;
	}

	/** Whether the cave tile at {@code (x, y)} is the rock an up ramp climbs
	 *  into — the head of the cut, which holds up the surface tile the climb
	 *  arrives at and which the wall art merges the ramp's top into. */
	private static boolean rampLanding(World w, int x, int y) {
		for (int d = 0; d < 4; d++) {
			int rx = x - Tile.dirDx(d), ry = y - Tile.dirDy(d);
			if (rx < 0 || ry < 0 || rx >= w.getColums() || ry >= w.getRows()) {
				continue;
			}
			Tile n = w.getTile(rx, ry, CAVE_Z);
			if (n.getType() == Tile.TileType.TYPE_RAMPUP && n.getRampUphill() == d) {
				return true;
			}
		}
		return false;
	}

	/** One tile of station apron — bare stone, on both levels.
	 *
	 *  <p>The surface apron used to be meadow, which put grass growing to the
	 *  very lip of a pit and up to the edge of a cut stone ramp. A station is
	 *  where the bedrock opens: the rock the ramp is cut into should reach the
	 *  surface around it, and the meadow should stop where the rock starts.
	 *  Stone outranks earth in the autotiling, so the apron laps out into the
	 *  grass with the same scalloped edge every other terrain boundary gets. */
	private static void carveTile(World w, int x, int y, int z) {
		if (x < 1 || y < 1 || x >= w.getColums() - 1 || y >= w.getRows() - 1) {
			return;
		}
		w.setTile(x, y, z, Tile.TileType.TYPE_STONE);
		w.getTile(x, y, z).setFertility(0);
	}

	/** A random open cave tile, for seeding the underground cohort onto stone or
	 *  fungus — never into rock, and never onto a pit or shaft (a drop on the
	 *  lowest level is bottomless, and a founder should not spawn into the void). */
	/**
	 * Grazing worth arriving on: the richest of a scatter of probes across the
	 * surface, so a herd's anchor is the best pasture of a handful and not
	 * merely a tile with grass on it. Falls back to any open ground on a map
	 * with none.
	 *
	 * <p>Since seeding landed in clusters this has been the difference between
	 * a world that holds and one that does not. With one blend of terrain
	 * everywhere, any anchor had meadow within reach; with regions, an anchor
	 * drawn from all walkable ground lands in the steppe or the badlands as
	 * readily as anywhere, and a herd does not migrate. Measured on seed 42: the
	 * herd anchored in the steppe, its mean energy fell for twelve thousand
	 * ticks, and then forty-six of it were eaten inside two thousand -- while
	 * the thirty that had wandered into the wetland grew to forty-five. Founders
	 * are placed by the world, and the world knows where the grass is.
	 */
	private static double[] pastureSpot(World w) {
		double[] best = null;
		double bestFert = 0;
		for (int tries = 0; tries < 60; tries++) {
			double x = 2 + Utils.random() * (w.getColums() - 4);
			double y = 2 + Utils.random() * (w.getRows() - 4);
			Tile t = w.getTile(x, y, SURFACE_Z);
			if (t.getType() == Tile.TileType.TYPE_FLOOR && t.getFertility() > bestFert) {
				bestFert = t.getFertility();
				best = new double[] { x, y };
			}
		}
		return best != null && bestFert >= PASTURE_FERTILITY ? best : openSpot(w);
	}

	/** What counts as pasture for a founding herd: well into the green half of
	 *  the meadow's fertility band. */
	private static final double PASTURE_FERTILITY = 0.5;

	/** A random cave floor on level {@code z} that is not a drop: a pit on the
	 *  lowest level is bottomless, and a founder seeded into one is wasted. */
	private static double[] caveSpot(World w, int z) {
		for (int tries = 0; tries < 60; tries++) {
			double x = 2 + Utils.random() * (w.getColums() - 4);
			double y = 2 + Utils.random() * (w.getRows() - 4);
			Tile t = w.getTile(x, y, z);
			if (t.isWalkable() && !t.isDrop()) {
				return new double[] { x, y };
			}
		}
		return new double[] { w.getColums() / 2.0, w.getRows() / 2.0 };
	}

	/** A random open (walkable) surface tile, for scattering founders and items
	 *  onto meadow rather than into water or rock. */
	/**
	 * How far from its anchor a seeded body lands. Seeding happens in clusters,
	 * not a scatter: founders of one species arrive as a herd, a pack or a brood,
	 * and a steward reseed lands beside its own kind rather than anywhere at all,
	 * so a niche is restored as company rather than as a scatter of strangers.
	 * Scattered across a 144x88 world, bodies of one clade never met: measured on
	 * the live world, no hunter reached a second generation in 2.3 million ticks.
	 */
	@net.hedinger.prototype.engine.Unit("tiles")
	public static final double SEED_CLUSTER_RADIUS = 4.0;

	/** How far a kin group's members are mutated off their shared founder recipe:
	 *  enough that siblings differ, little enough that every pair stays a
	 *  compatible mate by any threshold a lineage carries (markers move by at
	 *  most this per axis, and similarity is one minus distance over root three). */
	@net.hedinger.prototype.engine.Unit("per gene")
	public static final double KIN_RATE = 0.03;

	/**
	 * A walkable spot within {@link #SEED_CLUSTER_RADIUS} of {@code (ax, ay)} on
	 * level {@code z}, or null when a fair number of tries finds none -- the caller
	 * then falls back to scattering. Underground, never onto a drop: pits on the
	 * lowest level are bottomless and a body seeded into one is wasted.
	 */
	public static double[] spotNear(World w, double ax, double ay, int z, boolean avoidDrops) {
		for (int tries = 0; tries < 40; tries++) {
			double x = ax + (Utils.random() * 2 - 1) * SEED_CLUSTER_RADIUS;
			double y = ay + (Utils.random() * 2 - 1) * SEED_CLUSTER_RADIUS;
			if (x < 2 || y < 2 || x >= w.getColums() - 2 || y >= w.getRows() - 2) {
				continue;
			}
			Tile t = w.getTile(x, y, z);
			if (t.isWalkable() && !(avoidDrops && t.isDrop())) {
				return new double[] { x, y };
			}
		}
		return null;
	}

	private static double[] openSpot(World w) {
		for (int tries = 0; tries < 60; tries++) {
			double x = 2 + Utils.random() * (w.getColums() - 4);
			double y = 2 + Utils.random() * (w.getRows() - 4);
			if (w.getTile(x, y, SURFACE_Z).isWalkable()) {
				return new double[] { x, y };
			}
		}
		return new double[] { w.getColums() / 2.0, w.getRows() / 2.0 };
	}

	/**
	 * A living, evolving arena, fully determined by the seed: patchy fertile
	 * grassland grazed by breeding herbivores, hunted by predators, with a
	 * scatter of items — and a {@link WorldSteward} that keeps both populations
	 * inside sane bounds so the public world never dies out or swarms. The
	 * herbivores graze/breed/starve and the predators hunt/breed/starve, so
	 * births, kills, deaths and evolution all play out on their own; the steward
	 * only catches the extremes. The returned world has ticked once, so the
	 * snapshot stream starts fully populated.
	 */
	public static World demo(long seed) {
		return demo(seed, COLS, ROWS);
	}

	/**
	 * The demo world at an arbitrary size. Populations and population bounds scale
	 * with the map's area, so a bigger world keeps roughly the same density (and
	 * the same feel) rather than becoming an empty plain — which also keeps the
	 * performance measurement honest.
	 */
	public static World demo(long seed, int cols, int rows) {
		return demo(seed, cols, rows, true);
	}

	/**
	 * The demo world with everything but its founders: terrain, items, the
	 * steward, its drones and the loader. The ground a saved world's creatures
	 * are put back onto -- a restored world brings its own population, and a
	 * founding cohort under it would be one the save never had.
	 */
	public static World demoUnpeopled(long seed, int cols, int rows) {
		return demo(seed, cols, rows, false);
	}

	/** {@link #demoUnpeopled(long, int, int)} at the built-in size. */
	public static World demoUnpeopled(long seed) {
		return demo(seed, COLS, ROWS, false);
	}

	private static World demo(long seed, int cols, int rows, boolean founders) {
		World w = demoTerrain(seed, cols, rows);
		double scale = cols * (double) rows / DENSITY_AREA;

		// A sprinkle of the inanimate world: food, crates, hazards.
		for (int i = 0; i < sc(10, scale); i++) {
			double[] p = openSpot(w);
			w.spawnEntity(Item.food(p[0], p[1], SURFACE_Z));
		}
		for (int i = 0; i < sc(5, scale); i++) {
			double[] p = openSpot(w);
			w.spawnEntity(Item.crate(p[0], p[1], SURFACE_Z));
		}
		for (int i = 0; i < sc(3, scale); i++) {
			double[] p = openSpot(w);
			w.spawnEntity(Item.hazard(p[0], p[1], SURFACE_Z));
		}

		// The warden, with fixed {min,max} bounds that scale with the map's area.
		// These are guardrails, not the population control: grass, predation and
		// starvation decide the actual headcount, and the ceilings sit well above
		// where those forces settle so the steward rarely has to fire at all.
		//
		// That last sentence is not true of any of them, at any value tried.
		// Sampled every 2000 ticks of the settled world, every cohort sat ON its
		// backstop -- herbivores 449 against a ceiling of 410, predators 12-13
		// against 12, scavengers 63-66 against 60, parasites 31-33 against 30.
		// Raising three of them to 100 moved those three to 108-110 and left the
		// herd exactly where it was. So these numbers are the population control
		// rather than a guardrail around one, and a bigger number is a bigger
		// world rather than a freer one. Worth knowing before the next person
		// reads the paragraph above and believes it. The
		// minded cap in particular is generous — predators hunt minded creatures
		// like any other body their size or smaller, so that cohort is now held in
		// check ecologically rather than by deletion.
		WorldSteward steward = new WorldSteward(w, SURFACE_Z, CAVE_Z,
				// Every herbivore, scripted or minded, under one bound. The ceiling is
				// the sum of the two it replaces (160 plain + 250 minded), measured at
				// the settled world, so the merge changes WHO is counted rather than
				// how many the world carries.
				new int[] { sc(HERD_FLOOR, scale), sc(410, scale) }, // prey  [floor, ceiling]
				// Predators. Ceiling 12 -> 100. At 12 the cohort sat AT the line,
				// sampled 12 or 13 every time it was looked at, which meant the
				// warden was setting the predator population and grass, prey and
				// starvation were not.
				//
				// It still is. Run sixty thousand ticks and predators climb
				// 11 -> 26 -> 52 and then sit on 109 from tick 20000 on, which is
				// this ceiling's backstop and not an equilibrium. The same is true
				// of the two below. Nothing in this world limits any of these
				// cohorts below a hundred, so raising the number raises the
				// population one for one and the ceiling remains the control. That
				// is a fact about the ecology, and the honest place to record it is
				// beside the constant that is standing in for it.
				//
				// 100 -> 250 (400 -> 1000 at the default map). The paragraph above
				// is out of date in the way it hoped to be: with hunters placed by
				// their food, holding and smelling their kills, hunting with an
				// appetite and a reserve, and cubs no longer fleeing their pack or
				// the herd, the clade breeds past the warden -- 264..595 births per
				// 100k ticks against 0..80 reseeds on four seeds, standing at 100 to
				// 207 with the herd at 650 to 1800. The old ceiling was the control;
				// this one is a guardrail, and where the clade settles under grass,
				// prey and starvation is now the world's to show.
				new int[] { Math.max(2, sc(CLADE_FLOOR, scale)), sc(250, scale) },
				// Scavengers. A floor so the niche is never simply empty, and a
				// ceiling well above it -- the binding control is meant to be the
				// carrion supply, which is finite and self-limiting in a way grass is
				// not: eating a body destroys it, so a scavenger bloom consumes its
				// own larder and starves back without the steward touching it.
				//
				// The floor sits above the seeded cohort, not under it. At three, a
				// cohort held AT the floor was three animals scattered across the
				// map, which with diet as a mate barrier is not a breeding
				// population -- the warden was keeping the niche occupied and extinct
				// at the same time.
				new int[] { Math.max(6, sc(SCAV_PARA_FLOOR, scale)), Math.max(100, sc(100, scale)) },
				// Parasites. A floor so the niche survives its own learning curve
				// (a mindless parasite that never latches starves), and a ceiling
				// raised 30 -> 100 for the same reason as the other two.
				//
				// This one gives up something real, and it is worth writing down
				// rather than discovering later. The old number was argued FOR
				// rather than defaulted to: their supply is the standing herd, and
				// a bloom bleeding every big body at once is a plague rather than
				// an ecosystem. At 30 the cohort sat on 31-33 every time it was
				// sampled, so that argument was being enforced by deletion --
				// which is the governor this whole set of bounds is not supposed
				// to be. If a plague is what the herd actually produces, the herd
				// should be what stops it; if nothing stops it, that is a finding
				// about the ecology rather than a reason to hide it behind a cap.
				new int[] { Math.max(6, sc(SCAV_PARA_FLOOR, scale)), Math.max(100, sc(100, scale)) });
		w.spawnEntity(steward);

		// The warden's one machine, berthed in the buried base. It takes its
		// orders from the steward and does the killing the steward used to do
		// by deletion -- so a world with no base carved into it (a map too
		// small for either plan) simply has no drone, and the steward's own
		// backstop keeps the ceilings on its own, exactly as before.
		// One drone per pad, all reading the same standing order. They do not
		// divide the cohorts between them and do not need to: the steward keeps
		// the only scoreboard, recounts every tick and drops the order the
		// moment the target is met, so a rank of four converges on it faster
		// and stops together. The drone was always written not to count.
		for (int[] dock : findDocks(w)) {
			w.spawnEntity(new StewardDrone(dock[0] + 0.5, dock[1] + 0.5, CAVE_Z, steward));
		}

		// The building's other machine. It marshals loose crates back onto the
		// stack on the marshalling deck -- which is where the stack already is, so
		// the drop point locates itself the way the dock does: by looking at
		// what is on the map rather than by threading a coordinate out of
		// whichever base plan ran. A world with nothing stacked in it has
		// nothing to marshal and simply gets no loader.
		w.admitSpawns(); // the crates below must be findable

		// Sited once the building's own spawns are in: a spawn is pending
		// until the world admits it, so a stack looked for before that is a
		// stack of nothing -- which once read as the loader simply not
		// existing rather than as an ordering bug.
		double[] stack = findStack(w);
		if (stack != null) {
			w.spawnEntity(new FacilityLoader(stack[0], stack[1], CAVE_Z,
					stack[0], stack[1], CAVE_Z));
		}

		// The founders after the building's machines, so every machine has the
		// same id whether or not founders were spawned at all. A restore
		// builds its ground unpeopled; with the machines spawned after the
		// founders, the ground's drones took ids that saved creatures held, and
		// the restore had to rename those creatures and every birth that
		// named them.
		// The founding population: every clade at its floor (the hunters at
		// HUNTER_FOUNDING floors), through the one
		// recipe the warden restores it with (see foundGroup) -- so the world at
		// tick zero is what the warden would have put there, kin group by kin
		// group, each placed by its food. The herd first, since the three clades
		// that eat it anchor on where it is; a small cohort of it underground,
		// where the fungus beds feed it and the cave's fixtures are its to
		// discover, so cave life starts as its own experiment. Nothing in the
		// seeded world is scripted: the scripted behaviours stay in TestNPC for
		// the scenario suite, which is the one place a fixed, known-good animal
		// is worth more than an evolving one.
		if (founders) {
			int caveHerd = found(w, net.hedinger.prototype.entities.Genome.Clade.HERBIVORE, CAVE_Z,
					Math.max(3, sc(3, scale)));
			found(w, net.hedinger.prototype.entities.Genome.Clade.HERBIVORE, SURFACE_Z,
					steward.floor(net.hedinger.prototype.entities.Genome.Clade.HERBIVORE) - caveHerd);
			for (var clade : new net.hedinger.prototype.entities.Genome.Clade[] {
					net.hedinger.prototype.entities.Genome.Clade.PREDATOR,
					net.hedinger.prototype.entities.Genome.Clade.SCAVENGER,
					net.hedinger.prototype.entities.Genome.Clade.PARASITE }) {
				boolean hunter = clade == net.hedinger.prototype.entities.Genome.Clade.PREDATOR;
				found(w, clade, SURFACE_Z, (hunter ? HUNTER_FOUNDING : 1) * steward.floor(clade));
			}
		}

		// In before the first tick: the steward is already in the world, and a
		// steward that runs while the founders are still queued counts nobody
		// and founds every clade a second time.
		w.admitSpawns();
		w.think();

		w.think(); // and admit the loader
		return w;
	}

	/**
	 * The facility's INTERIOR north-west corner on the cave level -- the tile
	 * the plans' (0, 0) is stamped on, one inside the shell -- or null if this
	 * map got none. Found as the drone rank on the map, offset by where the
	 * rank is drawn in the plan.
	 *
	 * <p>Located by the rank because the rank is unique -- one building in the
	 * world berths drones. The obvious landmark, the pipe run, stopped being
	 * one the day the sectors arrived: Lambda draws a pipe run too, and it
	 * stands west of the halls, so "the first pipe tile on the deep level" was
	 * suddenly Lambda's and every coordinate derived from it was wrong by
	 * ninety tiles. Derived from the drawing rather than written down beside
	 * it, so moving the rank in the plan moves this with it.
	 */
	public static int[] facilityOrigin(World w) {
		int px = -1, py = -1;
		for (int j = 0; j < HALLS.length && px < 0; j++) {
			int i = HALLS[j].indexOf('D');
			if (i >= 0) {
				px = i;
				py = j;
			}
		}
		if (px < 0) {
			throw new IllegalStateException("the halls draw no drone rank");
		}
		for (int y = 0; y < w.getRows(); y++) {
			for (int x = 0; x < w.getColums(); x++) {
				if (w.getTile(x, y, CAVE_Z).getType() == Tile.TileType.TYPE_DOCK) {
					return new int[] { x - px, y - py };
				}
			}
		}
		return null;
	}

	/**
	 * The charge docks the world generator laid into the buried base, as
	 * {@code {col, row}} pairs on the cave level, in reading order. Empty if
	 * this map got no base.
	 *
	 * <p>Found by looking rather than remembered: the rank is wherever the
	 * halls' drawing put it, and a coordinate threaded back out through
	 * {@code buryInstallation} would be one more thing for the drawing to keep
	 * in step with. The dock tiles are the record: they are on the map,
	 * and anything that needs to know where the drones live asks the same
	 * question this does. One pass over one level at world creation.
	 *
	 * <p>Returns every pad rather than the first. A world that berthed one drone
	 * on the first pad it found and left three cut into the deck would be a
	 * world where the map says four and the population says one — and the map is
	 * the thing a viewer can see.
	 */
	public static java.util.List<int[]> findDocks(World w) {
		java.util.List<int[]> out = new java.util.ArrayList<int[]>();
		for (int y = 0; y < w.getRows(); y++) {
			for (int x = 0; x < w.getColums(); x++) {
				if (w.getTile(x, y, CAVE_Z).getType() == Tile.TileType.TYPE_DOCK) {
					out.add(new int[] { x, y });
				}
			}
		}
		return out;
	}

	/**
	 * Where the crates are stacked: the mean position of the crates already in
	 * the base, or null if there are none.
	 *
	 * <p>The loader's berth and its drop point are the same place, and that is
	 * the whole design rather than a shortcut. A machine that fetches strays
	 * back to the pile it is standing next to needs no depot, no schedule and
	 * no second coordinate; the pile is the instruction. Averaging rather than
	 * taking the first crate matters only for where it stands, and standing in
	 * the middle of the stack is what makes "bring it back here" legible.
	 */
	static double[] findStack(World w) {
		double sx = 0, sy = 0;
		int n = 0;
		for (net.hedinger.prototype.engine.Entity e : w.getEntities()) {
			if (e instanceof net.hedinger.prototype.entities.Item it && !it.isRemoved()
					&& it.getKind() == net.hedinger.prototype.entities.Item.Kind.CRATE
					&& it.getZ() == CAVE_Z) {
				sx += it.getX();
				sy += it.getY();
				n++;
			}
		}
		return n == 0 ? null : new double[] { sx / n, sy / n };
	}

	/** Scale a base count by the map's area ratio, never below 1. */
	private static int sc(int base, double scale) {
		return Math.max(1, (int) Math.round(base * scale));
	}

	private static int sc(double base, double scale) {
		return Math.max(1, (int) Math.round(base * scale));
	}
}

