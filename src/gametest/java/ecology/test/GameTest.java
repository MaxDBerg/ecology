package ecology.test;

import ecology.Ecology;
import ecology.core.Point;
import ecology.core.Route;
import ecology.entity.EcologyEntities;
import ecology.herd.Herd;
import ecology.herd.Herds;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;

/** What the tests share. Set ECOLOGY_TEST to a class name to run only that one. */
@SuppressWarnings("UnstableApiUsage")
abstract class GameTest implements FabricClientGameTest {
	ClientGameTestContext context;
	TestServerContext server;

	/** Whether to play this part: PenTest:fence plays only the part called fence, PenTest all of them. */
	static boolean part(String name) {
		String only = System.getenv("ECOLOGY_BIOME");
		return only == null || only.isEmpty() || only.equals(name);
	}

	abstract void play();

	@Override
	public final void runTest(ClientGameTestContext context) {
		String only = System.getenv("ECOLOGY_TEST");
		if (only != null && !only.isEmpty() && !only.equals(getClass().getSimpleName())) return;
		this.context = context;
		context.runOnClient(mc -> {
			mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
			mc.options.renderDistance().set(12);
			mc.options.simulationDistance().set(10);
		});
		play();
	}

	/** The herd record and the living animals must both hold the expected number: no loss, no doubles. */
	void check(String when, int inHerd, int alive) {
		int herd = server.computeOnServer(s -> Herds.of(s.overworld()).all().stream().mapToInt(Herd::size).sum());
		long animals = server.computeOnServer(s -> StreamSupport.stream(s.overworld().getAllEntities().spliterator(), false)
				.filter(e -> e.getType() == EcologyEntities.MUSKOX && e.isAlive()).count());
		report("%s: herd %d, alive %d", when, herd, animals);
		if (herd != inHerd || animals != alive) {
			throw new AssertionError("%s: expected herd %d and alive %d, got %d and %d".formatted(when, inHerd, alive, herd, animals));
		}
	}

	void report(String text, Object... values) {
		Ecology.LOGGER.info("[herd test] " + text.formatted(values));
	}

	static Herd herd(ServerLevel level) {
		return Herds.of(level).all().getFirst();
	}

	<T> T compute(java.util.function.Function<Herd, T> f) {
		return server.computeOnServer((MinecraftServer s) -> f.apply(herd(s.overworld())));
	}

	void run(java.util.function.Consumer<ServerLevel> action) {
		server.runOnServer(s -> action.accept(s.overworld()));
	}

	long time() {
		return server.computeOnServer(s -> s.overworld().getGameTime());
	}

	double progress() {
		return compute(Herd::progress);
	}

	Point centre() {
		return compute(Herd::centre);
	}

	List<Point> positions() {
		return compute(h -> h.animals().stream().map((Entity e) -> new Point(e.getX(), e.getZ())).toList());
	}

	double meanProgressOfAnimals() {
		return compute(h -> {
			Route r = h.route();
			return h.animals().stream().mapToDouble(e -> r.nearest(new Point(e.getX(), e.getZ()), 0, r.length())).average().orElseThrow();
		});
	}

	void teleport(Point p) {
		run(level -> {
			var player = level.players().getFirst();
			level.getChunk((int) p.x() >> 4, (int) p.z() >> 4);
			int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) p.x(), (int) p.z());
			player.teleportTo(p.x(), y, p.z());
		});
	}

	void seconds(int n) {
		context.waitTicks(n * 20);
	}

	/** Lets the server live through n seconds as fast as it can. Everything in it runs as usual. */
	void fastSeconds(int n) {
		run(level -> {
			try {
				Method tick = MinecraftServer.class.getDeclaredMethod("tickServer", BooleanSupplier.class);
				tick.setAccessible(true);
				for (int i = 0; i < n * 20; i++) tick.invoke(level.getServer(), (BooleanSupplier) () -> true);
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		});
		context.waitTick();
	}

	/** Returns the progress just before it appeared. Chunks nobody has visited must be generated first, so the herd may take a moment to appear. */
	double waitForHerd() {
		long start = time();
		double last = progress();
		while (!compute(Herd::isLoaded)) {
			last = progress();
			context.waitTicks(5);
			if (time() - start > 20 * 30) {
				throw new AssertionError("herd did not load, progress %.0f, player at %s".formatted(progress(),
						server.computeOnServer(s -> s.overworld().players().getFirst().position())));
			}
		}
		report("appeared after %.1f s", (time() - start) / 20.0);
		return last;
	}
}
