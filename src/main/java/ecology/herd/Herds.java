package ecology.herd;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import ecology.Ecology;
import ecology.core.Land;
import ecology.core.Point;
import ecology.core.Route;
import ecology.species.Species;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.stream.LongStream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

/** All herds of one dimension, saved with the world. */
public final class Herds extends SavedData {
	/** Herds load at this distance from a player, or closer if the simulation distance is short. */
	private static final double LOAD_AT = 136;

	/** Seconds in a day of the game. */
	public static final int DAY = 1200;

	private static final Codec<Herds> CODEC = RecordCodecBuilder.create(i -> i.group(
			Herd.CODEC.listOf().fieldOf("herds").forGetter(h -> h.herds),
			Codec.LONG.optionalFieldOf("seconds", 0L).forGetter(h -> h.now),
			Codec.LONG_STREAM.xmap(s -> Land.read(s.toArray()), l -> LongStream.of(l.write())).optionalFieldOf("squares").forGetter(h -> Optional.of(h.land)),
			Codec.LONG_STREAM.xmap(s -> Land.readWide(s.toArray()), l -> LongStream.of(l.write())).optionalFieldOf("land").forGetter(h -> Optional.empty())
	).apply(i, (herds, now, land, wide) -> new Herds(herds, now, land.or(() -> wide).orElseGet(Land::new))));
	// no data fixer: Fabric reads the data as it is
	private static final SavedDataType<Herds> TYPE =
			new SavedDataType<>(Ecology.id("herds"), Herds::new, CODEC, null);

	private final List<Herd> herds;
	private final Land land;
	/** Seconds this world has been played with herds. */
	private long now;
	/** Middles of squares that came into the game since the last second, and whether they are newly made. */
	private final Map<ChunkPos, Boolean> arrived = new LinkedHashMap<>();
	private final Life life = new Life(this);

	private Herds() {
		this(List.of(), 0, new Land());
	}

	private Herds(List<Herd> herds, long now, Land land) {
		this.herds = new ArrayList<>(herds);
		this.now = now;
		this.land = Land.read(land.write());
	}

	public static Herds of(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	public List<Herd> all() {
		return List.copyOf(herds);
	}

	public Land land() {
		return land;
	}

	public long now() {
		return now;
	}

	/** Called for every chunk that comes into the game. Land may still be in the making here, so only take note. */
	public void chunkArrived(ChunkPos chunk, boolean generated) {
		if (Land.middleOf(chunk.x(), chunk.z()).isPresent()) arrived.merge(chunk, generated, Boolean::logicalOr);
	}

	public void tick(ServerLevel level) {
		if (level.getGameTime() % Herd.TICKS == 0) second(level);
		HerdView.tick(level, herds, Packs.of(level).all());
	}

	/** One second passes for all herds. */
	public void second(ServerLevel level) {
		now++;
		arrived.forEach((chunk, generated) -> life.landFound(level, chunk, generated));
		arrived.clear();
		double simulated = level.getServer().getPlayerList().getSimulationDistance() * 16;
		double loadAt = Math.min(LOAD_AT, simulated - 24);
		herds.removeIf(herd -> {
			Species species = species(level, herd.speciesId());
			// a species can go missing with its data pack; keep the herd in case the pack comes back
			return species != null && !herd.tick(level, species, now, playerDistance(level, herd.centre()), loadAt);
		});
		life.second(level);
		Packs.of(level).second(level, now, loadAt);
		Carcasses.of(level).second(level, now);
		if (!herds.isEmpty() || land.size() > 0) setDirty();
	}

	void add(Herd herd) {
		herds.add(herd);
	}

	/** For tests: takes herds out of the world. */
	public void remove(Predicate<Herd> which) {
		herds.removeIf(which);
	}

	/** For tests: the same herds as they come back from a save of version 0.5 or older, where the land had another name and size. */
	public Herds fromOldSave(HolderLookup.Provider registries) {
		var ops = registries.createSerializationContext(NbtOps.INSTANCE);
		CompoundTag tag = (CompoundTag) CODEC.encodeStart(ops, this).getOrThrow();
		tag.put("land", tag.get("squares"));
		tag.remove("squares");
		return CODEC.parse(ops, tag).getOrThrow();
	}

	/** For tests: bytes on disk. */
	public int savedSize(HolderLookup.Provider registries) {
		try {
			var out = new ByteArrayOutputStream();
			NbtIo.writeCompressed((CompoundTag) CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), this).getOrThrow(), out);
			return out.size();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static double playerDistance(ServerLevel level, Point p) {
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
		return speciesOf(level, entity.getType());
	}

	public static Optional<Species> speciesOf(ServerLevel level, EntityType<?> type) {
		return level.registryAccess().lookupOrThrow(Species.REGISTRY).stream().filter(s -> s.entity() == type).findFirst();
	}

	/** Starts a new herd. Its animals appear with the next update if a player is near. */
	public Herd add(Identifier species, Point at, int adults, int calves, int calfAge) {
		List<Member> members = new ArrayList<>();
		for (int i = 0; i < adults + calves; i++) members.add(new Member(Optional.empty(), i < adults ? 0 : calfAge, Vec3.ZERO, 0));
		// written_at far from progress: these positions mean nothing yet
		Herd herd = new Herd(UUID.randomUUID(), species, members, List.of(at), 0, -100,
				now + DAY * 2 + ThreadLocalRandom.current().nextInt(4 * DAY), false, true);
		herds.add(herd);
		setDirty();
		return herd;
	}

	/** Plans a route from biome data alone, so it also works where no chunk has ever been loaded. */
	public void send(ServerLevel level, Herd herd, Point to) {
		herd.follow(plan(level, herd.centre(), to, species(level, herd.speciesId())));
		setDirty();
	}

	static Route plan(ServerLevel level, Point from, Point to, Species species) {
		// around places where others died, if there is another way
		return plan(level, from, to, species::cost, Carcasses.of(level)::dangerous);
	}

	static Route plan(ServerLevel level, Point from, Point to, ToDoubleFunction<Holder<Biome>> cost, Predicate<Point> dangerous) {
		NoiseBiomeResolver biomes = level.getChunkSource().getGenerator().getBiomeSource()
				.createCachingResolver(level.getChunkSource().randomState());
		int y = QuartPos.fromBlock(level.getSeaLevel());
		return Route.plan(from, to, 16, (fromX, fromZ, x, z) ->
				cost.applyAsDouble(biomes.getNoiseBiome(QuartPos.fromBlock(x), y, QuartPos.fromBlock(z))) * (dangerous.test(new Point(x, z)) ? 3 : 1));
	}
}
