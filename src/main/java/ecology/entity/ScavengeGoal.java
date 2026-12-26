package ecology.entity;

import ecology.herd.Carcasses.Stage;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import org.jspecify.annotations.Nullable;

/** Foxes eat what hunters leave, once those have gone. */
public class ScavengeGoal extends Goal {
	private static final double SEES = 16, HUNTERS = 12;
	private static final int EATS = 100, FULL = 2400;
	/** Days of the game by which a meal makes a carcass older. */
	private static final double MEAL = 0.25;

	private final PathfinderMob animal;
	private @Nullable Carcass carcass;
	private int eating, tries;
	private long next;

	public ScavengeGoal(PathfinderMob animal) {
		this.animal = animal;
		setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
	}

	@Override
	public boolean canUse() {
		long now = animal.level().getGameTime();
		if (now < next || animal.isSleeping()) return false;
		next = now + 40;
		carcass = animal.level().getEntitiesOfClass(Carcass.class, animal.getBoundingBox().inflate(SEES), this::good).stream()
				.min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
		return carcass != null;
	}

	private boolean good(Carcass c) {
		return c.isAlive() && c.stage() != Stage.SKELETON
				&& animal.level().getEntitiesOfClass(Animal.class, c.getBoundingBox().inflate(HUNTERS), a -> ((HerdAnimal) a).ecology$pack() != null).isEmpty();
	}

	@Override
	public void start() {
		eating = tries = 0;
	}

	@Override
	public boolean canContinueToUse() {
		return carcass != null && eating < EATS && tries < 400 && good(carcass);
	}

	@Override
	public boolean requiresUpdateEveryTick() {
		return true;
	}

	@Override
	public void tick() {
		tries++;
		animal.getLookControl().setLookAt(carcass);
		// a path may end one block to the side and one ahead of it
		if (animal.distanceTo(carcass) > carcass.getBbWidth() / 2 + 1.8) {
			if (tries % 10 == 1) animal.getNavigation().moveTo(carcass, 1);
			return;
		}
		animal.getNavigation().stop();
		if (++eating % 20 == 0) animal.playSound(SoundEvents.FOX_EAT, 0.8F, 1);
		if (eating == EATS && carcass.remains() != null) {
			carcass.remains().older(MEAL);
			next = animal.level().getGameTime() + FULL;
		}
	}
}
