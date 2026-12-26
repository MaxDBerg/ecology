package ecology.test;

import ecology.core.Point;
import ecology.herd.Herd;
import ecology.herd.Herds;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;

/** A herd in ordinary generated land: how it looks, and whether it can really walk where the route leads. */
@SuppressWarnings("UnstableApiUsage")
public class WildTest extends GameTest {
	private static final int ANIMALS = 13;
	private static final int DISTANCE = 450;

	@Override
	void play() {
		String land = System.getenv().getOrDefault("ECOLOGY_BIOME", "snowy_plains");
		String seed = System.getenv().getOrDefault("ECOLOGY_SEED", "7");
		try (TestSingleplayerContext game = context.worldBuilder().adjustSettings(w -> {
			var normal = w.getSettings().worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL);
			w.setWorldType(new WorldCreationUiState.WorldTypeEntry(normal));
			w.setSeed(seed);
		}).create()) {
			server = game.getServer();
			server.runCommand("gamemode creative @p");
			server.runCommand("time set noon");
			BlockPos snow = server.computeOnServer(s -> s.overworld().findClosestBiome3d(
					b -> b.is(Identifier.withDefaultNamespace(land)), BlockPos.ZERO, 6400, 32, 64).getFirst());
			Point home = new Point(snow.getX(), snow.getZ());
			report("seed %s, %s at %s", seed, land, home);
			teleport(home);
			while (!server.computeOnServer(s -> s.overworld().isPositionEntityTicking(snow))) context.waitTicks(5);
			context.getInput().pressKey(o -> o.keyToggleGui); // F1: no hand or hotbar in the pictures
			server.runCommand("execute as @p at @s run ecology spawn ecology:muskox " + ANIMALS);
			waitForHerd();
			fastSeconds(5);
			photo("at-home", 12, 7);

			run(level -> Herds.of(level).send(level, herd(level), home.plus(DISTANCE, DISTANCE / 3.0)));
			report("route of %.0f blocks for a straight distance of %.0f", compute(h -> h.route().length()),
					home.distance(home.plus(DISTANCE, DISTANCE / 3.0)));
			long start = time();
			double last = 0, worst = 1;
			int slow = 0;
			for (int leg = 1; compute(Herd::travelling) && leg <= 34; leg++) {
				fly(centre(), 40, 60);
				context.waitTicks(20);
				fastSeconds(78);
				double walked = progress() - last;
				last = progress();
				Point c = centre();
				String biome = server.computeOnServer(s -> s.overworld().getBiome(new BlockPos((int) c.x(), 63, (int) c.z())).unwrapKey()
						.orElseThrow().identifier().getPath());
				report("%4d s: at %.0f (+%.0f), herd %d, furthest %.0f, %s", (time() - start) / 20, last, walked, compute(Herd::size),
						positions().stream().mapToDouble(c::distance).max().orElse(0), biome);
				compute(h -> h.animals().stream().filter(a -> Math.hypot(a.getX() - c.x(), a.getZ() - c.z()) > 18)
						.map(a -> h.describe(a) + ", " + surroundings(a)).toList()).forEach(line -> report("    straggler %s", line));
				if (walked < 20) {
					slow++;
					compute(h -> h.animals().stream().map(h::describe).toList()).forEach(line -> report("    %s", line));
					compute(h -> h.route().corners().stream().filter(q -> q.distance(h.centre()) < 40).toList()).forEach(corner -> report("    corner %s", corner));
				}
				if (slow >= 6) break;
				if (leg % 2 == 1) photo("journey-" + leg, 26, 20);
				if (leg == 2) timeLapse();
				if (leg == 4 && compute(Herd::travelling)) meetAgain();
			}
			report("%d animals lifted, %d left behind, slowest survey %.0f ms", compute(h -> h.lifted), compute(h -> h.leftBehind), compute(h -> h.slowestSurvey));
			report("result: %.0f of %.0f blocks in %d s, %d of %d animals still together, %d slow legs", progress(),
					compute(h -> h.route().length()), (time() - start) / 20, compute(Herd::size), ANIMALS, slow);
			if (compute(Herd::travelling)) throw new AssertionError("herd did not arrive");
			if (compute(h -> h.slowestSurvey) > 500) throw new AssertionError("planning the way freezes the game");
			double carried = compute(h -> h.carried / (h.route().length() * ANIMALS));
			report("carried over %.1f %% of the way", carried * 100);
			if (carried > 0.1) throw new AssertionError("herd is carried more than it walks");
			if (compute(Herd::size) < ANIMALS - 4) throw new AssertionError("too many animals lost on the way");
		}
	}

	/** The blocks at foot and head height around an animal, row by row from north to south. */
	private static String surroundings(net.minecraft.world.entity.animal.Animal a) {
		StringBuilder text = new StringBuilder();
		for (int y = 0; y <= 1; y++) {
			for (int z = -2; z <= 2; z++) {
				for (int x = -2; x <= 2; x++) {
					BlockPos pos = a.blockPosition().offset(x, y, z);
					var state = a.level().getBlockState(pos);
					text.append(state.getCollisionShape(a.level(), pos).isEmpty() ? '.' : state.getBlock().getDescriptionId().replaceAll(".*\\.", "").charAt(0));
				}
				text.append(z < 2 ? '/' : ' ');
			}
		}
		return text.toString();
	}

	/** Hangs in the air beside a place, looking at it. */
	private void fly(Point at, int away, int up) {
		run(level -> {
			var player = level.players().getFirst();
			player.getAbilities().flying = true;
			player.onUpdateAbilities();
			int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) at.x(), (int) at.z());
			double x = at.x() + away * 0.7, z = at.z() + away * 0.7;
			int below = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) x, (int) z);
			player.teleportTo(x, Math.max(ground + up, below + 6), z);
			player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(at.x(), ground + 1, at.z()));
		});
	}

	private Point middle() {
		List<Point> all = positions();
		return new Point(all.stream().mapToDouble(Point::x).average().orElseThrow(), all.stream().mapToDouble(Point::z).average().orElseThrow());
	}

	private void photo(String name, int away, int up) {
		fly(middle(), away, up);
		context.waitTicks(25);
		context.takeScreenshot(name);
	}

	/** Leaves the herd to travel unseen for a minute, then flies back to where the record says it is. */
	private void meetAgain() {
		double left = progress();
		run(level -> level.players().getFirst().teleportTo(centre(level).x() - 600, 150, centre(level).z() - 600));
		seconds(2);
		if (compute(Herd::isLoaded)) throw new AssertionError("herd still loaded with nobody near");
		fastSeconds(60);
		fly(centre(), 26, 20);
		double before = waitForHerd();
		context.waitTicks(5);
		int alive = positions().size();
		Point c = centre();
		compute(h -> h.animals().stream().filter(a -> a.isInWall()).map(a -> h.describe(a) + ", " + surroundings(a)).toList())
				.forEach(line -> report("    inside blocks: %s", line));
		int buried = server.computeOnServer(s -> (int) herd(s.overworld()).animals().stream().filter(a -> a.isInWall()).count());
		report("met again: walked %.0f blocks unseen, then %d animals within %.0f blocks, %d inside blocks", before - left, alive,
				positions().stream().mapToDouble(c::distance).max().orElseThrow(), buried);
		if (alive != compute(Herd::size) || buried > 0) throw new AssertionError("herd did not come back whole");
		photo("met-again", 26, 20);
	}

	private static Point centre(net.minecraft.server.level.ServerLevel level) {
		return herd(level).centre();
	}

	/** One fixed camera, one picture every ten seconds of game time. */
	private void timeLapse() {
		fly(compute(h -> h.route().pointAt(h.progress() + 14)), 24, 26);
		context.waitTicks(25);
		for (int i = 0; i < 6; i++) {
			context.takeScreenshot("lapse-" + i);
			fastSeconds(10);
			context.waitTicks(3);
		}
	}
}
