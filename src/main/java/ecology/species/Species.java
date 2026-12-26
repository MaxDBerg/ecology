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
 * @param home   biomes it lives in and prefers to travel through
 * @param avoids biomes it crosses only when there is no reasonable way around
 * @param bait   item that makes it follow whoever holds it
 */
public record Species(EntityType<?> entity, TagKey<Biome> home, TagKey<Biome> avoids, Optional<Holder<Item>> bait, Travel travel) {
	public static final ResourceKey<Registry<Species>> REGISTRY = ResourceKey.createRegistryKey(Ecology.id("species"));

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
			TagKey.codec(Registries.BIOME).fieldOf("avoids").forGetter(Species::avoids),
			BuiltInRegistries.ITEM.holderByNameCodec().optionalFieldOf("bait").forGetter(Species::bait),
			TRAVEL_CODEC.fieldOf("travel").forGetter(Species::travel)
	).apply(i, Species::new));

	/** How hard a biome is to travel through, for route planning. */
	public double cost(Holder<Biome> biome) {
		if (biome.is(avoids)) return 12;
		return biome.is(home) ? 1 : 1.3;
	}
}
