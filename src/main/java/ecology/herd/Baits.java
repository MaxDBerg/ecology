package ecology.herd;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Who is holding bait. It is never used up: carrying it is enough. */
public final class Baits {
	/** Blocks from which animals notice bait, and up to which they keep following it. */
	public static final double NOTICE = 24, LOSE = 40;

	private Baits() {
	}

	public static @Nullable Player holder(ServerLevel level, Vec3 near, Item bait, double range) {
		Player nearest = null;
		double least = range * range;
		for (ServerPlayer player : level.players()) {
			if (player.isSpectator() || !player.getMainHandItem().is(bait) && !player.getOffhandItem().is(bait)) continue;
			double distance = player.distanceToSqr(near);
			if (distance < least) {
				least = distance;
				nearest = player;
			}
		}
		return nearest;
	}
}
