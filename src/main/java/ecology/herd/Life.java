package ecology.herd;

import ecology.core.Land;
import ecology.core.Point;
import ecology.core.Route;
import ecology.entity.HerdAnimal;
import ecology.species.Species;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.random.RandomGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/** Where herds come from and what they decide: being born, splitting, joining, moving on, and coming in from far away. */
final class Life {
	private static final int DAY = Herds.DAY;
	/** Share of squares that get a herd when they are made. Close to the start of the world all do. */
	private static final double INHABITED = 0.8;
	private static final int NEAR_START = 4;
	/** Squares a herd looks around for free land; it goes further than next door if it can. */
	private static final int REACH = 5, NEXT_DOOR = 1;
	/** Herds only split while this share of the land around that suits them is free. Without room nobody could move any more. */
	private static final double ROOM = 0.25;
	/** Where several were killed, a herd leaves within half a day or so: one chance in this many each minute. */
	private static final int LEAVES = 10;
	/** A herd smaller than this looks for another to join, up to this many blocks away. */
	private static final int FEW = 4;
	private static final double FRIENDS_WITHIN = 800, TOGETHER = 48;
	/** Animals without a herd join one, or each other, within this many blocks. */
	private static final double GATHER = 24;
	/** Land this many squares around must be empty for this long before a herd comes in from unknown land. */
	private static final int EMPTY_AROUND = 6, EMPTY_FOR = 10 * DAY;
	/** Herds come in from out of sight. */
	private static final double UNSEEN = 220;

	private final Herds herds;

	Life(Herds herds) {
		this.herds = herds;
	}

	void second(ServerLevel level) {
		long now = herds.now();
		Set<Long> taken = null;
		for (Herd herd : herds.all()) {
			Species species = Herds.species(level, herd.speciesId());
			if (species == null || herd.size() == 0) continue;
			breed(level, herd, species);
			if (herd.alarmed()) continue;
			if ((now + herd.id().hashCode()) % 60 == 0 && level.getRandom().nextInt(LEAVES) == 0 && !herd.penned() && Carcasses.of(level).dangerous(herd.centre())) herd.rest(now);
			if (now < herd.restsUntil() || herd.travelling() || herd.lure() != null) continue;
			if (taken == null) taken = taken();
			decide(level, herd, species, taken);
		}
		if (now % 5 == 0) gather(level);
		if (now % 60 == 0) for (Herd herd : herds.all()) herds.land().inhabited(Land.of(herd.centre()), now);
		if (now % 10 == 0 && herds.land().size() > 0 && level.getGameRules().get(GameRules.SPAWN_MOBS)) comeIn(level);
	}

	/** Squares where a herd is or is going. */
	private Set<Long> taken() {
		Set<Long> taken = new HashSet<>();
		for (Herd h : herds.all()) {
			if (h.penned()) continue;
			taken.add(Land.of(h.centre()));
			taken.add(Land.of(h.route().pointAt(h.route().length())));
		}
		return taken;
	}

	// ---- new land ----

	void landFound(ServerLevel level, ChunkPos chunk, boolean generated) {
		long square = Land.middleOf(chunk.x(), chunk.z()).orElseThrow();
		if (!herds.land().discover(square, herds.now()) || !generated || !level.getGameRules().get(GameRules.SPAWN_MOBS)) return;
		Packs.of(level).landFound(level, square);
		RandomSource random = level.getRandom();
		var start = level.getRespawnData();
		boolean nearStart = start.dimension() == level.dimension()
				&& Land.steps(square, Land.of(new Point(start.pos().getX(), start.pos().getZ()))) <= NEAR_START;
		if (!nearStart && random.nextDouble() >= INHABITED) return;
		// a herd may have come here before anyone saw the land
		if (taken().contains(square)) return;
		Point at = Land.middle(square);
		if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null && wet(level, at)) return;
		pick(level, biome(level, at)).ifPresent(species -> spawn(level, species, at));
	}

	private static boolean wet(ServerLevel level, Point p) {
		int x = (int) Math.floor(p.x()), z = (int) Math.floor(p.z());
		return !level.getFluidState(new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z)).isEmpty();
	}

	/** One of the species that can live here, by how common they are; three times as often where it is at home. */
	private static Optional<Map.Entry<ResourceKey<Species>, Species>> pick(ServerLevel level, Holder<Biome> biome) {
		var all = level.registryAccess().lookupOrThrow(Species.REGISTRY).entrySet().stream()
				.filter(e -> biome.is(e.getValue().range())).toList();
		int sum = all.stream().mapToInt(e -> weight(e.getValue(), biome)).sum();
		if (sum == 0) return Optional.empty();
		int left = level.getRandom().nextInt(sum);
		for (var e : all) {
			left -= weight(e.getValue(), biome);
			if (left < 0) return Optional.of(e);
		}
		return Optional.empty();
	}

	private static int weight(Species species, Holder<Biome> biome) {
		return species.size().common() * (biome.is(species.home()) ? 3 : 1);
	}

	private Herd spawn(ServerLevel level, Map.Entry<ResourceKey<Species>, Species> species, Point at) {
		Species.Size size = species.getValue().size();
		int animals = size.smallest() + level.getRandom().nextInt(Math.max(size.largest() * 3 / 4 - size.smallest(), 0) + 1);
		int calves = animals / 6;
		return herds.add(species.getKey().identifier(), at, animals - calves, calves, AgeableMob.BABY_START_AGE);
	}

	static Holder<Biome> biome(ServerLevel level, Point p) {
		return biome(level, biomes(level), p);
	}

	private static NoiseBiomeResolver biomes(ServerLevel level) {
		return level.getChunkSource().getGenerator().getBiomeSource().createCachingResolver(level.getChunkSource().randomState());
	}

	private static Holder<Biome> biome(ServerLevel level, NoiseBiomeResolver biomes, Point p) {
		return biomes.getNoiseBiome(QuartPos.fromBlock((int) Math.floor(p.x())), QuartPos.fromBlock(level.getSeaLevel()), QuartPos.fromBlock((int) Math.floor(p.z())));
	}

	/** Where a large area has been empty for long, a herd walks in from land nobody has seen. */
	private void comeIn(ServerLevel level) {
		RandomSource random = level.getRandom();
		long square = herds.land().any(new RandomGenerator() {
			@Override
			public long nextLong() {
				return random.nextLong();
			}
		});
		if (herds.now() - herds.land().lastInhabited(square) < EMPTY_FOR) return;
		if (taken().stream().anyMatch(t -> Land.steps(t, square) <= EMPTY_AROUND)) return;
		OptionalLong from = herds.land().unknown(square, EMPTY_AROUND, 48);
		if (from.isEmpty()) return;
		Point start = Land.middle(from.getAsLong()), goal = Land.middle(square);
		if (Herds.playerDistance(level, start) < UNSEEN) return;
		pick(level, biome(level, goal)).ifPresent(species -> {
			Route route = way(level, start, goal, species.getValue());
			if (route != null) spawn(level, species, start).follow(route);
		});
	}

	/** The way there, or nothing if too much of it leads through water. */
	private static @Nullable Route way(ServerLevel level, Point from, Point to, Species species) {
		Route route = Herds.plan(level, from, to, species);
		int bad = 0, all = 0;
		for (double at = 0; at < route.length(); at += 16) {
			all++;
			if (biome(level, route.pointAt(at)).is(species.avoids())) bad++;
		}
		return bad * 3 > all ? null : route;
	}

	// ---- what a herd does ----

	private void breed(ServerLevel level, Herd herd, Species species) {
		if (!herd.thrives() || herd.upset() || herd.travelling() || herd.penned() && !herd.isLoaded() || herd.size() >= species.size().largest()) return;
		// first a cheap draw for the most this herd could have
		double each = species.size().calvesPerDay() / DAY, draw = level.getRandom().nextDouble();
		if (draw >= each * herd.size()) return;
		int adults = herd.adults();
		if (adults >= 2 && draw < each * adults) herd.calve(level);
	}

	private void decide(ServerLevel level, Herd herd, Species species, Set<Long> taken) {
		RandomSource random = level.getRandom();
		long now = herds.now();
		if (herd.penned()) {
			herd.rest(now + 60);   // it wants to leave and will as soon as there is a way out
			return;
		}
		if (herd.size() < FEW && joinFriends(level, herd, species)) return;
		long here = Land.of(herd.centre());
		boolean splits = herd.size() >= species.size().largest();
		var biomes = biomes(level);
		List<Long> free = new ArrayList<>(herds.land().free(here, REACH, taken).stream().filter(q -> biome(level, biomes, Land.middle(q)).is(species.range())).toList());
		if (splits) {
			long full = taken.stream().filter(t -> Land.steps(t, here) <= REACH).count();
			if (free.size() < ROOM * (free.size() + full)) splits = false;
		}
		Carcasses carcasses = Carcasses.of(level);
		free.removeIf(q -> carcasses.dangerous(Land.middle(q)));
		if (free.stream().anyMatch(q -> Land.steps(q, here) > NEXT_DOOR)) free.removeIf(q -> Land.steps(q, here) <= NEXT_DOOR);
		for (int tries = 0; tries < 3 && !free.isEmpty(); tries++) {
			// the nearest ones come first in the list
			long square = free.remove(Math.min(random.nextInt(free.size()), random.nextInt(free.size())));
			Point goal = Land.middle(square);
			Route route = way(level, herd.centre(), goal, species);
			if (route == null) continue;
			Herd leaving = splits ? herd.split(level, species) : herd;
			if (splits) herds.add(leaving);
			leaving.leavePennedBehind(level);
			leaving.follow(route);
			taken.add(square);
			break;
		}
		// not too often: land that was emptied should stay empty for a while
		if (!herd.travelling()) herd.rest(now + DAY * 2 + random.nextInt(3 * DAY));
	}

	private boolean joinFriends(ServerLevel level, Herd herd, Species species) {
		Optional<Herd> friends = herds.all().stream()
				.filter(h -> h != herd && h.size() > 0 && !h.penned() && !h.travelling() && h.speciesId().equals(herd.speciesId())
						&& h.size() + herd.size() <= species.size().largest())
				.min(Comparator.comparingDouble(h -> h.centre().distance(herd.centre())))
				.filter(h -> h.centre().distance(herd.centre()) < FRIENDS_WITHIN);
		if (friends.isEmpty()) return false;
		if (friends.get().centre().distance(herd.centre()) > TOGETHER) {
			Route route = way(level, herd.centre(), friends.get().centre(), species);
			if (route == null) return false;
			herd.leavePennedBehind(level);
			herd.follow(route);
		} else if (friends.get().isLoaded() == herd.isLoaded()) {
			friends.get().merge(herd);
		}
		return true;
	}

	// ---- animals without a herd ----

	private static boolean sameSide(ServerLevel level, Room room, Animal a) {
		return room.contains(a) || room.open() && Room.around(level, a).open();
	}

	/** Wild animals that are on their own form herds, each side of a fence for itself. */
	private void gather(ServerLevel level) {
		List<Animal> alone = new ArrayList<>();
		for (Entity e : level.getAllEntities()) {
			if (e instanceof Animal a && a.isAlive() && HerdAnimal.herdOf(a) == null && !HerdAnimal.claimed(a)
					&& ((HerdAnimal) a).ecology$strayUntil() <= level.getGameTime() && level.isPositionEntityTicking(a.blockPosition())
					&& Herds.speciesOf(level, a).isPresent()) alone.add(a);
		}
		while (!alone.isEmpty()) {
			Animal first = alone.removeFirst();
			List<Animal> near = alone.stream().filter(a -> a.getType() == first.getType() && a.distanceTo(first) < GATHER).toList();
			List<Herd> around = herds.all().stream().filter(h -> h.isLoaded() && !h.animals().isEmpty() && h.animals().getFirst().getType() == first.getType()
					&& h.animals().stream().anyMatch(a -> a.distanceTo(first) < GATHER)).toList();
			if (near.isEmpty() && around.isEmpty()) continue;
			Room room = Room.around(level, first);
			Optional<Herd> herd = around.stream().filter(h -> room.open() ? !h.penned()
					: h.animals().stream().anyMatch(room::contains)).findFirst();
			if (herd.isPresent()) {
				herd.get().join(first);
				continue;
			}
			List<Animal> group = new ArrayList<>(near.stream().filter(a -> sameSide(level, room, a)).toList());
			if (group.isEmpty()) continue;
			alone.removeAll(group);
			group.add(first);
			Species species = Herds.speciesOf(level, first).orElseThrow();
			Identifier id = level.registryAccess().lookupOrThrow(Species.REGISTRY).getKey(species);
			herds.add(Herd.of(level, id, species, group, herds.now() + DAY * 2 + level.getRandom().nextInt(4 * DAY), !room.open()));
		}
	}
}
