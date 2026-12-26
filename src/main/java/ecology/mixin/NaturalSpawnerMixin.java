package ecology.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ecology.herd.Herds;
import ecology.herd.Packs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Animals that live in herds or packs come from those only. The game neither adds them to new land nor later. */
@Mixin(NaturalSpawner.class)
abstract class NaturalSpawnerMixin {
	@Unique
	private static boolean ecology$ours(ServerLevel level, EntityType<?> type) {
		return Herds.speciesOf(level, type).isPresent() || Packs.predatorOf(level, type).isPresent();
	}

	@WrapOperation(method = "spawnMobsForChunkGeneration", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityType;canSummon()Z"))
	private static boolean ecology$notInNewLand(EntityType<?> type, Operation<Boolean> original, @Local(argsOnly = true) ServerLevelAccessor level) {
		return original.call(type) && !ecology$ours(level.getLevel(), type);
	}

	@Inject(method = "isValidSpawnPostitionForType", at = @At("HEAD"), cancellable = true)
	private static void ecology$notLater(ServerLevel level, MobCategory category, StructureManager structures, ChunkGenerator generator,
			MobSpawnSettings.SpawnerData data, BlockPos.MutableBlockPos pos, double distance, CallbackInfoReturnable<Boolean> info) {
		if (ecology$ours(level, data.type())) info.setReturnValue(false);
	}
}
