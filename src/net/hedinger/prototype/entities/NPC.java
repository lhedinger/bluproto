package net.hedinger.prototype.entities;

import net.hedinger.prototype.engine.Unit;
import java.awt.Color;
import java.util.Stack;
import java.util.TreeMap;

import net.hedinger.prototype.engine.Entity;
import net.hedinger.prototype.engine.ResourceManager;
import net.hedinger.prototype.engine.Utils;
import net.hedinger.prototype.engine.World;
import net.hedinger.prototype.engine.Perf;

public abstract class NPC extends Entity {
	// misc. variables
	protected boolean drawLine;
	protected boolean drawTrace;
	protected boolean drawPing;
	protected boolean drawLOS;

	// targeting variables
	protected double tX, tY, tZ;
	/** Ticks between this body's neighbourhood scans: always one of the two
	 *  clocks, {@link net.hedinger.prototype.engine.Scan#FAST} or
	 *  {@link net.hedinger.prototype.engine.Scan#SLOW}. */
	protected int SEARCH_FREQ;

	/** This body's scan period, for tests and the inspector. */
	public int scanPeriod() {
		return SEARCH_FREQ;
	}
	protected double LOS_RANGE; // max distance entity can see (tiles)
	protected double LOS_FOV; // max field of view (radians)
	protected int status;
	protected int size;
	/** Deliberate interact intent this tick (the A_INTERACT actuator, or a fixture's
	 *  standing order): what an intent-driven switch listens for. */
	protected boolean interactIntent = false;
	protected double speed = 0.04; // tiles/tick; sourced from the genome
	protected int turnRate = 5; // steering divisor; sourced from the genome
	protected int maxAge = 3000; // ticks before old age; sourced from the genome
	protected Color col = Color.ORANGE;

	// --- energy economy (opt-in: only entities that set `metabolic` take part) ---
	// Energy is in vegetation units: graze() feeds it, metabolism burns it each
	// tick, and an entity that hits zero starves. Real species leave `metabolic`
	// false, so their behaviour and determinism are untouched.
	protected boolean metabolic = false;
	protected double glycogen = 1.0;
	// Movement has no separate "gear": a creature simply chooses how fast to go
	// (its throttle, or a behaviour's chosen speed) and the movement cost below
	// prices that choice continuously. There is no sprint flag and no surcharge.

	// --- size-scaled energy model --------------------------------------------
	// Everything scales off a body-size factor, normalised so a reference-size
	// creature is 1.0. The reserve (glycogen, "fully fed") grows in proportion to
	// size, while the resting burn grows only with size^0.75 (Kleiber: a big body
	// burns more in absolute terms but less per unit mass). So a big creature's
	// bigger store outlasts a small one's — large animals fast longer between meals
	// — yet still need bigger meals to top up. Anchored so a reference creature
	// lasts a few minutes on full glycogen.
	/**
	 * One day of world time, in ticks: the world's one clock. Every biological
	 * duration in the simulation is a multiple of it, and the energy unit is
	 * defined as one day of resting burn for a reference body — so
	 * {@link #BASAL_RATE} is exactly {@code 1 / DAY}, and any store's size
	 * can be read straight off as "how many days of lying still it buys".
	 *
	 * <p>Scaling this scales the whole tempo of life coherently: a longer day
	 * is a slower world, not a differently-proportioned one. It is the single
	 * knob for that, which is why it is the one constant here expressed in
	 * ticks rather than in days.
	 *
	 * <p>2000 ticks is 60.6 s at 33 ticks/s — a minute, to the eye. That is
	 * also where the metabolism already sat before the clock was named: a full
	 * reference reserve burned down in almost exactly this span, so the energy
	 * unit had been a day of resting burn all along, by accident.
	 *
	 * <p>Build-time, deliberately. The durations derived from it stay
	 * individually tunable at runtime for experiments; moving the day itself is
	 * a decision about the world, and wants a rebuild and a fresh population.
	 */
	@Unit("ticks")
	public static final int DAY = 2000;

	/** Ticks in {@code days} of world time — the one conversion, so a duration
	 *  can be written in the unit biology quotes it in. */
	public static int days(double days) {
		return (int) Math.round(days * DAY);
	}

	/** Body size the energy model is anchored on (size factor 1.0 here). */
	@Unit("px radius")
	public static final double REF_SIZE = 8.0;
	/** Full energy reserve of a reference-size creature ("fully fed"). */
	@Unit("energy at mass 1")
	public static double GLYCOGEN_PER_MASS = 6.0;
	/** Resting energy/tick a reference-size creature burns — one energy unit
	 *  per {@link #DAY}, which is what makes the energy unit a day of lying
	 *  still. Every store can therefore be read as a fasting time straight off
	 *  its energy: {@link #GLYCOGEN_PER_MASS} of 6 is six days of lying still. */
	@Unit("energy/tick at mass 1")
	public static double BASAL_RATE = 1.0 / DAY;
	/** The neutral {@link Genome#metabolism}; a genome at this value is an
	 *  average burner, and mutations above/below it scale efficiency. */
	@Unit("gene value = pace 1")
	public static double META_REF = 0.02;

	// --- capability pricing ---------------------------------------------------
	// Sight, agility and a big brain are all metabolic tissue, and until now they
	// were free: a lineage could evolve keener eyes, a quicker turn or a longer
	// program at no cost, so those genes random-walked with nothing to hold them
	// and a "free" gene is a constant selection cannot move. Each is now a
	// surcharge on the resting burn, priced AT THE MARGIN around a reference
	// genome: a body at the defaults pays exactly the base rate, a keener/quicker/
	// bigger-brained one pays more, and a myopic/sluggish/simple one pays less. So
	// capability becomes a real trade a lineage can spend or save its living on,
	// which is what makes the body's attributes a factor in optimisation rather
	// than a free skin. All three scale with mass^0.75 like the base burn, because
	// they are tissue a bigger body carries more of. The magnitudes are tunable.
	/** Reference sight (the default genome's {@code losRange * losFov}); a body at
	 *  it pays no perception surcharge. */
	@Unit("tiles·rad")
	public static final double REF_SIGHT = 10.0 * (Math.PI * 0.5);
	/** Reference turn rate — the founder default, where agility costs nothing
	 *  extra. */
	@Unit("")
	public static final double REF_TURN = 5;
	/**
	 * What cold costs an endotherm: the resting burn it adds per degree below
	 * its comfort band, for a bare body of mass 1, as a share of the basal
	 * rate. A warm-blooded body holds its temperature by burning, and loses
	 * heat through its surface, so the cost scales with mass to the two
	 * thirds against a basal burn of mass to the three quarters -- small
	 * bodies suffer cold more, which is Bergmann's rule for free. Scaled by
	 * the lineage's thermogenesis (an ectotherm pays nothing and is as slow
	 * as the air instead) and by what its coat keeps in. At a tenth, a bare
	 * endotherm ten degrees under its band burns double.
	 */
	@Unit("of the basal rate per degree C")
	public static double COLD_BURN = 0.1;
	/**
	 * What heat costs in water: how much faster the thirst clock runs per
	 * degree above the comfort band, for a bare body. Above its band a body
	 * holds its temperature by evaporating, which is water the air's own
	 * deficit does not account for; a coat holds the heat in and doubles the
	 * price at full insulation. At a twentieth, a bare body ten degrees over
	 * its band spends half again the water. Every lineage pays this, the
	 * ectotherm as the endotherm: an overheating body cools or dies either
	 * way, and here it cools.
	 */
	@Unit("of the thirst rate per degree C")
	public static double HEAT_THIRST = 0.05;
	/** Energy/tick per unit of sight area beyond the reference, at mass 1. It
	 *  was five times this: at the reference field of view a tile of range cost
	 *  about 1.6% of the resting burn, so the far end of a founder's sight
	 *  (8..32 tiles) cost a third again of the burn. Now that price buys five
	 *  tiles, about 0.3% of the resting burn each. */
	@Unit("energy/tick per tile·rad")
	public static double PERCEPTION_BURN = 1.0e-6;
	/** The light a body always has to see by, even where the rasters read
	 *  none: a floor under the light the eye's law reads. None; a cave with no
	 *  hole is pitch dark and nothing sees in it, which is the night niche's
	 *  edge, where a hunter hunts by sound. 1 would make every eye a day eye
	 *  in any light, which is what every eye was before the light was read. */
	@Unit("share of the sky")
	public static double SIGHT_AMBIENT = 0.0;
	/** The light a night eye is priced at: the shade under a thicket. The eye
	 *  joins the perception burn's sight product as the sight it keeps in this
	 *  light against what the default eye keeps, so a night eye pays more
	 *  everywhere and a dim one less, and the default pays exactly nothing. */
	@Unit("share of the sky")
	public static final double SIGHT_PRICE_LIGHT = net.hedinger.prototype.engine.Climate.LIGHT_THROUGH_COVER;
	/** Energy/tick per turn-rate step beyond the reference, at mass 1. */
	@Unit("energy/tick per step")
	public static double AGILITY_BURN = 5.0e-6;
	/** The floor a body's total burn cannot drop below, as a fraction of its
	 *  size-based base — so a blind, sluggish, brainless lineage still pays to
	 *  exist and the capability savings cannot drive burn to zero. */
	@Unit("of base burn")
	public static double CAPABILITY_FLOOR = 0.5;
	/**
	 * Energy per unit of LEAN tissue ({@code REF_SIZE} = 1), the same figure
	 * both ways. It is what a metabolic body pays per unit of mass it grows,
	 * what a wound that took flesh is mended at, what a parasite is paid for the
	 * flesh it drinks, and what every mouth is paid per unit of carcass it
	 * takes. One figure on both sides of every transfer, so nothing in the
	 * chain can mint energy: a body is worth exactly what was put into it, and
	 * everything anyone eats was bought with grass by someone.
	 *
	 * <p>A body is worth what it weighs, so the meal tracks the quarry rather
	 * than the effort: an animal that takes twice as many bites to bring down is
	 * not twice as nutritious, it is just slower to eat. This replaced a flat
	 * per-bite payout, under which a mouse and an animal the hunter's own size
	 * were worth exactly the same (measured: 2.49 either way).
	 *
	 * <p>Sized so a body is a meal, not a snack: a reference lean mass is three
	 * gut-fills ({@link #GUT_PER_MASS}), so the fresh half of a lean medium corpse
	 * fills one same-size hunter and half of a second, and a fat one
	 * ({@link #FAT_CAP}) half as much again. The same figure is what growing up costs -- a child buys two
	 * thirds of its lean mass out of what it eats -- which is why grazing and
	 * digestion ({@link #ASSIMILATION_RATE}) are paced to pay for it in minutes.
	 */
	@Unit("energy per mass")
	public static double LEAN_DENSITY = 31.76;
	/**
	 * Energy per unit of FAT, the material a body stores its surplus in and
	 * draws back on when the gut runs dry.
	 *
	 * <p>Its own constant because fat and lean tissue are not the same stuff:
	 * fat carries roughly six times the energy a gram of wet muscle does --
	 * adipose about 33 kJ/g against lean meat's 5.5, muscle being three
	 * quarters water -- and that is the ratio here. It sat at
	 * {@link #LEAN_DENSITY}, waiting on carcasses that mixed a body's fat into
	 * its meat; a mouthful now prices the two apart ({@code eatCarrion}), so
	 * the real ratio can stand. Full fat stores ({@link #FAT_CAP}) hold about
	 * three months of a resting body's burn instead of a fortnight, a fat
	 * carcass is the richer meal, and a newborn built out of fat
	 * ({@link #fatForBody}) takes a fraction of its own mass in it.
	 */
	@Unit("energy per mass")
	public static double FAT_DENSITY = 6 * 31.76;

	/*
	 * Assimilation: how much of a meal actually crosses the gut wall.
	 *
	 * Nothing that eats absorbs all of what it swallows. Flesh is close to the
	 * animal doing the eating and goes across almost whole; plant matter is
	 * mostly structure an animal has no enzyme for, and the greater part of it
	 * passes through. That difference, and not a rule about clades, is why a
	 * grazer eats all day and a hunter eats once: the same gutful is worth
	 * four times as much to the one as to the other.
	 *
	 * What does not cross is egesta, and it is not lost. It drops where the
	 * animal fed and fertilises that ground, so nutrients cycle continuously
	 * instead of only at death, and a herd enriches the range it works.
	 */
	/** Share of PLANT energy that crosses the gut wall; the rest is egesta. */
	@Unit("of plant energy swallowed")
	public static double PLANT_ASSIMILATION = 0.20;
	/** Share of FLESH energy that crosses the gut wall; the rest is egesta. */
	@Unit("of flesh energy swallowed")
	public static double FLESH_ASSIMILATION = 0.85;
	/**
	 * Fertility the ground gets back per unit of food energy that passed
	 * through an animal without being absorbed -- dung.
	 *
	 * <p><b>Off (0) for now, pending a re-evaluation.</b> Nothing draws
	 * fertility back out of a tile, so dung was a one-way ratchet: every
	 * mouthful raised the ground it was eaten on, a grazed tile climbed to the
	 * 1.0 cap and stayed there, and pasture could never run out. On the live
	 * seed it turned the +3 sky level's rocky ground from a mean fertility of
	 * 0.06 to 0.74, and a predator-free herd there grew to 794 on it. The
	 * egesta path ({@code ingest} into {@code enrich}) is kept whole, and the
	 * scenario that pins it runs it at the old rate.
	 *
	 * <p>The old rate, 0.0037, priced matter the same however it reached the
	 * ground: a body that rots returns {@code ROT_FERTILITY} (0.10) per unit of
	 * mass, and a unit of mass is {@link #LEAN_DENSITY} (27) of energy, so a
	 * unit of energy is 0.0037 either way. Still tunable at runtime from the
	 * constants panel.
	 */
	@Unit("fertility per energy")
	public static double EGESTA_FERTILITY = 0.0;
	/**
	 * What building tissue costs over and above what the tissue will hold.
	 *
	 * <p>Laying down a unit of flesh is work: the energy in the finished tissue
	 * is not the energy it took to assemble it, and the difference leaves as
	 * heat. So a body pays {@code SYNTHESIS_COST} times {@link #LEAN_DENSITY}
	 * for each unit it grows or mends, and an eater gets
	 * {@link #FLESH_ASSIMILATION} of {@code LEAN_DENSITY} back out of it. Round
	 * trips through a body therefore lose about two units in five, which is
	 * where the trophic pyramid comes from and why conservation is an
	 * inequality rather than a knife-edge equality.
	 */
	@Unit("of the tissue's own energy")
	public static double SYNTHESIS_COST = 1.35;

	// --- growth: born small, grow into the genome's body ----------------------
	/**
	 * The REFERENCE fraction of its adult body a creature is born at — what a
	 * lineage carries before drift moves it, and what a body without a genome
	 * uses.
	 *
	 * <p>How big to build a child is a decision, not a constant, so the live
	 * value is {@link Genome#birthSize} and the parents' copy of it is what a
	 * birth reads. The trade it opens is a real one and points both ways: a big
	 * newborn costs its parents more fat, so they breed less often, but it
	 * spends less of its life small — less time as easy prey, with a smaller
	 * reach and a smaller reserve — and reaches breeding sooner. A small one is
	 * cheap and quick to save up for, and then has a long childhood to survive.
	 * Which of those pays is a question about the world a lineage lives in, and
	 * therefore a question for selection rather than for this file.
	 */
	@Unit("of adult size")
	public static double BIRTH_SIZE_FRACTION = 0.35;
	/**
	 * Growth in body radius per tick — the well-fed CEILING, not a guarantee. The
	 * distance to travel, and therefore the length of the nominal childhood,
	 * scales with how big the adult body is: a small grazer is grown in seconds,
	 * the largest possible body takes the longest. At {@link Genome#SIZE_MAX}
	 * (20) the climb from birth size is 13 units, or ~1970 ticks — about one
	 * minute at 33 ticks/s, the shortest childhood such a body can have. A
	 * metabolic grower pays {@link #LEAN_DENSITY} for each step's flesh and slows
	 * to what its surplus affords, so real childhoods stretch with scarcity.
	 */
	@Unit("px radius/tick")
	public static double GROWTH_RATE = 0.0066;

	/** Adult body this creature is growing toward; 0 for a body that does not grow. */
	protected double adultSize = 0;
	/** Continuous size while growing — {@link #size} is this, rounded, because the
	 *  body radius itself is an integer. */
	protected double grownSize = 0;
	/** The radius this body actually started at, in px: its parents' decision,
	 *  and the matter they paid for. Kept because it is a fact about this body
	 *  and not derivable from its own genome — how big it was born is something
	 *  that happened TO it. */
	protected double bornSize = 0;

	/**
	 * Starts this body as a juvenile that will grow into {@code adult}. The
	 * size-derived economy (glycogen, burn, collision reach, what can eat it) follows
	 * the CURRENT body, so a juvenile is genuinely small: cheaper to run, but a
	 * smaller reserve and easy prey.
	 */
	protected void beginGrowth(double adult) {
		beginGrowth(adult, BIRTH_SIZE_FRACTION);
	}

	/** As {@link #beginGrowth(double)}, but born at {@code fraction} of the adult
	 *  body — the parents' decision, and what they were charged for. */
	protected void beginGrowth(double adult, double fraction) {
		adultSize = adult;
		grownSize = Math.max(1, adult * fraction);
		bornSize = grownSize;
		size = (int) Math.round(grownSize);
		lifespan = lifespanFor(adult / REF_SIZE);
	}

	/**
	 * Ticks this body gets before old age takes it: its lineage's
	 * {@link Genome#maxAge} — a life at the reference body and the reference
	 * pace — scaled by the two things that actually set the length of one.
	 *
	 * <p><b>Mass buys time</b>, as {@code mass^0.25}: the same exponent the rest
	 * of the economy already runs on, because capacities grow with mass while
	 * the Kleiber burn only grows with {@code mass^0.75}. It is what already
	 * makes a big body fast longer between meals, and it is the same reason a
	 * big body lasts longer in years.
	 *
	 * <p><b>Pace spends it</b>, as {@code 1/eff}: a body running every rate at
	 * {@code eff} times the reference wears out {@code eff} times sooner. That
	 * is the rate-of-living trade, and it is why a fast metabolism is not
	 * simply free — measured, a fast burner already breeds worse than the
	 * reference on good ground, because income is limited by how fast a mouth
	 * finds food rather than by how fast a gut can take it; this stops it being
	 * free in years as well.
	 *
	 * <p>Anchored on the ADULT body, like {@link #glycogenCapacity()}: how long
	 * a lineage lives is a fact about the animal it grows into, not about how
	 * big it happens to be today. A body with no genome keeps the {@code -1}
	 * that means it never dies of age.
	 */
	protected int lifespanFor(double adultMass) {
		if (genome == null) {
			return -1;
		}
		double eff = Math.max(1e-6, genome.metabolism / META_REF);
		double span = genome.maxAge * Math.pow(Math.max(1e-9, adultMass), 0.25) / eff;
		return (int) Math.max(1, Math.round(span));
	}

	/**
	 * Ticks a body of adult radius {@code adult} spends growing up WHEN NOTHING
	 * slows it: the climb from birth size to full size at the {@link #GROWTH_RATE}
	 * ceiling. The NOMINAL childhood — a metabolic grower pays for its flesh and
	 * stretches this when food is short — and still the right figure for the
	 * clocks derived from it (rot, breeding cadence), which want the lineage's
	 * intrinsic scale rather than one individual's luck. Linear in adult size,
	 * and therefore linear in mass, since {@link #leanMass()} is just size
	 * normalised to {@link #REF_SIZE}.
	 *
	 * <p>Exposed because rotting is pinned to it — a body takes as long to return
	 * to the world as it took to build. Deriving both from these two constants
	 * keeps that relationship true when either is tuned, instead of leaving a
	 * second magic number to drift out of step.
	 */
	public static int growthTicks(double adult) {
		return (int) Math.round((1 - BIRTH_SIZE_FRACTION) * adult / GROWTH_RATE);
	}

	/** Ticks a body of adult radius {@code adult} takes to rot away once its
	 *  fresh meat has turned, in air at its floor's own temperature:
	 *  {@link #ROT_SPAN} childhoods. The one rule the body and the suite read. */
	public static int rotTicks(double adult) {
		return (int) Math.round(ROT_SPAN * growthTicks(adult));
	}

	/** The adult body this creature is still growing toward, or 0 when it is
	 *  not growing — in TILES, matching {@link #getSize()}'s wire convention
	 *  (the raw fields are in pixels). Growth is deterministic
	 *  ({@link #GROWTH_RATE} pixels per tick, clamped at the adult body), so
	 *  the observation seam can hand a viewer the target and let it
	 *  extrapolate the size itself. */
	public double getGrowthTarget() {
		return adultSize > 0 && grownSize < adultSize
				? adultSize / ResourceManager.tileSize : 0;
	}

	/**
	 * How far this corpse has rotted, 0 (just died) to 1 (gone). A living body
	 * reports 0. Age counts down from 0 to {@code -deathspan} once dead, so this
	 * is simply how far through that it has fallen.
	 */
	public double decayProgress() {
		if (age >= 0 || deathspan <= 0) {
			return 0;
		}
		return Math.min(1.0, -age / (double) deathspan);
	}

	/** Snaps a growing body to its adult size at once — no economy is charged, so
	 *  this is a fixture convenience (a scenario that wants a grown body without
	 *  ticking one up), NOT something the living world does: there, flesh is grown
	 *  a priced step at a time. */
	protected void finishGrowth() {
		if (adultSize > 0) {
			grownSize = adultSize;
			size = (int) Math.round(grownSize);
		}
	}

	/** True while this body is still growing into its adult size. */
	public boolean isJuvenile() {
		return adultSize > 0 && grownSize < adultSize;
	}

	/** How grown this body is, 0..1; 1 for anything fully grown or that never grows. */
	public double maturity() {
		return adultSize <= 0 ? 1.0 : Math.min(1.0, grownSize / adultSize);
	}
	/**
	 * Movement cost coefficient: a creature pays
	 * {@code TRANSPORT_COST * mass * v^2} every tick, where {@code v} is the ground
	 * it actually covered that tick — kinetic energy, so speed is charged as a
	 * square rather than a flat toll per tile.
	 *
	 * <p>The square is what makes speed genuinely expensive. Cost per TICK rises
	 * with v², so cost per TILE rises linearly with v: going twice as fast costs
	 * four times as much per tick and twice as much per tile. A creature that
	 * merely wants to cover ground is therefore better off going slowly, and speed
	 * has to buy something real — escaping, or catching — to be worth its price.
	 * There is deliberately no separate sprint gear: a creature just chooses how
	 * fast to move and this prices the choice continuously, at every speed, rather
	 * than only above a threshold.
	 *
	 * <p>Anchored so a reference-size creature moving at about the founder speed
	 * (0.05 tiles/tick) pays roughly its own resting rate again — the same
	 * break-even the earlier flat model had — while a genuinely fast one now pays
	 * several times over rather than merely proportionally.
	 */
	@Unit("energy/tick at mass 1, speed 1")
	public static double TRANSPORT_COST = 0.625;

	/** This creature's clade ("herbivore", "predator", ...), or "" for
	 *  species outside the eco simulation. Virtual so the engine's per-tick
	 *  census can bucket bodies without knowing their concrete classes. */
	/** A body is bound by terrain: it cannot end a tick inside a wall, whatever
	 *  put it there. See {@link net.hedinger.prototype.engine.Entity#boundToTerrain}. */
	@Override
	protected boolean boundToTerrain() {
		return true;
	}

	public String ecoRole() {
		return "";
	}

	/**
	 * Whether this body is made of meat — the one question every appetite in
	 * the world is really asking. Living things answer yes; a machine answers
	 * no, and by answering no drops out of the prey channel, the host search,
	 * the carrion scan and the mating test all at once.
	 *
	 * <p>Asked as a property of the body rather than tested with an
	 * {@code instanceof} at each appetite, because "is that food?" is a fact
	 * about the thing being looked at, not about the looker: a machine has to
	 * be inedible to every appetite there is, including the ones a future diet
	 * invents. A hunter that could learn to bite the drone is a hunter that
	 * starves chewing on steel.
	 */
	public boolean isOrganic() {
		return true;
	}

	/** Body-size factor, 1.0 at {@link #REF_SIZE}; drives every energy scale.
	 *  Falls back to the reference when no size is set.
	 *
	 *  <p>Public because a body's mass is a fact about it that other creatures act
	 *  on — a predator has to weigh its quarry to know what the meal is worth. */
	public double leanMass() {
		double s = size > 0 ? size : REF_SIZE;
		return s / REF_SIZE;
	}

	/**
	 * Everything this body is hauling, in the same units as {@link #leanMass()} so
	 * the two simply add up.
	 *
	 * <p>A load is not a separate bill — it is just extra mass. Whatever a carrier
	 * is holding makes it heavier, and being heavier is already expensive through
	 * the one channel that prices mass: movement. So hauling costs exactly what it
	 * should, when it should. Standing still holding something is nearly free
	 * (only the grip, if the thing is an unwilling captive), and walking off with
	 * it costs in proportion to how much of it there is and how fast you go.
	 *
	 * <p>{@code carriedLoad} accumulates {@code getSize()}, which is in tiles,
	 * while {@code leanMass()} is normalised to {@link #REF_SIZE} — hence the
	 * conversion. Flying counts a load heavier: holding a body up in the air is
	 * harder than dragging it along the ground.
	 */
	protected double carriedMass() {
		double load = getCarriedLoad() * ResourceManager.tileSize / REF_SIZE;
		return isFlying() ? load * FLIER_CARRY_MULTIPLIER : load;
	}

	/** Size factor of the body this creature is growing INTO, 1.0 at
	 *  {@link #REF_SIZE}. Falls back to the current body for anything that does not
	 *  grow. */
	protected double adultMass() {
		double s = adultSize > 0 ? adultSize : (size > 0 ? size : REF_SIZE);
		return s / REF_SIZE;
	}

	/**
	 * "Fully fed" glycogen ceiling: the store grows with size, so a big body banks
	 * more and can go longer between meals (but needs more food to top up).
	 *
	 * <p>Anchored on the ADULT body, deliberately. Growth is a physical change —
	 * how much a body burns, how far it reaches, what can eat it — and pinning the
	 * the store to the grown body keeps the whole reproduction economy (born-fed level,
	 * breeding threshold, breeding cost, and a hunter's "sated" line, all of which
	 * are fractions of this) identical to what it was before creatures grew.
	 * A juvenile-sized store would instead have silently re-gated breeding on maturity
	 * and left young hunters unable ever to count as sated.
	 */
	public double glycogenCapacity() {
		return GLYCOGEN_PER_MASS * adultMass();
	}

	/** What this body's lineage asks per offspring — its
	 *  {@link Genome#reproCostFraction} of the (size-scaled) glycogen, so the
	 *  price is a property of the body and the lineage rather than of how full
	 *  the gut happens to be this tick. What backs it is glycogen alone (see
	 *  {@link #reserves()}). Public because birth conservation is audited
	 *  against it. What is actually handed over is {@link #birthPayment()}. */
	public double reproCost() {
		return genome != null ? genome.reproCostFraction * glycogenCapacity() : reproCost;
	}

	/** Food energy still undigested in the gut: the complement of
	 *  {@link #gutRoom()}, in the same units {@link #feed} consumes. What the
	 *  mint runs on, but not wealth a body can spend: only what has crossed the
	 *  gut wall is that. */
	public double gutEnergy() {
		return (1 - hunger) * GUT_PER_MASS * adultMass();
	}

	/**
	 * Everything this body holds that a child can be made out of: its banked
	 * glycogen, and nothing else.
	 *
	 * <p>The gut used to count too, and that was the crossed-books problem: a
	 * meal is food an animal has not digested yet, and handing it to a newborn
	 * moved energy across the gut wall without it passing through any gut. The
	 * parent paid in gut units and the child received in glycogen, so the same
	 * energy was worth more on the other side of the transaction. A parent now
	 * pays for a child out of what it has actually assimilated, which is the
	 * only book a body can spend from anyway.
	 */
	public double reserves() {
		return Math.max(0, glycogen);
	}

	/**
	 * What this body actually hands over for a child right now: its lineage's
	 * price, or everything it holds if that is less. The breeding gate is the
	 * line ({@code reproFraction} of glycogen), and the price is a second gene
	 * that can drift above it; a parent whose price is above its line used to
	 * pay the full price out of glycogen that did not hold it, go negative, and
	 * be clamped back to zero next tick -- and its child was endowed from the
	 * whole of it. Measured: a parent holding 3.6 paid 8.1, and 4.5 energy was
	 * minted at the birth. The child is opened from this, so what it is born
	 * holding is exactly what its parents lost.
	 */
	public double birthPayment() {
		return Math.max(0, Math.min(reproCost(), reserves()));
	}

	/**
	 * Takes {@code amount} out of this body's glycogen for a birth and returns
	 * what was actually taken. Never takes more than is there, and never
	 * touches the gut: undigested food is not wealth a parent can hand over.
	 */
	public double payBirth(double amount) {
		double held = reserves();
		if (amount <= 0 || held <= 0) {
			return 0;
		}
		double paid = Math.min(amount, held);
		glycogen = Math.max(0, glycogen) - paid;
		return paid;
	}

	/**
	 * Settles a birth: charges the parents and opens the child's books. The
	 * base implementation only charges, for bodies whose young keep no books
	 * of their own; {@code TestNPC} overrides it with the conserving transfer,
	 * where everything the parents lose turns up in the child.
	 */
	protected void settleBirth(NPC child, NPC partner) {
		payBirth(birthPayment());
		double mass = child.bornMass();
		double rest = mass - payBirthMass(mass);
		if (partner != null) {
			partner.payBirth(partner.birthPayment());
			partner.payBirthMass(rest);
		}
	}
	/** The energy this body must bank before it breeds — its lineage's
	 *  {@link Genome#reproFraction} of glycogen (a probe for the scenario suite). */
	public double reproThreshold() {
		return reproThreshold;
	}

	protected double reproThreshold = 2.0; // energy needed to bud an offspring
	protected double reproCost = 1.0; // energy spent per offspring
	/**
	 * How much of this LIVING body's lean tissue is still on it, 0..1 of
	 * {@link #leanMass()}. A parasite's drain comes off it and is paid the meat
	 * price for exactly that share, and a mended wound buys it back (see the mend
	 * step). A hunter's bite on a live animal takes nothing here: a bite wounds,
	 * and the hunter is paid nothing until the animal is dead. What is left of
	 * this ledger at death is what the corpse is made of -- see {@link #kill}.
	 */
	protected double lean = 1.0;

	/*
	 * A corpse is not all meat. At death the body divides into three pools, in
	 * body-mass units, and every mouth is told which it may draw from:
	 *
	 *  - fresh meat, FRESH_SHARE of the body: the only thing a hunter eats, and
	 *    what a scavenger takes first. It spoils on its own, slowly then fast
	 *    (spoil()), and what spoils uneaten is not lost -- it turns into
	 *  - decayed meat, SCAVENGER_SHARE of the rest at death plus everything that
	 *    spoiled: inedible to a hunter, a scavenger's living. Once the body has
	 *    turned it rots away on its own over the decay clock (rot()), so a late
	 *    scavenger finds less;
	 *  - bones, the remainder: food to nobody, lying there until the clock runs
	 *    out.
	 *
	 * While any fresh meat is left the body is FRESHLY dead and the decay clock
	 * has not started; when it is gone the body is DECAYING on a time-only clock
	 * to the point it dissolves. Bites never move either clock: spoilage runs on
	 * what has SPOILED, not on what is gone, so a mouth at the fresh meat takes
	 * its share and leaves the rest as fresh as it found it, and a decayed bite
	 * simply leaves less to rot. (It used to run on what was gone, bites
	 * included, so the first hunter's meal turned the rest within a second and
	 * a pack-mate three seconds behind found scavenger food.) What was eaten is
	 * gone; everything else -- meat that rotted uneaten, and the bones -- feeds
	 * the ground when the corpse dissolves.
	 */

	/** Share of a body that is fresh meat at death: the hunters' half. It was a
	 *  third, which made a lean 20 px body 1.7 gut-fills of a 12 px hunter --
	 *  a large kill that could never feed a pack however it was shared. */
	@Unit("of body mass")
	public static final double FRESH_SHARE = 0.5;
	/** Share of the NON-fresh remainder that is decayed meat a scavenger can eat;
	 *  the rest of it is bone. Three fifths, so of the whole body three tenths
	 *  is the scavengers' at death and a fifth is bone (it was a third, a third
	 *  and a third). */
	@Unit("of the non-fresh mass")
	public static final double SCAVENGER_SHARE = 0.6;

	/** Fresh meat on this corpse, in body-mass units; 0 for the living. */
	protected double fresh = 0;
	/** Fresh meat the body had the instant it died: the pool the spoilage curve
	 *  runs over. */
	protected double freshFull = 0;
	/** Decayed meat on this corpse, in body-mass units; 0 for the living. */
	protected double decayed = 0;
	/*
	 * How much of each pool is FAT rather than lean tissue. A carcass is a
	 * mixture and the two materials are not worth the same, so a pool has to
	 * remember what it is made of or a mouthful cannot be priced. Every mouthful
	 * comes off a pool in the proportion the pool holds, and spoilage and rot
	 * move both parts together, so the mixture stays what it was and a fat body
	 * is a richer meal all the way down.
	 */
	/** Fat within {@link #fresh}, in body-mass units. */
	protected double freshFat = 0;
	/** Fat within {@link #decayed}, in body-mass units. */
	protected double decayedFat = 0;
	/** Fresh meat that has SPOILED off this corpse so far, in body-mass units:
	 *  the quantity the spoilage rate compounds on. Not what is gone -- bites
	 *  are not spoilage. */
	protected double spoiled = 0;
	/** Mass mouths have taken off this corpse, in body-mass units -- the one part
	 *  of the body the ground never gets. */
	protected double eaten = 0;
	/** What the body weighed the instant it died, lean mass and fat together, in
	 *  body-mass units: the whole the corpse's pools are shares of. */
	protected double carcassMass = 0;

	/*
	 * Fat is the body's store. A fed body with full glycogen keeps digesting, and
	 * what glycogen cannot take is laid down as mass at FAT_DENSITY; a body whose
	 * gut has run empty draws that mass back into the gut at the same
	 * price, so fat is spent before health is. Both moves run at the body's
	 * digestion rate. Fat is real mass: it is carried (and paid for) on every
	 * step, it is on the carcass for whoever eats it, and it is what a parent
	 * builds a child's body out of. It is the only thing in the economy that can
	 * turn a long fed life into a rich corpse, and a starved one into bones.
	 */
	/** Mass of fat on this body, in body-mass units, on top of the lean mass. */
	protected double fat = 0;
	/** Growth spends only the glycogen above this share of the store: a juvenile that grew
	 *  itself down to the exhaustion floor could not exert, and a young hunter or
	 *  parasite that cannot bite cannot eat its way back up. Growth is bought
	 *  from surplus, never from the last of the reserve. */
	@Unit("of glycogen")
	public static double GROWTH_RESERVE = 0.25;
	/** How much fat a body can carry, as a share of its lean mass. */
	@Unit("of lean mass")
	public static double FAT_CAP = 0.5;
	/** On a gut fuller than this, fat is laid down straight from it at a share
	 *  of the digestion rate that rises with how full glycogen is
	 *  ({@link #fatStoreShare}); on an emptier one, only what a full store
	 *  cannot hold is. Also the scripted grazer's sated line. */
	@Unit("hunger")
	public static double FAT_STORE_BELOW = 0.25;
	/** A body turns its fat back into glycogen once its gut is emptier than
	 *  this. The gut itself keeps emptying -- burning fat fills no stomach --
	 *  and starvation still never bites while any fat is left, because it
	 *  waits for the fat and the store to be gone ({@link #starving}). */
	@Unit("hunger")
	public static double FAT_DRAW_ABOVE = 0.75;
	/**
	 * Where fat storage starts, as a share of the glycogen store: below this the
	 * body banks nothing, and from here to full the share of its digestion that
	 * goes to fat ramps from none to all of it.
	 *
	 * <p>This exists to give selection a gradient. Storing used to need glycogen
	 * at cap exactly, which is a cliff with no partial credit: a body holding 82%
	 * of its store banked the same nothing as one holding 25%, and the only way
	 * across was to arrive at the top. Nothing about that is climbable. A lineage
	 * that evolved a slightly better surplus -- cheaper travel, a better gut, more
	 * efficient tissue -- got no fat for it at all until the surplus was large
	 * enough to fill a store worth {@link #GLYCOGEN_PER_MASS} times its adult mass,
	 * so the trait that would eventually pay was invisible the whole way up.
	 * Measured: a grazer at pace 0.10 fattened to its cap in three days, one at
	 * 0.15 never stored a gram in a lifetime, and one at 0.30 peaked at 82% of
	 * glycogen and still stored nothing.
	 *
	 * <p>Half, because glycogen is the fast store and fat is the slow one: a body
	 * keeps the reserve it can actually spend half-filled before committing
	 * anything to mass it has to carry. Above that the two fill together, and at
	 * cap the behaviour is exactly what it was -- fat takes the whole digestion
	 * rate, which is what makes this a widening of the old gate rather than a
	 * different rule.
	 */
	@Unit("of glycogen")
	public static double FAT_STORE_FROM = 0.5;

	/**
	 * The share of digestion that goes to fat at this glycogen level: 0 at and
	 * below {@link #FAT_STORE_FROM}, 1 at cap, linear between. Static and total
	 * so the shape is one expression a scenario can read off directly.
	 */
	public static double fatStoreShare(double glycogen, double cap) {
		if (cap <= 0) {
			return 1; // no store to fill: everything spare is fat
		}
		double over = glycogen / cap - FAT_STORE_FROM;
		if (over <= 0) {
			return 0;
		}
		return Math.min(1.0, over / Math.max(1e-9, 1.0 - FAT_STORE_FROM));
	}

	/** Fat on this body, in body-mass units. */
	public double fat() {
		return fat;
	}

	/**
	 * The womb: the energy this body has put by for the young it carries, and
	 * the energy those young need in all. An unfertilised womb is empty and
	 * costs nothing. Fertilised (on the mate intent: alone for a budder, both
	 * partners for a courting pair), it takes {@link #WOMB_SHARE} of each tick's
	 * digestion ahead of glycogen and fat, so a hungry body fills it slowly and
	 * a fed one quickly, and it never gives anything back: a pregnant body can
	 * starve with a full womb. At capacity the young are born and the womb is
	 * empty again. It is carried like fat, and on a corpse it is meat.
	 */
	protected double womb = 0;
	/** The energy the embryos in the womb need in all; 0 when unfertilised. */
	protected double wombCapacity = 0;
	/** Whether the womb is fertilised: young on the way. */
	protected boolean wombFertile = false;
	/** The share of each tick's digestion a fertilised womb takes, ahead of
	 *  glycogen and fat. Measured on the demo world (seeds 7, 3, 11, 100k
	 *  ticks): at a half, grazer births fell to a third of what they were
	 *  before the womb and the steward restocked the herd twice as often; at
	 *  all of it, the herd bred as before but a pregnant hunter's glycogen
	 *  never refilled, kills halved and hunter starvation tripled. Three
	 *  quarters leaves a pregnant body a quarter for its glycogen. */
	@Unit("of digestion")
	public static double WOMB_SHARE = 0.75;

	/** The energy in the womb. */
	public double womb() {
		return womb;
	}

	/** The energy the womb's young need in all; 0 when unfertilised. */
	public double wombCapacity() {
		return wombCapacity;
	}

	/** Whether this body carries young. */
	public boolean pregnant() {
		return wombFertile;
	}

	/** What the womb weighs, in body-mass units: its energy at fat's density,
	 *  since it is put by the same way. */
	public double wombMass() {
		return womb / FAT_DENSITY;
	}

	/** The most fat this body can carry, in body-mass units. */
	public double fatCap() {
		return FAT_CAP * leanMass();
	}

	/** Fat as a share of what the body could carry, 0..1, for the inspector. */
	public double fatLeft() {
		double c = fatCap();
		return c <= 0 ? 0 : Math.max(0, Math.min(1, fat / c));
	}

	/** Mass a newborn of {@code adultSize} px arrives with when its parents give
	 *  it {@code fraction} of that body, in body-mass units, with the same floor
	 *  and rounding {@code beginGrowth} applies -- so the matter is priced as it
	 *  will be weighed. It comes out of its parents' fat: a body is built of what
	 *  its parents stored, not conjured. */
	public static double birthMass(double adultSize, double fraction) {
		return Math.round(Math.max(1, fraction * adultSize)) / REF_SIZE;
	}

	/** What a reference lineage's newborn of {@code adultSize} weighs -- for
	 *  fixtures, founder pricing and the mechanics page, where no parents have
	 *  made the decision yet. */
	public static double birthMass(double adultSize) {
		return birthMass(adultSize, BIRTH_SIZE_FRACTION);
	}

	/** The matter this body was actually born as, in body-mass units: exactly
	 *  what its parents were charged, read off the body rather than recomputed,
	 *  so the charge and the child can never disagree. */
	public double bornMass() {
		return Math.round(Math.max(1, bornSize)) / REF_SIZE;
	}

	/** How big a share of the adult body this body's lineage gives its young --
	 *  {@link Genome#birthSize}, or the reference for a body without a genome.
	 *  Read off the PARENT, always: how big a newborn arrives is a decision its
	 *  parents make, not one it makes for itself. */
	public double birthFraction() {
		return genome != null ? genome.birthSize : BIRTH_SIZE_FRACTION;
	}

	/** The share of a newborn's endowment this body hands over as milk -- a
	 *  meal in the child's gut -- rather than as glycycogen: its lineage's
	 *  {@link Genome#milk}, read off the PARENT like {@link #birthFraction()}.
	 *  A body with no genome gives none: its young are born as they always
	 *  were, hungry and endowed in glycogen alone. */
	public double milkShare() {
		return genome != null ? genome.milk : 0;
	}

	/** Fat this body must hold before it will try to breed: the fat for half
	 *  a child of its own lineage's birth size ({@link #fatForBody}), since a
	 *  pair pools two halves. A budder still needs the whole at the moment of
	 *  birth -- see {@code spawnOffspring}. */
	protected double fatToBreed() {
		double adult = adultSize > 0 ? adultSize : (size > 0 ? size : REF_SIZE);
		return fatForBody(birthMass(adult, birthFraction())) / 2;
	}

	/**
	 * The fat it takes to build a newborn body of {@code mass}: the energy in
	 * that much lean tissue at its {@link #SYNTHESIS_COST}, paid out of fat at
	 * {@link #FAT_DENSITY}.
	 *
	 * <p>A newborn's body used to be its parents' fat moved across mass for
	 * mass, so a unit of child cost one unit of fat -- the tissue's own energy
	 * and nothing for building it -- while the same unit grown later, in
	 * childhood, cost {@code SYNTHESIS_COST} times as much. Gestation is tissue
	 * synthesis like any other: being born is now priced as growing is.
	 */
	public static double fatForBody(double mass) {
		return mass * LEAN_DENSITY * SYNTHESIS_COST / FAT_DENSITY;
	}

	/** Pays, out of this body's fat, for up to {@code mass} of a child's body
	 *  ({@link #fatForBody}), and returns how much body was paid for -- in body
	 *  mass, so a partner can be charged for the rest. Fat only: the lean mass
	 *  is not for sale, so no parent can die of giving birth. */
	public double payBirthMass(double mass) {
		if (mass <= 0) {
			return 0;
		}
		double need = fatForBody(mass);
		double taken = Math.max(0, Math.min(need, fat));
		fat -= taken;
		return mass * taken / need;
	}

	/** Everything a living body weighs: its lean mass plus its fat. On a corpse,
	 *  what it weighed when it died. */
	public double bodyMass() {
		return isDead() ? carcassMass : leanMass() + fat + wombMass();
	}

	/** What this corpse weighed the instant it died, lean mass and fat together;
	 *  the whole its pools are shares of. The living lean mass plus fat otherwise. */
	public double carcassMass() {
		return bodyMass();
	}

	/** How long a reference-mass body stays fresh, in ticks -- the one tunable.
	 *  About a day of world time, a minute of watching. It was two hours (five
	 *  seconds), which was shorter than the walk to a kill: a hunter that made
	 *  one ate alone, because by the time a pack-mate arrived the meat had
	 *  turned into scavenger food it may not touch. A day is long enough for a
	 *  kill to be found and shared and short enough that a body still spoils
	 *  before the next one is made. A heavier body sits fresh longer, a lighter
	 *  one less, because the spoilage rate is set by the amount of fresh meat
	 *  itself and not by the fraction of it: a big carcass has more to turn. */
	@Unit("ticks")
	public static int FRESH_TICKS = days(1.0);
	/** What gets spoilage going on a body with nothing yet spoiled, as a share of
	 *  a reference body's fresh meat: the rate is proportional to what has already
	 *  turned plus this seed, so it starts at a crawl and compounds. */
	private static final double FRESH_SEED = 0.05;
	/** Shape of the rot once the body has turned. The decayed meat still on it is
	 *  {@code 1 - p^ROT_SHAPE} of what it had, p the decay progress, so it holds
	 *  together early and thins out late -- the curve the corpse is drawn
	 *  dissolving on. 1 is linear; higher keeps meat on a decaying body longer.
	 *  The tunable for how long carrion is worth walking to. */
	@Unit("exponent on decay progress")
	public static double ROT_SHAPE = 2.0;
	/** How much faster a carcass spoils and rots for every ten degrees the air
	 *  at it is above its floor's own temperature: the Q10 of decomposition,
	 *  two. A body beside a vent turns and thins in a fraction of the time one
	 *  by the coolant run takes; on the meadow and in the undisturbed cave the
	 *  clocks run as they always did. Read once, where the body fell, since a
	 *  corpse does not move and the air does not change. */
	@Unit("x per 10 deg C")
	public static double ROT_Q10 = 2.0;
	/** The share of the rot clock that still runs in bone-dry air: decomposition
	 *  slows as the air dries, linearly from the whole clock at saturation to
	 *  this much at zero humidity, and the floor's own undisturbed air reads
	 *  exactly 1 so the meadow and the cave keep the clocks they always had.
	 *  A body on a pond's margin turns and thins faster than one on the sand;
	 *  one at a vent's mouth, where the heat has dried the air, gets some of
	 *  its warm-air hurry back. */
	@Unit("share of the clock at zero humidity")
	public static double ROT_DRY_SLOW = 0.5;
	/** Below this the air freezes a body where it lies: nothing spoils and
	 *  nothing rots, and the carcass keeps until something eats it. The Q10
	 *  alone only slowed a body at 0 degrees to a third, so a frozen kill
	 *  still turned in three days and was gone in five. */
	@Unit("deg C")
	public static double FREEZING = 0.0;
	/** How many childhoods a body takes to rot away once it has turned: the rot
	 *  clock ({@link #rotTicks}) is this times {@link #growthTicks} of its adult
	 *  size. It was one --
	 *  "a body takes as long to rot away as it took to build" -- which at the
	 *  reference size cleared a turned carcass in under half a day; three gives
	 *  scavengers three times as long at the decayed meat. */
	@Unit("childhoods")
	public static double ROT_SPAN = 3.0;
	/** The air's multiplier on this corpse's clocks, fixed at death. */
	private double rotPace = 1.0;

	/** The air's multiplier on spoilage and rot where this body lies:
	 *  {@link #rotPace(double, double, double, double)} of the air at the body
	 *  against its floor's own. 1 where there is no world to read. */
	public double rotPace() {
		return rotPace;
	}

	/**
	 * The air's multiplier on a corpse's clocks: {@link #ROT_Q10} to the power
	 * of the tenths of a degree the air is over the floor's own temperature,
	 * times how much of the clock the air's humidity leaves running against
	 * what the floor's own undisturbed air leaves. Both terms read exactly 1
	 * in that reference air, so the law changes nothing where nothing is
	 * different and compounds where a vent or a pond makes the air its own.
	 *
	 * @param t    temperature at the body, degrees C
	 * @param base the floor's own base temperature
	 * @param h    humidity at the body, 0..1
	 * @param href the floor's own undisturbed humidity
	 */
	public static double rotPace(double t, double base, double h, double href) {
		if (t < FREEZING) {
			return 0; // frozen: the clocks stand still
		}
		double wet = ROT_DRY_SLOW + (1 - ROT_DRY_SLOW) * h;
		double ref = ROT_DRY_SLOW + (1 - ROT_DRY_SLOW) * href;
		return Math.pow(ROT_Q10, (t - base) / 10.0) * wet / ref;
	}

	/** Fresh meat on this corpse, in body-mass units; 0 for the living and for
	 *  a body that has turned. */
	public double freshMeat() {
		return fresh;
	}

	/** Decayed meat on this corpse, in body-mass units; 0 for the living. */
	public double decayedMeat() {
		return decayed;
	}

	/** The bones: the part of a corpse nobody eats, in body-mass units. */
	public double bones() {
		return isDead() ? leanMass() * (1 - FRESH_SHARE) * (1 - SCAVENGER_SHARE) : 0;
	}

	/** Mass mouths have taken off this corpse so far, in body-mass units. */
	public double eatenMass() {
		return eaten;
	}

	/** Meat anybody could still eat off this corpse: fresh plus decayed. */
	public double edibleMass() {
		return fresh + decayed;
	}

	/** What the meat still on this corpse is worth to whatever eats it: the
	 *  lean at lean's density and the fat at fat's. A carcass is a mixture, so
	 *  its worth is not its mass times one number, and a fat body is the better
	 *  meal for it. */
	public double carrionWorth() {
		double stored = freshFat + decayedFat;
		return Math.max(0, edibleMass() - stored) * LEAN_DENSITY + stored * FAT_DENSITY;
	}

	/** What is physically left of this body: on a corpse the meat still on it
	 *  plus the bones; on the living, the whole body, fat and all. */
	public double remainingMass() {
		return isDead() ? edibleMass() + bones() : bodyMass();
	}

	/** Fresh meat as a fraction of the whole body, 0..1, for the inspector. */
	public double freshLeft() {
		return shareOfBody(fresh);
	}

	/** Decayed meat as a fraction of the whole body, 0..1, for the inspector. */
	public double decayedLeft() {
		return shareOfBody(decayed);
	}

	private double shareOfBody(double mass) {
		double m = isDead() ? carcassMass : leanMass();
		return m <= 0 ? 0 : Math.max(0, Math.min(1, mass / m));
	}

	/**
	 * One tick of spoilage. The rate depends on the spoilage alone: it is
	 * proportional to how much of the fresh pool has already SPOILED, plus a
	 * seed, so a just-dead body spoils very slowly and a half-turned one
	 * quickly. Solved for a reference-mass body it reaches zero at exactly
	 * {@link #FRESH_TICKS}; a body of mass m takes
	 * ln((m + seed)/seed) / ln((1 + seed)/seed) times as long -- twice the mass is
	 * about a fifth longer, not twice. What spoils joins the decayed meat.
	 *
	 * <p>Bites are not spoilage. This used to compound on everything gone from
	 * the pool, eaten included, and measured on a 20 px body the fresh meat --
	 * good for 213 ticks untouched -- was gone 36 ticks after one hunter sat
	 * down, 41 per cent of it turned uneaten the moment that hunter was full.
	 * The meal a hunter takes leaves the rest exactly as fresh as it found it.
	 */
	private void spoil() {
		double k = rotPace * Math.log((1 + FRESH_SEED) / FRESH_SEED) / Math.max(1, FRESH_TICKS);
		double seed = FRESH_SEED * FRESH_SHARE; // a share of a reference body's fresh meat
		double turned = Math.min(fresh, k * (spoiled + seed));
		if (fresh - turned < 1e-9) {
			turned = fresh;
		}
		double turnedFat = fresh > 0 ? turned * (freshFat / fresh) : 0;
		fresh -= turned;
		freshFat = Math.max(0, freshFat - turnedFat);
		spoiled += turned;
		decayed += turned; // spoiled, not lost: it is the scavengers' now
		decayedFat += turnedFat;
	}

	/**
	 * One tick of rot on a body that has turned, taken as the clock steps from
	 * where it stands to where this tick leaves it: the decayed meat thins along
	 * {@link #ROT_SHAPE} so it reaches nothing exactly as the clock runs out.
	 * Bites do not change the pace, only what is left to rot.
	 */
	private void rot() {
		if (deathspan <= 0) {
			decayed = 0;
			return;
		}
		double p0 = decayProgress();
		double p1 = Math.min(1.0, (-age + 1) / (double) deathspan);
		double left0 = 1 - Math.pow(p0, ROT_SHAPE);
		double left1 = 1 - Math.pow(p1, ROT_SHAPE);
		double thin = left0 <= 1e-9 ? 0 : Math.max(0, left1 / left0);
		decayed *= thin;
		decayedFat *= thin;
		if (decayed < 1e-9) {
			decayed = 0;
			decayedFat = 0;
		}
	}

	/** Decay forced forward by hand -- the steward drone's zap -- is a body that far
	 *  gone, and a body that far gone is not fresh meat: what was fresh has turned,
	 *  and the decayed meat has rotted as far as the clock says. Without this the
	 *  held clock kept a vaporised remnant lying there for as long as it stayed fresh. */
	@Override
	public void decayTo(double progress) {
		super.decayTo(progress);
		if (progress > 0) {
			decayed += fresh;
			decayedFat += freshFat;
			fresh = 0;
			freshFat = 0;
			double thin = Math.max(0, 1 - Math.pow(Math.min(1, progress), ROT_SHAPE));
			decayed *= thin;
			decayedFat *= thin;
		}
	}

	/** Freshly dead: spoiling, and holding the decay clock. Called by the body's
	 *  dead tick; returns whether the clock is still held after this tick. Once
	 *  the body has turned the clock runs, and the meat rots with it. */
	@Override
	protected boolean decayHeld() {
		if (rotPace <= 0) {
			return true; // frozen where it fell: nothing turns, nothing rots, the clock is held
		}
		if (fresh > 0) {
			spoil();
			if (fresh > 0) {
				return true;
			}
		}
		rot();
		return false;
	}

	/** The flesh still on this body as a fraction of the whole: on the living,
	 *  the living ledger; on a corpse, the meat anybody could still eat. */
	public double meatLeft() {
		return isDead() ? shareOfBody(edibleMass()) : lean;
	}

	/**
	 * A parasite's drain on a LIVING body: takes up to {@code share} of its flesh
	 * and returns the share actually taken -- what the drinker is paid for.
	 * Nothing comes off a corpse this way: the dead are eaten through
	 * {@link #eatCarrion}.
	 */
	public double drainFlesh(double share) {
		if (isDead()) {
			return 0;
		}
		double taken = Math.max(0, Math.min(share, lean));
		lean -= taken;
		if (lean <= 1e-9) {
			lean = 0;
		}
		return taken;
	}

	/**
	 * A mouthful off a corpse: takes up to {@code mass} body-mass units, fresh
	 * meat first -- every mouth prefers it -- and then, unless {@code freshOnly},
	 * decayed meat. Returns what came away and what it is worth, which is what
	 * the eater is paid. A hunter eats fresh only; a scavenger both. The decay clock is
	 * not touched: decay is how long the body has lain there, and a corpse eaten
	 * out still lies there, bones and all, until its time is up.
	 */
	public Mouthful eatCarrion(double mass, boolean freshOnly) {
		if (!isDead() || mass <= 0) {
			return Mouthful.NOTHING;
		}
		double taken = Math.min(mass, fresh);
		double fatTaken = fresh > 0 ? taken * (freshFat / fresh) : 0;
		fresh -= taken;
		freshFat = Math.max(0, freshFat - fatTaken);
		if (fresh < 1e-9) {
			fresh = 0;
			freshFat = 0;
		}
		if (!freshOnly) {
			double more = Math.min(mass - taken, decayed);
			double moreFat = decayed > 0 ? more * (decayedFat / decayed) : 0;
			decayed -= more;
			decayedFat = Math.max(0, decayedFat - moreFat);
			if (decayed < 1e-9) {
				decayed = 0;
				decayedFat = 0;
			}
			taken += more;
			fatTaken += moreFat;
		}
		eaten += taken;
		return new Mouthful(taken, (taken - fatTaken) * LEAN_DENSITY + fatTaken * FAT_DENSITY);
	}

	/**
	 * A mouthful off a carcass: the mass that came away, and what that mass is
	 * worth once the fat in it is priced as fat and the lean as lean.
	 *
	 * <p>Two numbers rather than one because a carcass is a mixture: the same
	 * mass off a fat body and off a starved one are not the same meal, and an
	 * eater cannot work the difference out from the mass alone.
	 */
	public record Mouthful(double mass, double energy) {
		/** Nothing came away: a live body, or one already eaten out. */
		public static final Mouthful NOTHING = new Mouthful(0, 0);
	}
	protected int reproCooldown = 0; // ticks until able to reproduce again
	@Unit("ticks")
	public static int REPRO_COOLDOWN = days(0.05); // a floor, about an hour
	/**
	 * Energy per tick per unit of held body weight, for keeping a grip on a
	 * <em>grabbed</em> captive — the cost of restraint itself, separate from the
	 * weight, which is priced by {@link #carriedMass}.
	 *
	 * <p>A voluntary rider costs its carrier nothing beyond the weight — it clings
	 * on by its own effort — so this is the whole difference between a passenger and
	 * a prisoner. It is charged whether or not the captor moves, so holding somebody
	 * is an effort that has to keep being paid for rather than a free permanent
	 * state: a captor must eventually either eat its captive or let go.
	 *
	 * <p>Sits below {@link #STRUGGLE_CARRIER_COST} so a captive that actively fights
	 * still costs its captor more than one hanging limp.
	 */
	@Unit("energy/tick per px held")
	public static double GRIP_ENERGY = 0.10;
	/** Fraction of normal metabolism a voluntary rider pays while carried (its
	 *  bonus for hitching a ride instead of walking). */
	@Unit("x metabolism")
	public static final double RIDER_METABOLISM = 0.5;
	/** Fraction of normal metabolism a sleeping body pays: asleep, it does
	 *  nothing and holds still, and burns half its waking rate. */
	@net.hedinger.prototype.engine.Unit("of normal")
	public static final double SLEEP_METABOLISM = 0.5;
	/** How many times faster a sleeping body mends: {@link #MEND_PERIOD} is
	 *  divided by this while it sleeps. */
	@net.hedinger.prototype.engine.Unit("times")
	public static final double SLEEP_MEND = 3.0;

	/** Whether this body is asleep: senses nothing, does nothing, drinks
	 *  nothing, burns {@link #SLEEP_METABOLISM} and mends {@link #SLEEP_MEND}
	 *  times faster. A body that cannot sleep never is. */
	protected boolean asleep() {
		return false;
	}
	/** How far beyond touching a creature can reach to climb aboard a host, in
	 *  tiles — the same margin biting, mating and grabbing already allow. */
	protected static final double ATTACH_REACH = 0.5;
	/** Extra energy a captor burns per tick per unit of (weight x struggle) -- the
	 *  surcharge for hauling an unwilling captive over a consenting passenger. */
	@Unit("energy/tick per weight x struggle")
	public static final double STRUGGLE_CARRIER_COST = 0.35;
	/** Energy a struggling captive burns itself per tick per unit of struggle --
	 *  fighting is exhausting, so consenting conserves the captive's reserves. */
	protected static final double STRUGGLE_SELF_COST = 0.02;
	/** How much heavier a load counts while the carrier is flying: holding a body
	 *  up through the air is far harder work than dragging it over the ground. */
	@Unit("x carry cost")
	public static final double FLIER_CARRY_MULTIPLIER = 5.0;
	/** Energy a carrier burns per tick per unit of buck effort (shaking riders
	 *  off is exhausting, just like a captive's struggle). */
	protected static final double BUCK_SELF_COST = 0.02;
	/** Buck effort needed to throw a same-size rider; scaled by host/rider size,
	 *  so a much smaller rider (tighter relative grip) is far harder to dislodge. */
	protected static final double BUCK_GRIP = 8.0;
	/** Ticks a just-bucked rider cannot re-attach, so it is actually thrown clear. */
	protected static final int BUCK_COOLDOWN = 200;

	/** Ticks remaining before this creature may latch onto a host again (set when
	 *  it is bucked off). */
	protected int attachCooldown = 0;

	/** Bars this creature from re-attaching for a while (used when it is bucked off). */
	public void startAttachCooldown(int ticks) {
		attachCooldown = ticks;
	}

	/** Removes energy (never below zero); used when another entity imposes a cost,
	 *  e.g. a struggling captive draining its captor. */
	public void drainGlycogen(double amount) {
		glycogen -= amount;
		if (glycogen < 0) {
			glycogen = 0;
		}
	}

	/** Adds energy; used when an external source feeds this creature, e.g. eating
	 *  a food {@link Item}. */
	public void addGlycogen(double amount) {
		glycogen += amount;
	}

	public double getGlycogen() {
		return glycogen;
	}

	/**
	 * Multiplier on the cost of covering ground, 1.0 for an ordinary body. The hook
	 * exists so a lineage whose living is made by travelling can be cheap over
	 * distance without being fast — the two are different adaptations and only the
	 * first is affordable, since movement is priced on the square of speed.
	 */
	protected double travelEfficiency() {
		return 1.0;
	}

	private double metabolismRate() {
		return restingBurn(genome, leanMass());
	}

	/**
	 * The resting burn per tick of a body of {@code leanMass} built from
	 * {@code g}: the one rule the living body burns by and anything that prices
	 * a life ahead of time reads, so a price can never leave out a cost the body
	 * then pays.
	 */
	public static double restingBurn(Genome g, double leanMass) {
		// Resting burn scales with mass^0.75 (Kleiber). The genome's metabolism is
		// a heritable efficiency multiplier normalised to META_REF, so an average
		// genome burns exactly the size-based rate and mutations nudge it.
		double m34 = Math.pow(leanMass, 0.75);
		double eff = g != null ? g.metabolism / META_REF : 1.0;
		double base = BASAL_RATE * m34 * eff;
		if (g == null) {
			return base;
		}
		// Capability surcharges, priced at the margin around a reference genome
		// (see the constants): keen sight and quick turns each add to the burn, a
		// myopic/sluggish body saves — bounded below so nothing
		// ever exists for free. All scale with mass^0.75, like the base.
		double sight = g.losRange * g.losFov * eyeCost(g.nightEye);
		double perception = PERCEPTION_BURN * m34 * (sight - REF_SIGHT);
		double agility = AGILITY_BURN * m34 * (g.turnRate - REF_TURN);
		// A long brain pays in time, not food: at a fixed instructions per tick a
		// longer program is a slower thought, and that is its whole price. It
		// used to burn per line as well, which charged an inert NOP as much as
		// a working instruction.
		double burn = base + perception + agility;
		return Math.max(burn, base * CAPABILITY_FLOOR);
	}

	/** Heritable trait vector; null for species that do not use one (yet). */
	protected Genome genome = null;

	public Genome getGenome() {
		return genome;
	}

	/**
	 * Sources this NPC's body stats from a founder {@link Genome} and keeps the
	 * reference. The genome becomes the single source of truth for the phenotype
	 * (size, speed, turn rate, perception, lifespan), so offspring can later
	 * inherit a mutated copy. Anything the genome does not carry -- health,
	 * SEARCH_FREQ, colour -- stays set by the species directly.
	 */
	protected void applyGenome(Genome g) {
		this.genome = g;
		this.size = (int) Math.round(g.size);
		this.speed = g.speed;
		this.turnRate = g.turnRate;
		this.LOS_RANGE = g.losRange;
		this.LOS_FOV = g.losFov;
		this.maxAge = g.maxAge;
	}

	private int blink_random = 0;
	private int blink_on = 50;
	private int blink_off = 5;
	private float ping = 0;

	private String message = "";
	private int message_fade = 0;
	private int mesage_fade_max = 0;

	// pathfinding variabels
	protected Stack<Integer> path;
	protected int path_next;
	protected int path_goal;

	protected int hostile = 2;

	protected int detected = 0;

	protected Entity grabbing = null;

	/** The creature this one has hold of, or null. The captive's own view of the
	 *  same fact is {@code isGrabbed()} plus {@code getAttachTarget()}; this is the
	 *  captor's, which nothing outside the engine could see before. */
	public Entity getGrabbing() {
		return grabbing;
	}

	protected boolean flying = false;

	protected TreeMap<Double, NPC> targets = new TreeMap<Double, NPC>();
	protected TreeMap<Double, NPC> focusTargets = new TreeMap<Double, NPC>();

	// Topological neighbourhood: like real flocks (starlings track ~7 nearest
	// neighbours regardless of crowding), each NPC only tracks its nearest
	// MAX_NEIGHBORS. This bounds the per-tick neighbour loops at O(K) instead of
	// O(local density), so a dense pile-up costs the same per entity as a light
	// crowd.
	protected int MAX_NEIGHBORS = Integer.getInteger("blu.k", 7);


	public NPC(double x, double y, double z) {
		super(x, y, z);
		initialize();
	}

	protected NPC(double x, double y, double z, double d) {
		super(x, y, z, d); // honour the given heading: draws no RNG (items, clouds)
		initialize();
	}

	private void initialize() {
		tX = X;
		tY = Y;
		tZ = Z;

		size = 6;
		// col = new Color(150, 150, 150);
		drawLine = false;
		drawTrace = false;
		drawPing = false;
		drawLOS = false;

		path = null;
		path_next = -1;
		path_goal = -1;
		SEARCH_FREQ = net.hedinger.prototype.engine.Scan.SLOW;
		LOS_RANGE = 5;
		LOS_FOV = Math.PI; // entity can see 180 degrees left and right

		status = NPC.STATUS_IDLE;

		if (D >= 2 * Math.PI) {
			D -= 2 * Math.PI;
		}
		if (D < 0) {
			D += 2 * Math.PI;
		}

		blink_random = (int) (Utils.random() * 0);
	}

	@Override
	protected void run_extended() {
		// A corpse holds no prisoners: if we died while carrying a captive, let it
		// go so it isn't clamped to a dead body (the captive also frees itself when
		// it sees its carrier is dead -- this clears our stale grip either way).
		if (isDead() && grabbing != null) {
			drop();
		}
		// Nor does anything keep hold of one: a captive that died in our grip
		// has already let go of us (see Entity.run), so stop holding it.
		if (grabbing != null && (grabbing.isDead() || grabbing.isRemoved())) {
			drop();
		}
		if (attachCooldown > 0) {
			attachCooldown--;
		}

		Perf.stopwatch.start();
		targets = perceive(targets);
		Perf.stopwatch.stop();

		if (status < 0 || status > 3) {
			status = NPC.STATUS_IDLE;
		}

		if (path != null) {
			if (path.size() == 0) {
				path = null;
			}
		}

		if (D >= 2 * Math.PI) {
			D -= 2 * Math.PI;
		}
		if (D < 0) {
			D += 2 * Math.PI;
		}

		// Growth: a juvenile creeps toward its adult body at a fixed ceiling
		// rate, so the bigger the adult the longer the childhood. New flesh is
		// matter, and matter is paid for: a metabolic body buys each step at the
		// meat price plus what it costs to assemble it, out of glycogen — which the mint
		// then refills from the gut, so a growing child is hungrier than an
		// adult of the same current size. Growth yields to survival: it slows to
		// what the surplus above the exhaustion floor affords, stretching childhood
		// when food is poor — a starving juvenile stops growing before it stops
		// living, and GROWTH_RATE becomes the well-fed pace rather than a
		// guarantee. Non-metabolic growers keep no books and grow as before.
		// Everything size-derived — glycogen, resting burn, transport cost,
		// collision reach, and whether a hunter can take it — follows the body
		// it has right now, not the one it will have.
		if (age >= 0 && adultSize > 0 && grownSize < adultSize) {
			double step = Math.min(GROWTH_RATE, adultSize - grownSize);
			if (metabolic) {
				double price = SYNTHESIS_COST * LEAN_DENSITY / REF_SIZE; // energy per pixel grown, built
				double spare = glycogen - Math.max(EXHAUSTION, GROWTH_RESERVE) * glycogenCapacity();
				step = Math.max(0, Math.min(step, spare / price));
				glycogen -= step * price;
			}
			grownSize = Math.min(adultSize, grownSize + step);
			size = (int) Math.round(grownSize);
		}

		// Corrosive ground: the facility's waste channels burn what wades them.
		// Outside the metabolic block on purpose -- this is chemistry, not
		// physiology, so it costs a body its health whether or not that body
		// keeps the four books, and the same erosion rate as a pegged need
		// keeps a spill comparable to a hunger a creature already understands.
		// Flyers skim over untouched, exactly as they do over water.
		if (age >= 0 && !isFlying() && age % DEPRIVATION_PERIOD == DEPRIVATION_PERIOD / 4
				&& getWorld() != null && getWorld().getTile(X, Y, Z).isCorrosive()) {
			damage(1, "toxic");
		}

		// The four books (VITALS.md): hunger and thirst rise with time, both gate
		// energy regeneration through satiation and erode health when pegged;
		// energy is spent by the acts and regenerated from satiation scaled by
		// vigor; health alone decides life and death (Entity.run reaps at 0).
		if (metabolic && age >= 0) {
			if (reproCooldown > 0) {
				reproCooldown--;
			}
			double cap = glycogenCapacity();
			double eff = metaEfficiency();
			// The thirst clock: capacity grows with m, the burn only with m^0.75,
			// so a big body's needs rise slower per unit of reserve (Kleiber's
			// fast). Hunger has no clock of its own any more — appetite arrives
			// through the regeneration drain below, so it tracks what the body
			// actually burns; the resting rhythm anchor (appetite returns in
			// twice the time thirst does) survives as the GUT_PER_MASS identity.
			double pace = Math.pow(leanMass(), -0.25) * eff;
			double heat = heatGap();
			thirst = Math.min(1.0, thirst + pace * dryness() * heatThirst(heat) / thirstPeriod());
			// Drinking: a rate held over ticks, never a refill — a body beside
			// water sips as it goes about its business, and walking off mid-drink
			// keeps whatever partial refill had accrued. Some bodies carry their
			// water with them; see drinksWithoutWater().
			if (thirst >= DRINK_ONSET) {
				drinking = true; // dry enough to go and drink, and to stay till done
			}
			if (drinking && thirst > 0 && !asleep() && (nearWater() || drinksWithoutWater())) {
				thirst = Math.max(0, thirst - 1.0 / drinkTicks());
			}
			if (thirst <= 0) {
				drinking = false; // drunk its fill: passing water is just water again
			}
			double base = metabolismRate();
			// Rider bonus: a creature voluntarily riding a host spends less energy
			// (it is carried, not walking). A grabbed captive gets no such break.
			if (getAttachTarget() != null && !isGrabbed()) {
				base *= RIDER_METABOLISM;
			}
			if (asleep()) {
				base *= SLEEP_METABOLISM;
			}
			// Grip: restraining an unwilling captive is work in its own right, and
			// the only thing a captor pays that a ferry carrying a willing passenger
			// of the same weight does not. The weight itself is not billed here --
			// see below.
			double grip = grabbing != null ? GRIP_ENERGY * grabbing.getSize() : 0.0;
			// Movement: kinetic, so a fast body pays the square of its speed, and it
			// pays for everything it is hauling because a load is simply extra mass.
			// Charged on the ground actually covered -- a step cancelled by a
			// collision moved nothing and costs nothing, so this prices travel rather
			// than intent, and standing still under a load is nearly free.
			double travel = TRANSPORT_COST * travelEfficiency() * (leanMass() + fat + wombMass() + carriedMass()) * lastStep * lastStep;
			// Regeneration: the body converts the gut's contents into energy
			// over time — food never becomes energy directly (feed() fills the
			// gut), and the mint drains the meal it is minted from, 1:1 in
			// energy units, so a body can never bank more than it actually ate.
			// The worse need still governs the rate, and vigor makes health
			// compound with the rest: an unhealthy body is also a listless one.
			double satiation = 1.0 - Math.max(hunger, thirst);
			double vigor = Math.max(0, health) / 100.0;
			// Exertion suppresses digestion. The mint runs at its full rate at rest
			// and at a walk -- until the travel bill reaches twice the resting one,
			// which is the reference pace -- and falls in proportion beyond that,
			// as the blood that would serve the gut serves the legs instead. This
			// is what makes running a thing the STORE pays for: without it the mint
			// out-earned a flat-out run at every speed anything actually travels,
			// so a fed body's glycogen sat pinned at cap however far it went, and a
			// hunter could chase for three days on a full stomach without drawing
			// on it once. A walk still lives on the gut; a run spends glycogen and
			// a sprint spends it fast, on a stomach that is still full -- see
			// AFedBodyCanWalkOnItsDigestionButNotRun and HowLongAFedBodyCanSprint.
			// Growth and the refill happen at rest and are untouched: slowing the
			// mint itself instead made childhood longer than a life.
			double exertion = Math.min(1.0, EXERTION_WALK * base / Math.max(travel, 1e-12));
			double regen = ASSIMILATION_RATE * Math.pow(leanMass(), 0.75) * eff * satiation * vigor * exertion
					* thermalPerformance(); // a cold ectotherm digests as slowly as it walks
			// The womb first: a fertilised one takes its share of what digestion
			// turns over this tick, straight out of the gut, before glycogen or fat
			// see any of it. A body on an empty gut digests little and so fills it
			// slowly; nothing is ever drawn back out of it.
			if (wombFertile && womb < wombCapacity) {
				double take = Math.min(WOMB_SHARE * regen,
						Math.min(wombCapacity - womb, (1 - hunger) * GUT_PER_MASS * adultMass()));
				if (take > 0) {
					womb += take;
					hunger = Math.min(1.0, hunger + take / (GUT_PER_MASS * adultMass()));
					regen -= take;
				}
			}
			// Cold: what a warm-blooded body burns to stay warm below its band,
			// paid whether it rides or walks or stands.
			double cold = coldCost();
			double out = base + grip + travel + cold;
			// Only conversion that lands in the books draws down the gut: what the
			// store cannot hold is not minted, so a sated body never burns its meal
			// for nothing.
			double minted = Math.min(regen, Math.max(0, cap - glycogen + out));
			hunger = Math.min(1.0, hunger + minted / (GUT_PER_MASS * adultMass()));
			glycogen = Math.min(cap, glycogen + regen - out);
			// Fat, at the digestion rate and fat's own density.
			double gut = GUT_PER_MASS * adultMass();
			double digest = ASSIMILATION_RATE * Math.pow(leanMass(), 0.75) * eff * vigor;
			if (fat > 0 && hunger > FAT_DRAW_ABOVE && glycogen < cap) {
				// Drawn straight into glycogen once the gut is running empty, and
				// only into room the store has. It used to refill the gut, which kept
				// a fat body's gut from ever emptying past this line -- so it never
				// felt hungrier than that while it had fat, and an appetite with a
				// line past it could not be reached until the fat was gone. Burning
				// fat fills no stomach: the body stays as hungry as its gut is.
				double back = Math.min(fat * FAT_DENSITY, Math.min(digest, cap - glycogen));
				fat -= back / FAT_DENSITY;
				glycogen += back;
			} else if (hunger < FAT_STORE_BELOW && fat < fatCap()) {
				// Not "is glycogen full" but "how full": the share ramps from none
				// at FAT_STORE_FROM to all of it at cap, so any sustained surplus
				// banks something and a better one banks more. What is stored still
				// comes out of the gut, at fat's own density -- the accounting is
				// the old one, only the gate is a slope instead of a step.
				double share = fatStoreShare(glycogen, cap);
				if (share > 0) {
					double store = Math.min(digest * share,
							Math.min((fatCap() - fat) * FAT_DENSITY, (1 - hunger) * gut));
					fat += store / FAT_DENSITY;
					hunger = Math.min(1.0, hunger + store / gut);
				}
			} else if (fat < fatCap() && regen > minted) {
				// A full store on a gut below the line above: what digestion would
				// have minted and the store could not hold is laid down as fat. It
				// used to go nowhere -- digestion simply stopped behind a full tank,
				// and the meal waited in the gut for the store to empty.
				double store = Math.min(regen - minted,
						Math.min((fatCap() - fat) * FAT_DENSITY, (1 - hunger) * gut));
				fat += store / FAT_DENSITY;
				hunger = Math.min(1.0, hunger + store / gut);
			}
			if (glycogen < 0) {
				glycogen = 0; // collapse, never death — health is the only gate
			}
			// A collapsed captor cannot hold: restraint is exertion, and below the
			// exhaustion floor there is none to spend — the grip opens and the captive
			// walks free of a captor that is still alive.
			if (!canExert() && grabbing != null) {
				drop();
			}
			// Health: pegged needs erode it with their cause attached, so the
			// corpse still says what killed it; mending happens only under low
			// needs, at the pace-of-life rate (fast burners heal faster and pay
			// for it in appetite). Wounds themselves come from combat, as ever.
			if (hunger >= DEPRIVED && starving() && age % DEPRIVATION_PERIOD == 0) {
				// A body starving while it pays to stay warm died of the cold:
				// the corpse names what emptied it.
				damage(1, cold > 0 ? "cold" : "starvation");
			}
			if (thirst >= DEPRIVED && age % DEPRIVATION_PERIOD == DEPRIVATION_PERIOD / 2) {
				// Offset phase: two pegged needs erode faster. A body parched while
				// it spends water to keep cool died of the heat.
				damage(1, heat > 0 ? "heat" : "thirst");
			}
			if (health < 100 && hunger < NEED_LOW && thirst < NEED_LOW
					&& age % Math.max(1, (int) Math.round(MEND_PERIOD / eff / (asleep() ? SLEEP_MEND : 1))) == 0) {
				// Flesh that was eaten is bought back at the meat price, one
				// hundredth of the body per point, out of glycogen; a wound that
				// took no flesh (starvation, thirst, poison) closes for free. Every
				// bite is paid per point of health, so a body that regrew what was
				// bitten off it for nothing was a flesh mint: a parasite riding a
				// fed host, or a grazer that shook a hunter off, minted meat.
				if (lean < 1.0) {
					double price = SYNTHESIS_COST * LEAN_DENSITY * leanMass() / 100.0;
					if (glycogen >= price) {
						glycogen -= price;
						lean = Math.min(1.0, lean + 0.01);
						health++;
					}
				} else {
					health++;
				}
			}
		}
	}

	// --- the four books (VITALS.md) ------------------------------------------
	/** Ticks for thirst to rise slaked -> parched at the reference body: 4.5
	 *  days of world time, which is ~4.5 min of watching. The faster of the two
	 *  need clocks, and about right for an animal -- death by thirst takes days,
	 *  not weeks. */
	@Unit("ticks")
	public static double THIRST_PERIOD = 4.5 * DAY;
	/** Ticks for hunger to rise sated -> starving in a RESTING reference body:
	 *  twice {@link #THIRST_PERIOD}, so appetite returns in twice the time
	 *  thirst does — the design's one rhythm anchor. No longer a clock of its
	 *  own: hunger rises only as regeneration drains the gut, and this
	 *  period holds because the gut is sized to it (see {@link #GUT_PER_MASS}).
	 *  Exertion adds appetite on top, which the old clock could not price. */
	@Unit("ticks")
	public static double HUNGER_PERIOD = 9.0 * DAY;
	/** Ticks of standing at water for a full drink, for a body of mass 1 --
	 *  three and a half hours of world time, nine seconds of watching: drinking
	 *  is an act with a duration, interruptible by simply walking away. A drink
	 *  from {@link #DRINK_ONSET} takes a quarter of it, a little over two
	 *  seconds, and a drier or bigger body longer. */
	@Unit("ticks")
	public static double DRINK_TICKS = days(0.15);
	/** Thirst at which a body starts to drink, and from which it keeps drinking
	 *  until it has had its fill. A body used to sip whenever it stood by water,
	 *  so a herd crossing a shore topped up a hundredth of its thirst in two or
	 *  three ticks and walked on: measured on the seed 7 demo world, the median
	 *  drink was 2-3 ticks, started at a thirst of 0.01-0.02, and 93-98% of
	 *  drinking ticks were spent walking. A drink is now a sitting of its own. */
	@Unit("thirst")
	public static double DRINK_ONSET = 0.25;
	/** Whether this body is mid-drink: set at {@link #DRINK_ONSET}, cleared
	 *  once its thirst is gone -- the thirst half of the feeding latch. */
	protected boolean drinking = false;

	/** Ticks this body takes over a full drink: {@link #DRINK_TICKS} for a body
	 *  of mass 1, longer for a bigger one by m^0.25 -- a mouth draws in
	 *  proportion to the burn (m^0.75) while the need it fills scales with the
	 *  body (m), so a big animal stands at the water longer. */
	public double drinkTicks() {
		return DRINK_TICKS * Math.pow(Math.max(1e-6, leanMass()), 0.25);
	}

	/** Whether this body is drinking or would be at water: thirsty past its
	 *  onset and not yet quenched. */
	public boolean drinkingNow() {
		return drinking;
	}

	/** Ticks a body of mass 1 takes to swallow a full gut. Eating used to be
	 *  as fast as the food would come away: a carcass gave up 1.5% of itself a
	 *  tick whatever ate it, and on the seed 7 demo world a grown hunter's meal
	 *  -- hunger 0.53 down to 0.12 -- took a median 23 ticks, under a second. A
	 *  mouth has a pace: see {@link #swallowRate}. */
	@Unit("ticks")
	public static double MEAL_TICKS = days(0.15);

	/** The most this body can swallow in a tick, in the assimilated energy the
	 *  gut is counted in: a full gut over {@link #MEAL_TICKS}, scaled as the
	 *  burn is (m^0.75) while the gut grows with the body (m), so a full meal
	 *  takes {@code MEAL_TICKS * m^0.25} and a big animal eats for longer. Sized
	 *  on the adult body, as the gut is ({@link #gutRoom}). */
	public double swallowRate() {
		return GUT_PER_MASS * Math.pow(Math.max(1e-6, adultMass()), 0.75) / MEAL_TICKS;
	}
	/** Gut of a reference body, in vegetation-energy units: eating
	 *  {@code GUT_PER_MASS * adultMass()} worth of food takes hunger from starving
	 *  to sated. Not a free knob: it equals {@code BASAL_RATE *
	 *  HUNGER_PERIOD} (0.0005 * 18000), which is what makes the resting burn
	 *  drain a full gut in exactly {@link #HUNGER_PERIOD} ticks — the
	 *  rhythm anchor, preserved by construction now that hunger has no clock
	 *  of its own. Change either factor and this must follow. */
	@Unit("food energy at mass 1")
	public static double GUT_PER_MASS = 9.0;
	/** Energy regenerated per tick by a fed, watered, healthy reference body at
	 *  rest — before the resting burn nets it down. Twelve times that burn, so an
	 *  idle ideal body refills empty glycogen in about half a day of world time
	 *  (half a minute of watching; the javadoc used to say a minute and a half,
	 *  which predates the store's resize and was never checked). It is also the
	 *  pace growth is funded at, which is why it is this high rather than the
	 *  few-times-basal an animal's gut manages: slowing it makes childhood
	 *  longer than a life. Exertion scales it down instead, see
	 *  {@link #EXERTION_WALK}. */
	@Unit("energy/tick at mass 1")
	public static double ASSIMILATION_RATE = 0.006;
	/** How hard a body can work before its digestion suffers, as a multiple of
	 *  the resting burn: the mint runs at full rate while the travel bill is at
	 *  most this many times basal — which is the reference walk, whose bill is
	 *  exactly twice basal at the reference pace — and falls as
	 *  {@code EXERTION_WALK · basal / travel} beyond it. Break-even between the
	 *  mint and the bill lands between the walk and a run, at every size. */
	@Unit("of basal")
	public static double EXERTION_WALK = 2.0;
	/** Fraction of glycogen kept as the exhaustion floor: below it the body is
	 *  collapsed — it can only crawl (see {@link #move}), not act. Collapse is
	 *  recoverable; death is health's decision alone. */
	@Unit("of glycogen")
	public static double EXHAUSTION = 0.05;
	/** Fraction of the genome's top speed a collapsed body can still make. */
	@Unit("of top speed")
	public static double CRAWL_SPEED = 0.25;
	/** A need at or above this is pegged, and starts eroding health. */
	@Unit("need level")
	public static double DEPRIVED = 0.95;
	/** Needs below this count as low: mending and breeding both require it. */
	@Unit("need level")
	public static double NEED_LOW = 0.5;
	/** Ticks between deprivation damage points: a pegged need kills through
	 *  health in ~2.5 days of world time (2.5 min of watching), slow enough that
	 *  rescue by a meal or a shore is a real possibility. */
	@Unit("ticks per hp lost")
	public static int DEPRIVATION_PERIOD = days(0.025); // ~36 min a point, so ~2.5 days to die
	/** Ticks per mended health point (divided by metabolic efficiency): a body
	 *  mends through from nothing in about eight days of world time, which is
	 *  minutes of fed, watered living to watch. */
	@Unit("ticks per hp mended")
	public static int MEND_PERIOD = days(0.08); // ~2 h a point, so ~8 days to heal through
	/** Ticks a budding (asexual) birth must be held for before it completes —
	 *  about two hours of world time, five seconds of sustained commitment to
	 *  watch; breaking off resets the act. */
	@Unit("ticks")
	public static int BREED_HOLD_TICKS = days(0.0825); // about two hours

	/** The hunger need, 0 (sated) .. 1 (starving). Metabolic bodies only. */
	protected double hunger = 0;
	/** The thirst need, 0 (slaked) .. 1 (parched). Metabolic bodies only. */
	protected double thirst = 0;

	public double getHunger() {
		return hunger;
	}

	/**
	 * How much the air multiplies the thirst clock: the vapour deficit's share.
	 * A body loses water to the air in proportion to the air's vapour pressure
	 * deficit -- how much more water the air could hold -- which is the
	 * saturation pressure at the air's temperature times how far from saturated
	 * it is. So heat and dryness are one law: warm air holds more, and dry air
	 * has more room. The clock is multiplied by {@code 1 + DRY_AIR_THIRST *
	 * deficit}, the deficit measured against the air the clock was tuned in
	 * (open ground in full sun at the ground's own temperature), so that air
	 * reads exactly 1. At 1.3 the air over water takes most of the rate off, a
	 * dark cave nearly half, a cool mesa top a little, and the air at a vent's
	 * mouth, forty degrees and parched, triples it: the two fields at the one
	 * seam VITALS.md 8 names, and a reason to stand by the water or in the
	 * shade, and to leave the vent.
	 */
	@Unit("of the thirst rate per unit of relative vapour deficit")
	public static double DRY_AIR_THIRST = 1.3;

	/** Saturation vapour pressure of air at {@code celsius}, in kPa: Tetens'
	 *  form of the Clausius-Clapeyron curve, the constants the meteorologists'
	 *  own. 1.94 kPa at the ground's 17 degrees, 8.2 at 42. */
	public static double saturationPressure(double celsius) {
		return 0.6108 * Math.exp(17.27 * celsius / (celsius + 237.3));
	}

	/** The vapour pressure deficit of air at {@code celsius} and relative
	 *  humidity {@code humidity}: what it could still take, in kPa. */
	public static double vapourDeficit(double celsius, double humidity) {
		return saturationPressure(celsius) * Math.max(0, 1 - humidity);
	}

	/** The thirst clock's multiplier in air at {@code celsius} and
	 *  {@code humidity}: exactly 1 in the reference air. Static so a scenario
	 *  can say what a body in a given air should read. */
	public static double dryness(double celsius, double humidity) {
		double reference = vapourDeficit(net.hedinger.prototype.engine.Climate.TEMP_SURFACE,
				net.hedinger.prototype.engine.Climate.HUMID_REFERENCE);
		return (1 + DRY_AIR_THIRST * vapourDeficit(celsius, humidity) / reference) / (1 + DRY_AIR_THIRST);
	}

	/** The centre of this body's comfort band, in degrees: the gene's, or the
	 *  ground's own temperature for a body with no genome. */
	public double thermalOptimum() {
		return genome == null ? net.hedinger.prototype.engine.Climate.TEMP_SURFACE : genome.thermalOptimum;
	}

	/** Half-width of this body's comfort band, in degrees: the gene's, floored
	 *  at the gene's own minimum, or the default band for a body with no genome. */
	public double thermalBreadth() {
		return genome == null ? 8.0 : Math.max(Genome.THERMAL_BAND_MIN, genome.thermalBreadth);
	}

	/**
	 * How much of its pace this body has in the air where it stands, 0..1.
	 * Inside its comfort band every body has all of it. Outside, a
	 * warm-blooded body still has all of it -- that is what the cold burn and
	 * the heat's water buy -- and a cold-blooded one falls away on a bell,
	 * {@code exp(-(gap / breadth)^2)} with the gap measured from the band's
	 * edge, so a band's width past its edge is a third of its pace. Between
	 * the two strategies the share is {@link Genome#thermogenesis}: what the
	 * body makes for itself it keeps, the rest is the air's. Multiplies the
	 * walk, the digestion and a hunter's bite cadence, which is where an
	 * ectotherm pays for the cold it does not burn against.
	 */
	public double thermalPerformance() {
		if (genome == null || genome.thermogenesis >= 1 || getWorld() == null) {
			return 1.0;
		}
		double t = getWorld().climate().temperatureAt(X, Y, getLvl());
		double gap = Math.max(0, Math.abs(t - thermalOptimum()) - thermalBreadth());
		if (gap <= 0) {
			return 1.0;
		}
		double bell = Math.exp(-(gap / thermalBreadth()) * (gap / thermalBreadth()));
		return genome.thermogenesis + (1 - genome.thermogenesis) * bell;
	}

	/** How far below its band the air where this body stands is, in degrees;
	 *  0 inside or above it. */
	protected double coldGap() {
		if (getWorld() == null) {
			return 0;
		}
		double t = getWorld().climate().temperatureAt(X, Y, getLvl());
		return Math.max(0, thermalOptimum() - thermalBreadth() - t);
	}

	/** How far above its band the air where this body stands is, in degrees;
	 *  0 inside or below it. */
	protected double heatGap() {
		if (getWorld() == null) {
			return 0;
		}
		double t = getWorld().climate().temperatureAt(X, Y, getLvl());
		return Math.max(0, t - thermalOptimum() - thermalBreadth());
	}

	/** The thirst clock's multiplier for keeping cool {@code gap} degrees over
	 *  the band: 1 inside it, {@link #HEAT_THIRST} per degree beyond, doubled
	 *  at full coat. */
	protected double heatThirst(double gap) {
		if (gap <= 0) {
			return 1.0;
		}
		return 1.0 + HEAT_THIRST * gap * (1 + (genome == null ? 0 : genome.insulation));
	}

	/** The energy this body burns this tick to stay warm: {@link #COLD_BURN}
	 *  per degree under its band, on its surface rather than its mass, for
	 *  the warm-blooded share of it and the share its coat lets out. */
	protected double coldCost() {
		double gap = coldGap();
		if (gap <= 0 || genome == null) {
			return 0;
		}
		return BASAL_RATE * Math.pow(leanMass(), 2.0 / 3.0) * COLD_BURN * gap
				* genome.thermogenesis * (1 - genome.insulation);
	}

	/** The air's multiplier on this body's thirst clock where it stands. */
	protected double dryness() {
		if (getWorld() == null) {
			return 1.0;
		}
		net.hedinger.prototype.engine.Climate c = getWorld().climate();
		return dryness(c.temperatureAt(X, Y, getLvl()), c.humidityAt(X, Y, getLvl()));
	}

	/**
	 * How long this body takes to dry out. {@link #THIRST_PERIOD} is an
	 * animal's pace; a clade whose living is different overrides it.
	 *
	 * <p>A hook rather than a field on the clade, because the thirst clock runs
	 * here in the entities layer and what a clade is FOR lives out in the
	 * ecosystem's niche cards. The body asks; the niche answers.
	 */
	protected double thirstPeriod() {
		return THIRST_PERIOD;
	}

	/**
	 * Whether this body is drinking something other than water where it stands.
	 *
	 * <p>False for anything that has to find a shore. A parasite riding a living
	 * host is the exception: what it drinks is mostly water, so a ride is a
	 * water supply and thirst is simply not one of its problems while it has
	 * one. The moment it has no host that stops being true, which is the whole
	 * point of giving it a short clock.
	 */
	protected boolean drinksWithoutWater() {
		return false;
	}

	public double getThirst() {
		return thirst;
	}

	/** The genome's pace-of-life multiplier, 1.0 for an average burner (or a
	 *  body without a genome). Scales every rate: need rise, regeneration,
	 *  mending — and the resting burn via {@link #metabolismRate}. */
	protected double metaEfficiency() {
		return genome != null ? genome.metabolism / META_REF : 1.0;
	}

	/**
	 * Digests food worth {@code amount} (vegetation-energy units): lowers
	 * hunger by its share of the mass-scaled gut. Deliberately never
	 * touches energy — satiation regenerates energy over time (VITALS.md), so
	 * a meal's power arrives gradually and an interrupted meal keeps exactly
	 * what was eaten.
	 */
	public void feed(double amount) {
		if (amount > 0) {
			double gut = GUT_PER_MASS * adultMass();
			swallowed += Math.min(amount, hunger * gut); // only what fit counts
			hunger = Math.max(0, hunger - amount / gut);
		}
	}

	/** Food units this body has digested over its lifetime — what actually fit
	 *  in the gut, not what was merely bitten. The measurable end of
	 *  {@link #feed}, for probes and the scenario suite. */
	private double swallowed = 0;

	public double totalSwallowed() {
		return swallowed;
	}

	/**
	 * Swallows {@code energy} worth of food: the {@code assimilation} share of
	 * it crosses the gut wall and the remainder passes straight through, drops
	 * where the animal is standing and fertilises that ground.
	 *
	 * <p>The one door food comes in by, so no eater can absorb a whole meal by
	 * going round the gate, and nothing an animal fails to digest leaves the
	 * world -- it goes back to the tile it was eaten on.
	 */
	protected void ingest(double energy, double assimilation) {
		if (energy <= 0) {
			return;
		}
		feed(energy * assimilation);
		enrich(X, Y, Z, EGESTA_FERTILITY * energy * (1 - assimilation));
	}

	/** Room left in the gut, in the same vegetation-energy units
	 *  {@link #feed} consumes — what a sated body can still swallow (0). */
	protected double gutRoom() {
		return hunger * GUT_PER_MASS * adultMass();
	}

	/**
	 * Whether an empty gut is actually starvation.
	 *
	 * <p>A body is starving only once it has nothing left to live on: no fat to
	 * mobilise and no glycogen past the exhaustion floor. Until then an empty
	 * gut is appetite, and what an animal does about appetite is go and eat.
	 * Starvation is the body beginning to catabolise itself, which is why it is
	 * the one hunger state that erodes health, and why a fat animal walks out
	 * of a famine a lean one dies in.
	 */
	public boolean starving() {
		return fat <= 1e-9 && glycogen <= EXHAUSTION * glycogenCapacity();
	}

	/** Whether the body has the reserve to act (bite, grab, breed, press):
	 *  below the exhaustion floor it is collapsed and can only crawl. */
	public boolean canExert() {
		return !metabolic || glycogen > EXHAUSTION * glycogenCapacity();
	}

	/** Legacy read: hydration is the complement of the thirst need. */
	public double getHydration() {
		return 1.0 - thirst;
	}

	/** Whether this body is standing at (or right beside) drinkable water:
	 *  any water or shallows tile in the 3x3 around its feet. */
	public boolean nearWater() {
		if (getWorld() == null) {
			return false;
		}
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				if (!getWorld().isValid(X + dx, Y + dy, Z)) {
					continue;
				}
				var tile = getWorld().getTile(X + dx, Y + dy, Z);
				// Any standing water drinks: the lake, its shallows, a bog pool.
				if (tile.isWater() || tile.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_SHALLOWS) {
					return true;
				}
			}
		}
		return false;
	}

	/** Fertility a reference-size corpse returns to the tile it rotted on
	 *  (neighbours get a fraction). Sized so a kill site visibly greens up
	 *  over a few generations without one death making a jungle. */
	private static final double ROT_FERTILITY = 0.10;

	@Override
	protected void onCorpseExpired() {
		// Nutrient closure (WORLDGEN-RESEARCH.md): a body that rots where it
		// fell feeds the ground. The bump scales with what is left of the body --
		// the bones and whatever meat rotted uneaten; what mouths took is theirs
		// and is not paid to the ground a second time -- and bleeds into the four
		// neighbouring tiles, so death sites become meadows: grass feeds grazers
		// feed predators feed grass. Items are inanimate and return nothing.
		if (this instanceof Item) {
			return;
		}
		double bump = ROT_FERTILITY * Math.max(0, carcassMass - eaten);
		enrich(X, Y, Z, bump);
		enrich(X + 1, Y, Z, bump * 0.4);
		enrich(X - 1, Y, Z, bump * 0.4);
		enrich(X, Y + 1, Z, bump * 0.4);
		enrich(X, Y - 1, Z, bump * 0.4);
	}

	private void enrich(double x, double y, double z, double amount) {
		if (getWorld() == null || !getWorld().isValid(x, y, z)) {
			return;
		}
		var t = getWorld().getTile(x, y, z);
		t.setFertility(Math.min(1.0, t.getFertility() + amount));
	}

	// ---- render-layer accessors -------------------------------------------
	// The painters (net.hedinger.prototype.render) draw this creature; they
	// read its state through here and never reach into sim internals.

	/** Species hostility index, keyed into the sprite sheets. */
	public int getHostility() {
		return hostile;
	}

	public double getLosRange() {
		return LOS_RANGE;
	}

	/**
	 * How much of its sight an eye keeps in a given light: the saturating
	 * {@code L (1 + dark) / (L + dark)}, exactly 1 in full sun for any eye,
	 * falling away as the light does, sooner for an eye that needs more of
	 * it. {@link #SIGHT_AMBIENT} floors the light.
	 *
	 * @param light the light at the viewer, as a share of the sky's
	 * @param dark  the eye's {@link Genome#nightEye}
	 */
	public static double dimSight(double light, double dark) {
		double l = Math.max(light, SIGHT_AMBIENT);
		if (l <= 0) {
			return 0;
		}
		return l * (1 + dark) / (l + dark);
	}

	/** The perception burn's factor for an eye: the sight it keeps in the
	 *  shade ({@link #SIGHT_PRICE_LIGHT}) against what the default eye keeps
	 *  there. 1 for the default. */
	public static double eyeCost(double dark) {
		double ref = dimSight(SIGHT_PRICE_LIGHT, Genome.NIGHT_EYE_HI);
		return ref > 0 ? dimSight(SIGHT_PRICE_LIGHT, dark) / ref : 1;
	}

	/** How far this body sees right now: its sight gene times what its eye
	 *  keeps of it in the light where it stands. The whole of it under the
	 *  open sky; less in a cave, by the eye; nothing in the pitch dark. The
	 *  gene's range where there is no world to read. */
	public double sightRange() {
		if (getWorld() == null) {
			return LOS_RANGE;
		}
		double dark = genome != null ? genome.nightEye : Genome.NIGHT_EYE_HI;
		double kept = dimSight(getWorld().climate().lightAt(X, Y, getLvl()), dark);
		return LOS_RANGE * Math.max(darkSight(), kept);
	}

	/** The share of its sight gene this body keeps in any light, pitch black
	 *  included: 0 by default -- nothing sees in no light -- and more for a
	 *  clade whose senses are not its eyes alone (see TestNPC). */
	protected double darkSight() {
		return 0;
	}

	/** Whether this body sees {@code e} from where it stands: in its field of
	 *  view, within the sight its eye keeps in this light, with a clear line. */
	public boolean sees(Entity e) {
		return isInLOS(e);
	}

	public double getLosFov() {
		return LOS_FOV;
	}

	public boolean debugDrawLOS() {
		return drawLOS;
	}

	public boolean debugDrawPing() {
		return drawPing;
	}

	public boolean debugDrawLine() {
		return drawLine;
	}

	public boolean debugDrawTrace() {
		return drawTrace;
	}

	public float getPing() {
		return ping;
	}

	/** Advances the debug ping sweep one frame (render-driven, sim-inert). */
	public void advancePing() {
		ping += 0.3;
		if (ping > LOS_RANGE) {
			ping = -SEARCH_FREQ;
		}
	}

	public double getTargetX() {
		return tX;
	}

	public double getTargetY() {
		return tY;
	}

	public java.util.Collection<NPC> targetsView() {
		return targets.values();
	}

	public java.util.Collection<NPC> focusTargetsView() {
		return focusTargets.values();
	}

	public String getMessage() {
		return message;
	}

	public int getMessageFade() {
		return message_fade;
	}

	public int getMessageFadeMax() {
		return mesage_fade_max;
	}

	/** Ages the floating speech bubble one frame (render-driven, sim-inert). */
	public void fadeMessage() {
		message_fade--;
	}

	@Override
	protected void think() {
		// to be overwritten by other entities
		// ...this is for the generic type:

		// tX = getWorld().getMouseX();
		// tY = getWorld().getMouseY();
		// tZ = getWorld().getMouseZ();

	}

	@Override
	public void kill() {
		recordDeath("unknown"); // fallback tag: real causes were recorded first
		if (age >= 0) {
			// Freshly dead: the lean mass divides into its three pools and the decay
			// clock waits on the fresh one. Flesh drained off it alive is not on it.
			// Fat is all meat -- bones do not get fatter -- half fresh, half
			// decayed, so a fed life leaves a richer body for hunter and scavenger
			// alike, and a starved one leaves bones.
			// The womb is meat too: what it held joins the fat it was put by as.
			fat += wombMass();
			womb = 0;
			wombCapacity = 0;
			wombFertile = false;
			double m = leanMass();
			carcassMass = m + fat;
			freshFull = FRESH_SHARE * m * lean + fat / 2;
			fresh = freshFull;
			freshFat = fat / 2;
			decayed = (1 - FRESH_SHARE) * SCAVENGER_SHARE * m + fat / 2;
			decayedFat = fat / 2;
			fat = 0;
			eaten = 0;
			spoiled = 0;
			// The air where the body fell sets the pace of its clocks from here:
			// warm air spoils and rots it faster, cold air slower, by the Q10;
			// damp air faster and dry air slower, against the floor's own air.
			if (getWorld() != null) {
				double t = getWorld().climate().temperatureAt(X, Y, getLvl());
				double base = net.hedinger.prototype.engine.Climate.baseTemperature(getWorld(), getLvl());
				double h = getWorld().climate().humidityAt(X, Y, getLvl());
				double href = net.hedinger.prototype.engine.Climate.referenceHumidity(getWorld(), getLvl());
				rotPace = rotPace(t, base, h, href);
				if (deathspan > 0 && rotPace > 0) {
					deathspan = Math.max(1, (int) Math.round(deathspan / rotPace)); // 0 is "gone at once" and stays so
				}
			}
		}
		age = -1;
	}

	@Override
	public boolean isFlying() {
		return flying;
	}

	/**
	 * The separation spring: bodies that overlap shove each other apart.
	 *
	 * <p>Two pairs are exempt, and the second is about the air.
	 */
	@Override
	public void collisionCheck() {
		for (NPC npc : targets.values()) {
			springAgainst(npc);
		}
	}

	/**
	 * The separation spring against one neighbour: a touching body is pushed
	 * off, a quarter of the overlap a tick. Never against something bound to
	 * us -- a captive or rider we carry, or the host we ride: they move
	 * together, so the spring would just fight the carry (and stall a hauler
	 * pushing against its own load). Nor against something at a different
	 * altitude: flight here is not a height, Z is the level, so a flyer stands
	 * in the same cell space as a walker and this spring once saw two bodies
	 * at one point -- the steward's drone barged grazers along the ground it
	 * was flying over. Every other close interaction already asks (grab, bite,
	 * mate); the spring was the one that never did.
	 */
	protected void springAgainst(NPC npc) {
		float spring = 0.25f;
		if (npc == this || npc.getAttachTarget() == this || getAttachTarget() == npc) {
			return;
		}
		if (npc.isFlying() != isFlying()) {
			return;
		}
		double dx = npc.getX() - getX();
		double dy = npc.getY() - getY();
		if (canTouch(npc)) {
			dX += -dx * spring;
			dY += -dy * spring;
		}
	}

	// |///////////////////////////////
	// |///////////////////////////////////////////////////////////////
	// LOS METHODS
	// |///////////////////////////////////////////////////////////////
	// |///////////////////////////////

	/**
	 * Whether two bodies are close enough to be in contact.
	 *
	 * <p>A floor is solid to the touch. Standing on a deck you cannot reach the
	 * body one storey under your feet, and it cannot reach you — which the
	 * arithmetic below does not say on its own: it folds the level index into
	 * the distance as though a storey were a tile, so a body directly beneath
	 * reads as 1.0 away, and any pair whose radii sum past that was touching
	 * through the deck plate. The same reading that let sight and a taser cross
	 * a floor.
	 *
	 * <p>The exceptions are the openings — a ramp joining the two floors, or a
	 * hole or drop-shaft under the upper body. A hole is the one place a floor
	 * is not there, so reaching through it is reaching through nothing.
	 *
	 * <p>Nothing in the world exercises this today and it is worth saying so
	 * plainly: entity perception is already filtered to one level, so the
	 * neighbour list this is called against never contains a body from another
	 * floor — measured at zero cross-level calls in six thousand ticks. The
	 * guard is here because the correctness belongs to this method rather than
	 * to a filter in a different class that happens to run first. A caller that
	 * does not have that filter gets the right answer now.
	 */
	protected boolean canTouch(Entity e) {
		if (getLvl() != e.getLvl() && !reachesBetweenFloors(e)) {
			return false;
		}
		// Squared-distance compare: equivalent to distance(e) < minDist for
		// non-negative values, without the per-neighbour sqrt.
		double ddx = e.getX() - X;
		double ddy = e.getY() - Y;
		double ddz = e.getZ() - Z;
		double minDist = e.getSize() / 2 + getSize() / 2;
		return ddx * ddx + ddy * ddy + ddz * ddz < minDist * minDist;
	}

	/** Whether an opening stands between these two bodies' floors, where they
	 *  are: a hole or drop-shaft under the upper one, or either of them on the
	 *  ramp that joins the pair. Adjacent floors only -- an opening reaches one
	 *  storey, and two storeys is a floor with a floor under it. */
	private boolean reachesBetweenFloors(Entity e) {
		if (Math.abs(getLvl() - e.getLvl()) != 1 || getWorld() == null) {
			return false;
		}
		Entity upper = getLvl() > e.getLvl() ? this : e;
		Entity lower = upper == this ? e : this;
		net.hedinger.prototype.engine.Tile over = getWorld().getTile(upper.getX(), upper.getY(), upper.getZ());
		if (over != null && over.isDrop()) {
			return true; // standing over the hole, reaching down through it
		}
		return onRampTo(upper, lower.getLvl()) || onRampTo(lower, upper.getLvl());
	}

	/** Whether {@code b} stands on a ramp whose far end is level {@code other}. */
	private boolean onRampTo(Entity b, int other) {
		net.hedinger.prototype.engine.Tile t = getWorld().getTile(b.getX(), b.getY(), b.getZ());
		if (t == null) {
			return false;
		}
		if (t.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPUP) {
			return b.getLvl() + 1 == other;
		}
		if (t.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPDOWN) {
			return b.getLvl() - 1 == other;
		}
		return false;
	}

	protected boolean isInLOS() {
		return getWorld().hasLOS(X, Y, Z, D, tX, tY, tZ, sightRange(), LOS_FOV);
	}

	protected boolean isInLOS(Entity e) {
		if (e == null) {
			return false;
		}

		return getWorld().hasLOS(X, Y, Z, D, e.getX(), e.getY(), e.getZ(), sightRange(), LOS_FOV);
	}

	protected boolean isInLOS(double dist, double fov) {
		return getWorld().hasLOS(X, Y, Z, D, tX, tY, tZ, dist, fov);
	}

	protected boolean isValidMoveDestination() {
		if ((int) tZ != (int) Z) {
			// A waypoint across a ramp's edge. It holds while this body still stands
			// on the ramp that leads there; sight is not asked, because what lies
			// between is the ramp itself, and on this floor the target tile is the
			// rock or the hole the ramp runs into.
			if (getWorld().stepLevel(X, Y, Z, tX, tY) != (int) tZ) {
				return false;
			}
			net.hedinger.prototype.engine.Tile there = getWorld().getTile(tX, tY, tZ);
			return there != null && (isFlying() ? there.isFlyable() : there.isWalkable());
		}
		if (!isFlying() && !getWorld().getTile(tX, tY, tZ).isWalkable()) {
			return false;
		}
		if (isFlying() && !getWorld().getTile(tX, tY, tZ).isFlyable()) {
			return false;
		}
		return getWorld().hasLOS(X, Y, Z, D, tX, tY, tZ, 99, Math.PI);
	}

	protected boolean isInLOS(double x, double y, double z) {
		return getWorld().hasLOS(X, Y, Z, D, x, y, z, sightRange(), LOS_FOV);
	}

	protected boolean isInLOS(double x, double y, double z, double dist, double fov) {
		return getWorld().hasLOS(X, Y, Z, D, x, y, z, dist, fov);
	}

	// |///////////////////////////////
	// |///////////////////////////////////////////////////////////////
	// MOVEMENT METHODS
	// |///////////////////////////////////////////////////////////////
	// |///////////////////////////////

	/**
	 * The level a roam waypoint at {@code (x, y)} belongs to: the one a walk from
	 * here to it lands on ({@link World#stepLevel}).
	 *
	 * <p>Roam picks its waypoints on its own floor and refuses one that is not
	 * walkable there. Past a ramp's edge, on its own floor, worldgen always puts
	 * the rock the ramp climbs out of or the hole it pours into, so a waypoint
	 * across the edge was always refused and nothing that only roams ever changed
	 * level. The ground over that edge is the next floor's; naming the waypoint's
	 * level that way makes a ramp, to a wanderer, the ground that leads somewhere
	 * it is.
	 */
	private double waypointLevel(double x, double y) {
		return getWorld().stepLevel(X, Y, Z, x, y);
	}

	/** Steers at the roam waypoint: by sight on this floor, and straight on
	 *  across a ramp's edge, where there is nothing to see past but the ramp. */
	private void walkToWaypoint(double speed, int turn) {
		if ((int) tZ != (int) Z) {
			steer(speed, turn);
		} else {
			chase(speed, turn);
		}
	}

	protected void roam(double speed, int turn) {
		boolean bool = isValidMoveDestination();

		if (!bool) {
			tX = X;
			tY = Y;
			tZ = Z;
			dX = 0;
			dY = 0;
			dZ = 0;
		}

		if (isColliding()) {
			tX = X;
			tY = Y;
			tZ = Z;
		}

		if (distance() < 0.05) {
			double d = 0.5 + Utils.random() * 0.7;
			double a = variation(D, Math.PI * 0.5);
			if (Utils.random() * 4 < 1) {
				a = Utils.random() * 2 * Math.PI;
			}

			tX = X + d * Math.cos(a);
			tY = Y + d * Math.sin(a);
			tZ = waypointLevel(tX, tY);

		} else {
			walkToWaypoint(speed, turn);
		}

	}

	protected void roam(double speed, int turn, double direction) {
		boolean bool = isValidMoveDestination();

		if (!bool) {
			tX = X;
			tY = Y;
			tZ = Z;
			dX = 0;
			dY = 0;
			dZ = 0;
		}

		if (isColliding()) {
			tX = X;
			tY = Y;
			tZ = Z;
		}

		if (distance() < 0.05) {
			double d = 0.5 + Utils.random() * 3;
			double a = variation(direction, Math.PI * 0.25);
			if (Utils.random() * 10 < 1) {
				a = Utils.random() * 2 * Math.PI;
			}

			tX = X + d * Math.cos(a);
			tY = Y + d * Math.sin(a);
			tZ = waypointLevel(tX, tY);

		} else {
			walkToWaypoint(speed, turn);
		}

	}

	protected boolean chase(double speed, int turn) {
		if (!isInLOS(tX, tY, tZ, -1, Math.PI)) {
			dX = 0;
			dY = 0;
			dZ = 0;
			return false;
		}
		steer(speed, turn);
		return true;
	}

	/** Turns toward the target and, once roughly facing it, steps. Asks nothing
	 *  about sight: that is the caller's to have settled. */
	private void steer(double speed, int turn) {
		double angle = Math.atan2(Y - tY, X - tX) + Math.PI;

		if (D >= 2 * Math.PI) {
			D -= 2 * Math.PI;
		}
		if (D < 0) {
			D += 2 * Math.PI;
		}

		if (angle > 2 * Math.PI) {
			angle -= 2 * Math.PI;
		}
		if (angle < 0) {
			angle += 2 * Math.PI;
		}

		double dA = angle - D;

		if (dA > Math.PI) {
			dA = -2 * Math.PI + dA;
		}
		if (dA < -Math.PI) {
			dA = 2 * Math.PI + dA;
		}

		if (Math.abs(dA) < Math.PI * 0.05f) {
			D = angle;
		} else if (dA > 0) {
			D += (Math.sqrt(Math.abs(dA)) / turn);
		} else if (dA < 0) {
			D -= (Math.sqrt(Math.abs(dA)) / turn);
		}

		if (Math.abs(dA) > Math.PI * 0.25) {
			dX = 0;
			dY = 0;
			dZ = 0;
		} else {
			move(speed, D);
		}
	}

	protected boolean follow(double speed, int turn, Entity e, double radius) {
		if (e == null) {
			return false;
		}

		if (!isInLOS(e.getX(), e.getY(), e.getZ(), -1, Math.PI)) {
			dX = 0;
			dY = 0;
			dZ = 0;
			return false;
		}
		double angle = Math.atan2(Y - tY, X - tX) + Math.PI;

		if (D >= 2 * Math.PI) {
			D -= 2 * Math.PI;
		}
		if (D < 0) {
			D += 2 * Math.PI;
		}

		if (angle > 2 * Math.PI) {
			angle -= 2 * Math.PI;
		}
		if (angle < 0) {
			angle += 2 * Math.PI;
		}

		double dA = angle - D;

		if (dA > Math.PI) {
			dA = -2 * Math.PI + dA;
		}
		if (dA < -Math.PI) {
			dA = 2 * Math.PI + dA;
		}

		if (dA > 0) {
			D += (Math.sqrt(Math.abs(dA)) / turn);
		} else if (dA < 0) {
			D -= (Math.sqrt(Math.abs(dA)) / turn);
		}

		if (Math.abs(dA) > Math.PI * 0.5) {
			dX = 0;
			dY = 0;
			dZ = 0;
		}
		if (distance(e.getX(), e.getY(), e.getZ()) < radius) {
			roam(speed, turn);
		} else {
			move(speed, D);
		}
		return true;
	}

	protected boolean flee(double speed, int turn, Entity e, double radius) {

		double angle = Math.atan2(Y - tY, X - tX) + Math.PI;

		if (angle > 2 * Math.PI) {
			angle -= 2 * Math.PI;
		}
		if (angle < 0) {
			angle += 2 * Math.PI;
		}

		double dA = angle - D + Math.PI;

		if (dA > Math.PI) {
			dA = -2 * Math.PI + dA;
		}
		if (dA < -Math.PI) {
			dA = 2 * Math.PI + dA;
		}

		double dir = D;

		if (dA > 0) {
			dir += (Math.sqrt(Math.abs(dA)) / turn);
		} else if (dA < 0) {
			dir -= (Math.sqrt(Math.abs(dA)) / turn);
		}

		roam(speed, turn, dir);

		return true;
	}

	protected void turn(double speed, int turn) {
		double angle = Math.atan2(Y - tY, X - tX) + Math.PI;

		if (D >= 2 * Math.PI) {
			D -= 2 * Math.PI;
		}
		if (D < 0) {
			D += 2 * Math.PI;
		}

		if (angle > 2 * Math.PI) {
			angle -= 2 * Math.PI;
		}
		if (angle < 0) {
			angle += 2 * Math.PI;
		}

		double dA = angle - D;

		if (dA > Math.PI) {
			dA = -2 * Math.PI + dA;
		}
		if (dA < -Math.PI) {
			dA = 2 * Math.PI + dA;
		}

		if (dA > 0) {
			D += (Math.sqrt(Math.abs(dA)) / turn);
		} else if (dA < 0) {
			D -= (Math.sqrt(Math.abs(dA)) / turn);
		}
	}

	int backup_collide = -1;

	protected void backup(double speed) {
		if (backup_collide > 400) {
			backup_collide = -1;
		}

		if (backup_collide == -1) {
			if (D > 2 * Math.PI) {
				D -= 2 * Math.PI;
			}
			if (D < 0) {
				D += 2 * Math.PI;
			}
		} else if (backup_collide == 0) {
			D = Utils.random() * Math.PI * 2;
			backup_collide = 1;
		} else {
			backup_collide++;
		}

		dX = speed * Math.cos(D + Math.PI);
		dY = speed * Math.sin(D + Math.PI);

		dX = variation(dX, dX * 0.1);
		dY = variation(dY, dY * 0.1);

		if (isColliding()) {
			backup_collide = 0;
		}

	}

	protected void move(double speed) {
		move(speed, D);
	}

	protected void move(double speed, double dir) {

		D = dir;

		if (D > 2 * Math.PI) {
			D -= 2 * Math.PI;
		}
		if (D < 0) {
			D += 2 * Math.PI;
		}

		// Collapse (VITALS.md): a body below its exhaustion floor can still crawl —
		// slowly, toward food two tiles away — but nothing more. Clamping at the
		// one movement choke point covers every behaviour and mind alike.
		if (!canExert()) {
			speed = Math.min(speed, this.speed * CRAWL_SPEED);
		}

		// The air's pace: an ectotherm outside its band is as slow as the air
		// is far from it, an endotherm is not. Applied here, at the one choke
		// point every walk goes through, so a chase, a flight, an explore and
		// a drive to open ground all slow alike.
		speed *= thermalPerformance();

		dX = speed * Math.cos(D);
		dY = speed * Math.sin(D);

		dX = variation(dX, dX * 0.1);
		dY = variation(dY, dY * 0.1);
	}

	// |///////////////////////////////
	// NAVIGATION METHODS
	// |///////////////////////////////

	protected void generatePath(double x, double y, double z) {
		generatePath(x, y, z, false);
	}

	/** As above, with {@code throughDoors} planning the route as though every
	 *  door on the way were open — for a body that opens them, see
	 *  {@link net.hedinger.prototype.engine.Tile#calcConnected(net.hedinger.prototype.engine.World, boolean, boolean)}. */
	protected void generatePath(double x, double y, double z, boolean throughDoors) {
		path = getWorld().findPath(X, Y, Z, x, y, z, throughDoors, getPixelSize());
		if (path.size() == 0) {
			path = null;
		}
	}

	protected boolean followPath(double speed, int turn) {
		if (path == null) {
			dX = 0;
			dY = 0;
			dZ = 0;
			return false;
		}
		if (path.size() == 0) {
			path = null;
			return true;
		}

		if (getWorld().distance(X, Y, Z, tX, tY, tZ) < 0.2) {
			int next = path.pop();
			int c = getWorld().hashCol(next);
			int r = getWorld().hashRow(next);
			int l = getWorld().hashLvl(next);

			tX = c + variation(0.5, 0.2);
			tY = r + variation(0.5, 0.2);
			tZ = l;

			dX = 0;
			dY = 0;
			dZ = 0;
			return true;
		}

		return chase(speed, turn);
	}

	protected boolean followPath2(double speed, int turn) {
		if (path == null) {
			dX = 0;
			dY = 0;
			dZ = 0;
			return false;
		}
		if (path.size() == 0) {
			path = null;
			return false;
		}

		if (getWorld().distance(X, Y, Z, tX, tY, tZ) < 0.5) {
			int next = path.pop();

			int c = getWorld().hashCol(next);
			int r = getWorld().hashRow(next);
			int l = getWorld().hashLvl(next);

			if (path.size() < 2) {
				tX = c + variation(0.5, 0.25);
				tY = r + variation(0.5, 0.25);
			} else {
				tX = c + variation(0.5, 0.005);
				tY = r + variation(0.5, 0.005);
			}
			tZ = l;

			dX = 0;
			dY = 0;
			dZ = 0;
			return true;
		}

		return chase(speed, turn);

	}

	// |///////////////////////////////
	// |///////////////////////////////////////////////////////////////
	// TARGET METHODS
	// |///////////////////////////////////////////////////////////////
	// |///////////////////////////////

	protected boolean lockTarget(NPC target, double variation) {
		if (target == null) {
			return false;
		}

		tX = target.getX() + variation(0, variation);
		tY = target.getY() + variation(0, variation);
		tZ = target.getZ();

		return true;
	}

	protected boolean lockTarget(NPC target) {
		if (target == null) {
			return false;
		}

		tX = target.getX();
		tY = target.getY();
		tZ = target.getZ();

		return true;
	}

	protected NPC getClosestNPC(TreeMap<Double, NPC> list) {
		if (list == null) {
			return null;
		}
		if (list.isEmpty()) {
			return null;
		}

		return list.firstEntry().getValue();
	}

	protected NPC getClosestNPC(TreeMap<Double, NPC> list, int stat) {
		if (list == null) {
			return null;
		}

		for (NPC e : list.values()) {
			if (e != null) {
				if (e.getStatus() == stat) {
					return e;
				}
			}
		}

		return null;
	}

	protected NPC getClosestNPC(TreeMap<Double, NPC> list, int age, boolean older) {
		if (list == null) {
			return null;
		}

		for (NPC e : list.values()) {
			if (e != null) {
				if (older && e.getAge() > age) {
					return e;
				}
				if (!older && e.getAge() < age) {
					return e;
				}
			}
		}

		return null;
	}

	/**
	 * checks to see if target is dead
	 *
	 * @param t
	 *            target entity
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @return
	 */
	protected boolean killedTarget(NPC t, double range, double fov) {
		if (t == null) {
			return false;
		}

		if (t.isDead()) {
			return true;
		}

		return false;
	}

	/**
	 * checks to see if target is outside seeker LOS
	 *
	 * @param t
	 *            target entity
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @return
	 */
	protected boolean lostTarget(NPC t, double range, double fov) {
		if (t == null) {
			return false;
		}

		if (!isInLOS(t.getX(), t.getY(), t.getZ(), range, fov)) {
			return true;
		}

		return false;
	}

	/**
	 * checks to see if target is not null, alive, and of valid type
	 *
	 * @param t
	 *            target Entity
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param types
	 *            valid entity types
	 * @return if Entity t is a valid target
	 */
	protected boolean validTarget(NPC t, double range, double fov, String type, boolean include) {
		String[] types = new String[1];
		types[0] = type;

		if (t == null) {
			return false;
		}

		if (t.isDead()) {
			return false;
		}

		if (!World.includesType(t.getEntityTypeName(), types) && include) {
			return false;
		}

		if (!World.excludesType(t.getEntityTypeName(), types) && !include) {
			return false;
		}

		return true;
	}

	/**
	 * checks to see if target is not null, alive, and of valid type
	 *
	 * @param t
	 *            target Entity
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param types
	 *            valid entity types
	 * @return if Entity t is a valid target
	 */
	protected boolean validTarget(NPC t, double range, double fov, String[] types, boolean include) {
		if (t == null) {
			return false;
		}

		if (t.isDead()) {
			return false;
		}

		if (!World.filterType(t.getEntityTypeName(), types, include)) {
			return false;
		}

		return true;
	}

	/**
	 * checks to see if target is not null, alive, in LOS, and of valid type.
	 * Uses entity variables for the LOS.
	 *
	 * @param t
	 *            target Entity
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param types
	 *            valid entity types
	 * @return if Entity t is a valid target
	 */
	protected boolean seeTarget(NPC t, String type, boolean include) {
		String[] types = new String[1];
		types[0] = type;

		return seeTarget(t, sightRange(), LOS_FOV, types, include);
	}

	/**
	 * checks to see if target is not null, alive, in LOS, and of valid type.
	 *
	 * @param t
	 *            target Entity
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param types
	 *            valid entity types
	 * @return if Entity t is a valid target
	 */
	protected boolean seeTarget(NPC t, double range, double fov, String type, boolean include) {
		String[] types = new String[1];
		types[0] = type;

		return seeTarget(t, range, fov, types, include);
	}

	/**
	 * checks to see if target is not null, alive, in LOS, and of valid type.
	 * Uses entity variables for the LOS.
	 *
	 * @param t
	 *            target Entity
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param types
	 *            valid entity types
	 * @return if Entity t is a valid target
	 */
	protected boolean seeTarget(NPC t, String[] types, boolean include) {
		return seeTarget(t, sightRange(), LOS_FOV, types, include);
	}

	/**
	 * checks to see if target is not null, alive, in LOS, and of valid type.
	 * Uses entity variables for the LOS.
	 *
	 * @param t
	 *            target Entity
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param types
	 *            valid entity types
	 * @return if Entity t is a valid target
	 */
	protected boolean seeTarget(NPC t, double range, double fov, String[] types, boolean include) {
		if (!validTarget(t, range, fov, types, include)) {
			return false;
		}

		if (!isInLOS(t.getX(), t.getY(), t.getZ(), range, fov)) {
			return false;
		}

		return true;
	}

	protected boolean seeTarget(NPC t, double range, double fov) {
		if (t == null) {
			return false;
		}
		if (t.isDead()) {
			return false;
		}

		if (!isInLOS(t.getX(), t.getY(), t.getZ(), range, fov)) {
			return false;
		}

		return true;
	}

	/** Keeps only the nearest k entries of a distance-sorted target map. */
	private TreeMap<Double, NPC> capNearest(TreeMap<Double, NPC> in, int k) {
		if (in == null || in.size() <= k) {
			return in;
		}
		TreeMap<Double, NPC> out = new TreeMap<Double, NPC>();
		for (Double key : in.navigableKeySet()) {
			out.put(key, in.get(key));
			if (out.size() >= k) {
				break;
			}
		}
		return out;
	}

	/**
	 * What this body perceives this tick, nearest first: the list the act path
	 * reads for touching, grabbing, boarding, mating and the nearest-neighbour
	 * channels. The legacy scan below is the default; a body with a sense pass
	 * of its own feeds the same list from that pass instead (TestNPC), so it
	 * perceives its neighbours once a pass and not twice a tick.
	 */
	protected TreeMap<Double, NPC> perceive(TreeMap<Double, NPC> previous) {
		return scanTargets(previous);
	}

	private TreeMap<Double, NPC> scanTargets(TreeMap<Double, NPC> ts) {
		// Staggered update: instead of each NPC re-scanning its neighbourhood at
		// a random ~1/SEARCH_FREQ chance (which clumps -- many can fire on the
		// same tick), give every NPC a fixed phase from its ID so exactly
		// 1/period of the population does the expensive full scan each tick. The
		// period is one of the two clocks (Scan).
		if (net.hedinger.prototype.engine.Scan.due(age, getID(), SEARCH_FREQ)) {
			// Bounded nearest-K gather: cost is O(K), not O(local density).
			return getWorld().searchNearestNPC(X, Y, Z, D, sightRange(), LOS_FOV, getID(), MAX_NEIGHBORS);
		}

		// Revalidate the cached list in place -- no defensive copy needed, the
		// output map is separate and nothing here mutates the source.
		TreeMap<Double, NPC> output = new TreeMap<Double, NPC>();
		if (ts != null) {
			double reach = sightRange(); // one read of the light for the whole list
			for (NPC e : ts.values()) {
				if (seeTarget(e, reach, LOS_FOV, "", false)) {
					if (isFriendly() && e.isHostile()) {
						if (!isDead() && !e.isDead()) {
							e.mark();
						}
					}
					output.put(distance(e.getX(), e.getY(), e.getZ()), e);
				}
			}
		}

		return capNearest(output, MAX_NEIGHBORS);
	}

	/**
	 * updates, validates and returns a new target list that matches LOS and
	 * Entity type paramters. SF IS ENABLED. Uses entity variables for the
	 * Search Frequency and LOS.
	 *
	 * @param ts
	 *            old target list
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param type
	 *            valid entity type
	 * @return updated target list
	 */
	protected TreeMap<Double, NPC> getTargets(TreeMap<Double, NPC> ts, String type, boolean include) {
		String[] types = new String[1];
		types[0] = type;

		return getTargets(ts, types, include);
	}

	/**
	 * updates, validates and returns a new target list that matches LOS and
	 * Entity type paramters. SF IS ENABLED
	 *
	 * @param ts
	 *            old target list
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param type
	 *            valid entity type
	 * @return updated target list
	 */
	protected TreeMap<Double, NPC> getTargets(int sf, TreeMap<Double, NPC> ts, double range,
			double fov, String type, boolean include) {
		String[] types = new String[1];
		types[0] = type;

		return getTargets(sf, ts, range, fov, types, include);
	}

	/**
	 * updates, validates and returns a new target list that matches LOS and
	 * Entity type paramters. SF IS ENABLED. Uses entity variables for the
	 * Search Frequency and LOS.
	 *
	 * @param ts
	 *            old target list
	 * @param type
	 *            valid entity types
	 * @return updated target list
	 */
	protected TreeMap<Double, NPC> getTargets(TreeMap<Double, NPC> ts, String[] types,
			boolean include) {
		return getTargets(SEARCH_FREQ, ts, sightRange(), LOS_FOV, types, include);
	}

	/**
	 * updates, validates and returns a new target list that matches LOS and
	 * Entity type paramters. SF IS ENABLED
	 *
	 * @param sf
	 *            search frequency
	 * @param ts
	 *            old target list
	 * @param range
	 *            range of seeker
	 * @param fov
	 *            field of view of seeker
	 * @param type
	 *            valid entity types
	 * @return updated target list
	 */
	protected TreeMap<Double, NPC> getTargets(int sf, TreeMap<Double, NPC> ts, double range,
			double fov, String[] types, boolean include) {

		// Filters the current perception list (the targets field -- note the ts
		// parameter was historically ignored here) into a fresh map. Iterate the
		// source directly; the old defensive temp copy doubled the boxed-key
		// TreeMap allocations of every think() tick.
		TreeMap<Double, NPC> output = new TreeMap<Double, NPC>();

		for (NPC e : targets.values()) {
			if (isLegalTarget(e, range, fov, types, include)) {
				output.put(distance(e.getX(), e.getY(), e.getZ()), e);
			}
		}

		return output;
	}

	protected boolean isLegalTarget(NPC t, double range, double fov, String[] types, boolean include) {
		if (t == null) {
			return false;
		}
		if (t.isDead()) {
			return false;
		}
		if (!World.filterType(t.getEntityTypeName(), types, include)) {
			return false;
		}

		return true;
	}

	// ======================================================
	// PUBLIC GETTERS AND SETTERS PUBLIC GETTERS AND SETTERS
	// ======================================================

	public int getStatus() {
		return status;
	}

	public Color getColor() {
		return col;
	}

	@Override
	public int getPixelSize() {
		return size;
	}

	/** Whether this body is deliberately operating a fixture this tick --
	 *  what a button (as opposed to a pressure plate) responds to. */
	public boolean wantsInteract() {
		return interactIntent;
	}

	@Override
	public float getSize() {
		return size / (float) ResourceManager.tileSize;
	}

	@Override
	public boolean isHostile() {
		return hostile == 2;
	}

	public boolean isFriendly() {
		return hostile == 0;
	}

	@Override
	public boolean isDetected() {
		return detected > 0;
	}

	public boolean canMate() {
		return false;
	}

	public void eat(int amount) {
		if (isDead() && !isRemoved()) {
			age -= amount;
		}
	}

	/**
	 * Energy in one unit of vegetation. Grass is <b>bulk food</b>: a whole tile
	 * stripped bare is worth well under half of what a body of reference mass is
	 * worth as meat, and it takes a hundred times as long to get. That asymmetry is
	 * the point — it is what makes grazing a full-time occupation and predation an
	 * event, and it is why a herd is spread thin over the map while hunters are few.
	 *
	 * <p>Calibrated against the live world rather than chosen: the crop rate and this
	 * figure multiply into a herbivore's income per tick, so they cannot be set
	 * independently. The floor was originally measured under the satiation-state
	 * mint (60k ticks, crop rate 0.003: below 0.75 predators starved to their
	 * floor, at 0.25 the herd itself stopped breeding); now that energy is
	 * food-backed this figure prices grass for real, and the ecology scenarios —
	 * herd growth, hunter survival, the seeded demo world — are the gate that
	 * re-verifies 0.75 still carries the food chain.
	 *
	 * <p>Cut from 15 to 10 together with the crop rate's cut to a third: the two
	 * multiply, so a grazer's best income per tick is about two ninths of what it
	 * was. Swept in CreaturesGrowToAdultSize's fixture at a crop rate of 0.00225,
	 * growth held down to 8 and a childhood ran out of its bound at 7.5 --
	 * digestion, not grazing, paces a childhood above that.
	 */
	@Unit("energy per vegetation")
	public static double PLANT_DENSITY = 10.0;

	/**
	 * Energy in one unit of a fungus bed, the caves' plant: richer than grass,
	 * the same share of it crossing the gut ({@link #PLANT_ASSIMILATION}). A bed
	 * regrows at 60% of grass's pace and needs no light, so before this a cave
	 * fed a grazer on 60% of what the same patch of meadow did; at 15 a unit
	 * grazed below ground is worth half again a unit grazed above it, and a bed's
	 * best daily yield in energy is 0.9 of a meadow tile's.
	 */
	@Unit("energy per vegetation")
	public static double FUNGUS_DENSITY = 15.0;

	/** Energy in one unit of what grows on {@code t}: {@link #FUNGUS_DENSITY} on
	 *  a fungus bed, {@link #PLANT_DENSITY} on every sward. */
	public static double plantDensity(net.hedinger.prototype.engine.Tile t) {
		return t != null && t.getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_FUNGUS
				? FUNGUS_DENSITY : PLANT_DENSITY;
	}

	/**
	 * Grazes the tile underfoot: consumes up to {@code demand} vegetation from
	 * the living substrate and returns how much <b>vegetation</b> was actually
	 * eaten (0 on barren ground). This is the herbivore's link to the environment
	 * -- the base of the food chain.
	 *
	 * <p>The return value is grass, not energy: callers measure grazing pressure on
	 * the substrate with it. The conversion into food energy happens here, at
	 * {@link #PLANT_DENSITY} per unit, of which {@link #PLANT_ASSIMILATION}
	 * crosses the gut wall and the rest fertilises this very tile.
	 */
	protected double graze(double demand) {
		World w = getWorld();
		if (w == null || demand <= 0) {
			return 0;
		}
		// A sated body does not strip ground it cannot digest: the bite is
		// bounded by the gut room left (converted back to grass units, through
		// the share of a mouthful that will actually get there).
		// And it is bounded by the mouth's pace (swallowRate), the same for
		// every food.
		net.hedinger.prototype.engine.Tile tile = w.getTile(X, Y, Z);
		double density = plantDensity(tile);
		double room = gutRoom() / (density * PLANT_ASSIMILATION);
		double mouth = swallowRate() / (density * PLANT_ASSIMILATION);
		double eaten = tile.graze(w.getTick(), Math.min(demand, Math.min(room, mouth)));
		ingest(eaten * density, PLANT_ASSIMILATION);
		return eaten;
	}

	/** Lays pheromone at this creature's feet as a cloud (stigmergic marking):
	 *  reinforces a nearby cloud, or drops a fresh one. */
	protected void depositPheromone(double amount) {
		World w = getWorld();
		if (w != null) {
			Genome g = getGenome();
			if (g == null) {
				w.depositPheromone(X, Y, getLvl(), amount);
			} else {
				w.depositPheromone(X, Y, getLvl(), amount, g.clade.ordinal(), g.markers);
			}
		}
	}

	/** Pheromone that kin laid, sensed here: each cloud by how like this body
	 *  its depositor was -- 0 for another clade's or a scent no body laid, and
	 *  within the clade {@link Genome#markerSimilarity}. A body with no genome
	 *  has no kin and smells none. */
	protected double sensePheromoneKin() {
		World w = getWorld();
		Genome g = getGenome();
		if (w == null || g == null) {
			return 0;
		}
		int clade = g.clade.ordinal();
		return w.pheromoneAt(X, Y, getLvl(), c -> {
			double[] m = c.clade() == clade ? c.markers() : null;
			return m == null ? 0 : Genome.markerSimilarity(g.markers, m);
		});
	}

	/** Pheromone concentration sensed here (sum of nearby clouds). */
	protected double sensePheromone() {
		World w = getWorld();
		return w == null ? 0 : w.pheromoneAt(X, Y, getLvl());
	}

	/**
	 * Heading toward the strongest pheromone cloud within {@code radius}, for
	 * homing to a nest. Returns {@code NaN} when nothing is in range or this
	 * creature is already at the cloud's centre -- i.e. "you are at the nest".
	 */
	protected double nestDirection(int radius) {
		World w = getWorld();
		return w == null ? Double.NaN : w.pheromoneDirection(X, Y, getLvl(), radius);
	}

	/** This body's career (kills, ...): book-keeping the simulation never
	 *  reads, kept with the body and shown in the inspector. */
	protected final CreatureStats stats = new CreatureStats();

	public CreatureStats stats() {
		return stats;
	}

	/** Overridden by entities that can breed asexually: a fresh offspring, or null. */
	protected NPC spawnOffspring() {
		return null;
	}

	/** Overridden by entities that can breed sexually: a crossover child of this
	 * entity and a compatible partner, or null. */
	protected NPC spawnOffspring(NPC partner) {
		return null;
	}

	/** Writes the child's ancestry into the world's birth registry — AFTER the
	 *  spawn, because ids are assigned there. This is the only tick on which
	 *  "who came from whom" is knowable at all; see World.recordBirth. A spawn
	 *  that failed (id still -1) writes nothing: there is no child to remember. */
	private void noteBirth(NPC child, NPC a, NPC b) {
		noteBirth(child, a != null ? a.getID() : NO_ID, b != null ? b.getID() : NO_ID);
	}

	/** {@link #noteBirth(NPC, NPC, NPC)} by id: a womb's sire may be dead or gone
	 *  by the time its young are born, and is still their parent. Each parent
	 *  still in the world counts the child in its stats. */
	protected void noteBirth(NPC child, int a, int b) {
		if (child.getID() == NO_ID || child.getGenome() == null) {
			return;
		}
		if (getWorld().entityById(a) instanceof NPC pa) {
			pa.stats.recordChild();
		}
		if (b != a && getWorld().entityById(b) instanceof NPC pb) {
			pb.stats.recordChild();
		}
		getWorld().recordBirth(child.getID(), a, b, child.generation(), Species.of(child.getGenome()).key());
	}

	/** This body's lineage depth: 0 for a world-seeded creature, a child is one
	 *  past its parent. Overridden where breeding actually tracks it. */
	public int generation() {
		return 0;
	}

	/** Tick of {@code age} the current budding hold began, or -1 when idle. */
	private long breedHoldStart = -1;
	/** The last {@code age} at which budding was attempted, to detect breaks. */
	private long breedLastTry = -1;

	/**
	 * Buds an offspring: reproduction is a <b>held act</b> (VITALS.md §4) — the
	 * caller must keep asking, tick after tick, for {@link #BREED_HOLD_TICKS}
	 * before the child arrives; breaking off (fleeing, doing anything else)
	 * resets the hold, and the energy cost is paid on completion, not intent.
	 * Gated on genuine surplus: energy above the threshold AND both needs low
	 * AND health sound — a parched, starving or wounded body does not bud.
	 * Returns true only on the tick a child is actually born.
	 */
	protected boolean tryReproduce() {
		int litter = litterSize();
		if (!surplusForBreeding() || !canAffordLitter(litter)) {
			breedHoldStart = -1;
			return false;
		}
		if (breedHoldStart < 0 || age - breedLastTry > 1) {
			breedHoldStart = age; // a fresh commitment (or a broken one, restarted)
		}
		breedLastTry = age;
		if (age - breedHoldStart < BREED_HOLD_TICKS) {
			return false; // still committing
		}
		// The litter, one child at a time through the single child's own
		// transaction, so each is built and charged exactly as an only child
		// would be; canAffordLitter has already seen the whole bill.
		int born = 0;
		for (int i = 0; i < litter; i++) {
			NPC child = spawnOffspring();
			if (child == null) {
				break;
			}
			settleBirth(child, null);
			getWorld().spawnEntity(child);
			noteBirth(child, this, null);
			born++;
		}
		if (born == 0) {
			return false;
		}
		reproCooldown = reproCooldownTicks(); // one cooldown for the whole litter
		breedHoldStart = -1;
		return true;
	}

	/** How many young this body bears at once when it buds. One, unless a
	 *  genome says otherwise ({@code TestNPC} reads {@link Genome#litter}). */
	protected int litterSize() {
		return 1;
	}

	/** Whether this body holds what a litter of {@code n} costs right now --
	 *  every young's body and endowment, not just the first's. A body that
	 *  keeps no such books can always afford its one. */
	protected boolean canAffordLitter(int n) {
		return true;
	}

	/**
	 * The surplus gate every path to reproduction shares: metabolic, alive, off
	 * cooldown, both endowments banked, not parched, and health sound. Breeding
	 * is a surplus signal across the books, not an energy checkout (VITALS.md §6).
	 *
	 * <p>Two of these clauses are the endowments themselves, priced to the unit:
	 * the fat is half a child's body ({@link #fatToBreed}, and {@link
	 * #payBirthMass} takes exactly that off), and the glycogen is what the child
	 * is opened holding ({@link #birthPayment}). Neither can be relaxed without
	 * minting matter or energy at the birth.
	 *
	 * <p>A gut-fullness clause used to sit beside them -- {@code hunger <
	 * NEED_LOW} -- and it is gone. It endowed nothing: {@link #payBirth} is
	 * explicit that undigested food is not wealth a parent can hand over, so the
	 * gut never funded a child. What it was for is §6's welfare rule, that a
	 * starving body does not court, and it measured that by asking whether the
	 * gut was half full this tick.
	 *
	 * <p>That reading only holds for an animal that eats continuously. A grazer
	 * nibbles all day and parks its gut near half; a hunter gorges and then fasts
	 * while it drains, so the same number means "comfortable" for one and "nearly
	 * empty" for the other. Measured on the demo world: mean hunger 0.36 across
	 * the herd against 0.48-0.55 across the hunters, with the line at 0.5 -- 69%
	 * of hunters failed this clause against 36% of grazers, and dropping it alone
	 * moved the herd's breeding-ready share by a tenth of a point while more than
	 * doubling the hunters'. It was pricing the shape of an animal's meals, not
	 * its condition.
	 *
	 * <p>The welfare rule survives it, because {@link #starving} is "no fat and no
	 * glycogen past the exhaustion floor" and {@code fat >= fatToBreed()} already
	 * forbids that -- a body holding half a child in fat is by definition not
	 * catabolising itself. The stores are the same signal integrated over time
	 * instead of sampled this tick, and they were always the honest version of it.
	 */
	protected boolean surplusForBreeding() {
		return metabolic && !isDead() && reproCooldown == 0
				&& glycogen >= reproThreshold && fat >= fatToBreed()
				&& thirst < NEED_LOW && health >= 60;
	}

	/**
	 * Ticks between births, scaled with the body: half the childhood the
	 * offspring itself will spend growing, so big slow-growing bodies are also
	 * slow breeders and the whole life cycle stays in proportion — derived from
	 * the same two growth constants rather than a third magic number.
	 */
	protected int reproCooldownTicks() {
		double adult = adultSize > 0 ? adultSize : (size > 0 ? size : REF_SIZE);
		return Math.max(REPRO_COOLDOWN, growthTicks(adult) / 2);
	}

	/**
	 * Ready to take part in reproduction this tick: a genomed body passing the
	 * shared surplus gate. What budding and mating both require.
	 */
	protected boolean fertile() {
		return surplusForBreeding() && genome != null;
	}

	/**
	 * Whether this entity and a partner can produce sexual offspring right now:
	 * both fertile and close enough in colour. Compatibility is mutual -- each
	 * must find the other's colour within its own {@link Genome#mateReach},
	 * which its xenophobia sets -- so a pair only breeds when both would choose
	 * to.
	 */
	public boolean canMateWith(NPC other) {
		if (other == null || other == this || !fertile() || !other.fertile()) {
			return false;
		}
		if (!isOrganic() || !other.isOrganic()) {
			return false; // machinery does not breed, and nothing breeds with it
		}
		double d = genome.colourDistance(other.genome);
		return d <= genome.mateReach() && d <= other.genome.mateReach();
	}

	/**
	 * Sexual reproduction with a chosen, compatible partner: spawns a crossover
	 * child (each gene drawn from one parent, then mutated) and charges BOTH
	 * parents {@code reproCost} and a cooldown. Putting the partner on cooldown
	 * here means that when it is stepped later this same tick it will not breed
	 * again -- one child per pair per encounter, regardless of stepping order.
	 * Returns true if a child was produced.
	 */
	protected boolean reproduceWith(NPC partner) {
		if (!canMateWith(partner)) {
			return false;
		}
		NPC child = spawnOffspring(partner);
		if (child == null) {
			return false;
		}
		settleBirth(child, partner);
		reproCooldown = reproCooldownTicks();
		partner.reproCooldown = partner.reproCooldownTicks();
		getWorld().spawnEntity(child);
		noteBirth(child, this, partner);
		return true;
	}

	public boolean grab(Entity ent) {

		double distance = distance(ent);
		double minDist = ent.getSize() / 2 + getSize() / 2;

		if (distance > minDist) {
			return false;
		}

		if (ent.getSize() > getSize()) {
			return false;
		}
		if (ent.isFlying() && !isFlying()) {
			return false; // a grounded creature can't seize a flyer out of the air
		}
		if (ent.getCarriedLoad() > 0) {
			return false; // can't seize something already carrying others
		}
		D = Math.atan2(-Y + ent.getY(), -X + ent.getX());
		if (ent.attachToTarget(this)) {
			ent.setGrabbed(true);
			grabbing = ent;
			return true;
		}
		return false;
	}

	public boolean drop() {
		if (grabbing == null) {
			return false;
		}

		grabbing.setGrabbed(false);
		grabbing.detach();
		grabbing = null;

		return true;
	}

	/**
	 * Voluntarily latches onto a <i>larger</i> host in reach and rides it (the
	 * inverse of {@link #grab}: here this creature is the one that moves onto the
	 * other). Refuses a host that is not bigger, out of reach, or if already
	 * attached. The rider's position is then slaved to the host until it
	 * {@link #detach() lets go}.
	 */
	public boolean attachTo(Entity host) {
		if (host == null || getAttachTarget() != null) {
			return false;
		}
		if (attachCooldown > 0) {
			return false; // just bucked off -- can't grab back on yet
		}
		if (getCarriedLoad() > 0 || grabbing != null) {
			return false; // can't be carried while carrying (no carry-and-be-carried)
		}
		// Boarding reach, matching the margin every other close interaction gets
		// (biting, mating, grabbing all allow half a tile beyond touching). Attach
		// was the only one demanding dead-centre contact: two ordinary bodies had
		// to come within about a tenth of a tile, which the collision spring pushing
		// them apart made almost impossible to hit on purpose. A creature that WANTS
		// to climb aboard can now actually manage it.
		double dist = distance(host);
		double minDist = host.getSize() / 2 + getSize() / 2 + ATTACH_REACH;
		if (dist > minDist) {
			return false;
		}
		if (host.getSize() <= getSize()) {
			return false; // only ride something larger than yourself
		}
		return attachToTarget(host);
	}

	/**
	 * draws a text over Entity that will fade out for a given amount of frames
	 *
	 * @param msg
	 *            the message that will be drawn (less than
	 * @param fade
	 *            how long the message will take to fade out
	 */
	public void say(String msg, int fade) {
		if (msg == null) {
			return;
		}
		if (msg.trim().isEmpty()) {
			return;
		}
		if (fade < 0) {
			return;
		}

		message = msg.trim();
		mesage_fade_max = fade;
		message_fade = fade;
	}

	protected double distance() {
		return distance(tX, tY, tZ);
	}

	protected double distanceTarget(double tx, double ty, double tz) {
		return getWorld().distance(X, Y, Z, tx, ty, tz);
	}

	public void mark() {
		detected = 20;
	}

	@Override
	public void unmark() {
		if (detected > 0) {
			detected--;
		}
	}

	@Override
	public void select() {
		selected = true;
	}

	public final static int STATUS_SLEEP = 0;
	public final static int STATUS_IDLE = 1;
	public final static int STATUS_ALERT = 2;
	public final static int STATUS_THREAT = 3;

	public abstract String getNpcTypeName();

	@Override
	public final String getEntityTypeName() {
		return "NPC." + getNpcTypeName();
	}


	// ---- save and restore ---------------------------------------------------

	/**
	 * This body as a save carries it across a deploy: where it stands, how old
	 * and how grown it is, its stores and needs, and for a corpse what is left
	 * on it. Named values, so a field added or dropped between builds costs one
	 * default and not the save. What a mind is doing -- its registers, intents
	 * and targets -- is not here: a restored body wakes where it stood.
	 */
	public java.util.Map<String, Double> bodyState() {
		java.util.LinkedHashMap<String, Double> m = new java.util.LinkedHashMap<String, Double>();
		m.put("x", X);
		m.put("y", Y);
		m.put("z", Z);
		m.put("d", D);
		m.put("age", (double) age);
		m.put("health", (double) health);
		m.put("lifespan", (double) lifespan);
		m.put("deathspan", (double) deathspan);
		m.put("grown", grownSize);
		m.put("adult", adultSize);
		m.put("born", bornSize);
		m.put("lean", lean);
		m.put("glycogen", glycogen);
		m.put("fat", fat);
		m.put("hunger", hunger);
		m.put("thirst", thirst);
		m.put("cooldown", (double) reproCooldown);
		m.put("kills", (double) stats.kills());
		m.put("children", (double) stats.children());
		if (isDead()) {
			m.put("carcass", carcassMass);
			m.put("freshFull", freshFull);
			m.put("fresh", fresh);
			m.put("freshFat", freshFat);
			m.put("decayed", decayed);
			m.put("decayedFat", decayedFat);
			m.put("eaten", eaten);
			m.put("spoiled", spoiled);
			m.put("rot", rotPace);
		}
		return m;
	}

	/**
	 * Puts back what {@link #bodyState} saved, on a body built from the same
	 * genome and already spawned into its world. A key the save does not have
	 * keeps what the genome built. A corpse is killed first, so everything
	 * downstream of a death has run, and then given back the meat it had.
	 */
	public void restoreBody(java.util.Map<String, Double> m, String deathCause) {
		X = m.getOrDefault("x", X);
		Y = m.getOrDefault("y", Y);
		Z = m.getOrDefault("z", Z);
		D = m.getOrDefault("d", D);
		health = (int) Math.round(m.getOrDefault("health", (double) health));
		lifespan = (int) Math.round(m.getOrDefault("lifespan", (double) lifespan));
		adultSize = m.getOrDefault("adult", adultSize);
		grownSize = m.getOrDefault("grown", grownSize);
		bornSize = m.getOrDefault("born", bornSize);
		if (grownSize > 0) {
			size = (int) Math.round(grownSize);
		}
		lean = m.getOrDefault("lean", lean);
		glycogen = m.getOrDefault("glycogen", glycogen);
		fat = m.getOrDefault("fat", fat);
		hunger = m.getOrDefault("hunger", hunger);
		thirst = m.getOrDefault("thirst", thirst);
		reproCooldown = (int) Math.round(m.getOrDefault("cooldown", (double) reproCooldown));
		stats.restore((int) Math.round(m.getOrDefault("kills", (double) stats.kills())),
				(int) Math.round(m.getOrDefault("children", (double) stats.children())));
		double savedAge = m.getOrDefault("age", (double) age);
		if (savedAge < 0) {
			if (deathCause != null) {
				recordDeath(deathCause);
			}
			kill();
			carcassMass = m.getOrDefault("carcass", carcassMass);
			freshFull = m.getOrDefault("freshFull", freshFull);
			fresh = m.getOrDefault("fresh", fresh);
			freshFat = m.getOrDefault("freshFat", freshFat);
			decayed = m.getOrDefault("decayed", decayed);
			decayedFat = m.getOrDefault("decayedFat", decayedFat);
			eaten = m.getOrDefault("eaten", eaten);
			spoiled = m.getOrDefault("spoiled", spoiled);
			rotPace = m.getOrDefault("rot", rotPace);
			deathspan = (int) Math.round(m.getOrDefault("deathspan", (double) deathspan));
		}
		age = (int) Math.round(savedAge);
	}

	@Override
	protected void releaseReferences() {
		super.releaseReferences();
		grabbing = null; // a captive notices its carrier is gone and lets go itself
		targets.clear();
		focusTargets.clear();
	}
}
