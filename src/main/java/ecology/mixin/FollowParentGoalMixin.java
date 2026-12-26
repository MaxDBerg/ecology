package ecology.mixin;

import ecology.entity.Domestic;
import ecology.entity.HerdAnimal;
import net.minecraft.world.entity.ai.goal.FollowParentGoal;
import net.minecraft.world.entity.animal.Animal;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Calves run after any adult near them. One from another herd, or a wild one, would lead them away from their own. */
@Mixin(FollowParentGoal.class)
abstract class FollowParentGoalMixin {
	@Shadow
	@Final
	private Animal animal;
	@Shadow
	private @Nullable Animal parent;

	@Inject(method = "canUse", at = @At("RETURN"), cancellable = true)
	private void ecology$ownKind(CallbackInfoReturnable<Boolean> info) {
		if (!info.getReturnValue() || parent == null) return;
		if (Domestic.is(animal) == Domestic.is(parent) && HerdAnimal.herdOf(animal) == HerdAnimal.herdOf(parent)) return;
		parent = null;
		info.setReturnValue(false);
	}
}
