package net.hedinger.prototype.simtest;

import net.hedinger.prototype.engine.Unit;
import java.util.TreeMap;

import net.hedinger.prototype.entities.AgentIO;
import net.hedinger.prototype.entities.Genome;
import net.hedinger.prototype.entities.Item;
import net.hedinger.prototype.entities.LgpMind;
import net.hedinger.prototype.entities.Mind;
import net.hedinger.prototype.entities.MlpMind;
import net.hedinger.prototype.entities.NPC;

/**
 * Test-fixture NPC for scenario tests.
 *
 * <p>Scenarios should exercise <em>engine mechanics</em> (movement, collision,
 * perception, lifecycle, hearing) rather than the behaviour of any concrete
 * game species -- the bestiary (Zombie, Houndeye, ...) is expected to change or
 * disappear, and the tests must survive that. TestNPC provides the minimal
 * behaviours those mechanics need, with per-instance knobs instead of
 * hardcoded species constants:
 *
 * <ul>
 *   <li>{@link #inert} -- never moves; a stationary target or victim</li>
 *   <li>{@link #roamer} -- wanders randomly</li>
 *   <li>{@link #chaser} -- chases the closest NPC it can perceive</li>
 *   <li>{@link #listener} -- inert until it hears a {@code Sound}, then roams</li>
 * </ul>
 *
 * Configure lifecycle via the fluent setters, e.g.
 * {@code TestNPC.inert(x, y, z).withLifespan(50).withDeathspan(0)}.
 */
public class TestNPC extends NPC {

	/** The length of (dx, dy): a square root of the sum of squares, which is
	 *  what every bearing and proximity here wants, and a tenth the cost of
	 *  Math.hypot, whose overflow-safe arithmetic no world coordinate needs. */
	private static double len(double dx, double dy) {
		return Math.sqrt(dx * dx + dy * dy);
	}


	private enum Behavior {
		INERT, ROAM, CHASE, LISTEN, MOVE, GENOME, GRAZE, BREEDER, NEST, MATER, MINDED, HAUL, PREDATOR
	}

	/** This body's clade, mirrored from {@link Genome#clade} by
	 *  {@link #adoptClade} so the body can answer without a null check on every
	 *  read. The genome is the source of truth; this is a cache of it.
	 *
	 *  <p>There used to be a second enum declared right here, a parallel copy of
	 *  the genome's, kept in step by hand. One concept spelled twice is one
	 *  concept that can disagree with itself. */
	private Genome.Clade clade = Genome.Clade.HERBIVORE;

	/** Damage a predator's bite does to prey of its own size or smaller. Ten
	 *  against a hundred health, one bite a second: a kill is ten seconds of
	 *  holding on. Scaled down against bigger quarry — see {@link #biteDamage}. */
	@Unit("hp per bite")
	public static final int PRED_DAMAGE = 10;
	/**
	 * Ticks between a hunter's bites — one a second at {@code TICKS_PER_SECOND}.
	 *
	 * <p>There was no cooldown at all. A hunter bit on every tick it was in
	 * reach, so twenty damage emptied a hundred health in five consecutive ticks:
	 * a grazer went from healthy to dead in about a sixth of a second, which is
	 * not a hunt, it is a deletion. Nothing could flee it, nothing could answer
	 * it, and the drama the whole predation model is for happened between two
	 * frames of the renderer.
	 *
	 * <p>Ten damage on a one-second period makes a kill ten seconds long and, more
	 * to the point, gives the quarry ten separate moments to break away — the
	 * bite only lands if the hunter is still in reach when the next one comes due.
	 * A pursuit is now something that can be lost, escaped, or interrupted by a
	 * third party, none of which was possible before.
	 *
	 * <p>The bites themselves feed nothing: a hunter is paid once the animal is
	 * dead, off the carcass's fresh meat ({@link #finishTheKill}). What the period
	 * changes is how long the hunter must stay on its quarry to bring it down.
	 *
	 * <p>Phase comes from the body's own age, the way {@link #PARA_BITE_PERIOD}
	 * already does for a parasite, so two hunters on one animal are not
	 * synchronised and neither has to carry a timer of its own.
	 */
	@Unit("ticks")
	public static final int PRED_BITE_PERIOD = NPC.days(0.0165); // ~24 min of world time, one second of watching
	/** The physical limit on how much larger than itself a hunter can take on, as
	 *  a multiple of its own body size. Nothing above twice a hunter's size is
	 *  huntable by any hunter; how much of the room below that a lineage actually
	 *  uses is its own greed's business -- see {@link #preyReach}. */
	@Unit("x own size")
	public static final double PRED_PREY_RATIO_CAP = 2.0;
	/** Full health, and so the whole of a body: a parasite's drain is priced as the
	 *  share of this its bite removed. Health is flat across every body size, which
	 *  is why the <i>meal</i> has to carry the size instead — see {@link #LEAN_DENSITY}. */
	@Unit("hp")
	public static final int FULL_BODY_HEALTH = 100;
	// Carrion is priced at LEAN_DENSITY directly. It briefly had a constant of
	// its own initialised to the same value — but "meat is meat: a body is
	// worth the same whether the eater killed it or found it" is an identity,
	// and once constants became runtime-tunable an alias was an identity that
	// could be tuned apart. What separates the two trophic levels is not the
	// price of the meat: a hunter pays in the chase and the risk, a scavenger
	// pays in search (measured across five seeds it had a carcass within
	// biting distance on 0.87 per cent of its ticks) — costs already charged,
	// in energy and in time, everywhere else in the loop.
	/**
	 * How much of a carcass a scavenger can process in one tick, as a fraction of
	 * the whole body. A carcass is a meal taken over time, not a pickup: at this
	 * rate a body takes ~2 seconds to strip, long enough that two scavengers on one
	 * corpse genuinely compete and short enough that it does not pin them in place.
	 */
	@Unit("of the body/tick")
	public static final double CARRION_BITE = 0.015;
	/** How far (tiles, beyond touching) a scavenger can reach a carcass. */
	@Unit("tiles beyond touching")
	public static final double CARRION_REACH = 0.6;
	/**
	 * How far a scavenger can locate a carcass — smell, not sight, so it reaches
	 * well past {@code LOS_RANGE} and through the dark.
	 *
	 * <p>A grazer stands in its food: measured, one is in view on 98% of its ticks
	 * and averages 1.6 tiles away. A scavenger's food is wherever something happened
	 * to die, and at plain sight range it had a target on only 38% of ticks — the
	 * other 62% it wandered at random. Smell is the sense the niche actually runs
	 * on, so it is not gated on the eye: a body is found at this range whatever the
	 * light and whichever way the scavenger happens to be facing.
	 */
	/**
	 * How long a sound stays audible after it arrives, in ticks — ten seconds at
	 * {@code TICKS_PER_SECOND}.
	 *
	 * <p>A sound is an event, not a place: nothing keeps making it, so the channel
	 * has to fall silent by itself or a creature would steer forever toward a
	 * scream from five minutes ago. Recency is NOT folded into the proximity —
	 * that would conflate "close" with "just now" and leave a mind unable to tell
	 * a distant shriek from an old one — so the channel reads at full strength
	 * for this long and then goes to zero.
	 *
	 * <p>It was one second, and the comment claimed that was "long enough that a
	 * body has time to turn and commit". Measured over eight thousand ticks of
	 * the seeded world, it was long enough to turn and nothing else: sounds
	 * arrive from a median of 5.3 tiles away (p90 10.6), and in thirty-three
	 * ticks a body covers a median of 0.49 of a tile. Under a tenth of the way,
	 * and then silence. That is a startle reflex, not a beacon — and a beacon is
	 * what {@link #KILL_LOUDNESS} just below says the channel is for, since the
	 * loud events are the ones worth walking toward.
	 *
	 * <p>Ten seconds is the distance measurement turned back into time: enough
	 * to cross the five tiles a sound typically comes from. The usual objection
	 * to a long memory does not apply here, which is what makes it affordable —
	 * holding a remembered position normally means steering at stale
	 * information, but the position is where something DIED, and a carcass does
	 * not move. The point stays true for as long as the body lies there.
	 */
	@Unit("ticks")
	public static final int EARSHOT_MEMORY = 330;
	/**
	 * How far a kill can be heard, in tiles, per unit of the dying body's mass.
	 *
	 * <p>Scaled by the victim rather than the killer, because what makes the noise
	 * is the thing being killed. A big animal going down is heard across a
	 * neighbourhood; something small is barely a rustle. That is what makes the
	 * channel worth reading: the loudest events are also the ones worth walking
	 * toward, since a big kill leaves a big carcass.
	 *
	 * <p>Doubled from 6: at 6 a reference-mass scream carried 6 tiles, within
	 * sight range of anything that mattered — hearing mostly repeated what eyes
	 * already knew. At 12 a typical kill reaches 12 tiles and the largest body
	 * 30, well past line of sight and around walls, which is the regime where
	 * a hearing-driven scavenger lineage has something sight cannot give it.
	 */
	@Unit("tiles earshot")
	public static final double KILL_LOUDNESS = 12.0;

	/**
	 * How far a call carries, in tiles per unit of the caller's lean mass: a
	 * reference body's call reaches twelve tiles and the largest body's thirty,
	 * the same as a kill's scream ({@link #KILL_LOUDNESS}). Every call is as loud
	 * as its body: a small body calls short and a big one far.
	 *
	 * <p>A call's loudness used to be the mind's, an act of its own scaling the
	 * reach from a whisper up to twenty-four tiles per lean mass at a price
	 * rising with its square. Minds that never wrote it whispered at three
	 * tiles; the act is retired and the call has one voice.
	 */
	@Unit("tiles earshot per lean mass")
	public static final double CALL_REACH = 12.0;
	/**
	 * How far the smallest body's call carries, in tiles, however small: a calf
	 * that calls is heard by the mother standing by it.
	 */
	@Unit("tiles earshot")
	public static final double CALL_MIN_REACH = 3.0;
	/**
	 * What a call costs, as a share of the full glycogen store: what a twelve-
	 * tile call cost a reference body when loudness was the mind's (a
	 * hundredth for a whisper, a quarter for the loudest, rising with the
	 * square), so the default call kept its price where it reached.
	 */
	@Unit("of the glycogen store")
	public static final double CALL_COST = 0.07;
	/**
	 * The fewest ticks between two calls. A held actuator calls once per period
	 * rather than every tick: two seconds, about three times a sound's travel,
	 * so calls held down are a rhythm a listener can hear as one rather than a
	 * continuous roar that would drown every other sound it could have heard.
	 */
	@Unit("ticks")
	public static final int CALL_PERIOD = 60;

	/** When this body last called, for {@link #CALL_PERIOD}. */
	private long calledAt = Long.MIN_VALUE;
	/**
	 * The fewest ticks between two puffs of pheromone: the same two seconds as
	 * {@link #CALL_PERIOD}. A held deposit actuator laid a puff every tick, so a
	 * body that kept it high streamed scent wherever it walked -- free, and as
	 * much of it as it liked. Now spraying is an act with a rhythm, like calling.
	 */
	@Unit("ticks")
	public static final int SPRAY_PERIOD = CALL_PERIOD;
	private long sprayedAt = Long.MIN_VALUE;
	/** How the last spray went, for {@link AgentIO#S_DEPOSIT}. */
	private double depositStatus = AgentIO.INTENT_IDLE;

	/** The most recent sound to reach this body, and when — the sensed half of
	 *  {@link AgentIO#S_SOUND_PROX}. Held here rather than on Entity because only
	 *  a body with a mind has anything to do with it. */
	private double heardX, heardY;
	private int heardCode;
	private net.hedinger.prototype.entities.Genome heardVoice;
	private int heardCall;
	private long heardAt = Long.MIN_VALUE;

	@Unit("tiles")
	public static final double CARRION_SCENT_R = 10.0;
	/**
	 * How much faster a scavenger's top speed is than the body it was built from —
	 * the ranging adaptation that pays for the scent.
	 *
	 * <p>Measured, this is the constraint the niche actually failed on. A carcass
	 * lasts about as long as a child takes to grow (roughly 800-1600 ticks), and a
	 * scavenger that smells one 20 tiles off closes at ~0.012 tiles per tick — it
	 * arrives, when it arrives at all, to bare ground. On seed 11 the cohort had a
	 * carcass in view on 58 per cent of its ticks and fed on 0.28 of them. Smelling
	 * food you cannot reach in time is not a living, so the sense is worth nothing
	 * without the legs.
	 *
	 * <p>Movement costs the square of speed, so this is a trade rather than a gift:
	 * a scavenger burns more travel energy per carcass and eats the ones a slower
	 * body never reaches at all.
	 */
	@Unit("x speed")
	public static final double SCAVENGER_STRIDE = 2.5;
	/**
	 * What a scavenger pays to cover ground, as a share of an ordinary body's bill.
	 * Ranging cheaply is the other half of the same adaptation — a vulture's living
	 * is made by covering far more ground per calorie than the animals it eats, not
	 * by sprinting — and it is what makes {@link #SCAVENGER_STRIDE} affordable at
	 * all, since travel is billed on the square of speed. Together they come to
	 * roughly 2.5x the distance for the energy an ordinary body spends.
	 */
	@Unit("x travel cost")
	public static final double SCAVENGER_TRAVEL = 0.16;
	/** Fraction of top speed a predator patrols at while no prey is in sight — it
	 *  lopes around cheaply and opens up to full speed only for a real pursuit. */
	private static final double PRED_CRUISE = 0.6;
	/** Hunger at which a hunter starts hunting in earnest (VITALS.md: appetite,
	 *  not glycogen headroom, is what sends a predator after prey). Sits at the
	 *  NEED_LOW seek line, so appetite returns in twice the time thirst does. */
	@Unit("hunger level")
	public static double PRED_HUNT_HUNGER = 0.5;
	/** Hunger at or above which a predator is starving — desperate enough to
	 *  break the taboo and hunt its own kind. A hunter only pegs this high when
	 *  it has been failing to feed, so cannibalism stays a last resort. */
	@Unit("hunger level")
	public static double STARVE_HUNGER = 0.9;
	/** Below this hunger a hunter stops killing altogether: the meal would not
	 *  fit its gut, so the prey would die for nothing. */
	@Unit("hunger level")
	public static double PRED_FULL_HUNGER = 0.05;

	/**
	 * How empty a minded body's gut has to be before it starts to feed, by its
	 * greed: {@link #STARVE_HUNGER} at greed 0, falling in a straight line to 0 at
	 * {@link Genome#GREED_MAX}. Once it starts it feeds until the gut is full
	 * ({@link #PRED_FULL_HUNGER}), then waits for the line again.
	 *
	 * <p>Nothing stood between a full stomach and the next meal. A hunter valued
	 * a body by the room in its gut, and any room above the full line was room: on
	 * the seed 7 demo world 28% of kills were made by a hunter more than nine
	 * tenths full, and hunters fed in one and a half bouts a day, the median bout
	 * starting 4% empty and refilling 1% of the gut. A grazer holding its eat
	 * output high grazed whenever there was a mouthful of room, and a parasite
	 * drank whenever there was a drop. Every one of them snacked, because no line
	 * said otherwise and nothing could evolve one.
	 *
	 * <p>So the line is the lineage's, and it is greed's because greed is already
	 * the gene for how much a body wants: the exponent on a prize's value, the
	 * size of quarry a hunter will name, and how thin a patch a grazer will stand
	 * on. One reading of it, the other way round, is how soon it wants more. At
	 * zero a body waits until it is starving and then gorges; at the top it never
	 * stops eating. Founders draw the whole range, 0 to 3, so they start from
	 * 0.9 empty down to always; the reference greed of 1 starts at 0.6.
	 *
	 * <p>The latch is what makes "waits until starving" mean gorge-and-wait. A
	 * line with no memory would have a body eat only while it stood past it, a
	 * mouthful at a time, hovering at the edge of starvation for good.
	 */
	public static double forageOnset(double greed) {
		double g = Math.max(0, Math.min(Genome.GREED_MAX, greed));
		return STARVE_HUNGER * (1 - g / Genome.GREED_MAX);
	}
	/** Fraction of its (adult-sized) glycogen a world-seeded FOUNDER starts holding.
	 *  A founder has no parents to be endowed by — it is placed into the world
	 *  by the steward, not born — so this one number has to be chosen: fed
	 *  enough to make a living, below the breeding line so it must make that
	 *  living before it makes a child. Nothing BORN uses it. A child's glycogen,
	 *  and its hunger with it, is whatever its parents actually handed over
	 *  (see {@code endow}), which is why there is no born-holding constant any
	 *  more and no ceiling on a well-funded birth. */
	@Unit("of glycogen")
	public static double FOUNDER_FRACTION = 0.6;
	// The breeding threshold and per-offspring cost were global constants here;
	// they are now per-lineage genes (Genome.reproFraction / reproCostFraction),
	// the r/K axis made heritable — see configureGenomeBody, which reads the
	// genome. A default genome's values (0.75 / 0.5) are the reference lineage's,
	// which is what the reference page reports.
	/** Window (ticks) over which a hunter's NET displacement is measured to spot a
	 *  pin. A trailing ring is sampled EVERY tick (not a free-running counter), so
	 *  a pin is caught within one window rather than up to two — the difference
	 *  between a barely-noticeable hitch and a hunter standing frozen for seconds.
	 *  Net displacement over a window also tells a genuine crawl (e.g. across
	 *  drag-heavy mud) apart from turning in place, which a per-tick check cannot. */
	private static final int PIN_WINDOW = 30;
	/** If a hunter covers less than this (tiles) over {@link #PIN_WINDOW}, it is
	 *  pinned. Sits well below even a slow straight mud crawl over the window
	 *  (~0.008 tiles/tick * 30 = 0.24), so only a near-standstill trips it. */
	private static final double PIN_MIN_MOVE = 0.1;
	/** After a pin, drive straight off clear ground for this many ticks (ignoring
	 *  prey) to break free. */
	@Unit("ticks")
	public static final int HUNT_GIVEUP_TICKS = 45;

	/**
	 * Vegetation cropped per tick by a reference-size grazer, still well above the
	 * tile's regrowth rate so a patch does run down. Bigger grazers crop faster in
	 * proportion to their mass — see {@link #grazeDemand()}.
	 *
	 * <p>Sized so stripping a tile is real work: a reference-size body stands on a
	 * full tile for over 330 ticks (some ten seconds) to clear it, and eating is a
	 * real share of a grazer's day rather than a moment of it. The original rate
	 * cleared a tile in 20 ticks — well under a second — which meant a herd erased
	 * its pasture faster than it could spread out over it, and the substrate
	 * behaved like a switch rather than a resource. Cut to a third of 0.009, where
	 * a slow grazer bit its whole day's upkeep in about 40 ticks.
	 *
	 * <p>This and {@link NPC#PLANT_DENSITY} multiply into a herbivore's income per
	 * tick, so slowing the crop without raising the energy per unit starves the herd
	 * — measured, not assumed. See that constant for the calibration.
	 */
	@Unit("vegetation/tick at mass 1")
	public static double GRAZE_DEMAND = 0.003;

	/**
	 * Where a grazer's greed puts the line it walks off a patch at, as a share
	 * of the tile's cap per unit of greed. Founders draw greed from 0 to 3,
	 * so their lines run from none to three fifths of a tile -- either side
	 * of the range's own cliff, the quarter below which a grazed tile rests a
	 * day before it regrows ({@code Tile.DEPLETION_LEVEL}). That is the point:
	 * some lineages strip a patch into the cliff and some leave before it, and
	 * the range does the selecting. Measured before there was a line, half of
	 * every herbivore's ticks were spent standing on a tile past the cliff,
	 * and a bite in six was taken off one, on a map that was nine tenths grass.
	 */
	@Unit("of a tile's cap, per unit of greed")
	public static double GRAZE_LEAVE_PER_GREED = 0.2;
	/** The most of a tile any lineage walks off at: a line above this is a
	 *  grazer that never stands still, which is a strategy the range can
	 *  teach it about without help. */
	@Unit("of a tile's cap")
	public static double GRAZE_LEAVE_CAP = 0.9;

	/** The share of a tile's cap below which this lineage walks off it -- its
	 *  greed's line ({@link #GRAZE_LEAVE_PER_GREED}). A body with no genome
	 *  leaves at the reference greed. */
	private double leaveLevel() {
		double greed = genome == null ? 1.0 : genome.greed;
		return Math.min(GRAZE_LEAVE_CAP, GRAZE_LEAVE_PER_GREED * greed);
	}

	/** How much of the tile underfoot is standing, as a share of its cap: 0 on
	 *  ground that grows nothing. */
	private double standingUnderfoot() {
		net.hedinger.prototype.engine.Tile t = getWorld().getTile(X, Y, Z);
		if (t == null || !t.growsVegetation() || t.vegetationCap() <= 0) {
			return 0;
		}
		return t.getVegetation(getWorld().getTick()) / t.vegetationCap();
	}

	/** This grazer's per-tick appetite: {@link #GRAZE_DEMAND} scaled by body size,
	 *  so a bigger grazer takes bigger bites (and depletes a patch faster). A
	 *  sated body has no appetite at all — graze() additionally bounds every
	 *  bite by the gut room left, so nothing strips ground it can't digest. */
	private double grazeDemand() {
		return hunger <= 0 ? 0 : GRAZE_DEMAND * leanMass();
	}
	/** Eco herbivore: flees any predator within this radius (tiles). */
	private static final double THREAT_R = 6.0;
	/** Eco herbivore: regroups with kin within this radius when a patch thins. */
	private static final double HERD_R = 7.0;
	/** Pheromone laid at the nest at each birth; >> per-tick evaporation, so a
	 *  repeatedly-marked nest cloud builds a strong persistent peak. */
	@Unit("pheromone")
	public static final double NEST_DEPOSIT = 12.0;
	/** How far a nester can smell its nest when homing to breed. */
	@Unit("tiles")
	public static final int NEST_SENSE_R = 8;

	/** The longest rest one call buys ({@link AgentIO#A_REST}): half a day. A
	 *  write of v rests the body v of this; a call during a rest is ignored. */
	@Unit("ticks")
	public static final long REST_MAX = NPC.days(0.5);

	/** The tick this body's rest runs until ({@link AgentIO#A_REST}); a tick in
	 *  the past (the start) is no rest. */
	private long restUntil = Long.MIN_VALUE;
	/** The tick this body's sleep runs until ({@link AgentIO#A_REST} past 0.5);
	 *  a tick in the past is awake. Any damage wakes it at once. */
	private long sleepUntil = Long.MIN_VALUE;

	@Override
	protected boolean asleep() {
		return getWorld() != null && getWorld().getTick() < sleepUntil;
	}

	/** The rest slot's line between rest and sleep ({@link AgentIO#A_REST}):
	 *  up to it a call rests, past it a call sleeps. */
	@Unit("act value")
	public static final double REST_SLEEP_LINE = 0.5;

	/**
	 * Reads the rest slot ({@link AgentIO#A_REST}) and clears it -- each write
	 * is one call -- and returns how the call went, on the intent values.
	 * <ul>
	 * <li>Below 0: abort. A rest or a sleep that is running ends now (landed);
	 * with nothing running there is nothing to end (idle).</li>
	 * <li>0 to {@link #REST_SLEEP_LINE}: rest, for v / 0.5 of {@link #REST_MAX}.</li>
	 * <li>Past it: sleep, for (v - 0.5) / 0.5 of {@link #REST_MAX}; v past 1
	 * counts as 1.</li>
	 * </ul>
	 * A call to rest or to sleep while either runs is ignored (under way): the
	 * running one keeps its own end, so repeating the write changes nothing.
	 */
	private double takeRest(double[] a) {
		long now = getWorld().getTick();
		double v = a[AgentIO.A_REST];
		a[AgentIO.A_REST] = 0;
		boolean running = now < restUntil || now < sleepUntil;
		if (Double.isNaN(v) || v == 0) {
			return running ? AgentIO.INTENT_PENDING : AgentIO.INTENT_IDLE;
		}
		if (v < 0) {
			if (!running) {
				return AgentIO.INTENT_IDLE;
			}
			restUntil = Long.MIN_VALUE;
			sleepUntil = Long.MIN_VALUE;
			return AgentIO.INTENT_DONE;
		}
		if (running) {
			return AgentIO.INTENT_PENDING;
		}
		double w = Math.min(1.0, v);
		if (w <= REST_SLEEP_LINE) {
			restUntil = now + Math.max(1, Math.round(w / REST_SLEEP_LINE * REST_MAX));
		} else {
			sleepUntil = now + Math.max(1, Math.round((w - REST_SLEEP_LINE) / (1 - REST_SLEEP_LINE) * REST_MAX));
		}
		return AgentIO.INTENT_DONE;
	}

	/** Damage wakes a sleeper at once: a body that does nothing would
	 *  otherwise be a free kill, and a pegged need's wound too is a reason to
	 *  be up. */
	@Override
	public void damage(int dmg) {
		super.damage(dmg);
		if (dmg > 0) {
			sleepUntil = Long.MIN_VALUE;
			if (getWorld() != null) {
				hurtAt = getWorld().getTick();
			}
		}
	}

	// ---- Interface v2 trial (scavengers only, behind a flag) ----------------
	// A planning prototype of the tri-state act interface: 12 slots, each read
	// below 0 as inhibit, 0 as "the body's reflex decides", above 0 as do. It
	// runs on top of the v1 body by translating to the v1 act vector each tick.
	/** The clades on the v2 trial: -Dbluproto.v2=all, or a comma list of clade
	 *  names; -Dbluproto.v2scav=true is scavengers alone. Off by default. */
	public static final java.util.Set<Genome.Clade> V2_CLADES = v2Clades();

	private static java.util.Set<Genome.Clade> v2Clades() {
		java.util.Set<Genome.Clade> on = java.util.EnumSet.noneOf(Genome.Clade.class);
		String v = System.getProperty("bluproto.v2", "");
		for (String n : v.split(",")) {
			n = n.trim().toUpperCase();
			if (n.equals("ALL")) {
				on.addAll(java.util.EnumSet.allOf(Genome.Clade.class));
			} else if (!n.isEmpty()) {
				on.add(Genome.Clade.valueOf(n));
			}
		}
		if (Boolean.getBoolean("bluproto.v2scav")) {
			on.add(Genome.Clade.SCAVENGER);
		}
		return on;
	}

	/**
	 * Clades whose flinch reflex is off. Hunters by default: over seeds 7, 3 and 11 a hunter
	 * that does not flinch made 11% more kills. -Dbluproto.v2noflinch=none turns it back on;
	 * a list of clades replaces the default.
	 */
	public static final java.util.Set<Genome.Clade> V2_NO_FLINCH = cladeList("bluproto.v2noflinch", "predator");

	private static java.util.Set<Genome.Clade> cladeList(String key, String byDefault) {
		java.util.Set<Genome.Clade> on = java.util.EnumSet.noneOf(Genome.Clade.class);
		for (String n : System.getProperty(key, byDefault).split(",")) {
			if (n.trim().equalsIgnoreCase("none")) {
				continue;
			}
			if (!n.isBlank()) {
				on.add(Genome.Clade.valueOf(n.trim().toUpperCase()));
			}
		}
		return on;
	}

	/** Whether a clade runs the v2 trial. */
	public static boolean v2(Genome.Clade c) {
		return V2_CLADES.contains(c);
	}
	@Unit("slot")
	public static final int V_MODE = 0, V_GO = 1, V_PICK = 2, V_EAT = 3, V_BITE = 4, V_HOLD = 5,
			V_RIDE = 6, V_USE = 7, V_MATE = 8, V_CALL = 9, V_SCENT = 10, V_MARK = 11, V_NUM = 12;
	public static final String[] V_NAMES = { "mode", "go", "pick", "eat", "bite", "hold", "ride",
			"use", "mate", "call", "scent", "mark" };
	/** Ticks a wound drives the flinch and bite-back reflexes. */
	@Unit("ticks")
	public static final int V2_WOUND_TICKS = 30;
	private final double[] acts2 = new double[V_NUM];
	private final double[] status2 = new double[V_NUM];
	private long hurtAt = Long.MIN_VALUE / 2;
	private boolean v2NoEat = false, v2NoBite = false;

	/** How far a reflex reaches: the body walks by itself only to what is this
	 *  close. Past it, finding the thing is the mind's work (a go target). A
	 *  dry body with no water sensed at all is another case, and so is a
	 *  hungry hunter with no food sensed: they search. */
	@Unit("tiles")
	public static final double V2_REFLEX_REACH = Double.parseDouble(System.getProperty("bluproto.v2reach", "1e9"));
	/** How close a threat must be, at boldness 0, for the flinch reflex to run
	 *  from it unhurt; boldness shrinks it to nothing at 1. */
	@Unit("tiles")
	public static final double V2_FLINCH_REACH = 4;

	private boolean near(int proxSlot) {
		return sensors[proxSlot] >= 1.0 / (1.0 + V2_REFLEX_REACH);
	}

	/** Whether the thirst reflex is up: dry past the drink onset, or mid-drink. */
	private boolean dry() {
		return thirst >= DRINK_ONSET || drinkingNow();
	}

	/** Whether this body runs the v2 trial interface. */
	boolean v2() {
		return mind != null && V2_CLADES.contains(clade);
	}

	/** The v2 act bank, for the trial's audit. */
	public double[] acts2() {
		return acts2;
	}

	/** One tick of a v2 body: the mind writes the 12 slots, the reflexes fill
	 *  every slot left at 0, and the result drives the v1 body. */
	private void thinkV2() {
		long now = getWorld().getTick();
		senseInto(sensors);
		mind.think(mindView(), acts2, status2);
		java.util.Arrays.fill(status2, AgentIO.INTENT_IDLE);
		double mode = acts2[V_MODE];
		if (mode > 0.5) { // sleep, held for as long as the slot says so
			sleepUntil = now + 2;
			restUntil = Long.MIN_VALUE;
			status2[V_MODE] = AgentIO.INTENT_PENDING;
			intentStatus = AgentIO.INTENT_IDLE;
			lastThrottle = 0;
			setAction("sleeping", false);
			return;
		}
		sleepUntil = Long.MIN_VALUE;
		restUntil = mode > 0 ? now + 2 : Long.MIN_VALUE;
		if (mode > 0) {
			status2[V_MODE] = AgentIO.INTENT_PENDING;
		}
		boolean wounded = now - hurtAt <= V2_WOUND_TICKS;
		double[] a = actuators;
		java.util.Arrays.fill(a, 0);
		double pick = acts2[V_PICK];
		a[AgentIO.A_TILE] = pick > 0 ? pick : 0;
		a[AgentIO.A_PREY] = pick > 0 ? pick : 0;
		double go = acts2[V_GO];
		if (go < 0) {
			a[AgentIO.A_SEEK] = 0; // no walking, not even by reflex
		} else if (!V2_NO_FLINCH.contains(clade) && sensors[AgentIO.S_THREAT_PROX] > 0 && (wounded || sensors[AgentIO.S_THREAT_PROX]
				>= 1.0 / (1.0 + V2_FLINCH_REACH * (1 - clampUnit(genome == null ? 0 : genome.boldness))))) {
			a[AgentIO.A_SEEK] = -1; // flinch: away from a threat that hurt or is close, over the mind's go
		} else if (go > 0) {
			a[AgentIO.A_SEEK] = go;
		} else if (dry() && near(AgentIO.S_WATER_PROX)) {
			a[AgentIO.A_SEEK] = AgentIO.WATER_INTENT; // reflex go: thirst first, water close
		} else if (appetiteOpen() && near(AgentIO.S_FORAGE_PROX)) {
			a[AgentIO.A_SEEK] = INSTINCT_FORAGE; // then hunger, food close
		} else if (dry() && sensors[AgentIO.S_WATER_PROX] <= 0) {
			// Dry, and no water in sense: go and look. The seek names water, the
			// body senses none, and actFrom walks the lineage's search (explore,
			// Genome.searchCast). The reflex used to fire only at water it
			// sensed, and a founder has no mind to send it anywhere else: on the
			// demo world (seeds 7, 3 and 11, 30 minutes each) every adult hunter
			// that died of thirst stood 21 to 30 steps from water, one to ten
			// steps past the water sense, for its last 90 seconds.
			//
			a[AgentIO.A_SEEK] = AgentIO.WATER_INTENT;
		} else if (niche().hunts() && appetiteOpen() && !recovering()) {
			// A hungry hunter with no food in sense goes and looks, the same way.
			// It used to stand where it last ate or drank until it starved: on
			// the live world 69 of 112 hunters stood hungry with no goal, and on
			// the demo world (seeds 7, 3 and 11, 30 minutes each) a hungry hunter
			// stood 81% of its time. With the search it stands 18% of it, kills
			// rose by a third (1402 to 1905) and the scavengers did not move.
			//
			// A winded one waits first, while its meal can bring its store back.
			//
			// Hunters only. With every clade searching, the scavengers found the
			// carrion (62 and 75 at the end of an hour went to 229 and 304 on
			// seeds 3 and 11) and a born hunter left 0.17 children where it had
			// left 0.36.
			a[AgentIO.A_SEEK] = INSTINCT_FORAGE;
		}
		double eat = acts2[V_EAT];
		v2NoEat = eat < 0;
		a[AgentIO.A_EAT] = eat < 0 ? 0 : 1; // auto: the feed reflex, gated by appetite
		double bite = acts2[V_BITE];
		v2NoBite = bite < 0;
		a[AgentIO.A_ATTACK] = bite > 0.5 || (bite == 0 && wounded) ? 1 : 0; // auto: bite back
		double hold = acts2[V_HOLD];
		a[AgentIO.A_GRAB] = hold > 0.5 || (hold == 0 && grabbing != null) ? 1 : 0;
		double ride = acts2[V_RIDE];
		a[AgentIO.A_ATTACH] = ride > 0.5 || (ride == 0 && getAttachTarget() != null && !isGrabbed()) ? 1 : 0;
		a[AgentIO.A_INTERACT] = acts2[V_USE] > 0.5 ? 1 : 0;
		double mate = acts2[V_MATE];
		// auto: the mate reflex waits for reserves. It fires when glycogen is at the
		// lineage's own breeding line (the reproF gene), which a womb body had
		// stopped reading: age alone gated conception, so a starving body
		// fertilised a womb that then took three quarters of what it digested.
		// Greed stays the gene for when a body eats; reproF is the one for when
		// it breeds. A mind that writes mate above 0 still asks at any reserve.
		a[AgentIO.A_MATE] = mate < 0 ? 0 : mate > 0 || glycogen >= reproThreshold ? 1 : 0;
		a[AgentIO.A_CALL] = acts2[V_CALL] > 0 ? acts2[V_CALL] : 0;
		a[AgentIO.A_DEPOSIT] = acts2[V_SCENT] > 0.5 ? 1 : 0;
		double mark = acts2[V_MARK];
		a[AgentIO.A_MARK] = mark > 0.5 ? 1 : mark < 0 ? -1 : 0;
		actFrom(a);
		status2[V_GO] = actStatus[AgentIO.A_SEEK];
		status2[V_EAT] = actStatus[AgentIO.A_EAT];
		status2[V_BITE] = actStatus[AgentIO.A_ATTACK];
		status2[V_HOLD] = actStatus[AgentIO.A_GRAB];
		status2[V_RIDE] = actStatus[AgentIO.A_ATTACH];
		status2[V_USE] = actStatus[AgentIO.A_INTERACT];
		status2[V_MATE] = actStatus[AgentIO.A_MATE];
		status2[V_CALL] = actStatus[AgentIO.A_CALL];
		status2[V_SCENT] = actStatus[AgentIO.A_DEPOSIT];
		status2[V_MARK] = actStatus[AgentIO.A_MARK];
	}
	/** How close (tiles, on top of touching) a mater must be to a partner to breed. */
	private static final double MATE_REACH = 0.5;

	/** Max steering per tick (radians) applied by the mind's turn actuator. */
	@Unit("radians/tick")
	public static final double MAX_TURN = 0.35;

	/** Salts of explore's three draws per pick: which neighbour, and where in it. */
	private static final int EXPLORE_TILE_SALT = 2, EXPLORE_X_SALT = 3, EXPLORE_Y_SALT = 4;
	/** How close (tiles) to its point explore counts as arrived. */
	@Unit("tiles")
	private static final double EXPLORE_ARRIVE = 0.1;
	/** The inner band of a tile explore aims into: never an edge, where a point
	 *  would sit on the seam with the next tile and arrival would mean a toe
	 *  over the line. */
	private static final double EXPLORE_INSET = 0.1;
	/** The narrowest cone explore will weight by, so a lineage that has cast
	 *  its spread to nothing still has a cone of some width rather than a
	 *  division by zero; below it the nearest-to-facing rule decides anyway. */
	private static final double EXPLORE_MIN_SPREAD = 0.05;
	/** The point explore is walking to, NaN when it has none. */
	private double exploreX = Double.NaN, exploreY = Double.NaN;
	/** How many points this body has picked: the key its draws are hashed on. */
	private long explorePicks = 0;
	/** Reach (tiles, beyond touching) of the mind's attack actuator. */
	@Unit("tiles beyond touching")
	public static final double ATTACK_REACH = 0.5;
	/** Health removed per tick from a neighbour the mind attacks. */
	@Unit("hp per bite")
	public static final int ATTACK_DAMAGE = 4;
	/** Energy a successful bite feeds the attacker (predation payoff). */
	@Unit("energy per bite")
	public static final double BITE_ENERGY = 0.03;

	// --- the modulation layer: disposition genes as sensor gains ---------------
	// The four disposition genes (predatory, xenophobia, gregariousness, boldness)
	// were inherited and mutated but read by nothing on a minded body — dead
	// weight the brain had quietly taken over. They come back here as HERITABLE
	// SENSOR GAINS: a scale on the prey, threat and kin proximity channels applied
	// between the body's senses and the mind's eyes. A high-predatory lineage sees
	// prey as louder, a xenophobic one sees threats as nearer, a gregarious one
	// feels its kin more strongly, and a bold one discounts danger. This is a
	// gradient a lineage can climb by drift alone, without spending one of its
	// scarce brain instructions on the same multiply — instinct in the genome,
	// deliberation in the mind, and the mind still free to override by reading the
	// raw channel and scaling it back.

	/** How sharply a disposition gene bends its channel's gain. The gain is
	 *  {@code exp(K*(gene - pivot))}, so at the pivot the gain is 1 (no change)
	 *  and it moves multiplicatively either side — symmetric in log space, which
	 *  is the honest shape for a "louder/quieter" knob. */
	@Unit("gain exponent")
	public static double SENSE_GAIN_K = 0.5;
	/** The gain is clamped to this band, so no disposition, however far it has
	 *  drifted, can blind a body to a channel or make one scream. */
	@Unit("x channel")
	public static double SENSE_GAIN_MIN = 0.5, SENSE_GAIN_MAX = 2.0;
	/** The disposition value a founder averages, where the gain is neutral. The
	 *  three broad drives are drawn uniformly on [0,1] (pivot 0.5); boldness is
	 *  drawn narrower and low (pivot 0.15), so an average founder of either sort
	 *  reads its world unscaled and only drift tips the balance. */
	@Unit("gene value")
	public static double DISPOSITION_PIVOT = 0.5, BOLDNESS_PIVOT = 0.15;

	private final Behavior behavior;
	private double speed = 0.04;
	private int turn = 5;
	private boolean heard = false;
	private boolean vigilant = false; // eco herbivore: flee predators, herd with kin
	private boolean alwaysInteract = false; // fixture: a standing order to press buttons
	private int generation = 0; // 0 = spawned by the world; a child is its parent's + 1
	private boolean handPlaced = false; // placed by a person, not by the steward
	private String ecoAction = ""; // what this creature did on its last tick (for inspect)
	/**
	 * Ticks a momentary act stays on display after the instant it happened. A bite
	 * or a birth occupies a single tick, and the viewer only samples ~10 times a
	 * second, so without a hold those events flash past between frames and are
	 * effectively invisible — you would never see a heart. Continuous states
	 * (grazing, hunting, fleeing) need no hold: they persist on their own.
	 */
	private static final int ACTION_HOLD = 25; // ~0.75 s at 33 t/s
	private int actionHold = 0;

	/**
	 * Records what this creature is doing. A {@code momentary} act latches for
	 * {@link #ACTION_HOLD} ticks so it survives long enough to be seen; ordinary
	 * states cannot overwrite a latched one until it lapses.
	 */
	private void setAction(String action, boolean momentary) {
		if (actionHold > 0 && !momentary) {
			return; // a latched event still has the floor
		}
		ecoAction = action;
		if (momentary) {
			actionHold = ACTION_HOLD;
		}
	}
	private double totalIntake = 0;
	/** Whether this body is feeding: set when hunger reaches its
	 *  {@link #forageOnset}, cleared when the gut is full. A body starts out
	 *  feeding, so a newborn or a founder eats its fill before it first waits. */
	private boolean feeding = true;
	private double[] pinX, pinY; // trailing ring of recent positions (pin detection)
	private int pinCount = 0; // ring entries filled so far (caps at PIN_WINDOW)
	private int huntGiveUp = 0; // ticks left prowling after a pinned hunt
	private double escLastX, escLastY; // position last give-up tick (zeroed-step detection)
	private double lastThrottle = 0; // minded body's throttle last tick (gates the unstick reflex)
	private boolean ateLastTick = false; // swallowed something last tick: at a meal, it stays
	private TreeMap<Double, NPC> prey = null;
	private TreeMap<Double, NPC> mates = null;
	private Mind mind = null;
	private final double[] sensors = new double[AgentIO.NUM_SENSORS];
	/** What the mind is shown of {@link #sensors}: the same vector with the
	 *  retired direction slots blanked ({@link AgentIO#RETIRED_SENSORS}). The
	 *  body keeps the full vector and steers by it. */
	private final double[] mindSensors = new double[AgentIO.NUM_SENSORS];
	/**
	 * How each act went on the last tick, indexed like the actuators, on the
	 * intent values: 1 landed, 0.5 under way, -1 asked and could not, 0 not
	 * asked. A settings act (throttle, seek's partners tile and prey, struggle,
	 * loudness, the retired turn) has no event and reads 0; seek reads the
	 * intent's own status. Handed to the mind with its senses, so a WRITE to an
	 * act returns how that act went ({@link net.hedinger.prototype.entities.Brain}).
	 */
	private final double[] actStatus = new double[AgentIO.NUM_ACT];
	private final double[] actuators = new double[AgentIO.NUM_ACT];

	/** The one place this body remembers, in world tiles; {@code wpLvl < 0} means
	 *  nothing is marked. Spatial memory lives here rather than in the mind's
	 *  registers because a coordinate is only useful if something can do geometry
	 *  with it, and the instruction set has neither divide nor atan2. */
	private double wpX = 0, wpY = 0;
	private int wpLvl = -1;

	/** The longest way back to the waypoint a body keeps: past it the waypoint is
	 *  forgotten, as though it had never been marked. */
	@Unit("tiles")
	public static final int TRAIL_MAX = 200;
	/** The way back: every tile the body has stood on since the mark, the
	 *  waypoint's tile first, as {@code World.hashCode} keys. A return to a tile
	 *  already on it cuts the loop off, so it holds the way out with the detours
	 *  taken out. The body walked it, so it is walkable, ramps included: this is
	 *  how a waypoint seek crosses levels, with no search. Null until a first mark. */
	private int[] trail;
	private int trailLen = 0;

	/** The forage patch this body is currently steering by, as tile coordinates;
	 *  {@code forageCol < 0} means none was found on the last scan. Cached because
	 *  the scan is O(r^2) tile reads and the answer changes slowly, while the
	 *  <i>bearing</i> to it changes every tick as the body moves — so the sensor
	 *  stays live between scans without rescanning. */
	/** How the standing intent went last tick, as an {@link AgentIO} INTENT_* value.
	 *  Reported back to the mind through S_INTENT, and to the viewer. */
	private double intentStatus = AgentIO.INTENT_IDLE;
	/**
	 * How long a pair must stay together before a child arrives (~3s at 33 t/s).
	 * Mating is an exchange, not an instant: the pair has to hold station, which
	 * costs them both the time and leaves them stationary and conspicuous while it
	 * happens. That is what makes breeding a decision with a price rather than a
	 * collision, and it gives the pending state something real to describe.
	 */
	@Unit("ticks")
	public static final int MATING_TICKS = 100;
	/** The partner this body is currently exchanging with; null when not mating. */
	private NPC matingWith = null;
	/** Ticks spent in the current exchange. */
	private int matingTicks = 0;
	/** Relative bearing to a partner being approached, NaN when not approaching. */
	private double mateSteer = Double.NaN;
	/** Which tracked channels attention had no room for last tick, by index into
	 *  {@link #TRACKED_CHANNELS}. Kept so the inspector can tell "nothing there"
	 *  apart from "no room for it" -- a bare zero means both, and they are opposite
	 *  facts about the creature. */
	private final java.util.Set<Integer> attentionDropped = new java.util.TreeSet<Integer>();

	/** The tile property this mind is currently looking for (an AgentIO TILE_*),
	 *  and the one the cached result was found under. */
	private int tileWanted = AgentIO.TILE_FOOD;
	private int tileScanned = AgentIO.TILE_FOOD;

	private int forageCol = -1, forageRow = -1;
	private long forageScanAt = Long.MIN_VALUE;

	/** How often a body re-scans for a forage patch: the slow clock. Grass
	 *  regrows over ~a minute (Tile.REGROW_DELAY), so a target half a second old
	 *  is still a good target, and rescanning every tick would buy nothing. */
	@Unit("ticks")
	public static final int FORAGE_SCAN_PERIOD = net.hedinger.prototype.engine.Scan.SLOW;

	private TestNPC(double x, double y, double z, Behavior behavior) {
		super(x, y, z);
		this.behavior = behavior;
		hostile = 1;
		size = 6;
		health = 100;
		deathspan = 1000;
		SEARCH_FREQ = net.hedinger.prototype.engine.Scan.SLOW;
		LOS_RANGE = 10;
		LOS_FOV = Math.PI * 0.5;
	}

	// ---- factories ---------------------------------------------------------

	/** Never moves. A stationary target, obstacle or damage victim. */
	public static TestNPC inert(double x, double y, double z) {
		return new TestNPC(x, y, z, Behavior.INERT);
	}

	/** Wears the given genome's body, so a staged scene (the sprite catalog's
	 *  reference occupants) shows a real procedural creature rather than the
	 *  genome-less plain dot. */
	public TestNPC withGenome(net.hedinger.prototype.entities.Genome g) {
		applyGenome(g);
		return this;
	}

	/** Wanders randomly. */
	public static TestNPC roamer(double x, double y, double z) {
		return new TestNPC(x, y, z, Behavior.ROAM);
	}

	/** Chases the closest NPC it can perceive. */
	public static TestNPC chaser(double x, double y, double z) {
		TestNPC t = new TestNPC(x, y, z, Behavior.CHASE);
		t.speed = 0.03;
		return t;
	}

	/** Inert until it hears a Sound, then roams. Tests the hear() channel. */
	public static TestNPC listener(double x, double y, double z) {
		return new TestNPC(x, y, z, Behavior.LISTEN);
	}

	/**
	 * A courier: it walks to the nearest {@link Item} it can perceive, grabs it,
	 * then hauls it to a remembered drop-off coordinate and sets it down. Unlike
	 * the mind's reactive turn/throttle actuators, this uses the engine's
	 * move-to-target machinery -- it stores the destination in {@code (tX, tY)}
	 * and {@link #chase} steers toward it -- so it demonstrates remembered-goal
	 * navigation plus carrying.
	 */
	public static TestNPC hauler(double x, double y, double z,
			double pickX, double pickY, double destX, double destY) {
		TestNPC t = new TestNPC(x, y, z, Behavior.HAUL);
		t.haulPickX = pickX; // where to go to find the item to fetch
		t.haulPickY = pickY;
		t.haulDestX = destX;
		t.haulDestY = destY;
		t.haulHomeX = x; // where it started, and where it returns after dropping
		t.haulHomeY = y;
		t.size = 12; // big enough to grab a standard crate
		t.speed = 0.05;
		t.turn = 10; // gentle, wide turns
		t.LOS_FOV = Math.PI * 2;
		t.LOS_RANGE = 24;
		t.SEARCH_FREQ = net.hedinger.prototype.engine.Scan.FAST;
		return t;
	}

	/**
	 * Walks in a straight line along the given heading (radians; 0 = +x).
	 * Blocked moves are cancelled by the engine, so a mover halts at walls,
	 * closed doors, etc. -- ideal for probing passability.
	 */
	public static TestNPC mover(double x, double y, double z, double heading) {
		TestNPC t = new TestNPC(x, y, z, Behavior.MOVE);
		t.D = heading;
		return t;
	}

	/**
	 * A herbivore: each tick it eats vegetation from the tile underfoot, and
	 * wanders on once that patch thins -- so grazing pressure spreads and bare
	 * patches appear. {@link #totalIntake()} reports how much it has eaten.
	 */
	public static TestNPC grazer(double x, double y, double z) {
		TestNPC t = new TestNPC(x, y, z, Behavior.GRAZE);
		t.speed = 0.02;
		return t;
	}

	/**
	 * A grazer that carries a {@link Genome} purely for its <em>body</em>: it
	 * renders as the genome's procedural organism (and colours/sizes/flies to
	 * match) but keeps the plain, non-metabolic graze-and-wander behaviour, so a
	 * herd of these stays alive indefinitely while looking like distinct species.
	 * The genome drives no decisions here — reproduction/energy stay off.
	 */
	public static TestNPC grazer(double x, double y, double z, Genome g) {
		TestNPC t = new TestNPC(x, y, z, Behavior.GRAZE);
		t.genome = g;
		t.size = (int) Math.round(g.size);
		t.speed = g.speed > 0 ? g.speed : 0.02;
		t.turn = g.turnRate;
		t.flying = g.flying;
		t.col = g.toColor();
		return t;
	}

	/**
	 * A metabolic herbivore that evolves: it grazes for energy, burns it each
	 * tick, starves at zero, and buds a mutated child once well-fed. Offspring
	 * inherit a mutated copy of its {@link Genome}, so a fed population grows and
	 * drifts. The whole energy/reproduction loop in one fixture.
	 */
	public static TestNPC breeder(double x, double y, double z, net.hedinger.prototype.entities.Genome g) {
		TestNPC t = new TestNPC(x, y, z, Behavior.BREEDER);
		configureGenomeBody(t, g);
		return t;
	}

	/**
	 * A metabolic predator that hunts, eats, evolves and starves: it chases the
	 * nearest smaller creature, bites it for energy, buds a mutated child when
	 * well-fed, and dies if it cannot catch enough. Bigger and faster than the
	 * prey (so it can catch and out-mass them), with wide, frequent perception.
	 */
	public static TestNPC predator(double x, double y, double z, net.hedinger.prototype.entities.Genome g) {
		TestNPC t = new TestNPC(x, y, z, Behavior.PREDATOR);
		configureGenomeBody(t, g); // size-scaled reserve, burn, and repro thresholds
		t.LOS_FOV = Math.PI * 2;
		t.LOS_RANGE = Math.max(g.losRange, 12);
		t.SEARCH_FREQ = net.hedinger.prototype.engine.Scan.FAST;
		t.turn = 8;
		return t;
	}

	/**
	 * A breeder that nests: as it forages it is like any breeder, but when it is
	 * ready to reproduce it homes up the pheromone gradient to its nest, lays a
	 * strong pheromone blob, and births the child there. The nest is not an
	 * object -- it is the emergent pheromone peak the lineage keeps reinforcing,
	 * so descendants cluster into a colony.
	 */
	public static TestNPC nester(double x, double y, double z, net.hedinger.prototype.entities.Genome g) {
		TestNPC t = new TestNPC(x, y, z, Behavior.NEST);
		configureGenomeBody(t, g);
		t.reproThreshold = 3.0; // bank a buffer to cover the trip home
		return t;
	}

	/**
	 * A metabolic herbivore that breeds <em>sexually</em>: it grazes for energy
	 * like a breeder, but instead of budding it seeks a genome-compatible partner
	 * and produces a crossover child of the two. No partner (or only dissimilar
	 * ones) means no offspring -- the defining difference from the asexual
	 * {@link #breeder}. Perception is myopic, so partners must be close to pair.
	 */
	public static TestNPC mater(double x, double y, double z, net.hedinger.prototype.entities.Genome g) {
		TestNPC t = new TestNPC(x, y, z, Behavior.MATER);
		configureGenomeBody(t, g);
		// Omnidirectional, frequent perception so pairing is reliable -- this
		// isolates the reproduction mechanic from the facing/FOV perception gate
		// (the same move GenomePredatorHuntsPrey makes for its predator).
		t.LOS_FOV = Math.PI * 2;
		t.LOS_RANGE = Math.max(g.losRange, 3);
		t.SEARCH_FREQ = net.hedinger.prototype.engine.Scan.FAST;
		return t;
	}

	/**
	 * A body driven by a pluggable {@link Mind}: each tick it fills the
	 * {@link AgentIO} sensor vector from what it perceives, lets the mind write the
	 * actuator vector, and applies that as movement/actions. The mind can be an
	 * LGP brain, a hand-written controller, or nothing -- the body is identical, so
	 * this is the seam where the decision method is swapped. Perception is
	 * omnidirectional here so the mechanic isn't masked by the facing gate.
	 */
	public static TestNPC minded(double x, double y, double z, Genome g, Mind mind) {
		TestNPC t = new TestNPC(x, y, z, Behavior.MINDED);
		// The one expression path, shared with every genome body: juvenile growth,
		// size-scaled energy books, clade stride and the expressed-size invariant.
		// A minded body used to be built here by hand — full-grown, with a flat
		// glycogen store and the default repro thresholds — so a founder (built through
		// configureGenomeBody) and its own child (built here) were economically
		// different animals. Routing both through configureGenomeBody makes a
		// lineage consistent with itself.
		configureGenomeBody(t, g);
		mindedPerception(t, g);
		t.mind = mind;
		t.seedInstinct(); // a born-in foraging drive the mind can override
		return t;
	}

	/** The omnidirectional, frequent perception every minded body shares — set
	 *  apart from {@link #configureGenomeBody} so the scripted fixtures keep their
	 *  own facing-gated senses. */
	private static void mindedPerception(TestNPC t, Genome g) {
		t.LOS_FOV = Math.PI * 2; // omnidirectional, like the other genome bodies
		t.LOS_RANGE = Math.max(g.losRange, 3);
		t.SEARCH_FREQ = net.hedinger.prototype.engine.Scan.FAST;
	}

	/** A minded body whose mind is the genome's own evolvable {@link Brain} (an
	 * {@link LgpMind}), so it is inherited on reproduction; an inert mind if the
	 * genome carries no brain. */
	public static TestNPC minded(double x, double y, double z, Genome g) {
		return minded(x, y, z, g, mindOf(g));
	}

	/** A metabolic brained forager: runs its genome's brain, grazes and burns
	 * energy, and buds mutated offspring that inherit (a crossed/mutated copy of)
	 * the brain -- so the mind itself evolves. Now just a minded body: the energy
	 * economy it used to set by hand (metabolic, a flat unit glycogen) is exactly what
	 * the shared expression already gives every genome body, so there is nothing
	 * left to add. Offspring endowment still overrides glycogen in {@link #endow}. */
	public static TestNPC brainedBreeder(double x, double y, double z, Genome g) {
		return minded(x, y, z, g, mindOf(g));
	}

	/**
	 * A full ecosystem citizen driven by its genome's evolvable {@link Brain}: same
	 * size-scaled energy economy as the hardcoded breeders/predators (born fed,
	 * burns to live, breeds when full, starves when it can't feed), but every
	 * decision — where to go, what to eat, whom to hunt or flee or mate — comes from
	 * the mind reading the {@link AgentIO} vector, not a hardcoded rule. Its role is
	 * not fixed: a big-bodied one that learns to chase is a predator, a grazer is
	 * prey, and offspring inherit the mutated brain, so the behaviour evolves. Used
	 * to seed the parallel minded cohort that competes against the scripted species.
	 */
	/**
	 * A minded scavenger: the same brain, body and forage intent as any other
	 * minded creature, with a clade that makes carrion its food. Nothing about its
	 * mind is scavenger-specific — it forages, and forage means carcasses. Whether
	 * a lineage actually makes a living that way is left to selection, which is the
	 * same bargain the rest of the minded cohort is on.
	 */
	public static TestNPC mindedScavenger(double x, double y, double z, Genome g) {
		return mindedOfClade(x, y, z, g, Genome.Clade.SCAVENGER);
	}

	/**
	 * A minded body of a named clade. The clade is written into a private copy of
	 * the genome BEFORE the body is expressed, so expression sees the true clade
	 * and derives its stride and its size invariant from it — a scavenger ranges
	 * fast, a hunter is floored large, a parasite capped small, and every one of
	 * those is a property the body's whole lineage keeps because it comes from the
	 * clade at build time rather than being stamped onto one founder afterward.
	 *
	 * <p>The copy matters for the same reason it always did: founder pools are
	 * shared arrays, so writing a clade into the instance handed in would quietly
	 * re-flavour creatures nobody was building.
	 */
	private static TestNPC mindedOfClade(double x, double y, double z, Genome g,
			Genome.Clade clade) {
		Genome own = g.copy();
		own.clade = clade;
		return mindedForager(x, y, z, own);
	}

	/**
	 * A minded parasite: the same brains and forage intent as the rest of the
	 * cohort, with a clade that makes a bigger living body its food. Its forage
	 * channel points at the nearest host, the shared attach machinery latches it
	 * on when it arrives (the starter mind holds {@code A_ATTACH} through the
	 * forage walk), and the drain itself is a body reflex — riding while hungry
	 * IS eating. Kept small: a parasite must be smaller than its host to latch
	 * at all, and small is what lets it cling too tight to buck off easily.
	 */
	/**
	 * A minded hunter: the same brains and forage intent as the rest of the
	 * cohort, with a clade that makes a smaller living body its food. Its forage
	 * channel points at the nearest thing it could bring down, and arriving there
	 * bites rather than grazes — so a starter forager brain is already a working
	 * hunting policy, which is the same trick the scavenger and the parasite are
	 * built on.
	 *
	 * <p>The genome is copied before the clade is written, for the reason
	 * {@link #mindedScavenger} gives: founder pools are shared arrays and several
	 * bodies are drawn from one instance.
	 */
	public static TestNPC mindedPredator(double x, double y, double z, Genome g) {
		// No size floor: a hunter is whatever size its genome says, and how small
		// a hunting lineage can live is evolution's to find out -- a small hunter
		// simply has a small menu (see preyCeiling).
		return mindedOfClade(x, y, z, g, Genome.Clade.PREDATOR);
	}

	public static TestNPC mindedParasite(double x, double y, double z, Genome g) {
		// The size cap is likewise an expression invariant now: the body stays
		// smaller than its hosts every generation, not just at founding.
		return mindedOfClade(x, y, z, g, Genome.Clade.PARASITE);
	}

	/**
	 * The biggest body a parasite lineage can grow, <em>in pixels</em> — the
	 * unit of the genome's size and of {@link #getPixelSize()}, NOT of
	 * {@link #getSize()}, which is that radius in tiles (a 48th of it). Staying
	 * well under every plausible host is what makes the latch (host must be
	 * bigger) and the tight grip (smaller rider clings harder) reliably true of
	 * the niche.
	 *
	 * <p>The name says PIXELS because the two units are a genuine trap: read as
	 * tiles, this constant is larger than any body in the world, and everything
	 * gated on it silently answers "no" forever. That is exactly how the
	 * steward's reseeding floor died — see
	 * {@code WorldSteward.hostPresent()}.
	 */
	@Unit("px radius")
	public static final int PARASITE_MAX_SIZE_PX = 5;

	/**
	 * A parasite's thirst clock, as a share of {@link NPC#THIRST_PERIOD}. Four
	 * and a half days is an animal's pace; a body five pixels across holds
	 * almost no water and dries out in about one, so a bit over a fifth of the
	 * reference.
	 *
	 * <p>It costs a parasite nothing while it is riding, because what it drinks
	 * is mostly water -- see {@link #drinksWithoutWater()}. The short clock is
	 * what a parasite BETWEEN hosts lives under, and it is meant to be the
	 * thing that makes finding the next one urgent rather than optional.
	 *
	 * <p>Here rather than on the niche card because an enum's constants are
	 * built before its static fields, so the card cannot name a figure declared
	 * beside it -- the same reason {@link #PARASITE_MAX_SIZE_PX} lives here.
	 */
	@Unit("of THIRST_PERIOD")
	public static final double PARASITE_THIRST_FACTOR = 1.0 / 4.5;

	@Override
	protected void run_extended() {
		super.run_extended(); // the four books first (needs, regen, health)
		if (niche().drains() && !isDead()) {
			parasiteFeed();
		}
	}

	/**
	 * The parasite's living, as a body reflex rather than a decision: riding a
	 * host while hungry IS eating. Every {@link #PARA_BITE_PERIOD} ticks it
	 * takes {@link #PARA_BITE} health off the host and digests the share of the
	 * body that health represented — the same meat arithmetic as a hunter's
	 * bite, so a bigger host is a richer ride. A host that dies under it is let
	 * go of: a parasite drinks lives, not corpses (the carrion niche is the
	 * scavenger's).
	 *
	 * <p><b>It takes only what it has room for.</b> Grazing has always bounded
	 * its mouthful by {@link #gutRoom()}; this did not, and the {@code hunger
	 * <= 0} guard could only stop a gut that was EXACTLY full, which the mint
	 * reopens a sliver of every tick. So a sated parasite went on taking a whole
	 * point of its host every period, and {@link #feed} clamped away everything
	 * that would not fit — flesh off a living animal that reached no gut and no
	 * ground. Measured on a well-fed host: 44.4 energy drunk, 14.2 banked, the
	 * rest destroyed, and the host dead in 3700 ticks against a mend rate five
	 * times slower than the drain. Bounded, the drain paces itself to what the
	 * parasite can actually digest, and the ride becomes the tax its host pays
	 * — in glycogen if it can afford to mend, in health if it cannot.
	 */
	/**
	 * A hunter keeps half its sight in the dark: it hunts by scent and sound as
	 * well as by eye, so in pitch black it still finds quarry within half its
	 * sight gene, and in a light where its eye keeps more than half the eye
	 * wins. Every other clade keeps the light's rule.
	 *
	 * <p>The dark was a refuge only from the hunter. A grazer's forage scan
	 * reads its whole sight gene in any light, and fungus grows unlit, so the
	 * herd fed in the dark; the hunter's prey scan read the light-dimmed range,
	 * and in no light that is none. On the live world the herd moved below the
	 * surface -- 1,023 of 1,028, at a median light of 0.00 -- where a hunter
	 * standing beside a grazer did not see it, and the hunters starved on the
	 * surface beside the last five grazers.
	 */
	@Override
	protected double darkSight() {
		return niche().hunts() ? HUNTER_DARK_SIGHT : 0;
	}

	/** See {@link #darkSight}. */
	@Unit("of the sight gene")
	public static double HUNTER_DARK_SIGHT = 0.5;

	/**
	 * A parasite dries out in about a day; everything else keeps an animal's
	 * four and a half. See {@link Niche#PARASITE_THIRST_FACTOR}.
	 */
	@Override
	protected double thirstPeriod() {
		return THIRST_PERIOD * niche().thirstFactor();
	}

	/**
	 * A parasite on a living host is drinking, and what it drinks is mostly
	 * water — so while it is riding, thirst is not one of its problems. Off a
	 * host it is on the same footing as anything else and has to find a shore,
	 * which on a one-day clock is a real deadline rather than a background
	 * need. That is the whole shape of the niche: attached is comfortable,
	 * between hosts is urgent.
	 *
	 * <p>Deliberately "is riding", not "is drinking this tick". A sated
	 * parasite that is between bites is still sitting on the supply; making
	 * hydration wait on the bite cadence would dry it out on a full stomach.
	 */
	@Override
	protected boolean drinksWithoutWater() {
		return niche().drains() && getAttachTarget() instanceof NPC h
				&& !h.isDead() && !h.isRemoved() && !isGrabbed();
	}

	/** Ticks this body waits between drinks: its lineage's {@link Genome#drainRate}
	 *  turned into a cadence, since health is whole points and a bite cannot be a
	 *  fraction of one. A body without a genome drinks at the reference pace. */
	private int bitePeriod() {
		double rate = genome != null ? genome.drainRate : PARA_BITE / (double) PARA_BITE_PERIOD;
		return Math.max(1, (int) Math.round(PARA_BITE / Math.max(1e-9, rate)));
	}

	private void parasiteFeed() {
		net.hedinger.prototype.engine.Entity mount = getAttachTarget();
		if (!(mount instanceof NPC h) || isGrabbed()) {
			return; // not riding (or held captive, which is not riding)
		}
		if (h.isDead() || h.isRemoved()) {
			detach();
			return;
		}
		if (hunger <= 0 || !canExert() || age % bitePeriod() != 0) {
			return;
		}
		if (isMinded() && !appetiteOpen()) {
			return; // between meals: riding, not drinking
		}
		// What one point of this host is worth once it is across the gut wall,
		// which is the currency the room is measured in.
		double perPoint = LEAN_DENSITY * h.leanMass() * PARASITE_ASSIMILATION / FULL_BODY_HEALTH;
		int room = perPoint <= 0 ? PARA_BITE : (int) Math.floor(gutRoom() / perPoint);
		int consumed = Math.max(0, Math.min(Math.min(PARA_BITE, room), h.getHealth()));
		if (consumed <= 0) {
			return; // full: riding, not drinking
		}
		double share = h.drainFlesh(consumed / (double) FULL_BODY_HEALTH); // off the living ledger
		// Charged for what was actually taken, not for what a bite nominally is:
		// the two were separate numbers, so a bite clamped by the host's last
		// point of health still billed the whole of it.
		h.damage(consumed, "parasites");
		// At the one price of mass: the host mends what was drunk at the same
		// price, so the pair can never mint energy between them.
		ingest(LEAN_DENSITY * h.leanMass() * share, PARASITE_ASSIMILATION);
		setAction("eating", true);
	}

	public static TestNPC mindedForager(double x, double y, double z, Genome g) {
		return minded(x, y, z, g, mindOf(g));
	}

	/** True if this body's decisions come from a pluggable {@link Mind} (the hybrid
	 *  minded cohort) rather than a hardcoded eco behaviour -- used to mark them
	 *  apart in the viewer and count them in the census. */
	public boolean isMinded() {
		return behavior == Behavior.MINDED;
	}

	/** This body's LGP mind, if it runs one (the minded cohort) -- for the mind
	 *  inspector; null for a hardcoded behaviour or an inert/brain-less mind. */
	public LgpMind lgpMind() {
		return mind instanceof LgpMind lm ? lm : null;
	}

	/** A copy of the last-tick sensor vector the BODY sensed, retired direction
	 *  slots included: what it steers by. The mind saw {@link #mindSnapshot}. */
	public double[] sensorSnapshot() {
		return sensors.clone();
	}

	/** A copy of how each act went last tick ({@link #actStatus}). */
	public double[] actStatusSnapshot() {
		return actStatus.clone();
	}

	/** A copy of the last-tick sensor vector the mind saw (mind inspector): the
	 *  body's, with the retired slots read as 0. */
	public double[] mindSnapshot() {
		double[] m = sensors.clone();
		AgentIO.blankRetired(m);
		return m;
	}

	/** The sensor vector to hand the mind this tick: {@link #sensors} with the
	 *  retired slots blanked. A mind sees distance to things, not direction. */
	private double[] mindView() {
		System.arraycopy(sensors, 0, mindSensors, 0, sensors.length);
		AgentIO.blankRetired(mindSensors);
		return mindSensors;
	}

	/** A copy of the last-tick actuator vector the mind wrote (mind inspector). */
	public double[] actuatorSnapshot() {
		return actuators.clone();
	}

	private static final Mind INERT_MIND = new Mind() {
		@Override
		public void think(double[] sensors, double[] actuators) {
		}
	};

	private static Mind mindOf(Genome g) {
		// One body, one substrate, behind one seam: an MLP network if the genome
		// carries one, else the LGP program, else nothing. The two decision methods
		// are interchangeable here — the body senses and acts the same either way.
		if (g.mlp != null) {
			return new MlpMind(g.mlp);
		}
		return g.brain != null ? new LgpMind(g.brain) : INERT_MIND;
	}

	/** This body's niche — the ecosystem card for its clade (diet, stride, size
	 *  invariant, prey reach). The one place a body asks what its clade does,
	 *  rather than testing the clade in a dozen branches. */
	Niche niche() {
		return Niche.of(clade);
	}

	/** The niche of another body, for the rules that read a neighbour's clade
	 *  (what is quarry, what a parasite may ride). Non-{@link TestNPC} bodies
	 *  (the drone) have no niche; they are never food and never a host. */
	private static Niche nicheOf(NPC n) {
		return n instanceof TestNPC t ? Niche.of(t.clade) : null;
	}

	private static void configureGenomeBody(TestNPC t, net.hedinger.prototype.entities.Genome g) {
		t.genome = g;
		adoptClade(t, g); // heredity carries clade in the genome; the body follows it
		// Born a juvenile and grow into the clade's expressed body (see
		// NPC.beginGrowth). The expressed size is the genome's size gene bounded by
		// what this clade can physically be — a cap or a floor imposed here, at
		// every birth, so the invariant holds for the whole lineage and not just
		// the founder whose genome was once clamped.
		double adult = Niche.of(g.clade).expressedSize(g.size);
		// No parents to decide, so a founder is born at what its own lineage would
		// give. A child's start is overwritten in spawnOffspring by what ITS
		// parents chose, which is the only place the decision is actually made.
		t.beginGrowth(adult, g.birthSize);
		// A body takes ROT_SPAN childhoods to rot away: the corpse span is read
		// off the childhood, the same two growth constants rather than a
		// separate figure that could drift out of step. Both are linear in adult
		// size and so linear in mass, which is the scaling that matters -- a big
		// animal leaves a big body, lying there for a big scavenger's window.
		// Measured from the body it will grow INTO, so a creature that dies young
		// still leaves the corpse its species leaves. Nothing may stamp over this
		// afterwards: three callers used to, with a flat 90 ticks, and because a
		// child copied its parent's span rather than reading its own body, that 90
		// spread from the steward's reseeds to the entire living population. Every
		// carcass in the world lasted 2.6 seconds whatever it weighed.
		t.deathspan = NPC.rotTicks(adult);
		// Speed is the genome's, scaled by what the clade does with it — a ranging
		// factor derived here so a lineage keeps it, not a founder-only stamp.
		t.speed = g.speed * Niche.of(g.clade).strideFactor();
		t.turn = g.turnRate;
		t.metabolic = true;
		// Energy scales are all derived from body size (see NPC's size-scaled model):
		// born comfortably fed, and reproduction gated on filling a big fraction of
		// the (size-scaled) glycogen so a bigger creature must eat more before it breeds.
		// glycogenCapacity() is anchored on the adult body, so these are unchanged by
		// the creature being born a juvenile — growth is physical, not economic.
		t.glycogen = FOUNDER_FRACTION * t.glycogenCapacity();
		// The reproductive strategy is the lineage's own now (see Genome life
		// history), not one number shared by the whole world: how full glycogen it
		// breeds off and how much it spends per child are genes, so r- and
		// K-strategists can both evolve. Birth conserves energy, so whatever a
		// lineage picks, the books still balance.
		t.reproThreshold = g.reproFraction * t.glycogenCapacity();
		t.col = g.toColor();
	}

	/** The forage-intent value seeded into a newborn's steering by its
	 *  {@link Genome#instinct} — a magnitude squarely inside the SEEK_FORAGE band,
	 *  so the born instinct is "look for food". */
	static final double INSTINCT_FORAGE = 0.1;

	/** Seeds a minded newborn's actuators from its instinct gene, so a body with a
	 *  born-in foraging drive starts seeking food before its mind decides anything.
	 *  The brain overrides via the actuators' normal persistence the moment it
	 *  writes, so an evolved mind is untouched and only a silent (random or blank)
	 *  one keeps the instinct. Zero instinct seeds nothing — a default genome's
	 *  body starts with the blank actuator vector it always had. */
	private void seedInstinct() {
		if (genome != null && genome.instinct > 0) {
			actuators[AgentIO.A_SEEK] = INSTINCT_FORAGE;
			actuators[AgentIO.A_THROTTLE] = genome.instinct;
		}
	}

	/**
	 * Behaviour driven entirely by its {@link Genome}: each tick it reacts to
	 * the most salient perceived neighbour (attack/mate/affiliate -> chase,
	 * flee -> flee, nothing -> roam). Sources its body stats from the genome
	 * and colours its dot by the genome's markers, so similarity is visible.
	 */
	public static TestNPC genomeDriven(double x, double y, double z, net.hedinger.prototype.entities.Genome g) {
		TestNPC t = new TestNPC(x, y, z, Behavior.GENOME);
		t.genome = g;
		adoptClade(t, g);
		t.size = (int) Math.round(g.size);
		t.speed = g.speed;
		t.turn = g.turnRate;
		t.LOS_RANGE = g.losRange;
		t.LOS_FOV = g.losFov;
		t.col = g.toColor();
		return t;
	}

	// ---- fluent lifecycle knobs ---------------------------------------------

	public TestNPC withHealth(int h) {
		health = h;
		return this;
	}

	public TestNPC withLifespan(int ticks) {
		lifespan = ticks;
		return this;
	}

	public TestNPC withDeathspan(int ticks) {
		deathspan = ticks;
		return this;
	}

	public TestNPC withSpeed(double s) {
		speed = s;
		return this;
	}

	/** Points the body along a heading in radians (0 = east). The {@code mover}
	 *  fixture takes one up front; this lets the other fixtures — a minded body in
	 *  particular — start out facing a chosen way without a mind having to turn. */
	public TestNPC withHeading(double radians) {
		D = radians;
		return this;
	}

	/** Sets this body's clade — what it can turn into energy, who it can breed
 *  with, and what it looks like. Writes through to the genome, which is the
 *  source of truth. */
	// --- parasitism ---------------------------------------------------------
	/** Ticks between a riding parasite's bites of its host, for the REFERENCE
	 *  lineage: the pace itself is {@link Genome#drainRate}, and this is the
	 *  value that gene is born carrying. */
	@Unit("ticks")
	public static final int PARA_BITE_PERIOD = NPC.days(0.125); // one point every three hours: slower than the host mends (one every two)
	/** How much of a mouthful of living host a rider keeps. Flesh off a
	 *  carcass assimilates at {@link NPC#FLESH_ASSIMILATION}; a blood meal is
	 *  thinner -- drawn off a living body a point at a time, most of it is
	 *  water the rider passes straight back onto the ground as fertility. A
	 *  rider used to bank the full carcass value of every point it drank, and
	 *  with a body a fifth the size of its host's that was a lifetime of food
	 *  in every bite: a parasite that could neither be hunted nor scavenged,
	 *  fed for weeks by one bite, bred on a small body's short clock and
	 *  filled the guild to its ceiling in every long run. The pace is the
	 *  gene's; the thinness is the world's. */
	@Unit("of a mouthful")
	public static final double PARASITE_ASSIMILATION = 0.4;
	/** Health a parasite's bite takes off the host — a slow drain, not an
	 *  attack: minutes to matter, so the host has every chance to buck it off
	 *  or simply outlive it. The meal is the same meat arithmetic as a
	 *  hunter's bite, so a bigger host is a richer ride. */
	@Unit("hp per bite")
	public static final int PARA_BITE = 1;
	/** How far (tiles) a parasite senses warm bodies to ride — scent-like,
	 *  through cover, the way carrion is smelled rather than seen. */
	@Unit("tiles")
	public static final double HOST_SENSE_R = 12.0;

	public TestNPC withClade(Genome.Clade d) {
		clade = d;
		if (genome != null) {
			// Genome.Clade IS net.hedinger.prototype.entities.Genome.Clade — the body
			// and the genome name the same enum — so the clade writes straight
			// through. This used to be a four-way map from the type to itself.
			genome.clade = d;
		}
		return this;
	}

	/** Reads the clade the genome carries onto the body. The genome is the source:
	 *  it is what heredity copies and what the body plan is drawn from. */
	private static void adoptClade(TestNPC t, net.hedinger.prototype.entities.Genome g) {
		t.clade = g.clade;
	}

	/** Sets the body radius; gates grabbing and the carry offset. */
	public TestNPC withSize(int s) {
		size = s;
		return this;
	}

	/** Whether this body is in contact with another — a test seam onto
	 *  {@code NPC.canTouch}, which nothing in the running world calls across a
	 *  floor because perception is filtered to one level before it gets there.
	 *  A rule no live path exercises is a rule only a scenario can hold. */
	public boolean touches(net.hedinger.prototype.engine.Entity e) {
		return canTouch(e);
	}

	/** Tints the body (purely cosmetic; the snapshot carries it as the entity rgb). */
	public TestNPC withColor(java.awt.Color c) {
		col = c;
		return this;
	}

	/** Marks this NPC as flying: it hovers over holes instead of falling. */
	public TestNPC withFlying() {
		flying = true;
		return this;
	}

	/** Starts this body at the given hydration — the complement of the thirst
	 *  need (tests: make it thirsty). */
	public TestNPC withHydration(double h) {
		thirst = 1.0 - Math.max(0, Math.min(1, h));
		return this;
	}

	/** Starts this body at the given hunger, 0 sated .. 1 starving (tests), and
	 *  feeding: it eats until full before its greed's line next applies, the way
	 *  every body starts out. */
	public TestNPC withHunger(double h) {
		hunger = Math.max(0, Math.min(1, h));
		feeding = true;
		return this;
	}

	/** Holds this body's hunger where a test wants it, leaving whether it is
	 *  feeding to its own greed ({@link #withHunger} starts it feeding). */
	TestNPC holdHunger(double h) {
		hunger = Math.max(0, Math.min(1, h));
		return this;
	}

	/** Sets the starting energy (for metabolic fixtures like the breeder/mater). */
	/** Starts this body growing toward {@code adult} (see {@link #beginGrowth})
	 *  — scaffolding for scenario bodies built outside the genome factories. */
	public TestNPC withGrowth(double adult) {
		beginGrowth(adult);
		return this;
	}

	/** Snaps this body to its adult size — a fixture convenience for the many
	 *  scenarios that test a mechanic (grabbing, hunting, riding) on a grown body
	 *  and do not want to tick a juvenile up first. Every genome body is now born a
	 *  juvenile through the one expression path, so a test that needs an adult says
	 *  so here rather than relying on a builder that happened to skip growth. */
	public TestNPC grown() {
		finishGrowth();
		return this;
	}

	public TestNPC withGlycogen(double e) {
		glycogen = e;
		return this;
	}

	/** Carrying this much fat, in body-mass units (clamped to what the body
	 *  can hold). */
	public TestNPC withFat(double mass) {
		fat = Math.max(0, Math.min(fatCap(), mass));
		return this;
	}

	/** As fat as the body can carry: a body that has lived well. */
	public TestNPC fattened() {
		return withFat(fatCap());
	}

	/** Generation depth: 0 for a creature the world (or steward) spawned, and one
	 *  more than its parent for any creature born in-world by reproduction — so a
	 *  lineage's age in births is visible at a glance (useful for debugging
	 *  evolution). */
	public int generation() {
		return generation;
	}

	/** Sets the generation (used when a birth stamps a child as parent + 1). */
	public TestNPC withGeneration(int g) {
		generation = g;
		return this;
	}

	/** True for a creature a person placed by hand (a genome injected from the
	 *  viewer) rather than one the {@link net.hedinger.prototype.sim.WorldSteward}
	 *  seeded. The steward's population ceiling leaves these alone -- see
	 *  {@link #withHandPlaced()}. */
	public boolean isHandPlaced() {
		return handPlaced;
	}

	/**
	 * Marks this creature as deliberately placed by a person, which exempts it
	 * from the steward's population cull.
	 *
	 * <p>The steward holds the minded cohort under a ceiling by silently deleting
	 * surplus members ({@code Entity.remove()} -- age -1 <em>and</em> removal in
	 * the same breath, so the body blinks out with no corpse). A hand-placed
	 * creature that landed in a world already at the ceiling was therefore liable
	 * to vanish within a second or two of being dropped, healthy and well-fed,
	 * which read as "I tap the ground and it disappears". Exempting it makes an
	 * injection <em>displace</em> one of the steward's own creatures instead of
	 * being displaced by them -- the cohort stays just as bounded, because the
	 * founder still counts toward the ceiling and its offspring are ordinary
	 * cullable citizens.
	 */
	public TestNPC withHandPlaced() {
		handPlaced = true;
		return this;
	}

	/** Holds off reproduction for this many ticks — lets a scenario keep a well-fed
	 *  predator sated for a whole window instead of letting it immediately breed the
	 *  surplus away and drop back to hungry. */
	public TestNPC withReproCooldown(int ticks) {
		reproCooldown = ticks;
		return this;
	}

	/** Makes this body metabolic (burns energy, can starve) — lets a scenario put a
	 *  hand-driven mind on an energy-bearing body to exercise the hunger/movement
	 *  economy without the full breeder lifecycle. */
	/** This body's expressed top speed (tiles/tick) — the genome's speed gene
	 *  after the clade's stride factor, for scenarios that assert expression. */
	public double bodySpeed() {
		return speed;
	}

	public TestNPC withMetabolic() {
		metabolic = true;
		return this;
	}

	/** Turns the energy economy OFF for a fixture that measures behaviour rather
	 *  than survival — a body that neither burns nor starves, so a probe can hold
	 *  it at a fixed hunger and read what its mind does without glycogen moving
	 *  under the measurement. Every genome body is metabolic by default now (the
	 *  living world's bodies all are), so a test that wants a bench specimen says
	 *  so here. */
	public TestNPC withoutMetabolism() {
		metabolic = false;
		return this;
	}

	/**
	 * Eco-only: makes a herbivore predator-aware. Each tick it bolts from any
	 * predator inside {@link #THREAT_R} (overriding grazing), and when its patch
	 * thins it drifts toward nearby kin instead of wandering at random, so a herd
	 * loosely coheres and scatters. Off by default, so the plain {@link #breeder}
	 * the scenarios use — and the deterministic stream — are unchanged. Inherited
	 * by offspring, so a vigilant lineage stays vigilant.
	 */
	public TestNPC withHerding() {
		vigilant = true;
		return this;
	}

	/** Gives this fixture a standing order to press buttons: it carries the
	 *  deliberate interact intent every tick, so an intent-driven switch answers
	 *  it -- the scripted stand-in for a mind writing {@code A_INTERACT}. */
	public TestNPC withInteract() {
		alwaysInteract = true;
		return this;
	}

	/** True once this NPC has heard any Sound. */
	public boolean hasHeard() {
		return heard;
	}

	// ---- behaviour -----------------------------------------------------------

	@Override
	protected void think() {
		if (actionHold > 0) {
			actionHold--; // a latched act lapses; think() runs exactly once per tick
		}
		// Scripted bodies press buttons only under a standing order; a minded
		// body overwrites this from its A_INTERACT actuator in actFrom.
		interactIntent = alwaysInteract;
		// If whoever was carrying us is dead or gone, we're free again -- a captive
		// isn't clamped to a corpse.
		if (getAttachTarget() != null && (getAttachTarget().isDead() || getAttachTarget().isRemoved())) {
			setGrabbed(false);
			detach();
		}
		// A grabbed captive can do only two things: struggle and communicate. A
		// voluntary rider (attached but not grabbed) is NOT frozen -- it keeps
		// grazing, attacking, breeding, and can let go, all while carried.
		if (isGrabbed()) {
			struggleWhileHeld();
			return;
		}
		switch (behavior) {
		case INERT:
			return;
		case ROAM:
			roam(speed, turn);
			return;
		case CHASE:
			prey = getTargets(prey, "", false);
			lockTarget(getClosestNPC(prey));
			chase(speed, turn);
			return;
		case LISTEN:
			if (!heard && lastHeardSound != null) {
				heard = true;
			}
			if (heard) {
				roam(speed, turn);
			}
			return;
		case MOVE:
			move(speed);
			return;
		case GENOME:
			thinkGenome();
			return;
		case GRAZE:
			if (thirstOverride()) {
				return;
			}
			thinkGraze();
			return;
		case BREEDER:
			if (thirstOverride()) {
				return;
			}
			thinkBreeder();
			return;
		case NEST:
			if (thirstOverride()) {
				return;
			}
			thinkNester();
			return;
		case MATER:
			if (thirstOverride()) {
				return;
			}
			thinkMater();
			return;
		case MINDED:
			thinkMinded(); // a minded body drinks by its own choices, not a script
			return;
		case HAUL:
			thinkHaul();
			return;
		case PREDATOR:
			if (thirstOverride()) {
				return;
			}
			thinkPredator();
			return;
		}
	}

	/** Thirst at which finding water outranks everything for an eco creature. */
	private static final double THIRST_DRIVE = 0.65;
	/** How far (tiles) a creature can know about a shore. Deliberately wider
	 *  than sight: animals remember water, they don't have to see it. */
	private static final int WATER_SENSE_R = 20;

	/**
	 * The scripted species' water drive: when thirst runs high, walking to the
	 * nearest shore in sense range outranks grazing, breeding and hunting — a
	 * genuinely parched body has no other business. At the water it simply
	 * stands and sips (drinking is a timed act by adjacency — see NPC's drink
	 * rate); the override releases once thirst falls back under the drive
	 * line. Out of sense range of any water it roams, which doubles as
	 * searching. Returns true when it ran this tick.
	 */
	private boolean thirstOverride() {
		if (!metabolic || thirst < THIRST_DRIVE) {
			return false;
		}
		setAction("thirst", false);
		if (nearWater()) {
			settleOnPatch(); // stay put and drink; drift off tile intersections
			return true;
		}
		double dir = waterDirection(WATER_SENSE_R);
		if (Double.isNaN(dir)) {
			roam(speed, turn); // no shore in known range: search
		} else {
			move(speed, dir);
		}
		return true;
	}

	/**
	 * How far the nearest reachable water is, in tiles WALKED rather than tiles
	 * crossed as the crow flies, or MAX_VALUE when none is within {@code r}.
	 *
	 * <p>Path length is the honest number for a body that has to walk there, and
	 * it is what stops the water sense lying about a lake on the other side of a
	 * ridge: straight-line it was two tiles away and the creature pressed the rock
	 * for as long as it stayed thirsty. O(1) — the world's water field did the
	 * walking once, at build time.
	 */
	private double waterDistance(int r) {
		int steps = getWorld().waterStepDistance(X, Y, Z, isFlying());
		return steps >= 0 && steps <= r ? steps : Double.MAX_VALUE;
	}

	/**
	 * Which way to go for water, or NaN when none is reachable within {@code r}.
	 *
	 * <p>Always one step along the world's flow field, never a bearing aimed at the
	 * water itself. Aiming at the water was tried and is worse on every count: even
	 * with an unobstructed tile route the straight line cuts corners, and clipping
	 * the corner of a rock is exactly the failure this is here to end. Measured on
	 * seed 42, steering at the water left creatures stuck on 8.2% of their thirsty
	 * ticks against 5.9% following the field, and bone dry four times as often.
	 */
	private double waterDirection(int r) {
		int steps = getWorld().waterStepDistance(X, Y, Z, isFlying());
		if (steps < 0 || steps > r) {
			return Double.NaN;
		}
		return getWorld().waterFlowDirection(X, Y, Z, isFlying());
	}

	/**
	 * A hunter whose drive tracks its hunger. Well-fed it merely patrols and takes
	 * prey that stumbles into reach; hungry it actively runs down the nearest
	 * smaller prey; starving it will even turn on smaller predators. It bites for a
	 * chunk of energy and buds a mutated child when well-fed, so a predator lineage
	 * evolves too. Metabolic: it starves if it cannot catch enough, which keeps
	 * predator numbers in check when prey are scarce. Spares its own kind unless
	 * starvation forces the issue.
	 */
	private void thinkPredator() {
		if (finishTheKill() > 0) {
			return; // standing over a body with meat on it: eating IS the act
		}
		if (unstickIfPinned(speed * PRED_CRUISE, true, false)) {
			tryReproduce(); // shaking loose from a pin; still breed if well-fed
			return;
		}

		// Appetite dictates the hunt (VITALS.md): hunger is the need for food,
		// distinct from the energy budget, so a hunter chases when its gut
		// asks — not when its glycogen has headroom. A sated hunter patrols and
		// takes only prey that blunders into reach; hungry it hunts in earnest;
		// only genuine starvation lifts the taboo on eating its own kind.
		boolean sated = hunger < PRED_HUNT_HUNGER;
		boolean starving = hunger >= STARVE_HUNGER;
		NPC prey = nearestPrey(LOS_RANGE, starving); // hunt as far as it can see
		double reach = prey == null ? 0
				: (getSize() + prey.getSize()) / 2.0 + ATTACK_REACH;
		// So nearly sated a kill would be thrown away: the gut has no room.
		boolean full = hunger <= PRED_FULL_HUNGER;
		if (prey != null && !full && distance(prey.getX(), prey.getY(), prey.getZ()) <= reach) {
			lockTarget(prey);
			setAction("attacking", true); // in reach: bite at any hunger short of full
			pinCount = 0; // biting in place is not a pin — hold off the give-up
			if (biteDue()) {
				lastBiteAt = age;
				wound(prey); // a bite wounds; the meal comes once the animal is dead
			}
		} else if (prey != null && !sated) {
			lockTarget(prey);
			setAction(starving ? "starving" : "hunting", false);
			chase(speed, turn);
		} else {
			// No prey, or well-fed and nothing in its mouth: patrol calmly. Label
			// it "sated" when it is deliberately letting visible prey be.
			setAction((sated && prey != null) ? "sated" : "prowling", false);
			roam(speed * PRED_CRUISE, turn);
		}
		tryReproduce();
	}

	/**
	 * How hard this hunter's bite lands on a given quarry. Against anything its own
	 * size or smaller it is the full {@link #PRED_DAMAGE} — unchanged from a plain
	 * same-weight kill. Against something bigger the bite is scaled down by the
	 * size ratio, so a hunter punching above its weight needs proportionally more
	 * bites and the kill drags out: it has to stay latched on far longer, burning
	 * energy and giving the quarry (or a rival) time to break it up.
	 *
	 * <p>Only the damage is scaled, never {@link #PRED_BITE_ENERGY} — more bites at
	 * the same energy each means a bigger animal is a bigger meal overall, which is
	 * what makes the slow kill worth starting.
	 */
	/**
	 * A sound arrives. Keeps where it came from and when, for the two hearing
	 * channels to report until {@link #EARSHOT_MEMORY} runs out.
	 *
	 * <p>Last one wins rather than loudest: the sound has already been filtered by
	 * earshot on the way here — anything that reached this body was loud enough to
	 * matter — and "the most recent thing that happened" is both the more useful
	 * fact and the one a creature could actually have.
	 */
	@Override
	public void hear(net.hedinger.prototype.entities.Sound sound) {
		super.hear(sound);
		if (sound == null) {
			return;
		}
		heardX = sound.getX();
		heardY = sound.getY();
		heardCode = sound.getCode();
		heardVoice = sound.getVoice();
		heardCall = sound.getCall();
		heardAt = getWorld() == null ? 0 : getWorld().getTick();
	}

	/** Whether a sound is still ringing, for the hearing channels and for tests. */
	public boolean hearsSomething() {
		if (heardAt == Long.MIN_VALUE || getWorld() == null) {
			return false;
		}
		return getWorld().getTick() - heardAt < EARSHOT_MEMORY;
	}

	/**
	 * How hard this hunter's bite lands on a given quarry: {@link #PRED_DAMAGE}
	 * scaled by the ratio of the two bodies, so a bite is as big as the mouth that
	 * makes it relative to the animal it lands on. Twice the quarry's size, twice
	 * the damage; two-thirds its size, two-thirds. Bites to kill therefore scale
	 * with the quarry's size in both directions -- above parity a hunter punches
	 * up and pays in time, below it a big hunter finishes a small animal in a few.
	 *
	 * <p>This used to be capped at parity: a bite never grew for smaller prey, only
	 * shrank for bigger. Health is 100 for every body whatever its size, so under
	 * that cap a 4px animal cost a 12px hunter the same ten bites as a 12px one
	 * and paid a third of the meat -- and the herd, selecting for the cheapest
	 * body, evolved to exactly 4px. Measured on the live world at 2.3M ticks: 386
	 * of 427 creatures at SIZE_MIN, hunters taking in a fifth to a half of what
	 * they burned, and no hunter ever reaching a second generation. Meal per bite
	 * is now flat for anything up to the hunter's own size ({@code 2.5 * mass *
	 * damage/100} -- the size cancels), which is what makes small prey worth
	 * catching at all.
	 *
	 * <p>At least one, and never more than a whole body's health.
	 */
	private int biteDamage(NPC prey) {
		double ratio = getSize() / Math.max(1e-6, prey.getSize());
		int dmg = (int) Math.round(PRED_DAMAGE * ratio);
		return Math.max(1, Math.min(FULL_BODY_HEALTH, dmg));
	}

	/** When this body last got its teeth in, for {@link #biteDue}. */
	private long lastBiteAt = Long.MIN_VALUE / 2;

	/**
	 * Whether the next bite is due — see {@link #PRED_BITE_PERIOD}.
	 *
	 * <p>A cooldown measured from the last bite, NOT a phase of the body's age.
	 * The phase version was copied from {@link #PARA_BITE_PERIOD}, where it is
	 * harmless because a parasite is latched on and every window arrives while it
	 * is still attached. A hunter is not attached. It closes, touches its quarry
	 * for a few ticks, and is shaken off — and instrumenting the hunt showed how
	 * little of that contact was being used: hunters had prey in the forage
	 * channel 62% of the time, were within biting reach 4.76% of it, and landed a
	 * bite on 0.07% of ticks. That last number is the phase gate almost exactly
	 * (4.76% of contact x a 1-in-33 chance the tick was the right one = 0.14%):
	 * nearly every approach ended with the hunter in reach on ticks when its
	 * teeth were not due.
	 *
	 * <p>Measured from the last bite instead, arriving in reach pays immediately
	 * and the period governs how fast a hunter can keep chewing rather than which
	 * ticks it is allowed to arrive on. The kill still takes ten bites and about
	 * eleven seconds of holding on, which is the point of it; what changes is that
	 * a brief contact is worth a mouthful rather than nothing at all.
	 */
	private boolean biteDue() {
		// A cold ectotherm bites as slowly as it walks: the period stretches by
		// what the air leaves it of its pace.
		return age - lastBiteAt >= PRED_BITE_PERIOD / Math.max(1e-6, thermalPerformance());
	}

	/**
	 * A hunter eating fresh meat, and the one place both hunter paths do it.
	 *
	 * <p>The animal it brought down stops being quarry the instant it dies --
	 * {@link #edibleQuarry} rejects a corpse -- but it is still a fresh body
	 * with meat on it and the hunter is standing over it. A bite takes a
	 * mouthful rather than the whole animal, so a hunter without this would walk
	 * away from most of what it killed. It is not a second income: the flesh
	 * comes off the one ledger either way, and it stops at the same line that
	 * stops it killing -- a full mouth leaves the rest.
	 *
	 * <p>A hunter is not a scavenger. It eats only fresh meat ({@link NPC#freshMeat}),
	 * which {@link #edibleCarrion} enforces on every carcass it reaches for, and
	 * once a body has turned it cannot gut it. Its window on a kill is the
	 * front of the corpse's life; what it leaves is the scavengers'.
	 */
	private double finishTheKill() {
		if (!actsAsHunter() || hunger <= PRED_FULL_HUNGER) {
			return 0;
		}
		double got = scavenge();
		totalIntake += got;
		return got;
	}

	/**
	 * One bite into a LIVING animal: a wound, and a scream. It feeds nothing.
	 *
	 * <p>A bite used to be a mouthful as well, paid to the hunter at the meat
	 * price -- and since killing costs exactly one body's health, killing an
	 * animal consumed exactly all of it, by algebra: bites-to-kill times
	 * flesh-per-bite is 1 however the damage is sized. So the manner of death
	 * decided what was left on the ground (measured over 60k ticks of the seeded
	 * world: 320 deaths by predation left 3% of the body, 123 by starvation left
	 * 99%), and a hunter that was shaken off had eaten part of an animal that
	 * walked away. Health and flesh are different books, and the flesh is not
	 * the hunter's until the animal is dead: it is paid nothing here, and eats
	 * the carcass afterwards through {@link #finishTheKill}, a mouthful at a
	 * time, off the fresh meat only.
	 */
	private void wound(NPC prey) {
		int bite = biteDamage(prey);
		if (!prey.isDead()) {
			prey.damage(bite, "predation"); // a bite into a carcass wounds nothing
			if (prey.getHealth() <= 0) {
				stats.recordKill(); // the bite that took the last of its health: this hunter's kill
			}
		}
		// Violence is audible. The scream comes from the quarry, not the hunter,
		// and carries in proportion to how big the quarry is -- so a hunt tells the
		// neighbourhood something is happening here, and roughly how big a
		// something. This is the only event in the eco simulation that makes a
		// noise, which is what gives the hearing channels anything to hear. The
		// scream also says WHAT: a bite the quarry survived is a fight (violence
		// in progress -- a warning), the killing one is a kill (a carcass now
		// exists where the scream was -- a dinner bell). Which of those a
		// listener treats it as is for selection to settle.
		if (getWorld() != null) {
			// Fatal is judged by the health this bite just exhausted, not by
			// isDead(): the reaper runs at the tick boundary, so the flag still
			// reads alive on the killing bite itself.
			boolean fatal = prey.isDead() || prey.getHealth() <= 0;
			getWorld().spawnEntity(new net.hedinger.prototype.entities.Sound(
					prey.getX(), prey.getY(), prey.getLvl(),
					KILL_LOUDNESS * prey.leanMass(),
					fatal ? net.hedinger.prototype.entities.Sound.KILL
							: net.hedinger.prototype.entities.Sound.FIGHT,
					prey.getGenome())); // the quarry's voice: it is the one screaming
		}
	}

	/**
	 * Body survival reflex, shared by the hunter and any minded body: spot a pin —
	 * no net displacement over a window while the body is trying to move — and,
	 * once spotted, drive straight to open ground for a spell so nothing can jam
	 * the creature against an obstacle forever (a hunter turning in place against
	 * prey it can't reach, or a degenerate mind steering flat into a wall).
	 *
	 * <p>Detection uses a trailing ring sampled every tick: net displacement over
	 * {@link #PIN_WINDOW} ticks tells a real crawl (e.g. across drag-heavy mud)
	 * apart from a standstill, which a per-tick check cannot, and sampling every
	 * tick catches the pin within one window. While shaking loose it drives STRAIGHT
	 * along a cleared heading rather than handing back to roam/chase/the brain
	 * (which would re-aim into the same obstacle); if a step is fully zeroed it
	 * rotates by the golden angle so opposite headings can't cancel and re-pin.
	 *
	 * @param driveSpeed  speed to escape at while shaking loose
	 * @param trying      whether the body is currently trying to move -- a body
	 *                    deliberately holding still (a mind choosing not to move) is
	 *                    never force-marched
	 * @param terrainOnly only treat a pin as a jam when the obstacle ahead is
	 *                    terrain (a wall/water/hole), not another creature: pressing
	 *                    against a neighbour (a target, prey, mate) is benign and
	 *                    handled by collision separation, so a minded body at its
	 *                    goal is not shoved off it. The hunter passes false -- its
	 *                    turn-in-place pin on open ground has no terrain to gate on.
	 * @return true if it took over movement this tick (the caller must not also move)
	 */
	private boolean unstickIfPinned(double driveSpeed, boolean trying, boolean terrainOnly) {
		if (pinX == null) {
			pinX = new double[PIN_WINDOW];
			pinY = new double[PIN_WINDOW];
		}
		int pinSlot = (int) (getWorld().getTick() % PIN_WINDOW);
		if (pinCount >= PIN_WINDOW && huntGiveUp <= 0 && trying
				&& len(X - pinX[pinSlot], Y - pinY[pinSlot]) < PIN_MIN_MOVE
				&& (!terrainOnly || terrainBlockedAhead())) {
			huntGiveUp = HUNT_GIVEUP_TICKS; // pinned: take over movement for a spell
			D = escapeHeading(); // aim at genuinely open ground the moment it is spotted
		}
		pinX[pinSlot] = X; // overwrite the PIN_WINDOW-ticks-ago sample with now
		pinY[pinSlot] = Y;
		if (pinCount < PIN_WINDOW) {
			pinCount++;
		}
		if (huntGiveUp > 0) {
			huntGiveUp--;
			if (len(X - escLastX, Y - escLastY) < 1e-4) {
				D += 2.39996; // golden angle (~137.5 deg): sweep for a heading that moves
			}
			escLastX = X;
			escLastY = Y;
			setAction("prowling", false);
			move(driveSpeed, D);
			return true;
		}
		return false;
	}

	/** A heading whose next step is actually clear ground — used to shake a hunter
	 *  loose once it has pinned itself against water or a wall (roam on its own can
	 *  keep re-aiming into the same obstacle). Sweeps candidate directions, favouring
	 *  ones that turn away from the current (blocked) heading; falls back to a
	 *  U-turn if genuinely boxed in. Probes only a short step ahead: a longer reach
	 *  can diagonally clear a one-tile-wide water column that the hunter's actual
	 *  (much smaller) step falls straight into, so it would keep picking a heading
	 *  that stalls on the very next cell. */
	private static final double ESCAPE_PROBE = 0.25;

	private double escapeHeading() {
		double[] offs = { Math.PI, 3 * Math.PI / 4, -3 * Math.PI / 4, Math.PI / 2,
				-Math.PI / 2, Math.PI / 4, -Math.PI / 4 };
		for (double off : offs) {
			double a = D + off;
			double nx = X + Math.cos(a) * ESCAPE_PROBE, ny = Y + Math.sin(a) * ESCAPE_PROBE;
			int lvl = getWorld().stepLevel(X, Y, Z, nx, ny); // off a ramp's edge is the next floor
			if (getWorld().isConnectedSpace(X, Y, Z, nx, ny, lvl)
					&& (isFlying() || !getWorld().getTile(nx, ny, lvl).isWater())) {
				return a;
			}
		}
		return D + Math.PI;
	}

	/** A short label for what this creature did on its last tick (fleeing,
	 *  grazing, hunting, …), for the inspect panel. Empty if it has no eco role. */
	public String currentAction() {
		return isDead() ? "dead" : ecoAction;
	}

	/** Nearest strictly-smaller living creature within {@code radius} (its prey);
	 *  skips items and corpses. When {@code cannibal} is false it also skips other
	 *  predators — a hunter normally takes only actual prey and leaves its own kind
	 *  alone; only a starving hunter passes {@code cannibal} true to include smaller
	 *  rivals as food. Scans by proximity, NOT the facing-gated perception set: that
	 *  set is filled from a tile-local grid that only reaches ~1 tile, far short of
	 *  the range at which prey flee (THREAT_R), so a hunter relying on it could never
	 *  close on fleeing prey — it would lose sight of them the instant they bolted.
	 *  Sensing prey out to its full sight range (which out-ranges the flee radius)
	 *  lets a faster hunter actually run prey down, mirroring {@link #nearestThreat}. */
	/**
	 * How much bigger than itself a host has to be before a parasite with no
	 * predatory drive will ride it, as a share of its own size: the line runs
	 * from {@code 1 + PARA_PICKINESS} at {@code predatory} 0 down to 1 -- any
	 * body bigger at all -- at {@code predatory} 1 and above.
	 *
	 * <p>Neither end is free, which is why it is a gene and not a number. A big
	 * host pays more per point of health drunk (the flesh behind a point scales
	 * with its mass) and outlasts the drain; a small one is everywhere. Founders
	 * draw {@code predatory} from 0 to 1, so their lines run from twice their
	 * size to anything bigger.
	 */
	@Unit("of the rider's size, at no predatory drive")
	public static double PARA_PICKINESS = 1.0;

	/** The least a host may outsize this parasite by, as a ratio of the two
	 *  sizes: {@link #PARA_PICKINESS} scaled down by its predatory drive. */
	private double minHostRatio() {
		double predatory = genome == null ? 0 : genome.predatory;
		return 1.0 + PARA_PICKINESS * Math.max(0, 1 - predatory);
	}

	/** Whether this parasite would ride {@code n}: bigger than itself by at
	 *  least its {@link #minHostRatio()}, and not a hunter. A predator is not
	 *  a host whatever its size says -- a parasite drinks the herd and the
	 *  carrion-eaters, and the hunters are left to hunt. Measured before the
	 *  rule: with the host line tied to the predatory drive, predator deaths
	 *  to parasites tripled (48 to 148 per 100k ticks on seed 42) and the
	 *  hunters, the clade with the thinnest margin, carried it. */
	private boolean bigEnoughHost(NPC n) {
		if (nicheOf(n) != null && nicheOf(n).hunts()) {
			return false;
		}
		return n.getSize() > getSize() * minHostRatio();
	}

	/** The nearest body a parasite could ride: bigger than itself by its
	 *  predatory drive's line ({@link #minHostRatio()}), not a hunter, alive,
	 *  and not itself a parasite (they do not stack), within {@link #HOST_SENSE_R}.
	 *  The host it is already riding counts — and is trivially nearest — so the
	 *  forage channel keeps reading "here" for as long as the meal lasts. */
	private NPC nearestHost() {
		net.hedinger.prototype.engine.Entity mount = getAttachTarget();
		if (mount instanceof NPC h && !h.isDead() && !h.isRemoved()) {
			return h;
		}
		// Looked for on the sense clock, like everything else the body sees;
		// between passes the held host stands while it is still a host.
		if (!sensedThisTick && mind != null) {
			if (heldHost != null && (heldHost.isDead() || heldHost.isRemoved() || !bigEnoughHost(heldHost))) {
				heldHost = null;
			}
			return heldHost;
		}
		NPC best = null;
		double bestD = HOST_SENSE_R;
		for (NPC n : getWorld().census().creaturesNear(getLvl(), X, Y, HOST_SENSE_R)) {
			if (n == this || n.isDead() || n.isRemoved() || !bigEnoughHost(n)
					|| !n.isOrganic() // no blood in a machine: nothing to ride and nothing to drink
					|| (nicheOf(n) != null && nicheOf(n).drains())) {
				continue;
			}
			double d = distance(n.getX(), n.getY(), n.getZ());
			if (d < bestD && canWalkTo(n)) {
				bestD = d;
				best = n;
			}
		}
		heldHost = best;
		return best;
	}

	/**
	 * Whether {@code n} is something this hunter would eat — everything except
	 * line of sight, which every caller already has in hand and which costs a
	 * raycast, so it is theirs to add rather than pay for twice.
	 *
	 * <p>One rule, in one place, because three copies of it disagreed. What a
	 * hunter may eat, what its prey channel shows it, and what it commits to
	 * chasing have to be the same set or its senses lie to it: the size line
	 * alone once said edible in one place and dangerous in another, and the
	 * no-rivals rule was in the hunt but not in the sense, so a mind that asked
	 * for prey was pointed at another hunter on a sixth of its ticks.
	 *
	 * <p>The rules themselves:
	 * <ul>
	 * <li><b>Size.</b> Up to {@link #preyCeiling()} — its own weight class plus
	 * quarry somewhat above it. Body size is clamped to {@code Genome.SIZE_MAX}
	 * for every creature alike, so a strictly-smaller rule left the largest
	 * creatures permanently un-huntable with no predator able to exist above
	 * them. Punching up is not free: the bite lands weaker the bigger the quarry
	 * (see {@link #biteDamage}), so the kill takes proportionally longer.</li>
	 * <li><b>Rivals.</b> Left alone unless desperate — eating one's own kind is a
	 * starvation measure, not everyday hunting.</li>
	 * <li><b>Scavengers.</b> Spared on the same terms as rivals while alive:
	 * they stand at the kills, nearer than the herd around them. Their
	 * carcasses are meat like any other.</li>
	 * <li><b>Parasites.</b> Ignored outright, at any hunger: too small and too
	 * foul to be worth a bite. Nothing preys on them — their checks are the
	 * host's bucking and their own four books.</li>
	 * <li><b>Machines.</b> Never quarry. The steward's drone is the size of a
	 * grown animal and moves like one, so without this a hungry hunter would
	 * spend its life closing on a body it cannot bite and cannot digest.
	 * Inedibility is a property of the drone ({@code isOrganic}), not a rule
	 * about drones, so anything mechanical added later is covered.</li>
	 * </ul>
	 */
	private boolean edibleQuarry(NPC n, boolean cannibal) {
		if (n == this || n.isRemoved() || !n.isOrganic()) {
			return false;
		}
		if (nicheOf(n) != null && !nicheOf(n).isHuntable()) {
			return false; // a parasite is not quarry: too small and too foul -- alive or dead
		}
		// Its own kind is off the menu short of starvation, alive or dead.
		boolean kin = n instanceof TestNPC tn && Niche.of(tn.ecoClade()).hunts();
		if (n.isDead()) {
			// A fresh carcass is quarry too: it shows up on the same scan as living
			// prey and is walked to and eaten the same way, which is how a second
			// hunter joins a kill. No size ceiling -- the dead do not fight back --
			// and the fresh-meat rule is edibleCarrion's.
			return edibleCarrion(n) && (cannibal || !kin);
		}
		if (n.getSize() > preyCeiling()) {
			return false;
		}
		// A living scavenger is spared on the same terms as kin. The scan takes the
		// nearest body, and scavengers stand where hunters have just killed: over
		// seeds 7 and 3 a grazer stood a median 2.6-2.8 tiles from the hunter at
		// every scavenger kill, so the grazers were there and the scavenger was
		// simply closer. Its carcass stays fair game.
		boolean scavenger = nicheOf(n) != null && nicheOf(n).scavenges();
		return cannibal || !(kin || scavenger);
	}

	/**
	 * What a prize is worth from HERE: its value, weighed by this creature's
	 * appetite, over the walk to reach it.
	 *
	 * <p>Every clade has always scored its food this way -- a grazer's patch of
	 * grass, a scavenger's carcass, a hunter's quarry, and the mass over distance
	 * each of them divides by. What differed was only what counted as value.
	 * Naming the shape once puts {@code Genome.greed} into all of them at a
	 * stroke: it is the exponent on value, so a lineage that cares little takes
	 * whatever is handy and a greedy one crosses the field for something worth
	 * the trouble, and that is a question about a creature rather than about
	 * which kind of food it eats.
	 *
	 * <p>At greed 1 this is exactly {@code value / (1 + dist)}, which is what
	 * every one of those scans computed before there was a gene -- so a lineage
	 * that has not drifted forages, scavenges and hunts as it always did.
	 */
	private double prize(double value, double dist) {
		double greed = genome == null ? 1.0 : genome.greed;
		double v = greed == 1.0 ? value : Math.pow(value, greed);
		return v / (1.0 + dist);
	}

	/**
	 * What a quarry is worth from here, by the standard this hunter is currently
	 * applying. The kind of quarry wanted is the mind's, read off {@link
	 * AgentIO#A_PREY} into {@link #preyWanted}, and not a number chosen here,
	 * which is the whole point: whether it pays to cross a field for a big animal
	 * depends on how thick the herd is and how hard it is to bring down, and those
	 * are facts about a world rather than about hunting.
	 *
	 * <p>Every standard divides by {@code 1 + distance}, so all four are value
	 * over travel and a fat body across the map still loses to a fair one
	 * underfoot -- the shape {@link #carrionScore} has always used.
	 *
	 * <ul>
	 * <li><b>Nearest</b> is proximity and nothing else. Crude, and the default,
	 * because it is what the world was measured on and a silent mind should not
	 * have its hunting quietly changed underneath it.</li>
	 * <li><b>Biggest</b> is meat, discounted by the walk and by nothing else: a
	 * lineage that will take on anything if it is large enough.</li>
	 * <li><b>Weakest</b> counts the bites LEFT in a body rather than the meat in
	 * it, so a hunter finishes what is already dying instead of starting
	 * something fresh -- the standard that makes a wounded animal worth more to
	 * the neighbourhood than a whole one.</li>
	 * <li><b>Easiest</b> is meal over work: mass against the bites to bring it
	 * down. Because {@link #biteDamage} weakens as quarry grows, the work rises
	 * in proportion to size above the hunter, so punching up earns nothing per
	 * unit of effort at greed 1 and is worth it only to a greedier lineage.</li>
	 * </ul>
	 *
	 * <p>What none of them price is the chase. A fast animal costs more to catch
	 * than a slow one and nothing here says so, because closing time depends on
	 * the throttle the mind chooses and the body cannot know it. Left out rather
	 * than guessed at.
	 */
	private double preyScore(NPC n) {
		double dist = distance(n.getX(), n.getY(), n.getZ());
		double want = appetite(n);
		switch (preyWanted()) {
		case AgentIO.PREY_BIGGEST:
			return want * n.leanMass() / (1.0 + dist);
		case AgentIO.PREY_WEAKEST: {
			double left = Math.max(1, Math.ceil(Math.max(1, n.getHealth())
					/ (double) biteDamage(n)));
			return want / left / (1.0 + dist);
		}
		case AgentIO.PREY_EASIEST: {
			double bites = Math.ceil(FULL_BODY_HEALTH / (double) biteDamage(n));
			return want * n.leanMass() / bites / (1.0 + dist);
		}
		default:
			return want / (1.0 + dist);
		}
	}

	/**
	 * What this hunter wants from {@code n}, 0..1: the appetite every quarry
	 * standard is weighed by.
	 *
	 * <p>A living body is wanted in full while the hunter is feeding ({@link
	 * #appetiteOpen}) and its gut has room for the kill, and not at all
	 * otherwise. A carcass is worth the meat
	 * this mouth may take off it against the gut above the {@link
	 * #PRED_FULL_HUNGER full line}: 1 if it could eat all of it, 0 with no room.
	 *
	 * <p>The hunt used to weigh three more things here: the stomach's room for
	 * a living body too, the {@code predatory} drive's sport on top of it, and a
	 * stamina line drawn by a {@code reserve} gene. The sport kept a hunter with
	 * a nearly full gut on the chase, and the stamina line, once crossed on an
	 * empty gut, closed for good -- nothing refills glycogen but food -- so a
	 * hunter could starve with prey standing in reach. The latch already says
	 * when a hunter feeds; the scan only has to say what.
	 *
	 * <p>Glycogen says how long a chase lasts. A living body is not wanted by
	 * a hunter that is {@link #winded}: it lets the quarry go and takes no
	 * other. A carcass is still wanted, because eating is how the store comes
	 * back. A patience gene used to end a chase on a clock (30 to 6,000 ticks); a
	 * mind that wants to stop sooner reads its glycogen and writes go.
	 */
	private double appetite(NPC n) {
		if (n.isDead()) {
			double meatEnergy = n.freshMeat() * NPC.LEAN_DENSITY * NPC.FLESH_ASSIMILATION;
			return meatEnergy <= 0 ? 0 : Math.min(1.0, gutRoom(hunger) / meatEnergy);
		}
		if (!hunting() || winded()) {
			return 0;
		}
		if (!isMinded()) {
			return 1;
		}
		// Room for the meal, or for as much as the gut held when this meal began:
		// a hunter whose gut cannot take the kill does not make it. The latch stays
		// open until the full line, and a hunter fed on one kill kept running the
		// next one down: in an arena of standing grazers, after its first meal a
		// hunter left its carcass at hunger 0.10 for the next animal, and over
		// three demo worlds a fifth of all kills came at hunger 0.1-0.3, with room
		// for a third of the meal. Capped at the onset's room, because a body
		// bigger than the gut would otherwise never be worth taking.
		double meal = NPC.FRESH_SHARE * n.leanMass() * NPC.LEAN_DENSITY * NPC.FLESH_ASSIMILATION;
		return gutRoom(hunger) >= Math.min(meal, gutRoom(forageOnset())) ? 1 : 0;
	}

	/** Whether the last look found this hunter winded, and its store then. */
	private boolean winded = false;
	private double windedStore = 0;

	/**
	 * Whether this hunter has run its store down and not yet got it back.
	 *
	 * <p>A hunter is winded from the moment its glycogen is at the exhaustion
	 * floor ({@link #canExert}: below it a body cannot bite and can only
	 * crawl). It stays winded while the store climbs, until it is back at
	 * {@link NPC#GROWTH_RESERVE} of capacity. Without that second line a
	 * hunter with a meal in its gut sat on the floor: each tick of digestion
	 * lifted it over, it ran for a few ticks, and it fell back, every 40
	 * ticks or so, for as long as the quarry stayed in sight.
	 *
	 * <p>It is not winded any more the moment its store stops climbing with
	 * the body able to exert. Nothing refills glycogen but a meal and fat, so
	 * a line above the floor, once crossed on an empty gut, closed for good,
	 * and a hunter starved with prey standing in reach (the {@code reserve}
	 * gene's stamina line did that). A store that falls is a store with
	 * nothing more coming: the hunter hunts on what it has.
	 */
	private boolean winded() {
		if (!canExert()) {
			winded = true;
		} else if (winded && (glycogen >= NPC.GROWTH_RESERVE * glycogenCapacity() || glycogen < windedStore)) {
			winded = false;
		}
		windedStore = glycogen;
		return winded;
	}

	/** Whether standing still does this hunter good: it is {@link #winded} and
	 *  its gut holds enough to bring the store back to the line. One with less
	 *  than that in it has nothing to wait for, and looks for food at a crawl
	 *  rather than starve where it stands. */
	private boolean recovering() {
		return winded() && (1 - hunger) * NPC.GUT_PER_MASS * adultMass()
				>= NPC.GROWTH_RESERVE * glycogenCapacity() - glycogen;
	}

	/** The meat energy this hunter's gut can take at the given hunger, above
	 *  the {@link #PRED_FULL_HUNGER full line}. */
	private double gutRoom(double atHunger) {
		return Math.max(0, atHunger - PRED_FULL_HUNGER) * NPC.GUT_PER_MASS * adultMass();
	}

	/** Whether the forage seek has brought this hunter to its carcass: the
	 *  held quarry is dead and in the reach the mouth eats at. */
	private boolean atHeldCarcass(int seekClass) {
		NPC q = huntPick;
		if (seekClass != AgentIO.SEEK_FORAGE || !niche().hunts() || q == null || !q.isDead() || q.isRemoved()) {
			return false;
		}
		return distance(q.getX(), q.getY(), q.getZ()) <= (getSize() + q.getSize()) / 2.0 + CARRION_REACH;
	}

	/** Whether this hunter takes up living quarry now: a minded one while its
	 *  appetite latch is open, a scripted one until it is full. */
	private boolean hunting() {
		return isMinded() ? appetiteOpen() : hunger > PRED_FULL_HUNGER;
	}

	/** The kind of quarry this hunter is currently after -- the mind's standing
	 *  choice, read from the actuator vector the same way {@code tileWanted} is. */
	private int preyWanted() {
		return AgentIO.preyWanted(actuators[AgentIO.A_PREY]);
	}

	/**
	 * How much better a rival must be before this body turns off the goal it is
	 * already pursuing -- {@code Genome.determination}, floored at 1 so a bar can
	 * never invite a switch to something worse.
	 *
	 * <p>Shared with the scavenger's carrion path, which is where the number came
	 * from: it held a constant of its own until this gene took the job over. The
	 * two are the same question asked of different food, and a hunter's version
	 * has the harder case, since unlike a carcass a quarry runs -- whether
	 * doggedness beats looking again depends on how fast it runs relative to the
	 * hunter, which differs by lineage and by world. That is the whole argument
	 * for a gene rather than a number chosen here.
	 */
	private double determination() {
		return genome == null ? 1.0 : Math.max(1.0, genome.determination);
	}

	/**
	 * The quarry this hunter has committed to running down, if that choice is
	 * still worth keeping; null when it should look again.
	 *
	 * <p>Commitment is the whole of it, and the scavenger already paid for this
	 * lesson: scoring every candidate afresh each tick sounds like keeping up to
	 * date, but with scores as close as value over distance makes them, the winner
	 * changes hands constantly and the creature walks between meals without
	 * reaching any. Measured on the carrion path, that left a scavenger with a
	 * target in view on 37% of its ticks and within biting distance on 0.87%. A
	 * hunter was doing worse than that carrion path ever did — not merely
	 * re-deciding every tick but re-deciding by DISTANCE ALONE, with no valuation
	 * at all, so a lean animal underfoot always beat a fat one two steps further
	 * off and any quarry that came closer stole the chase.
	 *
	 * <p>Dropped when it dies (the kill is finished, and a carcass is the
	 * scavenger's business), when it is removed, when it goes up or down a floor,
	 * when it stops being edible at all, and when it goes out of sight — cover is
	 * a real refuge and a commitment must not see through it. And dropped when
	 * the hunter is {@link #winded}: its {@link #appetite} for a living body
	 * is gone, so glycogen is what ends a chase that does not end in a bite or
	 * a lost quarry. No clock ends one.
	 */
	private NPC heldPrey(boolean cannibal) {
		NPC t = preyTarget;
		if (t == null) {
			return null;
		}
		boolean seen = t.isDead() || isInLOS(t) || feltClose(t);
		if (!t.isDead() && !seen && t.getLvl() == getLvl() && edibleQuarry(t, cannibal) && appetite(t) > 0
				&& TRACE_LAST_SEEN && seenQuarry == t) {
			// Out of sight -- into cover, round a corner -- but not yet lost: the
			// hunter runs on to where it last saw it, and gives it up only on
			// arriving there with it still unseen. Dropping it at the first
			// broken sightline let a grazer escape by one step into a thicket.
			double toSpot = len(seenX - X, seenY - Y);
			if (!tracing) {
				traceNear = toSpot; // a new run: the nearest it has been is here
			}
			// Arrived on the spot, or past it: a body turns in a circle wider
			// than TRACE_ARRIVE, so one that came in at an angle would circle
			// the spot and never touch it.
			if (toSpot <= TRACE_ARRIVE || (traceNear <= TRACE_PASS && toSpot > traceNear + TRACE_ARRIVE)) {
				preyTarget = null; // at the spot, and it is not here
				seenQuarry = null;
				return null;
			}
			traceNear = Math.min(traceNear, toSpot);
			tracing = true;
		} else if (t.getLvl() != getLvl() || !edibleQuarry(t, cannibal)
				|| (!t.isDead() && (!seen || appetite(t) <= 0))) {
			tracing = false;
			// Gone, a floor away, inedible (a carcass eaten out of what this mouth
			// may take), or living prey lost to cover or no longer wanted -- the
			// appetite latch closed on the way. A held
			// CARCASS is kept while there is meat on it, full stomach or not: a
			// hunter fills off a kill in a dozen ticks and then stays, eating again
			// as digestion makes room, which is how a kill's fresh half gets eaten
			// by the mouth that made it. Letting a full hunter go left the body to
			// scavengers and rot (AHunterAtItsMealIsNotHuntingForSport). Held by
			// smell, not sight (see scanPrey), so cover does not lose it either.
			preyTarget = null;
			return null;
		} else {
			tracing = false;
		}
		if (seen && !t.isDead()) {
			seenQuarry = t; // where it was last seen, for the run after it if it vanishes
			seenX = t.getX();
			seenY = t.getY();
		}
		return t;
	}

	/**
	 * How near a held quarry stays known with no line of sight: the hunter
	 * hears and smells what it runs down at arm's length.
	 *
	 * <p>Sight is tile to tile, and a body in a cover tile is seen only from
	 * that tile. So a grazer one step into a thicket was gone to the hunter at
	 * its heels, and the run to the last-seen spot ended at once, because the
	 * hunter stood within {@link #TRACE_ARRIVE} of that spot already. Measured
	 * on seeds 7 and 3 over 40,000 ticks: of the chases that ended with the
	 * quarry alive and the hunter not yet given up, 74-96% ended with it under 1.5
	 * tiles away, and the hunter then took up another quarry in another
	 * direction.
	 *
	 * <p>It holds a quarry and finds none: the scan for a new one is still by
	 * sight, so cover hides a grazer from a hunter that is not on it already.
	 */
	@Unit("tiles")
	public static final double HELD_SENSE_R = 1.5;

	/** Whether {@code t}, a held quarry, is near enough to follow unseen, and
	 *  a straight walk reaches it (a wall between the two is not arm's length). */
	private boolean feltClose(NPC t) {
		return !t.isDead() && t.getLvl() == getLvl()
				&& distance(t.getX(), t.getY(), t.getZ()) <= HELD_SENSE_R
				&& groundLineTo((int) t.getX(), (int) t.getY());
	}

	/** The quarry this hunter has committed to; see {@link #heldPrey}. */
	private NPC preyTarget = null;
	/** Whether a hunter that loses sight of its quarry runs on to where it last
	 *  saw it (-Dbluproto.notrace=true turns it off, for comparison). */
	private static final boolean TRACE_LAST_SEEN = !Boolean.getBoolean("bluproto.notrace");
	/**
	 * How close to the last-seen spot counts as arriving there: on it, to
	 * within a step or two. It was a whole tile, and the spot is where the
	 * quarry stood before it went out of sight, which is outside the cover it
	 * went into: the hunter stopped a tile short of the thicket's edge and
	 * dropped a quarry that one more tile would have put back in its reach.
	 */
	@Unit("tiles")
	public static final double TRACE_ARRIVE = 0.1;
	/** Inside this distance of the spot, a distance that grows again means the
	 *  body has passed it. */
	@Unit("tiles")
	public static final double TRACE_PASS = 0.5;
	/** The nearest this run has come to the last-seen spot. */
	private double traceNear = Double.MAX_VALUE;
	/** The quarry last seen, and where; and whether the chase now runs on that
	 *  spot rather than on the quarry itself (it is out of sight). */
	private NPC seenQuarry = null;
	private double seenX, seenY;
	private boolean tracing = false;

	/** Where the hunt steers: the quarry, or while it is out of sight the spot
	 *  it was last seen at. The senses never read an unseen body's position. */
	private double quarryX(NPC q) {
		return tracing && q == preyTarget ? seenX : q.getX();
	}

	private double quarryY(NPC q) {
		return tracing && q == preyTarget ? seenY : q.getY();
	}

	/** This tick's answer from {@link #scanPrey}, resolved once in
	 *  {@code senseInto} and read by both the prey and the forage channel.
	 *  Scratch, not memory: {@link #preyTarget} is what persists. */
	private NPC huntPick = null;

	// ---- the sense clock ----------------------------------------------------
	//
	// A full sense pass -- the neighbour walk with a line-of-sight ray per
	// body, the hunt scan, the mate scan -- is the dear part of a tick, and
	// most bodies most of the time have nothing new to see. So every body
	// pays for it every SENSE_EVERY ticks, spread across the ticks by id so a
	// herd that formed together does not sense in lockstep. Between passes
	// the body keeps what it last saw as POINTS in the world, and reads
	// bearing and distance to them off its current pose, so turning does not
	// drag a held bearing round with it; only the other body's own movement
	// is stale, by at most the cadence: 120 ms, under half a tile at a run.
	//
	// One clock for every body, on purpose. The first version graded the
	// cadence by the body's situation -- every tick with a predator close --
	// and at density most bodies had a predator close, so the clock rested on
	// nobody; and a clock that reads the creature's circumstances is a
	// creature-level mechanic wearing an engine's clothes. The refresh rate
	// of perception is the simulation's resolution, set here once, not a
	// thing a body earns. The clock is a function of the tick and the id,
	// never of wall time or of a heritable trait, so a replay is
	// bit-identical and the scheduler is not a selective force.
	/** Ticks between full sense passes, for every body. */
	@net.hedinger.prototype.engine.Unit("ticks")
	public static final int SENSE_EVERY = net.hedinger.prototype.engine.Scan.FAST;
	private long lastFullSense = -1;
	/** How many of the bodies in range a sense pass looks at: the nearest.
	 *  Every predator in range is looked at besides, so a crowd never hides
	 *  a hunter. */
	@net.hedinger.prototype.engine.Unit("bodies")
	public static final int ATTENTION = 12;
	private NPC[] attnBody;
	private double[] attnDist;
	private boolean sensedThisTick;
	/** Full passes taken, a test seam for the cadence. */
	int fullSenses;
	/** Carrion scans taken, a test seam for their clock. */
	int carrionScans;
	/** What the last pass saw, as points; NaN for nothing. */
	private double heldPreyX = Double.NaN, heldPreyY = Double.NaN;
	private double heldThreatX = Double.NaN, heldThreatY = Double.NaN;
	private double heldBiggerX = Double.NaN, heldBiggerY = Double.NaN;
	private double heldKinX = Double.NaN, heldKinY = Double.NaN;
	private NPC heldMate;
	private NPC heldHost;
	/** The nearest body the last pass saw, read every tick for the
	 *  nearest-neighbour channels; the walk that found it ran once a pass. */
	private NPC heldNear;
	/** How many items a sense pass perceives. */
	@net.hedinger.prototype.engine.Unit("items")
	public static final int ITEMS_PERCEIVED = 4;

	/** A minded body perceives through its sense pass (senseFieldAndBody
	 *  fills {@code targets}); the legacy scan is for bodies without one. */
	@Override
	protected java.util.TreeMap<Double, NPC> perceive(java.util.TreeMap<Double, NPC> previous) {
		if (mind == null) {
			return super.perceive(previous);
		}
		return previous;
	}

	/** The separation spring reads the ground, not the perception: whoever
	 *  stands on the tiles around this body, every tick, so a body that
	 *  arrived between sense passes is pushed off like any other. The touch
	 *  reach is under a tile (half of two radii, each under a tile), so the
	 *  three-by-three tile box around the body holds everything it can touch:
	 *  two bodies closer than a tile are on the same or adjacent tiles. */
	@Override
	public void collisionCheck() {
		if (mind == null) {
			super.collisionCheck();
			return;
		}
		var w = getWorld();
		int z = getLvl();
		int cx = (int) X, cy = (int) Y;
		for (int ty = cy - 1; ty <= cy + 1; ty++) {
			for (int tx = cx - 1; tx <= cx + 1; tx++) {
				net.hedinger.prototype.engine.Tile t = w.getTile(tx, ty, z);
				if (t == null) {
					continue;
				}
				int occ = t.getEntityCount();
				for (int oi = 0; oi < occ; oi++) {
					if (w.entityById(t.getEntityId(oi)) instanceof NPC npc && !npc.isDead() && !npc.isRemoved()) {
						springAgainst(npc);
					}
				}
			}
		}
	}

	/** Decides, once per tick, whether this tick takes a full sense pass. */
	private boolean senseDue() {
		long now = getWorld().getTick();
		if (lastFullSense < 0) {
			return true; // a body's first tick looks
		}
		// Never longer than the cadence since the last pass, and spread across
		// ticks by id so a herd that formed together does not sense in lockstep.
		return now - lastFullSense >= SENSE_EVERY || net.hedinger.prototype.engine.Scan.due(now, getID(), SENSE_EVERY);
	}

	/**
	 * Points the hunt at the best quarry in sight and keeps it there: a held
	 * target stands until {@link #heldPrey} lets it go, and only then does the
	 * scan look again, when the best quarry in range simply wins. A hunter used
	 * to turn off its target for a rival that cleared its score times {@code
	 * Genome.determination}; it finishes what it started now.
	 *
	 * <p>Sweeps in id order and keeps the first strict maximum, so ties break
	 * identically on every replay.
	 */
	private NPC scanPrey(boolean cannibal) {
		NPC held = heldPrey(cannibal);
		if (held != null) {
			return held; // committed: kept until eaten, lost, let go or between meals
		}
		NPC best = null;
		double bar = 0;
		// Census walk: live same-level non-item bodies only.
		for (NPC n : getWorld().census().creaturesNear(getLvl(), X, Y, LOS_RANGE)) {
			if (!edibleQuarry(n, cannibal)) {
				continue;
			}
			if (distance(n.getX(), n.getY(), n.getZ()) > LOS_RANGE) {
				continue;
			}
			double score = preyScore(n);
			if (score > bar && isInLOS(n) && canWalkTo(n)) {
				bar = score;
				best = n;
			}
		}
		// And the fresh dead: a carcass with fresh meat on it is food to a hunter
		// on the same terms as living prey, which is how other hunters join a kill.
		// Smelled, not seen -- at CARRION_SCENT_R through cover, the way a
		// scavenger and a hunter's own cub smell carrion, and like them only
		// where a walk can actually reach. A grown hunter used to find a carcass
		// by sight alone, and the herd grazes at the reed edge, so that is where
		// its kills lay: measured on seed 42, of the ticks a hungry hunter stood
		// with fresh meat in range and nothing to walk to, 72% were a carcass it
		// could not see, behind reeds in 60% of those, and 60% of the bodies its
		// own clade's kills -- it had stepped away from one and could not find
		// its way back. Living prey is still found by sight: cover hides what is
		// alive, and a body that has stopped moving is a smell.
		for (NPC n : getWorld().census().corpsesNear(getLvl(), X, Y, CARRION_SCENT_R)) {
			if (!edibleQuarry(n, cannibal) || distance(n.getX(), n.getY(), n.getZ()) > CARRION_SCENT_R) {
				continue;
			}
			double score = preyScore(n);
			if (score > bar && canWalkTo(n)) {
				bar = score;
				best = n;
			}
		}
		if (best != null) {
			preyTarget = best; // nothing held, or something worth turning for
			tracing = false;
			if (best != null && !best.isDead()) {
				seenQuarry = best; // picked in sight: this is where it was seen
				seenX = best.getX();
				seenY = best.getY();
			}
		}
		return preyTarget;
	}

	/**
	 * The nearest thing this hunter could bring down, or null.
	 *
	 * <p>Same level only (it cannot reach a floor away), and only prey actually
	 * in line of sight: a wall or a thicket (cover blocks sight) hides prey, and
	 * the chase steering refuses to move toward a target it cannot see — so
	 * locking onto unseen prey would just freeze the hunter against the obstacle.
	 * Requiring LOS also lets prey use cover as a real refuge. The raycast runs
	 * last, after the cheap tests have thrown most of the census out.
	 */
	private NPC nearestPrey(double radius, boolean cannibal) {
		NPC best = null;
		double bestD = radius;
		// Census walk: live same-level non-item bodies only.
		for (NPC n : getWorld().census().creaturesNear(getLvl(), X, Y, radius)) {
			if (!edibleQuarry(n, cannibal)) {
				continue;
			}
			double d = distance(n.getX(), n.getY(), n.getZ());
			if (d < bestD && isInLOS(n)) {
				bestD = d;
				best = n;
			}
		}
		for (NPC n : getWorld().census().corpsesNear(getLvl(), X, Y, radius)) { // the fresh dead are quarry too
			if (!edibleQuarry(n, cannibal)) {
				continue;
			}
			double d = distance(n.getX(), n.getY(), n.getZ());
			if (d < bestD && isInLOS(n)) {
				bestD = d;
				best = n;
			}
		}
		return best;
	}

	private double haulPickX, haulPickY;
	private double haulDestX, haulDestY;
	private double haulHomeX, haulHomeY;
	private boolean haulDropped = false;
	private boolean haulReturned = false;

	/** A round trip: walk to the pickup spot, grab the item there, carry it to the
	 * remembered drop-off, set it down, then walk back home empty-handed.
	 * Perception is short-range (adjacent tiles only), so the courier navigates by
	 * remembered coordinates and grabs whatever item is in reach once it arrives. */
	private void thinkHaul() {
		// Phase 1 -- fetch: head to the pickup coordinate; grab the item on arrival.
		if (grabbing == null && !haulDropped) {
			Item crate = nearestItem();
			if (crate != null) {
				double reach = (getSize() + crate.getSize()) / 2.0;
				if (distance(crate) <= reach) {
					grab(crate);
					return;
				}
			}
			headFor(haulPickX, haulPickY); // walk to where the item is
			return;
		}
		// Phase 2 -- deliver: carry it to the drop-off coordinate and set it down.
		if (grabbing != null) {
			if (distance(haulDestX, haulDestY, Z) < 0.3) {
				drop(); // arrived: set the load down
				haulDropped = true;
			} else {
				headFor(haulDestX, haulDestY); // carry it to the drop-off
			}
			return;
		}
		// Phase 3 -- return: walk back home, now empty-handed.
		if (!haulReturned) {
			if (distance(haulHomeX, haulHomeY, Z) < 0.3) {
				haulReturned = true; // home again -- stop
			} else {
				headFor(haulHomeX, haulHomeY);
			}
		}
	}

	/**
	 * Heads for a remembered world coordinate using the engine's own move-to-target
	 * steering: it stores the goal in {@code (tX, tY)} and lets {@link #chase} ease
	 * the heading toward it (limited turn rate, so course changes are smooth arcs)
	 * and glide forward. Chase gates on line of sight to the target -- which now
	 * works on diagonals too -- so a courier can drive straight to an off-axis
	 * coordinate across open ground.
	 */
	private void headFor(double gx, double gy) {
		tX = gx;
		tY = gy;
		tZ = Z;
		chase(speed, turn);
	}

	/** The body/mind loop: sense the world into the vector, let the mind decide,
	 * then apply the actuator vector as intent. The mind never sees the world.
	 *
	 * <p>Survival reflex first: if the body has been trying to move (any throttle
	 * that engages movement at all — the same 0.02 threshold {@code actFrom}
	 * moves by) but has made no headway, the body takes the wheel and drives to
	 * open ground for a spell, skipping the mind -- so a degenerate policy that
	 * steers flat into a wall can't pin the creature forever. Only a mind that is
	 * deliberately still (throttle at zero) is left alone, never force-marched.
	 * This gate once sat at 0.3, which quietly disarmed the reflex for the whole
	 * starter lineage: its amble throttle is 0.25, so every wanderer that aimed
	 * at a wall shoved it for good — measured on seed 42, 4.2% of all thirsty
	 * minded ticks were spent pinned like that, walls with water just beyond. */
	private void thinkMinded() {
		deliverIfDue(); // a full womb gives birth, whatever the mind is doing
		if (mind == null) {
			return;
		}
		if (v2()) {
			if (unstickIfPinned(speed * PRED_CRUISE, lastThrottle > 0.02, true)) {
				return;
			}
			thinkV2();
			return;
		}
		if (asleep()) {
			// Asleep: the mind still senses and thinks -- it can count, remember
			// and decide -- but the body does nothing and holds still. Of all it
			// writes, only the rest slot is read, so a mind can end its sleep (a
			// value below 0); the rest of its acts wait, latched, for it to wake.
			// It also wakes when the sleep runs out or something hurts it.
			senseInto(sensors);
			mind.think(mindView(), actuators, actStatus);
			double status = takeRest(actuators);
			java.util.Arrays.fill(actStatus, AgentIO.INTENT_IDLE);
			actStatus[AgentIO.A_REST] = status;
			intentStatus = AgentIO.INTENT_IDLE;
			lastThrottle = 0;
			if (asleep()) {
				setAction("sleeping", false);
			}
			return;
		}
		if (unstickIfPinned(speed * PRED_CRUISE, lastThrottle > 0.02, true)) {
			return; // body override: shaking loose, the mind sits this tick out
		}
		senseInto(sensors);
		mind.think(mindView(), actuators, actStatus);
		actFrom(actuators);
	}

	/** Fills the egocentric, normalized {@link AgentIO} sensor vector. */
	/** Package-visible so the suite can read the bank a mind actually sees,
	 *  rather than testing the bookkeeping behind it. */
	void senseInto(double[] s) {
		long now = getWorld().getTick();
		s[AgentIO.S_BIAS] = 1.0;
		double cap = glycogenCapacity();
		s[AgentIO.S_GLYCOGEN] = cap > 0 ? clampUnit(getGlycogen() / cap) : 0; // fraction of OWN glycogen
		s[AgentIO.S_FOOD] = getWorld().getTile(X, Y, Z).getVegetation(now)
				/ net.hedinger.prototype.engine.Tile.VEG_MAX;
		s[AgentIO.S_PHERO] = Math.tanh(sensePheromone());
		s[AgentIO.S_PHERO_KIN] = Math.tanh(sensePheromoneKin());
		NPC near = nearestPerceived();
		if (near != null) {
			double dx = near.getX() - X, dy = near.getY() - Y;
			double dist = len(dx, dy);
			s[AgentIO.S_NEAR_PROX] = 1.0 / (1.0 + dist);
			s[AgentIO.S_NEAR_BEARING] = wrap(Math.atan2(dy, dx) - D) / Math.PI;
			net.hedinger.prototype.entities.Genome og = near.getGenome();
			s[AgentIO.S_NEAR_SIM] = (genome != null && og != null) ? genome.similarityTo(og) : 0;
			s[AgentIO.S_NEAR_SIZEADV] = Math.tanh(getSize() / Math.max(1e-6f, near.getSize()) - 1);
			// Categorical, not continuous: same kind of animal or not. Separate from
			// the similarity channel above, which is the species axis within a clade.
			s[AgentIO.S_NEAR_CLADE] = (og != null && genome != null && og.clade == genome.clade)
					? 1 : -1;
		} else {
			s[AgentIO.S_NEAR_PROX] = 0;
			s[AgentIO.S_NEAR_BEARING] = 0;
			s[AgentIO.S_NEAR_SIM] = 0;
			s[AgentIO.S_NEAR_SIZEADV] = 0;
			s[AgentIO.S_NEAR_CLADE] = 0; // nothing perceived: neither same nor other
		}
		// Hearing: neither facing-gated nor stopped by terrain, and it reports an
		// event rather than a thing -- so unlike every other distance channel it
		// falls silent on its own once the sound stops ringing.
		if (hearsSomething()) {
			double hdx = heardX - X, hdy = heardY - Y;
			s[AgentIO.S_SOUND_PROX] = 1.0 / (1.0 + len(hdx, hdy));
			double rel = Math.atan2(hdy, hdx) - D;
			// The same direction again as body-frame coordinates: distance
			// already rides in prox, so these carry the unit vector only —
			// steady magnitude for steering however far the scream was.
			s[AgentIO.S_SOUND_FWD] = Math.cos(rel);
			s[AgentIO.S_SOUND_SIDE] = Math.sin(rel);
			// What it heard, as a signed hint (the item-kind convention):
			// +1 a kill -- a carcass now exists -- and -1 a fight -- violence
			// still in progress. Presence rides in prox, so 0 is unambiguous.
			s[AgentIO.S_SOUND_KIND] =
					heardCode == net.hedinger.prototype.entities.Sound.KILL ? 1.0
					: heardCode == net.hedinger.prototype.entities.Sound.FIGHT ? -1.0 : 0.0;
			// WHO: the voice against this body's own genome, on the two axes
			// sight reads a neighbour on -- clade categorically, markers as the
			// species distance within it. A sound no body made has no voice.
			boolean voiced = heardVoice != null && genome != null;
			s[AgentIO.S_SOUND_CLADE] = !voiced ? 0 : heardVoice.clade == genome.clade ? 1 : -1;
			s[AgentIO.S_SOUND_KIN] = voiced ? genome.similarityTo(heardVoice) : 0;
			// WHICH call, when it was one: the type over the count, so the calls
			// are four steady levels a mind can compare against the pool.
			s[AgentIO.S_SOUND_CALL] = heardCall / (double) AgentIO.CALL_TYPES;
		} else {
			s[AgentIO.S_SOUND_PROX] = 0;
			s[AgentIO.S_SOUND_FWD] = 0;
			s[AgentIO.S_SOUND_SIDE] = 0;
			s[AgentIO.S_SOUND_KIND] = 0;
			s[AgentIO.S_SOUND_CLADE] = 0;
			s[AgentIO.S_SOUND_KIN] = 0;
			s[AgentIO.S_SOUND_CALL] = 0;
		}
		s[AgentIO.S_CLOCK] = Math.sin(now * 0.3 + getID());
		double ax = getX() + Math.cos(D), ay = getY() + Math.sin(D);
		s[AgentIO.S_BLOCKED] = getWorld().isStepConnected(getX(), getY(), getLvl(), ax, ay)
				? 0.0 : 1.0; // wall/edge one tile ahead in the heading; a ramp's edge is open
		// Dedicated item sense: nearest inanimate object, its bearing and kind.
		Item item = nearestItem();
		if (item != null) {
			double dx = item.getX() - X, dy = item.getY() - Y;
			double dist = len(dx, dy);
			s[AgentIO.S_ITEM_PROX] = 1.0 / (1.0 + dist);
			s[AgentIO.S_ITEM_BEARING] = wrap(Math.atan2(dy, dx) - D) / Math.PI;
			s[AgentIO.S_ITEM_KIND] = item.kindSignal();
		} else {
			s[AgentIO.S_ITEM_PROX] = 0;
			s[AgentIO.S_ITEM_BEARING] = 0;
			s[AgentIO.S_ITEM_KIND] = 0;
		}
		// Dedicated fixture sense: the nearest interactable fixture (a switch's
		// pedestal). Fixtures are furniture, not fauna -- they never enter the
		// perceived-creature set -- so this scans the world directly; a
		// fixture's indicator lamps make it readable at sight range from any
		// facing, which is exactly what a control panel is for.
		net.hedinger.prototype.entities.Switch fx = nearestFixture();
		if (fx != null) {
			double dx = fx.getX() + 0.5 - X, dy = fx.getY() + 0.5 - Y;
			double dist = len(dx, dy);
			s[AgentIO.S_FIXTURE_PROX] = 1.0 / (1.0 + dist);
			s[AgentIO.S_FIXTURE_BEARING] = wrap(Math.atan2(dy, dx) - D) / Math.PI;
		} else {
			s[AgentIO.S_FIXTURE_PROX] = 0;
			s[AgentIO.S_FIXTURE_BEARING] = 0;
		}

		// The needs (VITALS.md): hunger and thirst as the mind's own hollow
		// feelings, distinct from S_GLYCOGEN (what the body can DO). With the
		// water channel below, "when dry, steer to water" stays a
		// two-instruction reflex away.
		s[AgentIO.S_HUNGER] = hunger;
		s[AgentIO.S_THIRST] = thirst;
		double wDir = waterDirection(WATER_SENSE_R);
		if (!Double.isNaN(wDir)) {
			s[AgentIO.S_WATER_PROX] = 1.0 / (1.0 + waterDistance(WATER_SENSE_R));
			s[AgentIO.S_WATER_BEARING] = wrap(wDir - D) / Math.PI;
		} else {
			s[AgentIO.S_WATER_PROX] = 0;
			s[AgentIO.S_WATER_BEARING] = 0;
		}
		s[AgentIO.S_INTENT] = intentStatus; // how last tick's intent went
		s[AgentIO.S_DEPOSIT] = depositStatus; // and last tick's spray
		s[AgentIO.S_WOMB] = !wombFertile ? -1 : wombCapacity > 0 ? Math.min(1, womb / wombCapacity) : 0;
		// What kind of ground to look for is the mind's standing choice, read before
		// the scan so the channel answers the question actually being asked.
		tileWanted = AgentIO.tileWanted(actuators[AgentIO.A_TILE]);
		// And the same question about the ground underfoot: does it have that
		// property? The forage channel looks for it in sight; this says whether
		// the body is already there -- in cover, in the mud, on food.
		s[AgentIO.S_ON_TILE] = onWantedTile() ? 1 : 0;
		// The climate underfoot: the three fields as the body feels them where
		// it stands. Read every sense tick and costing nothing yet -- what they
		// will do to the clocks lands after a lineage can act on them.
		net.hedinger.prototype.engine.Climate climate = getWorld().climate();
		s[AgentIO.S_LIGHT] = climate.lightAt(X, Y, getLvl());
		s[AgentIO.S_HUMID] = climate.humidityAt(X, Y, getLvl());
		// Warmth is comfort: the tile against the lineage's own band, so 0 is
		// "where I am built for", -1 the cold edge of the band and beyond, +1
		// the hot. A genome that drew no band reads the ground's temperature
		// over a band of 8, which is what the sense read before there were bands.
		s[AgentIO.S_WARMTH] = clamp((climate.temperatureAt(X, Y, getLvl()) - thermalOptimum()) / thermalBreadth(), -1, 1);
		// The hunt is decided once, here, and both channels that speak for it read
		// the same answer. A hunter has two names for its food -- SEEK_PREY and,
		// because its forage IS a body, SEEK_FORAGE -- and if those resolve
		// separately they are two hunting policies wearing one animal's face:
		// whichever word a lineage happens to evolve decides whether it commits to
		// a quarry or chases whatever drifted closest.
		sensedThisTick = senseDue();
		if (sensedThisTick) {
			lastFullSense = now;
			fullSenses++;
			huntPick = niche().hunts() ? scanPrey(false) : null;
		} else if (huntPick != null
				&& (huntPick.isRemoved() || (huntPick.isDead() && !edibleQuarry(huntPick, false)))) {
			// A held quarry that is gone is not a quarry -- gone, not dead: a kill
			// with fresh meat on it is quarry too (edibleQuarry), chosen on the scan
			// tick like living prey, and dropping it here on the three ticks between
			// scans left a hunter's forage channel reading its own kill one tick in
			// four. Measured on seed 42: hungry hunters ate 34% of the meat on their
			// kills and bit once in 190 ticks. What ends a quarry between scans is
			// its removal, or a carcass eaten out of what this mouth may take.
			huntPick = null;
		}
		// A quarry is one a walk gets to: asked each tick, because both ends
		// move. The answer also aims the chase (preyReach), round a pond when
		// that is the way.
		if (huntPick != null && !(tracing && huntPick == preyTarget
				? aimAt(preyReach, seenX, seenY, false) : aimAt(preyReach, huntPick))) {
			if (preyTarget == huntPick) {
				preyTarget = null;
				tracing = false;
				seenQuarry = null;
			}
			huntPick = null;
		}
		senseFieldAndBody(s); // wider hunt/flee/kin channels, body state, obstacle whiskers
		attentionDropped.clear();
		limitAttention(s); // ...of which only as many as this mind can hold survive
		modulateSenses(s); // ...and the survivors scaled by this lineage's dispositions
	}

	/** A disposition gene's channel gain: {@code exp(K*(gene - pivot))} clamped to
	 *  the gain band. At the pivot it is 1, so an average founder reads the channel
	 *  unscaled; drift bends it up or down, bounded so nothing is ever blinded. */
	private static double senseGain(double gene, double pivot) {
		double g = Math.exp(SENSE_GAIN_K * (gene - pivot));
		return g < SENSE_GAIN_MIN ? SENSE_GAIN_MIN : (g > SENSE_GAIN_MAX ? SENSE_GAIN_MAX : g);
	}

	/**
	 * Scales the prey, threat and kin proximity channels by this body's
	 * dispositions — the modulation layer that makes the four otherwise-dead
	 * disposition genes live again for a minded body. Predatory amplifies prey,
	 * xenophobia amplifies threat, boldness discounts it, and gregariousness
	 * amplifies kin. Only the proximity (loudness) is scaled, never the bearing:
	 * a disposition changes how urgent a thing feels, not which way it lies. The
	 * gains are strictly positive, so a channel that carried a signal still does —
	 * a body is never blinded, only made more or less attentive.
	 */
	private void modulateSenses(double[] s) {
		if (genome == null) {
			return;
		}
		double threat = senseGain(genome.xenophobia, DISPOSITION_PIVOT)
				/ senseGain(genome.boldness, BOLDNESS_PIVOT);
		threat = threat < SENSE_GAIN_MIN ? SENSE_GAIN_MIN
				: (threat > SENSE_GAIN_MAX ? SENSE_GAIN_MAX : threat);
		s[AgentIO.S_PREY_PROX] *= senseGain(genome.predatory, DISPOSITION_PIVOT);
		s[AgentIO.S_THREAT_PROX] *= threat;
		s[AgentIO.S_KIN_PROX] *= senseGain(genome.gregariousness, DISPOSITION_PIVOT);
	}

	/** Fills the wider-range hunt/flee/kin channels plus body-state and obstacle
	 *  whiskers -- the senses a hybrid mind needs that the short, facing-gated
	 *  nearest-neighbour channel cannot give. One pass over perceivable neighbours
	 *  feeds the prey, threat and kin gradients at once, at full sight range. */
	/**
	 * Whether {@code n} would bite this body: the threat channel's one rule,
	 * for every clade alike. A hunting body that would take this one as quarry
	 * -- its own quarry rule ({@link #edibleQuarry}) asked from its side, so
	 * the size ceiling, the clade taboo (a hunter's own clade only while
	 * starving) and the parasite exclusion all answer here as they answer
	 * there. Nothing else bites, so nothing else is a threat.
	 *
	 * <p>The channel used to read "the nearest larger creature", which is what
	 * a grazer's senses can mean by danger -- a bigger thing may be a hunter --
	 * and was a lie to everyone else: a hunter's cub fled its own pack at the
	 * kill and the herd it was born beside (29% of its ticks, collapsed on 22%,
	 * 7 of 104 grown up), a grown grazer fled bigger grazers on two thirds of
	 * the ticks it fled at all. The size reading is a fact worth having, so it
	 * is its own channel now ({@link AgentIO#S_BIGGER_PROX}); whether size
	 * means danger is a mind's to decide, and danger itself is the body telling
	 * the truth about teeth.
	 */
	private boolean wouldBite(NPC n) {
		if (!(n instanceof TestNPC t) || t == this || !t.actsAsHunter()) {
			return false;
		}
		return t.edibleQuarry(this, t.hunger >= STARVE_HUNGER);
	}

	/**
	 * The size at which a neighbour stops being food and starts being danger.
	 * For a hunter that is {@link #preyReach} times its own size --
	 * exactly where {@link #nearestPrey} stops taking quarry -- and for everything
	 * else it is simply its own size, which is all a grazer's senses can mean by
	 * "bigger than me".
	 *
	 * <p>The two channels have to split on the same line the body acts on, or a
	 * hunter's senses lie about its dinner. A hunter reaches above its own size
	 * precisely so that quarry it cannot outweigh is still on the menu; splitting
	 * the senses at its own size put every one of those bodies in the threat
	 * channel and none in the prey channel. A mind can steer toward a threat --
	 * the sign says approach or avoid -- but a threat has no terminal act, so a
	 * lineage that found its food on that channel walked its quarry down, pressed
	 * against it, and never bit. Naming the same line twice closes that trap.
	 */
	private double preyCeiling() {
		return getSize() * Math.min(Niche.of(ecoClade()).preySizeRatio(), preyReach());
	}

	/**
	 * How far above its own size this body will take quarry, as a multiple of
	 * that size: half a body more than its greed, held between 1 (nothing bigger
	 * than itself) and the clade's physical cap. A lineage of default greed (1)
	 * reaches 1.5, which is what every hunter reached when the number was a
	 * constant; one of greed 1.5 or more reaches the cap, and nothing reaches
	 * past it.
	 *
	 * <p>Tied to greed rather than given a gene of its own because they are one
	 * disposition seen from two sides. Greed is how much a big prize outranks a
	 * near one when food is scored; the reach is how big a prize the body is
	 * willing to name food at all. A lineage that holds out for the fat animal
	 * is the one that will pick a fight above its weight, and a lineage that
	 * takes whatever is handy has no use for a menu it never orders from. One
	 * gene drifting moves both, so selection is not asked to co-ordinate two.
	 */
	private double preyReach() {
		double greed = genome == null ? 1.0 : genome.greed;
		return Math.max(1.0, Math.min(PRED_PREY_RATIO_CAP, 0.5 + greed));
	}

	private void senseFieldAndBody(double[] s) {
		// Read the pass flag once: it is a field, and a world ticked from two
		// threads at once (a test harness did) could flip it mid-pass and leave
		// the gather and the list it fills disagreeing.
		final boolean pass = sensedThisTick;
		double preyD = Double.MAX_VALUE, threatD = Double.MAX_VALUE, biggerD = Double.MAX_VALUE;
		double preyDx = 0, preyDy = 0, threatDx = 0, threatDy = 0, biggerDx = 0, biggerDy = 0;
		double kinX = 0, kinY = 0, kinWeight = 0;
		if (!pass) {
			// Between passes: what was last seen, read off the current pose.
			if (!Double.isNaN(heldPreyX)) {
				preyDx = heldPreyX - X;
				preyDy = heldPreyY - Y;
				preyD = len(preyDx, preyDy);
			}
			if (!Double.isNaN(heldThreatX)) {
				threatDx = heldThreatX - X;
				threatDy = heldThreatY - Y;
				threatD = len(threatDx, threatDy);
			}
			if (!Double.isNaN(heldBiggerX)) {
				biggerDx = heldBiggerX - X;
				biggerDy = heldBiggerY - Y;
				biggerD = len(biggerDx, biggerDy);
			}
			if (!Double.isNaN(heldKinX)) {
				kinX = heldKinX - X;
				kinY = heldKinY - Y;
				kinWeight = 1;
			}
		}
		// Census walk: live same-level bodies, then line of sight (cover and
		// walls hide neighbours; hasLOS range-gates before it raycasts).
		// Attention: of everything in range, the ATTENTION nearest get a look
		// (the ray, the sizing-up, the kinship); the rest are a crowd. Chosen
		// by distance, ties by census order, so the choice replays. What it
		// costs is the far edge of a dense herd: the kin centroid is the
		// nearest kin's, and a body's prey channel shows the nearest quarry
		// among the nearest bodies. What it buys is a sense pass whose cost
		// no longer grows with the crowd. Predators are looked at regardless,
		// below.
		java.util.List<NPC> crowd = pass
				? getWorld().census().creaturesNear(getLvl(), X, Y, LOS_RANGE)
				: java.util.List.<NPC>of();
		int kept = 0;
		if (attnBody == null) {
			attnBody = new NPC[ATTENTION];
			attnDist = new double[ATTENTION];
		}
		for (NPC n : crowd) {
			if (n == this || n.isDead() || n.isRemoved()) {
				continue;
			}
			double ddx = n.getX() - X, ddy = n.getY() - Y;
			double d2 = ddx * ddx + ddy * ddy;
			if (d2 > LOS_RANGE * LOS_RANGE) {
				continue;
			}
			if (kept == ATTENTION && d2 >= attnDist[ATTENTION - 1]) {
				continue; // farther than the farthest kept
			}
			int pos = kept < ATTENTION ? kept : ATTENTION - 1;
			while (pos > 0 && attnDist[pos - 1] > d2) {
				attnDist[pos] = attnDist[pos - 1];
				attnBody[pos] = attnBody[pos - 1];
				pos--;
			}
			attnDist[pos] = d2;
			attnBody[pos] = n;
			if (kept < ATTENTION) {
				kept++;
			}
		}
		// Slots past this pass's count still name whoever filled them last time,
		// often a body long removed: clear them, or they keep it on the heap.
		java.util.Arrays.fill(attnBody, kept, ATTENTION, null);
		// What this pass sees becomes what the body perceives until the next:
		// the one list the act path reads for touching, grabbing, boarding,
		// mating and the nearest-neighbour channels (NPC.perceive). It used to
		// be gathered a second time, every tick, with a ray per neighbour, by
		// the legacy scan; now there is one gather and one set of rays a pass.
		java.util.TreeMap<Double, NPC> seen = pass ? new java.util.TreeMap<Double, NPC>() : null;
		if (pass) {
			heldNear = null; // the pass names the nearest seen body below
		}
		for (int ai = 0; ai < kept; ai++) {
			NPC n = attnBody[ai];
			if (!isInLOS(n)) {
				continue;
			}
			double dx = n.getX() - X, dy = n.getY() - Y;
			double dist = Math.sqrt(attnDist[ai]);
			seen.put(dist, n);
			if (heldNear == null) {
				heldNear = n; // attention is nearest-first, so the first seen is the nearest
			}
			// The prey channel shows exactly what the hunt would take, by the same
			// predicate: size, rivals, parasites and machines all answered once in
			// edibleQuarry. LOS and range are already settled by the loop guard
			// above, and cannibalism is off here because the forage channel asks
			// the same way — a hunter's two views of its own food agree.
			if (!n.isDead() && edibleQuarry(n, false) && dist < preyD) {
				preyD = dist; // the prey channel is the LIVING quarry: a carcass does not run
				preyDx = dx;
				preyDy = dy;
			}
			if (wouldBite(n) && dist < threatD) {
				threatD = dist;
				threatDx = dx;
				threatDy = dy;
			}
			if (n.getSize() > preyCeiling() && dist < biggerD) {
				biggerD = dist;
				biggerDx = dx;
				biggerDy = dy;
			}
			net.hedinger.prototype.entities.Genome og = n.getGenome();
			if (genome != null && og != null) {
				double sim = genome.similarityTo(og);
				kinX += sim * dx; // similarity-weighted pull toward kin
				kinY += sim * dy;
				kinWeight += sim;
			}
		}
		// A crowd never hides a hunter: whatever the attention held, every
		// predator in range gets its look for the threat channel. Predators
		// are a tenth of the bodies, so this is a few rays, and the memo
		// answers most of them.
		if (pass) {
			for (NPC p : getWorld().census().predatorsNear(getLvl(), X, Y, LOS_RANGE)) {
				if (p == this || p.isDead() || p.isRemoved() || !wouldBite(p)) {
					continue;
				}
				double dx = p.getX() - X, dy = p.getY() - Y;
				double dist = len(dx, dy);
				if (dist > LOS_RANGE || !isInLOS(p)) {
					continue;
				}
				seen.put(dist, p); // a seen hunter is perceived whatever the attention held
				if (dist < threatD) {
					threatD = dist;
					threatDx = dx;
					threatDy = dy;
				}
			}
			// And the nearest few things to pick up, so a body can still find a
			// crate or a morsel: items are not creatures and the attention never
			// held them, but the legacy scan did, and nearestItem reads this.
			int itemsKept = 0;
			for (NPC it : getWorld().census().itemsNear(getLvl(), X, Y, LOS_RANGE)) {
				if (it.isRemoved()) {
					continue;
				}
				double dx = it.getX() - X, dy = it.getY() - Y;
				double dist = len(dx, dy);
				if (dist > LOS_RANGE || !isInLOS(it)) {
					continue;
				}
				seen.put(dist, it);
				if (++itemsKept >= ITEMS_PERCEIVED) {
					break;
				}
			}
			targets = seen;
		}
		if (pass) {
			// Keep what this pass saw, as points in the world.
			heldPreyX = preyD < Double.MAX_VALUE ? X + preyDx : Double.NaN;
			heldPreyY = preyD < Double.MAX_VALUE ? Y + preyDy : Double.NaN;
			heldThreatX = threatD < Double.MAX_VALUE ? X + threatDx : Double.NaN;
			heldThreatY = threatD < Double.MAX_VALUE ? Y + threatDy : Double.NaN;
			heldBiggerX = biggerD < Double.MAX_VALUE ? X + biggerDx : Double.NaN;
			heldBiggerY = biggerD < Double.MAX_VALUE ? Y + biggerDy : Double.NaN;
			heldKinX = kinWeight > 0 ? X + kinX / kinWeight : Double.NaN;
			heldKinY = kinWeight > 0 ? Y + kinY / kinWeight : Double.NaN;
		}
		// A hunter's prey channel is its hunt, not a proximity reading: it shows
		// the quarry scanPrey settled on, the same body the forage channel points
		// at. For everything else the channel keeps its plain meaning -- the
		// nearest smaller body, which is all a grazer's senses can make of one.
		if (niche().hunts()) {
			// A carcass is forage, not prey. The forage channel points at the pick
			// dead or alive; the prey channel reads a living quarry only, because
			// the hunter seed answers it with a flat-out chase and a carcass does
			// not run. With a kill on both channels a cub, whose only quarry is
			// carrion, sprinted to every body it smelled: measured on seed 42, full
			// throttle on 46% of its ticks, 38% of them at a carcass, travel
			// costing more than living, collapsed on 18% (ACarcassIsForageNotPrey).
			if (huntPick != null && !huntPick.isDead()) {
				preyDx = quarryX(huntPick) - X;
				preyDy = quarryY(huntPick) - Y;
				preyD = len(preyDx, preyDy);
			} else {
				preyD = Double.MAX_VALUE;
			}
		}
		if (preyD < Double.MAX_VALUE) {
			s[AgentIO.S_PREY_PROX] = 1.0 / (1.0 + preyD);
			s[AgentIO.S_PREY_BEARING] = niche().hunts() ? bearingTo(preyReach)
					: wrap(Math.atan2(preyDy, preyDx) - D) / Math.PI;
		} else {
			s[AgentIO.S_PREY_PROX] = 0;
			s[AgentIO.S_PREY_BEARING] = 0;
		}
		if (threatD < Double.MAX_VALUE) {
			s[AgentIO.S_THREAT_PROX] = 1.0 / (1.0 + threatD);
			s[AgentIO.S_THREAT_BEARING] = wrap(Math.atan2(threatDy, threatDx) - D) / Math.PI;
		} else {
			s[AgentIO.S_THREAT_PROX] = 0;
			s[AgentIO.S_THREAT_BEARING] = 0;
		}
		if (biggerD < Double.MAX_VALUE) {
			s[AgentIO.S_BIGGER_PROX] = 1.0 / (1.0 + biggerD);
			s[AgentIO.S_BIGGER_BEARING] = wrap(Math.atan2(biggerDy, biggerDx) - D) / Math.PI;
		} else {
			s[AgentIO.S_BIGGER_PROX] = 0;
			s[AgentIO.S_BIGGER_BEARING] = 0;
		}
		s[AgentIO.S_KIN_BEARING] = (kinX != 0 || kinY != 0)
				? wrap(Math.atan2(kinY, kinX) - D) / Math.PI
				: 0;
		// The kin centroid's distance, which the bearing alone never carried. The
		// weights are a positive scalar, so dividing them out moves the point but not
		// the direction -- S_KIN_BEARING is unchanged by this.
		if (kinWeight > 0 && (kinX != 0 || kinY != 0)) {
			s[AgentIO.S_KIN_PROX] = 1.0 / (1.0 + len(kinX / kinWeight, kinY / kinWeight));
		} else {
			s[AgentIO.S_KIN_PROX] = 0;
		}

		senseForage(s);
		senseWaypoint(s);

		s[AgentIO.S_HEALTH] = clampUnit(getHealth() / 100.0);
		s[AgentIO.S_CARRIED] = isGrabbed() ? 1.0 : (getAttachTarget() != null ? -1.0 : 0.0);
		// What rides this body: its carried load less any captive it is holding,
		// against its own size. Without this a host could feel its health and
		// glycogen falling and had nothing to tie either to a rider.
		double riding = getCarriedLoad() - (grabbing != null ? grabbing.getSize() : 0);
		s[AgentIO.S_RIDDEN] = getSize() > 0 ? clampUnit(riding / getSize()) : 0;

		// Obstacle whiskers 45 deg off each shoulder, and a drowning/falling hazard
		// dead ahead (non-flyer only): the sensed half of the survival reflex.
		s[AgentIO.S_WHISKER_L] = blockedAt(D - Math.PI / 4);
		s[AgentIO.S_WHISKER_R] = blockedAt(D + Math.PI / 4);
		double hx = X + Math.cos(D), hy = Y + Math.sin(D);
		net.hedinger.prototype.engine.Tile ahead = getWorld().getTile(hx, hy, Z);
		// Water and pits are hazards a body cannot survive entering; corrosive
		// ground is the third and the interesting one, because a body CAN enter
		// it and merely pays for the crossing. The channel says "ahead of you
		// costs something", and what that something is is the terrain's business.
		// A mire is the fourth: a body can enter it and may not get out again
		// before something finds it, which is a cost the channel should say.
		boolean hazard = !isFlying() && ahead != null
				&& (ahead.isWater() || ahead.isCorrosive()
						|| ahead.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE
						|| ahead.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_MIRE);
		s[AgentIO.S_HAZARD_AHEAD] = hazard ? 1.0 : 0.0;
	}

	/**
	 * Fills the forage channel: where the best patch of ground in sight is, as a
	 * bearing and a proximity.
	 *
	 * <p>The patch is re-chosen only every {@link #FORAGE_SCAN_PERIOD} ticks, but the
	 * bearing to it is recomputed every tick from the remembered tile — so the body
	 * keeps a steady target it can actually walk to, instead of a direction that
	 * jitters as ties change hands. That distinction is the whole point of naming a
	 * <i>place</i> rather than a gradient: a creature can commit to it.
	 */
	private void senseForage(double[] s) {
		long now = getWorld().getTick();
		// A scavenger's food is a body, not a patch of ground, so its forage channel
		// points at the best carcass in sight instead of the best vegetation. Same
		// channel, same units, same intent: what changes is only what counts as food,
		// which is exactly what a clade is. On the fast clock, because a carcass can
		// be eaten out from under it by another scavenger, unlike a tile of grass --
		// and at once when that happens to the one it was walking to.
		if (niche().scavenges()) {
			NPC was = carrionTarget;
			boolean lost = was != null && heldCarrion() == null;
			if (sensedThisTick || mind == null || lost || carrionScans == 0) {
				scanCarrion();
			} else {
				NPC t = carrionTarget;
				forageCol = t == null ? -1 : (int) t.getX();
				forageRow = t == null ? -1 : (int) t.getY();
			}
			dropCarrionOutOfReach();
			if (forageCol < 0) {
				s[AgentIO.S_FORAGE_PROX] = 0;
				s[AgentIO.S_FORAGE_BEARING] = 0;
				return;
			}
			double cdx = forageCol + 0.5 - X, cdy = forageRow + 0.5 - Y;
			s[AgentIO.S_FORAGE_PROX] = 1.0 / (1.0 + len(cdx, cdy));
			s[AgentIO.S_FORAGE_BEARING] = bearingTo(forageReach);
			return;
		}
		// A hunter's food is a living body, so its forage channel points at the
		// quarry it has committed to running down. Same remap the scavenger and the
		// parasite get, and for the same reason: it is what lets a hunter inherit
		// the forage behaviour every starter brain already has instead of needing a
		// policy of its own. The candidate rule is edibleQuarry's, shared with the
		// hunt and the prey channel, so an evolved hunter wants exactly what a
		// scripted one wants — the size ratio, the no-rivals rule, the parasite and
		// machine exclusions, and the line of sight that makes cover a real refuge.
		// Which of those candidates it goes for is scanPrey's: the best by value
		// over effort, held until something is worth turning for.
		// A cub smells for carrion first, the way a scavenger does, and falls back
		// to quarry only when no carcass is in scent -- see scavengesAsCub.
		if (scavengesAsCub()) {
			scanCarrion();
			dropCarrionOutOfReach();
			if (forageCol >= 0) {
				double cdx = forageCol + 0.5 - X, cdy = forageRow + 0.5 - Y;
				s[AgentIO.S_FORAGE_PROX] = 1.0 / (1.0 + len(cdx, cdy));
				s[AgentIO.S_FORAGE_BEARING] = bearingTo(forageReach);
				return;
			}
		}
		if (niche().hunts()) {
			NPC quarry = huntPick; // resolved once in senseInto; both channels share it
			if (quarry == null) {
				s[AgentIO.S_FORAGE_PROX] = 0;
				s[AgentIO.S_FORAGE_BEARING] = 0;
				return;
			}
			double qdx = quarryX(quarry) - X, qdy = quarryY(quarry) - Y;
			s[AgentIO.S_FORAGE_PROX] = 1.0 / (1.0 + len(qdx, qdy));
			s[AgentIO.S_FORAGE_BEARING] = bearingTo(preyReach); // aimed in senseInto
			return;
		}
		// A parasite's food is a bigger living body, so its forage channel points
		// at the nearest host — sensed like scent (through cover, no facing),
		// the way a scavenger smells carrion. Riding one, the channel reads "you
		// are on it", so the forage intent holds it in place instead of marching
		// it off its own meal.
		if (niche().drains()) {
			NPC host = nearestHost();
			if (host == null) {
				s[AgentIO.S_FORAGE_PROX] = 0;
				s[AgentIO.S_FORAGE_BEARING] = 0;
				return;
			}
			if (host != getAttachTarget() && !aimAt(forageReach, host)) {
				heldHost = null; // no walk gets to it any more
				s[AgentIO.S_FORAGE_PROX] = 0;
				s[AgentIO.S_FORAGE_BEARING] = 0;
				return;
			}
			double hdx = host.getX() - X, hdy = host.getY() - Y;
			s[AgentIO.S_FORAGE_PROX] = 1.0 / (1.0 + len(hdx, hdy));
			s[AgentIO.S_FORAGE_BEARING] = host == getAttachTarget()
					? wrap(Math.atan2(hdy, hdx) - D) / Math.PI : bearingTo(forageReach);
			return;
		}
		// The sweep is dear (every tile within range), so its reasons to run
		// again -- the mind asking for different ground, the remembered tile
		// no longer matching -- are heard on sense ticks only: a mind that
		// flickers between wants no longer sweeps the map every tick.
		boolean due = forageScanAt == Long.MIN_VALUE // never scanned: answer this tick
				|| reachDeferred // the last scan was left short by a spent flood
				|| net.hedinger.prototype.engine.Scan.due(now, getID(), FORAGE_SCAN_PERIOD) // staggered by id
				|| ((sensedThisTick || mind == null) && (tileWanted != tileScanned // the mind asked for different ground
						|| (forageCol >= 0 && tileScoreAt(forageCol, forageRow, now) <= 0))); // no longer matches
		tileScanned = tileWanted;
		if (due) {
			reachDeferred = false;
			scanForage(now);
		}
		if (forageCol >= 0 && !aimAt(forageReach, forageCol + 0.5, forageRow + 0.5, true)) {
			forageCol = -1; // no walk gets there any more: dropped, and looked for again
			forageRow = -1;
			forageScanAt = Long.MIN_VALUE;
		}
		if (forageCol < 0) {
			s[AgentIO.S_FORAGE_PROX] = 0;
			s[AgentIO.S_FORAGE_BEARING] = 0;
			return;
		}
		double dx = forageCol + 0.5 - X, dy = forageRow + 0.5 - Y;
		s[AgentIO.S_FORAGE_PROX] = 1.0 / (1.0 + len(dx, dy));
		s[AgentIO.S_FORAGE_BEARING] = bearingTo(forageReach);
	}

	/** The bearing sensor's value for the point {@code reach} says to walk at. */
	private double bearingTo(Reach reach) {
		return wrap(Math.atan2(reach.y - Y, reach.x - X) - D) / Math.PI;
	}

	/**
	 * Picks the best forage tile within sight and remembers it. Scored as
	 * {@code vegetation / (1 + distance)}, so a rich patch across the map loses to a
	 * fair one underfoot — the creature is choosing where to walk, and walking costs
	 * energy. The sweep runs in a fixed row-major order and keeps the first strict
	 * maximum, so ties break identically on every replay.
	 */
	/** How well a tile answers the property this body is currently looking for,
	 *  0 when it does not. Vegetation is graded (a richer patch scores higher); the
	 *  rest are yes-or-no, so any matching tile is judged purely on being close. */
	private double tileScore(net.hedinger.prototype.engine.Tile t, long now) {
		switch (tileWanted) {
		case AgentIO.TILE_COVER:
			return t.blocksSight() && t.isWalkable() ? 1 : 0;
		case AgentIO.TILE_SLOW:
			return t.isWalkable() && t.speedFactor() < 1.0 ? 1 : 0;
		case AgentIO.TILE_WATER:
			return t.isWater() ? 1 : 0;
		case AgentIO.TILE_SOLID:
			return t.isSolid() ? 1 : 0;
		case AgentIO.TILE_HAZARD:
			return t.isWater() || t.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE
					|| t.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_MIRE ? 1 : 0;
		case AgentIO.TILE_SHADE:
			// Shade is a fact of the light field, not of the tile's type: a
			// thicket, a cave mouth and the dark all qualify, open sky never.
			return t.isWalkable() && getWorld().climate().lightAt(t.getCol() + 0.5, t.getRow() + 0.5,
					t.getLvl()) <= AgentIO.SHADE_LIGHT ? 1 : 0;
		case AgentIO.TILE_DAMP:
			return t.isWalkable() && getWorld().climate().humidityAt(t.getCol() + 0.5, t.getRow() + 0.5,
					t.getLvl()) >= AgentIO.DAMP_HUMID ? 1 : 0;
		case AgentIO.TILE_WARM:
		case AgentIO.TILE_COOL: {
			// Warm and cool are relative to where the body stands, a degree or
			// more either way, so seeking one is a climb up or down the field
			// toward the body's band: the nearest tile that is warmer than here.
			if (!t.isWalkable()) {
				return 0;
			}
			double here = getWorld().climate().temperatureAt(X, Y, getLvl());
			double there = getWorld().climate().temperatureAt(t.getCol() + 0.5, t.getRow() + 0.5, t.getLvl());
			return tileWanted == AgentIO.TILE_WARM ? (there >= here + AgentIO.TILE_DEGREE ? 1 : 0)
					: (there <= here - AgentIO.TILE_DEGREE ? 1 : 0);
		}
		default:
			if (!t.isWalkable()) {
				return 0;
			}
			// Ground grazed below this lineage's line is not forage: the scan
			// points past it, so a body on a sunk pocket walks out to fresh
			// ground instead of finishing what is underfoot because it is
			// nearest. Without this the distance discount held a grazer on its
			// own tile until a neighbour was a third richer, and in a herd every
			// neighbour was being eaten down at the same time.
			double standing = t.getVegetation(now);
			double cap = t.vegetationCap();
			return cap > 0 && standing / cap >= leaveLevel() ? standing : 0;
		}
	}

	/**
	 * Points the forage channel at the best carcass in sight, scored the same way
	 * vegetation is: value over distance, so a fat body across the map loses to a
	 * fair one underfoot. Value is mass times freshness — a big fresh kill is the
	 * prize, a nearly-rotted mouse barely worth the walk.
	 *
	 * <p>Sweeps in id order and keeps the first strict maximum, so ties break
	 * identically on every replay.
	 */
	private void scanCarrion() {
		carrionScans++;
		forageCol = -1;
		forageRow = -1;
		if (getWorld() == null) {
			return;
		}
		// A body already chosen keeps the channel unless something is a great deal
		// better -- the bar it must clear is the held body's own score times this
		// scavenger's determination. With nothing held the bar is zero and the best
		// carcass in range simply wins, which is the same choice as before.
		NPC held = heldCarrion();
		NPC best = null;
		double bestScore = held == null ? 0 : carrionScore(held) * determination();
		// Census walk: this level's corpses only.
		for (NPC n : getWorld().census().corpsesNear(getLvl(), X, Y, CARRION_SCENT_R)) {
			if (!edibleCarrion(n)) {
				continue; // a body still too fresh to gut is not yet a meal to walk to
			}
			if (distance(n.getX(), n.getY(), n.getZ()) > CARRION_SCENT_R) {
				continue;
			}
			double score = carrionScore(n);
			// Same reachability rule as the grazer's forage: a carcass on the far
			// side of rock is not a meal, it is a wall to press against.
			if (score > bestScore && canWalkTo(n)) {
				bestScore = score;
				best = n;
			}
		}
		if (best != null) {
			carrionTarget = best; // nothing held, or something worth crossing to
		}
		NPC target = carrionTarget;
		if (target != null) {
			forageCol = (int) target.getX();
			forageRow = (int) target.getY();
		}
	}

	/**
	 * What a carcass is worth from here: the meat still on it, over the walk to
	 * reach it, discounted by how much of its clock is left. Meat is what the
	 * bite is paid for; the freshness factor is not a second price on rot but the
	 * odds the body is still there on arrival -- at the end of its decay it
	 * dissolves, meat or no meat. Only carcasses this mouth may eat are scored at
	 * all ({@link #edibleCarrion}).
	 */
	private double carrionScore(NPC n) {
		return prize(n.carcassMass() * n.meatLeft() * (1.0 - n.decayProgress()),
				distance(n.getX(), n.getY(), n.getZ()));
	}


	/**
	 * The carcass this body is already walking to, if that choice is still worth
	 * keeping; null when it should look again.
	 *
	 * <p>Commitment is the whole of it. Scoring every carcass in scent range afresh
	 * each tick sounds like keeping up to date, but with dozens of bodies in range
	 * and scores as close as {@code mass * freshness / (1 + dist)} makes them, the
	 * winner changes hands constantly and the creature turns toward a new one every
	 * few steps. Measured, that left a scavenger with a target in view on 37% of
	 * its ticks and actually within biting distance on 0.87% — it spent its life
	 * walking between carcasses without reaching any. The grazer's forage has always
	 * committed to a chosen patch for exactly this reason; the carrion path opted out
	 * on the grounds that a body can be eaten out from under it, which is true and is
	 * handled here by dropping a target that has gone rather than by re-deciding
	 * every tick.
	 */
	/** Lets go of a held carcass no walk gets to, and aims the forage walk at
	 *  the one that is kept. Each tick: a carcass does not move, and the body
	 *  does. */
	private void dropCarrionOutOfReach() {
		NPC t = carrionTarget;
		if (forageCol < 0 || t == null) {
			return;
		}
		if (atHand(t)) {
			forageReach.x = forageCol + 0.5; // in reach with no walk; the channel
			forageReach.y = forageRow + 0.5; // reads the tile's centre, as before
		} else if (!aimAt(forageReach, forageCol + 0.5, forageRow + 0.5, false)) {
			carrionTarget = null;
			forageCol = -1;
			forageRow = -1;
		}
	}

	private NPC heldCarrion() {
		NPC t = carrionTarget;
		if (t == null) {
			return null;
		}
		if (t.isRemoved() || !t.isDead() || t.getLvl() != getLvl()) {
			carrionTarget = null; // eaten, rotted away, or on the other level now
			return null;
		}
		return t;
	}

	/** The carcass this body has committed to walking to; see {@link #heldCarrion}. */
	private NPC carrionTarget = null;

	/**
	 * Whether this body could walk to the centre of tile {@code (tx, ty)} in a
	 * straight line from where it stands: a flyer through open air, a body on
	 * foot over ground, so its line also stops at water, magma and a hole.
	 *
	 * <p>A straight line is the first question, because a straight line is what
	 * the body does: {@code A_SEEK} steers at a bearing and walks it. A target
	 * chosen without this check is one the creature walks INTO A WALL trying to
	 * reach -- measured underground, a minded forager picking a patch six tiles
	 * away through rock, then pressing against the stone at quarter throttle
	 * until it starved. When the line fails the flood is asked ({@link #walkTo},
	 * {@link #aimAt}), which also says which way to walk.
	 *
	 * <p>Walks the segment in half-tile steps -- short enough that no step skips
	 * over a wall, since {@link net.hedinger.prototype.engine.Entity#MAX_STEP} is
	 * itself half a tile -- and requires every one of them to be a legal move from
	 * the last. Pure tile reads, no allocation.
	 */
	private boolean groundLineTo(int tx, int ty) {
		return lineTo(tx, ty, !isFlying(), false);
	}

	/** Whether this body cannot stand on tile {@code (tx, ty)}: rock, or for
	 *  one on foot water, magma or a hole. A walk to such a tile -- water a
	 *  mind asked to find -- ends at its edge, and that is arrival. A walk to
	 *  a body is not asked this way: a bird over a pond is out of reach. */
	private boolean reachedAtItsEdge(int tx, int ty) {
		if (!getWorld().isValid(tx, ty, getLvl())) {
			return false;
		}
		net.hedinger.prototype.engine.Tile t = getWorld().getTile(tx, ty, getLvl());
		return t.isSolid() || (!isFlying() && t.stopsWalker());
	}

	private boolean lineTo(int tx, int ty, boolean onFoot, boolean toEdge) {
		double gx = tx + 0.5, gy = ty + 0.5;
		double dx = gx - X, dy = gy - Y;
		double dist = len(dx, dy);
		if (dist <= 0.5) {
			return true; // already there, or as good as
		}
		int steps = (int) Math.ceil(dist / 0.5);
		double px = X, py = Y;
		boolean edge = toEdge && reachedAtItsEdge(tx, ty);
		for (int i = 1; i <= steps; i++) {
			double f = i / (double) steps;
			double nx = X + dx * f, ny = Y + dy * f;
			if (edge && (int) nx == tx && (int) ny == ty) {
				return true; // at the edge of a tile it cannot stand on: there
			}
			if (!getWorld().isConnectedSpace(px, py, Z, nx, ny, Z)) {
				return false;
			}
			// Open air is not ground. Water and a hole pass the test above, which
			// is the flyer's, and a walker stops at the bank: the same two the
			// unstick reflex counts as terrain in the way (terrainBlockedAhead).
			net.hedinger.prototype.engine.Tile over = getWorld().getTile(nx, ny, Z);
			if (onFoot && over != null && over.stopsWalker()) {
				return false;
			}
			px = nx;
			py = ny;
		}
		return true;
	}

	// ---- reach: the walk to a target -----------------------------------------
	//
	// A target is something a walk gets to, or it is no target. A straight walk
	// is asked first (groundLineTo), and only when that fails the flood
	// (ReachFlood): a target past a pond is kept when a walk round the pond
	// gets there, and the body is steered round by the flood's tiles; a target
	// no walk reaches is not picked, and one already held is dropped. The same
	// for each thing a body walks to: quarry, carcass, host, ground, mate. Before
	// this a hunter stood at a bank and watched a grazer on the far side until
	// it was winded, and a grazer walked at grass across the water.

	/** What a body knows of the walk to the one target of a channel: asked
	 *  again when it or the target changes tile, and every
	 *  {@link #REACH_RECHECK} ticks in between. */
	private static final class Reach {
		static final byte NONE = 0, DIRECT = 1, ROUTED = 2, BLOCKED = 3;
		byte state = NONE;
		int fromC, fromR, toC, toR, lvl;
		long at;
		/** Where to walk now: the target, or the corner of the route to turn at. */
		double x, y;
	}

	/** How long an answer about a walk stands with both ends on their tiles. */
	@Unit("ticks")
	static final int REACH_RECHECK = 8;

	/** The walk to this body's quarry, the walk to its forage (a carcass, a
	 *  host, a tile of ground) and the walk to its mate. One each, because a
	 *  body holds one of each at a time: a cub a carcass and a quarry. */
	private final Reach preyReach = new Reach(), forageReach = new Reach(), mateReach = new Reach();

	/**
	 * The length in tiles of the walk from here to tile {@code (tx, ty)}:
	 * {@code dist} when a straight walk gets there, the flood's steps when one
	 * round what is in the way does, and {@code NaN} when none does within
	 * {@code maxSteps} (or the flood is spent for this tick, and the next scan
	 * asks again). For a scan: one flood serves each candidate it asks about.
	 */
	private double walkTo(int tx, int ty, double dist, int maxSteps, boolean toEdge) {
		if (lineTo(tx, ty, !isFlying(), toEdge)) {
			return dist;
		}
		int steps = getWorld().reach().steps((int) X, (int) Y, getLvl(), isFlying(), tx, ty, maxSteps, toEdge);
		if (steps == net.hedinger.prototype.engine.ReachFlood.DEFERRED) {
			reachDeferred = true;
		}
		return steps < 0 ? Double.NaN : Math.max(dist, steps);
	}

	/** Whether a walk gets from here to where {@code n} stands, or none is
	 *  needed: it is {@link #atHand}. */
	private boolean canWalkTo(NPC n) {
		return atHand(n) || !Double.isNaN(walkTo((int) n.getX(), (int) n.getY(), 0, Integer.MAX_VALUE, false));
	}

	/**
	 * Whether {@code n} is near enough to bite, eat off or mate with from
	 * here: the two bodies' half widths and the longest of the three reaches.
	 * A body is a tile or more across, so one at a bank is in reach of one
	 * across a stream a tile wide, and it needs no walk to get there.
	 */
	private boolean atHand(NPC n) {
		return n.getLvl() == getLvl() && distance(n.getX(), n.getY(), n.getZ()) <= (getSize() + n.getSize()) / 2.0
				+ Math.max(ATTACK_REACH, Math.max(CARRION_REACH, MATE_REACH));
	}

	/** {@link #aimAt} a body: at hand is in reach with no walk to ask about. */
	private boolean aimAt(Reach reach, NPC n) {
		if (atHand(n)) {
			reach.x = n.getX();
			reach.y = n.getY();
			return true;
		}
		return aimAt(reach, n.getX(), n.getY(), false);
	}

	/** A scan was left short by a spent flood and runs again on the next tick. */
	private boolean reachDeferred = false;

	/**
	 * Points {@code reach} at {@code (tx, ty)} and says whether a walk gets
	 * there. After a true, {@code reach.x, reach.y} is where to walk now: the
	 * point itself, or the furthest tile of the route that a straight walk
	 * reaches from here.
	 */
	private boolean aimAt(Reach reach, double tx, double ty, boolean toEdge) {
		int tc = (int) tx, tr = (int) ty, c = (int) X, r = (int) Y, l = getLvl();
		long now = getWorld().getTick();
		boolean same = reach.state != Reach.NONE && tc == reach.toC && tr == reach.toR && c == reach.fromC
				&& r == reach.fromR && l == reach.lvl;
		if (!same || (reach.state != Reach.BLOCKED && now - reach.at >= REACH_RECHECK)) {
			plan(reach, tc, tr, c, r, l, now, toEdge);
		}
		if (reach.state == Reach.BLOCKED) {
			return false;
		}
		if (reach.state != Reach.ROUTED) {
			reach.x = tx; // the point, not its tile's centre
			reach.y = ty;
		}
		return true;
	}

	private void plan(Reach reach, int tc, int tr, int c, int r, int l, long now, boolean toEdge) {
		boolean sameTarget = reach.state != Reach.NONE && tc == reach.toC && tr == reach.toR && l == reach.lvl;
		if (lineTo(tc, tr, !isFlying(), toEdge)) {
			reach.state = Reach.DIRECT;
		} else {
			net.hedinger.prototype.engine.ReachFlood flood = getWorld().reach();
			int steps = flood.steps(c, r, l, isFlying(), tc, tr, Integer.MAX_VALUE, toEdge);
			if (steps == net.hedinger.prototype.engine.ReachFlood.DEFERRED) {
				// Not answered this tick. Walk on as before -- to the corner
				// already held for this target, else straight -- and ask again
				// on the next tick: the keys are left stale on purpose.
				if (!(sameTarget && reach.state == Reach.ROUTED)) {
					reach.state = Reach.NONE;
				}
				return;
			}
			int n = steps < 0 ? 0 : flood.route();
			if (n == 1) {
				reach.state = Reach.DIRECT; // beside a tile it cannot stand on: there
			} else if (n < 2) {
				reach.state = Reach.BLOCKED;
			} else {
				// The furthest tile of the route a straight walk reaches. Tile 1
				// is the next one over, which a straight walk always reaches;
				// further ones are tried at doubling strides, and the next plan,
				// a tile on, looks again.
				int turn = 1;
				for (int i = 2; i < n; i *= 2) {
					if (!groundLineTo(flood.routeCol(i), flood.routeRow(i))) {
						break;
					}
					turn = i;
				}
				reach.state = Reach.ROUTED;
				reach.x = flood.routeCol(turn) + 0.5;
				reach.y = flood.routeRow(turn) + 0.5;
			}
		}
		reach.fromC = c;
		reach.fromR = r;
		reach.toC = tc;
		reach.toR = tr;
		reach.lvl = l;
		reach.at = now;
	}

	private void scanForage(long now) {
		forageScanAt = now;
		double best = 0;
		forageCol = -1;
		forageRow = -1;
		int r = (int) Math.ceil(LOS_RANGE);
		int cx = (int) X, cy = (int) Y, lvl = getLvl();
		for (int ty = cy - r; ty <= cy + r; ty++) {
			for (int tx = cx - r; tx <= cx + r; tx++) {
				double dist = len(tx + 0.5 - X, ty + 0.5 - Y);
				if (dist > LOS_RANGE) {
					continue; // the square's corners fall outside the sight circle
				}
				// Prune before touching the tile: vegetation tops out at VEG_MAX, so
				// nothing this far away can beat what we already hold no matter what
				// grows on it. Since the winner is decided by a strict >, skipping a
				// tile that can only tie or lose leaves the choice bit-for-bit
				// identical -- this is a speed-up, not an approximation.
				if (prize(net.hedinger.prototype.engine.Tile.VEG_MAX, dist) <= best) {
					continue;
				}
				net.hedinger.prototype.engine.Tile t = getWorld().isValid(tx, ty, getLvl())
						? getWorld().getTile(tx, ty, getLvl()) : null;
				double q = t == null ? 0 : tileScore(t, now);
				if (q <= 0) {
					continue;
				}
				double score = prize(q, dist);
				// Reachability is checked ONLY for a tile that would take the lead,
				// not for every candidate: the ray is the expensive part and the
				// running maximum improves a handful of times per scan. A tile
				// round a corner is scored by the walk to it, not the straight
				// line, and the flood is told how long a walk still takes the
				// lead, so it looks no further than that.
				if (score > best) {
					int worth = best <= 0 ? Integer.MAX_VALUE : (int) Math.floor(prize(q, 0) / best - 1);
					double walk = walkTo(tx, ty, dist, worth, true);
					if (!Double.isNaN(walk) && (walk == dist || prize(q, walk) > best)) {
						best = walk == dist ? score : prize(q, walk);
						forageCol = tx;
						forageRow = ty;
					}
				}
			}
		}
		if (forageCol >= 0 && !getWorld().isValid(forageCol, forageRow, lvl)) {
			forageCol = -1; // paranoia: never hand the mind a tile off the map
		}
	}

	/** True when this body is standing on ground of the kind it asked for -- which is
	 *  what arrival means for a tile that is not food: there is nothing to do on it
	 *  beyond being there. */
	private boolean onWantedTile() {
		return tileScoreAt((int) X, (int) Y, getWorld().getTick()) > 0;
	}

	/** {@link #tileScore} at a coordinate, or 0 off the map. */
	private double tileScoreAt(int col, int row, long now) {
		if (!getWorld().isValid(col, row, getLvl())) {
			return 0;
		}
		net.hedinger.prototype.engine.Tile t = getWorld().getTile(col, row, getLvl());
		return t == null ? 0 : tileScore(t, now);
	}

	/** Vegetation on a tile, or 0 if it is off the map or not walkable ground. */
	private double vegetationAt(int col, int row, long now) {
		if (!getWorld().isValid(col, row, getLvl())) {
			return 0;
		}
		net.hedinger.prototype.engine.Tile t = getWorld().getTile(col, row, getLvl());
		return (t == null || !t.isWalkable()) ? 0 : t.getVegetation(now);
	}

	/** The channels a body can hold at once, as {prox, bearing} sensor pairs. Each
	 *  one is a thing being kept track of; the waypoint is deliberately absent —
	 *  see {@link #limitAttention}. */
	private static final int[][] TRACKED_CHANNELS = {
			{ AgentIO.S_FORAGE_PROX, AgentIO.S_FORAGE_BEARING },
			{ AgentIO.S_PREY_PROX, AgentIO.S_PREY_BEARING },
			{ AgentIO.S_THREAT_PROX, AgentIO.S_THREAT_BEARING },
			{ AgentIO.S_ITEM_PROX, AgentIO.S_ITEM_BEARING },
			{ AgentIO.S_FIXTURE_PROX, AgentIO.S_FIXTURE_BEARING },
			{ AgentIO.S_BIGGER_PROX, AgentIO.S_BIGGER_BEARING },
	};

	/** Smallest and largest number of things any mind can keep track of. */
	@Unit("targets")
	public static final int TRACK_MIN = 1, TRACK_MAX = 5;
	/** Instructions of brain per extra thing tracked, past the first. */
	@Unit("instructions per extra target")
	public static final int TRACK_PER_INSTR = 12;

	/**
	 * How many targets this mind can hold at once, from the size of the brain
	 * driving it. A body with no mind tracks everything, since the limit is a fact
	 * about minds rather than about eyes.
	 *
	 * <p>Deriving it from program length rather than a gene of its own is the point:
	 * length already sets reaction time under a fixed instruction budget, so a longer
	 * brain now buys a wider attention span and pays for it in reflexes. Selection
	 * prices both ends of the same trade instead of being handed a free parameter.
	 */
	private int trackingSlots() {
		if (genome == null || genome.brain == null) {
			return TRACKED_CHANNELS.length;
		}
		int n = 1 + genome.brain.length() / TRACK_PER_INSTR;
		return Math.max(TRACK_MIN, Math.min(TRACK_MAX, n));
	}

	/**
	 * Blanks every tracked channel past what this mind can hold, nearest kept first.
	 *
	 * <p>Perception is not the scarce thing here — attention is. Everything in range
	 * was already computed; what a small brain lacks is somewhere to put it, so it
	 * ends up single-minded: a creature watching the grass under its nose may simply
	 * not have the room to also be watching the predator behind it. That is the cost
	 * of a short program, and the reason a long one is worth its slower reflexes.
	 *
	 * <p>Nearest-first is what a crowded mind keeps: deterministic, and it needs no
	 * policy a mind must evolve before it can see at all. Note what is NOT in the
	 * tracked set — kin. Including it collapsed the cohort outright (measured: 80
	 * down to the steward's floor by 45k ticks and never back), because in a herd
	 * the nearest thing is almost always a harmless neighbour, so kin crowded out
	 * both the grass and the predator and left creatures unable to feed or flee. The
	 * kin channel is a flocking gradient rather than a thing being tracked, and it
	 * costs nothing to carry, so it is exempt.
	 *
	 * <p>The waypoint is exempt. A mark is a <i>place</i>, not a target being kept
	 * track of — it does not move, so remembering it is not the same claim as
	 * watching something — and homing would be impossible if it expired the moment
	 * a creature walked out of range of it.
	 */
	private void limitAttention(double[] s) {
		int slots = trackingSlots();
		if (slots >= TRACKED_CHANNELS.length) {
			return;
		}
		// Rank by proximity: prox is 1/(1+dist), so larger is nearer, and 0 is
		// "nothing there" and never worth a slot. Ties break on channel order, which
		// is fixed, so the whole thing replays identically.
		int kept = 0;
		boolean[] keep = new boolean[TRACKED_CHANNELS.length];
		for (int pass = 0; pass < slots; pass++) {
			int best = -1;
			double bestProx = 0;
			for (int c = 0; c < TRACKED_CHANNELS.length; c++) {
				if (!keep[c] && s[TRACKED_CHANNELS[c][0]] > bestProx) {
					bestProx = s[TRACKED_CHANNELS[c][0]];
					best = c;
				}
			}
			if (best < 0) {
				break; // fewer things in range than slots to hold them
			}
			keep[best] = true;
			kept++;
		}
		if (kept == 0) {
			return;
		}
		for (int c = 0; c < TRACKED_CHANNELS.length; c++) {
			if (!keep[c]) {
				// Only a channel that HAD something counts as dropped: a blank one was
				// empty anyway, and reporting it as crowded out would be a lie.
				if (s[TRACKED_CHANNELS[c][0]] > 0) {
					attentionDropped.add(c);
				}
				s[TRACKED_CHANNELS[c][0]] = 0;
				s[TRACKED_CHANNELS[c][1]] = 0;
			}
		}
	}

	/** Names of the tracked channels attention had no room for last tick. */
	public java.util.List<String> attentionDropped() {
		java.util.List<String> out = new java.util.ArrayList<String>();
		for (int c : attentionDropped) {
			out.add(AgentIO.SENSOR_NAMES[TRACKED_CHANNELS[c][0]]);
		}
		return out;
	}

	/** How many targets this mind can hold at once (see {@link #trackingSlots}). */
	public int trackingCapacity() {
		return trackingSlots();
	}

	/** The standing intent's status, as an {@link AgentIO} INTENT_* value. */
	public double intentStatus() {
		return intentStatus;
	}

	/** True while this body is in the middle of an exchange with a partner. */
	public boolean isMating() {
		return matingWith != null;
	}

	/** Abandons any exchange under way. */
	private void breakOffMating() {
		matingWith = null;
		matingTicks = 0;
	}

	/**
	 * The nearest compatible partner in sight.
	 *
	 * <p>Scans the world directly rather than reading {@code targets}, which is the
	 * short, tile-local perception set and is not filled for a minded body at all --
	 * that is precisely why the old A_MATE could only ever fire at contact range,
	 * and why breeding was something creatures blundered into. Same guards as the
	 * prey and threat channels: this level, in line of sight, inside LOS_RANGE.
	 */
	private NPC nearestMate() {
		for (NPC n : targets.values()) { // what the pass saw, nearest first
			if (n == this || n.isDead() || n.isRemoved() || n instanceof Item || !canMateWith(n)
					|| !canWalkTo(n)) { // a partner across the water is no partner
				continue;
			}
			return n;
		}
		return null;
	}

	/**
	 * The mate intent: find a partner, walk to it, hold station together, and a
	 * child follows. {@code A_MATE} is the whole behaviour rather than a gate that
	 * only fires if a partner happens to already be in reach -- which is what made
	 * breeding accidental, since nothing ever went looking.
	 *
	 * <p>Flocking is deliberately NOT this. Seeking kin gathers a creature into the
	 * herd and does nothing else; a mind that wants to breed says so.
	 *
	 * <p>Returns the {@link AgentIO} INTENT_* status. Note that this is the one
	 * intent whose guards include the creature's OWN state -- too hungry or too
	 * recently bred both read as invalid, which tells a mind to go and eat instead.
	 * And its {@code done} is a true completion rather than the per-tick pulse
	 * grazing gives: a birth is discrete, and the cooldown it starts means the very
	 * next tick reads invalid, so a mind sees a done->invalid edge.
	 */
	private double mateIntent() {
		mateSteer = Double.NaN;
		if (genome != null && !genome.isSexual()) {
			// An asexual body never courts. Reproduction is still what A_MATE asks
			// for; the body just answers it alone. Reported invalid so a mind reads
			// "this intent is not going to close" and can go and do something else --
			// the budding itself is handled below, outside the courtship path.
			breakOffMating();
			return AgentIO.INTENT_INVALID;
		}
		if (!fertile()) {
			breakOffMating(); // too hungry, too soon, or not built to breed
			return AgentIO.INTENT_INVALID;
		}
		if (matingWith != null) {
			double reach = (getSize() + matingWith.getSize()) / 2.0 + MATE_REACH;
			boolean together = !matingWith.isDead() && !matingWith.isRemoved()
					&& distance(matingWith.getX(), matingWith.getY(), matingWith.getZ()) <= reach
					&& canMateWith(matingWith);
			if (together) {
				matingTicks++;
				if (matingTicks >= MATING_TICKS) {
					NPC partner = matingWith;
					breakOffMating();
					return reproduceWith(partner) ? AgentIO.INTENT_DONE : AgentIO.INTENT_INVALID;
				}
				return AgentIO.INTENT_PENDING; // the exchange, in progress
			}
			breakOffMating(); // partner left, died, or stopped being willing
		}
		// The mate scan rides the sense clock: rescanned on a full pass, and
		// held between them unless the held partner is gone or unwilling.
		// The partner is the nearest willing body the last pass saw, re-chosen
		// on the pass and the moment the held one is gone or turns unwilling.
		// That re-choice is now a walk over the dozen bodies the pass kept, no
		// census gather and no ray; it used to be a fresh walk over everyone
		// in range with a ray each, every tick for a body that wanted a mate
		// and had none willing.
		if (sensedThisTick || heldMate == null || heldMate.isDead() || heldMate.isRemoved()
				|| !canMateWith(heldMate)) {
			heldMate = nearestMate();
		}
		NPC p = heldMate;
		if (p == null) {
			return AgentIO.INTENT_INVALID; // nobody here to breed with
		}
		double reach = (getSize() + p.getSize()) / 2.0 + MATE_REACH;
		if (distance(p.getX(), p.getY(), p.getZ()) <= reach) {
			matingWith = p; // in reach: the exchange starts next tick
			matingTicks = 0;
		} else if (!aimAt(mateReach, p)) {
			heldMate = null; // no walk gets to it any more: the next pass looks again
			return AgentIO.INTENT_INVALID;
		} else {
			mateSteer = wrap(Math.atan2(mateReach.y - Y, mateReach.x - X) - D);
		}
		return AgentIO.INTENT_PENDING;
	}

	/** Fills the waypoint channel along the trail: proximity by the way left to
	 *  walk, on any level, and the bearing to the next tile back (the waypoint
	 *  itself on the last). Zeros when nothing is marked. */
	private void senseWaypoint(double[] s) {
		followTrail();
		if (wpLvl < 0) {
			s[AgentIO.S_WAYPOINT_PROX] = 0;
			s[AgentIO.S_WAYPOINT_BEARING] = 0;
			return;
		}
		double tx = wpX, ty = wpY;
		if (trailLen > 2) {
			int next = trail[trailLen - 2];
			tx = getWorld().hashCol(next) + 0.5;
			ty = getWorld().hashRow(next) + 0.5;
		}
		double left = Math.max(0, trailLen - 2) + len(tx - X, ty - Y);
		s[AgentIO.S_WAYPOINT_PROX] = 1.0 / (1.0 + left);
		s[AgentIO.S_WAYPOINT_BEARING] = wrap(Math.atan2(ty - Y, tx - X) - D) / Math.PI;
	}

	/** Adds the tile the body stands on to the trail, or cuts the trail back to
	 *  it when the body is on its own way again. Past {@link #TRAIL_MAX} tiles
	 *  the waypoint is forgotten. One compare on a tick the body did not change
	 *  tiles; a scan of at most {@code TRAIL_MAX} keys on one it did. */
	private void followTrail() {
		if (wpLvl < 0) {
			return;
		}
		int here = getWorld().hashCode(X, Y, Z);
		if (here < 0 || sameSpot(here, trail[trailLen - 1])) {
			return;
		}
		for (int i = trailLen - 2; i >= 0; i--) {
			if (sameSpot(trail[i], here)) {
				trailLen = i + 1; // back on its own way: the loop is cut
				return;
			}
		}
		if (trailLen > TRAIL_MAX) {
			forgetWaypoint(); // too far to find the way back
			return;
		}
		trail[trailLen++] = here;
	}

	/** Whether two trail keys are one place. A ramp is one place on two levels:
	 *  a body walks onto it from the floor below and off it on the floor above,
	 *  so its column and row on adjacent levels match when either key is the ramp. */
	private boolean sameSpot(int a, int b) {
		if (a == b) {
			return true;
		}
		net.hedinger.prototype.engine.World w = getWorld();
		if (w.hashCol(a) != w.hashCol(b) || w.hashRow(a) != w.hashRow(b)
				|| Math.abs(w.hashLvl(a) - w.hashLvl(b)) != 1) {
			return false;
		}
		return isRamp(w.getTile(w.hashCol(a), w.hashRow(a), w.hashLvl(a)))
				|| isRamp(w.getTile(w.hashCol(b), w.hashRow(b), w.hashLvl(b)));
	}

	private static boolean isRamp(net.hedinger.prototype.engine.Tile t) {
		return t != null && (t.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPUP
				|| t.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPDOWN);
	}

	private void forgetWaypoint() {
		wpLvl = -1;
		trailLen = 0;
	}

	/** Whether the body stands at its waypoint: within a tile of it, on its level. */
	private boolean atWaypoint() {
		return wpLvl >= 0 && wpLvl == getLvl() && len(wpX - X, wpY - Y) <= 1.0;
	}

	/** 1 if a one-tile step along {@code heading} lands on impassable ground, else 0. */
	private double blockedAt(double heading) {
		double nx = X + Math.cos(heading), ny = Y + Math.sin(heading);
		return getWorld().isStepConnected(X, Y, Z, nx, ny) ? 0.0 : 1.0;
	}

	/** True if the tile one step along the current heading is impassable terrain (a
	 *  wall, or -- for a non-flyer -- water or an open hole), as opposed to clear
	 *  ground where any standstill is a neighbour collision, not a terrain jam. */
	private boolean terrainBlockedAhead() {
		double nx = X + Math.cos(D), ny = Y + Math.sin(D);
		// Asked of the floor the step lands on: past a ramp's edge, this floor has
		// the rock or the hole the ramp runs into, and reading that as a jam had
		// the unstick reflex shove every body off the ramp it was walking up.
		int lvl = getWorld().stepLevel(X, Y, Z, nx, ny);
		if (!getWorld().isConnectedSpace(X, Y, Z, nx, ny, lvl)) {
			return true;
		}
		net.hedinger.prototype.engine.Tile t = getWorld().getTile(nx, ny, lvl);
		return t != null && !isFlying()
				&& (t.isWater() || t.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE);
	}

	/**
	 * The relative bearing (radians) to a named seek target, or {@code NaN} when the
	 * body cannot see one. Read off the body's own sensor vector, the one the
	 * mind's view is cut from: the mind is shown how far the target is and the
	 * body knows which way, and both are the same target -- there is no second
	 * view of the world behind the intent commands, only the direction withheld
	 * from a mind that cannot steer by it ({@link AgentIO#RETIRED_SENSORS}).
	 */
	private double seekBearing(int seekClass) {
		int prox;
		int bearing;
		switch (seekClass) {
		case AgentIO.SEEK_FORAGE:
			prox = AgentIO.S_FORAGE_PROX;
			bearing = AgentIO.S_FORAGE_BEARING;
			break;
		case AgentIO.SEEK_KIN:
			prox = AgentIO.S_KIN_PROX;
			bearing = AgentIO.S_KIN_BEARING;
			break;
		case AgentIO.SEEK_PREY:
			prox = AgentIO.S_PREY_PROX;
			bearing = AgentIO.S_PREY_BEARING;
			break;
		case AgentIO.SEEK_THREAT:
			prox = AgentIO.S_THREAT_PROX;
			bearing = AgentIO.S_THREAT_BEARING;
			break;
		case AgentIO.SEEK_ITEM:
			prox = AgentIO.S_ITEM_PROX;
			bearing = AgentIO.S_ITEM_BEARING;
			break;
		case AgentIO.SEEK_WAYPOINT:
			prox = AgentIO.S_WAYPOINT_PROX;
			bearing = AgentIO.S_WAYPOINT_BEARING;
			break;
		case AgentIO.SEEK_FIXTURE:
			prox = AgentIO.S_FIXTURE_PROX;
			bearing = AgentIO.S_FIXTURE_BEARING;
			break;
		case AgentIO.SEEK_WATER:
			prox = AgentIO.S_WATER_PROX;
			bearing = AgentIO.S_WATER_BEARING;
			break;
		case AgentIO.SEEK_BIGGER:
			prox = AgentIO.S_BIGGER_PROX;
			bearing = AgentIO.S_BIGGER_BEARING;
			break;
		default:
			return Double.NaN;
		}
		return sensors[prox] > 0 ? sensors[bearing] * Math.PI : Double.NaN;
	}

	/** Applies the actuator vector as engine intent (movement + gated actions). */
	/** This body's {@link #forageOnset}, read off its greed (1 with no genome). */
	double forageOnset() {
		return forageOnset(genome == null ? 1.0 : genome.greed);
	}

	/** Whether this body is feeding now, moving the latch first: on at its
	 *  onset, off once the gut is full. */
	boolean appetiteOpen() {
		if (hunger >= forageOnset()) {
			feeding = true;
		} else if (hunger <= PRED_FULL_HUNGER) {
			feeding = false;
		}
		return feeding;
	}

	/** Whether a seek names this body's food. Forage does when the body's forage
	 *  is food -- a quarry, a carcass, a host, or for a grazer the ground it asked
	 *  for when that ground is food; asked for as cover, shade or damp it is a
	 *  place, and wanting a place keeps no meal hours. A hunter's quarry is its
	 *  food under its other name too. */
	private boolean namesFood(int seekClass) {
		if (seekClass == AgentIO.SEEK_PREY) {
			return niche().hunts();
		}
		return seekClass == AgentIO.SEEK_FORAGE
				&& (niche().hunts() || niche().scavenges() || niche().drains()
						|| tileWanted == AgentIO.TILE_FOOD);
	}

	/** This body's walking pace, as a share of top speed: its lineage's
	 *  {@link Genome#pace}, or the seed's old amble with no genome. */
	double pace() {
		return genome == null ? 0.25 : genome.pace;
	}

	/** Whether this seek, with its target in sight, is a hunter after living
	 *  quarry -- the one goal besides flight the body runs flat out for. */
	private boolean chasesLivingQuarry(int seekClass) {
		return niche().hunts() && (seekClass == AgentIO.SEEK_PREY || seekClass == AgentIO.SEEK_FORAGE)
				&& huntPick != null && !huntPick.isDead() && !huntPick.isRemoved();
	}

	private void actFrom(double[] a) {
		// The body steers itself: at a target it can see, along its search walk,
		// to a mate. Turn is read no longer (its slot is rest's now). A steering value a program writes
		// breaks the way programs do: on the live world a hunter lineage carried
		// "act turn = R8", with the seed's drink threshold of 1.0 in R8, and every
		// one of them spun right on the spot whenever it had no goal. With no goal
		// a body that asks to walk keeps its heading.
		double t = 0;
		// The body's pace (see Genome.pace), never the mind's: a pace a program
		// writes breaks the way programs do. A_THROTTLE keeps one bit -- with no
		// goal named, above 0.02 it asks to walk on along the heading, at this
		// body's pace -- and its size is read no longer. A goal sets the pace
		// below.
		double throttle = clampUnit(a[AgentIO.A_THROTTLE]) > 0.02 ? pace() : 0;
		// Intent steering. A_SEEK names a kind of thing rather than a turn rate; when
		// the body can see one, it works out the turn. A
		// negative value means the same target repels instead of attracting, so
		// running from a threat and running at prey are the same instruction with a
		// different sign. Naming something absent changes nothing.
		double seekWish = a[AgentIO.A_SEEK];
		int seekClass = AgentIO.seekTarget(seekWish);
		boolean away = seekWish < 0;
		// A body goes after food only when its lineage's appetite says so: one
		// between meals that names its food goes nowhere for it, neither steering
		// at one in sight nor searching for one out of it. Running from food is
		// not foraging and is left alone.
		boolean feedingNow = appetiteOpen();
		boolean betweenMeals = !away && !feedingNow && namesFood(seekClass);
		if (betweenMeals) {
			seekClass = AgentIO.SEEK_NONE;
		}
		// Rest (see takeRest). While it rests nothing walks the body: no
		// throttle, no goal (water and flight included), no search, no walk to a
		// mate. What it does in place goes on.
		long now = getWorld().getTick();
		double restStatus = takeRest(a);
		boolean resting = now < restUntil;
		if (resting) {
			seekClass = AgentIO.SEEK_NONE;
			throttle = 0;
		}
		// A meal or a drink is a sitting. A body that swallowed last tick and is
		// still feeding stays at its food, and one mid-drink at water stays at
		// the water, until the gut or the thirst says it is done -- whatever pace
		// the mind set for getting there. Flight and a walk to a mate (below)
		// still take it away: a grazer eats with its head up.
		boolean sitting = ((ateLastTick && feedingNow) || (drinkingNow() && nearWater())) && !away;
		boolean pursuing = false; // the goal is named AND the body can see one
		boolean searching = false; // the goal is named and the body cannot see one yet
		boolean explored = false; // explore steered and moved the body this tick
		// A waypoint seek ends at the waypoint: the body stops there and the seek
		// is done, and writing it again keeps the body standing.
		boolean arrived = seekClass == AgentIO.SEEK_WAYPOINT && !away && atWaypoint();
		if (arrived) {
			throttle = 0;
		} else if (seekClass != AgentIO.SEEK_NONE) {
			double bearing = seekBearing(seekClass);
			if (!Double.isNaN(bearing)) {
				pursuing = true;
				// Flat out only after what runs: away from a threat in sight, or
				// after living quarry in sight if this body hunts. Anything else it
				// can see -- grass, a carcass, water, kin, a mate -- it walks to.
				throttle = (away || chasesLivingQuarry(seekClass)) ? 1.0 : pace();
				if (away) {
					bearing = wrap(bearing + Math.PI); // the far side of the same target
				}
				t = clamp(bearing / MAX_TURN, -1, 1); // as far around as one tick allows
			} else {
				// Wanting something you cannot see is a reason to go looking, not a
				// reason to stand still -- "forage" means find food, not merely walk
				// at food already in view. HOW to look is the lineage's to decide:
				// see explore. It walks the body itself, at the pace the mind's
				// throttle sets, so the generic steer-and-move below stands down.
				searching = true;
				throttle = pace();
				explored = !sitting && explore(throttle > 0.02 ? throttle * speed : 0);
			}
		}
		// Speed is the intent's and the gene's, no longer the mind's. How hard to
		// push is still the part of locomotion left to selection -- movement costs
		// the square of speed, so pace is where a lineage spends or saves its
		// living -- but it is selected as a gene (Genome.pace), which moves
		// smoothly, and not as a register a program writes, which breaks: the
		// body walks at its pace, runs flat out only from a threat or after
		// living quarry in sight, and stands still with no goal. A goal the body
		// itself cancels -- food between meals, below -- takes its pace with it.
		// Mating is a commitment, so while it has a partner it takes the wheel: a
		// creature walking to a mate is not also foraging, and one mid-exchange is
		// standing still. A_SEEK resumes the moment the intent goes invalid.
		boolean wantsMate = a[AgentIO.A_MATE] > 0.5;
		double mateStatus = wantsMate ? mateIntent() : Double.NaN;
		boolean mating = wantsMate && mateStatus == AgentIO.INTENT_PENDING;
		// A goal the appetite has just cancelled takes its pace with it. A mind that names its food
		// and sets its pace from what it sees has not said how hard to push for
		// nothing, and the seed hunter's chase rule ("flat out while prey is in
		// sight") reads no appetite at all -- measured on the seed 7 demo world,
		// grown hunters spent a quarter of their time full, ran on 29% of it with
		// prey in sight on 95% of those runs, and that was 29% of all their
		// travel energy, bought with no intake. So a body between meals that asked
		// for food rests. A walk to a mate is a goal of its own and keeps its pace;
		// so does running from a threat, which never names food in the first place.
		if (betweenMeals && !mating) {
			throttle = 0;
			lastThrottle = 0; // resting, not pinned: the unstick reflex reads this
		}
		// A body at its meal stands. The steer above aims at the food, and with
		// the food underfoot that bearing is noise: a hunter on its kill turned
		// as far as a tick allows, every tick, which read as a spin (on seed 7,
		// 47% of the ticks an adult hunter spent turning in place). A held
		// carcass in reach is a sitting too, eating this tick or waiting for
		// the gut to make room.
		if ((sitting || atHeldCarcass(seekClass)) && !mating && !away) {
			throttle = 0;
			lastThrottle = 0;
			t = 0;
		}
		if (mating && !resting && !Double.isNaN(mateSteer)) {
			t = clamp(mateSteer / MAX_TURN, -1, 1); // walk to the partner
			throttle = pace();
		}
		if (matingWith != null) {
			throttle = 0; // hold station: the exchange happens in place
		}
		java.util.Arrays.fill(actStatus, AgentIO.INTENT_IDLE);
		actStatus[AgentIO.A_REST] = restStatus;
		if (a[AgentIO.A_MARK] > 0.5) {
			if (wpLvl >= 0) {
				// One waypoint, kept until cleared: a held write does not drag it
				// along behind the body, and a second mark is refused.
				actStatus[AgentIO.A_MARK] = AgentIO.INTENT_INVALID;
			} else if (getWorld().hashCode(X, Y, Z) < 0) {
				actStatus[AgentIO.A_MARK] = AgentIO.INTENT_INVALID; // off the map: nowhere to remember
			} else {
				wpX = X; // remember here
				wpY = Y;
				wpLvl = getLvl();
				if (trail == null) {
					trail = new int[TRAIL_MAX + 1];
				}
				trail[0] = getWorld().hashCode(X, Y, Z);
				trailLen = 1;
				actStatus[AgentIO.A_MARK] = AgentIO.INTENT_DONE;
			}
		} else if (a[AgentIO.A_MARK] < -0.5) {
			forgetWaypoint(); // forget it
			actStatus[AgentIO.A_MARK] = AgentIO.INTENT_DONE;
		}
		interactIntent = a[AgentIO.A_INTERACT] > 0.5; // deliberately operate a fixture
		if (interactIntent) {
			// Pressed when a fixture is in reach -- the same reach the seek's press
			// reads off the sensed proximity -- and nothing to press otherwise.
			actStatus[AgentIO.A_INTERACT] = sensors[AgentIO.S_FIXTURE_PROX] >= 0.45
					? AgentIO.INTENT_DONE : AgentIO.INTENT_INVALID;
		}
		int call = AgentIO.callType(a[AgentIO.A_CALL]);
		if (call > 0) {
			actStatus[AgentIO.A_CALL] = call(call);
		}
		lastThrottle = throttle; // the pace the body took: the unstick reflex reads this
		if (!explored) {
			D = wrap(D + t * MAX_TURN); // steer
			// Throttle IS the desired speed: 0 is standing still, 1 is flat out at
			// the genome's top speed. There is no separate gear to engage — the
			// movement cost is quadratic in speed, so easing off is exactly how a
			// mind saves energy, and pushing hard is exactly what it pays for.
			if (throttle > 0.02) {
				move(throttle * speed, D);
			}
		}
		// Nothing here steers vertically. Changing level is the ground's business:
		// a ramp is floor that spans two levels and carries whatever walks across it,
		// so a mind reaches the cave the same way it reaches anywhere else -- by
		// walking there. A hole is a pit, and falling in one is a mistake, not a move.
		// Carrying the intent through to the act. A goal with one unambiguous thing to
		// do on arrival does it, so "forage" is a behaviour rather than half of one --
		// which is the whole reason an intent is worth an instruction. Only the
		// approach sense acts: fleeing a thing is not a reason to bite it.
		boolean chasing = pursuing && !away;
		// Arriving only grazes when the ground being sought is food. A body that asked
		// for cover and reached it has arrived, full stop -- there is nothing to eat
		// in a thicket, and the terminal act has to follow what was actually wanted.
		// A scavenger's forage is a body, not ground, so the tile-property gate does
		// not apply to it: there is no "wanted tile" underneath a carcass, and
		// requiring one meant a scavenger could steer to its food and then refuse to
		// eat it. What the gate is really for is not acting on ground that was asked
		// for as cover or as water, and that reasoning only concerns a grazer.
		// A hunter's forage is a living body, so arriving at it is a bite and never
		// a mouthful of grass — it is excluded here and answered by intentBite
		// below. Without that a minded hunter walked its quarry down and then
		// grazed the ground under it.
		boolean intentGraze = chasing && seekClass == AgentIO.SEEK_FORAGE && !v2NoEat
				&& !niche().hunts()
				&& (niche().scavenges() || tileWanted == AgentIO.TILE_FOOD);
		boolean intentTake = chasing && seekClass == AgentIO.SEEK_ITEM;
		// Either way of naming a quarry ends in the same act: SEEK_PREY says it
		// outright, and for a hunter SEEK_FORAGE means the same thing.
		boolean intentBite = chasing && !v2NoBite && (seekClass == AgentIO.SEEK_PREY
				|| (seekClass == AgentIO.SEEK_FORAGE && niche().hunts()));
		// Seeking a fixture and reaching it presses it: arriving IS the act,
		// so the intent carries through without the mind also having to hold
		// A_INTERACT high. In-reach is read off the same sensed proximity the
		// mind was shown (0.45 ~ just over a tile, the switch's own reach).
		boolean intentPress = chasing && seekClass == AgentIO.SEEK_FIXTURE
				&& sensors[AgentIO.S_FIXTURE_PROX] >= 0.45;
		if (intentPress) {
			interactIntent = true;
		}
		boolean eats = a[AgentIO.A_EAT] > 0.5;

		double eaten = 0;
		if ((eats || intentGraze) && feedingNow) { // the mouth keeps the same hours as the forage
			// "Forage" means the food THIS body eats. For a grazer that is the
			// vegetation underfoot; for a scavenger it is the carcass it walked to.
			// Routing both through the same intent is what lets a scavenger inherit
			// the forage behaviour every starter brain already has, instead of
			// needing a sensor and a policy of its own.
			// A parasite's mouth works on nothing here: it cannot graze and it
			// does not scavenge — its whole living is the host drain reflex
			// (parasiteFeed), which runs while it rides, hungry.
			// A hunter takes nothing HERE either: its mouth belongs on meat, and
			// letting it graze would hand it an income the scripted hunter has
			// never had. Its own kill is handled below, off the same ledger.
			// A grazer does not bite ground below its greed's line, on the way to
			// its target or anywhere else: a patch thin by its lineage's standard
			// is left, not finished. This is the half of the line that matters to
			// the range. A bite resets a tile's day-long rest (Tile.graze stamps
			// the tick), so a herd crossing and recrossing its own grazed-out
			// pocket held every tile in it at nothing for as long as it stayed --
			// measured, half of every herbivore's ticks on a tile past the cliff,
			// with the line honoured by the scan and not by the mouth.
			eaten = niche().scavenges() ? scavenge()
					: niche().drains() || niche().hunts() ? 0
							: standingUnderfoot() < leaveLevel() ? 0 : graze(grazeDemand());
			totalIntake += eaten;
		}
		eaten += feedingNow ? finishTheKill() : 0;
		ateLastTick = eaten > 0;
		if (eaten > 0 && hunger <= PRED_FULL_HUNGER) {
			// The meal ends on the mouthful that fills the gut. The latch used to
			// close at the next look, and a mouthful at the mouth's pace lands just
			// under the full line, which a tick's digestion lifts back over it:
			// the body found itself still feeding and took one more.
			feeding = false;
		}
		boolean ateItem = false;
		if (eats || intentTake) {
			ateItem = eatNearestItem(); // devour a food (or bite a hazard) in reach
		}
		if (eats) {
			actStatus[AgentIO.A_EAT] = eaten > 0 || ateItem ? AgentIO.INTENT_DONE : AgentIO.INTENT_INVALID;
		}
		spray(a[AgentIO.A_DEPOSIT] > 0.5);
		actStatus[AgentIO.A_DEPOSIT] = depositStatus;
		boolean bit = false;
		// The intent bites what it named. It used to bite whoever was nearest in
		// reach, which on open ground was the quarry and in a pack was a packmate:
		// five kin hunters seeded together beside a herd killed two of their own
		// and one grazer in a thousand ticks, each biting the brother between it
		// and its dinner. A deliberate A_ATTACK is still a lash-out at the nearest
		// body -- fighting is a policy a mind may hold -- but a hunter's mouth
		// feeds only on quarry, so a rival bitten on purpose takes the generic bite
		// and pays no meal.
		if (intentBite) {
			bit = biteQuarry();
		}
		if (a[AgentIO.A_ATTACK] > 0.5) {
			boolean lashed = attackNearest();
			bit = lashed || bit;
			attackNearestItem(); // smashing crates is a deliberate act, not a side
			// effect of running something down
			actStatus[AgentIO.A_ATTACK] = lashed ? AgentIO.INTENT_DONE
					: inBiteReach() ? AgentIO.INTENT_PENDING : AgentIO.INTENT_INVALID;
		}
		boolean bred = mateStatus == AgentIO.INTENT_DONE;
		boolean asexual = genome == null || !genome.isSexual();
		if (wantsMate && asexual) {
			// The body's whole answer for an asexual lineage: alone, whenever it can.
			// It will not court and does not care who is nearby. A womb body is
			// fertilised here, and its young come when the womb is full.
			bred = usesWomb() ? fertiliseAlone() : tryReproduce();
		}
		// A sexual body has no fallback: with nobody to court it simply waits. That is
		// what makes the two strategies genuinely different, rather than one being the
		// other plus a bonus.
		// How the intent went, for the mind to read next tick. DONE is the terminal
		// act actually firing -- grass eaten, a bite landed, an item taken -- not
		// merely arriving, with one exception: an item is done on arrival, taken or
		// not. A crate cannot be taken, and an item intent that reached one read
		// PENDING for as long as the body stood pressed against it, a goal in sight
		// that would never be reached; PENDING is a goal in sight and not yet
		// reached; INVALID is
		// the guards failing, which covers both "there is no such thing here" and "the
		// thing I was chasing is gone". Nothing reports a plain failure, because a
		// latched intent never finishes losing: see AgentIO.S_INTENT.
		if (resting && matingWith == null) {
			intentStatus = AgentIO.INTENT_IDLE; // resting: no goal is being worked on
		} else if (wantsMate && mateStatus != AgentIO.INTENT_INVALID) {
			intentStatus = mateStatus; // a commitment outranks a preference
		} else if (wantsMate && seekClass == AgentIO.SEEK_NONE) {
			intentStatus = mateStatus; // wanted to breed, and could not
		} else if (seekClass == AgentIO.SEEK_NONE) {
			intentStatus = AgentIO.INTENT_IDLE;
		} else if (arrived) {
			intentStatus = AgentIO.INTENT_DONE; // at the waypoint
		} else if (searching) {
			intentStatus = AgentIO.INTENT_INVALID;
		} else if ((intentGraze && eaten > 0) || (intentBite && bit) || (intentTake && (ateItem || itemInReach() != null))
				|| intentPress
				|| (chasing && seekClass == AgentIO.SEEK_FORAGE
						&& tileWanted != AgentIO.TILE_FOOD && onWantedTile())) {
			intentStatus = AgentIO.INTENT_DONE;
		} else {
			intentStatus = AgentIO.INTENT_PENDING;
		}
		actStatus[AgentIO.A_SEEK] = intentStatus; // the goal's own channel, read back through its act
		if (wantsMate) {
			actStatus[AgentIO.A_MATE] = asexual ? (bred ? AgentIO.INTENT_DONE : AgentIO.INTENT_INVALID)
					: mateStatus;
		}
		// A plain-language label for what this mind actually DID, so the viewer can
		// follow a minded creature and read its behaviour without opening the mind
		// inspector. Deliberately reports outcomes, not intent: a starter brain
		// holds eat and mate high permanently, so labelling the actuators would
		// read "mating" forever regardless of what the creature achieved.
		if (bit) {
			setAction("attacking", true); // an instant: latch it so it can be seen
		} else if (matingWith != null) {
			setAction("courting", false); // the exchange, visibly taking its time
		} else if (bred) {
			setAction("breeding", true);
		} else if (eaten > 0) {
			setAction("grazing", false);
		} else if (throttle > 0.02) {
			setAction(throttle > 0.7 ? "running" : "wandering", false);
		} else {
			// Rest is an act the mind asked for; a body with no goal only stands.
			setAction(resting ? "resting" : "idle", false);
		}
		// Grab: seize and carry a smaller neighbour while the actuator is high,
		// release the moment it drops (or the captive is gone).
		if (grabbing != null && grabbing.isRemoved()) {
			drop();
		}
		if (a[AgentIO.A_GRAB] > 0.5) {
			boolean held = grabbing != null;
			grabNearestSmaller();
			actStatus[AgentIO.A_GRAB] = grabbing == null ? AgentIO.INTENT_INVALID
					: held ? AgentIO.INTENT_PENDING : AgentIO.INTENT_DONE;
		} else {
			drop();
		}
		// Attach: latch onto and ride a larger host while the actuator is high, let
		// go when it drops. A rider self-releases; a captive stays held (release is
		// the captor's call, via drop()).
		if (a[AgentIO.A_ATTACH] > 0.5) {
			boolean riding = getAttachTarget() != null;
			attachToLarger();
			actStatus[AgentIO.A_ATTACH] = getAttachTarget() == null ? AgentIO.INTENT_INVALID
					: riding ? AgentIO.INTENT_PENDING : AgentIO.INTENT_DONE;
		} else if (chasing && seekClass == AgentIO.SEEK_FORAGE && niche().drains()) {
			// A parasite that reaches the host its forage intent names latches on:
			// arriving IS the act, exactly as pressing is for a fixture, so the
			// starter mind that merely forages can make this living at all. The
			// grip holds for as long as the intent does — a mind that switches to
			// water or to flight climbs off, which is how a riding parasite still
			// gets to a shore before its own thirst kills it.
			attachToLarger();
		} else if (getAttachTarget() != null && !isGrabbed()) {
			detach();
		}
		// Buck: the same struggle actuator, seen from the carrier's side. When we
		// are carrying riders (and not carried ourselves), struggling means trying
		// to shake them off -- which tires us and, per rider, builds up buck effort.
		if (getCarriedLoad() > 0 && getAttachTarget() == null && a[AgentIO.A_STRUGGLE] > 0) {
			buckRiders(clampUnit(a[AgentIO.A_STRUGGLE]));
		}
	}

	/**
	 * Makes a call of the given type in this body's own voice, if it can: not
	 * within {@link #CALL_PERIOD} of the last one, and not collapsed. It carries
	 * {@link #CALL_REACH} per unit of lean mass (at least {@link
	 * #CALL_MIN_REACH}) and costs {@link #CALL_COST} of the glycogen store.
	 */
	private double call(int type) {
		if (getWorld() == null || !canExert()) {
			return AgentIO.INTENT_INVALID; // collapsed bodies are silent (VITALS.md)
		}
		long now = getWorld().getTick();
		if (calledAt != Long.MIN_VALUE && now - calledAt < CALL_PERIOD) {
			return AgentIO.INTENT_PENDING; // still within the last call's period
		}
		calledAt = now;
		glycogen = Math.max(0, glycogen - CALL_COST * glycogenCapacity());
		getWorld().spawnEntity(net.hedinger.prototype.entities.Sound.call(
				this, callReach(), type, genome));
		return AgentIO.INTENT_DONE;
	}

	/** How far this body's call carries, in tiles. */
	public double callReach() {
		return Math.max(CALL_MIN_REACH, CALL_REACH * leanMass());
	}

	/** Shakes at riders clinging to this creature. Bucking costs energy every tick;
	 * for each voluntary rider it accumulates effort against that rider's grip
	 * (a smaller rider clings tighter, so it is far harder to throw). A rider whose
	 * grip is overcome is flung clear and cannot re-attach for a while. Its own
	 * grabbed captive (which it wants to keep) is never bucked. */
	private void buckRiders(double s) {
		glycogen -= s * BUCK_SELF_COST;
		if (glycogen < 0) {
			glycogen = 0;
		}
		for (net.hedinger.prototype.engine.Entity e : getWorld().getEntities()) {
			if (e.getAttachTarget() != this || e.isGrabbed() || e.isRemoved()) {
				continue; // not a voluntary rider of ours
			}
			e.addBuckPressure(s);
			double grip = BUCK_GRIP * (getSize() / e.getSize()); // smaller rider -> tighter grip
			if (e.getBuckPressure() >= grip) {
				e.detach(); // thrown clear (resets its buck pressure)
				if (e instanceof NPC) {
					((NPC) e).startAttachCooldown(BUCK_COOLDOWN);
				}
			}
		}
	}

	/** Grabs the nearest perceived smaller neighbour in reach (predatory seize). */
	private void grabNearestSmaller() {
		if (grabbing != null || getAttachTarget() != null || !canExert()) {
			return; // already engaged either way — or collapsed (VITALS.md)
		}
		for (NPC n : targets.values()) { // nearest-first (keyed by distance)
			if (n == this || n.isDead() || n.isRemoved()) {
				continue;
			}
			if (n.getSize() <= getSize() && grab(n)) {
				return;
			}
		}
	}

	/** Latches onto the nearest perceived larger neighbour in reach (hitch-hike). */
	private void attachToLarger() {
		if (getAttachTarget() != null) {
			return; // already riding something
		}
		for (NPC n : targets.values()) { // nearest-first
			if (n == this || n.isDead() || n.isRemoved()) {
				continue;
			}
			// Nothing rides a machine. The drone is armour plate and rotors: no
			// blood to drink, nothing a claw can hold, and — since it flies and
			// cannot be hurt — a free invulnerable taxi for whatever climbed on.
			//
			// The rule already existed on the SENSING side, in the host scan that
			// feeds the seek intent, so a parasite would never go LOOKING for a
			// drone. It was missing here, on the acting side, which is the half
			// that actually latches: any mind raising A_ATTACH beside a drone got
			// one regardless of what it had been hunting for. Guarding only the
			// search left the door open behind it.
			if (!n.isOrganic()) {
				continue;
			}
			// Parasites do not stack: a parasite never rides another parasite
			// (a chain of drains would bleed the bottom host through the pile).
			if (niche().drains() && nicheOf(n) != null && nicheOf(n).drains()) {
				continue;
			}
			// A parasite latches only on a host that meets its standard -- the same
			// line its host scan applies, so what it goes looking for and what it
			// will climb onto agree. Anything else that rides takes any body bigger
			// than itself: a hitchhiker is after a lift, not a meal.
			boolean bigEnough = niche().drains() ? bigEnoughHost(n) : n.getSize() > getSize();
			if (bigEnough && attachTo(n)) {
				return;
			}
		}
	}

	/** A grabbed captive's only outlet: it senses, then may struggle -- making
	 * itself costlier to haul while tiring itself -- and communicate (lay a
	 * distress pheromone). It cannot move, feed, fight, mate, or break free. */
	private void struggleWhileHeld() {
		if (mind == null || asleep()) {
			return; // a mindless captive just goes limp, and so does a sleeping one
		}
		senseInto(sensors);
		if (v2()) {
			mind.think(mindView(), acts2, status2);
			actuators[AgentIO.A_STRUGGLE] = 0.5; // struggle reflex
			actuators[AgentIO.A_DEPOSIT] = acts2[V_SCENT] >= 0 ? 1 : 0; // distress scent unless inhibited
		} else {
			mind.think(mindView(), actuators, actStatus);
		}
		double s = clampUnit(actuators[AgentIO.A_STRUGGLE]);
		if (s > 0) {
			if (getAttachTarget() instanceof NPC) {
				// Fighting makes the captive heavier to hold for its captor...
				((NPC) getAttachTarget()).drainGlycogen(getSize() * s * STRUGGLE_CARRIER_COST);
			}
			glycogen -= s * STRUGGLE_SELF_COST; // ...and exhausts the captive itself
			if (glycogen < 0) {
				glycogen = 0;
			}
		}
		// Communicate: even pinned, a captive can still lay pheromone -- a distress
		// marker other creatures could read.
		spray(actuators[AgentIO.A_DEPOSIT] > 0.5);
	}

	/**
	 * The spray act: a puff of pheromone if one was asked for, the body can
	 * exert, and the last puff is at least {@link #SPRAY_PERIOD} old -- and how
	 * that went, on the intent's four values, for the mind to read on
	 * {@link AgentIO#S_DEPOSIT}. A collapsed body cannot spray, as it cannot
	 * call.
	 */
	private void spray(boolean wanted) {
		if (!wanted) {
			depositStatus = AgentIO.INTENT_IDLE;
			return;
		}
		if (getWorld() == null || !canExert()) {
			depositStatus = AgentIO.INTENT_INVALID;
			return;
		}
		long now = getWorld().getTick();
		if (sprayedAt != Long.MIN_VALUE && now - sprayedAt < SPRAY_PERIOD) {
			depositStatus = AgentIO.INTENT_PENDING;
			return;
		}
		sprayedAt = now;
		depositPheromone(NEST_DEPOSIT * 0.25);
		depositStatus = AgentIO.INTENT_DONE;
	}

	/**
	 * The hunt's own bite: the quarry this tick's intent named ({@link #huntPick},
	 * the one body {@code edibleQuarry} and the prey channel agreed on), if it is
	 * in reach and a bite is due. Nothing else in reach is touched -- a packmate
	 * standing between a hunter and its dinner is not dinner. A body of a clade
	 * that does not hunt has no quarry channel to aim by and keeps the old
	 * behaviour, biting whatever it reached.
	 */
	private boolean biteQuarry() {
		if (!niche().hunts()) {
			return attackNearest(); // no quarry channel to aim by: a grazer's bite is a lash-out
		}
		NPC q = huntPick;
		if (q == null || q.isDead() || q.isRemoved() || !canExert()) {
			return false;
		}
		double reach = (getSize() + q.getSize()) / 2.0 + ATTACK_REACH;
		if (distance(q.getX(), q.getY(), q.getZ()) > reach || !biteDue()) {
			return false; // out of reach, or still between bites: the intent stays pending
		}
		lastBiteAt = age;
		wound(q); // damages and screams; the meal comes once the animal is dead
		return true;
	}

	/** Bites the nearest perceived neighbour if it is in reach: it takes damage
	 * (and dies once its health is gone) and the attacker gains a little energy.
	 * Returns true if a bite actually landed. */
	/** Whether a lash-out has a body to land on: the nearest perceived one,
	 *  alive and within the reach {@link #attackNearest} bites at, and this body
	 *  able to exert. What separates a bite still waiting on its period from one
	 *  with nothing to bite, for the attack's status. */
	private boolean inBiteReach() {
		NPC near = nearestPerceived();
		if (near == null || near == this || near.isDead() || !canExert()) {
			return false;
		}
		double reach = (getSize() + near.getSize()) / 2.0 + ATTACK_REACH;
		return distance(near.getX(), near.getY(), near.getZ()) <= reach;
	}

	private boolean attackNearest() {
		NPC near = nearestPerceived();
		if (near == null || near == this || near.isDead() || !canExert()) {
			return false; // a collapsed body can crawl, not fight (VITALS.md)
		}
		double reach = (getSize() + near.getSize()) / 2.0 + ATTACK_REACH;
		if (distance(near.getX(), near.getY(), near.getZ()) > reach) {
			return false;
		}
		// A hunter bites as a hunter. ATTACK_DAMAGE is the generic "anything can
		// lash out" constant, and routing a predator's hunting bite through it
		// was the whole of why the guild starved: they took 25 bites to a kill
		// where PRED_DAMAGE takes 5, and the measured intake showed it -- hunters
		// swallowed 0.074 units per thousand ticks against a grazer's 1.137. A
		// minded hunter now wounds with the same teeth as the scripted one, and
		// both are paid the same way: nothing for the bite, the carcass after.
		//
		// Only for a hunter, and only on quarry: a grazer lashing out is fighting,
		// not eating, and keeps the generic bite it always had -- and so does a
		// hunter biting a rival it is not starving enough to eat.
		//
		// And only while it would eat, the same appetite latch the hunt's own
		// bite answers to (a bite on an intent is never asked for between meals).
		// This path had no gate: a mind that held A_ATTACK high killed whatever
		// quarry came into reach, full or not. On the live world the best cave
		// hunter did -- a random line set attack to max(R8, carry) with the
		// seed's drink threshold of 1.0 in R8 -- and made 16 kills in 28k ticks,
		// five of them straight after being seen at hunger under 0.3. A full
		// hunter that lashes out now fights, with the generic bite.
		boolean hungry = !isMinded() || appetiteOpen();
		if (niche().hunts() && hungry && edibleQuarry(near, hunger >= STARVE_HUNGER)) {
			if (!biteDue()) {
				return false; // still between bites: the intent stays pending
			}
			lastBiteAt = age;
			wound(near); // damages and screams; the meal comes once the animal is dead
			return true;
		}
		// The same period governs a plain bite. A mouth can only work so fast, and
		// gating only the hunter's left a grazer lashing out killing in 27 ticks
		// where a hunter needed 364 — the worst animal in the world at killing
		// being the best at it. Four damage a second is a long, ineffectual gnaw,
		// which is what a grazer's bite should be.
		if (!biteDue()) {
			return false;
		}
		lastBiteAt = age;
		near.damage(ATTACK_DAMAGE, "combat");
		feed(BITE_ENERGY); // predation feeds the attacker — into the gut
		return true;
	}

	/** The reproduce actuator: mates with the nearest perceived compatible partner
	 * in reach (a crossover child inheriting both crossed minds); with no partner
	 * in reach it buds asexually instead. Reproduction is entirely brain-driven --
	 * nothing reproduces unless its mind fires this actuator. */
	private boolean reproduce() {
		if (!fertile()) {
			return false;
		}
		for (NPC n : targets.values()) {
			if (canMateWith(n)) {
				double reach = (getSize() + n.getSize()) / 2.0 + MATE_REACH;
				if (distance(n.getX(), n.getY(), n.getZ()) <= reach) {
					return reproduceWith(n); // sexual: crossover child
				}
			}
		}
		return tryReproduce(); // no compatible partner in reach -> bud asexually
	}

	/** Nearest living perceived neighbour (excluding self and inanimate items), or
	 * null. Items have their own dedicated sense/interaction path. */
	private NPC nearestPerceived() {
		if (mind != null) {
			// Named by the pass; between passes it stands while it lives. The
			// per-tick walk over the perceived list was a tenth of the tick.
			if (heldNear != null && (heldNear.isDead() || heldNear.isRemoved())) {
				heldNear = null;
			}
			return heldNear;
		}
		NPC near = null;
		double best = Double.MAX_VALUE;
		for (NPC n : targets.values()) {
			if (n == this || n.isDead() || n instanceof Item) {
				continue;
			}
			double d = distance(n.getX(), n.getY(), n.getZ());
			if (d < best) {
				best = d;
				near = n;
			}
		}
		return near;
	}

	/** Nearest interactable fixture (switch) in sight range on this level, or
	 *  null. Scans the world's entities rather than the perceived-creature
	 *  set, which is NPC-only by design -- furniture must never read as a
	 *  body -- and fixtures are few, so the sweep stays cheap. */
	private net.hedinger.prototype.entities.Switch nearestFixture() {
		net.hedinger.prototype.entities.Switch near = null;
		double best = LOS_RANGE;
		// Census walk: this level's switches — a handful, not the whole world.
		for (net.hedinger.prototype.entities.Switch sw : getWorld().census().switches(getLvl())) {
			if (sw.isRemoved()) {
				continue;
			}
			net.hedinger.prototype.engine.Entity e = sw;
			double d = distance(e.getX() + 0.5, e.getY() + 0.5, getZ());
			if (d < best) {
				best = d;
				near = sw;
			}
		}
		return near;
	}

	/** Nearest perceived inanimate {@link Item}, or null. */
	private Item nearestItem() {
		Item near = null;
		double best = Double.MAX_VALUE;
		for (NPC n : targets.values()) {
			if (!(n instanceof Item) || n.isRemoved()) {
				continue;
			}
			double d = distance(n.getX(), n.getY(), n.getZ());
			if (d < best) {
				best = d;
				near = (Item) n;
			}
		}
		return near;
	}

	/** Nearest item within interaction reach (touching + a small margin), or null. */
	private Item itemInReach() {
		Item item = nearestItem();
		if (item == null) {
			return null;
		}
		double reach = (getSize() + item.getSize()) / 2.0 + ATTACK_REACH;
		return distance(item.getX(), item.getY(), item.getZ()) <= reach ? item : null;
	}

	/** Eats the nearest food/hazard item in reach: food feeds, a hazard bites back.
	 *  Reports whether anything was actually taken, so an intent can say whether it
	 *  got what it went for. */
	private boolean eatNearestItem() {
		Item item = itemInReach();
		if (item != null && item.isEdible()) {
			item.beEatenBy(this);
			return true;
		}
		return false;
	}

	/**
	 * Takes one bite out of the nearest carcass in reach, if any. Returns the mass
	 * consumed, on the same scale {@link #graze} reports, so both feed the same
	 * intake counter.
	 *
	 * <p>The bite takes flesh off the one ledger and feeds it to the eater; it
	 * does nothing to the corpse's decay. Decay is time (and, in time, weather),
	 * and meat is what is edible: a body can be eaten to nothing and still lie
	 * there until its clock runs out, and a body can rot to nothing with every
	 * scrap of meat still on it. Eating used to advance the decay clock in step
	 * with the flesh, which folded the two into one number.
	 *
	 * <p>Which mouth this is decides which carcasses it will take at all -- see
	 * {@link #edibleCarrion}. A bite is paid at full rate whatever the freshness:
	 * a scavenger is paid for the meat it takes, and freshness decides only
	 * whether a HUNTER may take it.
	 */
	private double scavenge() {
		NPC carrion = carrionInReach();
		if (carrion == null) {
			return 0;
		}
		// A mouthful is a FRACTION of the body, so a big carcass is genuinely more
		// meals rather than merely a bigger number -- taken off the one flesh
		// ledger, so what a hunter already ate is not paid again, and a carcass
		// eaten out is cleared. Bites used to be priced by the whole body and
		// paid out against the corpse's decay clock instead of its flesh.
		// A mouthful is also no more than this mouth swallows in a tick
		// (swallowRate): the carcass sets how much there is, the eater how fast
		// it goes down, so a meal takes seconds rather than a blink.
		double mouth = swallowRate() / (FLESH_ASSIMILATION * LEAN_DENSITY);
		Mouthful bite = carrion.eatCarrion(Math.min(CARRION_BITE * carrion.carcassMass(), mouth),
				actsAsHunter() && !scavengesAsCub()); // a cub eats the turned meat too
		ingest(bite.energy(), FLESH_ASSIMILATION); // meat -> gut; satiation powers the body
		setAction("eating", true);
		return bite.mass();
	}

	/**
	 * The clade is a reproductive barrier on top of the genome's own similarity test: a
	 * grazer and a scavenger are not the same animal, whatever their markers say.
	 *
	 * <p>Without this a scavenger spends its scarce fertile ticks courting the far
	 * more numerous herbivores around it, and because the child is built by whichever
	 * parent closes the exchange, such a pairing yields a grazer either way --
	 * measured on seed 7, the one fertile scavenger in 40k ticks held a 99-tick
	 * courtship with a minded herbivore and produced nothing of its own kind. A
	 * niche that cannot breed true is not a niche.
	 */
	@Override
	protected double travelEfficiency() {
		return niche().travelFactor();
	}

	@Override
	public boolean canMateWith(NPC other) {
		if (other instanceof TestNPC t && t.clade != clade) {
			return false;
		}
		return super.canMateWith(other);
	}

	/** Whether this body hunts, honouring behaviour as an override the way
	 *  {@link #ecoClade} does: a scripted hunter's niche() reads its GENOME
	 *  clade, which the hardcoded hunting loop never sets. */
	private boolean actsAsHunter() {
		return behavior == Behavior.PREDATOR || niche().hunts();
	}

	/**
	 * A hunter's cub scavenges until it can hunt: it eats any carcass with meat
	 * on it, turned or not, and smells for one the way a scavenger does.
	 *
	 * <p>Without this a hunter's childhood was a trap almost nothing escaped.
	 * Growth is paid from surplus, and a cub's only food was fresh meat off a
	 * kill -- but a kill takes a body that can make one, and the bite scales with
	 * the hunter's size against its quarry's, so a 4 px cub against a grazer of
	 * eight does a third of an adult's damage and needs some twenty-six bites to
	 * bring one down. It could not hunt, so it could not eat, so it could not
	 * grow. Measured on the demo world: a cub needs about three gut-fulls to reach
	 * its adult body, ate 0.45 over a 4.3-day life, and one hunter in ninety-four
	 * born in the world ever grew up -- so no hunter lineage reached a second
	 * generation, and nothing about hunting could be selected on.
	 *
	 * <p>Scavenging is what young carnivores do, and it is the one food a body
	 * too small to kill can actually reach. Permission alone would not have been
	 * enough: a hunter's forage channel points at living quarry, so a cub allowed
	 * carrion would still only have eaten what it walked into. It points at the
	 * nearest carcass instead while one is in scent, and at quarry when none is.
	 *
	 * <p>Ends at adulthood. A grown hunter is back to fresh meat only, so the
	 * scavengers keep the back half of every corpse to the adults of their own
	 * niche, and a cub is a competitor for it only while it is a cub.
	 */
	private boolean scavengesAsCub() {
		return actsAsHunter() && isJuvenile();
	}

	/**
	 * Whether {@code n} is a carcass THIS mouth can eat -- a hard rule of the
	 * body's clade, not of its mind or any adaptable attribute. A hunter eats
	 * only a corpse with fresh meat still on it ({@link NPC#freshMeat}); once
	 * the body has turned it cannot gut it. A scavenger eats any corpse
	 * with meat on it, however old. A parasite lives off the living and eats
	 * nothing here. A carcass with no meat left is food to nobody.
	 */
	private boolean edibleCarrion(NPC n) {
		if (n == this || !n.isDead() || n.isRemoved() || n.meatLeft() <= 0) {
			return false;
		}
		if (scavengesAsCub()) {
			return true; // any meat at all, turned or not
		}
		if (actsAsHunter()) {
			return n.freshMeat() > 0;
		}
		return niche().scavenges();
	}

	/** The nearest carcass this body could bite right now, or null. Corpses only --
	 *  a scavenger has no way to kill, so a living body is not food to it. */
	private NPC carrionInReach() {
		if (getWorld() == null) {
			return null;
		}
		NPC best = null;
		double bestD = Double.MAX_VALUE;
		// Census walk: this level's corpses only.
		for (NPC n : getWorld().census().corpses(getLvl())) {
			if (!edibleCarrion(n)) {
				continue; // eaten out, or the wrong side of the turn for this mouth
			}
			double reach = (getSize() + n.getSize()) / 2.0 + CARRION_REACH;
			double d = distance(n.getX(), n.getY(), n.getZ());
			if (d <= reach && d < bestD) {
				bestD = d;
				best = n;
			}
		}
		return best;
	}

	/** Strikes the nearest item in reach: whittles a crate down (spilling food when
	 * it breaks), or takes a wound from a hazard. */
	private void attackNearestItem() {
		Item item = itemInReach();
		if (item != null) {
			item.beAttackedBy(this, ATTACK_DAMAGE);
		}
	}

	private static double clamp(double v, double lo, double hi) {
		return v < lo ? lo : (v > hi ? hi : v);
	}

	private static double clampUnit(double v) {
		return v < 0 ? 0 : (v > 1 ? 1 : v);
	}

	/**
	 * Blind exploration: walks the body to a point inside a neighbouring tile
	 * at {@code pace}, and picks the next point when it gets there.
	 *
	 * <p>The pick is the whole of the policy. The eight neighbours of the tile
	 * the body stands on are the candidates; each has to be ground this body
	 * can stand on ({@link net.hedinger.prototype.engine.Tile#isWalkable}, or
	 * flyable for a flier) and reachable from where it stands in one step
	 * ({@link net.hedinger.prototype.engine.World#isConnectedSpace}, which refuses a diagonal squeezed
	 * between two blocked orthogonals and a level change that is not a ramp's
	 * own slope), each asked of the floor the step lands on -- past a ramp's
	 * edge that is the next floor, so a ramp is ground like any other and the
	 * search walks up or down it. A wall, a hole or water is never picked, so the engine's
	 * collision test and the body's pin reflex are the backstop rather than
	 * the method. Each candidate is weighted by where it lies against the
	 * body's facing, a soft cone: full weight dead ahead, falling straight to
	 * nothing at {@code cast} radians either side, and nothing beyond. A
	 * narrow cast is a transect across empty ground, a wide one combs the
	 * patch it is in, and because the edge is a line rather than a step every
	 * value of the cast is a different walk, so selection climbs a slope and
	 * not a staircase. (It was first a bell, {@code exp(cos(angle) / cast)};
	 * drawn in one room at casts of 0.3, 1.0 and 2.0 the bell covered 92, 63
	 * and 42 distinct tiles in 1500 ticks against the cone's 93, 112 and 71,
	 * because a bell never says no to the tile behind.) One is drawn by
	 * weight, then a point inside it off the tile's edges. Facing is the way
	 * the body last walked, so straightness is a property of the cast and
	 * nothing else. When the cone holds no candidate -- a narrow cast facing a
	 * wall -- the one nearest the facing is taken, which walks the body along
	 * the wall rather than into it or off in a random direction.
	 *
	 * <p>Every draw is {@link net.hedinger.prototype.engine.Hash} of how many
	 * points this body has picked and whose body it is, under a salt per
	 * draw: deterministic, replayable, no draw on the world's stream. Boxed
	 * in -- no neighbour qualifies -- it stands and says so, and leaves the
	 * body to the pin reflex.
	 *
	 * @param pace tiles per tick to walk at; at zero or less the body holds
	 *             its point and does not move, which is a mind choosing to
	 *             stand still rather than a body that cannot
	 * @param cast half-width of the cone, radians: how far from its facing
	 *             the body will consider turning for its next tile
	 * @return whether it moved the body this tick
	 */
	protected boolean explore(double pace, double cast) {
		if (!exploreTargetStands()) {
			if (!pickExploreTarget(cast)) {
				return false;
			}
		}
		double dx = exploreX - X, dy = exploreY - Y;
		if (len(dx, dy) <= EXPLORE_ARRIVE) {
			if (!pickExploreTarget(cast)) {
				return false;
			}
			dx = exploreX - X;
			dy = exploreY - Y;
		}
		double bearing = wrap(Math.atan2(dy, dx) - D);
		D = wrap(D + clamp(bearing / MAX_TURN, -1, 1) * MAX_TURN);
		if (pace <= 0) {
			return false;
		}
		move(pace, D);
		return true;
	}

	/** {@link #explore(double, double)} with the cast the lineage was born
	 *  with, {@link Genome#searchCast}: the form a minded body searches in. */
	protected boolean explore(double pace) {
		return explore(pace, genome == null ? 1.0 : genome.searchCast);
	}

	/** The point explore is walking to, {x, y}, or null when it holds none.
	 *  Package-visible so the suite can pin where a pick lands. */
	double[] exploreTarget() {
		return Double.isNaN(exploreX) ? null : new double[] { exploreX, exploreY };
	}

	/** Whether the held point is still worth walking to: there is one, its
	 *  tile is still ground for this body, and the body is still next to it
	 *  (a body carried, fallen or shaken loose onto another tile picks afresh). */
	private boolean exploreTargetStands() {
		if (Double.isNaN(exploreX)) {
			return false;
		}
		int tc = (int) Math.floor(exploreX), tr = (int) Math.floor(exploreY);
		if (Math.abs(tc - (int) Math.floor(X)) > 1 || Math.abs(tr - (int) Math.floor(Y)) > 1) {
			return false;
		}
		return exploreGround(tc, tr);
	}

	/** Whether a tile is ground this body can be on and step to from here, on the
	 *  floor the step lands on ({@link net.hedinger.prototype.engine.World#stepLevel}):
	 *  past a ramp's edge that is the next floor, which is how explore takes a ramp. */
	private boolean exploreGround(int c, int r) {
		net.hedinger.prototype.engine.World w = getWorld();
		int lvl = w.stepLevel(X, Y, Z, c + 0.5, r + 0.5);
		if (!w.isValid(c, r, lvl)) {
			return false;
		}
		net.hedinger.prototype.engine.Tile t = w.getTile(c, r, lvl);
		if (isFlying() ? !t.isFlyable() : !t.isWalkable()) {
			return false;
		}
		return w.isConnectedSpace(X, Y, Z, c + 0.5, r + 0.5, lvl);
	}

	/** Draws the next point: a neighbouring tile by facing-weighted lot, then a
	 *  spot inside it. False, with no point held, when no neighbour qualifies. */
	private boolean pickExploreTarget(double cast) {
		int cc = (int) Math.floor(X), cr = (int) Math.floor(Y);
		double spread = Math.max(EXPLORE_MIN_SPREAD, cast);
		int[] cols = new int[8], rows = new int[8];
		double[] weight = new double[8];
		int n = 0, nearest = -1;
		double total = 0, nearestOff = Double.MAX_VALUE;
		for (int dr = -1; dr <= 1; dr++) {
			for (int dc = -1; dc <= 1; dc++) {
				if ((dc == 0 && dr == 0) || !exploreGround(cc + dc, cr + dr)) {
					continue;
				}
				// A diagonal is walked as a straight line between two points, and
				// that line crosses one of the two tiles beside it; so both have
				// to be ground as well, or the body cuts the corner of a hole.
				if (dc != 0 && dr != 0 && !(exploreGround(cc + dc, cr) && exploreGround(cc, cr + dr))) {
					continue;
				}
				double off = Math.abs(wrap(Math.atan2(dr, dc) - D));
				cols[n] = cc + dc;
				rows[n] = cr + dr;
				weight[n] = Math.max(0, 1 - off / spread);
				total += weight[n];
				if (off < nearestOff) {
					nearestOff = off;
					nearest = n;
				}
				n++;
			}
		}
		explorePicks++;
		if (n == 0) {
			exploreX = Double.NaN;
			exploreY = Double.NaN;
			return false;
		}
		if (total == 0) {
			weight[nearest] = 1; // nothing inside the cone: the ground nearest the facing
			total = 1;
		}
		double lot = net.hedinger.prototype.engine.Hash.unit(explorePicks, getID(), EXPLORE_TILE_SALT) * total;
		int pick = n - 1;
		for (int i = 0; i < n; i++) {
			lot -= weight[i];
			if (lot < 0) {
				pick = i;
				break;
			}
		}
		double span = 1 - 2 * EXPLORE_INSET;
		exploreX = cols[pick] + EXPLORE_INSET
				+ span * net.hedinger.prototype.engine.Hash.unit(explorePicks, getID(), EXPLORE_X_SALT);
		exploreY = rows[pick] + EXPLORE_INSET
				+ span * net.hedinger.prototype.engine.Hash.unit(explorePicks, getID(), EXPLORE_Y_SALT);
		return true;
	}

	private static double wrap(double a) {
		while (a > Math.PI) {
			a -= 2 * Math.PI;
		}
		while (a < -Math.PI) {
			a += 2 * Math.PI;
		}
		return a;
	}

	/** Forages for energy; when fertile, seeks a compatible partner and breeds
	 * sexually (a crossover child). Falls back to grazing/roaming otherwise. */
	private void thinkMater() {
		double intake = graze(grazeDemand());
		totalIntake += intake;
		if (fertile()) {
			NPC partner = findMate();
			if (partner != null) {
				double reach = (getSize() + partner.getSize()) / 2.0 + MATE_REACH;
				if (distance(partner) <= reach) {
					if (reproduceWith(partner)) {
						return;
					}
				} else {
					move(speed, Math.atan2(partner.getY() - Y, partner.getX() - X));
					return;
				}
			}
		}
		if (intake < grazeDemand() * 0.15) {
			roam(speed, turn); // patch thinning (or no partner) -> wander
		}
	}

	/** The nearest perceivable NPC this one can mate with, or null. */
	private NPC findMate() {
		mates = getTargets(mates, "", false);
		for (NPC other : mates.values()) {
			if (canMateWith(other)) {
				return other;
			}
		}
		return null;
	}

	/** True once a metabolic creature has everything eating can give it: the
	 *  glycogen past its breeding line, a gut full enough to lay fat down from,
	 *  and all the fat the body can carry -- so more grazing would only strip
	 *  the pasture. Below any of those it grazes on; at all of them it moves on.
	 *  It used to be glycogen alone, and a body whose children are built out of
	 *  fat then stopped eating with full glycogen and never bred again.
	 *  Always false for non-metabolic grazers (no glycogen store). */
	private boolean sated() {
		return metabolic && glycogen >= reproThreshold
				&& hunger <= NPC.FAT_STORE_BELOW && fat >= fatCap() - 1e-9;
	}

	/**
	 * The tile this grazer has decided to walk off, held until it stands on
	 * another. The line is crossed by a bite and the ground regrows from it,
	 * so without the commitment a slow bite never got away: regrowth lifted the
	 * tile back over the line within a few ticks, the grazer turned to settle
	 * on it again, and it stood at its line for good, eating only what grew
	 * while fresh grass stood a tile off.
	 */
	private net.hedinger.prototype.engine.Tile leavingTile;

	/** Grazes for energy and buds a mutated child once well-fed. When
	 *  {@link #vigilant} (the eco herbivore), it flees predators and herds. */
	private void thinkBreeder() {
		if (vigilant) {
			NPC threat = nearestThreat(THREAT_R);
			if (threat != null) {
				// Bolt: pick a waypoint directly away from the predator and run.
				// Fleeing pre-empts grazing/breeding — survival first.
				setAction("fleeing", false);
				roam(speed, turn, Math.atan2(Y - threat.getY(), X - threat.getX()));
				return;
			}
		}
		// A full creature stops cropping: grazing past glycogen just wastes the
		// intake and needlessly holds the grass down, so it grazes only when it
		// has room to fill. Nor does it bite ground it is walking off: a patch
		// thin by this lineage's standard is left, not finished -- the leave
		// decision comes before the bite, or a slow walker cropped its patch a
		// further sixth of a tile on the way out and crossed the cliff it was
		// leaving to avoid.
		net.hedinger.prototype.engine.Tile here = getWorld().getTile(X, Y, Z);
		if (leavingTile != here) {
			leavingTile = null; // off the tile it was leaving: the walk is done
		}
		boolean leaving = leavingTile != null || standingUnderfoot() < leaveLevel();
		if (leaving) {
			leavingTile = here;
		}
		double intake = sated() || leaving ? 0 : graze(grazeDemand());
		totalIntake += intake;
		if (tryReproduce()) {
			setAction("breeding", true);
			return;
		}
		if (sated()) {
			// Fully fed: drift off the patch and let the grass recover.
			setAction("sated", false);
			roam(speed, turn);
			return;
		}
		// The patch is thin by this lineage's standard -- its greed's line -- so
		// walk off it. This used to be "a bite returns under 15% of demand",
		// which is a tile grazed to nothing: every scripted grazer ate its patch
		// through the cliff below which the ground rests a day.
		if (leaving) {
			double herd = vigilant ? herdDir(HERD_R) : Double.NaN;
			if (!Double.isNaN(herd)) {
				setAction("herding", false);
				roam(speed, turn, herd); // regroup with kin
			} else {
				setAction("foraging", false);
				roam(speed, turn); // patch thinning -> find fresh grass
			}
		} else {
			setAction("grazing", false);
			settleOnPatch(); // stand over the patch being eaten, not on its seam
		}
	}

	/** Nearest living predator within {@code radius} (eco threat sense), or null.
	 *  Keys on {@link #ecoRole()} rather than raw size, so a herbivore flees
	 *  hunters — not merely larger herbivores. Scans proximity, not the
	 *  facing-gated perception set, so a predator can't sneak up from behind. */
	private NPC nearestThreat(double radius) {
		NPC best = null;
		double bestD = radius;
		// Census walk (see World.Census): the predators of this level only —
		// same level only, no fleeing a hunter a floor away.
		for (NPC t : getWorld().census().predatorsNear(getLvl(), X, Y, radius)) {
			if (t == this || t.isDead() || t.isRemoved()) {
				continue;
			}
			double d = distance(t.getX(), t.getY(), t.getZ());
			if (d < bestD) {
				bestD = d;
				best = t;
			}
		}
		return best;
	}

	/** Heading toward the centroid of kin (same eco role) within {@code radius},
	 *  or NaN when alone — a gentle cohesion pull, so a herd loosely aggregates
	 *  without clumping into a single dot. */
	private double herdDir(double radius) {
		double sx = 0, sy = 0;
		int k = 0;
		// Census walk: this level's prey — herd with kin you can actually reach.
		for (NPC t : getWorld().census().preyNear(getLvl(), X, Y, radius)) {
			if (t == this || t.isDead() || t.isRemoved()) {
				continue;
			}
			double d = distance(t.getX(), t.getY(), t.getZ());
			if (d > radius || d < 1e-6) {
				continue;
			}
			sx += t.getX();
			sy += t.getY();
			k++;
		}
		return k == 0 ? Double.NaN : Math.atan2(sy / k - Y, sx / k - X);
	}

	private boolean homing = false;

	/** Forages; when ready to breed, commits to homing and births at the nest. */
	private void thinkNester() {
		double intake = graze(grazeDemand());
		totalIntake += intake;
		if (!homing && glycogen >= reproThreshold && reproCooldown == 0) {
			homing = true; // commit -- don't flip back to foraging mid-trip
		}
		if (homing) {
			double home = nestDirection(NEST_SENSE_R);
			if (Double.isNaN(home) || sensePheromone() > 1.0) {
				// At (or in) the nest: reinforce the mark and breed here.
				depositPheromone(NEST_DEPOSIT);
				tryReproduce();
				net.hedinger.prototype.entities.Nest.claimAt(getWorld(), X, Y, Z);
				homing = false;
			} else {
				move(speed, home); // walk home up the pheromone gradient
			}
			return;
		}
		if (intake < grazeDemand() * 0.15) {
			roam(speed, turn);
		}
	}

	/**
	 * Hands a newborn the body traits its parent carries that the genome does not.
	 *
	 * <p>Most of what a body is comes from the genome and is inherited by being
	 * mutated and copied — size, speed, colour, senses, whether it flies. These are
	 * the rest: flags set on the body after it was built, by the world that seeded
	 * it or the warden that replaced it. They were being dropped, and silently,
	 * because each factory branch remembered a different subset of them. A minded
	 * child inherited none at all.
	 *
	 * <p>The clade is the one that mattered: a scavenger's child was born a grazer, so
	 * the niche could not grow no matter how well its parents ate. Corpse lifespan
	 * and predator-vigilance were dropped the same way for minded lineages. They
	 * are copied together here so that adding a body trait means adding it in one
	 * place rather than in four, and forgetting is not the default.
	 */
	private void passBodyTraitsTo(TestNPC child) {
		// The clade is NOT copied here: it rides in the genome now, so the child was born
		// with it. Copying it a second time would be a second source of truth, and
		// the one that silently wins whenever the two disagree.
		child.vigilant = vigilant; // a vigilant lineage stays predator-aware
		child.alwaysInteract = alwaysInteract;
	}

	// How hard a birth mutates its offspring is a per-lineage gene now
	// (Genome.mutationRate), so evolvability is itself under selection — meta-
	// evolution, bounded. Both offspring paths hand the parent's own rate to
	// Genome.child, which keeps the two ways of being born mutating alike.

	/** What a body of this adult mass costs to build, at the
	 *  {@link NPC#LEAN_DENSITY} price every unit of mass is bought at, when its
	 *  parents give it {@code fraction} of that body. Birth size carries
	 *  beginGrowth's floor of 1 and the same rounding {@code leanMass()} reads,
	 *  so the matter is priced as it will be weighed. */
	static double birthBodyCost(double adultMass, double fraction) {
		double born = Math.round(Math.max(1, fraction * adultMass * NPC.REF_SIZE));
		return LEAN_DENSITY * born / NPC.REF_SIZE;
	}

	/** The reference lineage's version, for fixtures and founder pricing. */
	static double birthBodyCost(double adultMass) {
		return birthBodyCost(adultMass, NPC.BIRTH_SIZE_FRACTION);
	}

	/** How much of a nominal childhood (the growth ceiling's, in ticks) a
	 *  founder provisions a child's LIVING for: the resting and travelling burn
	 *  of that span, on top of the meal it is born with. A child provisioned for
	 *  a quarter of it was born below the exhaustion floor and, if it was a hunter,
	 *  could not walk to the kill it needed. */
	@Unit("of a childhood")
	public static double PROVISION = 1.0;

	/**
	 * What a founder endows one child with, in ENERGY: the meal it is born
	 * digesting, and the resting burn and travel (at the body's top pace, which
	 * no creature actually holds -- deliberately high) of {@link #PROVISION} of
	 * a nominal childhood: its living, until it is feeding itself. The body is
	 * not in this sum: it is matter, and comes out of the parents' fat. Nor is
	 * the flesh it will put on: a child buys its own growth out of what it
	 * eats, which is the whole of why growing up takes minutes. Every term is
	 * read off the constant that already prices that thing.
	 *
	 * <p>The two ways of being wrong are not symmetric -- a lineage that asks
	 * too much per child has fewer of them and drift can walk the price down
	 * at its leisure, while a lineage that asks too little buries its young
	 * and has no descendants left to do any drifting. So a founder starts on
	 * the generous side of its own arithmetic.
	 *
	 * <p>The upkeep is the child's own resting burn ({@link NPC#restingBurn}),
	 * read off the genome it inherits: its metabolism and what its sight, its
	 * turning and its brain add. It used to be the bare Kleiber rate, which was
	 * near enough while founders' sight was drawn around the reference and
	 * stopped being so the moment it was not.
	 */
	public static double endowmentCost(double adultSize, Genome g) {
		double m = adultSize / NPC.REF_SIZE;
		double ticks = PROVISION * NPC.growthTicks(adultSize);
		double upkeep = NPC.restingBurn(g, m) * ticks;
		double travel = NPC.TRANSPORT_COST * m * g.speed * g.speed * ticks;
		return upkeep + travel;
	}

	/**
	 * Opens a newborn's ENERGY books out of what its parents hand over, and
	 * returns what the transfer actually consumed. The body itself is not
	 * bought here: it is matter, and it comes out of the parents' fat
	 * ({@link #settleBirth}). The identity this exists to hold: <b>what the
	 * child is worth equals what its parents lost</b> — its mass at the one
	 * price, plus the food in its gut, plus its glycogen, summing to what was
	 * handed over and never to a penny more or less. Nothing is minted (the
	 * old books gave every newborn a body and a gut nobody paid for, so a
	 * lineage of budders was a perpetual-motion machine) and nothing is burnt
	 * (a ceiling on glycogen used to throw away the surplus of a well-funded
	 * birth, which erased the entire advantage of pairing — a paired child and
	 * a budded one arrived holding the identical fraction of glycogen).
	 *
	 * <p>The endowment arrives in two forms, and the parents' {@link
	 * Genome#milk} decides the split: {@code milk} of it as a meal in the
	 * newborn's gut, the rest as glycogen. Both are the same energy the parents
	 * paid out of their glycogen -- the parent ate the meal that became the
	 * milk, so nothing is minted -- and the ledger counts a gut and a store
	 * alike. What the form changes is the newborn's first day: its mint runs on
	 * how full its gut is, so a calf endowed in glycogen alone mints nothing
	 * until its first mouthful lands and lives on a fixed sum while it looks
	 * for grass, and one endowed all in milk digests from its first tick but
	 * is born with an empty store, collapsed until the mint lifts it. It used
	 * to be glycogen alone, always -- "there is no way for a parent to put food
	 * in a gut but the way every other meal gets there" -- and every newborn
	 * started hungry at 1.0 with its mint stopped.
	 */
	private static double endow(TestNPC child, double paid, double milk) {
		double offer = Math.max(0, paid);
		double gut = NPC.GUT_PER_MASS * child.adultMass();
		double intoGut = Math.min(offer * Math.max(0, Math.min(1, milk)), gut);
		double intoGlycogen = Math.min(offer - intoGut, child.glycogenCapacity());
		child.hunger = gut > 0 ? Math.max(0, 1.0 - intoGut / gut) : 1.0;
		child.glycogen = intoGlycogen;
		return intoGut + intoGlycogen;
	}
	/**
	 * The birth transaction, both halves at once: the child's books are opened
	 * from what the parents offer, and each parent is then charged its share of
	 * exactly what the child took. What the child is worth — body, gut and glycogen
	 * — equals what the parents lost, across both of their books, to the penny.
	 *
	 * <p>A pair is therefore genuinely better off than a budder: two offers are
	 * pooled, a bigger child comes out, and none of the surplus is thrown away.
	 * Under the old ceiling both arrived holding the same fraction of glycogen and
	 * a mate bought nothing at all.
	 */
	@Override
	protected void settleBirth(net.hedinger.prototype.entities.NPC child,
			net.hedinger.prototype.entities.NPC partner) {
		if (!(child instanceof TestNPC kid)) {
			super.settleBirth(child, partner);
			return;
		}
		// The body first: matter, out of fat, from each parent in proportion to
		// the fat it holds -- so a lean parent can pair with a fat one and the
		// child is still whole. The lean mass is never touched: nobody dies of it.
		double mass = kid.bornMass();
		double myFat = fat, theirFat = partner == null ? 0 : partner.fat();
		double pooled = myFat + theirFat;
		if (pooled > 0) {
			double rest = mass - payBirthMass(mass * myFat / pooled);
			if (partner != null) {
				partner.payBirthMass(rest);
			}
		}
		// Then the book: its glycogen, out of the parents' glycogen.
		double mine = birthPayment();
		double theirs = partner == null ? 0 : partner.birthPayment();
		double offered = mine + theirs;
		// The form of the endowment is the parents' gene, averaged for a pair.
		double milk = partner == null ? milkShare() : (milkShare() + partner.milkShare()) / 2;
		double taken = endow(kid, offered, milk);
		// Only what the child could actually hold is charged, so a birth never
		// burns the remainder of a generous offer either.
		double share = offered > 0 ? Math.min(1.0, taken / offered) : 0;
		payBirth(mine * share);
		if (partner != null) {
			partner.payBirth(theirs * share);
		}
	}

	/** A budder bears its lineage's litter ({@link Genome#litterSize}); a
	 *  courting lineage, and a body with no genome, one at a time. */
	@Override
	protected int litterSize() {
		return genome == null || genome.isSexual() ? 1 : genome.litterSize();
	}

	/**
	 * The whole bill for a litter of {@code n}, against what this body holds:
	 * each young's body out of fat, and each one's full endowment
	 * ({@link #reproCost}) out of glycogen -- and never less than the breeding
	 * line, which is when a lineage breeds and not part of the price. So no
	 * young in a litter is opened with less than an only child would be, and a
	 * parent can spend its store down to the floor on one; that is its
	 * lineage's to weigh. An only child keeps the gate it always had.
	 */
	@Override
	protected boolean canAffordLitter(int n) {
		if (genome == null || n <= 1) {
			return true;
		}
		double adult = Niche.of(genome.clade).expressedSize(genome.size);
		double body = NPC.birthMass(adult, birthFraction());
		return fat >= n * NPC.fatForBody(body) && glycogen >= Math.max(reproThreshold, n * reproCost());
	}

	// ---- the womb ------------------------------------------------------------

	/** One young in the womb: its genome, fixed when the womb was fertilised,
	 *  the share of its adult body it is built at and the milk it is endowed
	 *  with (its parents' genes, averaged for a pair), its sire, and its depth. */
	private record Embryo(Genome genome, double share, double milk, int sire, int generation) {
	}

	/** The young this body carries; empty when the womb is not fertilised. */
	private final java.util.List<Embryo> embryos = new java.util.ArrayList<>();

	/** Whether this body breeds through a womb: every minded body with a genome
	 *  and the books to fill one. The scripted fixtures keep the old path. */
	boolean usesWomb() {
		return isMinded() && genome != null && metabolic;
	}

	/** How many young this body carries. */
	public int embryoCount() {
		return embryos.size();
	}

	/** Tops a fertilised womb up to what its young need, for scenarios that test
	 *  what a birth does and not how long a pregnancy takes. The young are born
	 *  on the next tick. */
	public TestNPC fillWomb() {
		if (wombFertile) {
			womb = wombCapacity;
		}
		return this;
	}

	/** A womb body can be fertilised whenever it is grown and its womb is empty:
	 *  age is the only gate. */
	@Override
	protected boolean fertile() {
		if (!usesWomb()) {
			return super.fertile();
		}
		return !isDead() && !isJuvenile() && !wombFertile;
	}

	/** A courting pair's exchange fertilises both wombs: each carries one young,
	 *  a crossover of the two, and bears it when its own womb is full. */
	@Override
	protected boolean reproduceWith(net.hedinger.prototype.entities.NPC partner) {
		if (!usesWomb() || !(partner instanceof TestNPC mate) || !mate.usesWomb()) {
			return super.reproduceWith(partner);
		}
		if (!canMateWith(partner)) {
			return false;
		}
		double share = (birthFraction() + mate.birthFraction()) / 2;
		double milk = (milkShare() + mate.milkShare()) / 2;
		int gen = Math.max(generation, mate.generation) + 1;
		conceive(java.util.List.of(new Embryo(Genome.child(genome, mate.genome, genome.mutationRate),
				share, milk, mate.getID(), gen)));
		mate.conceive(java.util.List.of(new Embryo(Genome.child(mate.genome, genome, mate.genome.mutationRate),
				share, milk, getID(), gen)));
		return true;
	}

	/** A budder fertilises its own womb: a litter of mutated copies, as many as
	 *  its lineage bears ({@link #litterSize}). */
	private boolean fertiliseAlone() {
		if (!fertile()) {
			return false;
		}
		java.util.List<Embryo> litter = new java.util.ArrayList<>();
		for (int i = 0; i < litterSize(); i++) {
			litter.add(new Embryo(Genome.child(genome, genome.mutationRate), birthFraction(), milkShare(),
					NO_ID, generation + 1));
		}
		conceive(litter);
		return true;
	}

	/** Fertilises the womb with {@code litter}: what it must hold before they
	 *  are born is each young's body at its price and its endowment. */
	private void conceive(java.util.List<Embryo> litter) {
		embryos.clear();
		embryos.addAll(litter);
		double need = 0;
		for (Embryo e : litter) {
			need += bodyEnergy(e) + reproCost();
		}
		wombCapacity = need;
		womb = 0;
		wombFertile = true;
	}

	/** The energy a young's body costs: the fat that builds it, at fat's density. */
	private static double bodyEnergy(Embryo e) {
		double adult = Niche.of(e.genome().clade).expressedSize(e.genome().size);
		return NPC.fatForBody(NPC.birthMass(adult, e.share())) * NPC.FAT_DENSITY;
	}

	/** Bears the young once the womb holds what they need. Each is built at its
	 *  share and endowed out of the womb, in the milk's split; whatever a young
	 *  cannot hold goes back to its mother's glycogen and then her fat, so the
	 *  books balance to the penny. No rest follows: the womb can be fertilised
	 *  again at once. */
	private void deliverIfDue() {
		if (!wombFertile || womb < wombCapacity || embryos.isEmpty()) {
			return;
		}
		double left = womb;
		for (Embryo e : embryos) {
			Genome childG = e.genome();
			double adult = Niche.of(childG.clade).expressedSize(childG.size);
			TestNPC child = brainedBreeder(X, Y, Z, childG);
			passBodyTraitsTo(child);
			child.beginGrowth(adult, e.share());
			child.withGeneration(e.generation());
			left -= NPC.fatForBody(child.bornMass()) * NPC.FAT_DENSITY;
			left -= endow(child, Math.min(reproCost(), Math.max(0, left)), e.milk());
			getWorld().spawnEntity(child);
			noteBirth(child, getID(), e.sire());
		}
		embryos.clear();
		womb = 0;
		wombCapacity = 0;
		wombFertile = false;
		if (left > 0) {
			double room = Math.max(0, glycogenCapacity() - glycogen);
			double toGlycogen = Math.min(left, room);
			glycogen += toGlycogen;
			fat += (left - toGlycogen) / NPC.FAT_DENSITY;
		}
	}

	@Override
	protected net.hedinger.prototype.entities.NPC spawnOffspring() {
		if (genome == null) {
			return null;
		}
		// Asexual: a mutated copy of this genome, born at the parent's spot. When the
		// genome carries a brain, Genome.child mutates the inherited program too.
		Genome childG = Genome.child(genome, genome.mutationRate);
		// How big to build it is the PARENT's gene, not the child's copy of it.
		double adult = Niche.of(childG.clade).expressedSize(childG.size);
		double share = birthFraction();
		if (fat < NPC.fatForBody(NPC.birthMass(adult, share))) {
			return null; // not the fat to build the body out of: no child, and nothing is charged
		}
		TestNPC child;
		if (behavior == Behavior.MINDED) {
			child = brainedBreeder(X, Y, Z, childG);
		} else if (behavior == Behavior.PREDATOR) {
			child = predator(X, Y, Z, childG);
		} else {
			child = behavior == Behavior.NEST ? nester(X, Y, Z, childG) : breeder(X, Y, Z, childG);
		}
		passBodyTraitsTo(child);
		child.beginGrowth(adult, share);
		// The books are opened in settleBirth, against what the parent is charged.
		return child.withGeneration(generation + 1);
	}

	@Override
	protected net.hedinger.prototype.entities.NPC spawnOffspring(net.hedinger.prototype.entities.NPC partner) {
		if (genome == null || partner.getGenome() == null) {
			return null;
		}
		// Sexual: a mutated crossover of both parents' genomes (including their
		// crossed minds, when both carry a brain), born at this spot.
		net.hedinger.prototype.entities.Genome childG =
				net.hedinger.prototype.entities.Genome.child(genome, partner.getGenome(), genome.mutationRate);
		// A pair builds its young at the average of what the two lineages would.
		double adult = Niche.of(childG.clade).expressedSize(childG.size);
		double share = (birthFraction() + partner.birthFraction()) / 2;
		if (fat + partner.fat() < NPC.fatForBody(NPC.birthMass(adult, share))) {
			return null; // between them the pair has not the fat to build the body out of
		}
		TestNPC child = behavior == Behavior.MINDED ? brainedBreeder(X, Y, Z, childG) : mater(X, Y, Z, childG);
		passBodyTraitsTo(child); // a pair breeds within its clade, so either parent's will do
		child.beginGrowth(adult, share);
		// A crossover child is one deeper than the more-advanced parent's lineage.
		int parentGen = generation;
		if (partner instanceof TestNPC tp) {
			parentGen = Math.max(parentGen, tp.generation);
		}
		return child.withGeneration(parentGen + 1);
	}

	/** Eats the substrate underfoot; wanders on once a patch is grazed down. */
	private void thinkGraze() {
		double intake = graze(grazeDemand());
		totalIntake += intake;
		// Stay and crop the patch down; only move on when it is nearly bare, so
		// grazing bores a clear depleted spot before the herbivore wanders off.
		if (intake < grazeDemand() * 0.15) {
			roam(speed, turn);
		} else {
			settleOnPatch();
		}
	}

	/**
	 * Eases a cropping body off the tile boundary toward the centre of the
	 * patch it is actually eating. A grazer halts wherever the roam happened
	 * to leave it -- uniformly across the tile, so half the time within a
	 * step of a grid line -- and grazing eats the tile under {@code floor(X,
	 * Y)}, which visually put bodies on the seam between their own depleted
	 * square and the neighbour's fresh one. The drift is slow (a stroll, not
	 * a step) and stops inside a small radius, so a settled body genuinely
	 * rests and the RNG stream quiets with it.
	 */
	private void settleOnPatch() {
		double dx = Math.floor(X) + 0.5 - X, dy = Math.floor(Y) + 0.5 - Y;
		if (len(dx, dy) > 0.12) {
			move(speed * 0.3, Math.atan2(dy, dx));
		}
	}

	/** Total vegetation this grazer has eaten (for assertions/overlay). */
	public double totalIntake() {
		return totalIntake;
	}

	/** Reacts to the single most salient perceived neighbour via the genome. */
	private void thinkGenome() {
		net.hedinger.prototype.entities.Genome.Action act = net.hedinger.prototype.entities.Genome.Action.IGNORE;
		NPC subject = null;
		double best = 0;
		for (NPC n : targets.values()) {
			net.hedinger.prototype.entities.Genome og = n.getGenome();
			if (og == null || n == this) {
				continue;
			}
			double sizeAdv = getSize() / Math.max(1e-6f, n.getSize());
			net.hedinger.prototype.entities.Genome.Relation r = genome.react(og, sizeAdv);
			if (r.strength() > best) {
				best = r.strength();
				act = r.action;
				subject = n;
			}
		}
		lastAction = act;
		if (subject == null) {
			roam(speed, turn);
			return;
		}
		switch (act) {
		case ATTACK:
		case AFFILIATE:
		case MATE:
			lockTarget(subject);
			chase(speed, turn);
			return;
		case FLEE:
			flee(speed, turn, subject, 0.25);
			return;
		default:
			roam(speed, turn);
		}
	}

	private net.hedinger.prototype.entities.Genome.Action lastAction =
			net.hedinger.prototype.entities.Genome.Action.IGNORE;

	/** The action this genome-driven NPC took on its last think (for tests/overlay). */
	public net.hedinger.prototype.entities.Genome.Action lastAction() {
		return lastAction;
	}

	/** Canonical action key for the hovering overlay glyph, or null if none. */
	public String actionKey() {
		if (isDead()) {
			return null;
		}
		// Two opposite things used to share one badge, and the comment saying so sat
		// right here: hauling a captive and being carried are not the same act, and
		// the one that tells you what you are looking at is which end of it a
		// creature is on.
		if (grabbing != null) {
			return "carry"; // this body is doing the carrying
		}
		if (getAttachTarget() != null && !isGrabbed()) {
			return "ride"; // aboard a host by its own choice, paying no fare
		}
		switch (behavior) {
		case GENOME:
			switch (lastAction) {
			case ATTACK:
				return "attack";
			case FLEE:
				return "flee";
			case MATE:
				return "mate";
			case AFFILIATE:
				return "affiliate";
			default:
				return null;
			}
		case GRAZE:
		case MATER:
			return "graze"; // no per-tick action label: these always forage
		case NEST:
			return homing ? "nest" : "graze";
		default:
			// Breeders, predators and the minded cohort all report what they
			// actually did last tick, so the glyph follows real behaviour rather
			// than the species. Predators and minded bodies previously fell through
			// here and showed nothing at all.
			return glyphFor(ecoAction);
		}
	}

	/** Maps a last-tick action label to a glyph key, or null for the unremarkable
	 *  ones (wandering, resting, prowling, sated, herding) — a badge over every
	 *  creature all the time would be noise rather than information. */
	private static String glyphFor(String action) {
		switch (action) {
		case "attacking":
			return "attack";
		case "breeding":
			return "mate";
		case "fleeing":
			return "flee";
		case "grazing":
		case "foraging":
			return "graze";
		case "hunting":
		case "starving":
			return "hunt";
		default:
			return null;
		}
	}

	public String ecoRole() {
		// The CLADE decides this, and nothing else does. A clade fixes what a
		// creature can digest, who it can breed with, and what it looks like -- so
		// it is the whole of what a creature is ecologically. How the body is
		// steered (a hardcoded loop, an evolved program, a hand-written controller)
		// changes none of those things and has no business in the census.
		//
		// This used to fall through to "" for anything minded, which made the
		// emergent cohort roleless: a herbivore with a brain was not counted as a
		// herbivore anywhere, and the steward held it in a separate cohort with
		// guardrails of its own. The same animal was governed one way with a brain
		// and another way without.
		//
		// A genome is what makes a body part of the ecosystem: it carries the clade,
		// it can breed, and it is subject to selection. The suite's bare fixtures --
		// a roamer, an inert block, a chaser -- have none, do not eat, and must stay
		// roleless so the steward never counts or trims them. Deliberately not gated
		// on `metabolic`: a scripted scavenger built for a test is still a
		// scavenger, and asking whether it burns energy answers a different question.
		var c = ecoClade();
		return c == null ? "" : c.wireName();
	}

	/**
	 * The same fact as {@link #ecoRole()} with its type still on: which clade
	 * this body is counted under, or null for the roleless fixtures. The
	 * string form exists for the wire (census payloads, cull orders); code
	 * that COMPARES roles should compare clades, so the compiler checks the
	 * name and a typo cannot silently empty a cohort.
	 */
	public Genome.Clade ecoClade() {
		if (genome == null) {
			return null;
		}
		// Behaviour is honoured as an override so the hardcoded hunting loop can
		// never disagree with the bucket it is counted under, whatever its genome says.
		return behavior == Behavior.PREDATOR ? Genome.Clade.PREDATOR : clade;
	}

	@Override
	public String getNpcTypeName() {
		return "TestNPC";
	}

	/** One-line state summary for the snapshot debug overlay. */
	public String debugLabel() {
		if (behavior == Behavior.GENOME) {
			StringBuilder s = new StringBuilder(lastAction.name().toLowerCase());
			if (getAttachTarget() != null) {
				s.append(" carried");
			}
			if (isDead()) {
				s.append(" dead");
			}
			return s.toString();
		}
		StringBuilder s = new StringBuilder(behavior.name().toLowerCase());
		if (behavior == Behavior.GRAZE) {
			s.append(" ate ").append(String.format("%.2f", totalIntake));
		}
		if (behavior == Behavior.BREEDER || behavior == Behavior.NEST || behavior == Behavior.MATER) {
			s.append(String.format(" e%.1f", getGlycogen()));
		}
		if (flying) {
			s.append(" fly");
		}
		if (heard) {
			s.append(" heard!");
		}
		if (grabbing != null) {
			s.append(" grabbing");
		}
		if (getAttachTarget() != null) {
			s.append(isGrabbed() ? " carried" : " riding");
		}
		if (isDead()) {
			s.append(" dead");
		} else if (health < 100) {
			s.append(" hp").append(health);
		}
		return s.toString();
	}

	@Override
	protected void releaseReferences() {
		super.releaseReferences();
		prey = null;
		mates = null;
		matingWith = null;
		preyTarget = null;
		huntPick = null;
		heldMate = null;
		heldHost = null;
		heldNear = null;
		carrionTarget = null;
		seenQuarry = null;
		if (attnBody != null) {
			java.util.Arrays.fill(attnBody, null);
		}
	}
}
