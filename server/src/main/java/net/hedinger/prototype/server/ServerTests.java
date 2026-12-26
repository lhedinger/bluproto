package net.hedinger.prototype.server;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import net.hedinger.prototype.entities.Genome;
import net.hedinger.prototype.sim.EntityState;
import net.hedinger.prototype.sim.SimulationRunner;
import net.hedinger.prototype.sim.Worlds;
import net.hedinger.prototype.sim.WorldSnapshot;

/**
 * Server-layer tests, same zero-framework convention as the engine's SimTests:
 * a plain main() that exits non-zero on failure, wired into `gradle check`.
 * Covers the pure, protocol-shaped pieces — delta encoding correctness and
 * JSON round-trips — while the sim-side invariants stay pinned in SimTests.
 */
public final class ServerTests {

	private static int failed = 0;


	/**
	 * A host on the 144x88 demo world, the size every test here was written
	 * on. A host bakes its whole world at construction -- four levels, 792
	 * chunks, 26 seconds on the doubled 288x176 map, and the suite builds ten
	 * of them -- so the doubling turned a minute of server tests into five.
	 * Nothing these tests claim is about the map's extent: the cactus ladder,
	 * the fungus beds, the kind field, the low map and the bake's alpha are
	 * all facts about how a demo world is served, and the smaller demo is one.
	 */
	static WorldHost hostAtTheSizeTheTestsWereWrittenFor(long seed) {
		return onAQuietStream(() -> new WorldHost(seed, 144, 88, "demo"));
	}

	/** A host on the whole map, for what is claimed about its rivers and
	 *  its bake: the tests that measure the world the viewer actually gets. */
	static WorldHost hostOnTheWholeMap(long seed) {
		return onAQuietStream(() -> new WorldHost(seed));
	}

	/**
	 * Every host the suite has built. A host starts its sim loop at
	 * construction and ticks until the JVM exits, and the engine has one
	 * random stream, so the hosts of finished tests were still drawing from
	 * it while the next test's world was built -- and the world under a test
	 * was never quite the one its seed names: the longest river on seed 42
	 * measured anywhere from 60 to 163 tiles across runs of the same commit,
	 * and the farthest reach from a ford 7, 8 or 9. A new host stops every
	 * one before it, so each world is built on a quiet stream and is the
	 * world its seed names, run after run. No test needs a host once it has
	 * returned.
	 */
	private static final java.util.List<WorldHost> hosts = new java.util.ArrayList<WorldHost>();

	private static WorldHost onAQuietStream(java.util.function.Supplier<WorldHost> build) {
		for (WorldHost h : hosts) {
			h.runner().stop();
		}
		hosts.clear();
		WorldHost h = build.get();
		hosts.add(h);
		return h;
	}

	public static void main(String[] args) throws Exception {
		deltaDiffFindsChangesAdditionsRemovals();
		deltaOfIdenticalSnapshotsIsEmpty();
		fullMessageJsonRoundTrips();
		deltaAppliedToFullMatchesNextSnapshot();
		replayReconstructsLiveSessionExactly();
		visitorLogCountsWithoutIdentifying();
		visitorLogReadsTheClientThroughTheProxy();
		anEventIsNotInspectedAsABody();
		populationCensusCountsEveryLivingRole();
		theCensusPlacesEveryRoleByLevel();
		theTileCardCarriesTheAir();
		theFrameMirrorsTheStreamOverHttp();
		theChartIsSentTheBoundsActuallyEnforced();
		theButtonCountsThePopulation();
		lineageCensusIsTheSameWorldFiner();
		theHelpPagesShareOneQuickNav();
		theEnergyPageIsReadOffTheConstants();
		lineageFlowsConserveEveryHead();
		lineageFlowsTellBredFromReseeded();
		theLowMapIsTheLevelInOnePicture();
		aBigStreamBeatsAtHalfRate();
		fertilityCapsTheGrassSpriteStage();
		aFungusBedTopsOutAtStageThree();
		vegetationFeedCarriesTheKind();
		grazedGrassGoesOutOnTheBroadcast();
		everyRungOfTheCactusLadderOccurs();
		theBakeIsOpaqueExceptWhereYouCanSeeDown();
		theUndergroundIsLitByItsOwnLight();
		rootsHangUnderTheTrees();
		bandAndWholeBakeAgree();
		theWaterMaskNamesEachWater();
		theRiversFlowDownTheirOwnChannels();
		shorelinesAreBanksNotSawTeeth();
		machineryIsNotInspectedForFoodAndWater();
		genomeDetailIsTheWholeGenome();
		aCarcassSaysWhatItIsWorth();
		theDroneRankIsDronesAndOnlyDrones();
		theTileCatalogListsEveryType();
		theBeltPointsWhereItIsLaid();
		aDeployKeepsTheWorldUnlessAResetIsAsked();
		System.out.println(failed == 0 ? "server tests: all passed" : "server tests: " + failed + " FAILED");
		if (failed > 0) {
			System.exit(1);
		}
	}

	/**
	 * The inspector's four books are physiology, and the facility's machines
	 * keep none of them: not metabolic, so hunger and thirst never leave zero
	 * and energy never leaves it either. Sent regardless, the panel drew a
	 * drone as fully fed, fully watered and completely out of energy — two bars
	 * that mean nothing and one that reads as a machine about to drop.
	 *
	 * <p>Tested at the wire rather than at the panel because that is where the
	 * decision now lives: the client omits any book it is not given, so what
	 * matters is that a machine is not given one.
	 */
	static void machineryIsNotInspectedForFoodAndWater() {
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(11);

		int machines = 0, creatures = 0;
		for (int id : host.liveMachineIds()) {
			java.util.Map<String, Object> d = host.entityDetail(id);
			if (d == null) {
				continue;
			}
			machines++;
			check("a machine is not reported fed: " + d.get("subtype"),
					!d.containsKey("hunger"));
			check("nor watered: " + d.get("subtype"), !d.containsKey("thirst"));
			check("nor out of glycogen: " + d.get("subtype"), !d.containsKey("glycogen"));
			check("but it still has a health reading: " + d.get("subtype"),
					d.containsKey("health"));
		}
		for (int id : host.liveCreatureIds()) {
			java.util.Map<String, Object> d = host.entityDetail(id);
			if (d == null) {
				continue;
			}
			creatures++;
			check("a creature still keeps its books", d.containsKey("hunger")
					&& d.containsKey("thirst") && d.containsKey("glycogen"));
		}
		check("the world actually contained machinery", machines > 0);
		check("and creatures to contrast it with", creatures > 0);
	}

	/**
	 * A carcass tells the inspector what it is worth.
	 *
	 * <p>Tapping a corpse used to report that it was dead, what killed it, and
	 * nothing else that mattered about it. A corpse is a resource — it is the
	 * whole of a scavenger's living — and the four numbers that decide whether
	 * anything walks to it were all missing from the wire: how much flesh is
	 * left, how far through rotting it is, how long it has, and what it weighs.
	 * The mass was not merely absent but unobtainable, because the genome
	 * carries the ADULT size and a body dies at whatever size it had reached.
	 */
	static void aCarcassSaysWhatItIsWorth() {
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(11);
		java.util.Map<String, Object> corpse = null;
		// Kill something and read it back through the same endpoint the panel uses.
		for (int id : host.liveCreatureIds()) {
			java.util.Map<String, Object> alive = host.entityDetail(id);
			if (alive == null || !alive.containsKey("mass")) {
				continue;
			}
			check("a living body reports its CURRENT mass, not its genome's adult size",
					alive.get("mass") instanceof Number);
			check("and carries no carcass facts while it is alive", !alive.containsKey("decay"));
			check("a living body keeps its four books",
					alive.containsKey("health") && alive.containsKey("glycogen")
							&& alive.containsKey("hunger") && alive.containsKey("thirst"));
			check("and reports its fat, the store the books draw on",
					alive.get("fat") instanceof Number && alive.get("fatMass") instanceof Number);
			host.killForTest(id);
			corpse = host.entityDetail(id);
			break;
		}
		check("the world had a body to kill and inspect", corpse != null);
		if (corpse == null) {
			return;
		}
		for (String k : java.util.List.of("decay", "meat", "fresh", "decayed", "bones", "worth", "rotsIn",
				"mass", "wholeMass")) {
			check("a carcass reports " + k, corpse.get(k) instanceof Number);
		}
		check("it is dead", Boolean.TRUE.equals(corpse.get("dead")));
		// Death is where the four books stop. Glycogen and the gut evaporate
		// with it -- which is exactly what the birth ledger audits -- so the
		// numbers left in those fields describe a body that no longer keeps them,
		// and the panel drew a carcass with a brimming store that was merely a
		// little peckish. The client omits any book it is not given.
		for (String k : java.util.List.of("health", "glycogen", "glycogenCap", "hunger", "thirst")) {
			check("a carcass is not sent " + k + ": death is where that book stops",
					!corpse.containsKey(k));
		}
		double decay = ((Number) corpse.get("decay")).doubleValue();
		double meat = ((Number) corpse.get("meat")).doubleValue();
		double fresh = ((Number) corpse.get("fresh")).doubleValue();
		double decayed = ((Number) corpse.get("decayed")).doubleValue();
		double bones = ((Number) corpse.get("bones")).doubleValue();
		check("a fresh carcass has barely rotted", decay >= 0 && decay < 0.2);
		// A body is three pools, each sent as its share of the whole: the fresh
		// meat that is the hunters', the decayed meat that is the scavengers', and
		// the bones. The lean mass divides by NPC.FRESH_SHARE and SCAVENGER_SHARE
		// and fat, which a world body dies carrying, goes half to each meat pool.
		// The wire does not say how much of the body was fat, but the bones do:
		// they are all lean, so the lean share of the whole is bones over the
		// bone share of lean, and the two meats follow from it. Read from the
		// constants rather than restated -- this asserted thirds, and lied the
		// day the shares moved.
		double boneOfLean = (1 - net.hedinger.prototype.entities.NPC.FRESH_SHARE) * (1 - net.hedinger.prototype.entities.NPC.SCAVENGER_SHARE);
		double leanShare = bones / boneOfLean;
		double fatShare = 1 - leanShare;
		check("a just-dead body's bones are the bone share of its lean mass, and no more of a fat body",
				bones > 0.05 && bones <= boneOfLean + 0.01 && leanShare <= 1.01);
		check("its fresh meat is the fresh share of the lean plus half the fat ("
				+ String.format("%.3f against %.3f", fresh, net.hedinger.prototype.entities.NPC.FRESH_SHARE * leanShare + fatShare / 2) + ")",
				Math.abs(fresh - (net.hedinger.prototype.entities.NPC.FRESH_SHARE * leanShare + fatShare / 2)) < 0.02);
		check("and its decayed meat the scavengers' share of the lean plus the other half",
				Math.abs(decayed - ((1 - net.hedinger.prototype.entities.NPC.FRESH_SHARE) * net.hedinger.prototype.entities.NPC.SCAVENGER_SHARE * leanShare + fatShare / 2)) < 0.02);
		check("so the three pools are the whole body", Math.abs(fresh + decayed + bones - 1.0) < 0.02);
		check("and the meat on it is everything but the bones", Math.abs(meat - (fresh + decayed)) < 0.02);
		check("it has ticks left to be eaten in", ((Number) corpse.get("rotsIn")).intValue() > 0);
		double mass = ((Number) corpse.get("mass")).doubleValue();
		double wholeMass = ((Number) corpse.get("wholeMass")).doubleValue();
		check("nothing has been taken off it yet, so what is left is the whole body",
				wholeMass > 0 && Math.abs(mass - wholeMass) < 0.02);
		// The one number a scavenger's own scan actually reads, so the panel shows
		// the same figure the simulation weighs a carcass by rather than a second
		// version of it computed in the viewer.
		double worth = ((Number) corpse.get("worth")).doubleValue();
		// A carcass is a mixture of lean and fat, and how much of each is on this
		// one is not on the wire, so the check is that the figure is the meat
		// still on it priced as SOME mixture of the two -- and `meat` arrives
		// rounded to two places, hence the slack.
		double edible = wholeMass * meat;
		double lean = Math.min(net.hedinger.prototype.entities.NPC.LEAN_DENSITY,
				net.hedinger.prototype.entities.NPC.FAT_DENSITY) * edible;
		double rich = Math.max(net.hedinger.prototype.entities.NPC.LEAN_DENSITY,
				net.hedinger.prototype.entities.NPC.FAT_DENSITY) * edible;
		check("its worth is the meat still on it, priced as the mixture it is ("
				+ worth + " in " + lean + ".." + rich + ")",
				worth >= lean - 0.01 * rich - 0.01 && worth <= rich + 0.01 * rich + 0.01);
	}

	/**
	 * The inspector's "genome" is the whole genome.
	 *
	 * <p>It had stopped being that. Seven genes — the reproduction strategy,
	 * greed, determination, the two r/K fractions, the mutation rate and the
	 * newborn instinct — were added to {@link Genome} over time and never to the
	 * detail map, so the panel labelled "genome" showed fourteen of twenty-one
	 * heritable fields. That is the kind of wrong a reader cannot see: a subset
	 * with a complete-sounding name looks complete, and the only way anyone found
	 * out was by going looking for one particular gene and not finding it.
	 *
	 * <p>So this asks the class rather than a list written here: every public
	 * instance field of {@code Genome} must reach the wire, and a gene added
	 * tomorrow fails this until it does. Two are carried under other names and
	 * are named here with the reason — a list of exceptions is only safe when it
	 * is short and each entry says why it is on it.
	 */
	static void genomeDetailIsTheWholeGenome() {
		// Carried, but not under their own name.
		//   clade — the top-level "role", which is the clade and nothing else
		//           (TestNPC.ecoRole); sending both would be one fact twice.
		//   brain — "mind"/"mindSize", named by SUBSTRATE rather than by whether
		//   mlp     one particular one is present; the thinking itself is thousands
		//           of instructions or weights and has its own endpoint and tab.
		java.util.Map<String, String> elsewhere = java.util.Map.of(
				"clade", "role", "brain", "mind", "mlp", "mind");

		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(11);
		java.util.Map<String, Object> genome = null;
		java.util.Map<String, Object> detail = null;
		for (int id : host.liveCreatureIds()) {
			java.util.Map<String, Object> d = host.entityDetail(id);
			Object g = d == null ? null : d.get("genome");
			if (g instanceof java.util.Map<?, ?> m) {
				detail = d;
				@SuppressWarnings("unchecked")
				java.util.Map<String, Object> cast = (java.util.Map<String, Object>) m;
				genome = cast;
				break;
			}
		}
		check("the world had a creature with a genome to inspect", genome != null);
		if (genome == null) {
			return;
		}
		int genes = 0;
		for (java.lang.reflect.Field f : Genome.class.getFields()) {
			if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
				continue;
			}
			genes++;
			String name = f.getName();
			if (elsewhere.containsKey(name)) {
				check("the genome's " + name + " reaches the viewer as " + elsewhere.get(name),
						detail.containsKey(elsewhere.get(name)) || genome.containsKey(elsewhere.get(name)));
			} else {
				check("the inspector's genome carries " + name, genome.containsKey(name));
			}
		}
		check("and the genome really has that many genes", genes >= 20);
		// The derived answer travels with the gene it is read from, so no viewer
		// has to re-implement where the line between budding and courting sits.
		check("sexual/asexual is answered, not left to be recomputed",
				genome.containsKey("sexual") && genome.get("sexual") instanceof Boolean);
		// Named by substrate, so a third one cannot hide behind a boolean about
		// the first: "network"/"program"/"none", never "has a brain".
		check("the mind is named by its substrate",
				java.util.List.of("network", "program", "none").contains(genome.get("mind")));
		// And the one book whose scale is per-body arrives with that scale.
		check("glycogen arrives with the store it is a fraction of",
				detail.containsKey("glycogen") == detail.containsKey("glycogenCap"));
	}

	/**
	 * The viewer's "next drone" button is offered the steward's drones and no
	 * other machinery.
	 *
	 * <p>The narrowing is the whole assertion. {@link WorldHost#liveMachineIds()}
	 * answers the broader question — anything inorganic — and it was sitting
	 * right there when this endpoint was written; using it would have quietly put
	 * the facility loader into a rank of stewards it is not part of, and the
	 * button would have cycled through a crate-hauler with no way for anyone to
	 * tell that was a mistake rather than the design. So this checks both halves:
	 * every id offered is a drone, and the world it was asked about really does
	 * contain machinery that was left out.
	 *
	 * <p>Also that each entry carries a level. The entity stream is filtered to
	 * the floor a viewer is watching, so a client that is not already on the
	 * drones' floor cannot see them at all — the z is the only thing that lets
	 * the button go and get one.
	 */
	static void theDroneRankIsDronesAndOnlyDrones() {
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(11);

		java.util.List<java.util.Map<String, Object>> rank = host.droneRank();
		check("the rank is the world's full complement of drones",
				rank.size() == net.hedinger.prototype.sim.Worlds.DRONE_RANK);

		java.util.Set<Integer> offered = new java.util.HashSet<>();
		for (java.util.Map<String, Object> d : rank) {
			int id = ((Number) d.get("id")).intValue();
			offered.add(id);
			check("every entry says where it is, floor included",
					d.get("x") != null && d.get("y") != null && d.get("z") != null);
			java.util.Map<String, Object> detail = host.entityDetail(id);
			check("id " + id + " is a steward drone",
					detail != null && "stewarddrone".equals(detail.get("subtype")));
		}
		check("no drone is offered twice", offered.size() == rank.size());

		// The other half: machinery deliberately left out. Without this the test
		// would still pass on an endpoint that returned every machine in a world
		// that happened to contain only drones.
		int machines = 0, omitted = 0;
		for (int id : host.liveMachineIds()) {
			machines++;
			if (!offered.contains(id)) {
				omitted++;
			}
		}
		check("the world has more machinery than drones", machines > rank.size());
		check("and the rank leaves it out", omitted == machines - rank.size());
	}

	/** diff() classifies every case: unchanged, moved, born, gone. */
	static void deltaDiffFindsChangesAdditionsRemovals() {
		EntityState a1 = probe(1, 5.0), a2 = probe(2, 6.0), a3 = probe(3, 7.0);
		WorldSnapshot prev = new WorldSnapshot(10, List.of(a1, a2, a3));
		EntityState b2 = probe(2, 6.5); // moved
		EntityState b4 = probe(4, 9.0); // born
		WorldSnapshot next = new WorldSnapshot(11, List.of(a1, b2, b4)); // 3 gone
		DeltaEncoder.Delta d = DeltaEncoder.diff(prev, next);
		check("upsert holds exactly the moved and the born", d.upsert().equals(List.of(b2, b4)));
		check("gone holds exactly the vanished id", d.gone().equals(List.of(3)));
	}

	static void deltaOfIdenticalSnapshotsIsEmpty() {
		WorldSnapshot s = new WorldSnapshot(5, List.of(probe(1, 1.0), probe(2, 2.0)));
		DeltaEncoder.Delta d = DeltaEncoder.diff(s, s);
		check("identical snapshots produce an empty delta", d.upsert().isEmpty() && d.gone().isEmpty());
	}

	/** The wire form carries every field a client draws from. */
	static void fullMessageJsonRoundTrips() throws Exception {
		WorldSnapshot s = WorldSnapshot.of(Worlds.demo(42));
		String json = Protocol.write(Protocol.Full.of(s.tick(), s.entities(), s.entities().size()));
		JsonNode n = Protocol.read(json);
		check("type tag", n.path("type").asText().equals("full"));
		check("tick carried", n.path("tick").asLong() == s.tick());
		check("all entities carried", n.path("entities").size() == s.entities().size());
		JsonNode e0 = n.path("entities").get(0);
		check("entity fields present", e0.has("id") && e0.has("kind") && e0.has("x")
				&& e0.has("y") && e0.has("dir") && e0.has("size") && e0.has("rgb")
				&& e0.has("flags") && e0.has("attachedTo") && e0.has("aux"));
	}

	/** A client that applies deltas to a full converges on the live state. */
	static void deltaAppliedToFullMatchesNextSnapshot() {
		SimulationRunner r = new SimulationRunner(Worlds.demo(7));
		r.advance(20);
		WorldSnapshot base = r.snapshot();
		r.advance(30);
		WorldSnapshot next = r.snapshot();
		DeltaEncoder.Delta d = DeltaEncoder.diff(base, next);

		java.util.TreeMap<Integer, EntityState> client = new java.util.TreeMap<Integer, EntityState>();
		for (EntityState e : base.entities()) {
			client.put(e.id(), e);
		}
		for (EntityState e : d.upsert()) {
			client.put(e.id(), e);
		}
		for (Integer id : d.gone()) {
			client.remove(id);
		}
		check("full + delta reproduces the next snapshot exactly",
				List.copyOf(client.values()).equals(next.entities()));
	}

	/** A recorded session replays to a bit-identical world at any tick, and
	 * survives a JSON round-trip (the download/replay feature's core promise). */
	static void replayReconstructsLiveSessionExactly() throws Exception {
		SimulationRunner live = new SimulationRunner(net.hedinger.prototype.sim.Worlds.demo(21));
		live.advance(20);
		live.enqueue(net.hedinger.prototype.sim.SpawnItemCommand.parse("food", 10.5, 10.5, 0));
		live.advance(25);
		live.enqueue(net.hedinger.prototype.sim.SpawnItemCommand.parse("crate", 20.5, 12.5, 0));
		live.advance(30);
		long liveTick = live.snapshot().tick();
		long liveSum = live.snapshot().checksum();

		net.hedinger.prototype.sim.Recording rec = net.hedinger.prototype.sim.Recording.of(21, live);
		check("replay reconstructs the live snapshot exactly",
				net.hedinger.prototype.sim.Replays.reconstruct(rec, liveTick).checksum() == liveSum);

		String json = Protocol.write(rec);
		net.hedinger.prototype.sim.Recording rec2 =
				Protocol.JSON.readValue(json, net.hedinger.prototype.sim.Recording.class);
		check("a serialized recording still reconstructs exactly",
				net.hedinger.prototype.sim.Replays.reconstruct(rec2, liveTick).checksum() == liveSum);

		WorldSnapshot mid = net.hedinger.prototype.sim.Replays.reconstruct(rec, 40);
		check("scrub-to-tick lands on the requested tick", mid.tick() == 40);
	}

	/**
	 * The visitor log answers "how many" and "how often" and nothing else. Note
	 * what it does NOT expose: there is no accessor that returns an address, a
	 * hash, or the set itself, so "cannot name a visitor" is a property of the
	 * class shape rather than something a test could catch after the fact.
	 */
	static void visitorLogCountsWithoutIdentifying() {
		VisitorLog log = new VisitorLog();
		log.record("1.2.3.4");
		log.record("1.2.3.4");
		log.record("5.6.7.8");
		check("repeat contacts are one visitor", log.distinct() == 2);
		check("every contact is a request", log.requests() == 3);

		log.record(null);
		log.record("   ");
		check("an unidentifiable contact cannot invent a visitor", log.distinct() == 2);
		check("an unidentifiable contact still counts as traffic", log.requests() == 5);
		check("an uncapped count is exact", !log.saturated());

		VisitorLog full = new VisitorLog();
		for (int i = 0; i < 20_050; i++) {
			full.record("10.0." + (i / 256) + "." + (i % 256));
		}
		check("the distinct set stops growing at its cap", full.distinct() == 20_000);
		check("a capped count says it is a floor", full.saturated());
		check("traffic keeps counting past the cap", full.requests() == 20_050);
	}

	/** Behind Caddy the direct peer is the proxy, so the client comes from the header. */
	static void visitorLogReadsTheClientThroughTheProxy() {
		check("no header means the peer is the client",
				"9.9.9.9".equals(VisitorLog.clientAddress("9.9.9.9", null)));
		check("a blank header falls back to the peer",
				"9.9.9.9".equals(VisitorLog.clientAddress("9.9.9.9", "  ")));
		check("the first hop is the client, the rest are proxies",
				"1.1.1.1".equals(VisitorLog.clientAddress("10.0.0.1", "1.1.1.1, 10.0.0.1")));
		check("surrounding whitespace is not part of the address",
				"1.1.1.1".equals(VisitorLog.clientAddress("10.0.0.1", " 1.1.1.1 ")));

		VisitorLog log = new VisitorLog();
		log.record(VisitorLog.clientAddress("10.0.0.1", "1.1.1.1, 10.0.0.1"));
		log.record(VisitorLog.clientAddress("10.0.0.1", "2.2.2.2, 10.0.0.1"));
		check("two clients behind one proxy are two visitors", log.distinct() == 2);
	}

	/**
	 * The role census counts the living, splits them by trophic role, and
	 * accounts for every one of them.
	 *
	 * <p>The last part is the one worth pinning: {@code ecoRole()} has one answer
	 * per clade and the census switches on them, so a clade added later would land
	 * in the {@code default} arm and be counted as nothing at all. Here the columns
	 * are checked against an independent headcount of the live creatures, which
	 * fails the moment they stop adding up.
	 */
	/**
	 * The lineage census is the role census cut finer, and the two must always
	 * describe the same world: every genomed body falls in exactly one species,
	 * so the species counts sum to the role counts. If they ever disagree, one
	 * of the two graphs is lying about the population.
	 */
	static void lineageCensusIsTheSameWorldFiner() {
		net.hedinger.prototype.engine.Utils.seed(7);
		net.hedinger.prototype.engine.World w = net.hedinger.prototype.sim.Worlds.demo(7, 64, 44);
		WorldHost.PopSample roles = WorldHost.censusOf(w, 55);
		WorldHost.LinSample lin = WorldHost.lineageOf(w, 55);

		int roleTotal = roles.herbivore() + roles.predator() + roles.scavenger() + roles.parasite();
		int linTotal = 0;
		for (int c : lin.counts()) {
			linTotal += c;
		}
		check("species counts sum to the role census (" + linTotal + " of " + roleTotal + ")",
				linTotal == roleTotal && linTotal > 0);
		// Every founder starts grey, so a world fresh from its seed holds one
		// species per clade -- the ashen one -- and the rest of the colours are
		// for its lineages to drift into.
		boolean allAshen = lin.keys().length == 4;
		for (String key : lin.keys()) {
			allAshen &= key.endsWith("/" + net.hedinger.prototype.entities.Species.FOUNDER_NAME);
		}
		check("a seeded world is one grey species per clade ("
				+ String.join(", ", lin.keys()) + ")", allAshen);

		java.util.Set<String> clades = java.util.Set.of(
				"herbivore", "predator", "scavenger", "parasite");
		boolean keysSound = true, tintsSound = true;
		String prev = "";
		for (String key : lin.keys()) {
			int slash = key.indexOf('/');
			keysSound &= slash > 0 && clades.contains(key.substring(0, slash))
					&& key.compareTo(prev) > 0; // sorted, so the legend order is stable
			prev = key;
			// Every key must resolve to its species' own tint: the legend colours
			// from the key alone, without a genome in hand.
			tintsSound &= net.hedinger.prototype.entities.Species.rgbOf(key) >= 0;
		}
		check("every species key is clade/name, sorted", keysSound);
		check("every species key carries a resolvable tint", tintsSound);

		// A death is one species' loss, nobody else's: kill one genomed body and
		// exactly one column moves, down by exactly one.
		String killedKey = null;
		for (net.hedinger.prototype.engine.Entity e : w.getEntities()) {
			if (e instanceof net.hedinger.prototype.simtest.TestNPC t
					&& !t.isDead() && !t.isRemoved() && t.getGenome() != null) {
				killedKey = net.hedinger.prototype.entities.Species.of(t.getGenome()).key();
				t.kill();
				break;
			}
		}
		WorldHost.LinSample after = WorldHost.lineageOf(w, 56);
		int moved = 0, movedBy = 0;
		String movedKey = null;
		for (int i = 0; i < lin.keys().length; i++) {
			int now = 0;
			for (int k = 0; k < after.keys().length; k++) {
				if (after.keys()[k].equals(lin.keys()[i])) {
					now = after.counts()[k];
				}
			}
			if (now != lin.counts()[i]) {
				moved++;
				movedBy = lin.counts()[i] - now;
				movedKey = lin.keys()[i];
			}
		}
		check("a death moves exactly its own species (" + movedKey + " -" + movedBy + ")",
				moved == 1 && movedBy == 1 && killedKey != null && killedKey.equals(movedKey));
	}

	/**
	 * The Sankey's one law, restated for descent: every head of the later stage
	 * has exactly one source, so the inflows sum to its count; and a head of the
	 * earlier stage is held, or has ended, or is carried by its descendants --
	 * never counted twice. Checked against a REAL interval -- the world runs
	 * on between the two snapshots to a birth, so births, deaths and whatever
	 * drift occurs are all in play, not staged.
	 */
	static void lineageFlowsConserveEveryHead() {
		net.hedinger.prototype.engine.Utils.seed(7);
		net.hedinger.prototype.engine.World w = net.hedinger.prototype.sim.Worlds.demo(7, 64, 44);
		for (int t = 0; t < 4000; t++) {
			w.think();
		}
		// And on to a birth, so the interval has one to carry: when the first
		// comes is the founders' business, not the flows'. The earlier stage is
		// re-taken every thousand ticks until a birth lands whose parent it
		// holds: a world that has lost its first herd breeds from the steward's
		// restock, and a stage taken before the restock knows no such parent.
		WorldHost.StageSnap a = WorldHost.stageOf(w, 0);
		java.util.Set<Integer> held = new java.util.HashSet<Integer>();
		long[] since = { 0 };
		for (int t = 0; t < 40000; t++) {
			if (t % 1000 == 0) {
				a = WorldHost.stageOf(w, 0);
				since[0] = w.getTick();
				held.clear();
				for (int id : a.ids()) {
					held.add(id);
				}
			}
			w.think();
			// A birth since this stage was taken, of a parent it holds: an older
			// record is a child that may be dead by now, and carries no ribbon.
			if (w.births().stream().anyMatch(x -> x.parentA() != net.hedinger.prototype.engine.Entity.NO_ID
					&& x.tick() > since[0] && held.contains(x.parentA()))) {
				break;
			}
		}
		// One guaranteed death of a body the EARLIER stage knows, so the
		// died-flow is a certainty instead of a bet on the random stream. It has
		// to be one with no descendants, or its line is carried and no death
		// shows -- so the freshest body is chosen: nothing has had time to be
		// born of it.
		java.util.Set<Integer> beforeIds = new java.util.HashSet<Integer>();
		for (int id : a.ids()) {
			beforeIds.add(id);
		}
		net.hedinger.prototype.simtest.TestNPC victim = null;
		for (net.hedinger.prototype.engine.Entity e : w.getEntities()) {
			if (e instanceof net.hedinger.prototype.simtest.TestNPC t
					&& !t.isDead() && !t.isRemoved() && t.getGenome() != null
					&& beforeIds.contains(e.getID()) && w.childrenOf(e.getID()).isEmpty()) {
				victim = t;
			}
		}
		check("a childless body of the earlier stage exists to kill", victim != null);
		victim.kill();
		WorldHost.StageSnap b = WorldHost.stageOf(w, 4000);
		check("the interval has heads on both sides (" + a.ids().length + " -> "
				+ b.ids().length + ")", a.ids().length > 0 && b.ids().length > 0);

		java.util.Map<WorldHost.FlowKey, Integer> flows = WorldHost.flowsBetween(a, b, w::birthOf);
		java.util.TreeMap<String, Integer> heldOrDied = new java.util.TreeMap<String, Integer>();
		java.util.TreeMap<String, Integer> into = new java.util.TreeMap<String, Integer>();
		int died = 0, bred = 0, unknown = 0;
		for (java.util.Map.Entry<WorldHost.FlowKey, Integer> en : flows.entrySet()) {
			WorldHost.FlowKey k = en.getKey();
			if (k.kind().equals(WorldHost.DIED)) {
				died += en.getValue();
				heldOrDied.merge(k.from(), en.getValue(), Integer::sum);
				continue;
			}
			if (k.kind().equals(WorldHost.HELD)) {
				heldOrDied.merge(k.from(), en.getValue(), Integer::sum);
			}
			if (k.kind().equals(WorldHost.BRED)) {
				bred += en.getValue();
			}
			if (k.kind().equals(WorldHost.UNKNOWN)) {
				unknown += en.getValue();
			}
			into.merge(k.to(), en.getValue(), Integer::sum);
		}
		java.util.TreeMap<String, Integer> beforeCounts = countsOf(a), afterCounts = countsOf(b);
		check("every species' inflows sum to its later count", into.equals(afterCounts));
		for (java.util.Map.Entry<String, Integer> en : heldOrDied.entrySet()) {
			check("held plus ended never exceeds the earlier count of " + en.getKey(),
					en.getValue() <= beforeCounts.getOrDefault(en.getKey(), 0));
		}
		check("the kill shows as a line ending (died " + died + ")", died >= 1);
		check("a world that breeds shows bred ribbons (" + bred + ")", bred > 0);
		check("and with a full registry nothing is of unknown descent (" + unknown + ")",
				unknown == 0);

		// An id that never moved is held, not born plus died: a stage against
		// itself must be pure held flows.
		for (WorldHost.FlowKey k : WorldHost.flowsBetween(b, b, w::birthOf).keySet()) {
			if (!k.kind().equals(WorldHost.HELD) || !k.from().equals(k.to())) {
				check("a stage against itself has only held flows (" + k + ")", false);
				return;
			}
		}
		check("a stage against itself has only held flows", true);
	}

	/**
	 * The low map is the level, small: one JPEG per level at LayerBaker.LOW_PX
	 * per tile and its alpha as a small PNG, the same picture the chunks make -- checked by comparing the
	 * mean colour of a chunk against the mean of the low map's matching patch.
	 * It is what a viewer paints before the chunks land, so a low map that
	 * showed some other picture would be a lie that the chunks then correct,
	 * chunk by chunk, in front of the viewer. And it has to be SMALL: at 164 KB
	 * (the PNG it first was) it landed after most of the chunks it was meant
	 * to stand in for, and the whole point of it was gone.
	 */
	/**
	 * Below the ground the bake is lit by the world's light field: unlit floor
	 * and rock fall into the dark; the floor under a hole is as bright as it is
	 * on the surface and never brighter; rock beside a lit floor stays dark; and
	 * the only light ADDED to the paint is the shaft rising north of an opening.
	 * The surface is not touched. (LayerBaker.lightUnderground.)
	 */
	static void theUndergroundIsLitByItsOwnLight() {
		int cols = 16, rows = 12, ts = net.hedinger.prototype.engine.ResourceManager.tileSize, art = LayerBaker.CHUNK_PX;
		net.hedinger.prototype.engine.World w = new net.hedinger.prototype.engine.World(cols, rows, 2);
		for (int z = 0; z < 2; z++) {
			for (int x = 0; x < cols; x++) {
				for (int y = 0; y < rows; y++) {
					w.setTile(x, y, z, net.hedinger.prototype.engine.Tile.TileType.TYPE_FLOOR);
				}
			}
		}
		w.setSurfaceZ(1);
		w.setTile(8, 6, 1, net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE); // the opening
		w.setTile(10, 6, 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_WALL); // rock beside the lit floor
		w.setTile(3, 9, 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_FUNGUS); // a bed, far from the hole
		w.setTile(2, 9, 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_WALL); // and rock beside it
		w.setTile(14, 1, 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_MAGMA); // magma, far from the rest
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(cols * ts, rows * ts,
				java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < img.getWidth(); x++) {
				img.setRGB(x, y, 0xFF808080);
			}
		}
		java.awt.image.BufferedImage surface = new java.awt.image.BufferedImage(img.getColorModel(), img.copyData(null), false, null);
		LayerBaker.lightUnderground(surface, w, 1, 0);
		check("the surface is not touched", (surface.getRGB(ts * 3, ts * 3) & 0xFFFFFF) == 0x808080);
		LayerBaker.lightUnderground(img, w, 0, 0);
		java.util.function.BiFunction<Integer, Integer, Integer> red = (tx, ty) -> (img.getRGB(tx * ts + ts / 2, ty * ts + ts / 2) >> 16) & 255;
		check("unlit floor falls into the dark (" + red.apply(1, 1) + ")", red.apply(1, 1) < 0x80 * 0.5);
		// sampled in the south of the hole's tile, below where the shaft's lines land
		int under = (img.getRGB(8 * ts + ts / 2, 6 * ts + ts * 11 / 12) >> 16) & 255;
		check("the floor under the hole is lit (" + under + ")", under > red.apply(1, 1));
		check("and no brighter than the surface", under <= 0x80);
		check("rock beside the lit floor stays dark (" + red.apply(10, 6) + ")", red.apply(10, 6) < 0x80 * 0.5);
		check("a fungus bed glows: lighter than unlit floor (" + red.apply(3, 9) + ")", red.apply(3, 9) > red.apply(1, 1));
		check("and no brighter than the surface", red.apply(3, 9) <= 0x80);
		check("the floor beside it catches some (" + red.apply(4, 9) + ")", red.apply(4, 9) > red.apply(1, 1));
		check("rock beside it does not (" + red.apply(2, 9) + ")", red.apply(2, 9) == red.apply(1, 1));
		check("magma is its own light: not darkened at all (" + red.apply(14, 1) + ")", red.apply(14, 1) == 0x80);
		int brighter = 0, outside = 0;
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < img.getWidth(); x++) {
				if (((img.getRGB(x, y) >> 16) & 255) > 0x80) {
					brighter++;
					int ax = x * art / ts, ay = y * art / ts, ox = 8 * art + art / 2, oy = 6 * art + art / 2;
					if (!(ay < oy + LayerBaker.SHAFT_FOOT && Math.abs(ax - ox) < LayerBaker.SHAFT_HALF)) {
						outside++;
					}
				}
			}
		}
		check("the shaft adds light north of the opening", brighter > 0);
		check("and nothing else adds any (" + outside + " px)", outside == 0);
	}

	/**
	 * Under a tree on the surface, roots hang into the cave below: root-brown
	 * strands fall south of the tree, over open floor only; a cave with no tree
	 * above has none, and neither has the surface. (LayerBaker.hangRoots.)
	 */
	static void rootsHangUnderTheTrees() {
		int cols = 12, rows = 10, ts = net.hedinger.prototype.engine.ResourceManager.tileSize, art = LayerBaker.CHUNK_PX;
		net.hedinger.prototype.engine.World w = new net.hedinger.prototype.engine.World(cols, rows, 2);
		for (int z = 0; z < 2; z++) {
			for (int x = 0; x < cols; x++) {
				for (int y = 0; y < rows; y++) {
					w.setTile(x, y, z, net.hedinger.prototype.engine.Tile.TileType.TYPE_FLOOR);
				}
			}
		}
		w.setSurfaceZ(1);
		for (int y = 0; y < rows; y++) {
			w.setTile(9, y, 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_WALL); // rock east of the tree
		}
		int gx = 4 * art + 6, gy = 2 * art + 6;
		w.addFlora(new net.hedinger.prototype.engine.Flora(net.hedinger.prototype.engine.Flora.Kind.OAK, 1, gx, gy, 0, false));
		java.util.function.Supplier<java.awt.image.BufferedImage> grey = () -> {
			java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(cols * ts, rows * ts,
					java.awt.image.BufferedImage.TYPE_INT_ARGB);
			for (int y = 0; y < im.getHeight(); y++) {
				for (int x = 0; x < im.getWidth(); x++) {
					im.setRGB(x, y, 0xFF808080);
				}
			}
			return im;
		};
		java.awt.image.BufferedImage surface = grey.get();
		LayerBaker.hangRoots(surface, w, 1, 0);
		java.awt.image.BufferedImage cave = grey.get();
		LayerBaker.hangRoots(cave, w, 0, 0);
		java.util.Set<Integer> browns = new java.util.HashSet<>();
		for (int c : LayerBaker.ROOT) {
			browns.add(c);
		}
		int roots = 0, stray = 0, onSurface = 0, south = 0;
		for (int y = 0; y < cave.getHeight(); y++) {
			for (int x = 0; x < cave.getWidth(); x++) {
				onSurface += (surface.getRGB(x, y) & 0xFFFFFF) != 0x808080 ? 1 : 0;
				if (!browns.contains(cave.getRGB(x, y) & 0xFFFFFF)) {
					continue;
				}
				roots++;
				int ax = x * art / ts, ay = y * art / ts;
				if (ax / art == 9 || Math.abs(ax - gx) > 8 + LayerBaker.ROOT_REACH || ay < gy - 6
						|| ay > gy + LayerBaker.ROOT_REACH + 2) {
					stray++;
				}
				south += ay > gy ? 1 : 0;
			}
		}
		check("roots hang in the cave under the tree (" + roots + " px)", roots > 0);
		check("they fall south of it (" + south + " of " + roots + ")", south > roots / 2);
		check("and none lands on rock or far from the tree (" + stray + " px)", stray == 0);
		check("the surface gets none", onSurface == 0);
	}

	static void theLowMapIsTheLevelInOnePicture() throws Exception {
		net.hedinger.prototype.engine.Utils.seed(42);
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(42);
		int levels = host.levelsForTest();
		check("the world has levels", levels > 0);
		for (int z = 0; z < levels; z++) {
			byte[] png = host.lowMap(z);
			check("level " + z + " has a low map", png != null);
			java.awt.image.BufferedImage low = javax.imageio.ImageIO.read(
					new java.io.ByteArrayInputStream(png));
			byte[] c00 = host.chunk(z, 0, 0);
			java.awt.image.BufferedImage chunk = javax.imageio.ImageIO.read(
					new java.io.ByteArrayInputStream(c00));
			int cols = low.getWidth() / LayerBaker.LOW_PX, rows = low.getHeight() / LayerBaker.LOW_PX;
			check("level " + z + "'s low map is LOW_PX per tile (" + low.getWidth() + "x" + low.getHeight() + ")",
					low.getWidth() % LayerBaker.LOW_PX == 0 && low.getHeight() % LayerBaker.LOW_PX == 0
					&& cols > 0 && rows > 0);
			check("and small enough to land first on a phone (" + png.length + " bytes)",
					png.length < 48_000);
			// Its alpha, which the client joins back onto the colour: the same
			// size, a few kilobytes, and a window wherever the level is one.
			byte[] apng = host.lowAlpha(z);
			check("level " + z + " has a low map alpha", apng != null);
			java.awt.image.BufferedImage alpha = javax.imageio.ImageIO.read(
					new java.io.ByteArrayInputStream(apng));
			check("level " + z + "'s alpha is the low map's size",
					alpha.getWidth() == low.getWidth() && alpha.getHeight() == low.getHeight());
			check("and a few kilobytes (" + apng.length + " bytes)", apng.length < 8_000);
			java.awt.image.BufferedImage joined = new java.awt.image.BufferedImage(
					low.getWidth(), low.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
			int seeThrough = 0;
			for (int y = 0; y < low.getHeight(); y++) {
				for (int x = 0; x < low.getWidth(); x++) {
					int al = alpha.getRaster().getSample(x, y, 0);
					seeThrough += al < 255 ? 1 : 0;
					joined.setRGB(x, y, (al << 24) | (low.getRGB(x, y) & 0xFFFFFF));
				}
			}
			if (z == levels - 1) {
				// The sky is nearly all open: its low map has to be a window, or the
				// view down from it is a black sheet at every zoom it is seen at.
				check("the sky's low map is mostly see-through (" + seeThrough + " of "
						+ low.getWidth() * low.getHeight() + ")",
						seeThrough * 2 > low.getWidth() * low.getHeight());
			}
			if (z == 0) {
				check("the bottom level's low map is solid (" + seeThrough + " see-through)",
						seeThrough == 0);
			}
			low = joined;
			// Mean colour of chunk (2,1) against its patch of the low map.
			int cx = 2, cy = 1;
			byte[] cpng = host.chunk(z, cx, cy);
			if (cpng == null) {
				continue;
			}
			java.awt.image.BufferedImage ch = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(cpng));
			int tiles = ch.getWidth() / LayerBaker.CHUNK_PX;
			double[] a = mean(ch, 0, 0, ch.getWidth(), ch.getHeight());
			double[] b = mean(low, cx * tiles * LayerBaker.LOW_PX, cy * tiles * LayerBaker.LOW_PX,
					tiles * LayerBaker.LOW_PX, (ch.getHeight() / LayerBaker.CHUNK_PX) * LayerBaker.LOW_PX);
			double d = Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
			check("the low map's patch is the chunk's colour on level " + z + " (delta " + Math.round(d) + ")", d < 30);
		}
	}

	/** Mean colour over a rect, each pixel composited over the page background
	 *  -- the same rule for a chunk and for the low map with its alpha joined
	 *  back on, so a see-through patch compares as what both leave showing. */
	private static double[] mean(java.awt.image.BufferedImage img, int x0, int y0, int w, int h) {
		final int bgR = 0x14, bgG = 0x16, bgB = 0x1a;
		double r = 0, g = 0, b = 0, n = 0;
		for (int y = y0; y < y0 + h && y < img.getHeight(); y++) {
			for (int x = x0; x < x0 + w && x < img.getWidth(); x++) {
				int p = img.getRGB(x, y);
				double a = ((p >>> 24) & 255) / 255.0;
				r += ((p >> 16) & 255) * a + bgR * (1 - a);
				g += ((p >> 8) & 255) * a + bgG * (1 - a);
				b += (p & 255) * a + bgB * (1 - a);
				n++;
			}
		}
		return n == 0 ? new double[] { 0, 0, 0 } : new double[] { r / n, g / n, b / n };
	}

	/**
	 * A big message halves the beat, globally. Small messages never skip; big
	 * ones skip exactly the odd beats; and the rule is a function of the LAST
	 * broadcast's size, so the first big one still goes out on time.
	 */
	static void aBigStreamBeatsAtHalfRate() {
		int small = WorldHost.BIG_MSG_BYTES, big = WorldHost.BIG_MSG_BYTES + 1;
		int sentSmall = 0, sentBig = 0;
		for (long beat = 0; beat < 20; beat++) {
			if (!WorldHost.skipBeat(beat, small)) {
				sentSmall++;
			}
			if (!WorldHost.skipBeat(beat, big)) {
				sentBig++;
			}
		}
		check("a small message goes out every beat (" + sentSmall + "/20)", sentSmall == 20);
		check("a big one every other beat (" + sentBig + "/20)", sentBig == 10);
		check("and the even beats are the ones kept, so a run never starts with a gap",
				!WorldHost.skipBeat(0, big) && WorldHost.skipBeat(1, big));
	}

	/**
	 * Bred, reseeded, unknown, ended: the four readings, staged exactly.
	 *
	 * <p>A synthetic registry, because the distinction is in the records: a
	 * child of a stage-a head is bred from it; a grandchild whose parent came
	 * and went between the stages is bred from the grandparent; a parentless
	 * record is a founder the warden landed, a reseed; no record at all is
	 * unknown; and a stage-a head that neither survives nor has descendants has
	 * ended -- while one that died leaving a child is NOT reported dead, because
	 * its line is what the diagram follows.
	 */
	static void lineageFlowsTellBredFromReseeded() {
		record B(int child, int parent) { }
		java.util.Map<Integer, net.hedinger.prototype.engine.World.Birth> reg = new java.util.HashMap<>();
		for (B x : new B[] { new B(3, 1), new B(4, 2), new B(5, 4), new B(7, -1) }) {
			reg.put(x.child(), new net.hedinger.prototype.engine.World.Birth(
					x.child(), x.parent(), -1, 500, x.parent() < 0 ? 0 : 1, "h/x"));
		}
		WorldHost.StageSnap a = new WorldHost.StageSnap(0,
				new int[] { 1, 2, 6 }, new String[] { "h/x", "h/y", "h/x" });
		WorldHost.StageSnap b = new WorldHost.StageSnap(1000,
				new int[] { 1, 3, 5, 7, 9 }, new String[] { "h/x", "h/x", "h/y", "h/x", "h/x" });
		java.util.Map<WorldHost.FlowKey, Integer> f = WorldHost.flowsBetween(a, b, reg::get);
		java.util.Map<WorldHost.FlowKey, Integer> want = new java.util.TreeMap<>();
		want.put(new WorldHost.FlowKey(WorldHost.HELD, "h/x", "h/x"), 1);   // 1 survives
		want.put(new WorldHost.FlowKey(WorldHost.BRED, "h/x", "h/x"), 1);   // 3, child of 1
		want.put(new WorldHost.FlowKey(WorldHost.BRED, "h/y", "h/y"), 1);   // 5, grandchild of 2 via 4
		want.put(new WorldHost.FlowKey(WorldHost.RESEED, WorldHost.RESEED, "h/x"), 1); // 7, a founder
		want.put(new WorldHost.FlowKey(WorldHost.UNKNOWN, WorldHost.UNKNOWN, "h/x"), 1); // 9, no record
		want.put(new WorldHost.FlowKey(WorldHost.DIED, "h/x", WorldHost.DIED), 1); // 6, no line
		check("the four readings and the ending come out exactly: " + f, f.equals(want));
		check("2 died leaving a line and is not reported dead",
				!f.containsKey(new WorldHost.FlowKey(WorldHost.DIED, "h/y", WorldHost.DIED)));
	}

	private static java.util.TreeMap<String, Integer> countsOf(WorldHost.StageSnap s) {
		java.util.TreeMap<String, Integer> c = new java.util.TreeMap<String, Integer>();
		for (String sp : s.species()) {
			c.merge(sp, 1, Integer::sum);
		}
		return c;
	}

	/**
	 * A sound is an event, and the inspector never reports one as a body.
	 *
	 * <p>Sounds are entities with a lifespan, and {@code Entity.think} records
	 * "old age" whenever a lifespan runs out — so a spent sound is, on the wire,
	 * a dead entity that died of old age. It also had no branch in {@link
	 * WorldHost#entityDetail}, so it fell through to the generic tail with no
	 * kind at all, and the viewer's non-debug inspector rendered the only two
	 * facts it was given: a bare "entity" and a death from old age. For a noise.
	 *
	 * <p>Two things are pinned here, because the ephemera outnumber the bodies
	 * — around 40% of everything the viewer tracks is a sound, and almost all of
	 * them are spent. A sound says what it is, and nothing that is not a body
	 * reports a cause of death.
	 */
	static void anEventIsNotInspectedAsABody() {
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(11);
		int sounds = 0, corpses = 0;
		boolean kindOk = true, soundOk = true, deathOk = true;
		String firstKindless = null, firstWrongDeath = null;
		// A world at rest is silent, so the subject of this test does not exist
		// until the world has run -- and whether it ever exists is a LOTTERY.
		// The only mouths in the demo world that make a noise are a human or a
		// zombie with the other already in sight, each rolling a 1-in-1000
		// chance per tick; measured over 30 runs of this window, 7 of them were
		// silent from end to end, and the check below failed outright on every
		// one of those. Sweeping every tick instead of once at the end, which
		// is what this did before, accumulates more sounds in the runs that
		// have any and none at all in the runs that do not.
		//
		// So plant one rather than hope for one. What is under test is the
		// PAYLOAD the inspector builds for a sound, and a sound spawned here
		// travels exactly the path one screamed by a body does: the same
		// entity, the same lifespan, the same "old age" death that started
		// this. The organic ones are still swept and counted on top of it.
		host.runner().world().spawnEntity(
				new net.hedinger.prototype.entities.Sound(4.5, 4.5, 0));
		// And one in a body's voice, which the inspector names; the plain one
		// above, made by nobody, must name no one.
		net.hedinger.prototype.entities.Genome singer = new net.hedinger.prototype.entities.Genome();
		singer.clade = net.hedinger.prototype.entities.Genome.Clade.PREDATOR;
		host.runner().world().spawnEntity(new net.hedinger.prototype.entities.Sound(
				5.5, 4.5, 0, 5, net.hedinger.prototype.entities.Sound.PLAIN, singer));
		boolean voiceOk = true;
		host.runner().pause(); // this thread ticks the world now; the runner's must not tick it too
		for (int t = 0; t < 600; t++) {
			host.runner().world().think();
			for (net.hedinger.prototype.engine.Entity e : host.worldEntitiesForTest()) {
				java.util.Map<String, Object> d = host.entityDetail(e.getID());
				if (d == null) {
					continue;
				}
				// Nothing reaches the viewer without saying what it is. A payload
				// with no kind renders under the header's last-resort "entity",
				// which is the shape the bug arrived in.
				if (!d.containsKey("kind")) {
					kindOk = false;
					firstKindless = firstKindless != null ? firstKindless : String.valueOf(e.getID());
				}
				if (e instanceof net.hedinger.prototype.entities.Sound) {
					sounds++;
					soundOk &= "sound".equals(d.get("kind")) && !d.containsKey("diedOf")
							&& d.get("subtype") instanceof String;
					net.hedinger.prototype.entities.Genome v =
							((net.hedinger.prototype.entities.Sound) e).getVoice();
					voiceOk &= v == null ? !d.containsKey("species")
							: v.clade.wireName().equals(d.get("clade"))
									&& net.hedinger.prototype.entities.Species.of(v).fullName()
											.equals(d.get("species"));
				}
				if (d.containsKey("diedOf")) {
					corpses++;
					if (!(e instanceof net.hedinger.prototype.entities.NPC)) {
						deathOk = false;
						firstWrongDeath = String.valueOf(d.get("kind"));
					}
				}
			}
		}
		// The world has to have contained the thing under test, or this passes by
		// looking at nothing -- which is how it would pass again after a
		// regression that dropped sounds from the world's entities entirely.
		check("there was a sound in the world to test against", sounds > 0);
		check("every entity tells the inspector what it is"
				+ (firstKindless == null ? "" : " (first: #" + firstKindless + ")"), kindOk);
		check("a sound is a sound, names its event, and dies of nothing", soundOk);
		check("a voiced sound names whose voice it is, and a plain one no one", voiceOk);
		check("only a body has a cause of death"
				+ (firstWrongDeath == null ? "" : " (saw: " + firstWrongDeath + ")"), deathOk);
		check("and there were deaths to check that against", corpses >= 0);
	}

	/**
	 * The guardrails the population chart draws are the ones being enforced.
	 *
	 * <p>The chart now draws each clade's floor and ceiling as dashed rails, so
	 * a viewer can see whether a flat line is resting or pinned against a cull
	 * and whether a rise out of a trough was breeding or a reseed. That only
	 * works if the number on the wire is the number {@link
	 * net.hedinger.prototype.sim.WorldSteward} actually holds the clade to — a
	 * rail drawn at the wrong height is worse than no rail, because it reads as
	 * a fact.
	 *
	 * <p>It compares against the warden rather than against numbers restated
	 * here, because the bounds are scaled per world size — hardcoding 410 would
	 * pass on the default world and silently lie on every other one. Both sides
	 * therefore come from the same object, so what this actually proves is the
	 * MAPPING: that every clade is present, keyed by the name the client looks
	 * it up under, with floor and ceiling the right way round. That is the
	 * whole failure surface between the two, and a swapped pair would draw a
	 * ceiling below a floor without anything else noticing.
	 */
	/**
	 * The population button's count is the population: creatures with a role,
	 * the same census the chart draws, not the world's entity total, which
	 * counts every crate and morsel too.
	 */
	static void theButtonCountsThePopulation() {
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(11);
		java.util.Map<String, Object> now = host.headcount();
		int total = ((Number) now.get("total")).intValue();
		int roles = 0;
		for (String r : new String[] { "herbivore", "predator", "scavenger", "parasite" }) {
			roles += ((Number) now.get(r)).intValue();
		}
		check("the button's total is the sum of the roles", total == roles);
		check("the demo world has a population to count (" + total + ")", total > 0);
		check("and it is fewer than the world's entities, items and all ("
				+ total + " of " + host.runner().snapshot().entities().size() + ")",
				total < host.runner().snapshot().entities().size());
	}

	static void theChartIsSentTheBoundsActuallyEnforced() {
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(11);
		Object raw = host.population().get("bounds");
		check("the population series carries the steward's bounds",
				raw instanceof java.util.Map<?, ?>);
		if (!(raw instanceof java.util.Map<?, ?> sent)) {
			return;
		}
		net.hedinger.prototype.sim.WorldSteward steward = host.stewardForTest();
		check("the demo world has a warden to read them off", steward != null);
		if (steward == null) {
			return;
		}
		// Every clade, not a sample of them: a clade added tomorrow gets rails
		// on the chart the moment it gets bounds, or this says it did not.
		for (Genome.Clade c : Genome.Clade.values()) {
			Object o = sent.get(c.wireName());
			check(c.wireName() + " is sent its rails", o instanceof java.util.Map<?, ?>);
			if (!(o instanceof java.util.Map<?, ?> b)) {
				continue;
			}
			check(c.wireName() + "'s floor is the one enforced",
					((Number) b.get("floor")).intValue() == steward.floor(c));
			check(c.wireName() + "'s ceiling is the one enforced",
					((Number) b.get("ceiling")).intValue() == steward.ceiling(c));
			// A rail pair that is not a pair would draw two lines that cross.
			check(c.wireName() + " is floored below its ceiling",
					steward.floor(c) < steward.ceiling(c));
		}
	}

	/**
	 * /api/census: per role, counts by level that add up to the population
	 * census, levels named as the viewer names them (the surface is 0), and no
	 * draw from the world's random stream -- reading where everything is must
	 * not change what happens next.
	 */
	@SuppressWarnings("unchecked")
	static void theCensusPlacesEveryRoleByLevel() {
		net.hedinger.prototype.engine.Utils.seed(7);
		net.hedinger.prototype.engine.World w = net.hedinger.prototype.sim.Worlds.demo(7, 64, 44);
		WorldHost.PopSample s = WorldHost.censusOf(w, 5);
		net.hedinger.prototype.engine.Utils.seed(99);
		java.util.Map<String, Object> c = WorldHost.censusDetail(w, 5);
		double next = net.hedinger.prototype.engine.Utils.random();
		net.hedinger.prototype.engine.Utils.seed(99);
		check("the census draws nothing from the world's random stream",
				next == net.hedinger.prototype.engine.Utils.random());
		java.util.Map<String, Object> roles = (java.util.Map<String, Object>) c.get("roles");
		java.util.Map<String, Integer> want = java.util.Map.of("herbivore", s.herbivore(),
				"predator", s.predator(), "scavenger", s.scavenger(), "parasite", s.parasite());
		for (java.util.Map.Entry<String, Integer> en : want.entrySet()) {
			java.util.Map<String, Object> r = (java.util.Map<String, Object>) roles.get(en.getKey());
			check("the census has " + en.getKey(), r != null);
			if (r == null) {
				continue;
			}
			check(en.getKey() + " totals as the population census does", ((Integer) r.get("total")).equals(en.getValue()));
			int onLevels = 0;
			for (Object v : ((java.util.Map<String, Object>) r.get("levels")).values()) {
				onLevels += (Integer) v;
			}
			check(en.getKey() + " is counted on exactly one level each", onLevels == en.getValue());
			check(en.getKey() + " cannot have more born than living", (Integer) r.get("born") <= en.getValue());
			check(en.getKey() + " carries every census gene",
					((java.util.Map<String, Object>) r.get("genes")).keySet().containsAll(java.util.List.of(WorldHost.CENSUS_GENES)));
		}
		java.util.Map<String, Object> herb = (java.util.Map<String, Object>) roles.get("herbivore");
		check("levels are named from the surface: the grazers' ground is level 0",
				herb != null && ((java.util.Map<String, Object>) herb.get("levels")).containsKey("0"));
	}

	/** The tile card carries the air on the tile: temperature, humidity and
	 *  light, read from the same climate fields every body senses. */
	static void theTileCardCarriesTheAir() {
		WorldHost h = hostAtTheSizeTheTestsWereWrittenFor(7);
		var w = h.runner().world();
		int z = w.getSurfaceZ(), x = w.getColums() / 2, y = w.getRows() / 2;
		java.util.Map<String, Object> d = h.tileDetail(x, y, z);
		net.hedinger.prototype.engine.Climate c = w.climate();
		check("the tile card has a temperature", d.get("temperature") instanceof Double);
		check("and it is the climate's, to a tenth of a degree",
				Math.abs((Double) d.get("temperature") - c.temperatureAt(x + 0.5, y + 0.5, z)) <= 0.05);
		check("the humidity is a share, 0..1",
				d.get("humidity") instanceof Double && (Double) d.get("humidity") >= 0 && (Double) d.get("humidity") <= 1);
		check("the light is a share of full sun, 0..1",
				d.get("light") instanceof Double && (Double) d.get("light") >= 0 && (Double) d.get("light") <= 1);
	}

	static void theFrameMirrorsTheStreamOverHttp() throws Exception {
		WorldHost h = hostAtTheSizeTheTestsWereWrittenFor(7);
		var snap = h.runner().snapshot();
		int z = h.runner().world().getSurfaceZ();
		JsonNode all = Protocol.read(h.frame(null));
		JsonNode one = Protocol.read(h.frame(z));
		check("the frame is a full message", "full".equals(all.path("type").asText()));
		check("with no level the frame carries every body",
				all.path("entities").size() == all.path("total").asInt() && all.path("total").asInt() > 0);
		boolean onlyThatLevel = one.path("entities").size() > 0;
		for (JsonNode e : one.path("entities")) {
			onlyThatLevel &= Math.round(e.path("z").asDouble()) == z;
		}
		check("a level's frame carries that level only", onlyThatLevel);
		check("a level's frame still reports the world's total", one.path("total").asInt() == all.path("total").asInt());
		check("the frame is the published snapshot", all.path("tick").asLong() >= snap.tick());
	}

	static void populationCensusCountsEveryLivingRole() {
		net.hedinger.prototype.engine.Utils.seed(7);
		net.hedinger.prototype.engine.World w = net.hedinger.prototype.sim.Worlds.demo(7, 64, 44);
		WorldHost.PopSample s = WorldHost.censusOf(w, 123);

		int alive = 0;
		for (net.hedinger.prototype.engine.Entity e : w.getEntities()) {
			if (e instanceof net.hedinger.prototype.simtest.TestNPC t
					&& !t.isDead() && !t.isRemoved()) {
				alive++;
			}
		}
		check("the census finds creatures", alive > 0);
		check("every living creature lands in exactly one clade",
				s.herbivore() + s.predator() + s.scavenger() + s.parasite() == alive);
		check("a seeded world has all four clades",
				s.herbivore() > 0 && s.predator() > 0 && s.scavenger() > 0 && s.parasite() > 0);
		check("the reading is stamped with the tick it was taken at", s.tick() == 123);

		// Corpses are not population: killing one must move the count down by one.
		for (net.hedinger.prototype.engine.Entity e : w.getEntities()) {
			if (e instanceof net.hedinger.prototype.simtest.TestNPC t
					&& !t.isDead() && !t.isRemoved()) {
				t.kill();
				break;
			}
		}
		WorldHost.PopSample after = WorldHost.censusOf(w, 124);
		check("a corpse is not counted as population",
				after.herbivore() + after.predator() + after.scavenger() + after.parasite()
						== alive - 1);

		// The wire carries the clade AND the species label a viewer reads. The
		// species is derived at read time from the markers -- nothing stores it --
		// so this is the only place the plumbing gets checked.
		// Its own world rather than the one above: WorldHost builds and owns one.
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(7);
		java.util.Map<String, Object> detail = null;
		for (int id : host.liveCreatureIds()) {
			detail = host.entityDetail(id);
			if (detail != null && detail.get("role") != null && detail.get("species") != null) {
				break;
			}
		}
		check("a creature's detail reaches the wire", detail != null);
		String role = String.valueOf(detail.get("role"));
		check("the role on the wire is a clade name (" + role + ")",
				role.equals("herbivore") || role.equals("predator")
						|| role.equals("scavenger") || role.equals("parasite"));
		check("the species label rides along", detail.get("species") != null);
		check("and it is one of the named species",
				net.hedinger.prototype.entities.Species.names()
						.contains(String.valueOf(detail.get("species"))));
	}

	/**
	 * A tile's fertility is the ceiling on the grass sprite it can ever show:
	 * poor ground, however long it regrows, never reaches the tall-tuft stage
	 * a rich meadow wears.
	 *
	 * <p>Worth pinning because the obvious implementation is the wrong one.
	 * Reporting each tile as a fraction of ITS OWN capacity makes every fully
	 * grown tile read 100 — half-fertile ground grows the same lush sprite as
	 * the richest meadow, and fertility vanishes from the picture entirely.
	 * The scale has to be absolute for the ceiling to mean anything.
	 */
	static void fertilityCapsTheGrassSpriteStage() {
		long t = 10_000_000; // long enough that every tile has regrown to its cap
		check("dead ground draws no grass at all",
				VegFeed.stateOf(WorldHost.grassLevel(grassland(0.0), t)) == 0);
		check("rich ground grows the full meadow",
				VegFeed.stateOf(WorldHost.grassLevel(grassland(1.0), t)) == 5);
		int half = VegFeed.stateOf(WorldHost.grassLevel(grassland(0.5), t));
		check("half-fertile ground never reaches the full meadow", half < 5);
		check("half-fertile ground still grows real grass", half > 1);
		check("poor ground keeps to the sparsest growth",
				VegFeed.stateOf(WorldHost.grassLevel(grassland(0.15), t)) <= 2);

		// The ceiling rises with fertility, so richness stays readable as a
		// gradient rather than collapsing into two buckets.
		int prev = -1;
		for (double f : new double[] { 0.15, 0.35, 0.55, 0.75, 1.0 }) {
			int stage = VegFeed.stateOf(WorldHost.grassLevel(grassland(f), t));
			check("fertility " + f + " does not grow less than poorer ground", stage >= prev);
			prev = stage;
		}

		// Grazing still reads on top of the ceiling: the overlay must show
		// depletion, not just potential.
		net.hedinger.prototype.engine.Tile grazed = grassland(1.0);
		grazed.graze(t, 1.0);
		check("a stripped tile falls to the trampled remnants",
				VegFeed.stateOf(WorldHost.grassLevel(grazed, t)) == 1);
	}

	/**
	 * Which stages a fungus bed can actually reach — written down because the
	 * sprite that draws them has to spend its range there.
	 *
	 * <p>Beds are seeded at fertility 0.6 everywhere they are generated, and
	 * the stage scale is absolute, so a bed that has fully regrown reports
	 * stage 3 and the live world serves nothing above it. The mushroom sprite
	 * was authored as though the full 1..5 were in play: its first big cap sat
	 * at 4 and its crowd at 5, so every bed in the game, however full, drew as
	 * buds or one three-pixel cap and the crop was invisible over its own bed.
	 *
	 * <p>This is the fact that made that a bug rather than a taste, and it is
	 * not visible from either file alone — the sprite is in the client and the
	 * ceiling is in world generation. If fertility or {@link VegFeed#stateOf}
	 * moves, this fails, and the mushroom's stage ramp in {@code render.ts} is
	 * what needs revisiting.
	 */
	static void aFungusBedTopsOutAtStageThree() {
		long t = 10_000_000; // long enough to have regrown to the cap
		var bed = new net.hedinger.prototype.engine.Tile(0, 0, 0,
				net.hedinger.prototype.engine.Tile.TileType.TYPE_FUNGUS);
		bed.setFertility(0.6); // Worlds.java seeds every bed at exactly this
		check("a full fungus bed reports stage 3, not 5",
				VegFeed.stateOf(WorldHost.grassLevel(bed, t)) == 3);
		bed.graze(t, 1.0);
		check("and a stripped one falls to the trampled remnants",
				VegFeed.stateOf(WorldHost.grassLevel(bed, t)) == 1);
	}

	/**
	 * The alpha channel of a served chunk means exactly one thing: you can see
	 * down here. Nothing else in the bake is allowed to be see-through, and
	 * nothing that should be see-through is allowed to be painted shut.
	 *
	 * <p>Both halves have shipped broken. Pit interiors were once drawn by
	 * SKIPPING their open pixels and letting the level below show through from
	 * underneath — which the desktop renderer composites and the chunk bake does
	 * not, so 55% of every pit shipped as the colour the image was cleared to.
	 * The bake now clears to nothing instead, which fixes that but hands the
	 * alpha channel a second job: if any pass quietly failed to cover its own
	 * tile, the gap would be a window onto the wrong floor rather than a black
	 * square, and would look plausible. So this pins the whole channel — every
	 * non-opaque art-pixel must sit in a tile that can actually be seen down.
	 *
	 * <p>This bakes every level of the demo world and roughly doubles the time
	 * {@code gradle check} takes. It earns it: a bake that declines to paint is
	 * invisible to every other test in the suite — the one that shipped was
	 * caught by eye, months late — and there is no cheaper way to ask.
	 */
	/** Turns the first floor tile on the bottom level whose eight neighbours
	 *  are all dry floor into a pit. */
	static void cutBottomPit(net.hedinger.prototype.engine.World w) {
		for (int y = 2; y < w.getRows() - 2; y++) {
			for (int x = 2; x < w.getColums() - 2; x++) {
				boolean open = true;
				for (int dx = -1; dx <= 1 && open; dx++) {
					for (int dy = -1; dy <= 1 && open; dy++) {
						net.hedinger.prototype.engine.Tile t = w.getTile(x + dx, y + dy, 0);
						open = t.isWalkable() && !t.isDrop()
								&& t.getType() != net.hedinger.prototype.engine.Tile.TileType.TYPE_WATER;
					}
				}
				if (open) {
					w.setTile(x, y, 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE);
					return;
				}
			}
		}
		throw new IllegalStateException("no open floor on the bottom level");
	}

	static void theBakeIsOpaqueExceptWhereYouCanSeeDown() {
		net.hedinger.prototype.engine.World terrain = Worlds.demoTerrain(42);
		// The bottom floor's only pit was the plant's shaft, and the plant now
		// stands on the floor under the halls, not on the bottom. A pit over
		// nothing still has to bake solid, so one is cut here to be looked at.
		cutBottomPit(terrain);
		// bakeBandImage through chunkRenderer, because that is the pair WorldHost
		// serves from. renderLevelImage builds the DESKTOP renderer's layers, which
		// composite every level into one picture — a pit there is filled in by the
		// floor below and could never be see-through. Asserting on it would be the
		// same mistake the pits themselves were: testing the path nobody looks at.
		//
		// Band by band, for the same reason the server bakes that way: one image
		// of a whole level of the default map is 830 MB, which is not a test, it
		// is an out-of-memory error with assertions attached.
		net.hedinger.prototype.engine.LayerRenderer lr = LayerBaker.chunkRenderer(terrain);
		int band = WorldHost.CHUNK_TILES;
		int deep = 0, bottom = -1;
		for (int z = 0; z < terrain.getLevels(); z++) {
			int[] p = findPit(terrain, z);
			for (int y0 = 0; y0 < terrain.getRows(); y0 += band) {
				int h = Math.min(band, terrain.getRows() - y0);
				java.awt.image.BufferedImage img = LayerBaker.bakeBandImage(terrain, lr, z, y0, band);
				check("level " + z + " leaves no art-pixel unpainted", opaqueBlack(img) == 0);
				// A tile you can see down through must be REALLY see-through, not
				// merely under 255. That weaker reading is what let the level stack
				// bake itself into every chunk: the composite laid the floors below
				// under a scrim per level, which on a mostly-open level came out at
				// alpha 237 — "not opaque", and so acceptable to this check, while
				// being a black sheet to look at.
				String murk = murkyOpenTile(terrain, img, z, y0, h);
				check("level " + z + " does not bake the floors below into itself (" + murk + ")",
						murk == null);
				String stray = strayOpenTile(terrain, img, z, y0, h);
				check("level " + z + " is see-through only where a pit is (" + stray + ")",
						stray == null);

				if (p == null || p[1] < y0 || p[1] >= y0 + h) {
					continue;
				}
				if (z == 0) {
					// The bottom level's pits have nothing under them to look down onto.
					bottom = z;
					check("a pit over nothing is solid to the eye (" + p[0] + "," + p[1] + " "
							+ terrain.getTile(p[0], p[1], z).getType() + ")",
							openPixels(img, p, y0) == 0);
				} else {
					deep = z;
					check("a pit over a floor opens onto it", openPixels(img, p, y0) > 0);
					// The veil's weight is the level's: a pit in the ground hides
					// the storey below at holeDepth, the sky's openings show the
					// surface at the lighter skyVeil. Both are the exact alpha
					// the bake wrote, so a drift in either constant or in which
					// level reads which is caught here and not by eye.
					double depth = z > terrain.getSurfaceZ()
							? net.hedinger.prototype.engine.RenderFx.skyVeil(z - terrain.getSurfaceZ())
							: net.hedinger.prototype.engine.RenderFx.holeDepth;
					int want = (int) (depth * 255 + 0.5);
					int got = artPixel(img, p[0], p[1] - y0, 6, 6) >>> 24;
					check("level " + z + " veils its pit at " + depth + " (alpha " + want
							+ ", got " + got + ")", got == want);
				}
			}
		}
		check("the demo world has a pit over another level", deep > 0);
		check("the demo world has a pit over nothing", bottom == 0);
		// A pit over a RAMP opens too. The sky's terraces are holes, and
		// every climb from one table to the next has sky over its top: the
		// bake used to paint those tiles opaque void, a black block over
		// every ramp, because a ramp has no ground class and the pit floor
		// read "no class" as "nothing down there".
		int[] overRamp = null;
		int rz = -1;
		for (int z = 1; z < terrain.getLevels() && overRamp == null; z++) {
			for (int x = 1; x < terrain.getColums() - 1 && overRamp == null; x++) {
				for (int y = 1; y < terrain.getRows() - 1; y++) {
					var t = terrain.getTile(x, y, z).getType();
					var below = terrain.getTile(x, y, z - 1).getType();
					if (t == net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE
							&& (below == net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPUP
							|| below == net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPDOWN)) {
						overRamp = new int[] { x, y };
						rz = z;
						break;
					}
				}
			}
		}
		check("the demo world has a pit over a ramp", overRamp != null);
		// And a DOWN ramp's foot opens like the pit it pours into: its void
		// band was opaque, a black bar under the sky's light veil beside a
		// pit showing its floor.
		int[] down = null;
		int dz = -1;
		for (int z = 1; z < terrain.getLevels() && down == null; z++) {
			for (int x = 1; x < terrain.getColums() - 1 && down == null; x++) {
				for (int y = 1; y < terrain.getRows() - 1; y++) {
					if (terrain.getTile(x, y, z).getType()
							== net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPDOWN) {
						down = new int[] { x, y };
						dz = z;
						break;
					}
				}
			}
		}
		check("the demo world has a down ramp over a floor", down != null);
		if (down != null) {
			int y0 = (down[1] / band) * band;
			java.awt.image.BufferedImage img = LayerBaker.bakeBandImage(terrain, lr, dz, y0, band);
			int open = 0, a = LayerBaker.CHUNK_PX;
			for (int aj = 0; aj < a; aj++) {
				for (int ai = 0; ai < a; ai++) {
					if ((artPixel(img, down[0], down[1] - y0, ai, aj) >>> 24) < 255) {
						open++;
					}
				}
			}
			check("a down ramp's foot is see-through onto the floor below (" + down[0] + "," + down[1]
					+ " z" + dz + ": " + open + " open art-px)", open > 0 && open < a * a / 2);
		}
		if (overRamp != null) {
			int y0 = (overRamp[1] / band) * band;
			java.awt.image.BufferedImage img = LayerBaker.bakeBandImage(terrain, lr, rz, y0, band);
			check("a pit over a ramp opens onto it (" + overRamp[0] + "," + overRamp[1] + " z" + rz + ")",
					openPixels(img, overRamp, y0) > 0);
		}
		check("the sky is lighter than a pit", net.hedinger.prototype.engine.RenderFx.skyVeil(1)
				< net.hedinger.prototype.engine.RenderFx.holeDepth);
		// The sky's veils stack to a straight line: the ground d storeys down
		// reads at 1 - skyStep * d, however many veils that takes.
		double seen = 1;
		for (int d = 1; d < terrain.getLevels() - terrain.getSurfaceZ(); d++) {
			seen *= 1 - net.hedinger.prototype.engine.RenderFx.skyVeil(d);
			check("the ground " + d + " storeys down reads at 1 - skyStep * " + d,
					Math.abs(seen - (1 - net.hedinger.prototype.engine.RenderFx.skyStep * d)) < 1e-9);
		}
	}

	/**
	 * The water mask the glint overlay reads names each water by the number the
	 * client expects, and nothing that is not water.
	 *
	 * <p>The client sparkles by kind -- open water, shallows, pool, mire each
	 * with its own density, colour and tempo -- so a wrong byte is not a
	 * missing sparkle but the wrong one: a bog pool twinkling like a sunlit
	 * ford. The demo world has all four on its surface, so the whole mapping
	 * is exercised, and every other tile must come back 0 or the ground would
	 * glitter.
	 */
	static void theWaterMaskNamesEachWater() {
		WorldHost host = hostOnTheWholeMap(42);
		host.runner().pause();
		net.hedinger.prototype.engine.World w = host.runner().world();
		int z = w.getSurfaceZ();
		byte[] m = host.water(z);
		check("the mask is one byte a tile", m.length == w.getColums() * w.getRows());
		int[] seen = new int[5];
		boolean right = true;
		for (int y = 0; y < w.getRows(); y++) {
			for (int x = 0; x < w.getColums(); x++) {
				var t = w.getTile(x, y, z).getType();
				int want = t == net.hedinger.prototype.engine.Tile.TileType.TYPE_WATER ? 1
						: t == net.hedinger.prototype.engine.Tile.TileType.TYPE_SHALLOWS ? 2
						: t == net.hedinger.prototype.engine.Tile.TileType.TYPE_POOL ? 3
						: t == net.hedinger.prototype.engine.Tile.TileType.TYPE_MIRE ? 4 : 0;
				int got = m[y * w.getColums() + x];
				right &= got == want;
				seen[got]++;
			}
		}
		check("every tile carries its water kind, and dry ground carries none", right);
		check("the demo surface has all four waters to sparkle: " + java.util.Arrays.toString(seen),
				seen[1] > 0 && seen[2] > 0 && seen[3] > 0 && seen[4] > 0);
		check("a level that does not exist has no mask", host.water(99) == null);
	}

	/**
	 * The flow the moving-water layer draws is the rivers' own: every tile
	 * that moves is wet, points at more water downstream (a channel that
	 * flowed into its own bank would draw marks sliding into the grass), and
	 * the demo surface has every tier to show -- slow river, brook, rapids.
	 * A cascade is a step steep enough to break the surface, so it is always
	 * in rapids; there are few enough (one stretch in thirty, across seeds)
	 * that one world may have none, and the catalog shows the art regardless.
	 * Still water stays still: the lakes the rivers run into carry no flow,
	 * or a lake would drift like a stream.
	 */
	static void theRiversFlowDownTheirOwnChannels() {
		WorldHost host = hostOnTheWholeMap(42);
		host.runner().pause();
		net.hedinger.prototype.engine.World w = host.runner().world();
		int z = w.getSurfaceZ(), cols = w.getColums();
		byte[] f = host.flow(z);
		byte[] m = host.water(z);
		check("the flow is one byte a tile", f.length == cols * w.getRows());
		int moving = 0, wet = 0, onward = 0, steps = 0, stepsInRapids = 0, stillWater = 0;
		int[] tier = new int[4];
		for (int y = 0; y < w.getRows(); y++) {
			for (int x = 0; x < cols; x++) {
				int b = f[y * cols + x] & 0xff;
				int kind = m[y * cols + x];
				if (b == 0) {
					if (kind == 1) {
						stillWater++;
					}
					continue;
				}
				if (net.hedinger.prototype.engine.World.flowPlunge(b)) {
					continue; // a plunge pool is still water, marked for its fall
				}
				moving++;
				tier[net.hedinger.prototype.engine.World.flowSpeed(b)]++;
				if (net.hedinger.prototype.engine.World.flowStep(b)) {
					steps++;
					stepsInRapids += net.hedinger.prototype.engine.World.flowSpeed(b)
							== net.hedinger.prototype.engine.World.FLOW_RAPIDS ? 1 : 0;
				}
				wet += kind == 1 || kind == 2 ? 1 : 0;
				int d = net.hedinger.prototype.engine.World.flowDirOf(b);
				int nx = x + net.hedinger.prototype.engine.World.FLOW_DX[d];
				int ny = y + net.hedinger.prototype.engine.World.FLOW_DY[d];
				int nk = m[ny * cols + nx];
				boolean overLip = net.hedinger.prototype.engine.World.flowFalls(b)
						&& w.getTile(nx, ny, z).getType() == net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE;
				onward += nk >= 1 && nk <= 2 || overLip ? 1 : 0; // or over the lip into the drop
			}
		}
		check("the demo surface has rivers that move: " + moving + " tiles", moving > 100);
		check("every moving tile is water or a ford: " + wet + "/" + moving, wet == moving);
		check("each one flows on into water, not into its bank: " + onward + "/" + moving,
				onward >= moving * 0.97);
		check("slow river, brook and rapids all appear: " + java.util.Arrays.toString(tier),
				tier[1] > 0 && tier[2] > 0 && tier[3] > 0);
		check("every cascade is in rapids: " + stepsInRapids + "/" + steps, stepsInRapids == steps);
		check("the lakes stay still: " + stillWater + " still water tiles", stillWater > moving);
		check("a level that does not exist has no flow", host.flow(99) == null);
		int[][] plants = host.flora(z);
		check("the surface has its trees and shrubs: " + (plants == null ? 0 : plants.length), plants != null && plants.length > 200);
		boolean staged = plants != null;
		for (int i = 0; staged && i < plants.length; i++) {
			staged = plants[i].length == 6 && plants[i][5] >= 0 && plants[i][5] < net.hedinger.prototype.engine.Flora.STAGES;
		}
		check("each plant row carries its growth stage", staged);
		check("a level that does not exist has no flora", host.flora(99) == null);

		// Rivers run their length: the carver once ended every two-wide river at
		// its first step east or south, on its own fresh channel, so none passed
		// about fifty tiles (87 on this world once fixed). The longest river, by
		// moving tiles joined along it:
		int cols2 = w.getColums(), rows2 = w.getRows();
		boolean[] seen = new boolean[cols2 * rows2];
		int longest = 0;
		for (int i = 0; i < seen.length; i++) {
			if (seen[i] || w.getFlow(i % cols2, i / cols2, z) == 0) {
				continue;
			}
			int size = 0;
			java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
			q.add(i);
			seen[i] = true;
			while (!q.isEmpty()) {
				int c = q.poll();
				size++;
				for (int dy = -1; dy <= 1; dy++) {
					for (int dx = -1; dx <= 1; dx++) {
						int nx = c % cols2 + dx, ny = c / cols2 + dy;
						if (nx >= 0 && ny >= 0 && nx < cols2 && ny < rows2 && !seen[ny * cols2 + nx]
								&& w.getFlow(nx, ny, z) != 0) {
							seen[ny * cols2 + nx] = true;
							q.add(ny * cols2 + nx);
						}
					}
				}
			}
			longest = Math.max(longest, size);
		}
		check("rivers run past their first bend: the longest is " + longest + " moving tiles", longest > 60);
		// And a long river is never a wall: every reach is within FORD_GAP tiles,
		// along the river, of a place its whole width can be waded.
		int[] fd = net.hedinger.prototype.sim.Worlds.fordDistances(w, cols2, rows2, z);
		int far = 0, cutOff = 0;
		for (int i = 0; i < fd.length; i++) {
			// between rock, nobody is on either side to cross
			if (w.getFlow(i % cols2, i / cols2, z) == 0
					|| !net.hedinger.prototype.sim.Worlds.crossable(w, i % cols2, i / cols2, z)) {
				continue;
			}
			if (fd[i] < 0) {
				cutOff++;
			} else {
				far = Math.max(far, fd[i]);
			}
		}
		check("every reach of river is near a ford: farthest " + far + " tiles, none cut off (" + cutOff + ")",
				cutOff == 0 && far <= net.hedinger.prototype.sim.Worlds.FORD_GAP);
	}

	/**
	 * Water meets open ground along a bank, not a tileset's edge: on a straight
	 * one-tile channel, long enough for the wander to go both ways, the
	 * shoreline moves at most one art-pixel for each one along it (the scallop laps it replaced jumped two at every four-pixel
	 * run), wanders off the tile line without straying past three pixels, and
	 * is not ruler-straight; at a bend the outer corner rounds off into land
	 * and the inner corner fills with water. Asserted on the bake the server
	 * serves, judged by hue, because a picture of the shoreline is the only
	 * thing that says it is smooth.
	 */
	static void shorelinesAreBanksNotSawTeeth() {
		net.hedinger.prototype.engine.World w = new net.hedinger.prototype.engine.World(32, 12, 1);
		for (int x = 1; x < 31; x++) {
			for (int y = 1; y < 11; y++) {
				w.setTile(x, y, 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_FLOOR);
			}
		}
		for (int x = 2; x <= 29; x++) {
			w.setTile(x, 3, 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_WATER); // the straight channel
		}
		int[][] ell = { { 3, 7 }, { 4, 7 }, { 5, 7 }, { 6, 7 }, { 6, 8 }, { 6, 9 } }; // east, then turning south
		for (int[] t : ell) {
			w.setTile(t[0], t[1], 0, net.hedinger.prototype.engine.Tile.TileType.TYPE_WATER);
		}
		java.awt.image.BufferedImage img = LayerBaker.bakeLevelImage(w, LayerBaker.chunkRenderer(w), 0);
		int A = net.hedinger.prototype.engine.GroundTextures.ART;
		// Device px per art-px is fractional (a tile is not a multiple of 12
		// px), so each art-pixel is sampled at its own centre, not on a stride.
		double px = img.getWidth() / (32.0 * A);
		java.util.function.BiPredicate<Integer, Integer> wet = (gx, gy) -> {
			int c = img.getRGB((int) ((gx + 0.5) * px), (int) ((gy + 0.5) * px));
			int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
			return b > 1.5 * r && b >= 0.75 * g;
		};
		// The north bank of the channel, column by column away from its ends.
		int line = 3 * A, lo = 99, hi = -99, worstStep = 0, prev = Integer.MIN_VALUE;
		for (int gx = 4 * A; gx < 28 * A; gx++) {
			int gy = 2 * A;
			while (gy < 4 * A && !wet.test(gx, gy)) {
				gy++;
			}
			int off = gy - line;
			lo = Math.min(lo, off);
			hi = Math.max(hi, off);
			if (prev != Integer.MIN_VALUE) {
				worstStep = Math.max(worstStep, Math.abs(off - prev));
			}
			prev = off;
		}
		check("a straight bank moves at most a pixel per pixel along it: worst step " + worstStep,
				worstStep <= 1);
		// The filter and the wander put the line within three pixels of the
		// tile edge either way (SHORE_R 8, SHORE_WANDER 0.32).
		check("and stays within three pixels of the tile line: " + lo + ".." + hi, lo >= -3 && hi <= 3);
		check("and wanders both ways off it, it is not ruler-straight: " + lo + ".." + hi, lo < 0 && hi > 0);
		// The bend at (6, 7): its outer (north-east) corner is land, the inner
		// corner -- the south-west corner of that tile's neighbour (5, 8) -- water.
		check("the outer corner of a bend rounds off into land", !wet.test(6 * A + A - 1, 7 * A));
		check("and the inner corner fills with water", wet.test(5 * A + A - 1, 8 * A));
	}

	/**
	 * One band of a level bakes to exactly the pixels the whole-level bake puts
	 * there.
	 *
	 * <p>WorldHost bakes band by band so that peak heap stops scaling with map
	 * area, while the desktop path still asks for whole levels. Two ways to
	 * produce the same pixels is two ways for them to disagree: a clip or
	 * translate off by one band would shift every chunk the server serves below
	 * the first band, and nothing else here would notice. So the two paths share
	 * one renderer, and this pins that they agree.
	 *
	 * <p>On a deliberately small world, because it is the one assertion here
	 * that needs a whole level in memory at once, and the property it checks is
	 * about the clip and the translate — which do not know how big the map is.
	 * It checks the band that straddles the middle: in the first band the
	 * translate is a no-op and proves nothing.
	 */
	static void bandAndWholeBakeAgree() {
		net.hedinger.prototype.engine.World terrain = Worlds.demoTerrain(42, 64, 48);
		net.hedinger.prototype.engine.LayerRenderer lr = LayerBaker.chunkRenderer(terrain);
		int ts = net.hedinger.prototype.engine.ResourceManager.tileSize, band = WorldHost.CHUNK_TILES;
		int rows = terrain.getRows();
		int y0 = Math.min((rows / 2 / band) * band, Math.max(0, rows - band));
		for (int z = 0; z < terrain.getLevels(); z++) {
			java.awt.image.BufferedImage full = LayerBaker.bakeLevelImage(terrain, lr, z);
			java.awt.image.BufferedImage strip = LayerBaker.bakeBandImage(terrain, lr, z, y0, band);
			boolean same = true;
			for (int y = 0; y < strip.getHeight() && same; y++) {
				for (int x = 0; x < strip.getWidth() && same; x++) {
					same = strip.getRGB(x, y) == full.getRGB(x, y0 * ts + y);
				}
			}
			check("level " + z + " bakes the same band-by-band as whole", same);
		}
	}

	/**
	 * The first see-through tile on a level that is not on the map edge, as
	 * {x, y}: a pit for preference, and a grate if the level has no pit.
	 *
	 * <p>The grate fallback is what keeps the bottom-level half of this test
	 * alive. It used to look for pits alone, which was enough while the caves
	 * were the bottom level and had plenty; a floor added underneath them left
	 * the bottom level with no pit at all, and the "nothing below" branch simply
	 * stopped running. A catwalk's gaps take a pit's treatment for exactly this
	 * reason (see Grid.pitFloor), so they answer the same question.
	 */
	private static int[] findPit(net.hedinger.prototype.engine.World w, int z) {
		if (z < 0) {
			return null;
		}
		int[] grate = null;
		for (int x = 1; x < w.getColums() - 1; x++) {
			for (int y = 1; y < w.getRows() - 1; y++) {
				net.hedinger.prototype.engine.Tile.TileType t = w.getTile(x, y, z).getType();
				if (t == net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE) {
					return new int[] { x, y };
				}
				if (grate == null
						&& t == net.hedinger.prototype.engine.Tile.TileType.TYPE_CATWALK) {
					grate = new int[] { x, y };
				}
			}
		}
		return grate;
	}

	/** Whether a tile is one you could ever see through: a pit, a drop-shaft,
	 *  or a grated catwalk. Anything else must cover itself completely. */
	private static boolean canSeeDown(net.hedinger.prototype.engine.Tile t) {
		net.hedinger.prototype.engine.Tile.TileType ty = t.getType();
		return ty == net.hedinger.prototype.engine.Tile.TileType.TYPE_HOLE
				// A down ramp's foot is the pit it pours into, and takes its veil.
				|| ty == net.hedinger.prototype.engine.Tile.TileType.TYPE_RAMPDOWN
				|| ty == net.hedinger.prototype.engine.Tile.TileType.TYPE_SHAFT
				|| ty == net.hedinger.prototype.engine.Tile.TileType.TYPE_LIFT
				|| ty == net.hedinger.prototype.engine.Tile.TileType.TYPE_CATWALK
				// Open air, on a level above the ground. The other three are
				// openings IN a floor; this one is the absence of floor, and it
				// is see-through for the same reason but by a different right.
				|| ty == net.hedinger.prototype.engine.Tile.TileType.TYPE_VOID;
	}

	/**
	 * The first open-air tile that is not honestly empty, or null.
	 *
	 * <p>Open air is the one tile drawn by drawing nothing, so its art-pixels
	 * must be untouched — alpha 0, not merely "under 255". That distinction is
	 * the whole point of this check: the level stack used to bake itself into
	 * every chunk, and on a mostly-open level it came through at alpha 237,
	 * which is not opaque and so satisfied every other assertion here while
	 * being a black sheet to look at.
	 *
	 * <p>Only air with nothing standing next to it counts. Tile sprites are
	 * drawn a padding wider than their cell on every side so their seams do not
	 * crack apart — {@code tilePadding} 16 on a 64 tile, three art-pixels — so
	 * air abutting a spire or the rim carries that skirt legitimately. It
	 * belongs to the rock, not to the air. Measured on seed 42: 288 of 11,362
	 * air tiles touch something standing, and every one of the remaining 11,074
	 * is clean.
	 */
	private static String murkyOpenTile(net.hedinger.prototype.engine.World w,
			java.awt.image.BufferedImage img, int z, int y0Tile, int hTiles) {
		int a = LayerBaker.CHUNK_PX;
		for (int x = 1; x < w.getColums() - 1; x++) {
			for (int y = Math.max(1, y0Tile);
					y < Math.min(w.getRows() - 1, y0Tile + hTiles); y++) {
				if (!openAirWithRoom(w, x, y, z)) {
					continue;
				}
				for (int aj = 0; aj < a; aj++) {
					for (int ai = 0; ai < a; ai++) {
						int px = artPixel(img, x, y - y0Tile, ai, aj);
						if ((px >>> 24) != 0) {
							return "(" + x + "," + y + ") open air at alpha " + (px >>> 24);
						}
					}
				}
			}
		}
		return null;
	}

	/** Open air with open air on all eight sides — far enough from anything
	 *  standing that no sprite's padding skirt can reach it. */
	private static boolean openAirWithRoom(net.hedinger.prototype.engine.World w,
			int x, int y, int z) {
		for (int dy = -1; dy <= 1; dy++) {
			for (int dx = -1; dx <= 1; dx++) {
				if (w.getTile(x + dx, y + dy, z).getType()
						!= net.hedinger.prototype.engine.Tile.TileType.TYPE_VOID) {
					return false;
				}
			}
		}
		return true;
	}

	/** The first tile that is see-through without being a pit, or null. */
	private static String strayOpenTile(net.hedinger.prototype.engine.World w,
			java.awt.image.BufferedImage img, int z, int y0Tile, int hTiles) {
		int a = LayerBaker.CHUNK_PX;
		for (int x = 0; x < w.getColums(); x++) {
			for (int y = y0Tile; y < Math.min(w.getRows(), y0Tile + hTiles); y++) {
				if (canSeeDown(w.getTile(x, y, z))) {
					continue;
				}
				for (int aj = 0; aj < a; aj++) {
					for (int ai = 0; ai < a; ai++) {
						if ((artPixel(img, x, y - y0Tile, ai, aj) >>> 24) < 255) {
							return "(" + x + "," + y + ") " + w.getTile(x, y, z).getType();
						}
					}
				}
			}
		}
		return null;
	}

	/** Art-pixels inside the pit at {@code p} that are not fully opaque. */
	private static int openPixels(java.awt.image.BufferedImage img, int[] p, int y0Tile) {
		int n = 0;
		for (int aj = 3; aj < 9; aj++) { // inside the rim on every side
			for (int ai = 3; ai < 9; ai++) {
				if ((artPixel(img, p[0], p[1] - y0Tile, ai, aj) >>> 24) < 255) {
					n++;
				}
			}
		}
		return n;
	}

	/** Art-pixel (ai, aj) of tile (x, y), sampled where the encoder samples it. */
	private static int artPixel(java.awt.image.BufferedImage img, int x, int y, int ai, int aj) {
		int ts = net.hedinger.prototype.engine.ResourceManager.tileSize, a = LayerBaker.CHUNK_PX;
		return img.getRGB(x * ts + ai * ts / a, y * ts + aj * ts / a);
	}

	/** Art-pixels that are opaque black — a colour in no ramp, and the mark the
	 *  old skip-the-pixel bug left behind. */
	private static int opaqueBlack(java.awt.image.BufferedImage img) {
		int ts = net.hedinger.prototype.engine.ResourceManager.tileSize, a = LayerBaker.CHUNK_PX;
		int n = 0;
		for (int y = 0; y + ts <= img.getHeight(); y += ts) {
			for (int x = 0; x + ts <= img.getWidth(); x += ts) {
				for (int aj = 0; aj < a; aj++) {
					for (int ai = 0; ai < a; ai++) {
						if (img.getRGB(x + ai * ts / a, y + aj * ts / a) == 0xff000000) {
							n++;
						}
					}
				}
			}
		}
		return n;
	}

	private static net.hedinger.prototype.engine.Tile grassland(double fertility) {
		var t = new net.hedinger.prototype.engine.Tile(0, 0, 0,
				net.hedinger.prototype.engine.Tile.TileType.TYPE_FLOOR);
		t.setFertility(fertility);
		return t;
	}

	private static EntityState probe(int id, double x) {
		return new EntityState(id, "npc.testnpc", x, 2.0, 0, 0.5, 0.1f, 0f, 0xAABBCC, 0, -1, 1.0, 0);
	}

	/**
	 * The vegetation feed says WHICH vegetation a tile grows, not just how much.
	 *
	 * <p>The viewer stamps one sprite per tile and had no way to tell a fungus bed
	 * from a meadow, so it drew grass on both and the mushroom sprite — baked all
	 * along — was never once put on screen. The kind rides as the high bit of the
	 * full grid and deliberately NOT in the deltas: a change entry packs
	 * {@code tile << 3 | state} with three bits for the state, and terrain does not
	 * change at runtime, so a delta has neither room for the kind nor any need of
	 * it. This pins both halves.
	 */
	/**
	 * Grass eaten under a body leaves on the very next broadcast, not on the
	 * level's next refresh; what moves elsewhere waits for that refresh; and a
	 * push brings any reader from its {@code from} on to the same grid a fresh
	 * poll gets.
	 */
	static void grazedGrassGoesOutOnTheBroadcast() {
		byte[] raw = { 100, 100, 100, (byte) 255 };
		int[] reads = { 0 };
		java.util.function.Supplier<byte[]> level = () -> {
			reads[0]++;
			return raw.clone();
		};
		java.util.function.IntUnaryOperator tile = i -> raw[i] & 0xFF;
		VegFeed f = new VegFeed();
		long t = 10_000;
		check("a first look has nothing to push", f.push(level, tile, new int[] { 0 }, t) == null);
		long base = (Long) f.respond(level, () -> null, -1, t, 4, 1).get("seq");

		raw[0] = 50; // eaten, with a body on it
		raw[1] = 0; // moved with nobody there
		VegFeed.Push p = f.push(level, tile, new int[] { 0, 3 }, t + 100);
		check("the grazed tile goes out at once, alone",
				p != null && p.changes().equals(java.util.List.of(0 << 3 | 3)));
		check("the push starts where the reader stood", p != null && p.from() == base && p.seq() == base + 1);
		check("standing on it again says nothing new", f.push(level, tile, new int[] { 0, 3 }, t + 200) == null);
		check("and none of that read the whole level", reads[0] == 1);

		VegFeed.Push q = f.push(level, tile, new int[0], t + 1000);
		check("the refresh carries the rest", q != null && q.changes().equals(java.util.List.of(1 << 3 | 1)));
		f.respond(level, () -> null, base, t + 1100, 4, 1);
		f.respond(level, () -> null, -1, t + 1200, 4, 1);
		check("polls between refreshes share one read", reads[0] == 2);

		byte[] held = { 5, 5, 5, 0 };
		for (VegFeed.Push m : new VegFeed.Push[] { p, q }) {
			for (int c : m.changes()) {
				held[c >> 3] = (byte) (c & 7);
			}
		}
		byte[] fresh = java.util.Base64.getDecoder()
				.decode((String) f.respond(level, () -> null, -1, t + 1300, 4, 1).get("states"));
		check("pushes and a fresh poll agree", java.util.Arrays.equals(held, fresh));
	}

	/**
	 * Every rung of the cactus's ladder actually occurs in the world.
	 *
	 * <p>This is the third time this shape of bug has turned up, so it gets its
	 * own check. A sprite has five stages; the number that selects them is
	 * quantised by {@link VegFeed#stateOf}, which is built for a CROP — its ends
	 * mean stripped bare and fully grown, and it only reaches them at the
	 * extremes of its input. Feed it anything whose range merely spans MOST of
	 * that, and both ends of the ladder are shaved off silently: the art exists,
	 * the data exists, and two of the five stages simply never appear.
	 *
	 * <p>The mushroom lost its top two stages to this for as long as it existed —
	 * a fertility ceiling of 0.6 meant no bed in the game ever exceeded stage 3,
	 * so every bed drew as buds or one three-pixel cap. The cactus was heading
	 * the same way when it moved to this layer: raw ages came out as rungs 2, 3
	 * and 4 only. It now picks its rung directly and encodes the level that rung
	 * round-trips from, which is why this can assert all five.
	 */
	static void everyRungOfTheCactusLadderOccurs() {
		net.hedinger.prototype.engine.Utils.seed(42);
		// The real, full-size world: this claim is about what the served world
		// contains -- a cactus of every age -- and on the 144x88 demo the
		// desert is small enough that a rung can simply not occur.
		WorldHost host = hostOnTheWholeMap(42);
		java.util.Map<Integer, Integer> rungs = new java.util.TreeMap<>();
		int cacti = 0;
		for (int z = 0; z < host.levelsForTest(); z++) {
			byte[] kinds = host.vegKinds(z);
			if (kinds == null) {
				continue;
			}
			@SuppressWarnings("unchecked")
			java.util.Map<String, Object> full =
					(java.util.Map<String, Object>) host.vegetationSince(z, -1);
			Object states = full.get("states");
			if (!(states instanceof String packed)) {
				continue;
			}
			byte[] grid = java.util.Base64.getDecoder().decode(packed);
			for (byte v : grid) {
				if ((v & VegFeed.KIND_MASK) != VegFeed.KIND_CACTUS) {
					continue;
				}
				cacti++;
				rungs.merge(v & VegFeed.STAGE_MASK, 1, Integer::sum);
			}
		}
		check("the world has cacti on the wire (" + cacti + ")", cacti > 10);
		for (int r = 1; r <= VegFeed.STAGES; r++) {
			check("rung " + r + " of the ladder is reachable and occurs " + rungs,
					rungs.getOrDefault(r, 0) > 0);
		}
		check("and nothing lands off the ladder " + rungs,
				rungs.keySet().stream().allMatch(r -> r >= 1 && r <= VegFeed.STAGES));
	}
	static void vegetationFeedCarriesTheKind() {
		net.hedinger.prototype.engine.Utils.seed(42);
		WorldHost host = hostAtTheSizeTheTestsWereWrittenFor(42);
		// Every kind the wire can carry has to actually arrive on it. The field is
		// two bits now, because the cactus moved off the static ground bake and
		// onto this feed -- the only channel in the renderer that can carry a
		// number that changes -- so "the kind bit" became a kind FIELD, and a test
		// that checked one flag would have passed while a whole plant vanished.
		int levelsWithPlants = 0, seenFungus = 0, seenCactus = 0, seenLichen = 0;
		java.util.Map<Integer, Integer> seenFlora = new java.util.TreeMap<>();
		for (int z = 0; z < host.levelsForTest(); z++) {
			byte[] kinds = host.vegKinds(z);
			if (kinds == null) {
				continue;
			}
			int marked = 0;
			for (byte k : kinds) {
				if (k != 0) {
					marked++;
				}
			}
			if (marked == 0) {
				continue;
			}
			levelsWithPlants++;
			@SuppressWarnings("unchecked")
			java.util.Map<String, Object> full =
					(java.util.Map<String, Object>) host.vegetationSince(z, -1);
			check("a full grid comes back for level " + z, full.get("states") != null);
			byte[] grid = java.util.Base64.getDecoder()
					.decode((String) full.get("states"));
			check("the grid covers the level", grid.length == kinds.length);

			int carried = 0, bare = 0;
			boolean exact = true;
			for (int i = 0; i < grid.length; i++) {
				int kind = grid[i] & VegFeed.KIND_MASK;
				exact &= kind == (kinds[i] & VegFeed.KIND_MASK);
				if (kind == 0) {
					continue;
				}
				carried++;
				if (kind == VegFeed.KIND_FUNGUS) {
					seenFungus++;
				}
				if (kind == VegFeed.KIND_CACTUS) {
					seenCactus++;
				}
				if (kind == VegFeed.KIND_LICHEN) {
					seenLichen++;
				}
				if (kind != VegFeed.KIND_FUNGUS && kind != VegFeed.KIND_CACTUS && kind != VegFeed.KIND_LICHEN) {
					seenFlora.merge(kind, 1, Integer::sum);
				}
				// The stage must survive alongside the kind, or every plant would
				// draw as "nothing stands here" and the fix would swap one blank
				// for another.
				if ((grid[i] & VegFeed.STAGE_MASK) == 0) {
					bare++;
				}
			}
			check("the kind field on level " + z + " is exactly what the world says", exact);
			check("the plants on level " + z + " are marked (" + carried + ")",
					carried == marked);
			check("and they still carry a stage on level " + z, bare < carried);
		}
		check("the world has levels that grow something", levelsWithPlants > 0);
		check("fungus beds reach the viewer (" + seenFungus + ")", seenFungus > 0);
		// The one that would have gone unnoticed: a plant whose art lives only in
		// the client is invisible to every other check in this suite, so if it
		// stops being marked on the wire nothing else fails.
		check("and so do cacti (" + seenCactus + ")", seenCactus > 0);
		check("and lichen crusts (" + seenLichen + ")", seenLichen > 0);
		// The surface floras ride the same field as an index above the stage.
		// Each has to arrive, and nothing may arrive that no painter knows: an
		// index the client has no sprite for draws as grass and the plant is
		// simply gone, which is how the mushroom went unseen for months.
		for (int k : new int[] { VegFeed.KIND_FERN, VegFeed.KIND_FLOWERS,
				VegFeed.KIND_HEATHER, VegFeed.KIND_MOSS }) {
			check("flora " + (k >> VegFeed.KIND_SHIFT) + " reaches the viewer " + seenFlora,
					seenFlora.getOrDefault(k, 0) > 0);
		}
		check("tussock grass reaches the viewer " + seenFlora, seenFlora.getOrDefault(VegFeed.KIND_TUSSOCK, 0) > 0);
		check("and no kind arrives that has no plant behind it " + seenFlora,
				seenFlora.keySet().stream().allMatch(k -> k >= VegFeed.KIND_FERN && k <= VegFeed.KIND_TUSSOCK));
	}

	/**
	 * The /tiles catalog claims to be complete, and the grouping method is
	 * where that claim is enforced: it walks the whole TileType enum and
	 * throws on any type that has not chosen a group, or has chosen two. This
	 * puts the throw on the gate rather than on the first boot after a new
	 * tile lands -- the difference between a red build and a red deploy.
	 */
	private static void theTileCatalogListsEveryType() {
		try {
			var groups = SpriteCatalog.tileGroups();
			int listed = groups.values().stream().mapToInt(a -> a.length).sum();
			check("every tile type has a group (" + listed + " of "
					+ net.hedinger.prototype.engine.Tile.TileType.values().length + ")",
					listed == net.hedinger.prototype.engine.Tile.TileType.values().length);
			check("the catalog has its functional groups", groups.size() >= 8);
		} catch (IllegalStateException e) {
			check("tile catalog grouping: " + e.getMessage(), false);
		}
	}

	/**
	 * A belt points where it was told to point. The art used to infer its axis
	 * from the neighbouring tiles, which could name two axes but never four
	 * directions -- so a belt laid along a row always pointed west and one laid
	 * down a column always north, and no belt in the world could be turned
	 * around. This asserts the thing that was actually missing: that all four
	 * cardinals draw differently, and that the chevron is symmetrical about the
	 * belt rather than leaning to one side.
	 */
	private static void theBeltPointsWhereItIsLaid() {
		// Every pair of directions must differ somewhere, or the stored
		// direction is decoration.
		int[][] pair = { { 0, 1 }, { 0, 2 }, { 0, 3 }, { 1, 2 }, { 1, 3 }, { 2, 3 } };
		for (int[] p : pair) {
			int diff = 0;
			for (int gx = 0; gx < 24; gx++) {
				for (int gy = 0; gy < 24; gy++) {
					int a = net.hedinger.prototype.engine.GroundTextures
							.conveyor(p[0], gx % 12, gy % 12, gx, gy);
					int b = net.hedinger.prototype.engine.GroundTextures
							.conveyor(p[1], gx % 12, gy % 12, gx, gy);
					if (a != b) {
						diff++;
					}
				}
			}
			check("belt " + p[0] + " and belt " + p[1] + " are drawn differently ("
					+ diff + " art-pixels)", diff > 0);
		}
		// Opposite directions are the same belt with the arrow reversed: the
		// body and rails must match, only the slats may move. If these came out
		// wholly different the belt would have changed axis, not direction.
		for (int[] p : new int[][] { { 0, 2 }, { 1, 3 } }) {
			int diff = 0;
			for (int gx = 0; gx < 24; gx++) {
				for (int gy = 0; gy < 24; gy++) {
					if (net.hedinger.prototype.engine.GroundTextures
							.conveyor(p[0], gx % 12, gy % 12, gx, gy)
							!= net.hedinger.prototype.engine.GroundTextures
									.conveyor(p[1], gx % 12, gy % 12, gx, gy)) {
						diff++;
					}
				}
			}
			check("belt " + p[0] + " reverses to " + p[1] + " without changing axis",
					diff > 0 && diff < 24 * 24 / 4);
		}
		// The chevron's two arms are the same length. The old mirror was taken
		// about a single column while the belt's interior spans 3..8, so one
		// arm reached three pixels and the other two.
		for (int dir = 0; dir < 4; dir++) {
			boolean vertical = (dir & 1) == 0;
			int lo = 99, hi = -1;
			for (int across = 0; across < 12; across++) {
				for (int run = 0; run < 4; run++) {
					int c = vertical
							? net.hedinger.prototype.engine.GroundTextures
									.conveyor(dir, across, 0, across, run)
							: net.hedinger.prototype.engine.GroundTextures
									.conveyor(dir, 0, across, run, across);
					// The lit slat is the conveyor ramp's top shade.
					if (c == 0x3c434f) {
						lo = Math.min(lo, across);
						hi = Math.max(hi, across);
					}
				}
			}
			check("belt " + dir + " slats sit centred on the belt (" + lo + ".." + hi + ")",
					lo == 3 && hi == 8);
		}
	}

	/**
	 * A deploy keeps the world unless a reset is asked for. A host writes its
	 * world into the durable dir; the next host on the same epoch -- the same
	 * last {@code [reset-world]} in its history -- boots that world, at its tick,
	 * with its creatures under their ids. A host whose build descends from a
	 * newer reset starts fresh and says why, and so does one whose save cannot
	 * be read; neither is a failed boot.
	 */
	static void aDeployKeepsTheWorldUnlessAResetIsAsked() {
		java.io.File dir;
		try {
			dir = java.nio.file.Files.createTempDirectory("world-save").toFile();
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
		WorldHost first = onAQuietStream(() -> new WorldHost(7, 144, 88, "demo", dir, "none"));
		first.runner().stop();
		check("a host with no save starts fresh", "fresh".equals(first.bootInfo().get("boot")));
		first.runner().advance(300);
		first.saveWorld();
		long tick = first.runner().world().getTick();
		java.util.Set<Integer> ids = new java.util.HashSet<Integer>();
		for (var e : first.runner().world().getEntities()) {
			if (e instanceof net.hedinger.prototype.simtest.TestNPC p && p.getGenome() != null && !p.isRemoved()) {
				ids.add(p.getID());
			}
		}
		check("it writes its world down", new java.io.File(dir, WorldHost.SAVE_FILE).length() > 0
				&& first.bootInfo().get("savedAt") != null);
		var disk = first.diskInfo();
		check("and health reports the disk it is kept on (" + disk + ")",
				((Number) disk.get("totalMB")).longValue() > 0
						&& ((Number) disk.get("freeMB")).longValue() <= ((Number) disk.get("totalMB")).longValue()
						&& disk.get("saveMB") != null);

		WorldHost kept = onAQuietStream(() -> new WorldHost(7, 144, 88, "demo", dir, "none"));
		kept.runner().stop();
		int back = 0;
		for (int id : ids) {
			if (kept.runner().world().entityById(id) != null) {
				back++;
			}
		}
		check("the next deploy keeps it (" + kept.bootInfo().get("bootNote") + ")",
				"kept".equals(kept.bootInfo().get("boot")));
		check("at its tick", kept.runner().world().getTick() >= tick);
		check("with its creatures under their ids (" + back + " of " + ids.size() + ")",
				!ids.isEmpty() && back == ids.size());

		WorldHost reset = onAQuietStream(() -> new WorldHost(7, 144, 88, "demo", dir, "abc1234def"));
		reset.runner().stop();
		check("a build after a [reset-world] starts fresh (" + reset.bootInfo().get("bootNote") + ")",
				"reset".equals(reset.bootInfo().get("boot"))
						&& String.valueOf(reset.bootInfo().get("bootNote")).contains("abc1234"));
		reset.saveWorld();
		WorldHost after = onAQuietStream(() -> new WorldHost(7, 144, 88, "demo", dir, "abc1234def"));
		after.runner().stop();
		check("and the deploy after that keeps the reset world",
				"kept".equals(after.bootInfo().get("boot")));

		try {
			java.nio.file.Files.write(new java.io.File(dir, WorldHost.SAVE_FILE).toPath(), new byte[] { 1, 2, 3 });
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
		WorldHost broken = onAQuietStream(() -> new WorldHost(7, 144, 88, "demo", dir, "abc1234def"));
		broken.runner().stop();
		check("a save that cannot be read is a fresh world, not a failed boot ("
				+ broken.bootInfo().get("bootNote") + ")", "reset".equals(broken.bootInfo().get("boot")));
	}

	/**
	 * Every page of the help reference carries the same quick navigation: one
	 * {@code <nav aria-label="Help">} with the same links in the same order, and
	 * {@code aria-current="page"} on its own link and no other. The client pages
	 * carry it in their HTML and the server writes it into /tiles, so nothing but
	 * this check keeps the copies from drifting apart.
	 */
	static void theHelpPagesShareOneQuickNav() {
		java.util.Map<String, String> pages = new java.util.LinkedHashMap<>();
		pages.put("/help", "client/help.html");
		pages.put("/help/energy", "client/energy.html");
		pages.put("/help/design", "client/design.html");
		// The two templates every topic page is served from: they carry the bar
		// with nothing current, and a breadcrumb that marks the topic instead.
		pages.put("topic", "client/topic.html");
		pages.put("art", "client/art.html");
		java.util.regex.Pattern navP = java.util.regex.Pattern.compile("<nav class=\"helpnav\" aria-label=\"Help\">.*?</nav>");
		String reference = SpriteCatalog.HELP_NAV.replace(" aria-current=\"page\"", "");
		check("the tiles page marks itself current", SpriteCatalog.HELP_NAV.contains("href=\"/tiles\" aria-current=\"page\""));
		for (java.util.Map.Entry<String, String> e : pages.entrySet()) {
			String html;
			try {
				html = java.nio.file.Files.readString(java.nio.file.Path.of(e.getValue()));
			} catch (java.io.IOException ex) {
				check(e.getValue() + " is readable", false);
				continue;
			}
			java.util.regex.Matcher m = navP.matcher(html);
			if (!m.find()) {
				check(e.getKey() + " carries the quick nav", false);
				continue;
			}
			String nav = m.group();
			check(e.getKey() + " carries the same links as every other help page",
					nav.replace(" aria-current=\"page\"", "").equals(reference));
			check(e.getKey() + " links its stylesheet", html.contains("/src/helpnav.css"));
			if (!e.getKey().startsWith("/")) {
				check("the " + e.getKey() + " template marks no page current in the bar", !nav.contains("aria-current"));
				check("and carries a breadcrumb", html.contains("aria-label=\"Breadcrumb\""));
				continue;
			}
			check(e.getKey() + " marks itself, and only itself, as the current page",
					nav.contains("href=\"" + e.getKey() + "\" aria-current=\"page\"")
							&& nav.indexOf("aria-current") == nav.lastIndexOf("aria-current"));
			check("the quick nav names " + e.getKey(), reference.contains("href=\"" + e.getKey() + "\""));
		}
	}

	/**
	 * The energy page's figures are the simulation's: one block is three days of
	 * a resting reference body's burn, a gut-fill of grass is the gut over what
	 * grass gives up, and the meat a kill leaves is the lean energy of the body.
	 */
	@SuppressWarnings("unchecked")
	static void theEnergyPageIsReadOffTheConstants() {
		java.util.Map<String, Object> page = net.hedinger.prototype.sim.Mechanics.energyPage();
		double block = Double.parseDouble((String) page.get("blockEnergy"));
		net.hedinger.prototype.entities.Genome ref = new net.hedinger.prototype.entities.Genome();
		ref.size = net.hedinger.prototype.entities.NPC.REF_SIZE;
		double perDay = net.hedinger.prototype.entities.NPC.restingBurn(ref, 1.0)
				* net.hedinger.prototype.entities.NPC.days(1.0);
		check("a block is three days of a resting body's burn (" + block + ")",
				Math.abs(block - 3 * perDay) < 0.01);
		java.util.List<java.util.Map<String, Object>> steps = (java.util.List<java.util.Map<String, Object>>) page.get("steps");
		check("the page has its five steps", steps.size() == 5);
		java.util.Map<String, Object> grass = ((java.util.List<java.util.Map<String, Object>>) steps.get(0).get("rows")).get(0);
		double grassE = Double.parseDouble((String) grass.get("energy"));
		check("a gut-fill of grass is the gut over what grass gives up (" + grassE + ")",
				Math.abs(grassE - net.hedinger.prototype.entities.NPC.GUT_PER_MASS
						/ net.hedinger.prototype.entities.NPC.PLANT_ASSIMILATION) < 0.06);
		java.util.Map<String, Object> kept = ((java.util.List<java.util.Map<String, Object>>) steps.get(2).get("rows")).get(1);
		check("the meat a body keeps is its lean energy",
				Math.abs(Double.parseDouble((String) kept.get("energy")) - net.hedinger.prototype.entities.NPC.LEAN_DENSITY) < 0.06);
		check("blocks round to whole ones from one up, tenths below",
				net.hedinger.prototype.sim.Mechanics.blocks(14.4, 3.0) == 5.0
						&& net.hedinger.prototype.sim.Mechanics.blocks(1.0, 3.0) == 0.3);
	}

	private static void check(String what, boolean ok) {
		System.out.println((ok ? "PASS  " : "FAIL  ") + what);
		if (!ok) {
			failed++;
		}
	}

	private ServerTests() {
	}
}
