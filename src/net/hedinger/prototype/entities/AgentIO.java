package net.hedinger.prototype.entities;

/**
 * The fixed contract between a creature's <b>body</b> and its <b>mind</b>: a
 * normalized sensor vector the body fills from the world, and an actuator vector
 * the body reads back as intent. A {@link Mind} only ever sees these two arrays
 * -- it never touches the world -- so any decision method (an LGP {@link Brain},
 * a neural net, a hand-written controller) is interchangeable behind it, and any
 * entity type can drive the same minds by filling and applying these slots.
 *
 * <p>Sensors are egocentric and bounded so a policy can be reused across bodies:
 * bearings are relative to the creature's heading, magnitudes are squashed into
 * roughly [-1, 1]. Actuators are intent, not commands -- the engine still has
 * final say over whether a move is legal.
 */
public final class AgentIO {

	// ---- sensors (world -> mind) ------------------------------------------
	/** Constant 1.0, so a policy can synthesize thresholds/biases. */
	public static final int S_BIAS = 0;
	/** Own hunger/reserve as a fraction of this body's OWN capacity, ~0..1: 1.0
	 * means full glycogen, near 0 means starving. Scaled to the creature's own
	 * (size-dependent) capacity, not an absolute constant, so the same policy
	 * reads "how full am I" the same way in a small body or a large one — which is
	 * what lets appetite-driven behaviour (hunt when hungry, rest when full)
	 * evolve. 0 when the body keeps no glycogen store. */
	public static final int S_GLYCOGEN = 1;
	/** Vegetation on the tile underfoot, 0..1. */
	public static final int S_FOOD = 2;
	/** Pheromone underfoot, squashed 0..1. */
	public static final int S_PHERO = 3;
	/** Proximity of the nearest perceived neighbour: 1/(1+dist), 0 if none. */
	public static final int S_NEAR_PROX = 4;
	/** Relative bearing to that neighbour in the heading frame, -1..1 (of PI). */
	public static final int S_NEAR_BEARING = 5;
	/** Marker similarity to that neighbour, 0..1 (kin vs stranger). */
	public static final int S_NEAR_SIM = 6;
	/** Size advantage over that neighbour, tanh(mine/theirs - 1), -1..1. */
	public static final int S_NEAR_SIZEADV = 7;
	/** A slow oscillator (from tick + id), for RNG-free rhythm/exploration. */
	public static final int S_CLOCK = 8;
	/** 1 if the tile straight ahead (in the heading) is impassable, else 0 -- so a
	 * mind can perceive walls/edges and evolve to steer around them. */
	public static final int S_BLOCKED = 9;
	/** Proximity of the nearest perceived inanimate {@link Item}: 1/(1+dist), 0 if
	 * none -- a dedicated object sense, separate from the living-neighbour channel. */
	public static final int S_ITEM_PROX = 10;
	/** Relative bearing to that item in the heading frame, -1..1 (of PI). */
	public static final int S_ITEM_BEARING = 11;
	/** What kind of item it is: +1 food (eat), -1 hazard (avoid), 0 crate/none. */
	public static final int S_ITEM_KIND = 12;
	/** Proximity of the nearest <i>smaller</i> creature (potential prey) within
	 * sight, 1/(1+dist), 0 if none. A dedicated hunt channel, at full sight range
	 * rather than the short facing-gated {@link #S_NEAR_PROX} set, so a hunter can
	 * lock a target from far enough off to run it down. */
	public static final int S_PREY_PROX = 13;
	/** Relative bearing to that smaller creature in the heading frame, -1..1. */
	public static final int S_PREY_BEARING = 14;
	/** Proximity of the nearest <i>larger</i> creature (potential threat) within
	 * sight, 1/(1+dist), 0 if none. A dedicated flee channel, full sight range. */
	public static final int S_THREAT_PROX = 15;
	/** Relative bearing to that larger creature in the heading frame, -1..1. */
	public static final int S_THREAT_BEARING = 16;
	/** Bearing toward the similarity-weighted centre of nearby kin, -1..1 (of PI);
	 * 0 when no kin are in sight. Lets herding/flocking/packing emerge from a single
	 * "which way are my kind" gradient rather than one nearest neighbour. */
	public static final int S_KIN_BEARING = 17;
	/** Own health, 0..1 (1 = unhurt). Lets a wounded creature behave differently. */
	public static final int S_HEALTH = 18;
	/** Carry state: +1 held as a captive, -1 riding a host voluntarily, 0 free --
	 * so struggle/hold-on timing can be conditioned on being carried. */
	public static final int S_CARRIED = 19;
	/** 1 if the tile 45 deg to the LEFT of the heading is impassable, else 0 -- a
	 * whisker, so a mind can tell which way around an obstacle is clear. */
	public static final int S_WHISKER_L = 20;
	/** 1 if the tile 45 deg to the RIGHT of the heading is impassable, else 0. */
	public static final int S_WHISKER_R = 21;
	/** 1 if the tile straight ahead is a drowning/falling hazard (water or an open
	 * hole) for a non-flyer, else 0 -- the sensed half of the body's "don't walk
	 * into water/off a ledge unless you mean it" reflex. */
	public static final int S_HAZARD_AHEAD = 22;
	/** Proximity of the best forageable tile in sight, 1/(1+dist), 0 if none is
	 * worth going to. Unlike {@link #S_FOOD}, which only answers "am I standing on
	 * grass", this is a <b>place</b>: the body scans the ground it can see and
	 * scores each patch by density against distance, so a rich patch far off loses
	 * to a decent one underfoot. That makes it a gradient a policy can climb rather
	 * than a wall it walks into. */
	public static final int S_FORAGE_PROX = 23;
	/** Relative bearing to that patch in the heading frame, -1..1 (of PI). */
	public static final int S_FORAGE_BEARING = 24;
	/** Proximity of the similarity-weighted centre of nearby kin, 1/(1+dist), 0 when
	 * none are in sight — the magnitude {@link #S_KIN_BEARING} was missing, so a
	 * policy can tell "my kind are far off that way" from "I am in the middle of
	 * them". */
	public static final int S_KIN_PROX = 25;
	/** Proximity of the remembered waypoint, 1/(1+d), where d is the way back
	 * along the body's own trail, on any level; 0 when none is marked. */
	public static final int S_WAYPOINT_PROX = 26;
	/** Relative bearing to the next tile back along the trail to the waypoint,
	 * -1..1 (of PI). */
	public static final int S_WAYPOINT_BEARING = 27;
	/**
	 * How the standing {@link #A_SEEK} intent is going — the only channel that tells
	 * a mind whether what it wanted actually happened. Without it a brain can infer
	 * success only from its glycogen drifting upward, several thought-cycles late.
	 *
	 * <p>Four values, and deliberately not true/false: an intent here is a latched
	 * <i>level</i>, not a call that returns, so there is no moment at which one
	 * "finishes unsuccessfully". Every failure is already {@link #INTENT_INVALID}
	 * (the guards no longer hold — nothing to seek, or the quarry died) or
	 * {@link #INTENT_PENDING} (still closing). A distinct "false" would need the
	 * body to decide when to give up, and how long to persist is far better left to
	 * selection: a mind has {@link #S_CLOCK} and registers enough to evolve its own
	 * patience.
	 *
	 * <p>{@link #INTENT_DONE} is a per-tick pulse rather than a completion flag —
	 * grazing succeeds on every tick spent standing on grass, and a bite lands on
	 * every tick in reach. "The kill finished" is a different claim from "the bite
	 * landed", and only the latter is unambiguous to report.
	 */
	public static final int S_INTENT = 28;
	/** Proximity of the nearest interactable fixture (a switch's pedestal),
	 * 1/(1+dist), 0 if none is in sight range. Fixtures are furniture, not
	 * fauna -- they never enter the perceived-creature channels -- so this is
	 * their one window into a mind: paired with {@link #SEEK_FIXTURE} and
	 * {@link #A_INTERACT}, "walk to the button and press it" becomes an
	 * expressible, evolvable intent rather than a lucky stumble. */
	public static final int S_FIXTURE_PROX = 29;
	/** Relative bearing to that fixture in the heading frame, -1..1 (of PI). */
	public static final int S_FIXTURE_BEARING = 30;
	/** How dry this body is, 0 (slaked) .. 1 (parched) — the thirst need
	 * (VITALS.md). Paired with the water channel below, "when dry, go to
	 * water" becomes a two-instruction reflex a mind can evolve. */
	public static final int S_THIRST = 31;
	/** Proximity of the nearest drinkable shore (water or shallows tile),
	 * 1/(1+dist), 0 if none in scan range. Terrain, not an entity: the body
	 * reads the tile map, the mind reads this. */
	public static final int S_WATER_PROX = 32;
	/** Relative bearing to that shore in the heading frame, -1..1 (of PI). */
	public static final int S_WATER_BEARING = 33;
	/** How empty this body is, 0 (sated) .. 1 (starving) — the hunger need
	 * (VITALS.md), sibling of {@link #S_THIRST} and distinct from
	 * {@link #S_GLYCOGEN}: hunger is the need for food, energy is what the body
	 * can currently DO. Appended last so evolved programs indexed against the
	 * old vector keep their meaning. */
	public static final int S_HUNGER = 34;
	/**
	 * Proximity of the loudest thing recently <b>heard</b>, 1/(1+dist), 0 when the
	 * world has been quiet. Hearing is the one distance sense that is neither
	 * facing-gated nor stopped by terrain: a scream from behind a wall arrives
	 * exactly as a scream from open ground does, which is the whole reason it is
	 * worth having alongside sight.
	 *
	 * <p>It reports an <i>event</i> rather than a thing. Sight and smell answer
	 * "what is there"; this answers "what just happened", and only for a short
	 * while afterwards. Nothing keeps making the
	 * noise, so a mind that wants to act on it has to act promptly.
	 */
	public static final int S_SOUND_PROX = 35;
	/**
	 * Pheromone underfoot that kin laid, squashed 0..1 like {@link #S_PHERO}:
	 * each cloud counts by how like this body its depositor was -- nothing for
	 * another clade's scent, and within the clade by marker similarity, 1 for an
	 * identical lineage. {@link #S_PHERO} reads every scent alike; this one asks
	 * whose it is, so a mind chooses which question by which slot it senses.
	 *
	 * <p>Takes over the retired sound-bearing slot (direction was retired from
	 * the mind, see {@link #RETIRED_SENSORS}), exactly as {@link #A_TILE} took
	 * over the retired sprint slot: no other sensor's index moves. One live mind
	 * of 1,873 read the old slot.
	 */
	public static final int S_PHERO_KIN = 36;
	/**
	 * Whether the nearest perceived neighbour is of this creature's own
	 * <b>clade</b>: 1 same, -1 different, 0 when nothing is perceived.
	 *
	 * <p>A separate axis from {@link #S_NEAR_SIM}, and deliberately so. Similarity
	 * is continuous and answers "how closely related, within my kind" — the
	 * species question. This is categorical and answers "is that thing my kind at
	 * all". A grazer and a hunter can sit close in marker space; they are still not
	 * the same sort of animal, and without this channel a mind has no way to tell.
	 *
	 * <p>Clade is visible in the world — each one wears its own body plan — so this
	 * is a thing a creature could genuinely see, not a fact smuggled in from the
	 * simulation.
	 */
	public static final int S_NEAR_CLADE = 37;
	/**
	 * The heard sound's direction as body-frame coordinates: the forward
	 * component of the unit vector toward it (+1 dead ahead, -1 behind), with
	 * {@link #S_SOUND_SIDE} carrying the sideways half. The same fact as
	 * the old sound bearing in Cartesian form, and that redundancy is the
	 * point: a linear program cannot unwrap an angle, but "turn toward the
	 * scream" is a single multiply from the side channel to the old turn act —
	 * the cheapest homing reflex evolution could possibly find.
	 */
	public static final int S_SOUND_FWD = 38;
	/** The sideways component of the unit vector toward the heard sound:
	 *  positive off the body's right hand (the same sense as a positive
	 *  old turn act), negative off its left, 0 dead ahead or behind. */
	public static final int S_SOUND_SIDE = 39;
	/** WHAT was heard, as a signed hint (the {@link #S_ITEM_KIND} convention):
	 *  {@code +1} a kill — a carcass now exists where the scream was, a dinner
	 *  bell — and {@code -1} a bite the quarry survived — violence in
	 *  progress, a warning. Presence rides in {@link #S_SOUND_PROX}, so 0 is
	 *  unambiguously "nothing typed". Which sign a lineage walks toward is
	 *  for selection to settle. */
	public static final int S_SOUND_KIND = 40;
	/** The weight riding on this body, as a share of its own size: 0 when
	 *  nothing is on it, the rider's size over this body's for one, more for
	 *  more, clamped at 1. Voluntary riders only -- a parasite drinking, a
	 *  hitchhiker taking a lift -- and never a captive this body is holding.
	 *  The one channel that tells a host something is on it, so a mind can
	 *  buck ({@link #A_STRUGGLE}) when it is ridden instead of never, or always. */
	public static final int S_RIDDEN = 41;
	/** WHOSE voice the heard sound was, by clade: {@code +1} my own kind,
	 *  {@code -1} another, 0 when nothing is ringing or no body made it. The
	 *  categorical half of a voice, read exactly as {@link #S_NEAR_CLADE}
	 *  reads a body in sight: a scream is the quarry's, so this is how a grazer
	 *  tells one of its own going down from a hunter's quarry of another kind. */
	public static final int S_SOUND_CLADE = 42;
	/** How close the heard voice's markers are to this body's own, 1
	 *  identical .. 0 as far apart as markers go — the species axis within a
	 *  clade, read as {@link #S_NEAR_SIM} reads it by sight. 0 when nothing is
	 *  ringing or no body made the sound. Raw, not gated on clade: a voice of
	 *  another kind wearing near markers reads high here and -1 on
	 *  {@link #S_SOUND_CLADE}, and telling the two apart is the mind's job. */
	public static final int S_SOUND_KIN = 43;
	/** WHICH call was heard, when the sound was one: the call type over
	 *  {@link #CALL_TYPES}, so the four calls read 0.25, 0.5, 0.75 and 1. 0 for
	 *  a sound that was not a call — a scream says what it is on
	 *  {@link #S_SOUND_KIND} instead — and when nothing is ringing. */
	public static final int S_SOUND_CALL = 44;
	/** Whether the tile underfoot has the property the mind names on
	 *  {@link #A_TILE}: 1 if it does, 0 if not. The same question the forage
	 *  channel answers about the ground in sight, asked about the ground
	 *  underfoot -- so "am I in cover", "am I in the mud" and "is there food
	 *  here worth eating" are each one write and one read. Every clade's
	 *  sense, though only a grazer's forage channel reads {@link #A_TILE}. */
	public static final int S_ON_TILE = 45;
	/** The nearest LARGER body -- above the line where a neighbour stops being
	 *  food -- and which way it lies. What {@link #S_THREAT_PROX} used to mean:
	 *  the threat channel now reports what would BITE this body, for every
	 *  clade alike, and "bigger" is its own fact. A grazer's old flee heuristic
	 *  ("a bigger thing may be a hunter") and the hitch-hiker's lift are read
	 *  from here, so a mind can still act on size; whether size means danger is
	 *  the mind's to decide. */
	public static final int S_BIGGER_PROX = 46;
	public static final int S_BIGGER_BEARING = 47;
	/**
	 * The climate underfoot, three channels read off the world's fields
	 * ({@link net.hedinger.prototype.engine.Climate}): what the body can feel
	 * where it stands, before any of it costs or feeds anything. ROADMAP 2b
	 * puts sensing before pressure -- a pressure a creature cannot perceive
	 * only kills it at random -- so these land first, and alone.
	 *
	 * <p>{@code S_LIGHT}: light on the tile, 0 dark to 1 full sun.
	 */
	public static final int S_LIGHT = 48;
	/** Humidity on the tile, 0 bone dry to 1 the air over water. */
	public static final int S_HUMID = 49;
	/**
	 * Warmth on the tile as comfort: the tile's temperature against the
	 * lineage's own band ({@link Genome#thermalOptimum},
	 * {@link Genome#thermalBreadth}), -1..1. 0 is the air the body is built
	 * for, -1 the cold edge of its band and everything colder, +1 the hot edge
	 * and everything hotter. Relative rather than in degrees because a mind
	 * has no use for degrees; it has use for "too cold for me here". It first
	 * read the tile against the ground's own temperature over ten degrees,
	 * which is exactly what a genome that drew no band still reads.
	 */
	public static final int S_WARMTH = 50;
	/** How much warmer or cooler than the tile underfoot a tile has to be to
	 *  count as warm or cool ground: a degree, the field's own grain. */
	@net.hedinger.prototype.engine.Unit("degrees C")
	public static final double TILE_DEGREE = 1.0;
	/**
	 * How the last spray went ({@link #A_DEPOSIT}), on the same four values as
	 * {@link #S_INTENT}: {@link #INTENT_DONE} a puff was laid last tick,
	 * {@link #INTENT_PENDING} one was asked for while the last is still within
	 * its period, {@link #INTENT_INVALID} one was asked for and the body could
	 * not (collapsed), {@link #INTENT_IDLE} none was asked for. A spray is a
	 * puff every couple of seconds, not a stream, so a mind holding the
	 * actuator high reads one DONE and then PENDING until the next puff.
	 */
	public static final int S_DEPOSIT = 51;
	/**
	 * The womb: -1 while it is empty and unfertilised, and from fertilisation
	 * how full it is of what its young need, 0..1. A birth empties it back to
	 * -1. Read only; no seed reads it, so what a lineage does with it is
	 * selection's to find -- eat harder while carrying, say, or court only
	 * when it is empty.
	 */
	public static final int S_WOMB = 52;
	public static final int NUM_SENSORS = 53;
	public static final String[] SENSOR_NAMES = {
			"bias", "glycogen", "food", "phero", "near_prox", "near_bearing",
			"near_sim", "near_sizeadv", "clock", "blocked",
			"item_prox", "item_bearing", "item_kind",
			"prey_prox", "prey_bearing", "threat_prox", "threat_bearing", "kin_bearing",
			"health", "carried", "whisker_l", "whisker_r", "hazard_ahead",
			"forage_prox", "forage_bearing", "kin_prox", "waypoint_prox", "waypoint_bearing",
			"intent", "fixture_prox", "fixture_bearing",
			"thirst", "water_prox", "water_bearing", "hunger",
			"sound_prox", "phero_kin", "near_clade", "sound_fwd", "sound_side",
			"sound_kind", "ridden", "sound_clade", "sound_kin", "sound_call", "on_tile",
			"bigger_prox", "bigger_bearing", "light", "humid", "warmth", "deposit", "womb" };

	/**
	 * Sensor slots retired from the mind: every one reads 0 to a mind, whatever
	 * the world holds. They are all direction relative to the heading -- a
	 * bearing to a target, the sound's forward and side components, and what
	 * lies straight ahead or 45 degrees off it -- and since turn was
	 * not read, no mind can steer by a direction. Steering is the body's: a
	 * mind names a kind of thing with {@link #A_SEEK} and the body goes there.
	 * A mind thinks in places and distances (the {@code _prox} channels), not
	 * in headings.
	 *
	 * <p>Measured before retiring them, over 1,873 live minds: no mind used a
	 * bearing as a direction. Varied from -1 to 1 in 40 random situations,
	 * {@code prey_bearing} (read by 18 minds) changed no act, and
	 * {@code near_bearing} (16) changed behaviour in one, a grazer whose seed
	 * threat check had mutated onto it.
	 *
	 * <p>The body still computes every one of them for itself -- the seek steers
	 * by the target's bearing -- and the slots stay, so no other sensor's index
	 * moves and a saved genome keeps the meaning of every other operand.
	 */
	public static final int[] RETIRED_SENSORS = { S_NEAR_BEARING, S_BLOCKED, S_ITEM_BEARING,
			S_PREY_BEARING, S_THREAT_BEARING, S_KIN_BEARING, S_WHISKER_L, S_WHISKER_R,
			S_HAZARD_AHEAD, S_FORAGE_BEARING, S_WAYPOINT_BEARING, S_FIXTURE_BEARING,
			S_WATER_BEARING, S_SOUND_FWD, S_SOUND_SIDE, S_BIGGER_BEARING };

	/** Whether sensor slot {@code i} is retired from the mind ({@link #RETIRED_SENSORS}). */
	public static boolean isRetiredSensor(int i) {
		for (int r : RETIRED_SENSORS) {
			if (r == i) {
				return true;
			}
		}
		return false;
	}

	/** Blanks the retired slots of a sensor vector, in place: what a mind is
	 *  shown of what its body sensed. */
	public static void blankRetired(double[] s) {
		for (int r : RETIRED_SENSORS) {
			if (r < s.length) {
				s[r] = 0;
			}
		}
	}

	// ---- actuators (mind -> body) -----------------------------------------
	// Every act is idempotent: writing the same value again has the effect of
	// writing it once. A mind writes most acts on every pass of its loop, so an
	// act whose effect grew with each write would reward a repeated line, not
	// what the line says. A repeated write holds the act's state (a call to
	// rest during a rest is ignored); an act that fires does so at the body's
	// own period, however often it is written. See CLAUDE.md, "Minds: acts are
	// idempotent".
	/**
	 * Rest and sleep: stand still for a time, or end it. One slot, three
	 * meanings by the value v a write leaves (v past 1 counts as 1):
	 * <ul>
	 * <li><b>Below 0, abort:</b> a rest or a sleep that is running ends now.</li>
	 * <li><b>0 to 0.5, rest</b> for v / 0.5 of {@code TestNPC.REST_MAX} (half a
	 * day): nothing walks the body -- the throttle, every seek (water and
	 * flight included), the search walk and the walk to a mate all stand down
	 * -- and what it does in place (eat, drink at water, a bite in reach, a
	 * mating exchange with a partner beside it, deposit, call) goes on.</li>
	 * <li><b>Past 0.5, sleep</b> for (v - 0.5) / 0.5 of the same half day: the
	 * mind still senses and thinks, but the body does nothing at all, not even
	 * drink; only this slot is read, so the mind can end its sleep. It burns
	 * half its waking rate and mends three times as fast ({@code
	 * NPC.SLEEP_METABOLISM}, {@code NPC.SLEEP_MEND}), and any damage wakes it
	 * at once.</li>
	 * </ul>
	 * Each write is a call: the body takes the value and clears the slot. A
	 * call to rest or to sleep while either runs is ignored -- the running one
	 * is under way and keeps its end -- and an abort with nothing running does
	 * nothing, so a repeated write changes nothing.
	 *
	 * <p>Takes over the retired turn slot. Steering had been the body's for a
	 * while -- the body steers to a target it can see, along its search walk and
	 * to a mate -- and of 1,970 live minds 6 still wrote turn, one of them above
	 * 0.5. No other actuator's index moves.
	 */
	public static final int A_REST = 0;
	/** Walk, with no goal named: above 0.02 the body walks on along its
	 *  heading. Its size is not read -- speed is the body's own:
	 *  {@code Genome.pace} to walk or search, flat out only to flee a threat or
	 *  chase living quarry in sight. It was the throttle, a fraction of top
	 *  speed, until a pace a program wrote proved to break the way programs do. */
	public static final int A_THROTTLE = 1;
	/** Graze the tile underfoot when > 0.5. */
	public static final int A_EAT = 2;
	/** Lay a puff of pheromone when > 0.5: at most one per
	 *  {@code TestNPC.SPRAY_PERIOD}, reported on {@link #S_DEPOSIT}. */
	public static final int A_DEPOSIT = 3;
	/** Attack the nearest neighbour when > 0.5. */
	public static final int A_ATTACK = 4;
	/** Mate with the nearest compatible neighbour when > 0.5. */
	public static final int A_MATE = 5;
	/** Grab the nearest <i>smaller</i> neighbour in reach and carry it while
	 *  &gt; 0.5 (a predatory seize); dropping below releases it. */
	public static final int A_GRAB = 6;
	/** Latch onto the nearest <i>larger</i> neighbour in reach and ride it while
	 *  &gt; 0.5 (a voluntary hitch-hike); dropping below lets go. */
	public static final int A_ATTACH = 7;
	/** Resist an attachment, 0..1 -- role-dependent, since a creature can't carry
	 *  and be carried at once. While grabbed, a captive <b>struggles</b>: it makes
	 *  itself costlier to haul and tires itself. While carrying riders, the same
	 *  signal <b>bucks</b>: it spends energy trying to throw them off (a bigger
	 *  parasite comes loose sooner than a small one that clings tighter). */
	public static final int A_STRUGGLE = 8;
	/**
	 * Retired, and inert: the sprint gear is gone. Movement is now charged as
	 * {@code mass * v^2}, so a creature simply asks for the speed it wants through
	 * {@link #A_THROTTLE} and pays for that choice continuously — a separate
	 * "burst" gear with its own surcharge no longer means anything.
	 *
	 * <p>The slot is kept rather than removed on purpose. Brain instructions store
	 * raw actuator indices, so deleting this one would renumber
	 * {@link #A_VERTICAL} and silently change the meaning of every genome already
	 * saved to a file. A mind may still write here; nothing reads it.
	 */
	public static final int A_SPRINT = 9;
	/**
	 * <b>What kind of ground to look for.</b> Names a <i>property</i> a tile may
	 * have, and the forage/tile channel then reports the nearest tile that has it —
	 * so {@code A_SEEK = ±0.1} stops meaning "grass" and means "the ground I asked
	 * for". Sign is not read here; {@code A_SEEK}'s sign still decides approach or
	 * avoidance.
	 *
	 * <p>Properties, not tile types, on purpose. Types are the wrong axis: there are
	 * a great many, their indices are not aligned to the constant pool, and every
	 * new one would need a band of its own. Every tile already answers this handful
	 * of orthogonal questions, they fit the pool exactly, and new terrain inherits
	 * them for free — when temperature arrives it slots in as another property
	 * rather than a special case.
	 *
	 * <p>Which property is worth wanting is deliberately NOT decided here. A mind
	 * names one and discovers for itself whether it pays; hiding in cover, avoiding
	 * ground that bogs you down and heading for open water are all the same
	 * instruction with a different constant.
	 *
	 * <p>{@code 0}=food (the default, so a mind that never writes this forages),
	 * {@code 0.1}=food, {@code 0.25}=blocks sight, {@code 0.5}=slow going,
	 * {@code 1}=water, {@code 2}=solid, {@code 4}=hazardous underfoot.
	 *
	 * <p>The negative half of the pool names the CLIMATE of the ground, read off
	 * the fields rather than the tile's type: {@code -0.1}=shade (light at or
	 * under half of full sun: a thicket, a cave mouth, the dark), {@code -0.25}=damp
	 * (humidity of half or more: a pond's margin, a cave), {@code -0.5}=warm and
	 * {@code -1}=cool (a degree or more warmer or cooler than the tile underfoot,
	 * so seeking either climbs the temperature field toward the body's band).
	 */
	public static final int A_TILE = A_SPRINT; // the retired sprint slot, put back to work
	/**
	 * Retired, and inert: there is no vertical intent to express. A ramp is floor
	 * that spans two levels, so a body changes level by walking across one — the
	 * ground decides, not the mind, and a creature needs no more sense of height
	 * than it needs to know which tile it is standing on. A hole is the other case,
	 * and it is gravity rather than a route: stand over one and you fall.
	 *
	 * <p>Kept rather than removed for the same reason as {@link #A_SPRINT}: brain
	 * instructions store raw actuator indices, so deleting a slot silently rewrites
	 * every genome already saved to a file. A mind may still write here; nothing
	 * reads it.
	 */
	public static final int A_VERTICAL = 10;
	/**
	 * <b>What kind of quarry.</b> A hunter's standing preference, read the way
	 * {@link #A_TILE} is read for ground: the mind names a KIND and the body finds
	 * the best instance of it. Naming an individual is not on offer -- no sensor
	 * carries a handle and no register could hold one -- so this is what "choosing
	 * prey" can mean for a mind built like this one.
	 *
	 * <p>Takes over the retired vertical slot, exactly as {@link #A_TILE} took over
	 * {@link #A_SPRINT}. Every genome already saved keeps its bytes; what changes
	 * is that a write here, which used to fall on the floor, now says something.
	 * Dormant variation in the standing population becomes live variation, which
	 * for an evolving world is the point rather than the risk.
	 *
	 * <p>{@code 0}=nearest (the default, so a silent mind hunts exactly as the
	 * world did before this existed), {@code 0.1}=nearest, {@code 0.25}=the
	 * biggest meal, {@code 0.5}=the weakest -- whatever is closest to dying --
	 * and {@code 1} or above=the easiest, best meal per bite. How hard SIZE is
	 * weighed inside the last two is not this actuator's to say: that is
	 * {@code Genome.greed}, because how much a big animal is worth is a fact
	 * about a lineage and its world rather than a decision made afresh each tick.
	 *
	 * @see #preyWanted(double)
	 */
	public static final int A_PREY = A_VERTICAL; // the retired vertical slot, put back to work
	/**
	 * <b>Intent steering.</b> Names a <i>kind of thing to head for</i> instead of a
	 * turn rate: while this is set and that thing is in sight, the body steers
	 * toward it. The sign flips it — a negative
	 * value steers directly away, so fleeing and chasing cost the same one
	 * instruction. Throttle is still the mind's to choose, and walls are still the
	 * mind's to get around: the body supplies a direction, not a route.
	 *
	 * <p>The magnitude selects the target, on bands centred on the constant pool so
	 * a single {@code SET}+{@code WRITE} can name any of them:
	 * {@code 0}=none, {@code ±0.1}=forage patch, {@code ±0.25}=kin,
	 * {@code ±0.5}=prey, {@code ±1}=threat, {@code ±2}=item, {@code ±4}=waypoint.
	 * Naming something the body cannot currently find puts it into a deterministic
	 * search rather than leaving it planted — wanting what you cannot see is a
	 * reason to go looking.
	 *
	 * <p><b>An intent carries through to the act.</b> Where the goal has one
	 * unambiguous thing to do on arrival, the body does it: seeking a forage patch
	 * grazes, seeking prey bites whatever comes into reach, seeking an item takes
	 * it. So "forage" is one instruction rather than a steering loop plus an eat
	 * gate, which is what makes an intent worth its slot under one instruction per
	 * tick. Goals with no unambiguous terminal act — kin, threat — stay
	 * pure steering; the waypoint's act is to stop there, and <b>avoidance never acts</b>: running from something is not
	 * a reason to bite it.
	 *
	 * <p><b>Speed is not the intent's business.</b> An intent says where to go and
	 * what to do there; how hard to push stays with the mind through
	 * {@link #A_THROTTLE}. That is deliberate — movement costs the square of speed,
	 * so the throttle is precisely where a lineage spends or saves its living, and
	 * it is worth leaving for selection to price rather than deciding on its behalf.
	 *
	 * @see #seekTarget(double)
	 */
	public static final int A_SEEK = 11;
	/** <b>Remember here.</b> Above 0.5, latches the body's current position as its
	 *  one waypoint; below -0.5, forgets it. A mark while a waypoint is held is
	 *  refused (status -1): the place stays until the mind clears it, so a held
	 *  write does not drag the waypoint along behind the body. From the mark on
	 *  the body keeps its trail, the way it walked with the loops cut out, and a
	 *  waypoint seek walks it back, across levels by the ramps it came by, and
	 *  stops on arrival (status 1). Past {@code TestNPC.TRAIL_MAX} tiles of trail
	 *  the waypoint is forgotten. Paired with {@code A_SEEK = ±4} and the
	 *  waypoint sensors, this is the whole of spatial memory: a creature can mark a
	 *  good patch, wander off, and come back to it. The coordinate lives in the
	 *  body — a mind that had to hold one in its registers could not do arithmetic
	 *  on it anyway, since the instruction set has no divide and no atan2. */
	public static final int A_MARK = 12;
	/** Above 0.5, the body deliberately operates whatever interactable fixture
	 *  it is at -- today that means pressing an intent-driven switch (a
	 *  button, as opposed to a weight-driven pressure plate). Standing on a
	 *  button does nothing by itself: interaction is a choice, which is the
	 *  entire point. */
	public static final int A_INTERACT = 13;
	/**
	 * <b>Make a sound.</b> A call in the body's own voice — its clade and its
	 * markers, the signature every sound a body makes carries — of the type the
	 * magnitude names, on the pool-midpoint bands {@link #callType} decodes:
	 * {@code 0.25}, {@code 0.5}, {@code 1} and {@code 2} (or above) are calls 1 to
	 * 4, and anything under the first band is silence. The sign is not read.
	 *
	 * <p>What a call MEANS is not decided here: the types are four distinct
	 * signals and nothing more, and whether one comes to mean "here is food",
	 * "I am here" or "run" is for the lineages that make and hear them to
	 * settle. A call is as loud as its body: it carries {@code
	 * TestNPC.CALL_REACH} tiles per unit of lean mass. It is priced, because it
	 * is also heard by whatever would like to eat the caller: it costs a share
	 * of glycogen, a held actuator calls once per period rather than every
	 * tick, and a collapsed body cannot call.
	 */
	public static final int A_CALL = 14;
	/**
	 * Retired: not read. It set how loud a call was, from a whisper to twice a
	 * scream's reach, at a price rising with its square; a mind that never
	 * wrote it whispered at three tiles. A call now carries in proportion to its
	 * body at one price. The slot stays so no other act's index moves, and is
	 * free for a later act.
	 */
	public static final int A_LOUDNESS = 15;
	public static final int NUM_ACT = 16;

	/** Act slots the body no longer reads: {@link #A_LOUDNESS}. Sprint, vertical
	 *  and turn were retired in their time, and are back at work as {@link
	 *  #A_TILE}, {@link #A_PREY} and {@link #A_REST}. A WRITE to a retired act
	 *  does nothing. */
	public static final int[] RETIRED_ACTS = { A_LOUDNESS };

	/** Whether act slot {@code i} is retired ({@link #RETIRED_ACTS}). */
	public static boolean isRetiredAct(int i) {
		for (int r : RETIRED_ACTS) {
			if (r == i) {
				return true;
			}
		}
		return false;
	}
	public static final String[] ACT_NAMES = {
			"rest", "throttle", "eat", "deposit", "attack", "mate", "grab", "attach", "struggle",
			"tile", "prey", "seek", "mark", "interact", "call", "loudness" };

	/** How many distinct calls a body can make ({@link #A_CALL}). */
	public static final int CALL_TYPES = 4;

	/** Decodes {@link #A_CALL} into a call type, 1..{@link #CALL_TYPES}, or 0 for
	 *  silence — on the geometric-midpoint bands {@link #seekTarget} uses, so
	 *  each pool constant a mind can emit names one call squarely. 0.1 is
	 *  silent, like 0: the quietest constant in the pool does not make a sound,
	 *  so a mind has to mean it. */
	public static int callType(double v) {
		double m = Math.abs(v);
		if (m < 0.175) {
			return 0;
		}
		if (m < 0.375) {
			return 1;
		}
		if (m < 0.75) {
			return 2;
		}
		if (m < 1.5) {
			return 3;
		}
		return 4;
	}

	// ---- seek targets (the decoding of A_SEEK's magnitude) ------------------
	public static final int SEEK_NONE = 0;
	public static final int SEEK_FORAGE = 1;
	public static final int SEEK_KIN = 2;
	public static final int SEEK_PREY = 3;
	public static final int SEEK_THREAT = 4;
	public static final int SEEK_ITEM = 5;
	public static final int SEEK_WAYPOINT = 6;
	/** Steer toward the nearest interactable fixture; arriving presses it.
	 *  Encoded past every pool constant (magnitude >= 6), so naming it costs a
	 *  mind one arithmetic step (e.g. 4+2 or 2*4) -- the rarest intent is the
	 *  most deliberate one, and no saved genome's seek changes meaning. */
	public static final int SEEK_FIXTURE = 7;
	/** Steer to the nearest drinkable shore (the body computes the bearing
	 *  from the tile map; drinking is adjacency, no act needed). */
	public static final int SEEK_WATER = 8;
	/** The value {@link Brain#SEEKWATER} writes to {@link #A_SEEK}: the middle
	 *  of water's band, so a later nudge does not move it to another target. */
	public static final double WATER_INTENT = 10.5;
	/** Steer toward (or, signed negative, away from) the nearest LARGER body,
	 *  {@link #S_BIGGER_PROX}. The hitch-hiker's lift. Encoded past water
	 *  (magnitude >= 12): water had the open top of the scale, and a genome
	 *  writing twelve or more for it now names this instead -- the starter
	 *  composes ten for water, so no seeded genome moves. */
	public static final int SEEK_BIGGER = 9;

	// ---- intent status (the values of S_INTENT) ----------------------------
	// ---- tile properties (the values of A_TILE) ----------------------------
	public static final int TILE_FOOD = 0;
	public static final int TILE_COVER = 1;
	public static final int TILE_SLOW = 2;
	public static final int TILE_WATER = 3;
	public static final int TILE_SOLID = 4;
	public static final int TILE_HAZARD = 5;
	/** Ground in shade: light at or under {@link #SHADE_LIGHT} of full sun. */
	public static final int TILE_SHADE = 6;
	/** Damp ground: humidity at or above {@link #DAMP_HUMID}. */
	public static final int TILE_DAMP = 7;
	/** Warm ground: at least {@link #TILE_DEGREE} warmer than the tile the body
	 *  stands on, so seeking it climbs the temperature field. */
	public static final int TILE_WARM = 8;
	/** Cool ground: at least {@link #TILE_DEGREE} cooler than the tile underfoot. */
	public static final int TILE_COOL = 9;
	/** The line at or under which ground counts as shade, as a share of full
	 *  sun: half, which is what a canopy lets through. Open ground under the sky
	 *  is 1, a thicket exactly half, a cave 0. */
	public static final double SHADE_LIGHT = 0.5;
	/** The line at or above which ground counts as damp: half. Open sunlit
	 *  ground reads about a quarter, a pond's margin and a cave more than
	 *  half. */
	public static final double DAMP_HUMID = 0.5;

	/** Decodes {@link #A_TILE} into a property, on the same geometric-midpoint bands
	 *  {@link #seekTarget} uses, so each pool constant sits squarely in its own. */
	public static int tileWanted(double v) {
		double m = Math.abs(v);
		if (v < 0 && m >= 0.05) {
			// The climate family: the sign picks it, the magnitude the property.
			if (m < 0.175) {
				return TILE_SHADE;
			}
			if (m < 0.375) {
				return TILE_DAMP;
			}
			if (m < 0.75) {
				return TILE_WARM;
			}
			return TILE_COOL;
		}
		if (m < 0.175) {
			return TILE_FOOD; // includes 0: forage is what a silent mind gets
		}
		if (m < 0.375) {
			return TILE_COVER;
		}
		if (m < 0.75) {
			return TILE_SLOW;
		}
		if (m < 1.5) {
			return TILE_WATER;
		}
		if (m < 3.0) {
			return TILE_SOLID;
		}
		return TILE_HAZARD;
	}

	// ---- prey preferences (the values of A_PREY) ---------------------------
	/** Whatever is closest. The default, and what a hunter did before there was
	 *  anything to say: crude, but it keeps a body among the food. */
	public static final int PREY_NEAREST = 0;
	/** The biggest meal going, discounted by the walk. */
	public static final int PREY_BIGGEST = 1;
	/** Whatever is nearest to dying -- fewest bites left in it, not most meat.
	 *  A hunter that finishes wounded animals rather than starting fresh ones. */
	public static final int PREY_WEAKEST = 2;
	/** The best meal per bite: mass against the work of bringing it down, so
	 *  punching up is priced rather than merely allowed. */
	public static final int PREY_EASIEST = 3;

	/** Decodes {@link #A_PREY} into a hunting preference, on the same
	 *  geometric-midpoint bands {@link #tileWanted} and {@link #seekTarget} use,
	 *  so each constant a brain can emit lands squarely inside its own band. */
	public static int preyWanted(double v) {
		double m = Math.abs(v);
		if (m < 0.175) {
			return PREY_NEAREST; // includes 0: what a silent mind gets
		}
		if (m < 0.375) {
			return PREY_BIGGEST;
		}
		if (m < 0.75) {
			return PREY_WEAKEST;
		}
		return PREY_EASIEST;
	}

	/** No intent is set; the mind is steering by hand or standing still. */
	public static final double INTENT_IDLE = 0;
	/** The guards failed: nothing of that kind is in reach of the senses. */
	public static final double INTENT_INVALID = -1;
	/** Under way — the goal is in sight and the body is closing on it. */
	public static final double INTENT_PENDING = 0.5;
	/** The terminal act fired this tick: grazed, bit, or took. */
	public static final double INTENT_DONE = 1;

	/**
	 * Decodes {@link #A_SEEK}'s magnitude into a target class. The thresholds sit at
	 * the geometric midpoints between the constant-pool values a brain can actually
	 * emit ({@code 0.1, 0.25, 0.5, 1, 2, 4}), so each pool constant lands squarely
	 * inside its own band with the widest possible margin on both sides. A mutation
	 * that nudges a value therefore usually keeps the same intent, and only a real
	 * jump changes what the creature wants — which is what makes the encoding
	 * evolvable rather than brittle.
	 *
	 * <p>The sign is <i>not</i> read here; it selects toward versus away, and the
	 * body applies it.
	 */
	public static int seekTarget(double v) {
		double m = Math.abs(v);
		if (m < 0.05) {
			return SEEK_NONE;
		}
		if (m < 0.175) {
			return SEEK_FORAGE;
		}
		if (m < 0.375) {
			return SEEK_KIN;
		}
		if (m < 0.75) {
			return SEEK_PREY;
		}
		if (m < 1.5) {
			return SEEK_THREAT;
		}
		if (m < 3.0) {
			return SEEK_ITEM;
		}
		if (m < 6.0) {
			return SEEK_WAYPOINT;
		}
		if (m < 9.0) {
			return SEEK_FIXTURE;
		}
		if (m < 12.0) {
			return SEEK_WATER;
		}
		return SEEK_BIGGER;
	}

	private AgentIO() {
	}
}
