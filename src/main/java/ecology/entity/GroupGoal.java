package ecology.entity;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/**
 * Keeps animals without a herd together, domesticated ones and wild ones each by themselves: where the oldest of the group wanders, the others drift after it.
 * Only for animals that can walk there, so a fence is respected and a pen stays as it is.
 */
public class GroupGoal extends Goal {
	private static final double SIGHT = 32, STAGE = 11;

	private final Animal animal;
	private final double spread;
	private Path path;

	/** @param spread how far the animals of this species stand apart */
	public GroupGoal(Animal animal, double spread) {
		this.animal = animal;
		this.spread = spread;
		setFlags(EnumSet.of(Flag.MOVE));
	}

	@Override
	public boolean canUse() {
		if (animal.isBaby() || !free(animal) || animal.getRandom().nextInt(reducedTickDelay(120)) != 0) return false;
		List<? extends Animal> others = animal.level().getEntitiesOfClass(animal.getClass(), animal.getBoundingBox().inflate(SIGHT, 8, SIGHT),
				a -> a != animal && !a.isBaby() && free(a) && Domestic.is(a) == Domestic.is(animal));
		// the lowest id is the same animal for everyone in the group, so it needs no agreement
		Optional<? extends Animal> leader = others.stream().min(Comparator.comparingInt(Animal::getId));
		if (leader.isEmpty() || leader.get().getId() > animal.getId() || animal.distanceTo(leader.get()) < spread) return false;
		// ordinary animals only find their way over short distances, so a far leader is approached in stages
		Vec3 way = leader.get().position().subtract(animal.position());
		double stage = Math.min(way.length() - spread / 2, STAGE);
		Vec3 to = animal.position().add(way.normalize().scale(stage));
		path = animal.getNavigation().createPath(to.x, to.y, to.z, 2);
		return path != null && path.canReach();
	}

	private static boolean free(Animal a) {
		return HerdAnimal.herdOf(a) == null && !a.isLeashed() && !a.isPassenger() && !a.isVehicle();
	}

	@Override
	public void start() {
		animal.getNavigation().moveTo(path, 1);
	}

	@Override
	public boolean canContinueToUse() {
		return !animal.getNavigation().isDone();
	}
}
