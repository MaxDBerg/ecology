package ecology.mixin;

import ecology.Ecology;
import ecology.entity.AlarmGoal;
import ecology.entity.BaitGoal;
import ecology.entity.Domestic;
import ecology.entity.GroupGoal;
import ecology.entity.HerdAnimal;
import ecology.entity.HerdGoal;
import ecology.entity.HomeGoal;
import ecology.entity.PackGoal;
import ecology.entity.Stress;
import ecology.herd.Alarm;
import ecology.herd.Herd;
import ecology.herd.Pack;
import ecology.species.Species;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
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
	private @Nullable Pack pack;
	@Unique
	private boolean learned;
	@Unique
	private long strayUntil;
	@Unique
	private @Nullable Alarm alarm;
	/** Blocks at which it notices a hunter that is after its kind. */
	@Unique
	private double notices;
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
		notices = species.notices();
		Animal self = (Animal) (Object) this;
		goalSelector.addGoal(0, new AlarmGoal(self, species.flees()));
		goalSelector.addGoal(3, new HerdGoal(self));
		species.bait().ifPresent(bait -> goalSelector.addGoal(3, new BaitGoal(self, bait.value())));
		goalSelector.addGoal(4, new HomeGoal(self));
		goalSelector.addGoal(5, new Stress.Restless(self));
		goalSelector.addGoal(5, new GroupGoal(self, species.travel().length()));
	}

	@Override
	public @Nullable Pack ecology$pack() {
		return pack;
	}

	@Override
	public void ecology$setPack(@Nullable Pack pack) {
		this.pack = pack;
	}

	@Override
	public void ecology$learnToHunt() {
		// a tame one has no pack, so there it does nothing
		goalSelector.addGoal(6, new PackGoal((Animal) (Object) this));
		AttributeInstance range = getAttribute(Attributes.FOLLOW_RANGE);
		if (range != null && !range.hasModifier(Ecology.id("pack"))) {
			range.addTransientModifier(new AttributeModifier(Ecology.id("pack"), 24, AttributeModifier.Operation.ADD_VALUE));
		}
	}

	@Override
	public @Nullable Alarm ecology$alarm() {
		return alarm;
	}

	@Override
	public void ecology$setAlarm(@Nullable Alarm alarm) {
		this.alarm = alarm;
	}

	@Inject(method = "aiStep", at = @At("TAIL"))
	private void ecology$watch(CallbackInfo info) {
		if (!learned || !(level() instanceof ServerLevel level)) return;
		Animal self = (Animal) (Object) this;
		if (herd == null) Stress.tick(level, self);
		if ((tickCount + getId()) % 20 != 0) return;
		if (Alarm.of(self) != null) return;
		for (Mob mob : level.getEntitiesOfClass(Mob.class, getBoundingBox().inflate(notices), m -> m.getTarget() != null && m.getTarget().getType() == getType())) {
			Alarm.raise(level, self, mob);
			return;
		}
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

	/** Where people take a domesticated animal, that becomes home. Where a wolf chases it does not. */
	@Inject(method = "aiStep", at = @At("TAIL"))
	private void ecology$moved(CallbackInfo info) {
		if (level().isClientSide() || tickCount % 20 != 0) return;
		Animal self = (Animal) (Object) this;
		if (!Domestic.is(self)) return;
		var home = Domestic.home(self);
		if (home == null || isLeashed() || isPassenger() || isVehicle() || home.distSqr(blockPosition()) > 256 * 256) Domestic.settle(self);
	}

	@Override
	public boolean shouldBeSaved() {
		return herd == null && pack == null && super.shouldBeSaved();
	}

	@Override
	public void onRemoval(Entity.RemovalReason reason) {
		super.onRemoval(reason);
		if (herd != null) herd.lost((Animal) (Object) this);
		if (pack != null) pack.lost((Animal) (Object) this);
	}
}
