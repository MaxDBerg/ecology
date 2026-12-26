package ecology.mixin;

import ecology.entity.Domestic;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.ServerLevelAccessor;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The animals of a village belong to its people. */
@Mixin(AgeableMob.class)
abstract class AgeableMobMixin {
	@Inject(method = "finalizeSpawn", at = @At("HEAD"))
	private void ecology$village(ServerLevelAccessor level, DifficultyInstance difficulty, EntitySpawnReason reason,
			@Nullable SpawnGroupData group, CallbackInfoReturnable<SpawnGroupData> info) {
		if (reason == EntitySpawnReason.STRUCTURE && (Object) this instanceof Animal animal) Domestic.fromVillage(animal);
	}
}
