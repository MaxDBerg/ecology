package ecology.entity;

import ecology.herd.Baits;
import java.util.EnumSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import org.jspecify.annotations.Nullable;

/** An animal without a herd follows whoever holds its bait. Animals in a herd leave that to the herd. */
public class BaitGoal extends Goal {
	private static final double STOP = 3;

	private final Animal animal;
	private final Item bait;
	private @Nullable Player player;

	public BaitGoal(Animal animal, Item bait) {
		this.animal = animal;
		this.bait = bait;
		setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
	}

	@Override
	public boolean canUse() {
		if (HerdAnimal.herdOf(animal) != null || animal.isVehicle() || !(animal.level() instanceof ServerLevel level)) return false;
		player = Baits.holder(level, animal.position(), bait, player == null ? Baits.NOTICE : Baits.LOSE);
		return player != null;
	}

	@Override
	public void stop() {
		player = null;
		if (Domestic.is(animal)) Domestic.settle(animal);
		animal.getNavigation().stop();
	}

	@Override
	public void tick() {
		if (player == null) return;
		animal.getLookControl().setLookAt(player, 30, 30);
		if (animal.distanceTo(player) < STOP) animal.getNavigation().stop();
		else if (animal.tickCount % 10 < 2) animal.getNavigation().moveTo(player, 1.25);
	}
}
