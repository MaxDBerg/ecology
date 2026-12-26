package ecology.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ecology.entity.HerdAnimal;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A wolf alone does not choose large prey, its pack does. Small animals it catches when it is hungry. */
@Mixin(Wolf.class)
abstract class WolfMixin extends TamableAnimal {
	private WolfMixin(EntityType<? extends TamableAnimal> type, Level level) {
		super(type, level);
	}

	/** Not even in anger does one leave the hunt to fight a muskox by itself. */
	@Override
	public boolean canAttack(LivingEntity target) {
		var pack = ((HerdAnimal) this).ecology$pack();
		return super.canAttack(target) && (pack == null || !(target instanceof Animal prey) || pack.allows(prey));
	}

	@ModifyExpressionValue(method = "registerGoals", at = @At(value = "FIELD",
			target = "Lnet/minecraft/world/entity/animal/wolf/Wolf;PREY_SELECTOR:Lnet/minecraft/world/entity/ai/targeting/TargetingConditions$Selector;"))
	private TargetingConditions.Selector ecology$onlyWhenHungry(TargetingConditions.Selector any) {
		return (target, level) -> {
			var pack = ((HerdAnimal) this).ecology$pack();
			return pack != null && target instanceof Animal prey && pack.snacks(level, prey);
		};
	}
}
