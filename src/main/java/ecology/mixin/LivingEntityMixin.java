package ecology.mixin;

import ecology.entity.HerdAnimal;
import ecology.herd.Herds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What a pack kills is its own: a carcass, not meat on the ground. A saddle or a chest still falls off. */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
	@Inject(method = "dropFromLootTable(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;Z)V", at = @At("HEAD"), cancellable = true)
	private void ecology$carcass(ServerLevel level, DamageSource source, boolean byPlayer, CallbackInfo info) {
		if (source.getEntity() instanceof HerdAnimal hunter && hunter.ecology$pack() != null && Herds.speciesOf(level, (LivingEntity) (Object) this).isPresent()) info.cancel();
	}
}
