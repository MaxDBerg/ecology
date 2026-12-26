package ecology;

import ecology.entity.Domestic;
import ecology.entity.EcologyEntities;
import ecology.entity.HerdAnimal;
import ecology.entity.ScavengeGoal;
import ecology.entity.Stress;
import ecology.herd.HerdCommands;
import ecology.herd.HerdView;
import ecology.herd.Herds;
import ecology.herd.Packs;
import ecology.herd.Witness;
import ecology.species.Predator;
import ecology.species.Species;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.fox.Fox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Ecology implements ModInitializer {
	public static final String MOD_ID = "ecology";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		DynamicRegistries.register(Species.REGISTRY, Species.CODEC);
		DynamicRegistries.register(Predator.REGISTRY, Predator.CODEC);
		EcologyEntities.register();
		EcologyItems.register();
		Domestic.register();
		Stress.register();
		HerdView.register();
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (!(entity instanceof Animal animal)) return;
			if (animal instanceof Fox fox) fox.getGoalSelector().addGoal(6, new ScavengeGoal(fox));
			if (Packs.predatorOf(level, entity.getType()).isPresent()) ((HerdAnimal) animal).ecology$learnToHunt();
			Herds.speciesOf(level, entity).ifPresent(species -> {
				((HerdAnimal) animal).ecology$learn(species);
				Domestic.entered(animal);
			});
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, dealt, taken, blocked) -> hurt(victim, source, false));
		ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> hurt(victim, source, true));
		ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> Herds.of(level).chunkArrived(chunk.getPos(), generated));
		ServerTickEvents.END_LEVEL_TICK.register(level -> Herds.of(level).tick(level));
		CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> HerdCommands.register(dispatcher));
	}

	private static void hurt(LivingEntity victim, DamageSource source, boolean killed) {
		if (victim instanceof Animal animal && victim.level() instanceof ServerLevel level && source.getEntity() instanceof LivingEntity hunter) {
			Witness.hurt(level, animal, hunter, killed);
			if (killed && hunter instanceof HerdAnimal h && h.ecology$pack() != null) h.ecology$pack().killed(level, animal);
		}
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
