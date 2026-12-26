package ecology.herd;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import ecology.Ecology;
import ecology.core.Land;
import ecology.core.Point;
import ecology.entity.HerdAnimal;
import ecology.species.Predator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/** All packs of hunters of one dimension, saved with the world. */
public final class Packs extends SavedData {
	private static final Codec<Packs> CODEC = RecordCodecBuilder.create(i -> i.group(
			Pack.CODEC.listOf().fieldOf("packs").forGetter(p -> p.packs)
	).apply(i, Packs::new));
	private static final SavedDataType<Packs> TYPE = new SavedDataType<>(Ecology.id("packs"), Packs::new, CODEC, null);

	private static final double GATHER = 24, FRIENDS_WITHIN = 1000;
	/** Where there are this many herds around and no pack for so many blocks, one may come in from far away. */
	private static final double EMPTY = 700, UNSEEN = 220;
	private static final int HERDS_FOR_PACK = 8, COMES_AFTER = 12 * Herds.DAY;

	private final List<Pack> packs;

	private Packs() {
		this(List.of());
	}

	private Packs(List<Pack> packs) {
		this.packs = new ArrayList<>(packs);
	}

	public static Packs of(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	public List<Pack> all() {
		return List.copyOf(packs);
	}

	static @Nullable Predator predator(ServerLevel level, Identifier id) {
		return level.registryAccess().lookupOrThrow(Predator.REGISTRY).getValue(id);
	}

	/** The rules for a hunter, if there are any. */
	public static Optional<Predator> predatorOf(ServerLevel level, EntityType<?> type) {
		return level.registryAccess().lookupOrThrow(Predator.REGISTRY).stream().filter(p -> p.entity() == type).findFirst();
	}

	/** People have a claim on it, so it lives with them. */
	static boolean claimed(Animal a) {
		return HerdAnimal.claimed(a) || a instanceof TamableAnimal t && t.isTame();
	}

	void second(ServerLevel level, long now, double loadAt) {
		for (Pack pack : all()) {
			Predator predator = predator(level, pack.predatorId());
			if (predator == null) continue;
			if (!pack.tick(level, predator, this, now, Herds.playerDistance(level, pack.at()), loadAt)) packs.remove(pack);
			else if (now % 60 == 0 && pack.size() < predator.size().smallest()) meet(pack, predator);
			else if (now % 60 == 0 && pack.size() >= predator.size().largest() && !pack.hungry()) split(level, pack, predator);
		}
		if (now % 5 == 0) gather(level);
		if (now % 60 == 0 && level.getGameRules().get(GameRules.SPAWN_MOBS)) comeIn(level);
		if (!packs.isEmpty()) setDirty();
	}

	/** Whether no other pack lives this close. */
	boolean free(Point home, @Nullable Pack except, double distance) {
		return packs.stream().noneMatch(p -> p != except && p.home().distance(home) < distance);
	}

	private void meet(Pack pack, Predator predator) {
		packs.stream().filter(p -> p != pack && p.predatorId().equals(pack.predatorId()) && p.size() + pack.size() < predator.size().largest()
						&& p.at().distance(pack.at()) < FRIENDS_WITHIN)
				.min(Comparator.comparingDouble(p -> p.at().distance(pack.at())))
				.filter(pack::joins).ifPresent(p -> packs.remove(pack));
	}

	private void split(ServerLevel level, Pack pack, Predator predator) {
		RandomSource random = level.getRandom();
		int far = predator.size().territory();
		double angle = random.nextDouble() * 2 * Math.PI, distance = far * (1 + random.nextDouble());
		Point home = pack.home().plus(Math.cos(angle) * distance, Math.sin(angle) * distance);
		if (!free(home, null, far) || !Herds.of(level).land().isKnown(Land.of(home)) || !Life.biome(level, home).is(predator.home())) return;
		packs.add(pack.split(level, predator, home));
	}

	/** New land: now and then a pack lives there. */
	void landFound(ServerLevel level, long square) {
		Point at = Land.middle(square);
		var biome = Life.biome(level, at);
		for (Map.Entry<ResourceKey<Predator>, Predator> e : level.registryAccess().lookupOrThrow(Predator.REGISTRY).entrySet()) {
			Predator.Size size = e.getValue().size();
			double squares = Math.pow((double) size.territory() / Land.BLOCKS, 2);
			if (level.getRandom().nextDouble() < size.common() * 4 / squares && biome.is(e.getValue().home()) && free(at, null, size.territory())) {
				spawn(level, e.getKey().identifier(), e.getValue(), at);
			}
		}
	}

	private Pack spawn(ServerLevel level, Identifier id, Predator predator, Point at) {
		Predator.Size size = predator.size();
		int animals = size.smallest() + level.getRandom().nextInt(Math.max(size.largest() - 1 - size.smallest(), 1));
		return add(Pack.create(id, animals, 0, at, 1 + level.getRandom().nextDouble() * 2));
	}

	private Pack add(Pack pack) {
		packs.add(pack);
		setDirty();
		return pack;
	}

	/** For commands and tests: a pack that is not hungry yet. */
	public Pack add(Identifier predator, Point at, int animals) {
		return add(Pack.create(predator, animals, 0, at, 2));
	}

	/** For tests. */
	public void remove(Predicate<Pack> which) {
		packs.removeIf(which);
	}

	/** Much prey and nobody who hunts it draws hunters from far away. */
	private void comeIn(ServerLevel level) {
		RandomSource random = level.getRandom();
		List<Herd> herds = Herds.of(level).all();
		if (herds.isEmpty()) return;
		for (var e : level.registryAccess().lookupOrThrow(Predator.REGISTRY).entrySet()) {
			Point prey = herds.get(random.nextInt(herds.size())).centre();
			if (random.nextInt(COMES_AFTER / 60) != 0 || !free(prey, null, EMPTY)) continue;
			if (herds.stream().filter(h -> h.centre().distance(prey) < EMPTY / 2).count() < HERDS_FOR_PACK) continue;
			double angle = random.nextDouble() * 2 * Math.PI;
			Point at = prey.plus(Math.cos(angle) * EMPTY / 2, Math.sin(angle) * EMPTY / 2);
			if (Herds.playerDistance(level, at) < UNSEEN || !Life.biome(level, at).is(e.getValue().home())) continue;
			spawn(level, e.getKey().identifier(), e.getValue(), at);
		}
	}

	/** Hunters that are on their own join a pack, or are one. */
	private void gather(ServerLevel level) {
		for (Entity e : level.getAllEntities()) {
			if (!(e instanceof Animal a) || !a.isAlive() || ((HerdAnimal) a).ecology$pack() != null) continue;
			Predator predator = predatorOf(level, a.getType()).orElse(null);
			if (predator == null || claimed(a) || !level.isPositionEntityTicking(a.blockPosition())) continue;
			Point here = new Point(a.getX(), a.getZ());
			Identifier id = level.registryAccess().lookupOrThrow(Predator.REGISTRY).getKey(predator);
			packs.stream().filter(p -> p.isLoaded() && p.predatorId().equals(id) && p.size() < predator.size().largest() && p.at().distance(here) < GATHER)
					.min(Comparator.comparingDouble(p -> p.at().distance(here)))
					.ifPresentOrElse(p -> p.join(a), () -> packs.add(Pack.of(level, id, predator, a)));
		}
	}
}
