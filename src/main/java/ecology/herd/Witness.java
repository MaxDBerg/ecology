package ecology.herd;

import ecology.entity.HerdAnimal;
import ecology.entity.Stress;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** An animal was hurt or killed. What that means to the others depends on whether they saw it. */
public final class Witness {
	private static final double SIGHT = 16;

	private Witness() {
	}

	public static void hurt(ServerLevel level, Animal victim, LivingEntity hunter, boolean killed) {
		if (hunter.getType() == victim.getType() || Herds.speciesOf(level, victim).isEmpty()) return;
		List<Animal> saw = level.getEntitiesOfClass(Animal.class, victim.getBoundingBox().inflate(SIGHT),
				a -> a != victim && a.isAlive() && a.getType() == victim.getType() && sees(level, a, victim));
		Set<Herd> herds = new HashSet<>();
		for (Animal a : saw) if (HerdAnimal.herdOf(a) != null) herds.add(HerdAnimal.herdOf(a));
		// one that lives brings the news itself
		if (!killed && HerdAnimal.herdOf(victim) != null) herds.add(HerdAnimal.herdOf(victim));
		for (Herd herd : herds) {
			if (hunter instanceof Player player) herd.remember(player.getUUID(), killed);
			if (killed) herd.upset(hunter instanceof Player);
		}
		if (killed) for (Animal a : saw) if (HerdAnimal.herdOf(a) == null) Stress.killingSeen(a);

		if (!killed) Alarm.raise(level, victim, hunter);
		for (Animal a : saw) Alarm.raise(level, a, hunter);
	}

	/** Fences, leaves and glass do not hide anything. Solid blocks and closed or open doors do. */
	static boolean sees(ServerLevel level, LivingEntity a, LivingEntity b) {
		return BlockGetter.traverseBlocks(a.getEyePosition(), b.getEyePosition(), level, (ServerLevel l, BlockPos pos) -> {
			BlockState state = l.getBlockState(pos);
			return state.isSolidRender() || state.is(BlockTags.DOORS) ? Boolean.FALSE : null;
		}, l -> Boolean.TRUE);
	}
}
