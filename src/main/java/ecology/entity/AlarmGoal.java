package ecology.entity;

import ecology.core.Point;
import ecology.herd.Alarm;
import java.util.EnumSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Runs with the others from a hunter, or takes its place in the ring and butts whoever comes too close. */
public class AlarmGoal extends Goal {
	/** Part of the speed that wounds can take away. */
	private static final double WOUNDED = 0.2;
	private static final int RAM_EVERY = 30, SLOWEST = 30;
	private static final float RAM = 3;

	private final Animal animal;
	/** Speed attribute and modifier together. */
	private final double run;
	private int repath, ram, startled;
	private Vec3 before = Vec3.ZERO;

	public AlarmGoal(Animal animal, double run) {
		this.run = run;
		this.animal = animal;
		setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
	}

	@Override
	public boolean canUse() {
		// one that burns looks for water, as always
		return Alarm.of(animal) != null && !animal.isOnFire() && !animal.isLeashed() && !animal.isPassenger() && !animal.isVehicle();
	}

	@Override
	public void start() {
		repath = 0;
		// not all look up at the same moment, so the slowest may be caught
		Alarm alarm = Alarm.of(animal);
		startled = animal.getRandom().nextInt(Math.max(1, (int) (SLOWEST * (alarm == null ? 1 : alarm.slowness()))));
		before = Vec3.ZERO;
	}

	@Override
	public void stop() {
		animal.getNavigation().stop();
	}

	@Override
	public boolean requiresUpdateEveryTick() {
		return true;
	}

	@Override
	public void tick() {
		Alarm alarm = Alarm.of(animal);
		if (alarm == null || --startled > 0) return;
		// a horse that eats or rears does not move
		if (animal instanceof AbstractHorse horse && (horse.isEating() || horse.isStanding())) {
			horse.setEating(false);
			horse.clearStanding();
		}
		if (alarm.ring()) stand(alarm);
		else if (--repath <= 0 || animal.getNavigation().isDone() && repath < 30) run(alarm);
	}

	private void run(Alarm alarm) {
		repath = 40;
		Point to = alarm.target(animal);
		boolean stuck = animal.position().distanceTo(before) < 1;
		before = animal.position();
		if (stuck) {
			// something is in the way: try to get round it
			double turn = (animal.getRandom().nextDouble() - 0.5) * Math.PI;
			double dx = to.x() - animal.getX(), dz = to.z() - animal.getZ();
			to = new Point(animal.getX() + (dx * Math.cos(turn) - dz * Math.sin(turn)) * 0.6, animal.getZ() + (dx * Math.sin(turn) + dz * Math.cos(turn)) * 0.6);
		}
		go(alarm, to);
	}

	private void go(Alarm alarm, Point to) {
		animal.getNavigation().moveTo(to.x(), alarm.height(to, animal), to.z(), (1 - WOUNDED * (1 - animal.getHealth() / animal.getMaxHealth())) * run / animal.getAttributeValue(Attributes.MOVEMENT_SPEED));
	}

	private void stand(Alarm alarm) {
		Point place = alarm.target(animal), middle = alarm.middle();
		double off = Math.hypot(place.x() - animal.getX(), place.z() - animal.getZ());
		// big animals cannot always get closer when another stands in the way; then this is near enough
		if (off > (animal.isBaby() ? 1.2 : 2.2) || off > 1.2 && !animal.getNavigation().isDone()) {
			if (--repath <= 0) {
				repath = 10;
				go(alarm, place);
			}
		} else if (!animal.isBaby()) {
			animal.getNavigation().stop();
			// out of the ring, all the way round
			double dx = place.x() - middle.x(), dz = place.z() - middle.z();
			float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
			animal.setYRot(yaw);
			animal.setYBodyRot(yaw);
			animal.getLookControl().setLookAt(animal.getX() + dx * 8, animal.getEyeY() - 0.5, animal.getZ() + dz * 8);
		}
		if (--ram > 0 || animal.isBaby() || !(animal.level() instanceof ServerLevel level)) return;
		for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, animal.getBoundingBox().inflate(1.2),
				e -> e.isAlive() && (e instanceof Mob mob ? alarm.threatens(mob) : e instanceof Player && e == alarm.hunter()))) {
			ram = RAM_EVERY;
			var butt = animal.damageSources().mobAttack(animal);
			if (e.hurtServer(level, butt, RAM)) e.knockback(1, animal.getX() - e.getX(), animal.getZ() - e.getZ(), butt, RAM, false);
			return;
		}
	}
}
