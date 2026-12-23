package net.hedinger.prototype.server;

import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import io.javalin.Javalin;
import io.javalin.http.ContentType;
import io.javalin.http.staticfiles.Location;

import net.hedinger.prototype.sim.Mechanics;
import net.hedinger.prototype.sim.SimCommand;
import net.hedinger.prototype.sim.SpawnItemCommand;

/**
 * The world server (MODERNIZATION.md Phase 2): one live, deterministic world
 * behind a small HTTP+WebSocket surface.
 *
 * <pre>
 *   GET  /                      debug viewer page (Phase 3 replaces it)
 *   GET  /api/health            liveness, current tick, and tick cost vs budget
 *   GET  /api/world             world info (seed, geometry, tick, viewers)
 *   POST /api/world/reset       fresh world from {"seed": n}
 *   GET  /api/world/layers/{z}/{cx}_{cy}.png  baked ground chunk (level z)
 *   WS   /api/world/stream      hello+full on connect, ~10 Hz deltas after;
 *                               accepts {"cmd": ...} messages (see below)
 * </pre>
 *
 * WebSocket commands: {@code spawnItem} (kind food|crate|hazard, x, y) mutates
 * the world through the tick-boundary command queue — logged, deterministic,
 * replayable; {@code pause}/{@code resume}/{@code speed} shape wall-clock
 * pacing only; {@code reset} rebuilds the world from a seed.
 *
 * <p>Config via env or args: {@code PORT} (default 7070), {@code SEED}
 * (default 42).
 */
public final class ServerMain {

	public static void main(String[] args) {
		long seed = Long.parseLong(cfg(args, "SEED", "7"));
		int port = Integer.parseInt(cfg(args, "PORT", "7070"));
		// Public-deploy gate (MODERNIZATION.md Phase 5): when COMMAND_TOKEN is
		// set, viewing stays open but every mutating verb — WS commands and the
		// reset endpoint — requires the token. Unset (local dev) means open.
		String token = cfg(args, "COMMAND_TOKEN", "");
		// Built commit (set by the publish workflow -> Docker GIT_SHA); lets
		// /api/health report exactly which commit is live, so a deploy is
		// verifiable from outside. "dev" for a plain local run. Shown short.
		String commit = cfg(args, "BUILD_VERSION", "dev");
		String commitShort = commit.length() > 7 ? commit.substring(0, 7) : commit;
		// When this instance started running = when it was (re)deployed. Emitted
		// as an ISO-8601 instant (UTC) so the client can render it in the
		// viewer's local time.
		String deployedAt = java.time.Instant
				.ofEpochMilli(java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime())
				.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
				.toString();

		// World size: 0 (default) uses the built-in size; set WORLD_COLS/WORLD_ROWS
		// to override — e.g. to scale down under a tight heap without a rebuild.
		int worldCols = Integer.parseInt(cfg(args, "WORLD_COLS", "0"));
		int worldRows = Integer.parseInt(cfg(args, "WORLD_ROWS", "0"));
		// Which world to host: "demo" (default) is the living ecosystem;
		// "blackmesa" is the authored, uninhabited desert facility. The demo
		// stays the default so the public deploy is unaffected by the flag
		// existing.
		String worldKind = cfg(args, "WORLD", "demo");
		// The sprite catalog pre-renders BEFORE the live world exists: its staged
		// scenes tick and draw from the shared engine RNG, which must never be
		// touched once the deterministic sim thread is running.
		SpriteCatalog catalog = SpriteCatalog.render();
		WorldHost host = new WorldHost(seed, worldCols, worldRows, worldKind);

		Javalin app = Javalin.create(c -> {
			c.showJavalinBanner = false;
			// The real client (client/dist, built by `npm run build`) wins when
			// present; the bundled Phase 2 debug page remains the fallback so the
			// server is usable straight from a bare checkout. Handlers resolve in
			// the order added.
			String clientDir = cfg(args, "CLIENT_DIR", "client/dist");
			if (java.nio.file.Files.isDirectory(java.nio.file.Path.of(clientDir))) {
				c.staticFiles.add(clientDir, Location.EXTERNAL);
				System.out.println("serving web client from " + clientDir);
			}
			c.staticFiles.add("/public", Location.CLASSPATH);
		});

		// Count every contact, once, before anything else handles it. Hashed inside
		// VisitorLog -- the address itself is read here and never stored. X-Forwarded-For
		// matters because Caddy sits in front: without it every visitor would look like
		// the proxy and the distinct count would be 1 forever.
		//
		// Only the initial dispatch counts. Jetty re-enters this handler when it
		// forwards "/" to the welcome file, so counting every dispatch would bill the
		// site root -- the single most requested URL here -- at double everything else.
		app.before(ctx -> {
			if (ctx.req().getDispatcherType() == jakarta.servlet.DispatcherType.REQUEST) {
				host.visitors.record(VisitorLog.clientAddress(ctx.ip(), ctx.header("X-Forwarded-For")));
			}
		});

		// Liveness, and whether the world is keeping up with real time. The runner
		// already times every tick into a rolling window; what was missing was anywhere
		// to read it. Cost alone is not actionable, so the budget it is measured
		// against travels with it: at 33 t/s a tick has 30.3 ms, and once the average
		// passes that the loop can no longer drain its time bank and the world quietly
		// runs slow -- no crash, no error, just behind. That is the failure worth being
		// able to see from outside.
		app.get("/api/health", ctx -> {
			double tickMs = host.runner().avgTickMillis();
			double budgetMs = 1000.0 / net.hedinger.prototype.sim.SimulationRunner.TICKS_PER_SECOND;
			// Whether the loop is still ADVANCING the world, asked of the loop
			// rather than inferred from its numbers. Every figure below comes from
			// the last snapshot and the running average, and both of those stay
			// exactly as they were the moment a tick throws -- so a world whose sim
			// thread had been dead for a day and a half served tick 2141088 with
			// tickMillis 28.2 and keepingUp true, which is the one thing this
			// endpoint exists to have caught.
			boolean ticking = host.runner().ticking();
			Throwable died = host.runner().tickError();
			java.util.Map<String, Object> body = new java.util.LinkedHashMap<String, Object>();
			body.put("ok", ticking);
			body.put("ticking", ticking);
			body.put("tick", host.runner().snapshot().tick());
			body.put("entities", host.runner().snapshot().entities().size());
			body.put("tickMillis", Math.round(tickMs * 1000) / 1000.0);
			body.put("tickBudgetMillis", Math.round(budgetMs * 1000) / 1000.0);
			body.put("tickLoad", budgetMs <= 0 ? 0 : Math.round(tickMs / budgetMs * 1000) / 1000.0);
			// Keeping up is a claim about a world that is running. A stopped one is
			// not keeping up with anything.
			body.put("keepingUp", ticking && tickMs < budgetMs);
			// The worst of the last minute, which the mean hides: a world can average
			// its budget and still stop for a second at a time. gapMs is the longest
			// the world stood still, tickMs the costliest tick, lockMs the longest the
			// loop waited for another thread to give the world back; gc is the JVM's
			// collections since boot, read twice to see a pause land.
			double[] worst = host.runner().worstMillis();
			java.util.Map<String, Object> w = new java.util.LinkedHashMap<String, Object>();
			w.put("gapMs", Math.round(worst[0] * 10) / 10.0);
			w.put("tickMs", Math.round(worst[1] * 10) / 10.0);
			w.put("lockMs", Math.round(worst[2] * 10) / 10.0);
			body.put("worstLastMinute", w);
			// The last few ticks that ran past a quarter second, each with where its
			// time went (census, entities and the costliest one, levels, snapshot).
			body.put("slowTicks", host.runner().slowTicks());
			long gcMs = 0, gcCount = 0;
			for (java.lang.management.GarbageCollectorMXBean gc
					: java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
				gcMs += Math.max(0, gc.getCollectionTime());
				gcCount += Math.max(0, gc.getCollectionCount());
			}
			body.put("gc", java.util.Map.of("ms", gcMs, "count", gcCount));
			body.put("tickErrors", host.runner().tickErrorCount());
			body.put("tickError", died == null ? null
					: died.getClass().getName() + (died.getMessage() == null
							? "" : ": " + died.getMessage()));
			body.put("commit", commitShort);
			body.put("deployedAt", deployedAt);
			// How the world came through the deploy: kept from the save, reset,
			// or fresh -- and why, so a reset nobody asked for is visible.
			body.putAll(host.bootInfo());
			// The disk the save and the recording live on: a full one stops
			// both without an error anyone would see.
			body.put("disk", host.diskInfo());
			ctx.status(ticking ? 200 : 503).json(body);
		});

		// Ops metrics: sim cost, world size, viewers, uptime, heap.
		app.get("/api/metrics", ctx -> ctx.json(host.metrics()));

		// The headcount by trophic role over time, for the population graph. Served
		// from the server's own ring rather than accumulated in the browser, so a
		// viewer who opens the page at tick nine million still sees the last few
		// hours instead of starting from a blank chart.
		app.get("/api/population", ctx -> ctx.json(host.population()));
		// Just the latest of it: the living by role and their sum, which the
		// toolbar's population button carries as its count.
		app.get("/api/population/now", ctx -> ctx.json(host.headcount()));

		// Where each role lives and how far it has come: counts by level, born
		// against seeded, generations, colour drift and mean genes, per role.
		// Read-only; a viewer's stream shows one level, this shows them all.
		app.get("/api/census", ctx -> ctx.json(host.census()));

		// The stream's full frame as one GET (?z= for one level, as the stream
		// counts levels; none for all): every body's id, kind and pose, for
		// tools that cannot hold a websocket. Pair with /api/world/genome/{id}.
		app.get("/api/world/frame", ctx -> {
			String z = ctx.queryParam("z");
			ctx.contentType("application/json").result(host.frame(z == null ? null : Integer.valueOf(z)));
		});

		// The same census one level finer: headcount by SPECIES over time, so a
		// viewer can watch a lineage thin out, die, and the niche get reseeded
		// with a fresh one — none of which the four role lines can show.
		app.get("/api/lineage", ctx -> ctx.json(host.lineage()));

		// The Sankey behind the lineage panel: stage snapshots of WHO exists,
		// with exact per-individual flows between them — continuations, drifts
		// across a species boundary, births and deaths. Counts say how many; a
		// flow says where the heads went, which no series of totals can.
		app.get("/api/lineage/flows", ctx -> {
			// ?cols=N asks for up to N columns (clamped to the ring); absent, the
			// panel's twelve. A malformed number is the default, not a 500.
			int cols = WorldHost.LINEAGE_COLS;
			String q = ctx.queryParam("cols");
			if (q != null) {
				try {
					cols = Integer.parseInt(q);
				} catch (NumberFormatException e) {
					cols = WorldHost.LINEAGE_COLS;
				}
			}
			ctx.json(host.lineageFlows(cols));
		});

		// Prometheus text exposition of the same numbers, for scraping.
		app.get("/metrics", ctx -> {
			StringBuilder b = new StringBuilder();
			host.metrics().forEach((k, v) -> {
				if (v instanceof Number || v instanceof Boolean) {
					double num = v instanceof Boolean bool ? (bool ? 1 : 0) : ((Number) v).doubleValue();
					b.append("bluproto_").append(k).append(' ').append(num).append('\n');
				}
			});
			ctx.contentType("text/plain; version=0.0.4").result(b.toString());
		});

		// The help page: ONE page, at /help, drawn by the viewer's own code.
		// That is the question worth answering -- what does the art look like to
		// someone who opens the world -- and there is exactly one answer to it.
		//
		// The /web and /java variants are gone. /java rendered a second, differently
		// organised catalog from the Java pipeline, and /web was an alias for a
		// distinction that no longer exists. Two pages that both claimed to be "the
		// catalog" was not a feature: it is what let this route serve the java page
		// on every deploy for weeks without anyone being able to tell, because the
		// wrong answer looked like a real catalog. The java bakes are still served
		// as ASSETS under /help/*.png -- the client page composites several of
		// them -- they simply no longer have a page of their own.
		java.io.File clientDir = new java.io.File(cfg(args, "CLIENT_DIR", "client/dist"));
		// What this running build is, for cache validation. deployedAt is the
		// process start time, so this changes on every deploy AND every local
		// restart -- which is what a catalog needs: the art it shows is rebuilt
		// with the server, under filenames that never change.
		String buildTag = commitShort + "@" + deployedAt;

		// One handler shape for every client documentation page (/help and its
		// genome/body subpages), parameterised only by the built file it serves.
		java.util.function.Function<String, io.javalin.http.Handler> clientPage = name -> ctx -> {
			// Never cached. These are the normative record of what the art and the
			// rules currently look like (ART-STYLE.md), so a stale copy is worse
			// than no copy -- it asserts, with authority, something that is no
			// longer true. Each page is small and rebuilt on every deploy under the
			// same URL, so there is nothing here worth a cache hit.
			ctx.header("Cache-Control", "no-store");
			ctx.contentType("text/html");
			// Two places the client page can live: the external dist a dev run points
			// at, and the copy `copyClient` folds into the jar -- which is the only
			// one that exists in the deployed image, since the Dockerfile's runtime
			// stage copies just the server install and res/. Asking only the
			// filesystem is what made this route serve something else entirely on
			// every deploy for weeks.
			java.io.File f = new java.io.File(clientDir, name);
			if (f.isFile()) {
				ctx.result(java.nio.file.Files.readAllBytes(f.toPath()));
				return;
			}
			try (java.io.InputStream in =
					ServerMain.class.getResourceAsStream("/public/" + name)) {
				if (in != null) {
					ctx.result(in.readAllBytes());
					return;
				}
			}
			// No client build anywhere: say so, rather than substituting a different
			// page. Serving a plausible-looking stand-in is precisely how the missing
			// catalog stayed invisible -- a 503 that names the cause is worth more
			// than a page that answers a question nobody asked.
			ctx.status(503).result("<h1>page unavailable</h1><p>No web client "
					+ "build was found — neither <code>client/dist/" + name + "</code> nor "
					+ "<code>public/" + name + "</code> in the server jar. Run "
					+ "<code>npm run build</code> in <code>client/</code>, or build the "
					+ "server with <code>./gradlew :server:installDist</code>, which folds "
					+ "the client in.</p>");
		};
		// The reference, one topic a page. /help is the index; a mechanics topic is
		// /help/<id> (served by the /help/{file} route below, which knows the
		// topics), an art topic /help/art/<id>. Exact paths win over {file}.
		app.get("/help", clientPage.apply("help.html"));
		app.get("/help/body", ctx -> ctx.redirect("/help")); // was one page; its topics have their own now
		app.get("/help/art/{topic}", clientPage.apply("art.html"));
		app.get("/help/index.json", ctx -> ctx.json(Mechanics.topicIndex()));
		app.get("/help/topic/{id}", ctx -> {
			Object t = Mechanics.topic(ctx.pathParam("id"));
			if (t == null) {
				ctx.status(404);
				return;
			}
			ctx.json(t);
		});
		app.get("/help/energy", clientPage.apply("energy.html")); // the energy economy, in blocks
		app.get("/help/design", clientPage.apply("design.html")); // Bulkhead: the UI kit and its playground
		app.get("/edit", clientPage.apply("edit.html")); // the genome editor
		app.get("/compare", clientPage.apply("compare.html")); // two genomes side by side
		app.get("/help/energy.json", ctx -> ctx.json(Mechanics.energyPage()));
		// It was /sprites while it was only a sprite catalog. It is growing into the
		// place the world explains itself -- what a badge means, and in time what
		// metabolism costs and where energy comes from -- and a URL that says
		// "sprites" would be describing one shelf of it. The old path still resolves:
		// links to it are out in the world and a rename is no reason to break them.
		app.get("/sprites", ctx -> ctx.redirect("/help"));
		// The reference bodies the help page draws, as shape keys. Not pictures: the
		// page stamps these through the same atlas path the live view uses, so what
		// it shows is what a viewer sees rather than a second rendering of it.
		app.get("/help/bodies.json", ctx -> ctx.json(SpriteCatalog.referenceBodies()));
		// The tile catalog: every ground type in the world — name, code, flags
		// and variants — grouped by function, baked at boot by the same layer
		// renderer that bakes the served map. A page of record like /help, but
		// server-rendered whole, because ground IS server-baked: for tiles the
		// bake is the live rendering, not a picture of it.
		app.get("/tiles", ctx -> {
			// Never cached, for the same reason /help is not: a page of record
			// that is out of date is worse than one that is missing, because it
			// keeps answering with the old world's authority. This page is built
			// from the enum and the boot-time bakes on every request, so the
			// server's copy is always current -- caching it downstream is the
			// only way it can go stale, and there is nothing here worth the hit.
			ctx.header("Cache-Control", "no-store");
			ctx.html(catalog.tilesPage());
		});
		app.get("/tiles/{file}", ctx -> {
			String name = ctx.pathParam("file");
			byte[] bytes = name.matches("[A-Za-z0-9_-]+\\.(png|gif)") ? catalog.asset(name) : null;
			if (bytes == null) {
				ctx.status(404);
				return;
			}
			String etag = "\"" + buildTag + "-" + name + "\"";
			if (etag.equals(ctx.header("If-None-Match"))) {
				ctx.status(304);
				return;
			}
			ctx.contentType(SpriteCatalog.contentType(name))
					.header("Cache-Control", "no-cache")
					.header("ETag", etag)
					.result(bytes);
		});
		io.javalin.http.Handler topicPage = clientPage.apply("topic.html");
		app.get("/help/{file}", ctx -> {
			String name = ctx.pathParam("file");
			if (Mechanics.topic(name) != null) {
				topicPage.handle(ctx); // a mechanics topic: its page, not an asset
				return;
			}
			byte[] bytes = name.matches("[A-Za-z0-9_-]+\\.(png|gif)") ? catalog.asset(name) : null;
			if (bytes == null) {
				ctx.status(404);
				return;
			}
			// These are baked by THIS build under names that never change, so a
			// plain max-age served week-old art from a browser (and from Cloudflare)
			// after a redeploy -- the catalog would show the previous release's
			// sprites next to this release's live canvases and read as drift.
			// `no-cache` keeps the copy but forces revalidation; the ETag carries
			// the build, so an unchanged deploy still costs only a 304.
			String etag = "\"" + buildTag + "-" + name + "\"";
			if (etag.equals(ctx.header("If-None-Match"))) {
				ctx.status(304);
				return;
			}
			ctx.contentType(SpriteCatalog.contentType(name))
					.header("Cache-Control", "no-cache")
					.header("ETag", etag)
					.result(bytes);
		});

		// Download the current session as a replayable recording (seed + log).
		app.get("/api/world/recording", ctx ->
				ctx.header("Content-Disposition", "attachment; filename=recording.json")
						.json(host.recording()));

		// Replay/reconstruct: rebuild the world at any past tick. GET replays the
		// live session's recording; POST replays an uploaded one.
		app.get("/api/replay", ctx -> {
			long tick = ctx.queryParamAsClass("tick", Long.class).getOrDefault(Long.MAX_VALUE);
			ctx.json(host.replay(host.recording(), tick));
		});
		app.post("/api/replay", ctx -> {
			net.hedinger.prototype.sim.Recording rec =
					Protocol.JSON.readValue(ctx.body(), net.hedinger.prototype.sim.Recording.class);
			long tick = ctx.queryParamAsClass("tick", Long.class).getOrDefault(Long.MAX_VALUE);
			ctx.json(host.replay(rec, tick));
		});

		app.get("/api/world", ctx -> {
			var w = host.runner().world();
			var s = host.runner().snapshot();
			ctx.json(Map.of(
					"seed", host.seed(),
					"cols", w.getColums(),
					"rows", w.getRows(),
					"levels", w.getLevels(),
					"tileSize", net.hedinger.prototype.engine.ResourceManager.tileSize,
					"tick", s.tick(),
					"entities", s.entities().size(),
					"paused", host.runner().isPaused(),
					"speed", host.runner().getSpeed(),
					"viewers", host.viewers()));
		});

		app.post("/api/world/reset", ctx -> {
			if (!token.isEmpty() && !token.equals(ctx.header("X-Command-Token"))) {
				ctx.status(403).json(Map.of("ok", false, "error", "command token required"));
				return;
			}
			JsonNode body = Protocol.read(ctx.body().isBlank() ? "{}" : ctx.body());
			long s = body.path("seed").asLong(System.nanoTime() & 0xFFFFFF);
			host.reset(s);
			ctx.json(Map.of("ok", true, "seed", s));
		});

		// Baked procedural-creature sprite atlas for a SHAPE key (the `pheno`
		// field on streamed entities). Colour-neutral: the client re-tints with
		// the entity's rgb, so one sheet serves a shape's every colour variant.
		// Immutable per key -> cache hard.
		app.get("/api/world/atlas/{key}.png", ctx -> {
			byte[] png = AtlasBaker.atlas(Long.parseLong(ctx.pathParam("key").replace(".png", "")));
			if (png == null) {
				ctx.status(404);
				return;
			}
			ctx.contentType(ContentType.IMAGE_PNG)
					.header("Cache-Control", "public, max-age=86400")
					.result(png);
		});

		// The steward's drone rank, for the viewer's "next drone" button: where
		// each one is, on whatever floor it is on. Not level-filtered, unlike the
		// entity stream — a viewer on the surface has to be able to find a machine
		// parked two floors down without knowing to look there first.
		app.get("/api/world/drones", ctx -> ctx.json(host.droneRank()));

		// Tap-to-inspect: full detail for one entity (genome, energy, state).
		app.get("/api/world/entity/{id}", ctx -> {
			var d = host.entityDetail(Integer.parseInt(ctx.pathParam("id")));
			if (d == null) {
				ctx.status(404).json(Map.of("error", "no such entity"));
				return;
			}
			ctx.json(d);
		});

		// Mind inspector: the creature's evolvable LGP program, live registers and
		// program counter, and the sensor/actuator vectors it read/wrote last tick.
		app.get("/api/world/mind/{id}", ctx -> {
			var d = host.mindDetail(Integer.parseInt(ctx.pathParam("id")));
			if (d == null) {
				ctx.status(404).json(Map.of("error", "no such entity"));
				return;
			}
			ctx.json(d);
		});

		// Genome export (read-only): a creature's whole heritable definition, brain
		// included, as a portable savefile string — back it up, re-inject it below.
		// One creature's family line: its chain of ancestors and its remembered
		// children, from the world's birth registry. The inspector's lineage tab.
		app.get("/api/world/lineage/{id}", ctx ->
				ctx.json(host.entityLineage(Integer.parseInt(ctx.pathParam("id")))));

		app.get("/api/world/genome/{id}", ctx -> {
			var d = host.genomeExport(Integer.parseInt(ctx.pathParam("id")));
			if (d == null) {
				ctx.status(404).json(Map.of("error", "no such entity"));
				return;
			}
			ctx.json(d);
		});

		// Genome injection (token-gated, like reset/spawn): drop a creature built
		// from an exported genome into the live world. Body: {"genome": "<encoded>",
		// "x": .., "y": .., "z": ..}; position defaults to the surface centre.
		app.post("/api/world/genome", ctx -> {
			if (!token.isEmpty() && !token.equals(ctx.header("X-Command-Token"))) {
				ctx.status(403).json(Map.of("ok", false, "error", "command token required"));
				return;
			}
			JsonNode body = Protocol.read(ctx.body().isBlank() ? "{}" : ctx.body());
			String encoded = body.path("genome").asText("");
			var w = host.runner().world();
			double x = body.path("x").asDouble(w.getColums() / 2.0);
			double y = body.path("y").asDouble(w.getRows() / 2.0);
			double z = body.path("z").asDouble(w.getSurfaceZ()); // the ground, wherever it sits
			long tick = host.injectGenome(encoded, x, y, z);
			if (tick < 0) {
				ctx.status(400).json(Map.of("ok", false, "error", "malformed genome"));
				return;
			}
			ctx.json(Map.of("ok", true, "tick", tick, "x", x, "y", y, "z", z));
		});

		// The genome editor (see GenomeEditor): the form's schema, a genome taken
		// apart for it, and the form put back together. All three are pure and
		// open to read -- nothing here touches the world; placing the result is
		// the token-gated injection above, and the page is /edit.
		app.get("/api/genome/schema", ctx -> ctx.json(net.hedinger.prototype.sim.GenomeEditor.schema()));
		app.post("/api/genome/describe", ctx -> {
			JsonNode body = Protocol.read(ctx.body().isBlank() ? "{}" : ctx.body());
			try {
				ctx.json(net.hedinger.prototype.sim.GenomeEditor.describe(body.path("genome").asText("")));
			} catch (IllegalArgumentException e) {
				ctx.status(400).json(Map.of("ok", false, "error", String.valueOf(e.getMessage())));
			}
		});
		app.post("/api/genome/compare", ctx -> {
			JsonNode body = Protocol.read(ctx.body().isBlank() ? "{}" : ctx.body());
			try {
				ctx.json(net.hedinger.prototype.sim.GenomeEditor.compare(body.path("a").asText(""), body.path("b").asText("")));
			} catch (IllegalArgumentException e) {
				ctx.status(400).json(Map.of("ok", false, "error", String.valueOf(e.getMessage())));
			}
		});
		app.post("/api/genome/assemble", ctx -> {
			JsonNode body = Protocol.read(ctx.body().isBlank() ? "{}" : ctx.body());
			try {
				@SuppressWarnings("unchecked")
				Map<String, Object> genes = body.has("genes") && !body.get("genes").isNull()
						? Protocol.JSON.convertValue(body.get("genes"), Map.class) : null;
				@SuppressWarnings("unchecked")
				java.util.List<java.util.List<Number>> code = body.has("code") && !body.get("code").isNull()
						? Protocol.JSON.convertValue(body.get("code"), java.util.List.class) : null;
				Integer clade = body.has("clade") && !body.get("clade").isNull() ? body.get("clade").asInt() : null;
				String base = body.has("base") && !body.get("base").isNull() ? body.get("base").asText() : null;
				ctx.json(net.hedinger.prototype.sim.GenomeEditor.assemble(base, genes, clade, code,
						body.path("raw").asBoolean(false)));
			} catch (IllegalArgumentException e) {
				ctx.status(400).json(Map.of("ok", false, "error", String.valueOf(e.getMessage())));
			}
		});

		// The constants registry (see Tuning): every surveyed simulation
		// constant with its live value, boot default, and whether it is
		// frozen. Open to read — the debug panel is a viewer feature.
		app.get("/api/tuning", ctx -> ctx.json(Map.of(
				"ok", true,
				"constants", net.hedinger.prototype.sim.Tuning.list())));

		// Tuning writes (token-gated, like reset/spawn): body is a flat map of
		// {"Class.CONSTANT": number}. All-or-nothing: every key is validated
		// before anything is enqueued, so a typo cannot half-apply a batch.
		// Each change rides the command queue as its own TuneCommand — applied
		// at a tick boundary and recorded in the log, so replays re-tune
		// themselves exactly as the live world did.
		app.post("/api/tuning", ctx -> {
			if (!token.isEmpty() && !token.equals(ctx.header("X-Command-Token"))) {
				ctx.status(403).json(Map.of("ok", false, "error", "command token required"));
				return;
			}
			JsonNode body = Protocol.read(ctx.body().isBlank() ? "{}" : ctx.body());
			var changes = new java.util.LinkedHashMap<String, Double>();
			var bad = new java.util.ArrayList<String>();
			body.fields().forEachRemaining(e -> {
				double v = e.getValue().asDouble(Double.NaN);
				if (!net.hedinger.prototype.sim.Tuning.tunable(e.getKey())
						|| !Double.isFinite(v)) {
					bad.add(e.getKey());
				} else {
					changes.put(e.getKey(), v);
				}
			});
			if (!bad.isEmpty()) {
				ctx.status(400).json(Map.of("ok", false,
						"error", "not tunable: " + String.join(", ", bad)));
				return;
			}
			if (changes.isEmpty()) {
				ctx.status(400).json(Map.of("ok", false, "error", "no changes"));
				return;
			}
			long tick = -1;
			for (var e : changes.entrySet()) {
				tick = host.enqueue(
						new net.hedinger.prototype.sim.TuneCommand(e.getKey(), e.getValue()));
			}
			ctx.json(Map.of("ok", true, "applied", changes.size(), "tick", tick));
		});

		// Baked ground as map chunks: level z, chunk (cx, cy). Immutable per world
		// -> cache hard. The client streams only the chunks in view.
		// Live vegetation for the depletion overlay. With ?since=SEQ (the web
		// client): quantised 5-state grid with sequence-numbered deltas — a
		// handful of packed (tile<<3|state) ints per poll instead of the whole
		// grid (see VegFeed). Without ?since: the legacy raw 0..100 byte grid,
		// kept for tooling.
		app.get("/api/world/vegetation/{z}", ctx -> {
			int z = Integer.parseInt(ctx.pathParam("z"));
			String since = ctx.queryParam("since");
			if (since != null) {
				var resp = host.vegetationSince(z, Long.parseLong(since));
				if (resp == null) {
					ctx.status(404);
					return;
				}
				ctx.json(resp);
				return;
			}
			byte[] v = host.vegetation(z);
			if (v == null) {
				ctx.status(404);
				return;
			}
			var w = host.runner().world();
			ctx.json(Map.of("cols", w.getColums(), "rows", w.getRows(),
					"data", java.util.Base64.getEncoder().encodeToString(v)));
		});

		// Static per-tile climate fields -- light, temperature, humidity -- for
		// the viewer's overlays. Fetched once per level: they are read off the
		// terrain and the terrain does not change.
		app.get("/api/world/climate/{field}/{z}", ctx -> {
			var resp = host.climate(ctx.pathParam("field"), Integer.parseInt(ctx.pathParam("z")));
			if (resp == null) {
				ctx.status(404);
				return;
			}
			ctx.json(resp);
		});

		// Static per-tile cover mask (1 = thicket) for the shrub canopy overlay.
		// Fetched once per level; the client draws foliage over entities in cover.
		app.get("/api/world/cover/{z}", ctx -> {
			byte[] c = host.cover(Integer.parseInt(ctx.pathParam("z")));
			if (c == null) {
				ctx.status(404);
				return;
			}
			var w = host.runner().world();
			ctx.json(Map.of("cols", w.getColums(), "rows", w.getRows(),
					"data", java.util.Base64.getEncoder().encodeToString(c)));
		});

		// Static per-tile water mask (1 water, 2 shallows, 3 pool, 4 mire) for
		// the glint overlay. Fetched once per level, like the cover mask.
		app.get("/api/world/water/{z}", ctx -> {
			byte[] c = host.water(Integer.parseInt(ctx.pathParam("z")));
			if (c == null) {
				ctx.status(404);
				return;
			}
			var w = host.runner().world();
			ctx.json(Map.of("cols", w.getColums(), "rows", w.getRows(),
					"data", java.util.Base64.getEncoder().encodeToString(c)));
		});

		// Static per-tile feature mask (WorldHost.features) for the client's
		// steam, magma and crystal layers.
		app.get("/api/world/features/{z}", ctx -> {
			byte[] c = host.features(Integer.parseInt(ctx.pathParam("z")));
			if (c == null) {
				ctx.status(404);
				return;
			}
			var w = host.runner().world();
			ctx.json(Map.of("cols", w.getColums(), "rows", w.getRows(),
					"data", java.util.Base64.getEncoder().encodeToString(c)));
		});

		// Static per-tile flow (speed | dir << 2 | step << 5, 0 still) for the
		// moving-water layer. Fetched once per level, like the water mask.
		app.get("/api/world/flow/{z}", ctx -> {
			byte[] c = host.flow(Integer.parseInt(ctx.pathParam("z")));
			if (c == null) {
				ctx.status(404);
				return;
			}
			var w = host.runner().world();
			ctx.json(Map.of("cols", w.getColums(), "rows", w.getRows(),
					"data", java.util.Base64.getEncoder().encodeToString(c)));
		});

		// The biome under each tile of a level (index into names, plus one; 0 none),
		// for the viewer's readout of where it is looking. Static per level.
		app.get("/api/world/biomes/{z}", ctx -> {
			byte[] c = host.biomes(Integer.parseInt(ctx.pathParam("z")));
			if (c == null) {
				ctx.status(404);
				return;
			}
			var w = host.runner().world();
			ctx.json(Map.of("cols", w.getColums(), "rows", w.getRows(),
					"names", net.hedinger.prototype.sim.Worlds.biomeNames(),
					"data", java.util.Base64.getEncoder().encodeToString(c)));
		});

		// The named buildings of a level, [name, x0, y0, x1, y1] a row (ends
		// included), for the viewer's readout. Static, fetched once per level.
		app.get("/api/world/places/{z}", ctx -> {
			ctx.json(Map.of("places", host.places(Integer.parseInt(ctx.pathParam("z")))));
		});

		// The trees and big shrubs of a level, [kind, gx, gy, layout, mirror] a
		// row. Static, fetched once per level like the flow.
		app.get("/api/world/flora/{z}", ctx -> {
			int[][] f = host.flora(Integer.parseInt(ctx.pathParam("z")));
			if (f == null) {
				ctx.status(404);
				return;
			}
			ctx.json(Map.of("plants", f));
		});

		// Tap-to-inspect a tile (debug): type, fertility, live vegetation/food.
		app.get("/api/world/tile/{z}/{x}/{y}", ctx -> {
			var d = host.tileDetail(Integer.parseInt(ctx.pathParam("x")),
					Integer.parseInt(ctx.pathParam("y")), Integer.parseInt(ctx.pathParam("z")));
			if (d == null) {
				ctx.status(404).json(Map.of("error", "no such tile"));
				return;
			}
			ctx.json(d);
		});

		// {chunk} is "cx_cy". The bake carries no vegetation (ground classes are
		// type-only); the client stamps its vegetation sprite layer on top.
		// The whole level small (LayerBaker.lowJpeg): the first picture a
		// viewer draws, replaced chunk by chunk as those arrive.
		app.get("/api/world/layers/{z}/low.jpg", ctx -> {
			byte[] jpg = host.lowMap(Integer.parseInt(ctx.pathParam("z")));
			if (jpg == null) {
				ctx.status(404);
				return;
			}
			ctx.contentType("image/jpeg")
					.header("Cache-Control", "public, max-age=86400")
					.result(jpg);
		});
		// Its alpha, as a greyscale PNG (LayerBaker.lowAlpha): the client puts
		// the two back together, so the low map is a window wherever the
		// level is. Registered before the chunk route, which would otherwise
		// take the name for a chunk and refuse it.
		app.get("/api/world/layers/{z}/lowalpha.png", ctx -> {
			byte[] png = host.lowAlpha(Integer.parseInt(ctx.pathParam("z")));
			if (png == null) {
				ctx.status(404);
				return;
			}
			ctx.contentType(ContentType.IMAGE_PNG)
					.header("Cache-Control", "public, max-age=86400")
					.result(png);
		});
		app.get("/api/world/layers/{z}/{chunk}.png", ctx -> {
			int z = Integer.parseInt(ctx.pathParam("z").replace(".png", ""));
			String[] p = ctx.pathParam("chunk").replace(".png", "").split("_");
			byte[] png = p.length == 2
					? host.chunk(z, Integer.parseInt(p[0]), Integer.parseInt(p[1]))
					: null;
			if (png == null) {
				ctx.status(404);
				return;
			}
			ctx.contentType(ContentType.IMAGE_PNG)
					.header("Cache-Control", "public, max-age=86400")
					.result(png);
		});

		app.ws("/api/world/stream", ws -> {
			ws.onConnect(host::onConnect);
			ws.onClose(host::onClose);
			ws.onMessage(ctx -> {
				try {
					JsonNode m = Protocol.read(ctx.message());
					String cmd = m.path("cmd").asText("");
					if (cmd.equals("level")) {
						// A view preference, not a mutation: read-only viewers
						// switch levels too, so this sits before the token gate.
						host.setViewerLevel(ctx, m.path("z").asInt(0),
								m.path("below").asBoolean(false));
						return;
					}
					if (!token.isEmpty() && !token.equals(m.path("token").asText(""))) {
						ctx.send(Protocol.write(Protocol.Error.of("command token required")));
						return;
					}
					switch (cmd) {
					case "spawnItem" -> {
						SimCommand c = SpawnItemCommand.parse(m.path("kind").asText(""),
								m.path("x").asDouble(), m.path("y").asDouble(), m.path("z").asDouble(0));
						if (c == null) {
							ctx.send(Protocol.write(Protocol.Error.of("unknown item kind")));
							return;
						}
						long tick = host.runner().enqueue(c);
						ctx.send(Protocol.write(Protocol.Ack.of(cmd, tick)));
					}
					case "pause" -> {
						host.runner().pause();
						host.announceStatus();
					}
					case "resume" -> {
						host.runner().resume();
						host.announceStatus();
					}
					case "speed" -> {
						host.runner().setSpeed(m.path("value").asDouble(1.0));
						host.announceStatus();
					}
					case "reset" -> host.reset(m.path("seed").asLong(host.seed()));
					default -> ctx.send(Protocol.write(Protocol.Error.of("unknown cmd: " + cmd)));
					}
				} catch (Exception e) {
					ctx.send(Protocol.write(Protocol.Error.of("bad message: " + e.getMessage())));
				}
			});
		});

		app.start(port);
		System.out.println("world server up: http://localhost:" + port + "  (seed " + seed + ")");
	}

	private static String cfg(String[] args, String key, String def) {
		for (String a : args) {
			if (a.startsWith(key + "=")) {
				return a.substring(key.length() + 1);
			}
		}
		String env = System.getenv(key);
		return env != null ? env : def;
	}

	private ServerMain() {
	}
}
