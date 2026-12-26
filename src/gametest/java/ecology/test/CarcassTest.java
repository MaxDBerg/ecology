package ecology.test;

import ecology.Ecology;
import ecology.core.Land;
import ecology.core.Point;
import ecology.entity.Carcass;
import ecology.herd.Carcasses;
import ecology.herd.Herd;
import ecology.herd.Herds;
import ecology.herd.Pack;
import ecology.herd.Packs;
import java.util.List;
import java.util.function.Function;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/** What hunters kill stays on the ground, spoils, turns to bones and tells herds to stay away. */
@SuppressWarnings("UnstableApiUsage")
public class CarcassTest extends GameTest {
	private static final List<String> SPECIES = List.of("chicken", "pig", "sheep", "cow", "horse", "muskox");
	private TestWorldSave save;

	@Override
	void play() {
		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			server = game.getServer();
			server.runCommand("time set noon");
			server.runCommand("gamemode creative @p");
			server.runCommand("difficulty normal");
			teleport(new Point(0, 0));
			while (!server.computeOnServer(s -> s.overworld().isPositionEntityTicking(new BlockPos(90, -60, 90)))) context.waitTicks(5);
			if (part("looks")) looks();
			if (part("fox")) fox();
			if (part("danger")) danger();
			if (part("kill")) {
				kill();
				save = game.getWorldSave();
			}
		}
		if (part("kill")) try (TestSingleplayerContext game = save.open()) {
			server = game.getServer();
			context.waitTicks(100);
			expect(records() == 1 && entities() == 1, "after closing and opening the world: %d in the record, %d in the world".formatted(records(), entities()));
		}
	}

	private void expect(boolean good, String what) {
		report("%s: %s", good ? "ok" : "WRONG", what);
		if (!good) throw new AssertionError(what);
	}

	private void clear() {
		run(level -> {
			StreamSupport.stream(level.getAllEntities().spliterator(), false).filter(e -> e instanceof Animal || e instanceof ItemEntity).toList().forEach(Entity::discard);
			Herds.of(level).remove(h -> true);
			Packs.of(level).remove(p -> true);
			Carcasses.of(level).remove(c -> true);
		});
	}

	private long count(java.util.function.Predicate<Entity> which) {
		return server.computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false).filter(e -> !e.isRemoved()).filter(which).count());
	}

	private int records() {
		return server.computeOnServer(s -> Carcasses.of(s.overworld()).all().size());
	}

	private long entities() {
		return count(e -> e instanceof Carcass);
	}

	private void leave(String species, double x, double z, boolean young, double days, float yaw) {
		run(level -> {
			var kind = Herds.species(level, Ecology.id(species));
			Animal animal = (Animal) kind.entity().create(level, EntitySpawnReason.COMMAND);
			animal.snapTo(x, -60, z, yaw, 0);
			animal.setYBodyRot(yaw);
			if (young) animal.setBaby(true);
			level.addFreshEntity(animal);
			Carcasses.of(level).leave(level, animal);
			Carcasses.of(level).all().getLast().older(days);
		});
	}

	/** One of each species in each stage, for the pictures. */
	private void looks() {
		clear();
		for (int i = 0; i < SPECIES.size(); i++) {
			for (int stage = 0; stage < 3; stage++) {
				leave(SPECIES.get(i), i * 3.2 - 8, 6 + stage * 4, false, new double[] {0.1, 1.5, 5}[stage], 20);
			}
		}
		leave("cow", 11, 6, true, 0.1, 20);
		leave("cow", 11, 14, true, 5, 20);
		context.waitTicks(60);
		expect(entities() == 20, "all are shown: " + entities());
		view(0, -52, 2, 0, 42);
		context.waitTicks(20);
		context.takeScreenshot("stages");
		view(5, -58, 11, 0, 30);
		context.waitTicks(20);
		context.takeScreenshot("bones");
	}

	private void view(double x, double y, double z, float yaw, float pitch) {
		run(level -> {
			var player = level.players().getFirst();
			player.getAbilities().flying = true;
			player.onUpdateAbilities();
			player.teleportTo(level, x, y, z, java.util.Set.of(), yaw, pitch, true);
		});
	}

	/** A pack kills: no meat on the ground, one carcass, and who cuts from it while they eat has them after him. */
	private void kill() {
		for (int tries = 0; tries < 12; tries++) {
			clear();
			run(level -> {
				Herds.of(level).add(Ecology.id("sheep"), new Point(20, 20), 10, 0, 0);
				Packs.of(level).add(Ecology.id("wolf"), new Point(5, 5), 5).food(0.5);
			});
			for (int i = 0; i < 60 && records() == 0; i++) fastSeconds(2);
			if (records() > 0) break;
		}
		fastSeconds(3);
		expect(records() == 1 && entities() == 1, "one carcass: %d in the record, %d in the world".formatted(records(), entities()));
		expect(count(e -> e instanceof ItemEntity) == 0, "nothing dropped on the ground");
		expect(server.<Integer, RuntimeException>computeOnServer(s -> Herds.of(s.overworld()).all().getFirst().size()) == 9, "the herd is one smaller");
		fastSeconds(10);
		run(level -> level.players().getFirst().setGameMode(GameType.SURVIVAL));
		String hand = use(ItemStack.EMPTY);
		expect(count(e -> e instanceof ItemEntity) == 0, "with an empty hand nothing comes off, " + hand);
		use(new ItemStack(Items.IRON_SWORD));
		expect(items() == 1, "one piece with a sword: " + server.<String, RuntimeException>computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false)
				.filter(e -> e instanceof ItemEntity).map(e -> ((ItemEntity) e).getItem().toString()).toList().toString()));
		use(new ItemStack(Items.IRON_SWORD));
		expect(items() == 1, "a sheep gives no second piece");
		fastSeconds(1);
		long angry = count(e -> e instanceof Animal a && ((ecology.entity.HerdAnimal) a).ecology$pack() != null && a.getTarget() instanceof net.minecraft.world.entity.player.Player);
		expect(angry > 0, angry + " wolves come after the thief");
		run(level -> level.players().getFirst().setGameMode(GameType.CREATIVE));
		run(level -> Carcasses.of(level).all().getFirst().older(1.5));
		fastSeconds(3);
		expect(stage() == Carcasses.Stage.SPOILED, "spoiled later");
		run(level -> Carcasses.of(level).all().getFirst().older(2));
		fastSeconds(3);
		expect(stage() == Carcasses.Stage.SKELETON, "then bones");
		teleport(new Point(700, 700));
		context.waitTicks(60);
		expect(records() == 1 && entities() == 0, "nobody near: only the record");
		teleport(new Point(0, 0));
		for (int i = 0; i < 40 && entities() == 0; i++) context.waitTicks(10);
		context.waitTicks(40);
		expect(records() == 1 && entities() == 1, "and there again: " + entities());
	}

	private int items() {
		return server.computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false)
				.filter(e -> e instanceof ItemEntity && !e.isRemoved()).mapToInt(e -> ((ItemEntity) e).getItem().getCount()).sum());
	}

	private Carcasses.Stage stage() {
		return server.computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false).filter(e -> e instanceof Carcass).map(e -> ((Carcass) e).stage()).findFirst().orElseThrow());
	}

	private String use(ItemStack with) {
		return server.computeOnServer(s -> {
			var player = s.overworld().players().getFirst();
			player.setItemInHand(InteractionHand.MAIN_HAND, with);
			Entity carcass = StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false).filter(e -> e instanceof Carcass).findFirst().orElseThrow();
			return carcass.interact(player, InteractionHand.MAIN_HAND, carcass.position()).toString();
		});
	}

	private void fox() {
		server.runCommand("time set midnight");
		for (String species : List.of("chicken", "sheep", "muskox")) {
			clear();
			leave(species, 10, 10, false, 0.2, 0);
			run(level -> {
				var fox = EntityTypes.FOX.create(level, EntitySpawnReason.COMMAND);
				fox.snapTo(16, -60, 12, 0, 0);
				level.addFreshEntity(fox);
			});
			double before = age();
			for (int i = 0; i < 16 && age() - before < 0.25; i++) fastSeconds(5);
			expect(age() - before > 0.25, "a fox eats from a %s: %.2f days older".formatted(species, age() - before));
		}
		server.runCommand("time set noon");
	}

	private double age() {
		return server.computeOnServer(s -> Carcasses.of(s.overworld()).all().getFirst().days(Herds.of(s.overworld()).now()));
	}

	/** A herd at a place where two lie leaves it, and one on a journey does not settle there. */
	private void danger() {
		clear();
		run(level -> level.players().getFirst().setGameMode(GameType.SPECTATOR));
		teleport(new Point(3000, 3000));
		context.waitTicks(40);
		run(level -> {
			for (int x = -6; x < 6; x++) for (int z = -6; z < 6; z++) Herds.of(level).land().discover(Land.square(x, z), 0);
			Herds.of(level).add(Ecology.id("sheep"), Land.middle(Land.square(0, 0)), 8, 0, 0).rest(Long.MAX_VALUE / 2);
		});
		seconds(level -> Herds.DAY);
		expect(centre().distance(Land.middle(Land.square(0, 0))) < 90 && !compute(Herd::travelling), "a herd with nothing to fear stays");
		Point home = centre();
		leave("sheep", home.x() + 10, home.z(), false, 0, 0);
		seconds(level -> Herds.DAY / 2);
		expect(centre().distance(home) < 90 && !compute(Herd::travelling), "one carcass is no reason to go");
		leave("sheep", home.x() - 10, home.z(), false, 0, 0);
		int days = 0;
		for (; days < 4 && centre().distance(home) < 90; days++) seconds(level -> Herds.DAY);
		boolean safe = server.computeOnServer(s -> !Carcasses.of(s.overworld()).dangerous(herd(s.overworld()).route().pointAt(herd(s.overworld()).route().length())));
		expect(days < 4 && safe, "with two it is gone within %d days, %.0f blocks away, to a safe place".formatted(days, centre().distance(home)));
	}

	private void seconds(Function<net.minecraft.server.level.ServerLevel, Integer> n) {
		run(level -> {
			int all = n.apply(level);
			for (int i = 0; i < all; i++) Herds.of(level).second(level);
		});
	}
}
