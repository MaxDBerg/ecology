package ecology.entity;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** A domesticated animal that has strayed walks back home. */
public class HomeGoal extends Goal {
	private static final double FAR = 16, STAGE = 11;

	private final Animal animal;
	private Path path;

	public HomeGoal(Animal animal) {
		this.animal = animal;
		setFlags(EnumSet.of(Flag.MOVE));
	}

	@Override
	public boolean canUse() {
		if (!Domestic.is(animal) || animal.getRandom().nextInt(reducedTickDelay(40)) != 0) return false;
		BlockPos home = Domestic.home(animal);
		if (home == null) return false;
		// ordinary animals only find their way over short distances, so home is approached in stages
		Vec3 way = Vec3.atBottomCenterOf(home).subtract(animal.position());
		if (way.length() < FAR) return false;
		Vec3 to = animal.position().add(way.normalize().scale(STAGE));
		path = animal.getNavigation().createPath(to.x, to.y, to.z, 2);
		return path != null;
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
