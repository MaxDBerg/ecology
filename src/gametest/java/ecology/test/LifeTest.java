package ecology.test;

import ecology.core.Land;
import ecology.core.Point;
import ecology.herd.Herd;
import ecology.herd.Herds;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** An ordinary world: herds come with new land, nothing comes later, and over many days the numbers stay sound. */
@SuppressWarnings("UnstableApiUsage")
public class LifeTest extends GameTest {
	private static final int SQUARES = 16;

	@Override
	void play() {
		String seed = System.getenv().getOrDefault("ECOLOGY_SEED", "7");
		try (TestSingleplayerContext game = context.worldBuilder().adjustSettings(w -> {
			var normal = w.getSettings().worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL);
			w.setWorldType(new WorldCreationUiState.WorldTypeEntry(normal));
			w.setSeed(seed);
			w.getGameRules().set(GameRules.SPAWN_MOBS, true, null);
		}).create()) {
			server = game.getServer();
			server.runCommand("gamemode creative @p");
			server.runCommand("time set noon");
			server.runCommand("difficulty peaceful");
			long begin = time();
			while (server.computeOnServer(s -> Herds.of(s.overworld()).land().size()) < 4 && time() - begin < 20 * 40) context.waitTicks(10);
			if (part("start")) {
				start();
				nothingComesLater();
			}
			if (part("hills")) hills();
			if (part("density")) density();
			if (part("empty")) empty();
			if (part("days")) {
				manyDays();
				hunt();
				cost();
			}
		}
	}

	private String summary() {
		return server.computeOnServer(s -> {
			List<Herd> all = Herds.of(s.overworld()).all();
			Map<String, Integer> kinds = all.stream().collect(Collectors.toMap(h -> h.speciesId().getPath(), h -> 1, Integer::sum, TreeMap::new));
			return "%d herds on %d squares, %d animals, %s".formatted(all.size(), Herds.of(s.overworld()).land().size(),
					all.stream().mapToInt(Herd::size).sum(), kinds);
		});
	}

	private int herds() {
		return server.computeOnServer(s -> Herds.of(s.overworld()).all().size());
	}

	private int animals() {
		return server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().mapToInt(Herd::size).sum());
	}

	/** Animals of the herd species that belong to no herd, near the player. */
	private long outside() {
		return server.computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false)
				.filter(e -> e instanceof Animal a && Herds.speciesOf(s.overworld(), e).isPresent() && ecology.entity.HerdAnimal.herdOf(a) == null
						&& !ecology.entity.Domestic.is(e)).count());
	}

	private void start() {
		report("new world: %s; %d animals outside herds", summary(), outside());
		if (herds() < 3) throw new AssertionError("no herds near the start");
		if (outside() > 0) throw new AssertionError("the game still adds animals to new land");
		Point near = server.computeOnServer(s -> {
			var p = s.overworld().players().getFirst();
			Point here = new Point(p.getX(), p.getZ());
			return Herds.of(s.overworld()).all().stream().map(Herd::centre).min(java.util.Comparator.comparingDouble(here::distance)).orElseThrow();
		});
		run(level -> {
			var p = level.players().getFirst();
			p.getAbilities().flying = true;
			p.onUpdateAbilities();
			level.getChunk((int) near.x() >> 4, (int) near.z() >> 4);
			int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) near.x() + 14, (int) near.z() + 14);
			p.teleportTo(near.x() + 14, y + 10, near.z() + 14);
			p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(near.x(), y, near.z()));
		});
		context.waitTicks(120);
		context.takeScreenshot("herd-at-start");
		int[] old = server.computeOnServer(s -> {
			Herds now = Herds.of(s.overworld()), read = now.fromOldSave(s.registryAccess());
			return new int[] {now.all().size(), read.all().size(), now.land().size(), read.land().size()};
		});
		report("read from an old save: %d of %d herds, %d squares from %d wide ones", old[1], old[0], old[3], old[2]);
		if (old[0] != old[1] || old[3] != old[2] * 4) throw new AssertionError("old worlds are not read right");
		int bytes = server.computeOnServer(s -> Herds.of(s.overworld()).savedSize(s.registryAccess()));
		report("on disk %d bytes for %d animals, these herds included", bytes, animals());
		report("loaded near the player: %s", server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().filter(Herd::isLoaded)
				.map(h -> h.size() + " " + h.speciesId().getPath() + (h.penned() ? " shut in" : "") + (h.thrives() ? "" : " in poor conditions")).toList()).toString());
	}

	private String why(java.util.UUID id) {
		return server.computeOnServer(t -> Herds.of(t.overworld()).all().stream().filter(h -> h.id().equals(id))
				.map(h -> h.surroundings(t.overworld())).findFirst().orElse("gone"));
	}

	/** Herds graze their way over real ground, for as long as a day is light, and one of each is chased over it. */
	private void hills() {
		server.runCommand("gamerule advance_time false");
		// to the largest herd near, not chickens
		Point big = server.computeOnServer(s -> Herds.of(s.overworld()).all().stream()
				.max(java.util.Comparator.comparingInt(h -> h.size() + (h.speciesId().getPath().equals("chicken") ? -20 : 0))).orElseThrow().centre());
		teleport(big);
		long wait = time();
		while (server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().noneMatch(h -> h.isLoaded() && h.centre().distance(big) < 60))
				&& time() - wait < 600) context.waitTicks(10);
		fastSeconds(5);
		var ids = server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().filter(Herd::isLoaded).map(Herd::id).toList());
		Map<java.util.UUID, List<Point>> stops = new java.util.HashMap<>();
		for (int i = 0; i < 90; i++) {
			fastSeconds(10);
			run(level -> Herds.of(level).all().stream().filter(h -> ids.contains(h.id())).forEach(h -> {
				var list = stops.computeIfAbsent(h.id(), k -> new java.util.ArrayList<>());
				list.add(h.centre());
			}));
		}
		int moved = 0;
		for (var id : ids) {
			var list = stops.getOrDefault(id, List.of());
			String line = server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().filter(h -> h.id().equals(id))
					.map(h -> h.speciesId().getPath() + " " + h.size() + ", lifted " + h.lifted + ", left behind " + h.leftBehind
							+ (h.penned() ? ", shut in" : "") + ", slowest search " + Math.round(h.slowestSurvey) + " ms").findFirst().orElse("gone"));
			double walked = 0;
			StringBuilder minutes = new StringBuilder();
			for (int i = 6; i < list.size(); i += 6) {
				double step = list.get(i).distance(list.get(i - 6));
				walked += step;
				minutes.append(" %.0f".formatted(step));
			}
			report("15 minutes in the hills: %s, walked %.0f blocks, by minute%s", line, walked, minutes);
			if (walked > 25) moved++;
			if (walked <= 25) report("    why so little: %s", (Object) why(id));
		}
		if (moved < ids.size()) throw new AssertionError("herds stand still");
		run(level -> Herds.of(level).all().stream().filter(Herd::isLoaded).filter(h -> !h.animals().isEmpty()).forEach(h -> {
			Animal a = h.animals().getFirst();
			var wolf = net.minecraft.world.entity.EntityTypes.WOLF.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
			wolf.snapTo(a.getX() + 2, a.getY(), a.getZ(), 0, 0);
			level.addFreshEntity(wolf);
			a.hurtServer(level, level.damageSources().mobAttack(wolf), 1);
		}));
		int before = animals();
		for (int s = 5; s <= 60; s += 5) {
			fastSeconds(5);
			if (s % 15 != 0) continue;
			report("%d s after a fright: %s", s, server.computeOnServer(t -> Herds.of(t.overworld()).all().stream().filter(Herd::isLoaded)
					.map(h -> "%s %d%s, furthest %.0f".formatted(h.speciesId().getPath(), h.size(), h.alarmed() ? " alarmed" : "",
							h.animals().stream().mapToDouble(a -> new Point(a.getX(), a.getZ()).distance(h.centre())).max().orElse(0))).toList()).toString());
		}
		report("animals in herds %d, before %d; outside herds %d", animals(), before, outside());
		if (animals() < before - 6) throw new AssertionError("herds fall apart when they flee");
	}

	/** Five minutes in one place: the game's own way of adding animals must stay off. */
	private void nothingComesLater() {
		fastSeconds(5);
		int near = server.computeOnServer(s -> (int) Herds.of(s.overworld()).all().stream().filter(Herd::isLoaded).count());
		long started = System.nanoTime();
		fastSeconds(60);
		report("%d herds loaded around the player: %.1f ms for each tick of the whole server (50 is the limit)", near, (System.nanoTime() - started) / 1e6 / 1200);
		run(level -> StreamSupport.stream(level.getAllEntities().spliterator(), false).filter(e -> e instanceof Animal).toList().forEach(Entity::discard));
		int before = animals();
		fastSeconds(300);
		long now = server.computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false)
				.filter(e -> e instanceof Animal && Herds.speciesOf(s.overworld(), e).isPresent()).count());
		report("all animals near the player killed; five minutes later there are %d, herds hold %d (before %d)", now, animals(), before);
		if (outside() > 0) throw new AssertionError("animals came back out of nothing");
	}

	/** The clock of the herds alone, with nobody near, so that days pass in seconds. */
	private void days(int days) {
		run(level -> {
			level.players().getFirst().setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
			Herds herds = Herds.of(level);
			for (int i = 0; i < days * Herds.DAY; i++) herds.second(level);
		});
		context.waitTick();
	}

	private void manyDays() {
		run(level -> {
			Herds herds = Herds.of(level);
			for (int x = -SQUARES; x < SQUARES; x++) {
				for (int z = -SQUARES; z < SQUARES; z++) herds.chunkArrived(new ChunkPos(x * Land.CHUNKS + Land.CHUNKS / 2, z * Land.CHUNKS + Land.CHUNKS / 2), true);
			}
		});
		days(1);
		report("day 1: %s", summary());
		int first = animals();
		for (int day = 11; day <= 51; day += 10) {
			long start = System.nanoTime();
			days(10);
			report("day %d: %s (%.1f s)", day, summary(), (System.nanoTime() - start) / 1e9);
		}
		int last = animals(), room = server.computeOnServer(s -> Herds.of(s.overworld()).land().size());
		if (last < first) throw new AssertionError("animals die out by themselves: " + first + " to " + last);
		if (herds() > room * 1.1) throw new AssertionError("more herds than land");
	}

	private long inQuarter() {
		return server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().filter(h -> h.centre().x() < 0 && h.centre().z() < 0).count());
	}

	/** Every herd in a quarter of the land is killed. Others must come, but not at once. */
	private void hunt() {
		long before = inQuarter();
		run(level -> Herds.of(level).remove(h -> h.centre().x() < 0 && h.centre().z() < 0));
		StringBuilder text = new StringBuilder();
		long week = 0;
		for (int day = 5; day <= 60; day += 5) {
			days(5);
			if (day == 5) week = inQuarter();
			text.append(" ").append(day).append(":").append(inQuarter());
		}
		report("quarter with %d herds emptied; herds there by day:%s", before, text);
		if (inQuarter() < before / 4) throw new AssertionError("empty land stays empty");
		if (week > before / 2) throw new AssertionError("empty land fills up at once");
	}

	/** Known land of 1700 by 1700 blocks without a single herd: one comes in from outside, after a long wait. */
	private void empty() {
		run(level -> {
			Herds herds = Herds.of(level);
			for (int x = -9; x < 9; x++) for (int z = -9; z < 9; z++) herds.chunkArrived(new ChunkPos(x * Land.CHUNKS + Land.CHUNKS / 2, z * Land.CHUNKS + Land.CHUNKS / 2), true);
		});
		days(1);
		run(level -> Herds.of(level).remove(h -> true));
		days(9);
		int early = herds();
		StringBuilder text = new StringBuilder();
		for (int day = 15; day <= 60; day += 5) {
			days(5);
			text.append(" ").append(day).append(":").append(herds());
			report("    day %d: %s", day, server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().limit(12)
					.map(h -> h.size() + " " + h.speciesId().getPath() + (h.travelling() ? " travelling" : "") + (h.thrives() ? "" : " poor") + (h.penned() ? " penned" : "")).toList()).toString());
		}
		report("all land emptied; herds after nine days %d, then by day:%s", early, text);
		if (early > 0) throw new AssertionError("new herds come too soon");
		if (herds() == 0) throw new AssertionError("nobody ever comes");
	}

	/** How far one has to go to find a herd, anywhere on land, in 4000 by 4000 blocks that were just made. */
	private void density() {
		int reach = 2000 / Land.BLOCKS;
		run(level -> {
			for (int x = -reach; x < reach; x++) for (int z = -reach; z < reach; z++) {
				Herds.of(level).chunkArrived(new ChunkPos(x * Land.CHUNKS + Land.CHUNKS / 2, z * Land.CHUNKS + Land.CHUNKS / 2), true);
			}
		});
		days(1);
		found("new land");
		days(40);
		found("after 40 days");
		int moving = 0;
		for (int i = 0; i < 20; i++) {
			run(level -> {
				for (int s = 0; s < 300; s++) Herds.of(level).second(level);
			});
			moving += server.computeOnServer(s -> (int) Herds.of(s.overworld()).all().stream().filter(Herd::travelling).count());
		}
		report("on a journey at any time: %.1f %% of the herds", moving * 5.0 / herds());
	}

	private void found(String when) {
		double[] far = server.computeOnServer(s -> {
			var level = s.overworld();
			var biomes = level.getChunkSource().getGenerator().getBiomeSource().createCachingResolver(level.getChunkSource().randomState());
			var species = level.registryAccess().lookupOrThrow(ecology.species.Species.REGISTRY).stream().toList();
			List<Point> at = Herds.of(level).all().stream().map(Herd::centre).toList();
			var random = new java.util.Random(5);
			return java.util.stream.IntStream.range(0, 4000).mapToObj(i -> new Point(random.nextInt(3000) - 1500, random.nextInt(3000) - 1500))
					.filter(p -> {
						var biome = biomes.getNoiseBiome((int) p.x() >> 2, level.getSeaLevel() >> 2, (int) p.z() >> 2);
						return species.stream().anyMatch(k -> biome.is(k.range()));
					}).mapToDouble(p -> at.stream().mapToDouble(p::distance).min().orElseThrow()).sorted().toArray();
		});
		double chunks = Math.pow(2 * (2000 / Land.BLOCKS) * Land.CHUNKS, 2);
		report("%s: %d herds, one for every %.0f chunks, %.1f animals for every 100 chunks; nearest herd from a random place on land: half within %.0f blocks, nine of ten within %.0f",
				when, herds(), chunks / herds(), animals() * 100 / chunks, far[far.length / 2], far[far.length * 9 / 10]);
	}

	private void cost() {
		run(level -> {
			Herds herds = Herds.of(level);
			while (herds.all().size() < 3000) {
				double x = level.getRandom().nextInt(200_000) + 20_000, z = level.getRandom().nextInt(200_000);
				herds.add(ecology.Ecology.id("cow"), new Point(x, z), 10, 1, -24000);
			}
		});
		double ms = server.computeOnServer(s -> {
			Herds herds = Herds.of(s.overworld());
			for (int i = 0; i < 100; i++) herds.second(s.overworld());
			double worst = 0, sum = 0;
			for (int i = 0; i < 200; i++) {
				long t = System.nanoTime();
				herds.second(s.overworld());
				double took = (System.nanoTime() - t) / 1e6;
				worst = Math.max(worst, took);
				sum += took;
			}
			report("3000 herds: %.2f ms each second on average, %.1f ms at worst", sum / 200, worst);
			return sum / 200;
		});
		double kb = server.computeOnServer(s -> Herds.of(s.overworld()).savedSize(s.registryAccess()) / 1024.0);
		report("3000 herds nobody has met take %.0f kB on disk", kb);
		if (ms > 5) throw new AssertionError("herds cost too much time");
	}
}
