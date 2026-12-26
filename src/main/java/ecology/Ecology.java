package ecology;

import ecology.entity.Domestic;
import ecology.entity.EcologyEntities;
import ecology.entity.HerdAnimal;
import ecology.herd.HerdCommands;
import ecology.herd.Herds;
import ecology.species.Species;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.animal.Animal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Ecology implements ModInitializer {
	public static final String MOD_ID = "ecology";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		DynamicRegistries.register(Species.REGISTRY, Species.CODEC);
		EcologyEntities.register();
		EcologyItems.register();
		Domestic.register();
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (!(entity instanceof Animal animal)) return;
			Herds.speciesOf(level, entity).ifPresent(species -> {
				((HerdAnimal) animal).ecology$learn(species);
				Domestic.entered(animal);
			});
		});
		ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> Herds.of(level).chunkArrived(chunk.getPos(), generated));
		ServerTickEvents.END_LEVEL_TICK.register(level -> Herds.of(level).tick(level));
		CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> HerdCommands.register(dispatcher));
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
