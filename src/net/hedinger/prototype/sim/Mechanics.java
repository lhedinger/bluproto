package net.hedinger.prototype.sim;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.hedinger.prototype.engine.PheromoneCloud;
import net.hedinger.prototype.entities.AgentIO;
import net.hedinger.prototype.entities.Brain;
import net.hedinger.prototype.entities.Genome;
import net.hedinger.prototype.entities.Sound;
import net.hedinger.prototype.engine.Tile;
import net.hedinger.prototype.entities.NPC;
import net.hedinger.prototype.simtest.TestNPC;

/**
 * The world's rules, written down by reading the rules themselves.
 *
 * <p>Every number this class publishes is either a live constant of the running
 * simulation or a figure <em>computed</em> from those constants by the same
 * arithmetic the simulation uses. Nothing here is transcribed. That is the whole
 * point: a hand-written page saying "a reference creature lasts six minutes"
 * becomes a lie the moment somebody tunes {@link NPC#BASAL_RATE}, and
 * nothing fails when it does. A page that divides glycogen by the burn rate
 * cannot be wrong, only out of date by one deploy.
 *
 * <p>The prose is the exception — it explains <em>why</em> a rule is shaped the
 * way it is, which no constant can be read off — so it is deliberately written
 * to describe relationships ("burn grows with mass^0.75") rather than values
 * ("a size-12 creature burns 0.0007"). Values live in the tables.
 *
 * <p>Served as JSON one topic at a time ({@code /help/topic/<id>}) and rendered by the help
 * page.
 */
public final class Mechanics {

	private Mechanics() {
	}

	/** Ticks the world runs per wall-clock second. */
	private static final double TPS = SimulationRunner.TICKS_PER_SECOND;

	/** Body sizes the worked tables step through: the genome's floor, the model's
	 *  reference body, and the genome's ceiling, with two stops between. */
	private static final double[] SAMPLE_SIZES = {
		Genome.SIZE_MIN, NPC.REF_SIZE, 12, 16, Genome.SIZE_MAX,
	};

	/** Speeds the movement table steps through, in tiles/tick. The founder speed
	 *  (0.05) is the anchor the movement price was set against. */
	private static final double[] SAMPLE_SPEEDS = {0.01, 0.025, 0.05, 0.1, 0.2, Genome.SPEED_MAX};

	/**
	 * The main {@code /help} page: the world's shared rules — time, what food is
	 * worth, and the two broadcast media (sound and smell). What a single BODY
	 * costs to run lives on {@link #bodyPage()}, and what a lineage inherits —
	 * genes, minds, senses and acts — on {@link #genomePage()}: three pages, one
	 * subject each, cross-linked by the client.
	 */
	public static List<Map<String, Object>> sections() {
		List<Map<String, Object>> out = new ArrayList<>();
		out.add(time());
		out.add(food());
		out.add(hearing());
		out.add(pheromones());
		out.add(climate());
		return out;
	}

	private static Map<String, Object> climate() {
		Map<String, Object> s = section("climate", "Light, temperature and humidity",
				"Three fields lie over every tile, computed from the ground alone. Light falls "
				+ "from the open sky, drops through holes and ramp mouths to the floor below, and "
				+ "fades along passages and through cover; rock stops it. Temperature is one "
				+ "Mediterranean mean, cooler up and steady below ground, with vents and the "
				+ "facility's plant as local sources. Humidity rises near water, and sun and heat "
				+ "dry it, so shade is moister than open ground. There is no day or season: a "
				+ "field changes only when its tile does.");
		rows(s,
				row("Full sun", num(net.hedinger.prototype.engine.Climate.LIGHT_SKY), "light",
						"Open ground under the sky."),
				row("Light, per tile of air", num(net.hedinger.prototype.engine.Climate.LIGHT_FALLOFF), "x",
						"Kept per step along a passage underground."),
				row("Light, entering cover", num(net.hedinger.prototype.engine.Climate.LIGHT_THROUGH_COVER), "x",
						"Extra loss in thicket, reeds and tall grass, and under a canopy, so a thicket is shade."),
				row("A lit grating", num(net.hedinger.prototype.engine.Climate.LIGHT_GRATE), "light",
						"The facility's own small source."),
				row("The ground", num(net.hedinger.prototype.engine.Climate.TEMP_SURFACE), "deg C",
						"The same everywhere on the surface."),
				row("Per storey above", num(net.hedinger.prototype.engine.Climate.TEMP_LAPSE), "deg C", ""),
				row("Below ground", num(net.hedinger.prototype.engine.Climate.TEMP_UNDERGROUND), "deg C",
						"The rock holds the region's mean."),
				row("Per storey deeper", num(net.hedinger.prototype.engine.Climate.TEMP_DEPTH), "deg C", ""),
				row("A geothermal vent", "+" + num(net.hedinger.prototype.engine.Climate.VENT_HEAT), "deg C",
						"At its mouth."),
				row("The heat exchanger", "+" + num(net.hedinger.prototype.engine.Climate.EXCHANGER_HEAT), "deg C",
						"At the grille."),
				row("The coolant run", "-" + num(net.hedinger.prototype.engine.Climate.COOLANT_CHILL), "deg C",
						"At the pipe."),
				row("Warmth, per tile of air", num(net.hedinger.prototype.engine.Climate.TEMP_FALLOFF), "x",
						"Only the strongest source at a tile counts; sources do not add."),
				row("Dry ground", num(net.hedinger.prototype.engine.Climate.HUMID_SURFACE), "humidity",
						"The surface far from water."),
				row("A cave", num(net.hedinger.prototype.engine.Climate.HUMID_CAVE), "humidity",
						"Plus " + num(net.hedinger.prototype.engine.Climate.HUMID_DEPTH)
						+ " per storey deeper."),
				row("Open water", num(net.hedinger.prototype.engine.Climate.HUMID_WATER), "humidity",
						"Shallows " + num(net.hedinger.prototype.engine.Climate.HUMID_SHALLOWS) + ", reeds "
						+ num(net.hedinger.prototype.engine.Climate.HUMID_REEDS) + ", mud "
						+ num(net.hedinger.prototype.engine.Climate.HUMID_MUD) + "."),
				row("Moisture, per tile of air", num(net.hedinger.prototype.engine.Climate.HUMID_FALLOFF), "x", ""),
				row("What full sun takes", pct(net.hedinger.prototype.engine.Climate.HUMID_SUN_DRY), "of humidity",
						"Shade keeps it."),
				row("What each degree of heat takes", pct(net.hedinger.prototype.engine.Climate.HUMID_HEAT_DRY),
						"of humidity per deg C", "Above the ground's temperature; each degree below adds as much."));
		return s;
	}

	/**
	 * The {@code /help/body} page: the body as physics — mass and the books it
	 * scales, the prices of living and moving, and the hard constraints no mind
	 * can override. The body is where the genome's numbers become matter, and
	 * matter has a veto.
	 */
	public static List<Map<String, Object>> bodyPage() {
		List<Map<String, Object>> out = new ArrayList<>();
		out.add(mass());
		out.add(glycogen());
		out.add(resting());
		out.add(moving());
		out.add(growth());
		out.add(breeding());
		out.add(thirst());
		out.add(carrying());
		out.add(veto());
		return out;
	}

	/**
	 * The {@code /help/energy} page: where the energy in the world goes, from
	 * grass through a grazer's gut and stores to the hunters, scavengers and
	 * parasites that live on it, for a reference body. Every amount is computed
	 * here from the constants the simulation runs on, and handed to the client
	 * as energy and as blocks: one block is {@link #ENERGY_BLOCK_DAYS} days of a
	 * resting reference body's burn, a unit for the eye and not the
	 * simulation's own.
	 */
	public static Map<String, Object> energyPage() {
		Genome ref = new Genome();
		ref.size = NPC.REF_SIZE;
		double m = 1.0; // the reference body's mass
		double perDay = NPC.restingBurn(ref, m) * NPC.days(1.0);
		double block = ENERGY_BLOCK_DAYS * perDay;
		double lean = NPC.LEAN_DENSITY * m;
		double build = lean * NPC.SYNTHESIS_COST;
		double gut = NPC.GUT_PER_MASS * m;
		double grass = gut / NPC.PLANT_ASSIMILATION;
		double glycogen = NPC.GLYCOGEN_PER_MASS * m;
		double fat = NPC.FAT_CAP * m * NPC.FAT_DENSITY;
		double young = NPC.birthMass(NPC.REF_SIZE, ref.birthSize) * NPC.LEAN_DENSITY * NPC.SYNTHESIS_COST;
		double endow = ref.reproCostFraction * glycogen;
		double fresh = NPC.FRESH_SHARE * lean;
		double scav = (1 - NPC.FRESH_SHARE) * NPC.SCAVENGER_SHARE * lean;
		double point = lean / TestNPC.FULL_BODY_HEALTH;
		double drunk = point * TestNPC.PARA_BITE * NPC.days(1.0) / (double) TestNPC.PARA_BITE_PERIOD;
		double whole = point * TestNPC.FULL_BODY_HEALTH;

		List<Map<String, Object>> steps = new ArrayList<>();
		steps.add(step("eat", "A grazer eats grass",
				"One gut-fill. Grass gives up only " + pct(NPC.PLANT_ASSIMILATION) + " of its energy; the "
				+ "rest passes through and fertilises the ground where the grazer fed.",
				eRow("Grass eaten", grass, block, null, part("grass", grass)),
				eRow("Into the gut", gut, block, null, part("gut", gut)),
				eRow("Dung", grass - gut, block, "back to the soil", part("dung", grass - gut))));
		steps.add(step("stores", "Digestion fills the stores",
				"The gut empties into the body. A fertilised womb takes " + pct(NPC.WOMB_SHARE)
				+ " of it first; the rest goes to glycogen, the action budget, and then to fat, the "
				+ "long store. Hollow blocks are what each store can hold.",
				eRow("Gut", gut, block, "holds", hollow("gut", gut)),
				eRow("Glycogen", glycogen, block, "holds", hollow("glycogen", glycogen)),
				eRow("Fat", fat, block, "holds, at most", hollow("fat", fat)),
				eRow("Womb, one young", young + endow, block, "its body, then its starting energy",
						part("womb", young), part("glycogen", endow)),
				eRow("Living, three days", ENERGY_BLOCK_DAYS * perDay, block, "at rest; moving costs more",
						part("lost", ENERGY_BLOCK_DAYS * perDay))));
		steps.add(step("build", "Building a body",
				"Tissue costs more to build than it holds: " + round(NPC.SYNTHESIS_COST, 2)
				+ " times its energy, the rest lost as heat.",
				eRow("Paid to grow the body", build, block, null, part("meat", lean), part("lost", build - lean)),
				eRow("Kept as meat", lean, block, null, part("meat", lean))));
		steps.add(step("kill", "A kill feeds hunters and scavengers",
				"A lean grazer's meat splits three ways. Fat on the body, when there is any, goes "
				+ "half to the fresh meat and half to the scavengers' share.",
				eRow("Fresh meat, to the hunter", fresh, block, null, part("meat", fresh)),
				eRow("The hunter absorbs", fresh * NPC.FLESH_ASSIMILATION, block,
						pct(NPC.FLESH_ASSIMILATION) + " of it", part("meat", fresh * NPC.FLESH_ASSIMILATION)),
				eRow("The scavengers' share", scav, block, null, part("rot", scav)),
				eRow("Rots away", lean - fresh - scav, block, null, part("lost", lean - fresh - scav)),
				eRow("A fat grazer adds", fat, block, "at most, half to each",
						part("meat", fat / 2), part("rot", fat / 2))));
		steps.add(step("drink", "Parasites drink a living host",
				"A parasite riding a grazer drinks a point of its health every "
				+ round(TestNPC.PARA_BITE_PERIOD / (double) NPC.days(1.0) * 24, 1) + " hours. Each point "
				+ "is a hundredth of the host's meat, and the parasite keeps "
				+ pct(TestNPC.PARASITE_ASSIMILATION) + " of it. The host mends at the same price, out "
				+ "of its glycogen.",
				eRow("Taken from the host, a day", drunk, block, null, part("parasite", drunk)),
				eRow("Kept by the parasite, a day", drunk * TestNPC.PARASITE_ASSIMILATION, block, null,
						part("parasite", drunk * TestNPC.PARASITE_ASSIMILATION)),
				eRow("A whole host's health", whole, block, "kept by the parasite, then egested",
						part("parasite", whole * TestNPC.PARASITE_ASSIMILATION),
						part("lost", whole * (1 - TestNPC.PARASITE_ASSIMILATION)))));

		Map<String, Object> out = new LinkedHashMap<>();
		out.put("blockEnergy", round(block, 2));
		out.put("blockDays", ENERGY_BLOCK_DAYS);
		out.put("steps", steps);
		List<Map<String, String>> src = new ArrayList<>();
		src.add(Map.of("name", "PLANT_DENSITY", "value", num(NPC.PLANT_DENSITY) + " per unit of grass"));
		src.add(Map.of("name", "FUNGUS_DENSITY", "value", num(NPC.FUNGUS_DENSITY) + " per unit of fungus"));
		src.add(Map.of("name", "PLANT_ASSIMILATION", "value", pct(NPC.PLANT_ASSIMILATION)));
		src.add(Map.of("name", "LEAN_DENSITY", "value", round(NPC.LEAN_DENSITY, 2) + " per mass"));
		src.add(Map.of("name", "FLESH_ASSIMILATION", "value", pct(NPC.FLESH_ASSIMILATION)));
		src.add(Map.of("name", "FAT_DENSITY", "value", round(NPC.FAT_DENSITY, 2) + " per mass"));
		src.add(Map.of("name", "SYNTHESIS_COST", "value", "×" + round(NPC.SYNTHESIS_COST, 2)));
		src.add(Map.of("name", "GUT_PER_MASS", "value", num(NPC.GUT_PER_MASS)));
		src.add(Map.of("name", "GLYCOGEN_PER_MASS", "value", num(NPC.GLYCOGEN_PER_MASS)));
		src.add(Map.of("name", "FAT_CAP", "value", pct(NPC.FAT_CAP) + " of lean mass"));
		src.add(Map.of("name", "WOMB_SHARE", "value", pct(NPC.WOMB_SHARE) + " of digestion"));
		src.add(Map.of("name", "FRESH_SHARE", "value", pct(NPC.FRESH_SHARE)));
		src.add(Map.of("name", "SCAVENGER_SHARE", "value", pct(NPC.SCAVENGER_SHARE) + " of the rest"));
		src.add(Map.of("name", "PARASITE_ASSIMILATION", "value", pct(TestNPC.PARASITE_ASSIMILATION)));
		src.add(Map.of("name", "resting burn", "value", round(perDay, 2) + " a day, reference body"));
		out.put("sources", src);
		return out;
	}

	/** One block, in days of a resting reference body's burn. */
	public static final int ENERGY_BLOCK_DAYS = 3;

	private static Map<String, Object> step(String id, String title, String note, Map<String, Object>... rows) {
		Map<String, Object> s = new LinkedHashMap<>();
		s.put("id", id);
		s.put("title", title);
		s.put("note", note);
		s.put("rows", List.of(rows));
		return s;
	}

	/** A row: its label, its energy, and its parts in blocks. */
	private static Map<String, Object> eRow(String label, double energy, double block, String sub,
			Object[]... parts) {
		Map<String, Object> r = new LinkedHashMap<>();
		r.put("label", label);
		r.put("energy", round(energy, 1));
		if (sub != null) {
			r.put("sub", sub);
		}
		// Rounded along the row, not part by part: each part gets the blocks the
		// running total gains, so the parts always add up to the row's own total.
		// Rounded one by one, the 42.9 a body costs to grow showed 11 + 4 = 15
		// blocks for what is 14.
		List<Map<String, Object>> ps = new ArrayList<>();
		double cum = 0;
		for (Object[] p : parts) {
			Map<String, Object> q = new LinkedHashMap<>();
			q.put("kind", p[0]);
			double before = blocks(cum, block);
			cum += (double) p[1];
			q.put("blocks", Math.round((blocks(cum, block) - before) * 10) / 10.0);
			if ((boolean) p[2]) {
				q.put("hollow", true);
			}
			ps.add(q);
		}
		r.put("parts", ps);
		return r;
	}

	private static Object[] part(String kind, double energy) {
		return new Object[] { kind, energy, false };
	}

	private static Object[] hollow(String kind, double energy) {
		return new Object[] { kind, energy, true };
	}

	/** Energy as blocks: whole blocks from one up, a tenth of one below it. */
	public static double blocks(double energy, double block) {
		double b = energy / block;
		return b >= 1 ? Math.round(b) : Math.round(b * 10) / 10.0;
	}

	/**
	 * The {@code /help/genome} page: everything a lineage inherits — the trait
	 * vector, its appetites and temperament, how heredity mixes it, the four
	 * authored clades with their built-in reflexes, and the mind contract
	 * (program, senses, acts, intents) the evolvable behaviour runs on.
	 */
	public static List<Map<String, Object>> genomePage() {
		List<Map<String, Object>> out = new ArrayList<>();
		out.add(genes());
		out.add(dispositions());
		out.add(heredity());
		out.add(clades());
		out.add(minds());
		out.add(senses());
		out.add(acts());
		out.add(intents());
		return out;
	}

	/** Every documented section across the three pages, for the pin that checks
	 *  completeness and arithmetic — the union is what must cover the surfaces. */
	public static List<Map<String, Object>> allSections() {
		List<Map<String, Object>> out = new ArrayList<>(sections());
		out.addAll(bodyPage());
		out.addAll(genomePage());
		return out;
	}

	/**
	 * The reference by topic: one page per section, grouped by area for the
	 * index at /help. Each group lists its topics in reading order; every
	 * section belongs to exactly one group (TheReferenceIsOnePagePerTopic).
	 */
	public static final String[][][] TOPIC_GROUPS = {
			{ { "The body" }, { "mass", "food", "metabolism", "glycogen", "movement", "needs", "growth",
					"breeding", "carrying", "constraints" } },
			{ { "The mind" }, { "minds", "senses", "acts", "intents" } },
			{ { "Heredity" }, { "genome", "dispositions", "heredity", "clades" } },
			{ { "The world" }, { "time", "climate", "hearing", "pheromones" } },
	};

	/** One topic's section, or null when there is no such topic. */
	public static Map<String, Object> topic(String id) {
		for (Map<String, Object> s : allSections()) {
			if (s.get("id").equals(id)) {
				return s;
			}
		}
		return null;
	}

	/** The index: each group's title and its topics' ids, titles and first
	 *  sentence, in reading order. */
	public static List<Map<String, Object>> topicIndex() {
		Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
		for (Map<String, Object> s : allSections()) {
			byId.put((String) s.get("id"), s);
		}
		List<Map<String, Object>> out = new ArrayList<>();
		for (String[][] g : TOPIC_GROUPS) {
			Map<String, Object> group = new LinkedHashMap<>();
			group.put("title", g[0][0]);
			List<Map<String, String>> topics = new ArrayList<>();
			for (String id : g[1]) {
				Map<String, Object> s = byId.get(id);
				if (s == null) {
					throw new IllegalStateException("no section " + id);
				}
				topics.add(Map.of("id", id, "title", (String) s.get("title"),
						"summary", firstSentence((String) s.get("intro"))));
			}
			group.put("topics", topics);
			out.add(group);
		}
		return out;
	}

	/** The first sentence of a text, for an index line. */
	static String firstSentence(String text) {
		int end = text.indexOf(". ");
		String first = end < 0 ? text : text.substring(0, end + 1);
		return first.split("\n\n")[0].trim();
	}

	// --- the sections ---------------------------------------------------------

	private static Map<String, Object> time() {
		Map<String, Object> s = section("time", "Time",
				"The world runs on ticks. Every rate in this reference is per tick; seconds are "
				+ "derived for the reader and never stored. Nothing uses wall-clock time, so the "
				+ "same seed and command log replay the same world exactly.");
		rows(s,
				row("Tick rate", num(TPS), "ticks/s", "The simulation's step."),
				row("A second", num(TPS), "ticks", ""),
				row("A minute", num(TPS * 60), "ticks", ""),
				row("Tick budget", round(1000.0 / TPS, 1), "ms", "What one step has to fit in."));
		return s;
	}

	private static Map<String, Object> mass() {
		Map<String, Object> s = section("mass", "Body size, and the mass it implies",
				"Body mass sets every energy scale. Mass is the genome's size over the "
				+ "reference size, so a reference body has mass 1.0. Glycogen, burn, movement "
				+ "cost, carcass value and rot time are all powers of mass, so one constant "
				+ "scales the whole economy.");
		rows(s,
				row("Reference size", num(NPC.REF_SIZE), "", "Mass 1.0."),
				row("Smallest genome", num(Genome.SIZE_MIN), "",
						"mass " + round(Genome.SIZE_MIN / NPC.REF_SIZE, 2)),
				row("Largest genome", num(Genome.SIZE_MAX), "",
						"mass " + round(Genome.SIZE_MAX / NPC.REF_SIZE, 2)),
				row("Mass", "size ÷ " + num(NPC.REF_SIZE), "", "Linear in size."));
		return s;
	}

	private static Map<String, Object> glycogen() {
		Map<String, Object> s = section("glycogen", "The glycogen store",
				"Glycogen is the action budget: what a body can do now. Hunger is a separate "
				+ "need. The store scales with the adult mass a creature grows into, so a "
				+ "juvenile is not penalised for being young. Eating fills the gut, and "
				+ "regeneration turns the gut's contents into glycogen one for one, so a body "
				+ "never banks more than it ate.");
		rows(s,
				row("Glycogen store", num(NPC.GLYCOGEN_PER_MASS) + " × mass", "energy",
						"Reference body: " + round(NPC.GLYCOGEN_PER_MASS, 2)),
				row("Founders hold", pct(TestNPC.FOUNDER_FRACTION), "of glycogen",
						"World-seeded founders only, below the breeding line. A born body holds "
						+ "what its parents gave it, with no ceiling."),
				row("Regenerates", num(NPC.ASSIMILATION_RATE)
						+ " × mass^0.75 × efficiency × satiation × vigor", "energy/tick",
						"satiation = 1 − the worse of hunger and thirst; vigor = health/100. "
						+ "Each unit made drains a unit from the gut."),
				row("Exertion", "full up to " + num(NPC.EXERTION_WALK) + " × basal of travel, then "
						+ num(NPC.EXERTION_WALK) + " × basal ÷ travel", "of regeneration",
						"Full rate up to the reference pace, then it falls in proportion. A walk "
						+ "lives on the gut; a run spends the store."),
				row("Exhaustion floor", pct(NPC.EXHAUSTION), "of glycogen",
						"Below it the body collapses: it can only crawl, at " + pct(NPC.CRAWL_SPEED)
						+ " of top speed."),
				row("Glycogen empty", "collapse, not death", "",
						"Recoverable. Only health decides death."));
		return s;
	}

	private static Map<String, Object> resting() {
		Map<String, Object> s = section("metabolism", "Resting metabolism",
				"A still body burns energy every tick. The burn follows Kleiber's law, "
				+ "mass^0.75, so a big body burns less per unit of mass and fasts longer. A "
				+ "heritable efficiency gene scales it.\n\n"
				+ "Sight and turn rate add to the burn in proportion to how far they sit above "
				+ "a reference genome, and save below it, down to a floor. A longer brain costs "
				+ "time, not energy: it runs at two instructions per tick.");
		rows(s,
				row("Resting burn", num(NPC.BASAL_RATE) + " × mass^0.75 × efficiency",
						"energy/tick", "Before capability surcharges."),
				row("Reference burn", sci(NPC.BASAL_RATE), "energy/tick",
						"At mass 1.0, average genome, reference capabilities."),
				row("Efficiency", "genome metabolism ÷ " + num(NPC.META_REF), "",
						"1.0 for an average genome; heritable."),
				row("Sight surcharge", sci(NPC.PERCEPTION_BURN)
						+ " × mass^0.75 × (los×fov − " + round(NPC.REF_SIGHT, 1) + ")",
						"energy/tick", "Keen eyes cost more; poor eyes save."),
				row("Agility surcharge", sci(NPC.AGILITY_BURN) + " × mass^0.75 × (turn − "
						+ num(NPC.REF_TURN) + ")", "energy/tick", "A quicker turn costs more."),
				row("Burn floor", pct(NPC.CAPABILITY_FLOOR) + " of the base", "",
						"Savings cannot take the burn to zero."));
		List<List<String>> t = new ArrayList<>();
		for (double size : SAMPLE_SIZES) {
			double m = size / NPC.REF_SIZE;
			double cap = NPC.GLYCOGEN_PER_MASS * m;
			double burn = NPC.BASAL_RATE * Math.pow(m, 0.75);
			double ticks = cap / burn;
			t.add(List.of(num(size), round(m, 2), round(cap, 2), sci(burn),
					num(Math.round(ticks)), round(ticks / TPS / 60, 1)));
		}
		table(s, "How long full glycogen lasts a still body. The store grows with mass and the "
				+ "burn with mass^0.75, so bigger bodies fast longer.",
				List.of("Size", "Mass", "Glycogen store", "Burn/tick", "Ticks unfed", "Minutes unfed"),
				t);
		return s;
	}

	private static Map<String, Object> moving() {
		Map<String, Object> s = section("movement", "The price of moving",
				"A body pays the square of the distance it covers in a tick, so double the "
				+ "pace costs four times as much. Only ground actually covered is charged: a "
				+ "step into a wall costs nothing. Anything carried counts as extra mass.");
		rows(s,
				row("Movement cost", num(NPC.TRANSPORT_COST)
						+ " × efficiency × (mass + load) × step²", "energy/tick", ""),
				row("Fastest genome", num(Genome.SPEED_MAX), "tiles/tick",
						round(Genome.SPEED_MAX * TPS, 1) + " tiles/s"),
				row("Standing still", "0", "energy/tick",
						"Even under a load: weight is charged per step."));
		List<List<String>> t = new ArrayList<>();
		double rest = NPC.BASAL_RATE;
		for (double v : SAMPLE_SPEEDS) {
			double cost = NPC.TRANSPORT_COST * 1.0 * v * v;
			t.add(List.of(round(v, 3), round(v * TPS, 2), sci(cost), round(cost / rest, 2) + "×",
					round(NPC.GLYCOGEN_PER_MASS / (rest + cost) / TPS / 60, 1)));
		}
		table(s, "A reference-mass body with no load, at each pace. Near the founder speed of "
				+ "0.05, moving costs about as much as resting; above it, travel dominates.",
				List.of("Speed (tiles/tick)", "Tiles/s", "Move cost/tick", "× resting burn",
						"Minutes on full glycogen"),
				t);
		return s;
	}

	private static Map<String, Object> food() {
		double refBody = TestNPC.LEAN_DENSITY;
		Map<String, Object> s = section("food", "What food is worth",
				"Grass is everywhere and poor. Meat is rich and scarce, and a carcass is worth "
				+ "what the living body was worth, so a scavenger gets the same meal as a hunter. "
				+ "A parasite rides a bigger living host and drains its health; each point is "
				+ "worth its share of the host's mass.\n\n"
				+ "A meal's worth scales with the eaten body's mass. Corpses are eaten in bites "
				+ "over many ticks, so a carcass draws a crowd. Flesh crosses the gut nearly "
				+ "whole and most plant matter passes through, so a grazer eats all day and a "
				+ "hunter eats once. What does not cross drops where the animal fed.");
		rows(s,
				row("Grass", num(NPC.PLANT_DENSITY), "energy per unit grazed",
						"Poor, but it does not run away. "
						+ round(NPC.PLANT_DENSITY * NPC.PLANT_ASSIMILATION, 3) + " of it crosses the gut."),
				row("Fungus", num(NPC.FUNGUS_DENSITY), "energy per unit grazed",
						"The caves' plant: richer than grass, slower to regrow, and needs no "
						+ "light. " + round(NPC.FUNGUS_DENSITY * NPC.PLANT_ASSIMILATION, 3)
						+ " of it crosses the gut."),
				row("Absorbed", pct(NPC.PLANT_ASSIMILATION) + " of plant, "
						+ pct(NPC.FLESH_ASSIMILATION) + " of flesh", "of what is swallowed",
						NPC.EGESTA_FERTILITY > 0
								? "The rest is egesta. It fertilises the tile it was eaten on at "
										+ num(NPC.EGESTA_FERTILITY) + " per unit."
								: "The rest is egesta. Dung is off: it fertilises nothing."),
				row("A whole carcass", num(TestNPC.LEAN_DENSITY) + " × the dead body's mass",
						"energy, if every mouth got its share", "Reference-mass body: " + round(refBody, 2)
						+ ", of which " + round(refBody * NPC.FLESH_ASSIMILATION, 2) + " is absorbed."
						+ " " + pct((1 - NPC.FRESH_SHARE) * (1 - NPC.SCAVENGER_SHARE)) + " of it is bone and worth nothing."),
				row("What a body is made of", pct(NPC.FRESH_SHARE) + " fresh meat, "
						+ pct((1 - NPC.FRESH_SHARE) * NPC.SCAVENGER_SHARE) + " decayed meat, "
						+ pct((1 - NPC.FRESH_SHARE) * (1 - NPC.SCAVENGER_SHARE)) + " bone", "of the mass at death",
						"Fresh meat feeds hunters, decayed meat feeds scavengers, bone feeds nobody. "
						+ "Every mouth takes fresh meat first. A bite on a living animal wounds it "
						+ "and feeds nobody."),
				row("A bite of carrion", pct(TestNPC.CARRION_BITE), "of the body per tick",
						"~" + Math.round(1 / TestNPC.CARRION_BITE) + " ticks ("
						+ round(1 / TestNPC.CARRION_BITE / TPS, 1) + " s) to strip a whole body; "
						+ "the edible " + pct(NPC.FRESH_SHARE + (1 - NPC.FRESH_SHARE) * NPC.SCAVENGER_SHARE) + " go in proportion."),
				row("Fresh meat", "spoils on its own, slowly then fast", "by mass",
						"About " + num(NPC.FRESH_TICKS) + " ticks ("
						+ round(NPC.FRESH_TICKS / (double) NPC.DAY, 1) + " days) on a reference body, "
						+ "longer on a heavier one. What spoils becomes decayed meat. A bite does not "
						+ "speed the spoiling of what is left. Decay starts once the fresh meat is gone."),
				row("Warm air, on a carcass", num(NPC.ROT_Q10), "x per 10 deg C over the floor's own",
						"Spoilage and rot change by this factor per 10 deg C the air is above or below "
						+ "the floor's own temperature (Q10). Read once, where the body fell."),
				row("Dry air, on a carcass", num(NPC.ROT_DRY_SLOW), "of the clock at zero humidity",
						"The clock runs at full rate in saturated air and at this share in dry air, "
						+ "linear between, relative to the floor's own air. It combines with the "
						+ "warm-air term; read once."),
				row("Freezing air, on a carcass", "below " + num(NPC.FREEZING), "deg C at the body",
						"A body that falls in freezing air does not spoil or rot. Read once, where "
						+ "the body fell."),
				row("Decayed meat", "rots on the decay clock", "1 - progress^" + num(NPC.ROT_SHAPE),
						"The clock is " + num(NPC.ROT_SPAN) + " childhoods of the body's adult size "
						+ "and starts once the fresh meat is gone. It thins slowly early and fast late. "
						+ "A scavenger's bite leaves less to rot but does not speed the clock. What "
						+ "rots uneaten feeds the ground."),
				row("Who eats the dead", "a rule of the body's clade", "",
						"A hunter: only a corpse with fresh meat. A scavenger: any corpse with meat. "
						+ "A parasite: only the living. A fresh carcass shows on a hunter's prey scan, "
						+ "so other hunters join a kill."),
				row("Scent range for corpses", num(TestNPC.CARRION_SCENT_R), "tiles",
						"Smelled, not seen: it passes through cover, but only along walkable paths. "
						+ "A hunter finds live prey by sight and a carcass by smell."),
				row("A parasite's bite", num(TestNPC.PARA_BITE) + " health per "
						+ num(TestNPC.PARA_BITE_PERIOD) + " ticks", "while riding, hungry",
						"Worth " + pct(TestNPC.PARA_BITE / (double) TestNPC.FULL_BODY_HEALTH)
						+ " of the host's carcass value per bite. A parasite cannot graze, and "
						+ "predators ignore it. The host mends, bucks it off, or dies."),
				row("A parasite smells hosts", num(TestNPC.HOST_SENSE_R), "tiles",
						"Warm bodies bigger than itself; it must be the smaller one to latch."),
				row("Hunt given up after", num(TestNPC.HUNT_GIVEUP_TICKS), "ticks",
						"A chase that makes no progress ends."));
		List<List<String>> t = new ArrayList<>();
		for (double size : SAMPLE_SIZES) {
			double m = size / NPC.REF_SIZE;
			double meal = TestNPC.LEAN_DENSITY * NPC.FLESH_ASSIMILATION * m;
			t.add(List.of(num(size), round(m, 2), round(meal, 2),
					round(meal / (NPC.PLANT_DENSITY * NPC.PLANT_ASSIMILATION), 1),
					num(NPC.rotTicks(size)), round(NPC.rotTicks(size) / TPS, 1)));
		}
		table(s, "What a dead body is worth, and how long it lasts. After the fresh meat turns, "
				+ "a carcass takes " + num(NPC.ROT_SPAN)
				+ " times as long to rot as the body took to grow.",
				List.of("Size", "Mass", "Whole carcass", "Grazes' worth", "Rots in (ticks)",
						"Rots in (s)"),
				t);
		return s;
	}

	private static Map<String, Object> growth() {
		Map<String, Object> s = section("growth", "Growing up",
				"Creatures are born at a fraction of adult size and grow at a fixed ceiling "
				+ "rate, so bigger adults have longer childhoods. Growth is paid from glycogen at "
				+ "the meat price of the new flesh, so it slows when food is short and stops "
				+ "before a starving juvenile dies. A body takes " + num(NPC.ROT_SPAN)
				+ " times as long to rot as its nominal childhood.");
		rows(s,
				row("Born at", pct(NPC.BIRTH_SIZE_FRACTION), "of the adult body",
						"A gene; the value shown is the reference lineage's. A bigger newborn costs "
						+ "its parents more fat, comes less often, and spends less of its life small."),
				row("Growth", num(NPC.GROWTH_RATE), "size/tick",
						"The well-fed ceiling, not a guarantee."),
				row("Mass costs", num(NPC.LEAN_DENSITY) + " × mass of lean, "
						+ num(NPC.FAT_DENSITY) + " × mass of fat", "energy",
						"What tissue holds. Building lean costs " + NPC.SYNTHESIS_COST + "× what it "
						+ "holds, whether grown, mended or built from a parent's fat at birth. A "
						+ "carcass pays for its lean and fat separately, so no energy is created."),
				row("Fat", "up to " + pct(NPC.FAT_CAP) + " of the lean mass", "mass",
						"Laid down at the digestion rate. On a gut fuller than "
						+ pct(1 - NPC.FAT_STORE_BELOW) + ": a share from none at "
						+ pct(NPC.FAT_STORE_FROM) + " glycogen to all at full. On an emptier gut: "
						+ "only what a full store cannot hold. Turned back into glycogen once the gut "
						+ "is emptier than " + pct(1 - NPC.FAT_DRAW_ABOVE) + ", so fat goes before "
						+ "health. Carried on every step; on a carcass, half fresh and half decayed."),
				row("Childhood", "(1 − born at) × adult size ÷ "
						+ num(NPC.GROWTH_RATE), "ticks", "Each body's childhood depends on its birth "
						+ "size. The table shows the reference lineage, which rot and breeding "
						+ "cadence use."));
		List<List<String>> t = new ArrayList<>();
		for (double size : SAMPLE_SIZES) {
			int ticks = NPC.growthTicks(size);
			t.add(List.of(num(size), round(size * NPC.BIRTH_SIZE_FRACTION, 1), num(ticks),
					round(ticks / TPS, 1)));
		}
		table(s, "Time to adulthood, by adult size.",
				List.of("Adult size", "Born at", "Childhood (ticks)", "Childhood (s)"), t);
		return s;
	}

	private static Map<String, Object> breeding() {
		Map<String, Object> s = section("breeding", "Breeding",
				"Every creature breeds through a womb, fertilised by the mate intent: a "
				+ "budder's alone, or both partners' when a courting pair holds station. Age is "
				+ "the only gate: any adult with an empty womb can be fertilised, and while it "
				+ "is, the mate intent is invalid. The womb fills from digestion and gives "
				+ "nothing back, so a pregnant body can starve. When it holds enough, the young "
				+ "are born and the womb can be fertilised again. Scripted scenario animals keep "
				+ "the old surplus gate and cooldown.");
		double refReproC = new Genome().reproCostFraction;
		rows(s,
				row("Fertilised by", "the mate intent", "",
						"A budder alone. A courting pair fertilises both wombs, each with one "
						+ "crossover young."),
				row("Takes", pct(NPC.WOMB_SHARE), "of digestion",
						"Taken from the gut before glycogen or fat, so a hungry body fills it slowly."),
				row("Holds", "each young's body + endowment", "",
						"Each young's body at the cost of building it from fat, plus an endowment "
						+ "of " + pct(refReproC) + " of the mother's store (a gene). A litter of n "
						+ "holds n of each."),
				row("Young per birth", "the litter gene; one for a pair", "",
						"Each young is built at the lineage's birth size; a pair's at the average "
						+ "of both."),
				row("Weighs", "its energy at fat's density", "",
						"Carried on every step like fat; on a corpse it is meat."),
				row("Offspring is worth", "exactly what the womb held", "",
						"Body + gut + glycogen equal the womb. What a young cannot hold goes back "
						+ "to its mother's glycogen and fat."),
				row("Mating takes", num(TestNPC.MATING_TICKS), "ticks",
						round(TestNPC.MATING_TICKS / TPS, 1) + " s, both parents occupied."));
		return s;
	}

	private static Map<String, Object> thirst() {
		Map<String, Object> s = section("needs", "The needs: hunger and thirst",
				"Hunger and thirst rise on their own and fall only by eating and drinking. At "
				+ "rest, thirst runs at twice hunger's pace. Thirst is a clock; hunger comes as "
				+ "regeneration drains the gut, so it tracks the real burn, and exertion adds to "
				+ "it. Both stretch with mass^0.25 and run faster for hot metabolisms.\n\n"
				+ "Eating and drinking take time, and a body that walks away keeps the partial "
				+ "refill. The needs drive behaviour: a hunter hunts by appetite. A need near its "
				+ "ceiling erodes health, and the corpse records it as the cause of death. "
				+ "Creatures route to water over walkable ground, so a shore behind a wall is far.");
		rows(s,
				row("Thirst, slaked → parched", num((long) NPC.THIRST_PERIOD), "ticks",
						round(NPC.THIRST_PERIOD / TPS / 60, 1) + " min at the reference body."),
				row("Warm air, on the grass", num(Tile.PLANT_TEMP_BREADTH), "deg C to a third of the pace",
						"Regrowth is the plant's rate times a bell curve this wide around the floor's "
						+ "own temperature. Undisturbed tiles grow at the base rate; ground a vent "
						+ "warms or coolant chills grows slower; freezing ground grows nothing."),
				row("Dim light, on the eye", num(NPC.SIGHT_AMBIENT), "of the sky, always there",
						"Sight range in light L is the sight gene × L (1 + dark) / (L + dark), where "
						+ "dark is the night-eye gene: full under open sky, none in pitch dark. This "
						+ "floor light is zero, so a cave with no opening is blind and a hunter there "
						+ "hunts by sound. Hearing and scent need no light."),
				row("Light, on the grass", num(Tile.PLANT_SHADE_K), "of the sky for half pace",
						"Regrowth is also times L (1 + K) / (L + K), with K this value, so the first "
						+ "light is worth the most. It reads the light on the tile, so every sward under "
						+ "open sky grows at full rate. In a cave a sward grows on light from an opening "
						+ "or grating (about 0.84 two tiles from an opening) and not at all in the dark. "
						+ "Fungus ignores light, so the two plants do not compete for it."),
				row("Moist air, on the grass", num(Tile.MOIST_CAP_MIN) + " .. " + num(Tile.MOIST_CAP_MAX), "x the cap",
						"A tile's vegetation cap is its fertility times this: the local humidity "
						+ "against the air its plant is tuned to (open sun for grass, cave air for "
						+ "fungus). Pond margins and shade carry more; the dry air at a vent less."),
				row("Cold, on the burn", num(NPC.COLD_BURN), "of basal per deg C under the band",
						"Below its comfort band a warm-blooded body burns this share of basal per "
						+ "degree, scaled by surface (mass^2/3), its warm-blooded share and its coat. "
						+ "An ectotherm pays nothing. A body that starves while paying this died of cold."),
				row("An ectotherm's pace", "exp(-(gap / band)^2)", "of its pace",
						"Outside its comfort band a cold-blooded body slows with the gap: one band "
						+ "width past the edge, it keeps a third of its pace. This applies to walking, "
						+ "digestion and bite cadence. A warm-blooded body keeps full pace; the "
						+ "thermogenesis gene sets the share between."),
				row("Heat, on the thirst clock", num(NPC.HEAT_THIRST), "of the rate per deg C over the band",
						"Above its comfort band a body cools by evaporation: thirst runs this much "
						+ "faster per degree, doubled at full coat. A body that dies parched while "
						+ "cooling died of heat."),
				row("Dry air, on the thirst clock", num(NPC.DRY_AIR_THIRST), "x per unit of vapour deficit",
						"The clock runs at 1 + this × the air's vapour pressure deficit, so heat and "
						+ "dryness are one law. Open ground in full sun reads exactly 1. Over water the "
						+ "rate is " + round(NPC.dryness(17, 1.0), 2) + ", in a dark cave "
						+ round(NPC.dryness(16, 0.82), 2) + ", at a vent's mouth "
						+ round(NPC.dryness(42, 0.12), 1) + "."),
				row("Hunger, sated → starving", num((long) NPC.HUNGER_PERIOD), "ticks",
						"At rest. Twice thirst's period, set by the gut's size, not a clock."),
				row("A full drink", num((long) NPC.DRINK_TICKS), "ticks at water",
						round(NPC.DRINK_TICKS / TPS, 1) + " s at mass 1, × mass^0.25, at any water or "
						+ "shallows in the 3×3. Starts at thirst " + NPC.DRINK_ONSET + " and runs until quenched."),
				row("A full meal", num((long) NPC.MEAL_TICKS), "ticks eating",
						round(NPC.MEAL_TICKS / TPS, 1) + " s to fill the gut at mass 1, × mass^0.25, "
						+ "whatever the food."),
				row("The gut", num(NPC.GUT_PER_MASS) + " × mass", "food units",
						"= resting burn × hunger period: a full gut is one hunger period of fuel. "
						+ "A sated body does not eat."),
				row("Hunter hunts above", num(TestNPC.PRED_HUNT_HUNGER), "hunger",
						"Appetite, not glycogen headroom, starts a chase."),
				row("Cannibalism above", num(TestNPC.STARVE_HUNGER), "hunger",
						"Only desperation lifts the taboo."),
				row("A pegged need (" + pct(NPC.DEPRIVED) + "+)", "erodes health", "",
						"1 point per " + num(NPC.DEPRIVATION_PERIOD) + " ticks: minutes to kill, "
						+ "so a meal or a drink can still save the body."),
				row("Both needs under " + pct(NPC.NEED_LOW), "mend health", "",
						"1 point per ~" + num(NPC.MEND_PERIOD) + " ticks at average metabolism. "
						+ "Eaten flesh is rebuilt at the meat price, from glycogen; a wound that took "
						+ "no flesh heals free."));
		return s;
	}

	private static Map<String, Object> carrying() {
		Map<String, Object> s = section("carrying", "Carrying, and being carried",
				"A creature on another's back is a passenger or a prisoner. A willing rider "
				+ "holds on by its own effort, costs its carrier only the weight, and burns less "
				+ "itself. Holding an unwilling captive costs energy every tick, more if it "
				+ "struggles, so a captor must eat it or let go. The weight is charged through "
				+ "movement as extra mass.");
		rows(s,
				row("Grip on a captive", num(NPC.GRIP_ENERGY), "energy/tick per unit held",
						"Paid even standing still; the cost is restraint, not weight."),
				row("A struggling captive", num(NPC.STRUGGLE_CARRIER_COST), "energy/tick",
						"Fighting back costs the captor more than going limp."),
				row("A rider's own burn", pct(NPC.RIDER_METABOLISM), "of normal",
						"It is carried, not walking."),
				row("Flying with a load", num(NPC.FLIER_CARRY_MULTIPLIER) + "×", "the weight",
						"Lift is costly; a flier feels every gram."),
				row("The load itself", "billed as extra mass through movement", "",
						"Standing still under a load is nearly free."));
		return s;
	}

	// --- what a creature can perceive and do ----------------------------------
	// These sections describe a LIST rather than a quantity, so they are kept
	// honest differently: the names come out of AgentIO's own arrays, and a test
	// demands every channel appear exactly once. Add a sensor without writing it
	// up and the page stops building a complete picture -- so the build stops too.

	private static Map<String, Object> senses() {
		Map<String, Object> s = section("senses", "What a creature can sense",
				"A mind never touches the world. The body fills a vector of numbers from what "
				+ "it perceives, and the mind reads it and writes back a vector of intent.\n\n"
				+ "Every channel is egocentric and bounded: distances arrive as proximity, "
				+ "and magnitudes sit in about −1..1. So one policy reads the same numbers "
				+ "in a small body and in a large one. A mind is not shown direction: it "
				+ "names a kind of thing to go to, and the body steers.");
		rows(s,
				row("Channels", num(AgentIO.NUM_SENSORS), "", "All filled every tick."),
				row("Sight range", num(new Genome().losRange), "tiles",
						"A heritable gene. Dim light keeps only part of it, by the night-eye "
						+ "gene; pitch dark keeps none, and the body goes by sound and scent."),
				row("Field of view", round(Math.toDegrees(new Genome().losFov), 0) + "°", "",
						"Also a gene. Sight depends on facing; smell does not."),
				row("Kin recognition", num(Genome.MARKER_DIMS) + " heritable markers", "",
						"Similarity, not species: 1 is identical, 0 maximally distant."),
				row("Retired", num(AgentIO.RETIRED_SENSORS.length), "slots",
						"Every direction: bearings, sound sides, what lies ahead. They read 0; "
						+ "the body steers, and a mind thinks in places and distances."),
				row("Distances", "1 ÷ (1 + tiles)", "",
						"Near things read high; far things fade toward 0."));
		groups(s,
				group("Its own condition",
						sense(AgentIO.S_GLYCOGEN, "How full the action budget is, against this "
								+ "body's own capacity. This is what it can do now, not how "
								+ "hungry it is."),
						sense(AgentIO.S_HEALTH, "How hurt it is, so a wounded creature can act "
								+ "differently."),
						sense(AgentIO.S_HUNGER, "How empty it is, 0 sated to 1 starving. Distinct "
								+ "from energy."),
						sense(AgentIO.S_THIRST, "How dry it is, 0 slaked to 1 parched."),
						sense(AgentIO.S_CARRIED, "+1 held captive, −1 riding willingly, 0 free."),
						sense(AgentIO.S_ON_TILE, "1 if the ground underfoot has the property the "
								+ "tile actuator names, else 0: in cover, in mud, on food. "
								+ "Every clade has it."),
						sense(AgentIO.S_LIGHT, "Light on the tile underfoot, 0 dark to 1 full "
								+ "sun, from the climate field."),
						sense(AgentIO.S_HUMID, "Humidity on the tile underfoot, 0 bone dry to 1 "
								+ "the air over water."),
						sense(AgentIO.S_WARMTH, "Temperature on the tile against the lineage's "
								+ "own band, −1..1. 0 is the air the body is built for; −1 is "
								+ "the cold edge of the band or colder, +1 the hot edge or "
								+ "hotter."),
						sense(AgentIO.S_RIDDEN, "The weight of its voluntary riders (a "
								+ "parasite, a hitchhiker) as a share of its own size, 0 to 1. "
								+ "A captive it holds does not count. This tells a host when "
								+ "to buck."),
						sense(AgentIO.S_CLOCK, "A slow oscillator from tick and identity. A "
								+ "mind draws no dice, so rhythm and wandering come from here."),
						sense(AgentIO.S_BIAS, "A constant 1.0, so a policy can build its own "
								+ "thresholds.")),
				group("The ground underfoot",
						sense(AgentIO.S_FOOD, "Vegetation on the tile it stands on."),
						sense(AgentIO.S_PHERO, "Pheromone strength where it stands, every "
								+ "scent alike; see the pheromones topic."),
						sense(AgentIO.S_PHERO_KIN, "The same, from kin only: another clade's "
								+ "scent counts 0, its own clade's by marker similarity.")),
				group("Other creatures",
						sense(AgentIO.S_NEAR_PROX, "How close the nearest perceived neighbour "
								+ "is."),
						sense(AgentIO.S_NEAR_SIM, "How like itself that neighbour is, from "
								+ "stranger to kin. This is the species axis: it separates "
								+ "lineages within a clade."),
						sense(AgentIO.S_NEAR_CLADE, "+1 if that neighbour is the same clade, −1 "
								+ "if not, 0 if nothing is perceived. Each clade has its own "
								+ "body plan, so a creature can see this."),
						sense(AgentIO.S_NEAR_SIZEADV, "Whether it outweighs that neighbour, and "
								+ "by how much."),
						sense(AgentIO.S_PREY_PROX, "The nearest smaller living creature, at full "
								+ "sight range, so a hunter can lock on from far off. A carcass "
								+ "is forage, not prey."),
						sense(AgentIO.S_THREAT_PROX, "The nearest body that would bite this one, "
								+ "at full range: a hunter that takes it as quarry by that "
								+ "hunter's own rule (the size ceiling; its own clade only while "
								+ "starving)."),
						sense(AgentIO.S_BIGGER_PROX, "The nearest creature too large to be food. "
								+ "A fact about size, not danger; the mind decides what size "
								+ "means."),
						sense(AgentIO.S_KIN_PROX, "How close the weighted centre of nearby kin "
								+ "is: \"my kind are over there\" against \"I am among them\"."),
						sense(AgentIO.S_SOUND_PROX, "How close the last sound it heard was. "
								+ "Hearing ignores facing and walls."),
						sense(AgentIO.S_SOUND_KIND, "What it heard: +1 a kill (a carcass now "
								+ "lies there), −1 a bite the quarry survived (a fight in "
								+ "progress). Selection decides which sign a lineage walks "
								+ "toward."),
						sense(AgentIO.S_SOUND_CLADE, "Whose voice it was: +1 its own clade, −1 "
								+ "another, 0 a sound no body made. A scream is the quarry's, so "
								+ "this tells a grazer that one of its own went down."),
						sense(AgentIO.S_SOUND_KIN, "How close the voice's markers are to its "
								+ "own, 1 identical down to 0: the species axis within a clade. "
								+ "It ignores clade, so a stranger with near markers reads high."),
						sense(AgentIO.S_SOUND_CALL, "Which call it heard: the call type over "
								+ AgentIO.CALL_TYPES + ", so 0.25, 0.5, 0.75 or 1. 0 for a "
								+ "scream, which the kind channel describes.")),
				group("Places worth going",
						sense(AgentIO.S_FORAGE_PROX, "The best patch of ground in sight, scored "
								+ "by richness against distance: a place to climb toward. Diet "
								+ "changes the target: a scavenger sees the best carcass, a "
								+ "parasite the nearest living body big enough to ride."),
						sense(AgentIO.S_WATER_PROX, "The nearest drinkable shore, read from the "
								+ "map."),
						sense(AgentIO.S_WAYPOINT_PROX, "How far off the one remembered place "
								+ "is, by the way back, on any level."),
						sense(AgentIO.S_ITEM_PROX, "The nearest inanimate object, apart from the "
								+ "creature channels."),
						sense(AgentIO.S_ITEM_KIND, "What it is: +1 edible, −1 dangerous, 0 "
								+ "neither."),
						sense(AgentIO.S_FIXTURE_PROX, "The nearest thing it can operate, such as "
								+ "a button. Furniture appears only here, never in the "
								+ "creature channels.")),
				group("Whether it is working",
						sense(AgentIO.S_INTENT, "How the standing intent goes: idle, "
								+ "impossible, under way, or a pulse on the tick the act lands. "
								+ "The only direct signal that what the mind wanted happened."),
						sense(AgentIO.S_DEPOSIT, "How the last spray went, on the same four "
								+ "values: a pulse when a puff is laid, under way while held "
								+ "between puffs, impossible when collapsed, idle when not "
								+ "asked."),
						sense(AgentIO.S_WOMB, "−1 while the womb is empty; from fertilisation, "
								+ "how full it is of what the young need, 0 to 1. A birth sets "
								+ "it back to −1.")),
				retiredSenses());
		return s;
	}

	/** The retired sensor slots, by name and index, as one group: kept on the
	 *  page because a genome still names them by number. */
	@SuppressWarnings("unchecked")
	private static Map<String, Object> retiredSenses() {
		Map<String, String>[] items = new Map[AgentIO.RETIRED_SENSORS.length];
		for (int i = 0; i < items.length; i++) {
			items[i] = sense(AgentIO.RETIRED_SENSORS[i], "Retired: every mind reads 0 here.");
		}
		return group("Retired", items);
	}

	private static Map<String, Object> acts() {
		Map<String, Object> s = section("acts", "What a creature can do",
				"Everything a creature does, it does by writing one of these numbers. They are "
				+ "intent, not commands: the body has the final say, so asking to walk into a "
				+ "wall moves nothing. Most are gates, where anything above 0.5 means yes.\n\n"
				+ "No slot is ever deleted. A mind stores raw slot numbers, so removing one "
				+ "would change the meaning of every saved genome.");
		rows(s,
				row("Slots", num(AgentIO.NUM_ACT), "", "Read back every tick."),
				row("Gates", "anything above 0.5", "",
						"Eat, attack, mate, grab, ride, mark, interact."),
				row("Feedback", "the carry", "",
						"Writing an act returns how it went last tick, in R0. Settings "
						+ "(throttle, tile, prey, struggle, loudness) return 0; seek returns "
						+ "the intent's status."),
				row("Dials", "−1..1 or 0..1", "", "Struggle."),
				row("Retired", "4", "slots",
						"Sprint, vertical and turn, now reused as tile, prey and rest; "
						+ "loudness, free."));
		groups(s,
				group("Moving",
						act(AgentIO.A_REST, "Rest, sleep, or wake. Below 0 ends a rest or a sleep. "
								+ "0 to 0.5 rests for up to half a day (0.5 is half a day): nothing "
								+ "walks the body, and what it does in place goes on. Above 0.5 "
								+ "sleeps for up to half a day (1 is half a day): the mind still "
								+ "senses and thinks, the body does nothing, burns half and mends "
								+ num(NPC.SLEEP_MEND) + "× as fast, and any wound wakes it. A call "
								+ "during a rest or a sleep is ignored."),
						act(AgentIO.A_THROTTLE, "Above 0.02, walk on along the heading when no "
								+ "goal is named. The pace gene sets the speed; the body runs "
								+ "flat out only to flee a threat or chase living quarry."),
						act(AgentIO.A_SEEK, "Name a kind of thing to head for, and the body "
								+ "steers there itself; see the next section."),
						act(AgentIO.A_TILE, "Name a property of ground to look for: edible, "
								+ "hiding, slow going, water, solid or dangerous. Negative "
								+ "values name climate, read from the fields: shade (under half "
								+ "of full sun), damp (half humidity or more), and warm or cool "
								+ "(a degree or more off the tile underfoot, so either climbs "
								+ "the temperature field).")),
				group("Feeding",
						act(AgentIO.A_EAT, "Graze the tile underfoot. A carcass is not eaten "
								+ "this way; it is bitten over many ticks.")),
				group("Fighting, and hanging on",
						act(AgentIO.A_ATTACK, "Bite the nearest neighbour."),
						act(AgentIO.A_PREY, "Which quarry to hunt: 0 the nearest (the "
								+ "default), 0.25 the biggest meal, 0.5 the weakest, 1 or more "
								+ "the easiest meal per bite. The greed gene sets how much size "
								+ "counts."),
						act(AgentIO.A_GRAB, "Seize a smaller neighbour and carry it. Holding "
								+ "costs energy every tick, so a captor must eat its captive or "
								+ "let go."),
						act(AgentIO.A_ATTACH, "Latch onto a larger neighbour and ride it. This "
								+ "is voluntary, and cheaper than walking."),
						act(AgentIO.A_STRUGGLE, "Resist, 0 to 1. A captive makes itself costlier "
								+ "to carry; a carrier tries to throw its riders off.")),
				group("Breeding and signalling",
						act(AgentIO.A_MATE, "Pair with a compatible neighbour."),
						act(AgentIO.A_DEPOSIT, "Lay a puff of pheromone where it stands: the only "
								+ "mark one creature leaves for another. One puff per "
								+ TestNPC.SPRAY_PERIOD + " ticks, however long it is held.")),
				group("Memory, and things",
						act(AgentIO.A_MARK, "Above 0.5, remember this spot as the one waypoint; "
								+ "below −0.5, forget it. A mark while one is held is refused "
								+ "until it is forgotten. The body keeps the way back, up to "
								+ TestNPC.TRAIL_MAX + " tiles, and a waypoint seek walks it, across "
								+ "levels too, and stops there."),
						act(AgentIO.A_INTERACT, "Operate the fixture it stands at. Standing on a "
								+ "button does nothing; pressing it is a choice."),
						act(AgentIO.A_CALL, "Make a sound in its own voice, which carries its "
								+ "clade and markers. The magnitude names one of "
								+ AgentIO.CALL_TYPES + " calls: 0.25, 0.5, 1, and 2 or more; "
								+ "below 0.175 is silence. Lineages settle what each call "
								+ "means. A held call sounds once every " + TestNPC.CALL_PERIOD
								+ " ticks; a collapsed body cannot call, the caller does not "
								+ "hear itself, and hunters hear it too. A call carries "
								+ num(TestNPC.CALL_REACH) + " tiles per unit of lean mass (at "
								+ "least " + num(TestNPC.CALL_MIN_REACH) + ") and costs "
								+ pct(TestNPC.CALL_COST) + " of the glycogen store."),
						act(AgentIO.A_LOUDNESS, "Retired: not read. Loudness was the mind's; "
								+ "a call is now as loud as its body.")));
		return s;
	}

	private static Map<String, Object> intents() {
		Map<String, Object> s = section("intents", "Wanting things",
				"A mind runs only " + num(Brain.DEFAULT_STEPS_PER_TICK) + " instructions per "
				+ "tick, too few to steer by hand. An intent is one write: name a kind of "
				+ "thing, and while it is in sight the body steers to it, or away from it if "
				+ "the value is negative.\n\n"
				+ "On arrival the body does the obvious act: it grazes a patch, bites prey, "
				+ "takes an object, presses a fixture, stops at the waypoint. Kin and a "
				+ "threat get steering only, and fleeing never attacks. A target out of sight starts a "
				+ "search; walls stay the mind's problem.");
		rows(s,
				row("Cost of an intent", "1", "instruction",
						"Out of " + num(Brain.DEFAULT_STEPS_PER_TICK) + " per tick."),
				row("Sign", "toward, or directly away", "",
						"One slot gives both the chase and the flight."),
				row("Speed", "the pace gene", "",
						"An intent says where; the body walks at its pace and runs only to flee or chase."),
				row("Bands", "centred on the constant pool", "",
						"So a mutation that nudges a value usually keeps the same want."));
		// Derived by asking the real decoder what each value a mind can actually
		// emit would mean. A table that merely restated the thresholds could drift
		// from them; this one cannot, because it IS them.
		List<List<String>> t = new ArrayList<>();
		for (double v : new double[] {0, 0.1, 0.25, 0.5, 1, 2, 4, 6, 9}) {
			t.add(List.of(num(v), SEEK_NAMES[AgentIO.seekTarget(v)],
					TILE_NAMES[AgentIO.tileWanted(v)],
					ARRIVAL[AgentIO.seekTarget(v)]));
		}
		table(s, "What each value a mind can emit means, asked of the decoder. One column "
				+ "reads it as a thing to head for, the other as ground to look for. The rarest "
				+ "want lies past every pool value, so naming it takes an extra step.",
				List.of("Value", "Head for", "Ground wanted", "On arrival"), t);
		groups(s,
				group("How it is going (the feedback channel)",
						item("idle", "No intent set; the mind is steering by hand."),
						item("impossible", "Nothing of that kind is within reach of the "
								+ "senses."),
						item("under way", "In sight, and closing."),
						item("landed", "The act fired this tick. A pulse, not a completion "
								+ "flag: grazing lands on every tick on grass, and a bite "
								+ "lands, but no signal says a kill is finished.")));
		return s;
	}

	/** Names for the seek targets, indexed by {@link AgentIO#seekTarget}'s return. */
	private static final String[] SEEK_NAMES = {
		"nothing", "a forage patch", "kin", "prey", "a threat", "an object",
		"the waypoint", "a fixture", "water", "something bigger",
	};
	/** What the body does on arriving, in the same order. */
	private static final String[] ARRIVAL = {
		"—", "grazes", "—", "bites", "— (never attacks)", "takes it",
		"—", "presses it", "— (drinking is adjacency)", "— (the latch is A_ATTACH)",
	};
	/** Names for the tile properties, indexed by {@link AgentIO#tileWanted}. */
	private static final String[] TILE_NAMES = {
		"edible", "blocks sight", "slow going", "water", "solid", "hazardous", "shade", "damp", "warm", "cool",
	};

	private static Map<String, Object> pheromones() {
		double halfLife = Math.log(0.5) / Math.log(PheromoneCloud.DECAY);
		double nestLife = Math.log(PheromoneCloud.MIN_STRENGTH / TestNPC.NEST_DEPOSIT)
				/ Math.log(PheromoneCloud.DECAY);
		double trailLife = Math.log(PheromoneCloud.MIN_STRENGTH / (TestNPC.NEST_DEPOSIT * 0.25))
				/ Math.log(PheromoneCloud.DECAY);
		Map<String, Object> s = section("pheromones", "Pheromones",
				"A creature can lay a smell where it stands, and any creature there later can "
				+ "read it. The smell carries no message, so its meaning is whatever a "
				+ "population makes of it. It does carry its author: the clade and the markers "
				+ "of the bodies that laid it.\n\n"
				+ "A mind smells two ways. phero reads every scent alike. phero_kin reads only "
				+ "its own clade's scent, each cloud weighed by how like itself the layers "
				+ "were: 1 for an identical lineage, less for a distant one.\n\n"
				+ "A deposit is a soft cloud that fades to nothing at its edge. Its radius grows "
				+ "with the log of strength, and a deposit near a cloud of its own clade adds to "
				+ "it, so a busy nest stays one smell. Each tick a fixed fraction evaporates, so "
				+ "only a trail in use persists.");
		rows(s,
				row("Kept per tick", pct(PheromoneCloud.DECAY), "",
						"Half gone in " + num(Math.round(halfLife)) + " ticks ("
						+ round(halfLife / TPS, 1) + " s)."),
				row("Gone below", num(PheromoneCloud.MIN_STRENGTH), "strength",
						"The cloud is removed."),
				row("Merges within", num(PheromoneCloud.MERGE_RADIUS), "tiles",
						"A deposit this close adds to a cloud of its own clade, and blends its "
						+ "markers in by the strength it adds."),
				row("Radius", num(PheromoneCloud.BASE_RADIUS) + " → "
						+ num(PheromoneCloud.MAX_RADIUS), "tiles",
						"Grows with log strength, then stops."),
				row("A mind's deposit", num(TestNPC.NEST_DEPOSIT * 0.25), "strength",
						"Lasts ~" + num(Math.round(trailLife)) + " ticks ("
						+ round(trailLife / TPS, 1) + " s) unrefreshed."),
				row("A birth at the nest", num(TestNPC.NEST_DEPOSIT), "strength",
						"Lasts ~" + num(Math.round(nestLife)) + " ticks ("
						+ round(nestLife / TPS, 1) + " s) — a landmark, not a trail."),
				row("Smelled from", num(TestNPC.NEST_SENSE_R), "tiles",
						"How far a nester homes in to breed. Smell ignores facing."));
		return s;
	}

	private static Map<String, Object> hearing() {
		Map<String, Object> s = section("hearing", "Hearing",
				"Hearing passes through walls, ignores facing, and tells a creature that "
				+ "something happened just now, and roughly where.\n\n"
				+ "The only sound is a bite landing. The quarry screams, and the scream carries in "
				+ "proportion to the quarry's mass, so a big kill is heard far. A bite the quarry "
				+ "survives is a fight; the killing bite is a kill, and marks a fresh carcass. "
				+ "Whether a lineage flees or comes to eat is for selection to settle.\n\n"
				+ "A sound is sent once and then goes silent after a fixed time. Loudness gives "
				+ "distance only, not age, so a mind can tell a far scream from an old one.");
		rows(s,
				row("Made by", "a bite landing", "",
						"The only sound in the eco simulation."),
				row("Earshot of a kill", num(TestNPC.KILL_LOUDNESS) + " × the quarry's mass",
						"tiles", "A reference-mass body: " + round(TestNPC.KILL_LOUDNESS, 1)
						+ " tiles."),
				row("Travel time", num(Sound.TRAVEL_TICKS), "ticks",
						round(Sound.TRAVEL_TICKS / TPS, 2) + " s from the bite to the ear."),
				row("Stays audible", num(TestNPC.EARSHOT_MEMORY), "ticks",
						round(TestNPC.EARSHOT_MEMORY / TPS, 1) + " s, then silence."),
				row("Blocked by walls", "no", "",
						"The one distance sense that terrain does not stop."),
				row("Gated by facing", "no", "", "You hear behind you."));
		return s;
	}

	private static Map<String, Object> minds() {
		Map<String, Object> s = section("minds", "Minds",
				"A mind is usually a tiny evolved program: a list of instructions in the "
				+ "genome, inherited and mutated like body size. Every operand is masked into "
				+ "range, so every mutation still runs.\n\n"
				+ "It runs " + num(Brain.DEFAULT_STEPS_PER_TICK) + " instructions per tick, so "
				+ "a longer program is a slower thought, not a smarter one. Registers persist "
				+ "between ticks as memory and start empty at birth.\n\n"
				+ "A neural network can sit behind the same seam instead. The world seeds only "
				+ "programs for now, because the inspector cannot read a network; an injected "
				+ "network still runs.");
		rows(s,
				row("Substrates", "2", "",
						"An LGP program or an MLP network, behind the same seam; the world "
						+ "seeds only programs."),
				row("Program", "up to " + num(Brain.MAX_LEN), "instructions",
						"Heritable; mutation changes its length as well as its content."),
				row("Executed", num(Brain.DEFAULT_STEPS_PER_TICK), "instruction/tick",
						"Program length is thinking time, not thinking power."),
				row("Registers", num(Brain.NUM_REG), "",
						"Persist across ticks; this is the memory."),
				row("Opcodes", num(Brain.NUM_OPS), "", String.join(", ", Brain.OP_NAMES)),
				row("The carry", "R0", "",
						"Every result also lands in R0, so a line can read what the line "
						+ "before produced. A WRITE leaves how that act went last tick: 1 "
						+ "landed, 0.5 under way, −1 could not, 0 not asked."),
				row("Constant pool", num(Brain.CONST.length), "values", pool()),
				row("Network", AgentIO.NUM_SENSORS + "→"
						+ net.hedinger.prototype.entities.MlpBrain.HIDDEN + "→" + AgentIO.NUM_ACT,
						"MLP", "One hidden layer, tanh, linear output; weights heritable and "
						+ "mutated like any magnitude."),
				row("Invalid minds", "none", "",
						"Operands are masked and every network is valid, so every mutation "
						+ "runs."),
				row("Randomness", "none", "",
						"The world is deterministic: a seed and a command log replay it "
						+ "exactly."));
		return s;
	}

	// --- the genome page's own sections ---------------------------------------

	private static Map<String, Object> genes() {
		Genome def = new Genome();
		Map<String, Object> s = section("genome", "The genome",
				"A lineage is one heritable vector: body stats, a colour barcode, temperament "
				+ "weights, the clade and the mind's program. It is written once at birth from the "
				+ "parents' copies and never changes. Every gene acts through physics, so no gene "
				+ "is free: a bigger body is a bigger store and a bigger bill. Magnitudes have "
				+ "bounds, so drift cannot run to extremes.");
		rows(s,
				row("Size", num(Genome.SIZE_MIN) + " – " + num(Genome.SIZE_MAX), "px radius",
						"The master gene: mass, glycogen, burn, meal worth, childhood and corpse "
						+ "time all scale from it."),
				row("Top speed", "0 – " + num(Genome.SPEED_MAX), "tiles/tick",
						"Kept under the engine's half-tile step; movement costs its square."),
				row("Turn rate", "≥ 1", "",
						"How sharply the body steers; default " + num(def.turnRate) + "."),
				row("Sight", num(def.losRange) + " tiles, "
						+ round(Math.toDegrees(def.losFov), 0) + "°", "default",
						"Range and field of view are heritable. Minded bodies see all round, so "
						+ "the field-of-view gene has no effect on them."),
				row("Metabolic efficiency", "genome ÷ " + num(NPC.META_REF), "",
						"A multiplier on every burn; 1.0 is an average body."),
				row("Max age", num(def.maxAge) + " default", "ticks",
						"Death by old age; heritable."),
				row("Flying", "inherited, never mutated", "",
						"A fixed fact of the lineage."),
				row("Markers", num(Genome.MARKER_DIMS) + ", grey at founding", "red, green, blue",
						"The body's colour: close colours mean kin and possible mates. Founders "
						+ "start at 0.5 each; at a birth each channel moves by up to "
						+ num(net.hedinger.prototype.entities.GeneSchema.NUDGE_STEP)
						+ ", and the colour as a whole changes about as often as the mind does, "
						+ "so colour shows how far a line has drifted from the founder."),
				row("Drinks at", num(def.drainRate) + " host hp/tick", "",
						"A parasite's feeding pace; no effect on other clades. Faster gives "
						+ "nothing once the gut is full and kills the host sooner."),
				row("Builds young at", pct(def.birthSize) + " of the adult body", "",
						"Sets what a child costs and how long it stays small: dear and "
						+ "fast-grown, or cheap and long vulnerable."),
				row("Sexuality", "0 – 1, sexual at " + num(0.5) + "+", "",
						"Continuous, so a lineage can drift across the line. A sexual body courts; "
						+ "an asexual one buds alone."),
				row("Brain", "up to " + num(Brain.MAX_LEN) + " instructions", "",
						"The mind's program evolves with the genome; without one the body runs "
						+ "a script."),
				row("Breeds above", pct(def.reproFraction) + " of glycogen", "",
						"Used only by scripted scenario animals; a womb is fertilised at any "
						+ "grown age."),
				row("Spends per child", pct(def.reproCostFraction) + " of glycogen", "",
						"Each young's endowment, held in the womb: cheap and many, or dear "
						+ "and few."),
				row("Mutation rate", "± " + num(def.mutationRate) + " per gene",
						num(Genome.MUT_FLOOR) + " – " + num(Genome.MUT_MAX),
						"Heritable. In a steady world selection pushes it down, so it usually "
						+ "sits at the floor."),
				row("Forage instinct", "0 – 1", "",
						"An inborn pull toward food in a newborn's steering, until the mind "
						+ "decides. It gives a random-brained founder a start."),
				row("Search cast", "0 – π", "radians",
						"Half-width of the cone each search step is drawn from: narrow runs "
						+ "straight, wide wanders. A mind can override it."),
				row("Comfort optimum", num(Genome.THERMAL_OPT_MIN) + " – " + num(Genome.THERMAL_OPT_MAX), "°C",
						"The air the lineage suits. Founders draw "
						+ num(Genome.THERMAL_OPT_LO) + " – " + num(Genome.THERMAL_OPT_HI)
						+ ", around the surface's " + num(net.hedinger.prototype.engine.Climate.TEMP_SURFACE)
						+ "; the warmth sense reads 0 here."),
				row("Comfort band", num(Genome.THERMAL_BAND_LO) + " – " + num(Genome.THERMAL_BAND_HI) + " at seeding", "°C",
						"Half-width around the optimum where the air costs nothing. Past it, cold "
						+ "burn, heat thirst and an ectotherm's slowing grow with the gap."),
				row("Warm-blooded", "0 – 1", "",
						"At 1 the body keeps full pace in any air and pays a cold burn below its "
						+ "band. At 0 it pays no cold burn but slows as the air leaves its band."),
				row("Coat", "0 – 1", "",
						"Insulation: cold burn × (1 − coat), heat thirst × (1 + coat). No "
						+ "setting is free."),
				row("Night eye", num(Genome.NIGHT_EYE_MIN) + " – " + num(Genome.NIGHT_EYE_MAX), "of the sky",
						"The light at which the eye keeps half its sight. Founders draw the "
						+ "whole range; the default is " + num(Genome.NIGHT_EYE_HI)
						+ ", a day creature. Sight = range × "
						+ "L (1 + dark) / (L + dark): full in sun, none in pitch dark. Its price is "
						+ "in the perception burn, so a night eye pays everywhere and gains only in "
						+ "low light."));
		return s;
	}

	private static Map<String, Object> dispositions() {
		Map<String, Object> s = section("dispositions", "Appetites and temperament",
				"Genes that are not body parts: dials on the body's built-in code that scores "
				+ "food, holds targets and judges mates. Greed and determination act in every "
				+ "clade, and predatory in the hunter and the parasite. Xenophobia's flee weight, "
				+ "gregariousness and boldness steer only the old scripted reaction model, so "
				+ "minded bodies carry them unused.");
		rows(s,
				row("greed", "0 – " + num(Genome.GREED_MAX), "value exponent",
						"How much a big prize outranks a near one when food is scored value over "
						+ "distance: 0 takes what is near, above 1 holds out. For a hunter it sets "
						+ "reach instead: quarry up to 0.5 + greed times its own size, capped at "
						+ num(TestNPC.PRED_PREY_RATIO_CAP) + "×. It also sets when a meal starts: a "
						+ "body eats from the moment its gut is "
						+ pct(TestNPC.STARVE_HUNGER) + " × (1 − greed ÷ " + num(Genome.GREED_MAX)
						+ ") empty until full, so 0 waits until starving and "
						+ num(Genome.GREED_MAX) + " always snacks."),
				row("determination", "1 – " + num(Genome.DETERMINATION_MAX), "× incumbent",
						"How much better a rival target must score before the body drops the "
						+ "held one. Only the scavenger uses it: a hunter keeps its quarry until it "
						+ "eats, loses or lets go of it, a grazer rescans every "
						+ num(TestNPC.FORAGE_SCAN_PERIOD) + " ticks, and a parasite holds by grip."),
				row("Chase limit", "glycogen above " + pct(NPC.EXHAUSTION), "of the store",
						"A hunter keeps its quarry until it is exhausted. Below the floor it wants "
						+ "no living body, and a carcass still. No gene sets a time."),
				row("Reach", num(net.hedinger.prototype.engine.ReachFlood.RANGE), "tiles",
						"A target is one a walk gets to: quarry, carcass, host, ground or mate. A straight "
						+ "walk is tried first. When water, a hole or rock is in the way, the body "
						+ "looks for a walk round it inside this distance and follows it. A target "
						+ "with no such walk is not picked, and a held one is dropped."),
				row("Mate reach", num(Genome.MATE_REACH) + " ÷ (1 + 2 × xenophobia)", "colour distance",
						"How close a partner's colour must be, both ways, for courtship. Drifted "
						+ "colours stop clearing it, and that is what makes species."),
				row("predatory", "0 – 1", "",
						"The gain on a mind's prey channel, and a parasite's standard for a host. "
						+ "A hunter's choice of quarry does not use it: it wants prey only while "
						+ "feeding."),
				row("xenophobia", "≥ 0", "",
						"Also the scripted model's flee-the-bigger weight; unused by a minded body."),
				row("gregariousness / boldness", "≥ 0", "",
						"The scripted model's flocking pull and flee damper; inherited and "
						+ "mutating, but unused."));
		return s;
	}

	private static Map<String, Object> heredity() {
		Map<String, Object> s = section("heredity", "Heredity",
				"An asexual child copies its parent; a sexual child takes each gene from one "
				+ "parent or the other. Then every gene mutates. Magnitudes drift by a step "
				+ "proportional to their value, and bounded traits by a fixed step, so a trait at "
				+ "a bound can move back. Brains cross over by an unequal two-point splice, so "
				+ "program length can change.\n\n"
				+ "The clade never mutates, and clades cannot interbreed. Species form inside a "
				+ "clade as colours drift apart; no new clade can form.");
		rows(s,
				row("Mutation", "± " + num(new Genome().mutationRate), "per gene, at birth",
						"The reference lineage's rate; it is itself a heritable gene. It is the "
						+ "same for both modes of birth and for brain instructions."),
				row("Crossover", "a coin per gene", "",
						"Sexual only. Mates are chosen by colour, so mixing stays within a "
						+ "lineage and species can form."),
				row("Brain inheritance", "copy, or two-point splice", "",
						"Asexual copies; sexual splices a slice of one parent's program into the "
						+ "other's. Length can drift up to " + num(Brain.MAX_LEN) + "."),
				row("Clade", "inherited, never mutated", "",
						"Diet is fixed by design; species emerge."),
				row("A newborn's books", "exactly what its parents paid", "",
						"Glycogen, birth meal and the body priced as meat sum to the parents' spend; see breeding "
						+ "on the body page."));
		return s;
	}

	private static Map<String, Object> clades() {
		Map<String, Object> s = section("clades", "The four clades",
				"The clade is the one designed axis. It sets what a body can digest, who it can "
				+ "breed with and its silhouette; every other trait drifts. Each clade aims the "
				+ "forage sense at its own food and does its one act on arrival, so one starter "
				+ "brain can make any of the four livings. The reflexes below are what a mind "
				+ "does not decide.");
		rows(s,
				row("Clades", num(Genome.Clade.values().length), "",
						"Herbivore, predator, scavenger, parasite. The wire codes are frozen, so "
						+ "saved genomes keep their meaning."),
				row("Interbreeding", "never", "",
						"Species form only within a clade."),
				row("Recognition", "by body plan", "",
						"Each clade has its own silhouette; a mind's same-kind channel reads it."));
		groups(s,
				group("herbivore — grazes the living substrate",
						item("diet", "Vegetation underfoot: " + num(TestNPC.GRAZE_DEMAND)
								+ " units/tick at mass 1, scaled by mass and limited by gut "
								+ "room, so a sated body does not graze."),
						item("forage sense", "The richest patch in sight, scored density over "
								+ "distance and rechosen every "
								+ num(TestNPC.FORAGE_SCAN_PERIOD) + " ticks."),
						item("on arrival", "Grazes: the one act on ground, not on a body."),
						item("defence", "None built in. The threat and kin channels are there "
								+ "to read; fleeing is a policy minds evolve.")),
				group("predator — kills what it eats",
						item("diet", "Living bodies up to 0.5 + greed times its own size (1.5× "
								+ "by default), never past "
								+ num(TestNPC.PRED_PREY_RATIO_CAP) + "×. The meal is "
								+ num(TestNPC.LEAN_DENSITY) + " × the prey's mass, paid out "
								+ "bite by bite."),
						item("the bite", num(TestNPC.PRED_DAMAGE) + " hp every "
								+ num(TestNPC.PRED_BITE_PERIOD) + " ticks, so a kill takes ten "
								+ "seconds in reach. Every bite makes the quarry scream, as loud "
								+ "as the quarry is big."),
						item("the hunt", "One quarry, scored value over effort, kept until a "
								+ "rival beats its score × determination. A chase stuck for "
								+ num(TestNPC.HUNT_GIVEUP_TICKS)
								+ " ticks ends, and so does one when the hunter is "
								+ "exhausted (glycogen at the floor)."),
						item("the search", "Hungry with no food in sense, it goes and looks. A hunter "
								+ "is the only clade whose hunger does; thirst searches in all four."),
						item("appetite gates", "Hunts above " + num(TestNPC.PRED_HUNT_HUNGER)
								+ " hunger and stops killing below " + num(TestNPC.PRED_FULL_HUNGER)
								+ ", since a full gut wastes the prey. Eats its own kind only above "
								+ num(TestNPC.STARVE_HUNGER) + "."),
						item("taboos", "Never parasites or machines; rivals only in "
								+ "desperation."),
						item("no founding floor", "A hunter is the size its genome says. A small "
								+ "one has a small menu, and selection decides if that is a living."),
						item("never grazes", "It eats prey only; grass would be a second "
								+ "income the niche is not priced for.")),
				group("scavenger — eats what is already dead",
						item("diet", "Carrion only: " + pct(TestNPC.CARRION_BITE)
								+ " of a body per tick, from " + num(TestNPC.CARRION_REACH)
								+ " tiles beyond touching. It cannot kill, and a living body is "
								+ "not food to it."),
						item("forage sense", "The best carcass smelled within "
								+ num(TestNPC.CARRION_SCENT_R) + " tiles. Scent works through "
								+ "walls and dark, and it rescans every tick because a rival can "
								+ "eat the find first."),
						item("the ranging trade", "Travel costs it " + pct(TestNPC.SCAVENGER_TRAVEL)
								+ " of an ordinary body's bill, and steward-seeded founders "
								+ "stride " + num(TestNPC.SCAVENGER_STRIDE) + "× faster: its "
								+ "living is covering ground."),
						item("on arrival", "Bites the carcass. A found body is worth exactly "
								+ "what a killed one is.")),
				group("parasite — drinks a living body",
						item("diet", "Rides a bigger living body and takes "
								+ num(TestNPC.PARA_BITE) + " hp every "
								+ num(TestNPC.PARA_BITE_PERIOD) + " ticks, digesting that "
								+ "share of the host's carcass value. It is the slowest way to "
								+ "eat, and the only one that works on hosts far bigger than "
								+ "itself. It cannot graze or scavenge."),
						item("host sense", "Warm bodies bigger than itself within "
								+ num(TestNPC.HOST_SENSE_R) + " tiles, by scent; a predator is "
								+ "never a host. Its forage channel points at the nearest, and "
								+ "reads \"on it\" while riding."),
						item("on arrival", "Latches. The grip holds while the forage intent "
								+ "does, so a mind that turns to water climbs off. A host that "
								+ "dies is let go."),
						item("size ceiling", "Capped at " + num(TestNPC.PARASITE_MAX_SIZE_PX)
								+ " px: smaller than any likely host, which makes it hard to "
								+ "buck off."),
						item("immunities", "Predators ignore it and parasites never ride "
								+ "parasites. Its limits are the host bucking and its own four "
								+ "books.")));
		return s;
	}

	// --- the body page's closing section --------------------------------------

	private static Map<String, Object> veto() {
		Map<String, Object> s = section("constraints", "The body's veto",
				"Actuators express intent; the body sets the limits. No mind can steer harder, "
				+ "reach further, bite faster or breed on less than the body allows. Collapse "
				+ "uses the same veto: empty glycogen removes the costly actions, so the body "
				+ "enforces exhaustion.");
		rows(s,
				row("Steering", "≤ " + num(TestNPC.MAX_TURN), "radians/tick",
						"The body's own steering, to a target, along a search or to a mate."),
				row("Speed", "pace × the genome's top speed", "",
						"Full speed only to flee or chase. Never past the engine's "
						+ num(net.hedinger.prototype.engine.Entity.MAX_STEP)
						+ " tiles/tick step limit; a step into a wall moves nothing."),
				row("Reach", num(TestNPC.ATTACK_REACH), "tiles beyond touching",
						"Bites, grabs and latches need contact range."),
				row("A mouth's pace", "one bite per " + num(TestNPC.PRED_BITE_PERIOD), "ticks",
						"Holding attack high does not bite faster. A non-hunter's bite is a gnaw: "
						+ num(TestNPC.ATTACK_DAMAGE) + " hp, for fighting, not feeding."),
				row("Collapse", "below " + pct(NPC.EXHAUSTION) + " of glycogen", "",
						"No biting, grabbing, breeding or holding a captive; only a crawl at "
						+ pct(NPC.CRAWL_SPEED) + " of top speed."),
				row("Grab and ride", "smaller only / larger only", "",
						"A captor must be larger than its captive; a rider must be smaller than its "
						+ "carrier. Nothing carries while carried."),
				row("Fertility", "grown, womb empty", "",
						"Age is the only gate. A pregnant body cannot be fertilised again until it gives birth."),
				row("Attention", num(TestNPC.TRACK_MIN) + " – " + num(TestNPC.TRACK_MAX),
						"targets",
						"One tracked thing per " + num(TestNPC.TRACK_PER_INSTR)
						+ " brain instructions past the first: a wider mind is a slower one."));
		return s;
	}

	private static String pool() {
		StringBuilder b = new StringBuilder();
		for (double c : Brain.CONST) {
			b.append(b.length() == 0 ? "" : ", ").append(num(c));
		}
		return b.toString();
	}

	// --- shaping helpers ------------------------------------------------------

	private static Map<String, Object> section(String id, String title, String intro) {
		Map<String, Object> s = new LinkedHashMap<>();
		s.put("id", id);
		s.put("title", title);
		s.put("intro", intro);
		s.put("rows", new ArrayList<Map<String, String>>());
		return s;
	}

	@SafeVarargs
	private static void rows(Map<String, Object> section, Map<String, String>... rs) {
		@SuppressWarnings("unchecked")
		List<Map<String, String>> list = (List<Map<String, String>>) section.get("rows");
		for (Map<String, String> r : rs) {
			list.add(r);
		}
	}

	/** A named list of channels, for the sections that describe a surface rather
	 *  than a quantity. Each group carries its items in reading order. */
	@SafeVarargs
	private static void groups(Map<String, Object> section, Map<String, Object>... gs) {
		List<Map<String, Object>> list = new ArrayList<>();
		for (Map<String, Object> g : gs) {
			list.add(g);
		}
		section.put("groups", list);
	}

	@SafeVarargs
	private static Map<String, Object> group(String title, Map<String, String>... items) {
		Map<String, Object> g = new LinkedHashMap<>();
		g.put("title", title);
		List<Map<String, String>> list = new ArrayList<>();
		for (Map<String, String> i : items) {
			list.add(i);
		}
		g.put("items", list);
		return g;
	}

	private static Map<String, String> item(String name, String detail) {
		Map<String, String> i = new LinkedHashMap<>();
		i.put("name", name);
		i.put("detail", detail);
		return i;
	}

	/** One sensor, named by the wire name the engine itself uses. Taking the name
	 *  from {@link AgentIO#SENSOR_NAMES} rather than typing it means a channel
	 *  renamed in the contract is renamed here, and a channel documented under a
	 *  name that no longer exists cannot happen. The index is also what lets a test
	 *  demand that every channel is covered exactly once. */
	private static Map<String, String> sense(int idx, String detail) {
		Map<String, String> i = item(AgentIO.SENSOR_NAMES[idx], detail);
		i.put("idx", String.valueOf(idx));
		return i;
	}

	/** One actuator, likewise named by {@link AgentIO#ACT_NAMES}. */
	private static Map<String, String> act(int idx, String detail) {
		Map<String, String> i = item(AgentIO.ACT_NAMES[idx], detail);
		i.put("idx", String.valueOf(idx));
		return i;
	}

	private static Map<String, String> row(String label, String value, String unit, String note) {
		Map<String, String> r = new LinkedHashMap<>();
		r.put("label", label);
		r.put("value", value);
		r.put("unit", unit);
		r.put("note", note);
		return r;
	}

	private static void table(Map<String, Object> section, String caption,
			List<String> headers, List<List<String>> rows) {
		Map<String, Object> t = new LinkedHashMap<>();
		t.put("caption", caption);
		t.put("headers", headers);
		t.put("rows", rows);
		section.put("table", t);
	}

	// --- number formatting ----------------------------------------------------
	// A reference page that prints 0.30000000000000004 is not a reference page.

	/** A value with its trailing zeros trimmed: 8.0 -> "8", 0.0005 -> "0.0005". */
	static String num(double v) {
		if (v == Math.rint(v) && Math.abs(v) < 1e15) {
			return String.valueOf((long) v);
		}
		return trim(String.format(java.util.Locale.ROOT, "%.6f", v));
	}

	/** Rounded to {@code dp} places, trailing zeros trimmed. */
	static String round(double v, int dp) {
		return trim(String.format(java.util.Locale.ROOT, "%." + dp + "f", v));
	}

	/** Small rates readably: three significant figures rather than a wall of zeros. */
	static String sci(double v) {
		if (v == 0) {
			return "0";
		}
		int dp = Math.max(0, 2 - (int) Math.floor(Math.log10(Math.abs(v))));
		return trim(String.format(java.util.Locale.ROOT, "%." + Math.min(dp, 12) + "f", v));
	}

	/** A fraction as a percentage: 0.75 -> "75%". */
	static String pct(double v) {
		return round(v * 100, 2) + "%";
	}

	private static String trim(String s) {
		if (s.indexOf('.') < 0) {
			return s;
		}
		s = s.replaceAll("0+$", "");
		return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
	}
}
