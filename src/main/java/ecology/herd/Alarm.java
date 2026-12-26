package ecology.herd;

import ecology.core.Point;
import ecology.entity.HerdAnimal;
import ecology.entity.Stress;
import ecology.species.Species;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import org.jspecify.annotations.Nullable;

/**
 * A group of animals has noticed a hunter, or one of them was hurt. All of them run the same way, or stand in a ring
 * with the calves inside, if that is what the species does. A herd shares one alarm; animals without a herd share it
 * with those around them.
 */
public final class Alarm {
	/** Ticks until they calm down when nobody is after them any more. */
	private static final int CALM_AFTER = 160;
	private static final double AFTER_US = 24, AHEAD = 40, NEIGHBOURS = 16;
	/** Fewer adults than this cannot close a ring, and run. */
	private static final int RING = 4;
	private static final double SHOULDER = 2.3, BOLT = 24;

	private final ServerLevel level;
	private final Terrain terrain;
	private final List<Animal> members;
	private final boolean ring;
	private final double slowness;
	private LivingEntity hunter;
	private Point middle, goal;
	private long until, steered = -1;
	private Map<Animal, Point> places = Map.of();
	private int standing;
	private double radius;

	private Alarm(ServerLevel level, List<Animal> members, LivingEntity hunter, boolean defends, double notices) {
		slowness = Math.min(1, 4 / Math.max(notices, 1));
		this.level = level;
		this.members = members;
		this.hunter = hunter;
		terrain = new Terrain(level);
		ring = defends && members.stream().filter(a -> !a.isBaby()).count() >= RING;
		middle = middle(members);
		until = level.getGameTime() + CALM_AFTER;
	}

	/** Tells the group of this animal that the hunter is after them. */
	public static void raise(ServerLevel level, Animal animal, LivingEntity hunter) {
		Species species = Herds.speciesOf(level, animal).orElse(null);
		if (species == null || hunter.getType() == animal.getType()) return;
		Alarm now = of(animal);
		if (now != null) {
			now.hunter = hunter;
			now.until = level.getGameTime() + CALM_AFTER;
			return;
		}
		Herd herd = HerdAnimal.herdOf(animal);
		List<Animal> group = (herd != null ? herd.animals() : level.getEntitiesOfClass(Animal.class, animal.getBoundingBox().inflate(NEIGHBOURS),
				a -> a == animal || a.getType() == animal.getType() && HerdAnimal.herdOf(a) == null && Witness.sees(level, a, animal))).stream().filter(Entity::isAlive).toList();
		if (group.isEmpty()) return;
		Alarm alarm = new Alarm(level, group, hunter, species.standsGround(), species.notices());
		for (Animal a : group) ((HerdAnimal) a).ecology$setAlarm(alarm);
		if (herd != null) herd.alarm(alarm);
		else group.forEach(Stress::frightened);
	}

	/** What this animal is afraid of now, if anything. */
	public static @Nullable Alarm of(Animal animal) {
		Alarm alarm = ((HerdAnimal) animal).ecology$alarm();
		return alarm != null && alarm.active() ? alarm : null;
	}

	public boolean active() {
		return level.getGameTime() < until;
	}

	/** How long they take to react, compared to a sheep. */
	public double slowness() {
		return slowness;
	}

	public boolean ring() {
		return ring;
	}

	public LivingEntity hunter() {
		return hunter;
	}

	public boolean threatens(Mob mob) {
		return mob == hunter || mob.getTarget() instanceof Animal a && members.contains(a);
	}

	/** The animal in the middle rather than the average, so that one lost far away does not count. */
	static Point middle(List<Animal> animals) {
		double[] x = animals.stream().mapToDouble(Entity::getX).sorted().toArray(), z = animals.stream().mapToDouble(Entity::getZ).sorted().toArray();
		return new Point(x[x.length / 2], z[z.length / 2]);
	}

	/** Looks around once a second, whoever of the group asks first. */
	private void steer() {
		long now = level.getGameTime();
		if (steered >= 0 && now - steered < 20) return;
		steered = now;
		List<Animal> alive = members.stream().filter(Entity::isAlive).toList();
		if (alive.isEmpty()) return;
		middle = middle(alive);
		Point from = new Point(hunter.getX(), hunter.getZ());
		// a mob that is still after them keeps them going; a player only by hurting another one
		if (hunter instanceof Mob mob && mob.isAlive() && threatens(mob) && mob.getTarget() != null && from.distance(middle) < AFTER_US) until = now + CALM_AFTER;
		if (ring) {
			if (standing != alive.size()) form(alive);
			return;
		}
		if (goal != null) {
			double left = goal.distance(middle);
			double ahead = ((from.x() - middle.x()) * (goal.x() - middle.x()) + (from.z() - middle.z()) * (goal.z() - middle.z())) / Math.max(left, 1);
			boolean blocked = hunter.isAlive() && ahead > 3 && from.distance(middle) < 16;
			if (left > 14 && !blocked) return;
		}
		goal = away(from);
	}

	/** Straight away from the hunter, or as near to that as water and steep ground allow. */
	private Point away(Point from) {
		double back = Math.atan2(middle.z() - from.z(), middle.x() - from.x());
		int start = terrain.height(middle);
		double best = Double.MAX_VALUE, angle = back;
		for (int turn = -4; turn <= 4; turn++) {
			double a = back + turn * Math.PI / 6, cost = Math.abs(turn);
			int before = start;
			for (int step = 6; step <= AHEAD; step += 6) {
				Point p = middle.plus(Math.cos(a) * step, Math.sin(a) * step);
				if (!terrain.known(p)) {
					cost += 2;
					continue;
				}
				int y = terrain.height(p);
				if (terrain.water(Mth.floor(p.x()), Mth.floor(p.z()))) cost += 2;
				if (Math.abs(y - before) > 4) cost += 2;
				before = y;
			}
			if (cost < best) {
				best = cost;
				angle = a;
			}
		}
		return middle.plus(Math.cos(angle) * AHEAD, Math.sin(angle) * AHEAD);
	}

	private void form(List<Animal> alive) {
		standing = alive.size();
		Point c = middle;
		// each goes to the side it is on already
		List<Animal> adults = alive.stream().filter(a -> !a.isBaby())
				.sorted(Comparator.comparingDouble(a -> Math.atan2(a.getZ() - c.z(), a.getX() - c.x()))).toList();
		radius = Math.max(2.2, adults.size() * SHOULDER / (2 * Math.PI));
		places = new HashMap<>();
		for (Animal a : alive) places.put(a, c);
		for (int i = 0; i < adults.size(); i++) {
			double angle = -Math.PI + 2 * Math.PI * (i + 0.5) / adults.size();
			places.put(adults.get(i), c.plus(Math.cos(angle) * radius, Math.sin(angle) * radius));
		}
	}

	/** Where this animal should be: its place in the ring, or some way further along the flight. */
	public Point target(Animal animal) {
		steer();
		Point here = new Point(animal.getX(), animal.getZ());
		if (ring) return places.getOrDefault(animal, middle);
		if (goal == null) return here;
		// side by side rather than all to one spot
		int side = Math.floorMod(animal.getId(), 9) - 4;
		double dx = goal.x() - middle.x(), dz = goal.z() - middle.z(), length = Math.max(Math.hypot(dx, dz), 1);
		Point to = goal.plus(-dz / length * side, dx / length * side);
		double far = here.distance(to);
		return far < 12 ? to : here.lerp(to, 12 / far);
	}

	/** Where they are running to; nowhere if they stand their ground. */
	@Nullable Point goal() {
		return goal;
	}

	/** One of them, most likely a young one, loses its nerve and runs out of the ring. */
	void bolt() {
		steer();
		members.stream().filter(a -> a.isAlive() && !outside(a)).min(Comparator.comparingDouble(a -> (a.isBaby() ? 0 : 1) + a.getRandom().nextDouble() * 1.5)).ifPresent(a -> {
			double angle = a.getRandom().nextDouble() * 2 * Math.PI;
			places.put(a, middle.plus(Math.cos(angle) * BOLT, Math.sin(angle) * BOLT));
		});
	}

	/** Not in the ring yet, or out of it. */
	boolean outside(Animal animal) {
		steer();
		double far = new Point(animal.getX(), animal.getZ()).distance(middle);
		return far > radius + 5;
	}

	public Point middle() {
		return middle;
	}

	/** Height to walk to: the ground there, unless the animal is under a roof. */
	public double height(Point p, Animal animal) {
		int ground = terrain.known(p) ? terrain.height(p) : animal.getBlockY();
		return Math.abs(ground - animal.getY()) > 8 ? animal.getY() : ground;
	}
}
