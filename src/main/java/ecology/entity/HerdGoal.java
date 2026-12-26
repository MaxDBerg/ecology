package ecology.entity;

import ecology.core.Point;
import ecology.herd.Herd;
import java.util.EnumSet;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.pathfinder.Path;

/** Keeps an animal with its herd: along the trail when the herd travels, nearby when it rests. */
public class HerdGoal extends Goal {
	private static final int REPATH_TICKS = 10;

	private final Animal animal;
	private int repath;

	public HerdGoal(Animal animal) {
		this.animal = animal;
		setFlags(EnumSet.of(Flag.MOVE));
	}

	@Override
	public boolean canUse() {
		Herd herd = HerdAnimal.herdOf(animal);
		return herd != null && herd.shouldMove(animal);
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
		Herd herd = HerdAnimal.herdOf(animal);
		if (herd == null || --repath > 0) return;
		repath = adjustedTickDelay(REPATH_TICKS);
		if (herd.lure() != null) {
			animal.getNavigation().moveTo(herd.lure(), speedModifier(herd.speed(animal)));
			return;
		}
		Path path = path(herd, herd.target(animal));
		for (int back = -8; back <= 24 && (path == null || !path.canReach()); back += 8) {
			Path around = path(herd, herd.backOnTrail(animal, back));
			if (around != null && around.canReach() && around.getNodeCount() > 2) path = around;
			repath = adjustedTickDelay(REPATH_TICKS * 6);   // searching is dear, and it needs time to get there
		}
		animal.getNavigation().moveTo(path, speedModifier(herd.speed(animal)));
	}

	private Path path(Herd herd, Point to) {
		return animal.getNavigation().createPath(to.x(), herd.footing(to), to.z(), 1);
	}

	/** Mobs settle at about 44 * (speed attribute * modifier)^2 blocks per second on normal ground. */
	private double speedModifier(double blocksPerSecond) {
		return Math.sqrt(blocksPerSecond / 44) / animal.getAttributeValue(Attributes.MOVEMENT_SPEED);
	}
}
