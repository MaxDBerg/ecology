package ecology.herd;

import com.mojang.serialization.Codec;
import ecology.Ecology;
import ecology.core.Point;
import ecology.core.Route;
import ecology.species.Species;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

/** All herds of one dimension, saved with the world. */
public final class Herds extends SavedData {
	/** Herds load at this distance from a player, or closer if the simulation distance is short. */
	private static final double LOAD_AT = 136;

	private static final Codec<Herds> CODEC = Herd.CODEC.listOf().fieldOf("herds").xmap(Herds::new, h -> h.herds).codec();
	// no data fixer: Fabric reads the data as it is
	private static final SavedDataType<Herds> TYPE =
			new SavedDataType<>(Ecology.id("herds"), Herds::new, CODEC, null);

	private final List<Herd> herds;

	private Herds() {
		this(List.of());
	}

	private Herds(List<Herd> herds) {
		this.herds = new ArrayList<>(herds);
	}

	public static Herds of(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	public List<Herd> all() {
		return List.copyOf(herds);
	}

	public void tick(ServerLevel level) {
		if (herds.isEmpty() || level.getGameTime() % Herd.TICKS != 0) return;
		double simulated = level.getServer().getPlayerList().getSimulationDistance() * 16;
		double loadAt = Math.min(LOAD_AT, simulated - 24);
		herds.removeIf(herd -> {
			Species species = species(level, herd.speciesId());
			// a species can go missing with its data pack; keep the herd in case the pack comes back
			return species != null && !herd.tick(level, species, playerDistance(level, herd.centre()), loadAt);
		});
		setDirty();
	}

	private static double playerDistance(ServerLevel level, Point p) {
		double nearest = Double.MAX_VALUE;
		for (ServerPlayer player : level.players()) {
			if (!player.isSpectator()) nearest = Math.min(nearest, p.squareDistance(new Point(player.getX(), player.getZ())));
		}
		return nearest;
	}

	public static Species species(ServerLevel level, Identifier id) {
		return level.registryAccess().lookupOrThrow(Species.REGISTRY).getValue(id);
	}

	/** The rules for an animal, if there are any. */
	public static Optional<Species> speciesOf(ServerLevel level, Entity entity) {
		return level.registryAccess().lookupOrThrow(Species.REGISTRY).stream().filter(s -> s.entity() == entity.getType()).findFirst();
	}

	/** Starts a new herd. Its animals appear with the next update if a player is near. */
	public Herd add(Identifier species, Point at, int adults, int calves, int calfAge) {
		List<Member> members = new ArrayList<>();
		for (int i = 0; i < adults + calves; i++) members.add(new Member(Optional.empty(), i < adults ? 0 : calfAge, Vec3.ZERO, 0));
		// written_at far from progress: these positions mean nothing yet
		Herd herd = new Herd(UUID.randomUUID(), species, members, List.of(at), 0, -100);
		herds.add(herd);
		setDirty();
		return herd;
	}

	/** Plans a route from biome data alone, so it also works where no chunk has ever been loaded. */
	public void send(ServerLevel level, Herd herd, Point to) {
		Species species = species(level, herd.speciesId());
		NoiseBiomeResolver biomes = level.getChunkSource().getGenerator().getBiomeSource()
				.createCachingResolver(level.getChunkSource().randomState());
		int y = QuartPos.fromBlock(level.getSeaLevel());
		herd.follow(Route.plan(herd.centre(), to, 16, (fromX, fromZ, x, z) ->
				species.cost(biomes.getNoiseBiome(QuartPos.fromBlock(x), y, QuartPos.fromBlock(z)))));
		setDirty();
	}
}
