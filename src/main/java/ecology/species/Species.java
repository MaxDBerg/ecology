package ecology.species;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import ecology.Ecology;
import ecology.core.Travel;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.biome.Biome;

/**
 * The rules for one kind of animal, read from data/&lt;pack&gt;/ecology/species/&lt;name&gt;.json.
 * Nothing in the herd code may ask which species it is dealing with: it asks these rules.
 *
 * @param home   biomes it likes best and prefers to travel through
 * @param range  biomes it can live in
 * @param avoids biomes it crosses only when there is no reasonable way around
 * @param bait   item that makes it follow whoever holds it
 * @param standsGround whether the adults stand in a ring around the calves when a hunter comes, instead of running
 * @param notices blocks at which one of them sees a hunter that comes for them
 * @param flees  how fast it runs from a hunter; a wolf hunts at 0.3
 * @param size   how many live together, and what they need
 */
public record Species(EntityType<?> entity, TagKey<Biome> home, TagKey<Biome> range, TagKey<Biome> avoids,
                      Optional<Holder<Item>> bait, boolean standsGround, double notices, double flees, Size size, Travel travel) {
	public static final ResourceKey<Registry<Species>> REGISTRY = ResourceKey.createRegistryKey(Ecology.id("species"));

	/**
	 * @param common       how often this species is picked for new land, compared to the others that can live there
	 * @param smallest     a new herd has at least this many animals
	 * @param largest      a herd this big splits
	 * @param calvesPerDay calves for each adult in a day of the game, in good conditions
	 * @param space        blocks of ground each animal needs
	 * @param needsHome    whether it only breeds in its home biomes
	 */
	public record Size(int common, int smallest, int largest, double calvesPerDay, int space, boolean needsHome) {
	}

	private static final Codec<Size> SIZE_CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(0, 1000).fieldOf("common").forGetter(Size::common),
			Codec.intRange(2, 64).fieldOf("smallest").forGetter(Size::smallest),
			Codec.intRange(4, 64).fieldOf("largest").forGetter(Size::largest),
			Codec.DOUBLE.fieldOf("calves_per_day").forGetter(Size::calvesPerDay),
			Codec.intRange(1, 200).fieldOf("space").forGetter(Size::space),
			Codec.BOOL.optionalFieldOf("needs_home", false).forGetter(Size::needsHome)
	).apply(i, Size::new));

	private static final Codec<Travel> TRAVEL_CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.DOUBLE.fieldOf("walk_speed").forGetter(Travel::walkSpeed),
			Codec.intRange(1, 1200).fieldOf("walk_seconds").forGetter(Travel::walkSeconds),
			Codec.intRange(0, 1200).fieldOf("pause_seconds").forGetter(Travel::pauseSeconds),
			Codec.DOUBLE.fieldOf("herd_length").forGetter(Travel::length),
			Codec.DOUBLE.fieldOf("herd_width").forGetter(Travel::width),
			Codec.DOUBLE.optionalFieldOf("lost_per_1000_blocks", 0.0).forGetter(Travel::lostPer1000Blocks)
	).apply(i, Travel::new));

	public static final Codec<Species> CODEC = RecordCodecBuilder.create(i -> i.group(
			BuiltInRegistries.ENTITY_TYPE.byNameCodec().fieldOf("entity").forGetter(Species::entity),
			TagKey.codec(Registries.BIOME).fieldOf("home").forGetter(Species::home),
			TagKey.codec(Registries.BIOME).fieldOf("range").forGetter(Species::range),
			TagKey.codec(Registries.BIOME).fieldOf("avoids").forGetter(Species::avoids),
			BuiltInRegistries.ITEM.holderByNameCodec().optionalFieldOf("bait").forGetter(Species::bait),
			Codec.BOOL.optionalFieldOf("stands_ground", false).forGetter(Species::standsGround),
			Codec.doubleRange(0, 32).optionalFieldOf("notices", 4.0).forGetter(Species::notices),
			Codec.doubleRange(0.1, 1).optionalFieldOf("flees", 0.33).forGetter(Species::flees),
			SIZE_CODEC.fieldOf("herd").forGetter(Species::size),
			TRAVEL_CODEC.fieldOf("travel").forGetter(Species::travel)
	).apply(i, Species::new));

	/** How hard a biome is to travel through, for route planning. */
	public double cost(Holder<Biome> biome) {
		if (biome.is(avoids)) return 12;
		return biome.is(home) ? 1 : 1.3;
	}
}
