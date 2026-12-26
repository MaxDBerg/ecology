package ecology.entity;

import ecology.herd.Alarm;
import ecology.herd.Herd;
import ecology.herd.Pack;
import ecology.species.Species;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import org.jspecify.annotations.Nullable;

/**
 * What every animal in the game can do with this mod: belong to a herd (see AnimalMixin). While it does, the
 * herd's record is what gets saved, not the animal: saving both would bring back two of it. Without a herd
 * it is an ordinary animal that Minecraft saves.
 */
public interface HerdAnimal {
	@Nullable Herd ecology$herd();

	void ecology$setHerd(@Nullable Herd herd);

	/** It has lost its herd and does not join another before this time of the world. */
	void ecology$stray(long until);

	long ecology$strayUntil();

	/** The pack a hunter belongs to. That record is what gets saved, as with a herd. */
	@Nullable Pack ecology$pack();

	void ecology$setPack(@Nullable Pack pack);

	/** Teaches a hunter to live in a pack. */
	void ecology$learnToHunt();

	@Nullable Alarm ecology$alarm();

	void ecology$setAlarm(@Nullable Alarm alarm);

	/** Teaches the animal the behaviour of its species. Doing it again changes nothing. */
	void ecology$learn(Species species);

	/** Whether a player has a claim on it. Such animals never leave with a herd. */
	static boolean claimed(Animal a) {
		return a.hasCustomName() || a.isLeashed() || a.isPassenger() || a.isVehicle() || a.isInLove() || Domestic.is(a)
				|| a instanceof AbstractHorse horse && horse.isTamed();
	}

	static @Nullable Herd herdOf(Animal animal) {
		return ((HerdAnimal) animal).ecology$herd();
	}

	static void setHerd(Animal animal, @Nullable Herd herd) {
		((HerdAnimal) animal).ecology$setHerd(herd);
	}
}
