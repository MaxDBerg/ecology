package ecology.test;

import ecology.Ecology;
import ecology.core.Land;
import ecology.core.Point;
import ecology.herd.Herd;
import ecology.herd.Herds;
import ecology.herd.Pack;
import ecology.herd.Packs;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.level.ChunkPos;

/** Wolves hunt together, one kill is enough for all, and in the long run they and the herds both live. */
@SuppressWarnings("UnstableApiUsage")
public class PackTest extends GameTest {
	private static final Identifier WOLF = Ecology.id("wolf");
	private TestWorldSave save;

	@Override
	void play() {
		if (part("balance")) {
			String seed = System.getenv("ECOLOGY_SEED");
			try (TestSingleplayerContext game = context.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> s.setSeed(seed == null ? "7" : seed)).create()) {
				server = game.getServer();
				balance();
			}
			if ("balance".equals(System.getenv("ECOLOGY_BIOME"))) return;
		}
		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			server = game.getServer();
			server.runCommand("time set noon");
			server.runCommand("gamemode creative @p");
			server.runCommand("difficulty normal");
			teleport(new Point(0, 0));
			while (!server.computeOnServer(s -> s.overworld().isPositionEntityTicking(new BlockPos(90, -60, 90)))) context.waitTicks(5);
			for (String prey : List.of("sheep", "pig", "chicken", "cow", "horse", "muskox")) if (part(prey)) hunts(prey);
			if (part("lone")) lone();
			if (part("peace")) peace();
			if (part("starve")) starve();
			if (part("reopen")) {
				comeAndGo();
				save = game.getWorldSave();
			}
		}
		if (part("reopen")) try (TestSingleplayerContext game = save.open()) {
			server = game.getServer();
			context.waitTicks(100);
			expect(wolves() == 5 && members() == 5, "after closing and opening the world: %d wolves, the pack says %d".formatted(wolves(), members()));
		}
	}

	private void expect(boolean good, String what) {
		report("%s: %s", good ? "ok" : "WRONG", what);
		if (!good) throw new AssertionError(what);
	}

	private void clear() {
		run(level -> {
			StreamSupport.stream(level.getAllEntities().spliterator(), false).filter(e -> e instanceof Animal).toList().forEach(Entity::discard);
			Herds.of(level).remove(h -> true);
			Packs.of(level).remove(p -> true);
		});
	}

	private long wolves() {
		return server.computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false).filter(e -> e instanceof Wolf && e.isAlive()).count());
	}

	private int members() {
		return server.computeOnServer(s -> Packs.of(s.overworld()).all().stream().mapToInt(Pack::size).sum());
	}

	private int prey() {
		return server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().mapToInt(Herd::size).sum());
	}

	private <T> T pack(java.util.function.Function<Pack, T> f) {
		return server.computeOnServer(s -> {
			var all = Packs.of(s.overworld()).all();
			if (all.isEmpty()) throw new AssertionError("no wolf is left");
			return f.apply(all.getFirst());
		});
	}

	private void setUp(String prey, int animals, int wolves, double food) {
		clear();
		run(level -> {
			Herds.of(level).add(Ecology.id(prey), new Point(30, 30), animals - animals / 6, animals / 6, -24000);
			Packs.of(level).add(WOLF, new Point(-15, -15), wolves);
			Packs.of(level).all().getFirst().food(food);
		});
		fastSeconds(3);
	}

	/** Rounds of a hungry pack near a herd: how many hunts it takes, and that it stops after a kill. */
	private void hunts(String prey) {
		int hunts = 0, kills = 0, lost = 0, rounds = 10;
		for (int i = 0; i < rounds; i++) {
			setUp(prey, 10, 5, 0.5);
			StringBuilder text = new StringBuilder();
			String before = "";
			int seconds = 0;
			for (; seconds < 200 && pack(p -> p.hunts) == 0; seconds += 2) fastSeconds(2);
			for (int s = 0; s < 50 && pack(p -> p.kills) == 0; s += 2, seconds += 2) {
				fastSeconds(2);
				String now = pack(p -> p.state().toString().toLowerCase());
				if (!now.equals(before)) text.append(" %d s %s".formatted(seconds, now));
				if (!now.equals(before) && now.equals("chasing")) text.append(" (%s)".formatted(where()));
				before = now;
				if (i == 0 && s == 4) picture(prey);
			}
			if (pack(p -> p.hunts) == 0) text.append(where());
			hunts += pack(p -> p.hunts);
			kills += pack(p -> p.kills);
			lost += 5 - members();
			report("%s: %d left of 10, %d wolves, %s;%s", prey, prey(), members(), pack(Pack::hunger), text);
		}
		report("5 wolves and 10 %s: %d of %d hunts ended with a kill, %d wolves lost in %d rounds", prey, kills, hunts, lost, rounds);
		expect(hunts >= rounds / 2, "they find the herd and try");
	}

	private String where() {
		return server.computeOnServer(s -> {
			Pack p = Packs.of(s.overworld()).all().getFirst();
			Herd h = Herds.of(s.overworld()).all().getFirst();
			return "pack %.0f %.0f %s, herd %.0f %.0f %d %s, wolves %s".formatted(p.at().x(), p.at().z(), p.doing(), h.centre().x(), h.centre().z(), h.size(), h.isLoaded(),
					p.animals().stream().map(a -> a.getBlockX() + " " + a.getBlockZ() + " " + a.getNavigation().isDone()).toList());
		});
	}

	private void picture(String name) {
		run(level -> {
			Point at = Packs.of(level).all().getFirst().at();
			level.players().getFirst().getAbilities().flying = true;
			level.players().getFirst().onUpdateAbilities();
			level.players().getFirst().teleportTo(level, at.x(), -60 + 22, at.z() - 24, java.util.Set.of(), 0, 42, true);
		});
		if (!shown) server.runCommand("execute as @p run ecology show");
		shown = true;
		context.waitTicks(25);
		context.takeScreenshot(name);
	}

	private boolean shown;

	/** One wolf leaves horses alone until it starves, and then it seldom gets one. */
	private void lone() {
		setUp("horse", 8, 1, 0.5);
		fastSeconds(200);
		expect(pack(p -> p.hunts) == 0 && prey() == 8, "a hungry wolf alone does not go after horses");
		int hunts = 0, kills = 0;
		for (int i = 0; i < 6; i++) {
			setUp("horse", 8, 1, -2);
			for (int s = 0; s < 180 && pack(p -> p.hunts) == 0; s += 5) fastSeconds(5);
			fastSeconds(90);
			hunts += server.computeOnServer(s -> Packs.of(s.overworld()).all().stream().mapToInt(p -> p.hunts).sum());
			kills += server.computeOnServer(s -> Packs.of(s.overworld()).all().stream().mapToInt(p -> p.kills).sum());
		}
		report("a starving wolf alone: %d hunts on horses, %d kills", hunts, kills);
		expect(hunts > 0 && kills <= hunts / 2, "it tries when it starves, and mostly fails");
	}

	/** A full pack next to a herd does nothing to it; tamed wolves leave the pack; a hungry pack leaves fenced animals alone. */
	private void peace() {
		setUp("sheep", 12, 5, 4);
		fastSeconds(300);
		expect(prey() >= 12 && pack(p -> p.hunts) == 0, "a full pack leaves the sheep alone for five minutes");
		// they may have had a pup meanwhile
		int before = members();
		run(level -> ((Wolf) Packs.of(level).all().getFirst().animals().getFirst()).tame(level.players().getFirst()));
		fastSeconds(2);
		expect(members() == before - 1 && wolves() == before, "a tamed wolf leaves the pack and stays in the world: %d, then %d of %d".formatted(before, members(), wolves()));
		clear();
		run(level -> {
			Wolf wolf = EntityTypes.WOLF.create(level, EntitySpawnReason.COMMAND);
			wolf.snapTo(10, -60, 10, 0, 0);
			level.addFreshEntity(wolf);
			for (int x = 20; x <= 32; x++) for (int z = 20; z <= 32; z++) {
				if (x == 20 || x == 32 || z == 20 || z == 32) level.setBlockAndUpdate(new BlockPos(x, -60, z), net.minecraft.world.level.block.Blocks.OAK_FENCE.defaultBlockState());
			}
			for (int i = 0; i < 6; i++) {
				var sheep = EntityTypes.SHEEP.create(level, EntitySpawnReason.COMMAND);
				sheep.snapTo(24 + i, -60, 26, 0, 0);
				level.addFreshEntity(sheep);
			}
		});
		context.waitTicks(20);
		fastSeconds(15);
		expect(members() == 1, "a wolf without a pack is one from now on");
		run(level -> Packs.of(level).all().getFirst().food(0.5));
		fastSeconds(240);
		expect(prey() == 6 && pack(p -> p.hunts) == 0, "animals behind a fence are left alone");
	}

	/** Without any prey they die out in the end, one by one. */
	private void starve() {
		setUp("sheep", 8, 4, -2.99);
		run(level -> Herds.of(level).remove(h -> true));
		run(level -> StreamSupport.stream(level.getAllEntities().spliterator(), false).filter(e -> e instanceof Animal && !(e instanceof Wolf)).toList().forEach(Entity::discard));
		fastSeconds(60);
		expect(members() == 3 && wolves() == (pack(Pack::isLoaded) ? 3 : 0), "one has starved: %d in the pack, %d in the world".formatted(members(), wolves()));
	}

	private void comeAndGo() {
		setUp("sheep", 8, 5, 4);
		expect(wolves() == 5, "five wolves in the world");
		teleport(new Point(600, 600));
		context.waitTicks(60);
		expect(members() == 5 && pack(p -> !p.isLoaded()), "gone with nobody near, five in the record");
		teleport(new Point(0, 0));
		for (int i = 0; i < 60 && !pack(Pack::isLoaded); i++) context.waitTicks(10);
		context.waitTicks(20);
		expect(wolves() == 5 && members() == 5, "back again: %d wolves, the pack says %d".formatted(wolves(), members()));
	}

	/** 3000 by 3000 blocks for 120 days with nobody near. */
	private void balance() {
		int reach = 1500 / Land.BLOCKS;
		run(level -> {
			level.players().getFirst().setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
			for (int x = -reach; x < reach; x++) for (int z = -reach; z < reach; z++) {
				Herds.of(level).chunkArrived(new ChunkPos(x * Land.CHUNKS + Land.CHUNKS / 2, z * Land.CHUNKS + Land.CHUNKS / 2), true);
			}
		});
		int start = 0;
		for (int day = 0; day <= 120; day += 10) {
			long began = System.nanoTime();
			int days = day == 0 ? 1 : 10;
			run(level -> {
				for (int i = 0; i < days * Herds.DAY; i++) Herds.of(level).second(level);
			});
			context.waitTick();
			double ms = (System.nanoTime() - began) / 1e6 / (days * Herds.DAY);
			if (day == 0) start = prey();
			String line = server.computeOnServer(s -> {
				var packs = Packs.of(s.overworld()).all();
				var sizes = new TreeMap<Integer, Integer>();
				packs.forEach(p -> sizes.merge(p.size(), 1, Integer::sum));
				var kinds = new TreeMap<String, Integer>();
				Herds.of(s.overworld()).all().forEach(h -> kinds.merge(h.speciesId().getPath(), h.size(), Integer::sum));
				return "%d herds with %d animals %s; %d packs with %d wolves, by size %s, %d hungry, %d starving, %d hunts and %d kills so far by those alive".formatted(
						Herds.of(s.overworld()).all().size(), kinds.values().stream().mapToInt(i -> i).sum(), kinds, packs.size(), packs.stream().mapToInt(Pack::size).sum(), sizes,
						packs.stream().filter(Pack::hungry).count(), packs.stream().filter(Pack::starving).count(),
						packs.stream().mapToInt(p -> p.hunts).sum(), packs.stream().mapToInt(p -> p.kills).sum()) + ", carcasses " + ecology.herd.Carcasses.of(s.overworld()).all().size();
			});
			report("day %d: %s (%.2f ms each second)", day, line, ms);
		}
		expect(members() > 0, "there are still wolves");
		expect(prey() > start * 0.7, "and animals to hunt: %d, at first %d".formatted(prey(), start));
	}
}
