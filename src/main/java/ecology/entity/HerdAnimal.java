package ecology.entity;

import ecology.herd.Herd;
import ecology.species.Species;
import net.minecraft.world.entity.animal.Animal;
import org.jspecify.annotations.Nullable;

/**
 * What every animal in the game can do with this mod: belong to a herd (see AnimalMixin). While it does, the
 * herd's record is what gets saved, not the animal: saving both would bring back two of it. Without a herd
 * it is an ordinary animal that Minecraft saves.
 */
public interface HerdAnimal {
	@Nullable Herd ecology$herd();

	void ecology$setHerd(@Nullable Herd herd);

	/** Teaches the animal the behaviour of its species. Doing it again changes nothing. */
	void ecology$learn(Species species);

	static @Nullable Herd herdOf(Animal animal) {
		return ((HerdAnimal) animal).ecology$herd();
	}

	static void setHerd(Animal animal, @Nullable Herd herd) {
		((HerdAnimal) animal).ecology$setHerd(herd);
	}
}
