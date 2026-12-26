package ecology.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import ecology.entity.Stress;
import net.minecraft.world.entity.animal.sheep.Sheep;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Wool does not grow back on a stressed sheep. */
@Mixin(Sheep.class)
abstract class SheepMixin {
	@WrapWithCondition(method = "ate", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/animal/sheep/Sheep;setSheared(Z)V"))
	private boolean ecology$growsWool(Sheep sheep, boolean sheared) {
		return !Stress.is(sheep);
	}
}
