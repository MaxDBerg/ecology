package ecology.test;

import ecology.Ecology;
import ecology.core.Point;
import ecology.entity.HerdAnimal;
import ecology.herd.Herd;
import ecology.herd.Herds;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.wolf.Wolf;

/** A herd reacts as one to a hunter, and a resting herd does not stand still all day. */
@SuppressWarnings("UnstableApiUsage")
public class AlarmTest extends GameTest {
	private net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave save;

	@Override
	void play() {
		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			server = game.getServer();
			server.runCommand("time set noon");
			server.runCommand("gamemode creative @p");
			server.runCommand("difficulty normal");
			teleport(new Point(0, 0));
			while (!server.computeOnServer(s -> s.overworld().isPositionEntityTicking(new BlockPos(90, -60, 90)))) context.waitTicks(5);
			if (part("sheep")) sheep();
			if (part("horses")) together("horse");
			if (part("ring")) ring();
			if (part("journey")) journey();
			if (part("show")) show();
			if (part("graze")) graze();
			if (part("memory")) memory();
			if (part("reopen")) killOne("sheep");
			save = game.getWorldSave();
		}
		if (part("reopen")) try (TestSingleplayerContext game = save.open()) {
			server = game.getServer();
			waitForHerd();
			expect(compute(h -> h.remembered() == 1 && h.upset()) && fears(), "after closing and opening the world the herd still knows who it was");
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
		});
	}

	private void herdOf(String species, int adults, int calves) {
		clear();
		run(level -> Herds.of(level).add(Ecology.id(species), new Point(20, 20), adults, calves, -24000));
		fastSeconds(4);
		String found = server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().map(h -> h.size() + (h.isLoaded() ? " loaded" : " not loaded")
				+ (h.alarmed() ? " alarmed" : "") + " at " + h.centre()).toList().toString() + ", player at " + s.overworld().players().getFirst().position()
				+ ", land awake " + s.overworld().isPositionEntityTicking(new BlockPos(20, -60, 20)));
		expect(compute(h -> h.isLoaded() && h.size() == adults + calves), "a herd of " + (adults + calves) + " " + species + ": " + found);
	}

	private void wolf(double x, double z, boolean attack) {
		run(level -> {
			Wolf wolf = EntityTypes.WOLF.create(level, EntitySpawnReason.COMMAND);
			wolf.snapTo(x, -60, z, 0, 0);
			level.addFreshEntity(wolf);
			if (attack) wolf.setTarget(herd(level).animals().getFirst());
		});
	}

	private int size() {
		return server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().mapToInt(Herd::size).sum());
	}

	private double spread() {
		return compute(h -> h.animals().stream().mapToDouble(a -> new Point(a.getX(), a.getZ()).distance(h.centre())).max().orElse(0));
	}

	/** What the first play test showed: one wolf next to a herd of sheep killed all of them, and none ran. */
	private void sheep() {
		int all = 0;
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 6; i++) {
			herdOf("sheep", 12, 0);
			wolf(20 + 8, 20 + i, false);
			StringBuilder line = new StringBuilder();
			for (int s = 0; s < 60; s += 10) {
				fastSeconds(10);
				if (size() == 0) break;
				line.append(" %d s: %d, %.0f blocks away;".formatted(s + 10, size(), centre().distance(new Point(20, 20))));
			}
			report("sheep and a wolf:%s", line);
			all += size();
			text.append(" ").append(size());
		}
		expect(all >= 48, "of 12 sheep with a wolf in the middle, alive after a minute:" + text);
	}

	private void together(String species) {
		herdOf(species, 9, 1);
		List<Point> before = positions();
		run(level -> {
			Wolf wolf = EntityTypes.WOLF.create(level, EntitySpawnReason.COMMAND);
			wolf.snapTo(12, -60, 20, 0, 0);
			level.addFreshEntity(wolf);
			Animal bitten = herd(level).animals().getFirst();
			bitten.hurtServer(level, level.damageSources().mobAttack(wolf), 2);
		});
		context.waitTicks(80);
		context.takeScreenshot("fleeing");
		List<Point> after = positions();
		int moved = 0, same = 0;
		Point c = centre();
		double x = c.x() - 20, z = c.z() - 20;
		for (int i = 0; i < after.size(); i++) {
			Point p = after.get(i);
			if (before.stream().mapToDouble(p::distance).min().orElseThrow() > 3) moved++;
			if (p.x() > 20) same++;
		}
		expect(moved >= 8 && same >= 9, "one horse bitten: 4 s later %d of 10 have run, %d of them away from the wolf; middle moved %.0f, %.0f".formatted(moved, same, x, z));
		fastSeconds(60);
		expect(!compute(Herd::alarmed) && size() == 10 && spread() < 25, "a minute later calm, %d together, furthest %.0f blocks from the middle, %.0f from the start"
				.formatted(size(), spread(), centre().distance(new Point(20, 20))));
	}

	private void ring() {
		for (int round = 0; round < 4; round++) circle();
		herdOf("muskox", 2, 0);
		wolf(24, 20, true);
		fastSeconds(6);
		expect(centre().distance(new Point(20, 20)) > 8, "two muskox alone run: %.0f blocks".formatted(centre().distance(new Point(20, 20))));
	}

	private void circle() {
		herdOf("muskox", 10, 3);
		wolf(30, 20, true);
		run(level -> {
			var p = level.players().getFirst();
			p.getAbilities().flying = true;
			p.onUpdateAbilities();
			p.teleportTo(20, -48, 32);
			p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(20, -60, 20));
		});
		context.waitTicks(100);
		context.takeScreenshot("ring");
		double[] out = server.computeOnServer(s -> {
			Herd h = herd(s.overworld());
			List<Animal> adults = h.animals().stream().filter(a -> !a.isBaby()).toList();
			double x = adults.stream().mapToDouble(Entity::getX).average().orElseThrow(), z = adults.stream().mapToDouble(Entity::getZ).average().orElseThrow();
			Point c = new Point(x, z);
			double facing = adults.stream().filter(a -> {
				double yaw = Math.toRadians(a.getYRot());
				return -Math.sin(yaw) * (a.getX() - x) + Math.cos(yaw) * (a.getZ() - z) > 0;
			}).count();
			return new double[] {adults.stream().mapToDouble(a -> new Point(a.getX(), a.getZ()).distance(c)).min().orElseThrow(),
					adults.stream().mapToDouble(a -> new Point(a.getX(), a.getZ()).distance(c)).max().orElseThrow(),
					h.animals().stream().filter(Animal::isBaby).mapToDouble(a -> new Point(a.getX(), a.getZ()).distance(c)).max().orElse(0), facing};
		});
		expect(out[2] < out[0] + 0.5 && out[1] < 6 && out[3] >= 9, "muskox ring: adults %.1f to %.1f blocks from the middle, %.0f of 10 face out, calves within %.1f".formatted(out[0], out[1], out[3], out[2]));
		fastSeconds(40);
		long wolves = server.computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false).filter(e -> e instanceof Wolf && e.isAlive()).count());
		expect(size() == 13 && !compute(Herd::alarmed), "after 45 s all %d alive and calm; wolves alive: %d".formatted(size(), wolves));
	}

	/** Frightened on a journey, a herd still gets where it was going. */
	private void journey() {
		herdOf("cow", 8, 1);
		run(level -> Herds.of(level).send(level, herd(level), new Point(20, 90)));
		fastSeconds(15);
		run(level -> {
			Animal a = herd(level).animals().getFirst();
			Wolf wolf = EntityTypes.WOLF.create(level, EntitySpawnReason.COMMAND);
			wolf.snapTo(a.getX(), -60, a.getZ() + 6, 0, 0);
			level.addFreshEntity(wolf);
			a.hurtServer(level, level.damageSources().mobAttack(wolf), 2);
		});
		fastSeconds(3);
		expect(compute(Herd::alarmed) && !compute(Herd::travelling), "journey broken off");
		fastSeconds(20);
		expect(compute(Herd::travelling), "journey goes on after the fright");
		run(level -> StreamSupport.stream(level.getAllEntities().spliterator(), false).filter(e -> e instanceof Wolf).toList().forEach(Entity::discard));
		for (int i = 0; i < 40 && compute(Herd::travelling); i++) fastSeconds(10);
		expect(centre().distance(new Point(20, 90)) < 30 && size() == 9, "%d arrive, %.0f blocks from the goal".formatted(size(), centre().distance(new Point(20, 90))));
	}

	private void look(double x, double y, double z, String picture) {
		run(level -> {
			var p = level.players().getFirst();
			p.getAbilities().flying = true;
			p.onUpdateAbilities();
			Point c = herd(level).centre();
			p.teleportTo(c.x() + x, -60 + y, c.z() + z);
			p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(c.x(), -58, c.z()));
		});
		context.waitTicks(25);
		context.takeScreenshot(picture);
	}

	private String shown() {
		return context.computeOnClient(mc -> ecology.client.HerdLines.shown().stream()
				.map(e -> "%s, %d animals, way of %d points%s".formatted(e.text(), e.members().size(), e.way().size(), e.pasture().isPresent() ? ", pasture" : "")).toList().toString());
	}

	/** The herds as lines and boxes. */
	private void show() {
		herdOf("sheep", 10, 2);
		run(level -> Herds.of(level).add(Ecology.id("horse"), new Point(20, 230), 6, 1, -24000));
		context.waitTicks(20);
		expect(shown().equals("[]"), "nothing is shown before the command");
		server.runCommand("execute as @p run ecology show");
		for (int i = 0; i < 40 && !compute(Herd::grazing); i++) fastSeconds(10);
		look(4, 22, 26, "grazing");
		expect(shown().contains("grazing, ") && shown().contains("pasture") && shown().contains("7 horse") && shown().contains("not in the world now"), "shown: " + shown());
		run(level -> Herds.of(level).send(level, herd(level), new Point(120, 60)));
		look(-14, 18, 20, "travelling");
		expect(shown().contains("travelling, "), "shown: " + shown());
		run(level -> level.players().getFirst().setGameMode(net.minecraft.world.level.GameType.CREATIVE));
		strike(100);
		context.waitTicks(20);
		look(-10, 16, 24, "running");
		expect(shown().contains("running from ") && shown().contains("fears ") && shown().contains("stressed"), "shown: " + shown());
		server.runCommand("execute as @p run ecology show");
		context.waitTicks(20);
		expect(shown().equals("[]"), "and hidden again");
	}

	private boolean fears() {
		return server.computeOnServer(s -> herd(s.overworld()).fears(s.overworld().players().getFirst()));
	}

	/** The player stands so far east of the nearest animal. */
	private void stand(double away) {
		Point p = compute(h -> h.animals().stream().map(a -> new Point(a.getX(), a.getZ())).max(java.util.Comparator.comparingDouble(Point::x)).orElseThrow());
		teleport(p.plus(away, 0));
		context.waitTicks(3);
	}

	private void strike(float damage) {
		run(level -> {
			var player = level.players().getFirst();
			herd(level).animals().getFirst().hurtServer(level, level.damageSources().playerAttack(player), damage);
		});
	}

	private void killOne(String species) {
		herdOf(species, 12, 0);
		stand(5);
		strike(100);
		fastSeconds(2);
		expect(compute(h -> h.size() == 11 && h.alarmed() && h.upset()), "one %s killed by a player: the others are alarmed and stressed".formatted(species));
	}

	/** People are no threat until they prove to be one. */
	private void memory() {
		for (String species : new String[] {"muskox", "sheep"}) {
			herdOf(species, 12, 0);
			int calm = 0;
			for (int i = 0; i < 10; i++) {
				stand(3);
				fastSeconds(3);
				if (!compute(Herd::alarmed)) calm++;
			}
			expect(calm == 10, "a stranger 3 blocks from %s: calm %d of 10 times".formatted(species, calm));

			// a wound: careful, not afraid
			stand(5);
			strike(1);
			teleport(new Point(110, 20));
			fastSeconds(60);
			expect(compute(h -> !h.alarmed() && !h.upset()) && !fears(), "a minute after a wound calm again");
			stand(6);
			Point from = centre(), me = server.computeOnServer(s -> new Point(s.overworld().players().getFirst().getX(), s.overworld().players().getFirst().getZ()));
			boolean alarmed = false;
			for (int i = 0; i < 30; i++) {
				fastSeconds(1);
				alarmed |= compute(Herd::alarmed);
			}
			double near = positions().stream().mapToDouble(me::distance).min().orElseThrow();
			expect(!alarmed && near > 9, "it walks away from the player without panic: nearest %.0f blocks now, middle moved %.0f".formatted(near, centre().distance(from)));
			run(level -> level.players().getFirst().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
					new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Ecology.id(species + "_bait")))));
			stand(16);
			fastSeconds(15);
			expect(compute(h -> h.lure() != null), "but bait still brings it");

			// a death: afraid, for long
			strike(100);
			fastSeconds(2);
			expect(compute(h -> h.lure() == null && h.alarmed()) && fears(), "after a killing bait does not help");
			teleport(new Point(-100, 20));
			fastSeconds(40);
			boolean calmAway = !compute(Herd::alarmed);
			stand(18);
			fastSeconds(3);
			expect(calmAway && compute(Herd::alarmed), "calm with the player gone, alarmed again when they are 18 blocks away");
			run(level -> level.players().getFirst().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY));

			for (int days : new int[] {15, 8}) {
				run(level -> {
					level.players().getFirst().setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
					for (int i = 0; i < days * Herds.DAY; i++) Herds.of(level).second(level);
				});
				run(level -> level.players().getFirst().setGameMode(net.minecraft.world.level.GameType.CREATIVE));
				boolean after = fears();
				expect(after == (days == 15), (days == 15 ? "15" : "23") + " days later afraid: " + after);
			}
			expect(compute(h -> h.remembered() == 0 && !h.upset()), "and nothing is left of it");
		}
	}

	/** Two hours of daylight in sight, then the same unseen. */
	private void graze() {
		server.runCommand("gamerule advance_time false");
		herdOf("sheep", 10, 2);
		// no journey in the middle of this
		run(level -> herd(level).rest(Long.MAX_VALUE / 2));
		Point start = centre();
		for (boolean seen : new boolean[] {true, false}) {
			if (!seen) {
				teleport(new Point(900, 900));
				long t = time();
				while (compute(Herd::isLoaded) && time() - t < 600) context.waitTicks(5);
			}
			List<Point> stops = new ArrayList<>(List.of(centre()));
			double furthest = 0;
			int walking = 0, all = 0;
			for (int i = 0; i < 1800; i += 10) {
				fastSeconds(10);
				all++;
				if (compute(Herd::grazing)) walking++;
				else if (centre().distance(stops.getLast()) > 10) stops.add(centre());
				furthest = Math.max(furthest, centre().distance(start));
			}
			report("stops: %s", stops.stream().map(p -> "%.0f,%.0f".formatted(p.x(), p.z())).toList().toString());
			expect(stops.size() >= (seen ? 4 : 2) && furthest < 90 && size() >= 12, "%s, 30 minutes of daylight: %d places, walking %d %% of the time, at most %.0f blocks from the start, %d animals"
					.formatted(seen ? "in sight" : "unseen", stops.size(), walking * 100 / all, furthest, size()));
		}
	}
}
