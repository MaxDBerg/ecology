package ecology.entity;

import com.mojang.serialization.Codec;
import ecology.Ecology;
import ecology.herd.Herd;
import ecology.herd.Herds;
import ecology.herd.Need;
import java.util.EnumSet;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.animal.Animal;

/**
 * Animals that saw one of their own killed have no calves and give no milk, wool or eggs until they have calmed down.
 * A herd remembers this for all its animals; those without a herd each for themselves.
 */
public final class Stress {
	private static final long DAY = 24000, KILLING = 3 * DAY, FRIGHT = DAY / 2, MOST = 10 * DAY;
	/** Every so many ticks a stressed animal in good living conditions gets half as many for free. */
	private static final int COMFORT = 1200;

	/** Time of the world at which it is calm again. */
	private static final AttachmentType<Long> UNTIL = AttachmentRegistry.createPersistent(Ecology.id("stressed_until"), Codec.LONG);

	private Stress() {
	}

	/** Makes the game know the attachment before any world is read. */
	public static void register() {
	}

	public static boolean is(Animal animal) {
		if (animal.level().isClientSide()) return false;
		Herd herd = HerdAnimal.herdOf(animal);
		return herd != null ? herd.upset() : left(animal) > 0;
	}

	/** Ticks until an animal without a herd is calm. */
	public static long left(Animal animal) {
		return Math.max(animal.getAttachedOrElse(UNTIL, 0L) - animal.level().getGameTime(), 0);
	}

	public static void set(Animal animal, long ticks) {
		if (ticks <= 0) animal.removeAttached(UNTIL);
		else animal.setAttached(UNTIL, animal.level().getGameTime() + Math.min(ticks, MOST));
	}

	public static void killingSeen(Animal animal) {
		set(animal, left(animal) + KILLING);
	}

	public static void frightened(Animal animal) {
		set(animal, Math.max(left(animal), FRIGHT));
	}

	/** Called every tick for animals without a herd. */
	public static void tick(ServerLevel level, Animal animal) {
		int turn = animal.tickCount + animal.getId();
		if (turn % 40 != 0 || left(animal) == 0) return;
		level.sendParticles(ParticleTypes.SPLASH, animal.getX(), animal.getY(1), animal.getZ(), 5, animal.getBbWidth() / 3, 0.1, animal.getBbWidth() / 3, 0);
		if (turn % COMFORT != 0) return;
		Herds.speciesOf(level, animal).ifPresent(species -> {
			EnumSet<Need> missing = Need.missing(level, animal, species);
			missing.remove(Need.CALM);
			if (missing.isEmpty()) set(animal, left(animal) - COMFORT / 2);
		});
	}

	/** It paces up and down. */
	public static final class Restless extends WaterAvoidingRandomStrollGoal {
		private final Animal animal;

		public Restless(Animal animal) {
			super(animal, 1.3);
			this.animal = animal;
			setInterval(30);
		}

		@Override
		public boolean canUse() {
			return HerdAnimal.herdOf(animal) == null && left(animal) > 0 && super.canUse();
		}
	}
}
