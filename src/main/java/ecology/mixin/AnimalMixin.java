package ecology.mixin;

import ecology.Ecology;
import ecology.entity.BaitGoal;
import ecology.entity.Domestic;
import ecology.entity.GroupGoal;
import ecology.entity.HerdAnimal;
import ecology.entity.HerdGoal;
import ecology.entity.HomeGoal;
import ecology.herd.Herd;
import ecology.species.Species;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Animal.class)
abstract class AnimalMixin extends AgeableMob implements HerdAnimal {
	@Unique
	private @Nullable Herd herd;
	@Unique
	private boolean learned;
	@Unique
	private long strayUntil;
	@Shadow
	private @Nullable EntityReference<ServerPlayer> loveCause;

	private AnimalMixin(EntityType<? extends AgeableMob> type, Level level) {
		super(type, level);
	}

	@Override
	public @Nullable Herd ecology$herd() {
		return herd;
	}

	@Override
	public void ecology$setHerd(@Nullable Herd herd) {
		this.herd = herd;
		// herds cross whole landscapes: up steps with snow on them, through rivers, around large obstacles
		atLeast(Attributes.STEP_HEIGHT, 1.13);
		atLeast(Attributes.WATER_MOVEMENT_EFFICIENCY, 1);
		atLeast(Attributes.FOLLOW_RANGE, 32);
	}

	@Unique
	private void atLeast(Holder<Attribute> attribute, double value) {
		AttributeInstance instance = getAttribute(attribute);
		if (instance == null) return;
		instance.removeModifier(Ecology.id("herd"));
		if (herd != null && instance.getBaseValue() < value) {
			instance.addOrUpdateTransientModifier(new AttributeModifier(Ecology.id("herd"), value - instance.getBaseValue(),
					AttributeModifier.Operation.ADD_VALUE));
		}
	}

	@Override
	public void ecology$learn(Species species) {
		if (learned) return;
		learned = true;
		Animal self = (Animal) (Object) this;
		goalSelector.addGoal(3, new HerdGoal(self));
		species.bait().ifPresent(bait -> goalSelector.addGoal(3, new BaitGoal(self, bait.value())));
		goalSelector.addGoal(4, new HomeGoal(self));
		goalSelector.addGoal(5, new GroupGoal(self, species.travel().length()));
	}

	@Override
	public void ecology$stray(long until) {
		strayUntil = until;
	}

	@Override
	public long ecology$strayUntil() {
		return strayUntil;
	}

	@Inject(method = "finalizeSpawnChildFromBreeding", at = @At("HEAD"))
	private void ecology$bred(ServerLevel level, Animal partner, @Nullable AgeableMob offspring, CallbackInfo info) {
		if (loveCause != null && learned) Domestic.bred((Animal) (Object) this, partner, offspring);
	}

	/** Where people take a domesticated animal, that becomes home. */
	@Inject(method = "aiStep", at = @At("TAIL"))
	private void ecology$moved(CallbackInfo info) {
		if (level().isClientSide() || tickCount % 20 != 0) return;
		Animal self = (Animal) (Object) this;
		if (!Domestic.is(self)) return;
		var home = Domestic.home(self);
		if (home == null || isLeashed() || isPassenger() || isVehicle() || home.distSqr(blockPosition()) > 64 * 64) Domestic.settle(self);
	}

	@Override
	public boolean shouldBeSaved() {
		return herd == null && super.shouldBeSaved();
	}

	@Override
	public void onRemoval(Entity.RemovalReason reason) {
		super.onRemoval(reason);
		if (herd != null) herd.lost((Animal) (Object) this);
	}
}
