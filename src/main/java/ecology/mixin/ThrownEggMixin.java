package ecology.mixin;

import ecology.entity.Domestic;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Chicks from thrown eggs were raised by people. */
@Mixin(ThrownEgg.class)
abstract class ThrownEggMixin {
	@ModifyArg(method = "onHit", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
	private Entity ecology$hatched(Entity chick) {
		if (chick instanceof Animal animal) Domestic.make(animal);
		return chick;
	}
}
