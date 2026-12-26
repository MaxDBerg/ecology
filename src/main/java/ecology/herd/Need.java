package ecology.herd;

import ecology.entity.Stress;
import ecology.species.Species;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;

/** What an animal must have before it breeds, wild or not. */
public enum Need {
	/** Ground to walk on for every animal that shares it. */
	SPACE,
	/** Open sky above part of that ground. A barn with a yard is fine. */
	SKY,
	/** Another of its kind nearby. */
	COMPANY,
	/** The right biome, for species that need it. */
	HOME,
	/** It has seen no killing lately. */
	CALM;

	private static final double SKY_SHARE = 0.25, COMPANY_WITHIN = 24;
	/** For animals without rules of their own that share the ground. */
	private static final int OTHERS_SPACE = 8;

	/** What is missing where this animal lives. */
	public static EnumSet<Need> missing(ServerLevel level, Animal animal, Species species) {
		return missing(level, animal, species, Room.around(level, animal));
	}

	static EnumSet<Need> missing(ServerLevel level, Animal animal, Species species, Room room) {
		EnumSet<Need> missing = EnumSet.noneOf(Need.class);
		List<Animal> near = level.getEntitiesOfClass(Animal.class, animal.getBoundingBox().inflate(32, 16, 32), Animal::isAlive);
		double wanted = 0;
		for (Animal a : near) {
			if (a != animal && !room.contains(a)) continue;
			int space = Herds.speciesOf(level, a).map(s -> s.size().space()).orElse(OTHERS_SPACE);
			wanted += a.isBaby() ? space / 2.0 : space;
		}
		if (room.dry() < wanted) missing.add(SPACE);
		if (room.sky() < SKY_SHARE) missing.add(SKY);
		if (near.stream().noneMatch(a -> a != animal && a.getType() == animal.getType() && a.distanceTo(animal) < COMPANY_WITHIN)) missing.add(COMPANY);
		if (species.size().needsHome() && !level.getBiome(animal.blockPosition()).is(species.home())) missing.add(HOME);
		if (Stress.is(animal)) missing.add(CALM);
		return missing;
	}

	public static Component describe(EnumSet<Need> missing) {
		if (missing.isEmpty()) return Component.translatable("ecology.need.none");
		MutableComponent text = Component.empty();
		for (Need need : missing) {
			if (!text.getSiblings().isEmpty()) text.append(", ");
			text.append(Component.translatable("ecology.need." + need.name().toLowerCase(Locale.ROOT)));
		}
		return text;
	}
}
