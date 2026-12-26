package ecology.entity;

import ecology.herd.Pack;
import java.util.EnumSet;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.phys.Vec3;

/** Keeps a hunter with its pack: on the way to prey, around a ring, at a kill, or just near the others. */
public class PackGoal extends Goal {
	private static final int REPATH_TICKS = 10;

	private final Animal animal;
	private int repath;

	public PackGoal(Animal animal) {
		this.animal = animal;
		setFlags(EnumSet.of(Flag.MOVE));
	}

	private Vec3 place() {
		Pack pack = ((HerdAnimal) animal).ecology$pack();
		return pack == null || animal.getTarget() != null ? null : pack.place(animal);
	}

	@Override
	public boolean canUse() {
		return place() != null;
	}

	@Override
	public void start() {
		repath = 0;
	}

	@Override
	public void stop() {
		animal.getNavigation().stop();
	}

	@Override
	public void tick() {
		if (--repath > 0) return;
		repath = adjustedTickDelay(REPATH_TICKS);
		Vec3 to = place();
		Pack pack = ((HerdAnimal) animal).ecology$pack();
		if (to != null && pack != null) animal.getNavigation().moveTo(to.x, to.y, to.z, pack.pace(animal));
	}
}
