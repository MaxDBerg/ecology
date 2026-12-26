package ecology.mixin;

import ecology.entity.Stress;
import net.minecraft.world.entity.animal.chicken.Chicken;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A stressed chicken lays no eggs: the time until the next one stands still. */
@Mixin(Chicken.class)
abstract class ChickenMixin {
	@Shadow
	public int eggTime;

	@Inject(method = "aiStep", at = @At("HEAD"))
	private void ecology$noEggs(CallbackInfo info) {
		if (Stress.is((Chicken) (Object) this)) eggTime++;
	}
}
