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
import java.util.Comparator;
import java.util.EnumSet;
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
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.animal.Animal;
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
	/** After a flight they get this many seconds to find each other. */
	private static final int GATHER = 40;
	/** A resting herd grazes its way around a place this far to each side, moving on after so many seconds. */
	private static final double PASTURE = 40;
	private static final int GRAZE_SHORT = 90, GRAZE_LONG = 240;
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

	/** A player who hurt or killed one of them: until when they keep their distance, and until when they run. */
	private record Grudge(UUID player, long waryUntil, long afraidUntil) {
		static final Codec<Grudge> CODEC = RecordCodecBuilder.create(i -> i.group(
				UUIDUtil.CODEC.fieldOf("player").forGetter(Grudge::player),
				Codec.LONG.fieldOf("wary_until").forGetter(Grudge::waryUntil),
				Codec.LONG.fieldOf("afraid_until").forGetter(Grudge::afraidUntil)
		).apply(i, Grudge::new));
	}

	/** Seconds that they stay wary after a wound, and afraid after each death, up to a limit. */
	private static final long WARY = 2 * Herds.DAY, AFRAID = 20 * Herds.DAY, AFRAID_MOST = 60 * Herds.DAY;
	/** Blocks at which they run from someone they fear, and walk away from someone they do not trust. */
	private static final double FEARED = 24, DISTRUSTED = 10;
	/** Seconds without calves after a death they saw. Wolves are part of life. */
	private static final long UPSET_BY_PLAYER = 3 * Herds.DAY, UPSET_BY_HUNTER = Herds.DAY, UPSET_MOST = 10 * Herds.DAY;

	static final Codec<Herd> CODEC = RecordCodecBuilder.create(i -> i.group(
			UUIDUtil.CODEC.fieldOf("id").forGetter(h -> h.id),
			Identifier.CODEC.fieldOf("species").forGetter(h -> h.speciesId),
			Member.CODEC.listOf().fieldOf("members").forGetter(Herd::members),
			POINT_CODEC.listOf(1, Integer.MAX_VALUE).fieldOf("route").forGetter(h -> h.route.corners()),
			Codec.DOUBLE.fieldOf("progress").forGetter(h -> h.progress),
			Codec.DOUBLE.fieldOf("written_at").forGetter(h -> h.writtenAt),
			Codec.LONG.optionalFieldOf("rests_until", 0L).forGetter(h -> h.restsUntil),
			Codec.BOOL.optionalFieldOf("penned", false).forGetter(h -> h.penned),
			Codec.BOOL.optionalFieldOf("thrives", true).forGetter(h -> h.thrives),
			Codec.BOOL.optionalFieldOf("grazing", false).forGetter(h -> h.grazing),
			POINT_CODEC.optionalFieldOf("pasture").forGetter(h -> Optional.ofNullable(h.pasture)),
			Codec.LONG.optionalFieldOf("upset_until", 0L).forGetter(h -> h.upsetUntil),
			Grudge.CODEC.listOf().optionalFieldOf("grudges", List.of()).forGetter(h -> h.grudges)
	).apply(i, Herd::new));

	private final UUID id;
	private final Identifier speciesId;
	private final List<Member> members;
	private Route route;
	private double progress;
	/** Progress when the members' positions were written down. */
	private double writtenAt;

	/** Until this second, by the clock of {@link Herds}, it has no wish to go elsewhere. */
	private long restsUntil;
	/** Shut in, by people or by nature. Nobody can change that while the land is asleep, so then it stays as it is. */
	private boolean penned;
	/** Whether it had everything it needs to breed when that was last looked at. */
	private boolean thrives;

	/** On a short walk around its pasture, not on a journey. */
	private boolean grazing;
	/** Middle of the place where it rests; not known until it first moves there. */
	private @Nullable Point pasture;
	private long grazesAt;

	private @Nullable Alarm alarm;
	private final List<Grudge> grudges;
	private long upsetUntil;
	/** The clock of {@link Herds} at the last update. */
	private long now;
	/** Walking away from someone it does not trust. */
	private boolean shying;
	/** Where it was going when it was frightened. */
	private @Nullable Point interrupted;
	private long calmSince = -GATHER;

	/** Entities while loaded, null while not. */
	private Map<Animal, Place> loaded;
	private double lead;
	private long clock;
	private boolean awake;
	private int asleep;
	private Travel travel;
	private Terrain terrain;
	private int untilLook;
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

	Herd(UUID id, Identifier speciesId, List<Member> members, List<Point> corners, double progress, double writtenAt,
			long restsUntil, boolean penned, boolean thrives, boolean grazing, Optional<Point> pasture, long upsetUntil, List<Grudge> grudges) {
		this.id = id;
		this.speciesId = speciesId;
		this.members = new ArrayList<>(members);
		this.route = new Route(corners);
		this.progress = progress;
		this.writtenAt = writtenAt;
		this.restsUntil = restsUntil;
		this.penned = penned;
		this.thrives = thrives;
		this.grazing = grazing;
		this.pasture = pasture.orElse(null);
		this.upsetUntil = upsetUntil;
		this.grudges = new ArrayList<>(grudges);
	}

	Herd(UUID id, Identifier speciesId, List<Member> members, List<Point> corners, double progress, double writtenAt,
			long restsUntil, boolean penned, boolean thrives) {
		this(id, speciesId, members, corners, progress, writtenAt, restsUntil, penned, thrives, false, Optional.empty(), 0, List.of());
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

	/** On its way to another place. Walking around its pasture does not count. */
	public boolean travelling() {
		return !grazing && underway();
	}

	private boolean underway() {
		return progress < route.length() - 1;
	}

	public boolean grazing() {
		return grazing;
	}

	/** Whether it is running from a hunter or standing against one. */
	public boolean alarmed() {
		return alarm != null;
	}

	/** A player hurt or killed one of them. */
	void remember(UUID player, boolean killed) {
		Grudge old = grudges.stream().filter(g -> g.player.equals(player)).findFirst().orElse(new Grudge(player, 0, 0));
		grudges.remove(old);
		long afraid = killed ? Math.min(Math.max(old.afraidUntil, now) + AFRAID, now + AFRAID_MOST) : old.afraidUntil;
		// when the fear is over they are still careful for a while
		grudges.add(new Grudge(player, Math.max(old.waryUntil, Math.max(afraid, now) + WARY), afraid));
	}

	/** One of them was killed before their eyes. */
	void upset(boolean byPlayer) {
		upsetUntil = Math.min(Math.max(upsetUntil, now) + (byPlayer ? UPSET_BY_PLAYER : UPSET_BY_HUNTER), now + UPSET_MOST);
	}

	/** Too stressed for calves, milk, wool or eggs. */
	public boolean upset() {
		return now < upsetUntil;
	}

	public int remembered() {
		return grudges.size();
	}

	public boolean fears(Player player) {
		return grudges.stream().anyMatch(g -> g.player.equals(player.getUUID()) && now < g.afraidUntil);
	}

	public boolean distrusts(Player player) {
		return grudges.stream().anyMatch(g -> g.player.equals(player.getUUID()) && now < g.waryUntil);
	}

	private void copyMemory(Herd other) {
		for (Grudge g : other.grudges) {
			Grudge own = grudges.stream().filter(o -> o.player.equals(g.player)).findFirst().orElse(g);
			grudges.remove(own);
			grudges.add(new Grudge(g.player, Math.max(own.waryUntil, g.waryUntil), Math.max(own.afraidUntil, g.afraidUntil)));
		}
		upsetUntil = Math.max(upsetUntil, other.upsetUntil);
		now = Math.max(now, other.now);
	}

	/** Runs or walks away from players it remembers, if it can see them. */
	private void watchOut(ServerLevel level, Species species) {
		if (grudges.isEmpty() || loaded.isEmpty()) return;
		for (Player player : level.players()) {
			if (player.isSpectator() || !distrusts(player)) continue;
			boolean afraid = fears(player);
			double range = afraid ? FEARED : DISTRUSTED;
			for (Animal a : loaded.keySet()) {
				if (!a.isAlive() || a.distanceTo(player) > range || !Witness.sees(level, a, player)) continue;
				if (afraid) Alarm.raise(level, a, player);
				else if (alarm == null && lure == null && !penned && !travelling() && !(shying && lead < route.length() - 4)) shyAway(level, species, player);
				return;
			}
		}
	}

	private void shyAway(ServerLevel level, Species species, Player player) {
		Point here = centre();
		double back = Math.atan2(here.z() - player.getZ(), here.x() - player.getX());
		double angle = back + (level.getRandom().nextDouble() - 0.5) * Math.PI / 2;
		if (walkTo(level, species, here.plus(Math.cos(angle) * 22, Math.sin(angle) * 22))) shying = true;
	}

	void alarm(Alarm alarm) {
		// a second fright right after the first must not make it forget where it was going
		if (this.alarm == null) interrupted = travelling() ? route.pointAt(route.length()) : null;
		this.alarm = alarm;
	}

	public boolean penned() {
		return penned;
	}

	public boolean thrives() {
		return thrives;
	}

	public long restsUntil() {
		return restsUntil;
	}

	public void rest(long until) {
		restsUntil = until;
	}

	private List<Member> members() {
		if (loaded != null) write();
		return members;
	}

	/** Send the herd somewhere. It leaves from where it is now. */
	void follow(Route next) {
		boolean moved = Math.abs(progress - writtenAt) > 1;
		route = next;
		grazing = false;
		shying = false;
		pasture = null;
		progress = 0;
		writtenAt = moved ? -100 : 0;   // written positions stay as good or as old as they were
		lead = surveyed = 0;
		if (loaded != null) {
			for (Place p : loaded.values()) p.at = p.furthest = p.stuck = 0;
		}
	}

	/** One second passes. Returns false when the herd is gone. */
	boolean tick(ServerLevel level, Species species, long now, double playerDistance, double loadAt) {
		this.now = now;
		grudges.removeIf(g -> now >= g.waryUntil && now >= g.afraidUntil);
		boolean arriving = underway();
		travel = species.travel();
		awake = level.isBrightOutside();
		clock = level.getGameTime() / TICKS;

		if (loaded == null) {
			if (!penned) graze(level, species, now);
			if (awake && underway()) {
				progress = Math.min(progress + travel.averageSpeed(), route.length());
				double lost = travel.averageSpeed() * travel.lostPer1000Blocks() / 1000;
				if (!grazing && members.size() > 2 && level.getRandom().nextDouble() < lost * members.size()) {
					members.remove(level.getRandom().nextInt(members.size()));
					leftBehind++;
				}
			}
			// in a pen time stands still while nobody is there, as for every animal in Minecraft
			if (!penned) members.replaceAll(m -> m.older(TICKS));
			if (playerDistance <= loadAt) load(level, species);
		} else {
			watchOut(level, species);
			if (alarm != null && !alarm.active()) calm(level, species, now);
			if (alarm != null) {
				lure = null;
				if (!loaded.isEmpty()) follow(new Route(List.of(Alarm.middle(List.copyOf(loaded.keySet())))));
			} else {
				releaseStrays(now - calmSince < GATHER ? CUT_OFF * 2 : CUT_OFF);
				followBait(species, now);
				if (!penned && lure == null) graze(level, species, now);
				survey();
				walk();
			}
			// for a moment after a player jumps elsewhere the land around counts as asleep; that alone is no reason to go
			asleep = canStandHere(level) ? 0 : asleep + 1;
			boolean leave = playerDistance > loadAt + 14 || asleep >= 3;
			if (asleep == 0 && (leave || --untilLook <= 0)) look(level, species);
			if (leave) {
				if (alarm != null) calm(level, species, now);
				unload();
			}
		}
		if (arriving && !underway() && grazing) {
			grazing = false;
			grazesAt = now + untilGrazing(level.getRandom());
		} else if (arriving && !underway() && alarm == null) {
			grazesAt = now + untilGrazing(level.getRandom());
			rest(now + Herds.DAY * 2 + level.getRandom().nextInt(4 * Herds.DAY));
			if (loaded == null) thrives = true;   // it only travels to land that suits it
		}
		return size() > 0;
	}

	/** The hunter is gone. The herd goes on with its journey, or grazes further on, away from where it was hunted. */
	private void calm(ServerLevel level, Species species, long now) {
		Point hunted = new Point(alarm.hunter().getX(), alarm.hunter().getZ());
		boolean ran = !alarm.ring();
		alarm = null;
		calmSince = now;
		Point here = centre();
		if (interrupted != null) {
			follow(Herds.plan(level, here, interrupted, species));
			interrupted = null;
		} else if (ran) {
			double far = Math.max(hunted.distance(here), 1);
			pasture = here.plus((here.x() - hunted.x()) / far * PASTURE, (here.z() - hunted.z()) / far * PASTURE);
			grazesAt = now + GATHER;
		}
	}

	/** While it rests, it moves on to fresh ground a few times a day. */
	private void graze(ServerLevel level, Species species, long now) {
		if (underway() || !awake) return;
		RandomSource random = level.getRandom();
		if (grazesAt == 0) grazesAt = now + 1 + random.nextInt(loaded != null ? GRAZE_SHORT : Herds.DAY);
		if (now < grazesAt) return;
		Point here = centre(), middle = pasture != null ? pasture : here;
		// first everybody gathers, or those far off are lost on the way; a few that are stuck do not count
		if (loaded != null && loaded.keySet().stream().filter(a -> position(a).distance(here) > travel.length() + 2).count() * 4 > loaded.size()) {
			grazesAt = now + 5;
			return;
		}
		for (int tries = 0; tries < 8; tries++) {
			double angle = random.nextDouble() * 2 * Math.PI, far = Math.sqrt(random.nextDouble()) * PASTURE;
			Point to = middle.plus(Math.cos(angle) * far, Math.sin(angle) * far);
			if (here.distance(to) < PASTURE / 2 || here.distance(to) > PASTURE * 2) continue;
			if (walkTo(level, species, to)) {
				pasture = middle;
				return;
			}
			// searching is dear, so not often in one second
			if (loaded != null && tries >= 2) break;
		}
		grazesAt = now + (loaded != null ? 5 : untilGrazing(random));
	}

	/** A short walk over ground that suits it. Says no if there is no simple way there. */
	private boolean walkTo(ServerLevel level, Species species, Point to) {
		Point here = centre();
		if (Life.biome(level, to).is(species.avoids())) return false;
		Route way = new Route(List.of(here, to));
		if (loaded != null) {
			if (!terrain.known(to) || terrain.water(Mth.floor(to.x()), Mth.floor(to.z())) || Math.abs(terrain.height(to) - terrain.footing(here)) > 10) return false;
			way = terrain.plan(scout, here, to, true);
			Point end = way.pointAt(way.length());
			if (end.distance(to) > 4 || way.length() > here.distance(to) * 1.6 || way.length() < 8 || !terrain.surveyed(end)) return false;
		}
		follow(way);
		surveyed = loaded != null ? way.length() : 0;
		grazing = true;
		return true;
	}

	/** Several times a day in sight; unseen about once a day, so that a herd is never twice in the same spot. */
	private int untilGrazing(RandomSource random) {
		return loaded != null ? GRAZE_SHORT + random.nextInt(GRAZE_LONG - GRAZE_SHORT) : Herds.DAY / 2 + random.nextInt(Herds.DAY / 2);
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
			// in a pen it goes back to its own spot whatever happened to it: any other could be outside
			if (moved || !tryPlace(level, animal, m.position(), m.yaw()) && !penned) scatter(level, animal, place, random);
			if (m.data().isEmpty()) {
				animal.finalizeSpawn(level, level.getCurrentDifficultyAt(animal.blockPosition()), EntitySpawnReason.NATURAL, null);
				animal.setHealth(animal.getMaxHealth());
			}
			animal.setAge(m.age());
			animals.put(animal, place);
		}
		wake(level, species, animals);
		for (Animal animal : List.copyOf(animals.keySet())) {
			HerdAnimal.setHerd(animal, this);
			if (!level.addFreshEntity(animal)) Ecology.LOGGER.warn("Herd {} could not place an animal", id);
		}
	}

	private void wake(ServerLevel level, Species species, Map<Animal, Place> animals) {
		lead = Math.min(progress + travel.length() / 2, route.length());
		surveyed = lead;
		asleep = 0;
		untilLook = 2;
		grazesAt = 0;
		if (species.entity().create(level, EntitySpawnReason.LOAD) instanceof Animal animal) scout = animal;
		loaded = animals;
	}

	/** Makes a herd of animals that are already in the world. */
	static Herd of(ServerLevel level, Identifier id, Species species, List<Animal> animals, long restsUntil, boolean penned) {
		Point middle = new Point(animals.stream().mapToDouble(Entity::getX).average().orElseThrow(),
				animals.stream().mapToDouble(Entity::getZ).average().orElseThrow());
		Herd herd = new Herd(UUID.randomUUID(), id, List.of(), List.of(middle), 0, 0, restsUntil, penned, true);
		herd.travel = species.travel();
		herd.terrain = new Terrain(level);
		herd.wake(level, species, new IdentityHashMap<>());
		animals.forEach(herd::join);
		return herd;
	}

	/** An animal in the world becomes part of this herd, which must be loaded. */
	void join(Animal animal) {
		loaded.put(animal, newPlace(animal.getRandom()));
		HerdAnimal.setHerd(animal, this);
	}

	/** Takes in the other herd. Both must be loaded, or both not. */
	void merge(Herd other) {
		if (loaded != null) {
			for (Animal a : other.animals()) {
				other.loaded.remove(a);
				join(a);
			}
		} else {
			members.addAll(other.members);
			other.members.clear();
			writtenAt = -100;   // they stood in different places
		}
		copyMemory(other);
	}

	/** Half of the herd leaves it and becomes a herd of its own. */
	Herd split(ServerLevel level, Species species) {
		if (loaded != null) {
			// those who stand furthest to one side, so that nobody has to push through the others
			List<Animal> half = loaded.keySet().stream().sorted(Comparator.comparingDouble(Entity::getX)).limit(loaded.size() / 2).toList();
			half.forEach(this::release);
			Herd leaving = of(level, speciesId, species, half, restsUntil, false);
			leaving.copyMemory(this);
			return leaving;
		}
		List<Member> half = new ArrayList<>();
		for (int i = members.size() - 1; i > 0; i -= 2) half.add(members.remove(i));
		Herd leaving = new Herd(UUID.randomUUID(), speciesId, half, List.of(centre()), 0, Math.abs(progress - writtenAt) > 1 ? -100 : 0, restsUntil, false, thrives);
		leaving.copyMemory(this);
		return leaving;
	}

	/** Hunters got one while nobody was near. Returns whether it was a young one; those are the easiest. */
	boolean taken(RandomSource random) {
		List<Member> young = members.stream().filter(m -> m.age() < 0).toList();
		boolean calf = !young.isEmpty() && random.nextInt(2) == 0;
		members.remove(calf ? young.getFirst() : members.get(random.nextInt(members.size())));
		upset(false);
		return calf;
	}

	int adults() {
		return (int) (loaded != null ? loaded.keySet().stream().filter(a -> !a.isBaby()).count() : members.stream().filter(m -> m.age() >= 0).count());
	}

	/** A calf is born. */
	void calve(ServerLevel level) {
		if (loaded == null) {
			members.add(new Member(Optional.empty(), AgeableMob.BABY_START_AGE, members.getFirst().position(), 0));
			return;
		}
		List<Animal> adults = loaded.keySet().stream().filter(a -> !a.isBaby()).toList();
		Animal mother = adults.get(level.getRandom().nextInt(adults.size()));
		Animal father = adults.stream().filter(a -> a != mother).min(Comparator.comparingDouble(mother::distanceToSqr)).orElse(mother);
		if (!(mother.getBreedOffspring(level, father) instanceof Animal calf)) return;
		calf.setBaby(true);
		calf.snapTo(mother.getX(), mother.getY(), mother.getZ(), mother.getYRot(), 0);
		join(calf);
		level.addFreshEntity(calf);
		level.broadcastEntityEvent(mother, (byte) 18);
	}

	/** Every few seconds: is there a way out of here, and is this a good place to live? */
	private void look(ServerLevel level, Species species) {
		untilLook = 10;
		if (travelling()) {
			penned = false;
			return;
		}
		Point c = centre();
		List<Animal> middle = loaded.keySet().stream().filter(a -> a.onGround() || a.isInWater()).sorted(Comparator.comparingDouble(a -> position(a).distance(c))).limit(3).toList();
		for (Animal a : middle) {
			Room room = Room.around(level, a);
			long inside = loaded.keySet().stream().filter(room::contains).count();
			// one that sits in a hole says nothing about the rest
			if (!room.open() && inside * 2 < loaded.size()) continue;
			penned = !room.open();
			// stress passes by itself and is asked for separately
			thrives = EnumSet.of(Need.CALM).containsAll(Need.missing(level, a, species, room));
			return;
		}
	}

	/** Before the herd leaves: those behind a fence cannot come along. */
	void leavePennedBehind(ServerLevel level) {
		if (loaded == null) return;
		Room free = null;
		for (Animal a : List.copyOf(loaded.keySet())) {
			if (free != null && free.contains(a)) continue;
			Room room = Room.around(level, a);
			if (room.penned()) release(a);
			else if (room.open()) free = room;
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

	static boolean tryPlace(ServerLevel level, Animal animal, Vec3 at, float yaw) {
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

	private void stray(Animal animal) {
		release(animal);
		((HerdAnimal) animal).ecology$stray(animal.level().getGameTime() + Herds.DAY * TICKS / 2);
	}

	/** Animals a player has claimed, or that got cut off, must not vanish with the herd. */
	private void releaseStrays(double cutOff) {
		Point c = centre();
		for (Animal a : List.copyOf(loaded.keySet())) {
			if (HerdAnimal.claimed(a)) release(a);
			else if (position(a).distance(c) > cutOff) stray(a);
		}
	}

	// ---- walking ----

	/** The player this herd is following for their bait. */
	public @Nullable Player lure() {
		return lure;
	}

	/** One animal that notices bait brings the whole herd. It forgets its journey, and stays where it is led. */
	private void followBait(Species species, long now) {
		Player before = lure;
		lure = null;
		if (species.bait().isEmpty() || loaded.isEmpty()) return;
		double range = before == null ? Baits.NOTICE : Baits.LOSE;
		for (Animal a : loaded.keySet()) {
			lure = Baits.holder((ServerLevel) a.level(), a.position(), species.bait().get().value(), range);
			if (lure != null) break;
		}
		// not even good food brings them to someone they fear
		if (lure != null && fears(lure)) lure = null;
		if (lure == null) return;
		double x = 0, z = 0;
		for (Animal a : loaded.keySet()) {
			x += a.getX();
			z += a.getZ();
		}
		follow(new Route(List.of(new Point(x / loaded.size(), z / loaded.size()))));
		rest(now + Herds.DAY * 2);
		grazesAt = now + GRAZE_LONG;
	}

	private boolean walking() {
		return underway() && (shying || awake && (travel.walking(clock) || steep()));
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
		if (!underway() || surveyed >= route.length() || surveyed - lead > SURVEY_AHEAD) return;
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
		if (loaded.isEmpty() || !underway()) return;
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
		if (walking() && lead - middle < travel.length() + 6) lead = Math.min(lead + travel.walkSpeed() * (shying ? TROT : grazing ? 0.5 : 1), surveyed);
		if (lead >= route.length() && middle > route.length() - travel.length()) middle = route.length();
		progress = Math.max(progress, middle);
	}

	/**
	 * For an animal that found no way on. Now and then one is left behind and lives on as an ordinary animal. The others
	 * are set down back in their place in the herd, if nobody is close enough to see.
	 */
	private void lift(Animal animal, Place p) {
		if (p.stuck < STUCK * 4 && animal.level().getNearestPlayer(animal, 24) != null) return;
		// never out of a pen
		if (Room.around((ServerLevel) animal.level(), animal).penned()) {
			release(animal);
			return;
		}
		if (animal.getRandom().nextFloat() < LEFT_BEHIND) {
			leftBehind++;
			stray(animal);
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
		if (p == null || alarm != null) return false;
		// not all in one spot: those further back in the herd also stop further back
		if (lure != null) return animal.distanceTo(lure) > 3 + p.lag / 4;
		if (!underway()) return position(animal).distance(centre()) > travel.length();
		// while they graze on the way they wander to the sides too
		if (grazing && position(animal).distance(route.pointAt(p.at)) > travel.length()) return true;
		return behind(p) > travel.length() || walking() && behind(p) > 1.5;
	}

	private double next(Place p) {
		return underway() ? Math.min(p.at + 8, Math.max(lead - p.lag, 0)) : progress;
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
		return travel.walkSpeed() * (shying || p != null && behind(p) > travel.length() ? TROT * 1.15 : 1.15);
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

	// ---- for /ecology show ----

	HerdView.Entry view(ServerLevel level) {
		List<String> text = new ArrayList<>();
		text.add(size() + " " + speciesId.getPath());
		List<Vec3> way = new ArrayList<>();
		Point here = loaded != null && !loaded.isEmpty() ? Alarm.middle(List.copyOf(loaded.keySet())) : centre();
		int blocks = (int) Math.max(route.length() - progress, 0), color;
		if (alarm != null) {
			color = 0xFF4040;
			String hunter = alarm.hunter().getName().getString();
			text.add(alarm.ring() ? "in a ring against " + hunter : "running from " + hunter);
			if (alarm.goal() != null) way.addAll(List.of(seen(here), seen(alarm.goal())));
		} else if (lure != null) {
			color = 0xFFE040;
			text.add("following " + lure.getName().getString());
			way.addAll(List.of(seen(here), lure.position()));
		} else if (underway()) {
			color = shying ? 0xFFA030 : grazing ? 0x60E060 : 0x50A0FF;
			text.add((shying ? "walking away from someone, " : grazing ? "grazing, " : "travelling, ") + blocks + " blocks to go"
					+ (shying || awake ? "" : ", waits for daylight"));
			double step = Math.max(4, blocks / 64.0);
			for (double at = progress; at < route.length(); at += step) way.add(seen(route.pointAt(at)));
			way.add(seen(route.pointAt(route.length())));
		} else if (penned) {
			color = 0xC080FF;
			text.add("shut in");
		} else {
			color = 0xD0D0D0;
			text.add("resting" + (loaded == null || grazesAt <= now ? "" : ", grazes on in " + (grazesAt - now) + " s"));
		}
		if (!travelling() && !penned && alarm == null) text.add("looks for new land in " + days(restsUntil - now));
		if (upset()) text.add("stressed for " + days(upsetUntil - now));
		if (!thrives) text.add("something is missing here, no calves");
		for (Grudge g : grudges) {
			Player player = level.getServer().getPlayerList().getPlayer(g.player);
			String name = player == null ? "a player" : player.getName().getString();
			text.add(now < g.afraidUntil ? "fears " + name + " for " + days(g.afraidUntil - now) : "distrusts " + name + " for " + days(g.waryUntil - now));
		}
		Vec3 low = seen(here), high = low;
		List<Integer> ids = List.of();
		if (loaded != null && !loaded.isEmpty()) {
			var box = loaded.keySet().stream().map(Entity::getBoundingBox).reduce((a, b) -> a.minmax(b)).orElseThrow();
			low = box.getMinPosition();
			high = box.getMaxPosition();
			ids = loaded.keySet().stream().map(Entity::getId).toList();
		} else {
			text.add("not in the world now");
		}
		return new HerdView.Entry(text, color, ids, low, high, way,
				travelling() || alarm != null || penned ? Optional.empty() : Optional.ofNullable(pasture).map(this::seen), PASTURE);
	}

	static String days(long seconds) {
		return seconds <= 0 ? "a moment" : seconds < 120 ? seconds + " s" : seconds < Herds.DAY / 2 ? seconds / 60 + " min" : "%.1f days".formatted((double) seconds / Herds.DAY);
	}

	/** With the height of the ground, where that is known. */
	private Vec3 seen(Point p) {
		return new Vec3(p.x(), loaded != null && terrain.known(p) ? terrain.footing(p) : HerdView.NO_HEIGHT, p.z());
	}

	/** For tests: what it finds in eight directions when it looks for fresh ground. */
	public String surroundings(ServerLevel level) {
		if (loaded == null) return "not loaded";
		Point here = centre();
		StringBuilder text = new StringBuilder("awake %s, at %.0f %d %.0f, animals at %s;".formatted(awake, here.x(), terrain.footing(here), here.z(),
				loaded.keySet().stream().map(a -> a.getBlockX() + " " + a.getBlockY() + " " + a.getBlockZ() + (a.isInWater() ? " wet" : "")).toList()));
		for (int i = 0; i < 8; i++) {
			Point to = here.plus(Math.cos(i * Math.PI / 4) * 24, Math.sin(i * Math.PI / 4) * 24);
			Route way = terrain.plan(scout, here, to, true);
			text.append(" [height %d%s, way of %.0f ends %.0f short]".formatted(terrain.height(to), terrain.water(Mth.floor(to.x()), Mth.floor(to.z())) ? " water" : "",
					way.length(), way.pointAt(way.length()).distance(to)));
		}
		return text.toString();
	}

	/** For tests and commands. */
	public List<Animal> animals() {
		return loaded == null ? List.of() : List.copyOf(loaded.keySet());
	}
}
