package ecology.herd;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import ecology.Ecology;
import ecology.core.Point;
import ecology.core.Route;
import ecology.core.Travel;
import ecology.entity.HerdAnimal;
import ecology.species.Species;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * One herd: its animals, the route it follows and how far along it is. This record is the truth.
 *
 * <p>Unloaded, only the progress grows. Loaded, each animal is a real entity and the record follows them.
 * Animals are never saved by Minecraft while they belong to a herd (see {@link HerdAnimal}).
 */
public final class Herd {
	/** Seconds between updates; everything here runs once per second. */
	static final int TICKS = 20;
	private static final double TROT = 1.8;
	/** An animal this far from the rest has been cut off. It stays behind as an ordinary animal. */
	private static final double CUT_OFF = 48;
	private static final int STUCK = 45;
	private static final float LEFT_BEHIND = 0.05F;
	/** Blocks per second towards bait, at least. */
	private static final double EAGER = 2.4;
	/** Blocks of route planned over real ground at a time, and how close the front gets before the next. */
	private static final double SURVEY = 72, SURVEY_AHEAD = 24;

	private static final Codec<Point> POINT_CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.DOUBLE.fieldOf("x").forGetter(Point::x),
			Codec.DOUBLE.fieldOf("z").forGetter(Point::z)
	).apply(i, Point::new));

	static final Codec<Herd> CODEC = RecordCodecBuilder.create(i -> i.group(
			UUIDUtil.CODEC.fieldOf("id").forGetter(h -> h.id),
			Identifier.CODEC.fieldOf("species").forGetter(h -> h.speciesId),
			Member.CODEC.listOf().fieldOf("members").forGetter(Herd::members),
			POINT_CODEC.listOf(1, Integer.MAX_VALUE).fieldOf("route").forGetter(h -> h.route.corners()),
			Codec.DOUBLE.fieldOf("progress").forGetter(h -> h.progress),
			Codec.DOUBLE.fieldOf("written_at").forGetter(h -> h.writtenAt)
	).apply(i, Herd::new));

	private final UUID id;
	private final Identifier speciesId;
	private final List<Member> members;
	private Route route;
	private double progress;
	/** Progress when the members' positions were written down. */
	private double writtenAt;

	/** Entities while loaded, null while not. */
	private Map<Animal, Place> loaded;
	private double lead;
	private long clock;
	private boolean awake;
	private int asleep;
	private Travel travel;
	private Terrain terrain;
	/** Never enters the world; it only tells the path finding how big and nimble these animals are. */
	private Animal scout;
	/** Up to here the route follows real ground instead of a guess from the biome map. */
	private double surveyed;
	private @Nullable Player lure;
	/** For tests: animals that had to be lifted or stayed behind, milliseconds spent on the slowest survey, and
	 * blocks that animals were carried, all together. */
	public int lifted, leftBehind;
	public double slowestSurvey, carried;

	/** An animal's place in the moving herd: blocks behind the front, blocks to the side, own progress. */
	private static final class Place {
		final double lag, sideX, sideZ;
		double at;
		double furthest;
		/** Seconds without getting anywhere. */
		int stuck;

		Place(double lag, double sideX, double sideZ, double at) {
			this.lag = lag;
			this.sideX = sideX;
			this.sideZ = sideZ;
			this.at = furthest = at;
		}
	}

	Herd(UUID id, Identifier speciesId, List<Member> members, List<Point> corners, double progress, double writtenAt) {
		this.id = id;
		this.speciesId = speciesId;
		this.members = new ArrayList<>(members);
		this.route = new Route(corners);
		this.progress = progress;
		this.writtenAt = writtenAt;
	}

	public UUID id() {
		return id;
	}

	public Identifier speciesId() {
		return speciesId;
	}

	public boolean isLoaded() {
		return loaded != null;
	}

	public int size() {
		return loaded != null ? loaded.size() : members.size();
	}

	public Point centre() {
		return route.pointAt(progress);
	}

	public double progress() {
		return progress;
	}

	public Route route() {
		return route;
	}

	public boolean travelling() {
		return progress < route.length() - 1;
	}

	private List<Member> members() {
		if (loaded != null) write();
		return members;
	}

	/** Send the herd somewhere. It leaves from where it is now. */
	void follow(Route next) {
		boolean moved = Math.abs(progress - writtenAt) > 1;
		route = next;
		progress = 0;
		writtenAt = moved ? -100 : 0;   // written positions stay as good or as old as they were
		lead = surveyed = 0;
		if (loaded != null) {
			for (Place p : loaded.values()) p.at = p.furthest = p.stuck = 0;
		}
	}

	/** One second passes. Returns false when the herd is gone. */
	boolean tick(ServerLevel level, Species species, double playerDistance, double loadAt) {
		travel = species.travel();
		awake = level.isBrightOutside();
		clock = level.getGameTime() / TICKS;

		if (loaded == null) {
			if (awake && travelling()) {
				progress = Math.min(progress + travel.averageSpeed(), route.length());
				double lost = travel.averageSpeed() * travel.lostPer1000Blocks() / 1000;
				if (members.size() > 2 && level.getRandom().nextDouble() < lost * members.size()) {
					members.remove(level.getRandom().nextInt(members.size()));
					leftBehind++;
				}
			}
			members.replaceAll(m -> m.older(TICKS));
			if (playerDistance <= loadAt) load(level, species);
		} else {
			releaseStrays();
			followBait(species);
			survey();
			walk();
			// for a moment after a player jumps elsewhere the land around counts as asleep; that alone is no reason to go
			asleep = canStandHere(level) ? 0 : asleep + 1;
			if (playerDistance > loadAt + 14 || asleep >= 3) unload();
		}
		return size() > 0;
	}

	private boolean canStandHere(ServerLevel level) {
		return canStandAt(level, centre());
	}

	private static boolean canStandAt(ServerLevel level, Point p) {
		return level.isPositionEntityTicking(BlockPos.containing(p.x(), level.getSeaLevel(), p.z()));
	}

	// ---- between the two forms ----

	private void load(ServerLevel level, Species species) {
		terrain = new Terrain(level);
		// all of it, not just the middle: an animal set down in land that is still being generated would stay behind
		for (double along = -travel.length(); along <= travel.length(); along += travel.length() / 2) {
			Point p = route.pointAt(Math.clamp(progress + along, 0.0, route.length()));
			for (int side = -8; side <= 8; side += 8) {
				if (!canStandAt(level, p.plus(side, side)) || !canStandAt(level, p.plus(side, -side))) return;
			}
		}
		boolean moved = Math.abs(progress - writtenAt) > 1;
		RandomSource random = level.getRandom();
		Map<Animal, Place> animals = new IdentityHashMap<>();
		for (Member m : members) {
			if (!(species.entity().create(level, EntitySpawnReason.LOAD) instanceof Animal animal)) {
				Ecology.LOGGER.error("Species {} uses {}, which cannot live in a herd", speciesId, species.entity());
				return;
			}
			m.data().ifPresent(data -> animal.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data)));
			animal.resetFallDistance();
			Place place = newPlace(random);
			if (moved || !tryPlace(level, animal, m.position(), m.yaw())) scatter(level, animal, place, random);
			if (m.data().isEmpty()) {
				animal.finalizeSpawn(level, level.getCurrentDifficultyAt(animal.blockPosition()), EntitySpawnReason.NATURAL, null);
				animal.setHealth(animal.getMaxHealth());
			}
			animal.setAge(m.age());
			animals.put(animal, place);
		}
		lead = Math.min(progress + travel.length() / 2, route.length());
		surveyed = lead;
		asleep = 0;
		if (species.entity().create(level, EntitySpawnReason.LOAD) instanceof Animal animal) scout = animal;
		loaded = animals;
		for (Animal animal : List.copyOf(animals.keySet())) {
			HerdAnimal.setHerd(animal, this);
			if (!level.addFreshEntity(animal)) Ecology.LOGGER.warn("Herd {} could not place an animal", id);
		}
	}

	private Place newPlace(RandomSource random) {
		double lag = random.nextDouble() * travel.length();
		return new Place(lag, side(random), side(random), Math.max(progress + travel.length() / 2 - lag, 0));
	}

	private double side(RandomSource random) {
		return (random.nextDouble() * 2 - 1) * travel.width();
	}

	/** Puts an animal on free ground near its place in the herd, looking further out until it fits. */
	private void scatter(ServerLevel level, Animal animal, Place place, RandomSource random) {
		Point want = route.pointAt(place.at).plus(place.sideX, place.sideZ);
		Vec3 spot;
		if (terrain.surveyed(route.pointAt(place.at))) {
			// the trail may run under an overhang, where looking down from the sky finds the wrong floor
			for (int i = 0; i < 10; i++) {
				Point p = route.pointAt(place.at + random.nextDouble() * i - i / 2.0);
				if (tryPlace(level, animal, new Vec3(p.x(), terrain.footing(p), p.z()), random.nextFloat() * 360)) return;
			}
		}
		for (int i = 0; i < 40; i++) {
			double reach = i * 0.4;
			double x = want.x() + (random.nextDouble() * 2 - 1) * reach;
			double z = want.z() + (random.nextDouble() * 2 - 1) * reach;
			spot = new Vec3(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z)), z);
			boolean dry = level.getFluidState(BlockPos.containing(spot).below()).isEmpty();
			// close to a known trail also not down a hole; elsewhere the wanted place may itself be a tree
			boolean even = !terrain.surveyed(want) || Math.abs(spot.y - terrain.footing(want)) <= 2;
			boolean trunk = level.getBlockState(BlockPos.containing(spot).below()).is(BlockTags.LOGS);
			if (dry && even && !trunk && tryPlace(level, animal, spot, random.nextFloat() * 360)) return;
		}
		// a lake, or thick forest: at the place itself, as low as it fits
		Point p = route.pointAt(place.at);
		for (int up = 0; up < 24; up++) {
			if (tryPlace(level, animal, new Vec3(p.x(), terrain.footing(p) + up, p.z()), random.nextFloat() * 360)) return;
		}
	}

	private static boolean tryPlace(ServerLevel level, Animal animal, Vec3 at, float yaw) {
		animal.snapTo(at.x, at.y, at.z, yaw, 0);
		animal.setYHeadRot(yaw);
		animal.setYBodyRot(yaw);
		return level.noCollision(animal);
	}

	/** Brings the record up to date with the living animals. */
	private void write() {
		members.clear();
		for (Animal a : loaded.keySet()) {
			TagValueOutput data = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, a.registryAccess());
			a.saveWithoutId(data);
			members.add(new Member(Optional.of(data.buildResult()), a.getAge(), a.position(), a.getYRot()));
		}
		writtenAt = progress;
	}

	private void unload() {
		write();
		List<Animal> animals = List.copyOf(loaded.keySet());
		loaded = null;
		for (Animal a : animals) {
			HerdAnimal.setHerd(a, null);
			a.discard();
		}
	}

	/** Called when an animal of this herd dies or is otherwise taken out of the world. */
	public void lost(Animal animal) {
		if (loaded != null) loaded.remove(animal);
	}

	/** From here on the animal is an ordinary one that Minecraft saves in its chunk. */
	private void release(Animal animal) {
		loaded.remove(animal);
		HerdAnimal.setHerd(animal, null);
	}

	/** Animals a player has claimed, or that got cut off, must not vanish with the herd. */
	private void releaseStrays() {
		Point c = centre();
		for (Animal a : List.copyOf(loaded.keySet())) {
			boolean claimed = a.hasCustomName() || a.isLeashed() || a.isPassenger() || a.isVehicle() || a.isInLove()
					|| a instanceof AbstractHorse horse && horse.isTamed();
			if (claimed || position(a).distance(c) > CUT_OFF) release(a);
		}
	}

	// ---- walking ----

	/** The player this herd is following for their bait. */
	public @Nullable Player lure() {
		return lure;
	}

	/** One animal that notices bait brings the whole herd. It forgets its journey, and stays where it is led. */
	private void followBait(Species species) {
		Player before = lure;
		lure = null;
		if (species.bait().isEmpty() || loaded.isEmpty()) return;
		double range = before == null ? Baits.NOTICE : Baits.LOSE;
		for (Animal a : loaded.keySet()) {
			lure = Baits.holder((ServerLevel) a.level(), a.position(), species.bait().get().value(), range);
			if (lure != null) break;
		}
		if (lure == null) return;
		double x = 0, z = 0;
		for (Animal a : loaded.keySet()) {
			x += a.getX();
			z += a.getZ();
		}
		follow(new Route(List.of(new Point(x / loaded.size(), z / loaded.size()))));
	}

	private boolean walking() {
		return awake && travelling() && (travel.walking(clock) || steep());
	}

	/** Whether the herd is on a mountainside or a cliff: no place to stop and graze, animals would wander off the ledge. */
	private boolean steep() {
		int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
		for (double back = 0; back <= travel.length(); back += 2) {
			int y = terrain.footing(route.pointAt(Math.max(lead - back, 0)));
			low = Math.min(low, y);
			high = Math.max(high, y);
		}
		return high - low > travel.length() / 2;
	}

	/** Replaces the next stretch of the route with one that goes around cliffs, trunks and water. */
	private void survey() {
		if (!travelling() || surveyed >= route.length() || surveyed - lead > SURVEY_AHEAD) return;
		long start = System.nanoTime();
		double to = Math.min(lead + SURVEY, route.length());
		while (to > lead + SURVEY_AHEAD && !terrain.known(route.pointAt(to))) to -= 8;
		if (!terrain.known(route.pointAt(to))) return;
		Point from = route.pointAt(lead), goal = route.pointAt(to);
		if (to < route.length()) goal = terrain.levelGround(from, goal);
		Route better = terrain.plan(scout, from, goal, to >= route.length());
		route = route.splice(lead, to, better);
		surveyed = lead + better.length();
		slowestSurvey = Math.max(slowestSurvey, (System.nanoTime() - start) / 1e6);
	}

	private void walk() {
		if (loaded.isEmpty() || !travelling()) return;
		double[] at = new double[loaded.size()];
		int i = 0;
		for (Map.Entry<Animal, Place> e : List.copyOf(loaded.entrySet())) {
			Animal animal = e.getKey();
			Place p = e.getValue();
			// in a hairpin the nearest point can stay behind for ever, so reaching the next target counts too
			double next = next(p);
			boolean there = position(animal).distance(target(animal)) < 2.5;
			double reached = there ? Math.max(p.at, next) : route.nearest(position(animal), Math.max(p.at - 4, 0), p.at + 10);
			// below a ledge the trail is close on the map and still out of reach
			if (reached < p.at || Math.abs(animal.getY() - terrain.footing(route.pointAt(reached))) < 3) p.at = reached;
			// against the furthest point so far: pacing to and fro is not getting anywhere
			if (p.at > p.furthest + 1) {
				p.furthest = p.at;
				p.stuck = 0;
			} else if (shouldMove(animal)) {
				p.stuck++;
			}
			if (p.stuck > STUCK) lift(animal, p);
			at[i++] = p.at;
		}
		// the middle animal, not the average: one that is stuck must not hold back the rest
		Arrays.sort(at);
		double middle = at[at.length / 2];
		// the front waits when the herd falls behind; near the end everyone counts as arrived
		if (walking() && lead - middle < travel.length() + 6) lead = Math.min(lead + travel.walkSpeed(), surveyed);
		if (lead >= route.length() && middle > route.length() - travel.length()) middle = route.length();
		progress = Math.max(progress, middle);
	}

	/**
	 * For an animal that found no way on. Now and then one is left behind and lives on as an ordinary animal. The others
	 * are set down back in their place in the herd, if nobody is close enough to see.
	 */
	private void lift(Animal animal, Place p) {
		if (p.stuck < STUCK * 4 && animal.level().getNearestPlayer(animal, 24) != null) return;
		if (animal.getRandom().nextFloat() < LEFT_BEHIND) {
			leftBehind++;
			release(animal);
			return;
		}
		carried += Math.max(lead - p.lag - p.at, 0);
		p.at = p.furthest = Math.max(lead - p.lag, 0);
		p.stuck = 0;
		lifted++;
		scatter((ServerLevel) animal.level(), animal, p, animal.getRandom());
	}

	private static Point position(Entity e) {
		return new Point(e.getX(), e.getZ());
	}

	private double behind(Place p) {
		return Math.max(lead - p.lag, 0) - p.at;
	}

	public boolean shouldMove(Animal animal) {
		Place p = loaded == null ? null : loaded.get(animal);
		if (p == null) return false;
		// not all in one spot: those further back in the herd also stop further back
		if (lure != null) return animal.distanceTo(lure) > 3 + p.lag / 4;
		if (!travelling()) return position(animal).distance(centre()) > travel.length();
		return behind(p) > travel.length() || walking() && behind(p) > 1.5;
	}

	private double next(Place p) {
		return travelling() ? Math.min(p.at + 8, Math.max(lead - p.lag, 0)) : progress;
	}

	/** Where to go next: a few steps along the trail, so the way around obstacles is the route's. */
	public Point target(Animal animal) {
		Place p = loaded == null ? null : loaded.get(animal);
		if (p == null) return position(animal);
		Point trail = route.pointAt(next(p)), beside = trail.plus(p.sideX, p.sideZ);
		return terrain.sameGround(trail, beside) ? beside : trail;
	}

	/** A place further back on the trail, for an animal that has slipped off it and has to go round to get back on. */
	public Point backOnTrail(Animal animal, double back) {
		Place p = loaded == null ? null : loaded.get(animal);
		return p == null ? position(animal) : route.pointAt(Math.clamp(p.at - back, 0.0, next(p)));
	}

	/** Height of an animal's feet at a place. */
	public int footing(Point p) {
		return terrain.footing(p);
	}

	public double speed(Animal animal) {
		Place p = loaded == null ? null : loaded.get(animal);
		if (lure != null) return Math.max(travel.walkSpeed() * TROT, EAGER);
		return travel.walkSpeed() * (p != null && behind(p) > travel.length() ? TROT : 1.15);
	}

	/** One line on what an animal is up to, for finding out why it is not where it should be. */
	public String describe(Animal a) {
		Place p = loaded.get(a);
		Point to = target(a);
		var path = a.getNavigation().getPath();
		return "at %.0f of front %.0f, stands %.1f %.1f %.1f, wants %.1f %d %.1f, move %s, path %s, water %s, ground %s, health %.0f".formatted(
				p.at, lead, a.getX(), a.getY(), a.getZ(), to.x(), terrain.footing(to), to.z(),
				shouldMove(a), path == null ? "none" : path.getNextNodeIndex() + "/" + path.getNodeCount() + " to " + path.getEndNode()
				+ (path.canReach() ? "" : " (falls short)"), a.isInWater(), a.onGround(), a.getHealth());
	}

	/** For tests and commands. */
	public List<Animal> animals() {
		return loaded == null ? List.of() : List.copyOf(loaded.keySet());
	}
}
