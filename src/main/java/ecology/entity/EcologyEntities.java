package ecology.entity;

import ecology.Ecology;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class EcologyEntities {
	private static final ResourceKey<EntityType<?>> MUSKOX_ID = ResourceKey.create(Registries.ENTITY_TYPE, Ecology.id("muskox"));
	public static final EntityType<Muskox> MUSKOX = Registry.register(BuiltInRegistries.ENTITY_TYPE, MUSKOX_ID,
			EntityType.Builder.of(Muskox::new, MobCategory.CREATURE).sized(1.3F, 1.6F).clientTrackingRange(10).build(MUSKOX_ID));

	private EcologyEntities() {
	}

	public static void register() {
		FabricDefaultAttributeRegistry.register(MUSKOX, Muskox.createAttributes());
	}
}
