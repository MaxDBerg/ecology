package ecology.herd;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import ecology.Ecology;
import ecology.core.Point;
import ecology.core.Route;
import ecology.entity.HerdAnimal;
import ecology.species.Predator;
import ecology.species.Predator.Prey;
import ecology.species.Species;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Hunters that live together. Like a herd it is a record that lives on while nobody is near, and becomes real animals
 * near a player. All of them share one stomach: what one kills feeds the pack.
 */
public final class Pack {
	private static final int DAY = Herds.DAY;
	/** Days of food a good meal gives. Below HUNGRY they hunt, below STARVING they try what is too big for them, and from DYING one dies every other day. */
	private static final double FULL = 4, HUNGRY = 1, STARVING = -1.5, DYING = -3, DEATH_GIVES = 1;
	/** Days without a kill after which they look for prey in other land. */
	private static final double MOVES_ON = -0.5;
	/** Hungry packs live off small animals, so hunger grows more slowly. */
	private static final double SMALL_PREY = 0.5;
	/** Blocks at which they can find a herd, and how likely in one look. They look every LOOK seconds. */
	private static final double SENSE = 80, NOTICE = 0.25;
	private static final int LOOK = 10;
	/** How far from home they roam when full and search when hungry. */
	private static final double ROAM = 60, SEARCH = 100, SEARCH_FAR = 280;
	/** Smaller herds are left alone unless they starve. */
	private static final int TOO_FEW = 4;
	/** A chase starts this far from the nearest animal, once most have come up. */
	private static final double RUSH = 18, TOGETHER = 14;
	private static final int WAIT = 20, CHASE = 25, HARASS = 24, LONGEST = 80, EATING = 60;
	/** Chance in a second that one runs out of a ring they go round. */
	private static final double NERVE = 0.035;
	private static final double ESCAPED = 40, CIRCLE = 10;
	/** Seconds of rest after a hunt that failed. */
	private static final int CATCH_BREATH = 90;
	/** Not the same herd again for so long after failing. */
	private static final int LEAVE_ALONE = DAY / 4;
	private static final int STUCK = 30;
	/** Fed, their wounds heal by one every so many seconds. */
	private static final int HEAL = 40;
	private static final double SEGMENT = 48;

	private static final Codec<Point> POINT_CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.DOUBLE.fieldOf("x").forGetter(Point::x),
			Codec.DOUBLE.fieldOf("z").forGetter(Point::z)
	).apply(i, Point::new));

	static final Codec<Pack> CODEC = RecordCodecBuilder.create(i -> i.group(
			UUIDUtil.CODEC.fieldOf("id").forGetter(p -> p.id),
			Identifier.CODEC.fieldOf("predator").forGetter(p -> p.predatorId),
			Member.CODEC.listOf().fieldOf("members").forGetter(Pack::members),
			POINT_CODEC.fieldOf("at").forGetter(p -> p.at),
			POINT_CODEC.fieldOf("home").forGetter(p -> p.home),
			Codec.DOUBLE.fieldOf("food").forGetter(p -> p.food)
	).apply(i, Pack::new));

	public enum State {
		RESTING, SEARCHING, STALKING, CHASING, CIRCLING, EATING
	}

	private final UUID id;
	private final Identifier predatorId;
	private final List<Member> members;
	private Point at, home;
	private double food;
	private State state = State.RESTING;

	/** Where it is going, over land that is only known by its biomes. */
	private @Nullable Route way;
	private double along;
	/** The next stretch of that over real ground, while loaded. */
	private @Nullable Route stretch;
	private double front;
	private int stuck;
	private Point stoodAt = new Point(0, 0);

	/** The herd it is after, or one of a group without a herd. */
	private @Nullable Herd quarry;
	private @Nullable Animal loose;
	private @Nullable Animal target;
	private int waited, chased, hunted;
	/** Middle of the herd they are chasing or going round. */
	private Point circle = new Point(0, 0);
	private @Nullable UUID leftAlone;
	private long leftAloneUntil, busyUntil;
	private @Nullable Point meal;

	private @Nullable List<Animal> loaded;
	/** Where they stood when they were written down; still good if the pack has not moved since. */
	private @Nullable Point writtenAt;
	private Animal scout;
	private Terrain terrain;
	private int asleep;
	private long now;
	/** For tests. */
	public int hunts, kills;

	private Pack(UUID id, Identifier predatorId, List<Member> members, Point at, Point home, double food) {
		this.id = id;
		this.predatorId = predatorId;
		this.members = new ArrayList<>(members);
		this.at = at;
		this.home = home;
		this.food = food;
		writtenAt = at;
	}

	static Pack create(Identifier predator, int grown, int pups, Point at, double food) {
		List<Member> members = new ArrayList<>();
		for (int i = 0; i < grown + pups; i++) members.add(new Member(Optional.empty(), i < grown ? 0 : AgeableMob.BABY_START_AGE, Vec3.ZERO, 0));
		Pack pack = new Pack(UUID.randomUUID(), predator, members, at, at, food);
		pack.writtenAt = null;
		return pack;
	}

	/** Makes a pack of animals that are already in the world. */
	static Pack of(ServerLevel level, Identifier id, Predator predator, Animal first) {
		Point here = position(first);
		Pack pack = new Pack(UUID.randomUUID(), id, List.of(), here, here, 1 + level.getRandom().nextDouble() * 2);
		pack.wake(level, predator, new ArrayList<>());
		pack.join(first);
		return pack;
	}

	public Identifier predatorId() {
		return predatorId;
	}

	public boolean isLoaded() {
		return loaded != null;
	}

	public int size() {
		return loaded != null ? loaded.size() : members.size();
	}

	public Point at() {
		return at;
	}

	public Point home() {
		return home;
	}

	public State state() {
		return state;
	}

	public double food() {
		return food;
	}

	/** For tests and commands. */
	public void food(double days) {
		food = days;
		busyUntil = 0;
	}

	public boolean hungry() {
		return food < HUNGRY;
	}

	public boolean starving() {
		return food < STARVING;
	}

	/** What it is after right now. */
	public @Nullable Animal target() {
		return target;
	}

	public List<Animal> animals() {
		return loaded == null ? List.of() : List.copyOf(loaded);
	}

	private int grown() {
		return (int) (loaded != null ? loaded.stream().filter(a -> !a.isBaby()).count() : members.stream().filter(m -> m.age() >= 0).count());
	}

	private List<Member> members() {
		if (loaded != null) write();
		return members;
	}

	void join(Animal animal) {
		loaded.add(animal);
		((HerdAnimal) animal).ecology$setPack(this);
	}

	/** Called when one of them dies or is otherwise taken out of the world. */
	public void lost(Animal animal) {
		if (loaded != null) loaded.remove(animal);
	}

	private void release(Animal animal) {
		loaded.remove(animal);
		((HerdAnimal) animal).ecology$setPack(null);
		hold(animal, 1);
	}

	/** Too few to live alone: they look for this pack, and are part of it once they meet. Returns whether that happened. */
	boolean joins(Pack friends) {
		home = friends.home;
		if (at.distance(friends.at) > ROAM || isLoaded() != friends.isLoaded()) return false;
		if (loaded != null) {
			for (Animal a : List.copyOf(loaded)) {
				release(a);
				friends.join(a);
			}
		} else {
			friends.members.addAll(members);
			friends.writtenAt = null;
			members.clear();
		}
		return true;
	}

	/** One second passes. Returns false when the pack is gone. */
	boolean tick(ServerLevel level, Predator predator, Packs packs, long now, double playerDistance, double loadAt) {
		this.now = now;
		live(level, predator);
		if (size() == 0) return false;
		if (loaded == null) {
			members.replaceAll(m -> m.older(Herd.TICKS));
			decide(level, predator, packs);
			if (way != null) {
				along = Math.min(along + predator.walkSpeed(), way.length());
				at = way.pointAt(along);
				if (along >= way.length()) way = null;
			}
			if (playerDistance <= loadAt) load(level, predator);
			return true;
		}
		for (Animal a : List.copyOf(loaded)) if (Packs.claimed(a)) release(a);
		if (loaded.isEmpty()) return false;
		at = Alarm.middle(loaded);
		boolean here = level.isPositionEntityTicking(BlockPos.containing(at.x(), level.getSeaLevel(), at.z()));
		asleep = here ? 0 : asleep + 1;
		if (playerDistance > loadAt + 14 || asleep >= 3) {
			stopHunting();
			unload();
			return true;
		}
		if (here) {
			decide(level, predator, packs);
			walk(level, predator);
		}
		return true;
	}

	private void live(ServerLevel level, Predator predator) {
		food -= (food > 0 ? 1 : SMALL_PREY) / DAY;
		if (!hungry() && loaded != null && now % HEAL == 0) loaded.forEach(a -> a.heal(1));
		RandomSource random = level.getRandom();
		if (food < DYING) {
			food += DEATH_GIVES;
			if (loaded != null) {
				Animal weakest = loaded.stream().min(Comparator.comparingDouble(Animal::getHealth)).orElse(null);
				if (weakest != null) weakest.hurtServer(level, level.damageSources().starve(), 1000);
			} else {
				members.remove(random.nextInt(members.size()));
			}
			return;
		}
		if (food > FULL / 2 && size() < predator.size().largest() && random.nextDouble() < predator.size().pupsPerDay() / DAY && grown() >= 2) birth(level);
	}

	private void birth(ServerLevel level) {
		if (loaded == null) {
			members.add(new Member(Optional.empty(), AgeableMob.BABY_START_AGE, members.getFirst().position(), 0));
			return;
		}
		List<Animal> grown = loaded.stream().filter(a -> !a.isBaby()).toList();
		Animal mother = grown.getFirst();
		if (!(mother.getBreedOffspring(level, grown.get(1)) instanceof Animal pup)) return;
		pup.setBaby(true);
		pup.snapTo(mother.getX(), mother.getY(), mother.getZ(), mother.getYRot(), 0);
		join(pup);
		level.addFreshEntity(pup);
	}

	/** Some leave to live elsewhere. */
	Pack split(ServerLevel level, Predator predator, Point newHome) {
		int leave = predator.size().smallest();
		Pack young;
		if (loaded != null) {
			List<Animal> going = loaded.stream().filter(a -> !a.isBaby()).limit(leave).toList();
			going.forEach(this::release);
			young = of(level, predatorId, predator, going.getFirst());
			going.stream().skip(1).forEach(young::join);
		} else {
			List<Member> going = new ArrayList<>(members.stream().filter(m -> m.age() >= 0).limit(leave).toList());
			members.removeAll(going);
			young = new Pack(UUID.randomUUID(), predatorId, going, at, at, food);
			young.writtenAt = null;
		}
		young.food = food;
		young.home = newHome;
		return young;
	}

	// ---- what it does ----

	private void decide(ServerLevel level, Predator predator, Packs packs) {
		RandomSource random = level.getRandom();
		if (state == State.EATING || now < busyUntil) {
			if (now < busyUntil) return;
			meal = null;
			state = State.RESTING;
		}
		if (state == State.CHASING || state == State.CIRCLING) {
			chase(level, predator);
			return;
		}
		if (!hungry()) {
			state = State.RESTING;
			quarry = null;
			loose = null;
			if (way == null && (at.distance(home) > ROAM || random.nextInt(DAY / 4) == 0)) go(level, predator, around(level, predator, home, 0, ROAM));
			return;
		}
		if (state == State.RESTING) state = State.SEARCHING;
		if (state == State.SEARCHING) {
			if ((now + id.hashCode()) % LOOK == 0) look(level, predator);
			if (state == State.SEARCHING && way == null) {
				// nothing here for days: other land may be better
				if (food < MOVES_ON && random.nextInt(4) == 0) {
					Point other = around(level, predator, at, SEARCH_FAR, SEARCH_FAR * 2.2);
					if (other != null && packs.free(other, this, predator.size().territory() / 2.0)) home = other;
				}
				// first close by, then further and further
				go(level, predator, around(level, predator, home, 0, Math.min(SEARCH + (HUNGRY - food) * SEARCH, SEARCH_FAR)));
			}
		}
		if (state == State.STALKING) stalk(level, predator);
	}

	private boolean dares(Prey prey) {
		return grown() >= prey.hunters() || starving() && grown() > 0;
	}

	/** Is there prey about? They do not find every herd at once. */
	private void look(ServerLevel level, Predator predator) {
		RandomSource random = level.getRandom();
		if (random.nextDouble() >= NOTICE) return;
		if (loaded != null) {
			// animals without a herd, those of people too, unless there is a fence around them
			loose = level.getEntitiesOfClass(Animal.class, new AABB(BlockPos.containing(at.x(), loaded.getFirst().getY(), at.z())).inflate(32, 12, 32), a -> {
				if (!a.isAlive() || HerdAnimal.herdOf(a) != null || a.isPassenger()) return false;
				Prey prey = prey(level, predator, a);
				return prey != null && dares(prey);
			}).stream().min(Comparator.comparingDouble(a -> position(a).distance(at))).filter(a -> Room.around(level, a).open()).orElse(null);
			if (loose != null) {
				hunt();
				return;
			}
		}
		Herd best = null;
		double nearest = SENSE;
		for (Herd herd : Herds.of(level).all()) {
			double far = herd.centre().distance(at);
			if (far >= nearest || herd.penned() || herd.size() < (starving() ? 1 : TOO_FEW)) continue;
			if (herd.id().equals(leftAlone) && now < leftAloneUntil) continue;
			Prey prey = predator.prey().get(herd.speciesId());
			if (prey == null || !dares(prey)) continue;
			best = herd;
			nearest = far;
		}
		if (best == null) return;
		quarry = best;
		hunt();
	}

	private void hunt() {
		state = State.STALKING;
		way = null;
		waited = 0;
	}

	private static @Nullable Prey prey(ServerLevel level, Predator predator, Animal animal) {
		return Herds.speciesOf(level, animal).map(s -> level.registryAccess().lookupOrThrow(Species.REGISTRY).getKey(s)).map(predator.prey()::get).orElse(null);
	}

	private void stopHunting() {
		if (loaded != null) {
			for (Animal a : loaded) {
				if (a.getTarget() != null && a.getTarget() == target) a.setTarget(null);
				hold(a, 1);
			}
		}
		quarry = null;
		loose = null;
		target = null;
		way = null;
		stretch = null;
		if (state != State.EATING) state = State.RESTING;
	}

	private void giveUp() {
		if (quarry != null) {
			leftAlone = quarry.id();
			leftAloneUntil = now + LEAVE_ALONE;
		}
		stopHunting();
		busyUntil = now + CATCH_BREATH;
	}

	private List<Animal> quarryAnimals(ServerLevel level) {
		if (loose != null) {
			return level.getEntitiesOfClass(Animal.class, loose.getBoundingBox().inflate(16), a -> a.isAlive() && a.getType() == loose.getType() && HerdAnimal.herdOf(a) == null);
		}
		return quarry == null ? List.of() : quarry.animals().stream().filter(Entity::isAlive).toList();
	}

	private void stalk(ServerLevel level, Predator predator) {
		if (loose != null ? !loose.isAlive() : quarry == null || quarry.size() == 0 || quarry.penned()) {
			stopHunting();
			return;
		}
		Point there = loose != null ? position(loose) : quarry.centre();
		if (there.distance(at) > SENSE * 2) {
			giveUp();
			return;
		}
		if (loaded == null) {
			if (there.distance(at) > 8) {
				if (way == null || way.pointAt(way.length()).distance(there) > 8) go(level, predator, there);
			} else if (!quarry.isLoaded()) {
				strike(level, predator);
			}
			return;
		}
		if (loose == null && !quarry.isLoaded() && there.distance(at) < RUSH) {
			// at the edge of what is loaded: the herd is still only a record
			strike(level, predator);
			return;
		}
		List<Animal> animals = quarryAnimals(level);
		double nearest = animals.stream().mapToDouble(a -> position(a).distance(at)).min().orElse(Double.MAX_VALUE);
		if (nearest > RUSH) {
			if (way == null || way.pointAt(way.length()).distance(there) > 12) go(level, predator, there);
			return;
		}
		// the last steps together
		way = null;
		stretch = null;
		long close = loaded.stream().filter(a -> position(a).distance(at) < TOGETHER).count();
		if (close * 3 < loaded.size() * 2 && ++waited < WAIT) return;
		state = State.CHASING;
		hunts++;
		chased = hunted = 0;
		target = null;
		chase(level, predator);
	}

	/** A hunt nobody sees. */
	private void strike(ServerLevel level, Predator predator) {
		Prey prey = predator.prey().get(quarry.speciesId());
		double strength = Math.min(1, (double) grown() / prey.hunters());
		hunts++;
		if (level.getRandom().nextDouble() < prey.success() * strength * strength) {
			Member victim = quarry.taken(level.getRandom());
			boolean young = victim.age() < 0;
			Carcasses.of(level).leave(level, Herds.species(level, quarry.speciesId()).entity(), victim, quarry.centre());
			kills++;
			eat(prey.feeds() * (young ? 0.5 : 1));
			busyUntil = now + EATING;
			stopHunting();
		} else {
			giveUp();
		}
	}

	private void eat(double feeds) {
		food = Math.min(FULL, Math.max(food, 0) + FULL * feeds / Math.max(size(), 1));
	}

	/** One of the pack killed something. */
	public void killed(ServerLevel level, Animal victim) {
		Predator predator = Packs.predator(level, predatorId);
		if (predator == null) return;
		Prey prey = prey(level, predator, victim);
		if (prey == null) {
			if (victim.getType().builtInRegistryHolder().is(predator.smallPrey())) eat(0.5);
			return;
		}
		kills++;
		eat(prey.feeds() * (victim.isBaby() ? 0.5 : 1));
		state = State.EATING;
		stopHunting();
		for (Animal a : loaded) if (a.getTarget() instanceof Animal) a.setTarget(null);
		meal = position(victim);
		busyUntil = now + EATING;
		Carcasses.of(level).leave(level, victim);
	}

	/** Somebody takes from a carcass. If it is the one they eat from, they do not allow that. */
	public void defend(Entity carcass, LivingEntity thief, double range) {
		if (loaded == null || meal == null || meal.distance(position(carcass)) > 6) return;
		for (Animal a : loaded) if (!a.isBaby() && a.distanceTo(carcass) < range) a.setLastHurtByMob(thief);
	}

	/** Whether one of them may attack this animal now. */
	public boolean allows(Animal prey) {
		return prey == target || !(prey.level() instanceof ServerLevel level) || Herds.speciesOf(level, prey).isEmpty();
	}

	/** Whether this one may go after a small animal by itself. */
	public boolean snacks(ServerLevel level, Animal prey) {
		Predator predator = Packs.predator(level, predatorId);
		return predator != null && hungry() && state == State.SEARCHING && prey.getType().builtInRegistryHolder().is(predator.smallPrey());
	}

	private void chase(ServerLevel level, Predator predator) {
		List<Animal> animals = quarryAnimals(level);
		if (animals.isEmpty() || ++chased > CHASE * (starving() ? 2 : 1) || ++hunted > LONGEST) {
			giveUp();
			return;
		}
		Point middle = Alarm.middle(animals);
		Alarm alarm = animals.stream().map(Alarm::of).filter(a -> a != null).findFirst().orElse(null);
		boolean ring = alarm != null && alarm.ring();
		List<Animal> open = ring && !starving() ? animals.stream().filter(a -> alarm.outside(a)).toList() : animals;
		if (ring && loaded.stream().filter(this::staysBack).count() * 2 > loaded.size()) {
			giveUp();
			return;
		}
		if (open.isEmpty()) {
			// a closed ring: go round it and wait for one to lose its nerve
			for (Animal a : loaded) if (a.getTarget() == target) a.setTarget(null);
			target = null;
			state = State.CIRCLING;
			circle = middle;
			// they stay on their guard as long as somebody goes round them
			Alarm.raise(level, animals.getFirst(), loaded.getFirst());
			if (chased > HARASS) giveUp();
			else if (level.getRandom().nextDouble() < NERVE * strength(level, predator, animals.getFirst())) alarm.bolt();
			return;
		}
		circle = middle;
		// one came out of the ring: there is time to run it down
		if (state == State.CIRCLING) chased = Math.min(chased, CHASE / 3);
		state = State.CHASING;
		if (target == null || !open.contains(target) || worth(target, middle) > open.stream().mapToDouble(a -> worth(a, middle)).min().orElseThrow() + 8) {
			target = open.stream().min(Comparator.comparingDouble(a -> worth(a, middle))).orElseThrow();
		}
		if (position(target).distance(at) > ESCAPED) {
			giveUp();
			return;
		}
		Prey prey = prey(level, predator, target);
		long near = loaded.stream().filter(a -> !a.isBaby() && a.distanceTo(target) < 10).count();
		double strength = prey == null ? 1 : Math.clamp((double) near / prey.hunters(), 1.0 / prey.hunters(), 1.0);
		for (Animal a : loaded) {
			if (a.isBaby()) continue;
			// badly hurt: it stays back
			if (staysBack(a)) {
				if (a.getTarget() == target) a.setTarget(null);
				continue;
			}
			hold(a, strength);
			if (a.getTarget() != target) a.setTarget(target);
		}
	}

	/** Badly hurt, and not desperate. */
	private boolean staysBack(Animal a) {
		return a.getHealth() < a.getMaxHealth() * 0.65 && !starving();
	}

	/** The lower, the better to catch: near, young, wounded, away from the others. */
	private double worth(Animal prey, Point middle) {
		return position(prey).distance(at) - (prey.isBaby() ? 8 : 0) - 10 * (1 - prey.getHealth() / prey.getMaxHealth()) - Math.min(position(prey).distance(middle) / 2, 8);
	}

	private double strength(ServerLevel level, Predator predator, Animal animal) {
		Prey prey = prey(level, predator, animal);
		return prey == null ? 1 : Math.min(2, (double) grown() / prey.hunters());
	}

	/** Alone against something large, a bite does little. */
	private static void hold(Animal animal, double strength) {
		AttributeInstance bite = animal.getAttribute(Attributes.ATTACK_DAMAGE);
		if (bite == null) return;
		bite.removeModifier(Ecology.id("pack"));
		if (strength < 1) bite.addTransientModifier(new AttributeModifier(Ecology.id("pack"), strength - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
	}

	// ---- on the move ----

	/** A place on land at this distance, if a few tries find one. */
	private static @Nullable Point around(ServerLevel level, Predator predator, Point middle, double least, double most) {
		RandomSource random = level.getRandom();
		for (int tries = 0; tries < 6; tries++) {
			double angle = random.nextDouble() * 2 * Math.PI, far = Math.max(least, Math.sqrt(random.nextDouble()) * most);
			Point p = middle.plus(Math.cos(angle) * far, Math.sin(angle) * far);
			if (!Life.biome(level, p).is(predator.avoids())) return p;
		}
		return null;
	}

	private void go(ServerLevel level, Predator predator, @Nullable Point to) {
		if (to == null) return;
		way = at.distance(to) < 64 ? new Route(List.of(at, to)) : Herds.plan(level, at, to, predator::cost, p -> false);
		along = 0;
		stretch = null;
	}

	/** Loaded: keeps a point some way ahead that the others walk to. */
	private void walk(ServerLevel level, Predator predator) {
		if (state == State.CHASING || state == State.CIRCLING || meal != null) return;
		if (way == null) {
			stretch = null;
			return;
		}
		along = way.nearest(at, along, along + SEGMENT * 1.5);
		if (along > way.length() - 6) {
			way = null;
			stretch = null;
			return;
		}
		if (at.distance(stoodAt) > 4) {
			stoodAt = at;
			stuck = 0;
		} else if (++stuck > STUCK) {
			// no way through here
			stuck = 0;
			if (state == State.STALKING) giveUp();
			way = null;
			stretch = null;
			return;
		}
		if (stretch == null || stretch.nearest(at, 0, stretch.length()) > stretch.length() - 10) {
			double to = Math.min(along + SEGMENT, way.length());
			while (to > along + 12 && !terrain.known(way.pointAt(to))) to -= 8;
			if (!terrain.known(way.pointAt(to))) return;
			stretch = terrain.plan(scout, at, way.pointAt(to), false);
		}
		front = Math.min(stretch.nearest(at, 0, stretch.length()) + 10, stretch.length());
	}

	/** Where this one should go now, or nothing if it can do as it likes. */
	public @Nullable Vec3 place(Animal animal) {
		if (loaded == null) return null;
		int number = Math.max(loaded.indexOf(animal), 0);
		Point here = position(animal);
		if (state == State.CIRCLING || state == State.CHASING && staysBack(animal)) {
			double now = Math.atan2(here.z() - circle.z(), here.x() - circle.x()), wanted = 2 * Math.PI * number / loaded.size() + animal.level().getGameTime() / 60.0;
			// round the herd, never through the middle of it
			double angle = now + Math.clamp(Math.IEEEremainder(wanted - now, 2 * Math.PI), -0.7, 0.7);
			return onGround(circle.plus(Math.cos(angle) * CIRCLE, Math.sin(angle) * CIRCLE), animal);
		}
		if (meal != null) return here.distance(meal) > 2.5 ? onGround(meal, animal) : null;
		if (stretch != null) {
			Point trail = stretch.pointAt(front), beside = trail.plus((number % 3 - 1) * 2, (number / 3 % 3 - 1) * 2);
			Point to = terrain.sameGround(trail, beside) ? beside : trail;
			return new Vec3(to.x(), terrain.footing(trail), to.z());
		}
		return here.distance(at) > 9 ? onGround(at, animal) : null;
	}

	private Vec3 onGround(Point p, Animal animal) {
		int ground = terrain.known(p) ? terrain.height(p) : animal.getBlockY();
		return new Vec3(p.x(), Math.abs(ground - animal.getY()) > 12 ? animal.getY() : ground, p.z());
	}

	/** Part of its full speed. */
	public double pace(Animal animal) {
		return state == State.CIRCLING ? 0.8 : position(animal).distance(at) > 16 ? 1 : state == State.STALKING ? 0.75 : 0.7;
	}

	// ---- between the two forms ----

	private void load(ServerLevel level, Predator predator) {
		for (int dx = -8; dx <= 8; dx += 16) {
			for (int dz = -8; dz <= 8; dz += 16) {
				if (!level.isPositionEntityTicking(BlockPos.containing(at.x() + dx, level.getSeaLevel(), at.z() + dz))) return;
			}
		}
		boolean stayed = writtenAt != null && writtenAt.distance(at) < 1;
		List<Animal> animals = new ArrayList<>();
		for (Member m : members) {
			if (!(predator.entity().create(level, EntitySpawnReason.LOAD) instanceof Animal animal)) {
				Ecology.LOGGER.error("Predator {} uses {}, which cannot live in a pack", predatorId, predator.entity());
				return;
			}
			m.data().ifPresent(data -> animal.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data)));
			animal.resetFallDistance();
			if (!stayed || !Herd.tryPlace(level, animal, m.position(), m.yaw())) place(level, animal);
			if (m.data().isEmpty()) {
				animal.finalizeSpawn(level, level.getCurrentDifficultyAt(animal.blockPosition()), EntitySpawnReason.NATURAL, null);
				animal.setHealth(animal.getMaxHealth());
			}
			animal.setAge(m.age());
			animals.add(animal);
		}
		wake(level, predator, new ArrayList<>());
		for (Animal animal : animals) {
			join(animal);
			if (!level.addFreshEntity(animal)) Ecology.LOGGER.warn("Pack {} could not place an animal", id);
		}
	}

	private void place(ServerLevel level, Animal animal) {
		RandomSource random = level.getRandom();
		for (int i = 0; i < 60; i++) {
			double reach = 2 + i * 0.3, x = at.x() + (random.nextDouble() * 2 - 1) * reach, z = at.z() + (random.nextDouble() * 2 - 1) * reach;
			int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
			boolean dry = level.getFluidState(BlockPos.containing(x, y - 1, z)).isEmpty();
			if ((dry || i > 40) && Herd.tryPlace(level, animal, new Vec3(x, y, z), random.nextFloat() * 360)) return;
		}
	}

	private void wake(ServerLevel level, Predator predator, List<Animal> animals) {
		terrain = new Terrain(level);
		if (predator.entity().create(level, EntitySpawnReason.LOAD) instanceof Animal animal) scout = animal;
		loaded = animals;
		stretch = null;
		asleep = stuck = 0;
	}

	private void write() {
		members.clear();
		for (Animal a : loaded) {
			TagValueOutput data = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, a.registryAccess());
			a.saveWithoutId(data);
			members.add(new Member(Optional.of(data.buildResult()), a.getAge(), a.position(), a.getYRot()));
		}
		writtenAt = at;
	}

	private void unload() {
		write();
		List<Animal> animals = List.copyOf(loaded);
		loaded = null;
		meal = null;
		for (Animal a : animals) {
			((HerdAnimal) a).ecology$setPack(null);
			a.discard();
		}
	}

	private static Point position(Entity e) {
		return new Point(e.getX(), e.getZ());
	}

	// ---- for /ecology show ----

	public String doing() {
		String what = quarry != null ? quarry.speciesId().getPath() : loose != null ? loose.getName().getString() : "";
		return switch (state) {
			case RESTING -> now < busyUntil && hungry() ? "catching their breath" : "resting";
			case SEARCHING -> "searching for prey";
			case STALKING -> "after a herd of " + what;
			case CHASING -> "chasing a " + what;
			case CIRCLING -> "waiting around a ring of " + what;
			case EATING -> "eating";
		};
	}

	public String hunger() {
		return starving() ? "starving" : hungry() ? "hungry" : "full, hunts again in " + Herd.days((long) ((food - HUNGRY) * DAY));
	}

	HerdView.Entry view() {
		Point to = target != null ? position(target) : way != null ? way.pointAt(way.length()) : null;
		Vec3 low = seen(at), high = low;
		List<Integer> ids = List.of();
		List<String> text = new ArrayList<>(List.of(size() + " " + predatorId.getPath(), doing(), hunger()));
		if (loaded != null && !loaded.isEmpty()) {
			AABB box = loaded.stream().map(Entity::getBoundingBox).reduce(AABB::minmax).orElseThrow();
			low = box.getMinPosition();
			high = box.getMaxPosition();
			ids = loaded.stream().map(Entity::getId).toList();
		} else {
			text.add("not in the world now");
		}
		List<Vec3> line = new ArrayList<>();
		if (target == null && way != null) for (double p = along; p < way.length(); p += Math.max(8, way.length() / 40)) line.add(seen(way.pointAt(p)));
		else if (to != null) line.add(seen(at));
		if (to != null) line.add(seen(to));
		return new HerdView.Entry(text, 0xFF60D0, ids, low, high, line, Optional.empty(), 1);
	}

	private Vec3 seen(Point p) {
		return new Vec3(p.x(), loaded != null && terrain.known(p) ? terrain.height(p) : HerdView.NO_HEIGHT, p.z());
	}
}
