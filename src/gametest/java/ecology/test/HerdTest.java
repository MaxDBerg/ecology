package ecology.test;

import ecology.core.Point;
import ecology.herd.Herd;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.animal.Animal;

/** Plays the real game: a herd must survive the player leaving, meeting it halfway, and closing the world. */
@SuppressWarnings("UnstableApiUsage")
public class HerdTest extends GameTest {
	private static final int ANIMALS = 12;
	private static final Point AWAY = new Point(700, 300);

	@Override
	void play() {
		TestWorldSave save;
		int herd;
		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			server = game.getServer();
			save = game.getWorldSave();
			setUp();
			leavingAndReturning();
			meetingHalfway();
			losses();
			teleport(centre().plus(20, 0));
			seconds(2);
			herd = compute(Herd::size);
			check("before closing the world", herd, herd + 1);
		}
		try (TestSingleplayerContext game = save.open()) {
			server = game.getServer();
			waitForHerd();
			seconds(2);
			check("after reopening the world", herd, herd + 1);
		}
	}

	private void setUp() {
		server.runCommand("time set noon");
		server.runCommand("gamemode creative @p");
		teleport(new Point(0, 0));
		while (!server.computeOnServer(s -> s.overworld().isPositionEntityTicking(new BlockPos(20, -60, 20)))) context.waitTicks(5);
		server.runCommand("execute as @p at @s run ecology spawn ecology:muskox " + ANIMALS);
		seconds(3);
		check("after spawning", ANIMALS, ANIMALS);
	}

	private void leave() {
		teleport(AWAY);
		long start = time();
		while (compute(Herd::isLoaded)) {
			context.waitTicks(5);
			if (time() - start > 20 * 30) throw new AssertionError("herd stayed loaded with nobody near");
		}
		seconds(1);
	}

	private void leavingAndReturning() {
		for (int i = 0; i < 5; i++) {
			List<Point> before = positions();
			leave();
			check("away, round " + i, ANIMALS, 0);
			teleport(new Point(0, 0));
			waitForHerd();
			check("back, round " + i, ANIMALS, ANIMALS);
			double moved = 0;
			for (Point p : positions()) moved = Math.max(moved, before.stream().mapToDouble(p::distance).min().orElseThrow());
			report("furthest animal from any old place after return: %.1f blocks", moved);
		}
	}

	/** The herd starts its journey unseen; the player then waits for it further along the route. */
	private void meetingHalfway() {
		leave();
		server.runCommand("execute positioned 0 0 0 run ecology send 0 600");
		long start = time();
		while (progress() < 150) fastSeconds(5);
		report("unseen: %.0f blocks in %d s", progress(), (time() - start) / 20);
		int left = compute(Herd::size);   // a few may be left behind on the way
		if (left < ANIMALS - 3) throw new AssertionError("only " + left + " left after 150 blocks");
		check("travelling unseen", left, 0);

		Point ahead = compute(h -> h.route().pointAt(h.progress() + 90));
		teleport(ahead);
		double before = waitForHerd();
		left = compute(Herd::size);
		check("met on the way", left, left);
		report("jump when it appeared: %.1f blocks, nearest animal %.0f blocks away", meanProgressOfAnimals() - before,
				positions().stream().mapToDouble(ahead::distance).min().orElseThrow());

		long met = time();
		double from = progress();
		double worstSpread = 0;
		while (time() - met < 20 * 160) {                  // two full rounds of walking and grazing
			fastSeconds(5);
			Point c = centre();
			worstSpread = Math.max(worstSpread, positions().stream().mapToDouble(c::distance).max().orElseThrow());
		}
		double speed = (progress() - from) / ((time() - met) / 20.0);
		report("walked %.0f blocks in sight at %.2f blocks/s, unseen speed is 0.60; furthest animal %.0f blocks from centre",
				progress() - from, speed, worstSpread);
		if (Math.abs(speed - 0.6) > 0.12) throw new AssertionError("loaded and unloaded speeds differ: " + speed);
		check("walked past the player", left, left);

		double leaving = progress();
		leave();
		check("out of sight again", compute(Herd::size), 0);
		if (Math.abs(progress() - leaving) > 5) throw new AssertionError("herd jumped on unload: " + leaving + " to " + progress());
		long wait = time();
		while (compute(Herd::travelling)) {
			fastSeconds(10);
			if (time() - wait > 20 * 1500) throw new AssertionError("never arrived");
		}
		report("arrived at %s", centre());
	}

	/** Two animals die, a third gets a name and must become an ordinary animal that stays put. */
	private void losses() {
		teleport(centre());
		waitForHerd();
		int had = compute(Herd::size);
		if (had < ANIMALS - 4) throw new AssertionError("only " + had + " arrived");
		run(level -> {
			List<Animal> animals = herd(level).animals();
			animals.get(0).kill(level);
			animals.get(1).kill(level);
			animals.get(2).setCustomName(Component.literal("Bjorn"));
		});
		seconds(3);
		check("two killed, one named", had - 3, had - 2);
		Point home = centre();
		leave();
		check("away after losses", had - 3, 0);
		teleport(home);
		waitForHerd();
		seconds(2);
		check("back after losses", had - 3, had - 2);
	}
}
