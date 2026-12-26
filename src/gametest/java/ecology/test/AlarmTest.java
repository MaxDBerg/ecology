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
			if (part("graze")) graze();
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
		expect(compute(h -> h.isLoaded() && h.size() == adults + calves), "a herd of " + (adults + calves) + " " + species);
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

	/** Two hours of daylight in sight, then the same unseen. */
	private void graze() {
		server.runCommand("gamerule advance_time false");
		herdOf("sheep", 10, 2);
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
