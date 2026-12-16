package net.hedinger.prototype.engine;


import net.hedinger.prototype.entities.Sound;

public abstract class Entity {
	private World world;

	// position variables
	protected double X, Y, Z;
	// velocity variables
	protected double dX, dY, dZ;

	protected double D; // radians

	protected float size = 0; // radius

	protected int size_diameter = 25; // pixels

	/** The id of nothing: an entity not yet spawned, and a birth record's
	 *  missing parent. Every spawned entity's id is a spawn count, never this. */
	public static final int NO_ID = -1;

	private int ID = NO_ID;
	protected int age = 0;
	protected int health = 100; // percent
	protected int lifespan = -1; // live forever
	protected int deathspan = 0; // disappear after death
	protected boolean remove = false;
	protected boolean selected = false;

	private Entity attachTarget = null;
	private double attachAngle = 0;
	private boolean grabbed = false;
	/** Total body weight of everything currently attached to (riding on) this
	 *  entity -- the load a carrier pays to haul around. Kept as a running sum so
	 *  a carrier need not scan the world for its riders each tick. */
	private double carriedLoad = 0;
	/** Accumulated force a carrier has applied trying to buck this entity off its
	 *  back; when it exceeds this rider's grip it is thrown clear. Reset on detach. */
	private double buckPressure = 0;

	/**
	 * Hard ceiling on how far any body may travel in one tick (tiles). This is an
	 * ENGINE limit, not a balance knob: passability is decided one tile at a time
	 * ({@link Tile#isConnected} rejects a step landing more than one tile away), so
	 * a longer step would tunnel through walls, water and hole edges — or, once it
	 * exceeded a tile, be rejected outright and freeze the creature in place. Half
	 * a tile keeps every step inside the neighbour the collision test actually
	 * checks, with margin for the +/-10% jitter movement adds.
	 */
	public static final double MAX_STEP = 0.5;

	/** Ground actually covered on the last tick (tiles) — zero when a move was
	 *  cancelled by a collision, or while being carried. Drives the locomotion
	 *  energy cost in {@code NPC}: creatures pay for distance travelled, not for
	 *  intent. */
	protected double lastStep = 0;

	/** Ground this body covered on its last tick (tiles). */
	public double lastStep() {
		return lastStep;
	}

	protected Sound lastHeardSound = null;

	protected abstract void think();

	protected void collisionCheck() {

	}

	public Entity() {
		X = -1;
		Y = -1;
		Z = -1;
		D = Utils.random() * 2 * Math.PI;
	}

	public Entity(double x, double y, double z) {
		X = x;
		Y = y;
		Z = z;
		D = Utils.random() * 2 * Math.PI;
		dX = 0;
		dY = 0;
		dZ = 0;
	}

	public Entity(double x, double y, double z, double d) {
		X = x;
		Y = y;
		Z = z;
		D = d;
		dX = 0;
		dY = 0;
		dZ = 0;
	}

	/** Gives a body restored from a save the id it had, before it is spawned;
	 *  {@link #buildID} then keeps it. No effect once an id is set. */
	public void presetID(int id) {
		if (ID == NO_ID) {
			ID = id;
		}
	}

	/**
	 * Binds this entity to {@code w} under {@code id}, the world's spawn count
	 * (see {@link World#spawnEntity}). An id already preset -- a body restored
	 * from a save -- is kept.
	 *
	 * <p>The id used to be the spawn tile's index plus the spawn count times
	 * the next power of ten above the tile count: 1,000,000 on the live map,
	 * so the int overflowed after spawn 2,147 and every id after that was
	 * effectively random, half of them negative. Nothing ever read the
	 * location back out of it, and the negative ones were read as "no
	 * parent" by the lineage view.
	 */
	public void buildID(World w, int id) {
		world = w;
		if (ID != NO_ID) {
			return;
		}
		ID = id;
	}

	public final boolean run() {
		if (world == null) {
			return false;
		}

		if (remove) {
			return false;
		}

		if (Z == -1) {
			think();
			return true;
		}

		dX = 0;
		dY = 0;
		dZ = 0;

		run_extended();

		if (age >= 0 && health <= 0) {
			// Whatever wore the health down names the death; plain "wounds" if
			// nothing bothered to say.
			recordDeath(lastHarm != null ? lastHarm : "wounds");
			kill();
		}

		if (age >= lifespan && lifespan > -1) {
			recordDeath("old age");
			kill();
		}

		if (age < -deathspan) {
			onCorpseExpired();
			markRemoved();
		}

		if (age >= 0) {
			age++;
			if (world.isValid(X, Y, Z)) {
				think(); // determine movement
				collisionCheck();
				executeMovement(); // update movement
				unstick(); // and never end a tick inside terrain
			} else {
				age = -deathspan;
			}
		} else {
			// A corpse is carried by nothing and rides nothing. It never runs
			// executeMovement, which is what keeps a carried body at its
			// carrier's side, so a captive or rider that died aboard stayed where
			// it fell while the carrier walked on still bearing its weight -- and
			// the viewer drew a tether across the map between them.
			if (attachTarget != null) {
				grabbed = false;
				detach();
			}
			// A corpse ages toward removal: after `deathspan` ticks it drops past
			// -deathspan and is purged next run. Without this a dead body with a
			// positive deathspan only ever cleared if something scavenged it, so
			// corpses accumulated forever in a long-running world. A body that
			// says it is still FRESHLY dead holds the clock: rot has not set in.
			if (!decayHeld()) {
				age--;
			}
		}
		return true;
	}

	/**
	 * How far to look for open ground when a body finds itself inside terrain.
	 * Small on purpose: this is a rescue from being a tile or two into a wall, not
	 * a teleport service. A body further in than this than has been put somewhere
	 * no short hop can fix, and silently flinging it across the map would hide the
	 * real fault rather than repair it.
	 */
	private static final int UNSTICK_RADIUS = 6;

	/**
	 * Whether this entity is bound by terrain at all.
	 *
	 * <p>False here, so smells, sounds and other incorporeal things are left
	 * exactly where they are put — a pheromone cloud hanging over a wall is not a
	 * bug. Bodies override it.
	 */
	protected boolean boundToTerrain() {
		return false;
	}

	/**
	 * Whether this body is somewhere it could have got to legitimately — which is
	 * a narrower question than whether it could stand there.
	 *
	 * <p>Open ground counts even when it is lethal. A hole is open air: a body over
	 * one is not stuck, it is <em>falling</em>, and that is a state the world
	 * already handles. Rescuing it would be the guard quietly repealing gravity —
	 * which it did, on its first version, and the bottomless-pit scenario caught
	 * it. Only genuinely impassable ground counts as stuck: solid rock, off the
	 * map, or water under a body that cannot swim.
	 */
	private boolean standingClear(double x, double y) {
		return standingClear(x, y, Z);
	}

	/** {@link #standingClear(double, double)}, at a level other than the one
	 *  this body currently occupies — what a fall through a hole needs to ask
	 *  about the floor it is headed for, before it arrives there. */
	private boolean standingClear(double x, double y, double z) {
		Tile t = world.getTile(x, y, z);
		if (t == null) {
			return false; // off the map
		}
		if (!t.isFlyable()) {
			return false; // solid: nothing can be inside it
		}
		return isFlying() || !t.blocksWalkers();
	}

	/**
	 * Puts a body back on open ground if it is standing inside terrain.
	 *
	 * <p>Movement cannot walk into a wall — {@link #isColliding} sees to that — but
	 * movement is not the only thing that sets a position. A carried or ridden body
	 * is placed at an offset from its host every tick with no collision test at
	 * all, so a host that walks along a wall plants its passenger inside it; a
	 * spawn can land in rock; and a body can be left in terrain by anything that
	 * edits the world underneath it. None of those paths is a movement, so none of
	 * them is caught by the movement check, and a body left there is stuck for
	 * good: every escape step is a move that starts illegally and is refused.
	 *
	 * <p>Measured before this existed: bodies accumulated in walls over a long run
	 * and never came out — none at tick 12000, five by tick 20000, and they were
	 * herbivores and parasites, which is precisely the pair that rides.
	 *
	 * <p>Deliberately does nothing while attached. A passenger inside a wall is its
	 * host's problem and rights itself the moment it is set down; pulling it off
	 * the host mid-ride to stand it on open ground would break the carry instead of
	 * fixing the ground. The rescue happens once the body is its own again.
	 *
	 * <p>Draws no RNG and scans a fixed spiral in a fixed order, so it cannot
	 * disturb the deterministic actor stream: the same seed still replays the same
	 * world.
	 */
	private void unstick() {
		if (!boundToTerrain() || attachTarget != null || age < 0 || world == null) {
			return;
		}
		if (standingClear(X, Y)) {
			return; // the overwhelmingly common case: one tile lookup and out
		}
		int col = (int) Math.floor(X), row = (int) Math.floor(Y);
		double bestD = Double.MAX_VALUE;
		int bestC = 0, bestR = 0;
		for (int r = 1; r <= UNSTICK_RADIUS; r++) {
			for (int dr = -r; dr <= r; dr++) {
				for (int dc = -r; dc <= r; dc++) {
					// The ring only: inner tiles were covered by a smaller r.
					if (Math.max(Math.abs(dr), Math.abs(dc)) != r) {
						continue;
					}
					double cx = col + dc + 0.5, cy = row + dr + 0.5;
					if (!standingClear(cx, cy)) {
						continue;
					}
					double d = (cx - X) * (cx - X) + (cy - Y) * (cy - Y);
					// Strictly-less keeps the scan order as the tie-break, which is
					// fixed -- two equidistant tiles always resolve the same way.
					if (d < bestD) {
						bestD = d;
						bestC = col + dc;
						bestR = row + dr;
					}
				}
			}
			if (bestD < Double.MAX_VALUE) {
				break; // nearest ring wins; no need to look further out
			}
		}
		if (bestD == Double.MAX_VALUE) {
			return; // walled in beyond the search: leave it and try again next tick
		}
		X = bestC + 0.5;
		Y = bestR + 0.5;
		dX = 0;
		dY = 0;
		lastStep = 0; // set down, not travelled: nothing to charge for
	}

	protected void run_extended() {
		// to be overwritten by other classes
	}

	/** Called once, on the tick a corpse finishes rotting away (whether it
	 *  decayed on its own or was scavenged down to nothing) — the hook for
	 *  returning what the body was made of to the world. Default: nothing. */
	protected void onCorpseExpired() {
	}

	// |///////////////////////////////
	// |///////////////////////////////////////////////////////////////
	// COLLISION METHODS
	// |///////////////////////////////////////////////////////////////
	// |///////////////////////////////

	private void executeMovement() {

		if (attachTarget != null) {
			dX = 0;
			dY = 0;
			dZ = 0;
			lastStep = 0; // carried, not walking: the host pays for the travel

			double dist = attachTarget.getSize() / 2 + getSize() / 2;

			double dir = attachTarget.getDirection() + attachAngle;
			float dx = (float) (Math.cos(dir) * dist);
			float dy = (float) (Math.sin(dir) * dist);

			X = attachTarget.getX() + dx;
			Y = attachTarget.getY() + dy;
			Z = attachTarget.getZ();
			return;
		}

		// Mud drags: scale this step by the tile the entity stands on -- and
		// by how well this body fits it (a crystal bed drags by size).
		//
		// Ground drags what touches it, and a flyer touches nothing. Every
		// terrain that slows a body slows it by a mechanism of contact -- mud
		// sucks at feet, reeds tangle legs, rubble has to be climbed, a duct
		// has to be crawled -- and none of them can reach something in the air.
		// Skipping the whole lookup rather than special-casing tiles keeps that
		// honest for terrain not invented yet: the rule is about the flying,
		// not about a list of grounds.
		//
		// The gates in isColliding are already flying-aware (water, shard
		// beds), so this closes the last place where terrain reached a body it
		// could not touch.
		if (!isFlying()) {
			double drag = world.getTile(X, Y, Z).speedFactorFor(getPixelSize());
			if (drag != 1.0) {
				dX *= drag;
				dY *= drag;
			}
		}

		// Engine speed limit. Collision is decided one tile at a time, so an
		// over-long step would either tunnel through terrain or (past a full tile)
		// be rejected wholesale, leaving the creature stuttering in place. Clamping
		// the vector — before the collision test, so what is checked is what is
		// applied — keeps a runaway speed gene physically impossible rather than
		// merely unlucky. Direction is preserved; only the magnitude is capped.
		double step = Math.hypot(dX, dY);
		if (step > MAX_STEP) {
			double k = MAX_STEP / step;
			dX *= k;
			dY *= k;
		}

		if (isOverHole() && !isFlying()) {
			// A pit is not a route, it is gravity: standing over one drops you.
			// FIXME allow flying entities to go down the hole if they wish
			//
			// A pit is drawn as scenery on the level it sits on, by code that
			// makes no promise about what, if anything, is directly beneath it
			// -- a promise the caves' own pits kept only by accident while the
			// caves were the bottom of the world, and broke the moment a level
			// was added underneath them: solid rock, not open floor. Checking
			// the tile the fall would land on, rather than trusting that one
			// exists, is what tells the two cases apart.
			if ((int) Z - 1 < 0 || !standingClear(X, Y, Z - 1)) {
				// No floor below to land on -- off the bottom of the world, or
				// solid rock waiting there instead -- so the body falls out of
				// the world: no corpse, nothing to scavenge, just gone.
				remove();
				return;
			}
			dZ = -1;
		} else {
			dZ = rampStep();
			if (isColliding()) {
				// A refused step used to cancel the whole vector, so a body moving
				// at any angle into an obstacle lost the component that was never
				// blocked -- it stopped dead against the edge rather than sliding
				// past it. With no slide, whatever the mind was steering toward
				// kept it pressed there, and "walked into the crystal and got
				// stuck" was the visible result. Try each axis alone before
				// giving the step up entirely.
				double wantX = dX, wantY = dY;
				if (!tryStep(wantX, 0) && !tryStep(0, wantY)) {
					dX = 0;
					dY = 0;
					dZ = 0;
				}
			}
		}

		if (jumpedTile()) {
			world.getTile(X, Y, Z).removeEntity(getID());
			world.getTile(X + dX, Y + dY, Z + dZ).addEntity(getID());
		}

		// What was actually covered, after drag, the speed clamp and any collision
		// cancellation — this is what locomotion is charged for.
		lastStep = Math.hypot(dX, dY);

		X += dX;
		Y += dY;
		Z += dZ;

		dX = 0;
		dY = 0;
		dZ = 0;
	}

	/**
	 * Proposes {@code (sx, sy)} as this tick's step and reports whether the engine
	 * allows it. The step vector is left set to whatever was tried, so a caller
	 * that gets {@code true} can simply stop -- the accepted move is already in
	 * place, level change included.
	 */
	private boolean tryStep(double sx, double sy) {
		if (sx == 0 && sy == 0) {
			return false; // standing still is not a way past an obstacle
		}
		dX = sx;
		dY = sy;
		dZ = rampStep(); // the level turnover depends on dX, so re-read it
		return !isColliding();
	}

	private boolean isOverHole() {
		return world.getTile(X, Y, Z).isDrop();
	}

	/**
	 * How far this step changes the body's level — entirely the ground's doing,
	 * by the rule {@link World#stepLevel} keeps for movement and every probe of
	 * it alike. The body decides nothing and needs no sense of height — to a
	 * creature a ramp is just ground that leads somewhere, which is the whole
	 * point of expressing it this way instead of as an actuator.
	 */
	private double rampStep() {
		return world.stepLevel(X, Y, Z, X + dX, Y + dY) - (int) Z;
	}

	private boolean jumpedTile() {
		if ((int) (X) != (int) (X + dX)) {
			return true;
		}
		if ((int) (Y) != (int) (Y + dY)) {
			return true;
		}
		if ((int) (Z) != (int) (Z + dZ)) {
			return true;
		}
		return false;
	}

	protected boolean isColliding() {
		if (!world.isConnectedSpace(X, Y, Z, X + dX, Y + dY, Z + dZ)) {
			return true;
		}
		// Clearance gates keep an oversized body OUT; they must never seal one
		// IN. Bodies grow into their adult size, so one can enter a duct or a
		// bed as a juvenile and cross the clearance while inside. Gating on the
		// way out too left it permanently immobile -- inside a bed a step is
		// capped well below the half-tile needed to leave, so every escape route
		// was refused and the body never moved again. A body already standing on
		// the restricted ground is on its way out and is let past.
		Tile here = world.getTile(X, Y, Z);

		// A crawl duct only admits small bodies -- ground or flying, a frame
		// wider than the duct's clearance stops at the grille.
		Tile duct = world.getTile(X + dX, Y + dY, Z + dZ);
		if (duct != null && duct.getType() == Tile.TileType.TYPE_DUCT
				&& getPixelSize() > Tile.DUCT_CLEARANCE
				&& (here == null || here.getType() != Tile.TileType.TYPE_DUCT)) {
			return true;
		}
		// Water and magma are impassable to land entities; flyers skim over them.
		if (!isFlying()) {
			Tile dest = world.getTile(X + dX, Y + dY, Z + dZ);
			if (dest != null && dest.blocksWalkers()) {
				return true;
			}
			// A crystal bed only admits bodies that fit between its shards;
			// a bigger frame is stopped at the bed's edge. Flyers skim over
			// -- unlike a duct, the bed is open to the air.
			if (dest != null && dest.getType() == Tile.TileType.TYPE_CRYSTAL_BED
					&& getPixelSize() > Tile.CRYSTAL_CLEARANCE
					&& (here == null || here.getType() != Tile.TileType.TYPE_CRYSTAL_BED)) {
				return true;
			}
		}
		return false;
	}

	// ======================================================
	// PUBLIC GETTERS AND SETTERS PUBLIC GETTERS AND SETTERS
	// ======================================================

	public void select() {
	}

	public void unselect() {
		selected = false;
	}

	public void hear(Sound sound) {
		lastHeardSound = sound;
	}

	public World getWorld() {
		return world;
	}

	public void setWorld(World w) {
		world = w;
	}

	public int getCol() {
		return (int) X;
	}

	public int getRow() {
		return (int) Y;
	}

	public int getLvl() {
		return (int) Z;
	}

	public double getX() {
		return X;
	}

	public double getY() {
		return Y;
	}

	public double getZ() {
		return Z;
	}

	public double getDirection() {
		return D;
	}

	public float getSize() {
		return size;
	}

	/** Body radius in pixels -- the unit the tile clearances (duct, crystal
	 *  bed) are measured in. NPCs store their radius in a field of their own,
	 *  so anything gating on body size must use this accessor, not the raw
	 *  {@code size} field, or every NPC reads as size zero. */
	public int getPixelSize() {
		return (int) size;
	}

	public int getAge() {
		return age;
	}

	public int getLifespan() {
		return lifespan;
	}

	/** Ticks this body lies there once dead, before the world reclaims it. */
	public int getDeathspan() {
		return deathspan;
	}

	public double getDX() {
		return dX;
	}

	public double getDY() {
		return dY;
	}

	/** Screen-cull margin in pixels, for the render layer's visibility test. */
	public int getCullMargin() {
		return size_diameter;
	}

	public int getHealth() {
		return health;
	}

	public int getID() {
		return ID;
	}

	public boolean isFlying() {
		return false;
	}

	public boolean isHostile() {
		return false;
	}

	public boolean isDetected() {
		return true;
	}

	public void unmark() {

	}

	public boolean isDead() {
		return (age < 0);
	}

	public boolean isRemoved() {
		return remove;
	}

	public void setGrabbed(boolean grabbed) {
		this.grabbed = grabbed;
	}

	/** True while another entity is carrying this one (a captive grab), as
	 *  opposed to this entity voluntarily riding a host (see attachTarget). */
	public boolean isGrabbed() {
		return grabbed;
	}

	/** The entity this one is attached to (carried by), or null. */
	public Entity getAttachTarget() {
		return attachTarget;
	}

	public boolean attachToTarget(Entity target) {
		if (attachTarget != null) {
			return false;
		}

		double dx = target.getX() - getX();
		double dy = target.getY() - getY();
		attachAngle = Math.atan2(dy, dx) + Math.PI - target.getDirection();

		attachTarget = target;
		target.carriedLoad += getSize(); // this body now weighs on the carrier
		return true;
	}

	/**
	 * Puts this entity at a position outright, with no collision test.
	 *
	 * <p>This is the operation that gets bodies into walls in the first place —
	 * a carry offset, a spawn, a world edit — so it exists here named for what it
	 * is rather than being spelled out by hand at each call site. It is the unsafe
	 * placement; {@link #unstick} is what makes it survivable.
	 */
	public void setPos(double x, double y, int z) {
		X = x;
		Y = y;
		Z = z;
		dX = 0;
		dY = 0;
		dZ = 0;
	}

	public void detach() {
		if (attachTarget != null) {
			attachTarget.carriedLoad -= getSize();
			attachTarget = null;
		}
		buckPressure = 0;
	}

	/** Total weight of everything riding on this entity (0 if it carries nothing). */
	public double getCarriedLoad() {
		return carriedLoad;
	}

	public double getBuckPressure() {
		return buckPressure;
	}

	/** Adds to the bucking force accumulated against this rider's grip. */
	public void addBuckPressure(double amount) {
		buckPressure += amount;
	}

	/**
	 * lowers health by a given amount of points
	 *
	 * @param dmg
	 *            amount of damage done
	 */
	public void damage(int dmg) {
		health -= dmg;
	}

	/**
	 * Damage that knows what dealt it: remembers {@code cause} as the last harm,
	 * so if this wound (or an accumulation ending in it) proves fatal, the corpse
	 * can say what killed it. Callers that hurt creatures should prefer this over
	 * the bare overload.
	 */
	public void damage(int dmg, String cause) {
		lastHarm = cause;
		damage(dmg);
	}

	/** Why this body died ("starvation", "predation", "old age", ...), or null
	 *  while it is alive (or died before causes were tracked). Set once at the
	 *  moment of death; the inspector reports it so a corpse explains itself. */
	private String deathCause = null;
	/** What last hurt this body — promoted to the death cause if fatal. */
	private String lastHarm = null;

	public String getDeathCause() {
		return deathCause;
	}

	/** Records why this body died. The first recorded cause wins: a body that
	 *  starved and was then scavenged still starved. */
	public void recordDeath(String cause) {
		if (deathCause == null) {
			deathCause = cause;
		}
	}

	public void kill() {
		age = -1;
	}

	/** Whether this dead body is still holding its decay clock -- freshly dead
	 *  rather than decaying. A plain entity never is; a body with fresh meat on
	 *  it is, for as long as the meat stays fresh. Called once per dead tick, so
	 *  an override may spoil as it answers. */
	protected boolean decayHeld() {
		return false;
	}

	/**
	 * Ages this corpse forward to {@code progress} of the way through its
	 * decay (0 just died .. 1 gone), so a body can arrive already mostly
	 * rotted instead of having to lie there and get there.
	 *
	 * <p>The one caller is the steward drone's zap, which does not so much
	 * kill a creature as take most of it away: what is left on the deck is a
	 * remnant, not a carcass. Expressing that as decay rather than as a
	 * special kind of death means every system downstream already handles it
	 * — a scavenger's carrion score discounts by exactly this number, the
	 * corpse clears on the ordinary schedule, and what little mass is left
	 * still feeds the ground when it goes.
	 *
	 * <p>Ignored on a living body: decay is a fact about corpses, and aging a
	 * live one backwards would be a way to kill it by side effect.
	 */
	public void decayTo(double progress) {
		if (age >= 0 || deathspan <= 0) {
			return;
		}
		double p = progress < 0 ? 0 : progress > 1 ? 1 : progress;
		int aged = -(int) Math.round(p * deathspan);
		if (aged < age) {
			age = aged; // only ever forward: nothing un-rots
		}
	}

	public void remove() {
		age = -1;
		markRemoved();
	}

	/**
	 * Marks this entity for removal and frees its tile-occupancy slot. All
	 * paths that set the remove flag must come through here: nothing else ever
	 * takes a dead entity's ID out of its tile, so skipping the purge leaks
	 * stale IDs that every subsequent search iterates.
	 */
	protected final void markRemoved() {
		if (remove) {
			return;
		}
		remove = true;
		if (world != null) {
			world.getTile(X, Y, Z).removeEntity(getID());
		}
		detach(); // if we were being carried, stop weighing on the carrier
		releaseReferences();
	}

	/**
	 * Drops every reference a removed entity holds to another. A removed body
	 * acts no more, but a living one can still point at it (a stale target, a
	 * slot of an attention list), and whatever the removed body held stayed
	 * reachable through it: its own last targets, which held theirs, a chain
	 * back through every generation. On the live world that chain held 690 MB
	 * of dead creatures in a 768 MB heap, and the server spent two thirds of
	 * its time in GC. Cut here, a stale reference keeps one hollow body.
	 */
	protected void releaseReferences() {
		lastHeardSound = null;
	}

	@Override
	public String toString() {
		return ID + ": " + getClass().getName() + "/x" + (int) X + "/y" + (int) Y + "/z" + (int) Z;
	}

	public static int round(double value) {
		return (int) (Math.round(value));
	}

	public static double ratio(double value, double max) {
		if (max == 0) {
			return 0;
		}

		double r = value;
		r = r / max;

		return r;
	}

	public static double ratioInv(double value, double max) {
		if (max == 0) {
			return 0;
		}

		if (Math.abs(value) > Math.abs(max)) {
			return 1;
		}

		double r = Math.abs(value);
		r = r / Math.abs(max);

		return (1 - r);
	}

	public static double variation(double origin, double range) {
		return ((origin + range) - (2 * range * Utils.random()));
	}

	public double distance(Entity e) {
		if (e == null) {
			return 0;
		}

		return world.distance(X, Y, Z, e.getX(), e.getY(), e.getZ());
	}

	public double distance(double tx, double ty, double tz) {
		return world.distance(X, Y, Z, tx, ty, tz);
	}

	public abstract String getEntityTypeName();

	public String getType() {
		return "Entity." + getEntityTypeName();
	}

}
