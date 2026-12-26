package ecology.species;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import ecology.Ecology;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.biome.Biome;

/**
 * The rules for one kind of hunter, read from data/&lt;pack&gt;/ecology/predator/&lt;name&gt;.json.
 *
 * @param home      biomes where packs live; they hunt outside them too
 * @param avoids    biomes they go around
 * @param smallPrey animals without a herd that they catch when hungry; those only take the edge off
 * @param walkSpeed blocks per second on the way somewhere
 * @param prey      what they hunt, by the name of the species
 */
public record Predator(EntityType<?> entity, TagKey<Biome> home, TagKey<Biome> avoids, TagKey<EntityType<?>> smallPrey,
                       double walkSpeed, Size size, Map<Identifier, Prey> prey) {
	public static final ResourceKey<Registry<Predator>> REGISTRY = ResourceKey.createRegistryKey(Ecology.id("predator"));

	/**
	 * @param common     chance that a pack lives in a piece of new land as large as a territory
	 * @param largest    a pack this big splits, if there is land for another
	 * @param pupsPerDay for the whole pack, while it is well fed
	 * @param territory  blocks between the homes of two packs
	 */
	public record Size(double common, int smallest, int largest, double pupsPerDay, int territory) {
	}

	/**
	 * @param hunters how many it takes; fewer only try when they starve, and then their bites do less
	 * @param feeds   how many hunters one grown animal feeds; a young one half as many
	 * @param success share of hunts that end well where nobody is near to see them
	 */
	public record Prey(int hunters, double feeds, double success) {
	}

	private static final Codec<Size> SIZE_CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.doubleRange(0, 1).fieldOf("common").forGetter(Size::common),
			Codec.intRange(1, 32).fieldOf("smallest").forGetter(Size::smallest),
			Codec.intRange(1, 32).fieldOf("largest").forGetter(Size::largest),
			Codec.DOUBLE.fieldOf("pups_per_day").forGetter(Size::pupsPerDay),
			Codec.intRange(64, 4096).fieldOf("territory").forGetter(Size::territory)
	).apply(i, Size::new));

	private static final Codec<Prey> PREY_CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(1, 32).fieldOf("hunters").forGetter(Prey::hunters),
			Codec.doubleRange(0.1, 100).fieldOf("feeds").forGetter(Prey::feeds),
			Codec.doubleRange(0, 1).fieldOf("success").forGetter(Prey::success)
	).apply(i, Prey::new));

	public static final Codec<Predator> CODEC = RecordCodecBuilder.create(i -> i.group(
			BuiltInRegistries.ENTITY_TYPE.byNameCodec().fieldOf("entity").forGetter(Predator::entity),
			TagKey.codec(Registries.BIOME).fieldOf("home").forGetter(Predator::home),
			TagKey.codec(Registries.BIOME).fieldOf("avoids").forGetter(Predator::avoids),
			TagKey.codec(Registries.ENTITY_TYPE).fieldOf("small_prey").forGetter(Predator::smallPrey),
			Codec.doubleRange(0.1, 10).fieldOf("walk_speed").forGetter(Predator::walkSpeed),
			SIZE_CODEC.fieldOf("pack").forGetter(Predator::size),
			Codec.unboundedMap(Identifier.CODEC, PREY_CODEC).fieldOf("prey").forGetter(Predator::prey)
	).apply(i, Predator::new));

	/** How hard a biome is to travel through, for route planning. */
	public double cost(Holder<Biome> biome) {
		return biome.is(avoids) ? 12 : 1;
	}
}
