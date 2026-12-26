package ecology.entity;

import ecology.herd.Carcasses;
import ecology.herd.Carcasses.Remains;
import ecology.herd.Carcasses.Stage;
import ecology.herd.Herds;
import ecology.herd.Pack;
import ecology.herd.Packs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Shows one of the {@link Carcasses} and lets people cut something off it. The record is what gets saved, not this. */
public class Carcass extends Entity {
	private static final EntityDataAccessor<String> ANIMAL = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<String> LOOKS = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<Boolean> YOUNG = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Boolean> FALLS = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Integer> STAGE = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.INT);
	/** Blocks at which a pack notices that somebody takes from its prey. */
	private static final double GUARDED = 16;

	private @Nullable Remains remains;

	public Carcass(EntityType<? extends Carcass> type, Level level) {
		super(type, level);
	}

	/** @param falls whether it dies right now, so that it falls over */
	public void of(Remains remains, boolean falls) {
		this.remains = remains;
		entityData.set(ANIMAL, BuiltInRegistries.ENTITY_TYPE.getKey(remains.animal).toString());
		entityData.set(LOOKS, remains.looks.toString());
		entityData.set(YOUNG, remains.young);
		entityData.set(FALLS, falls);
		if (level() instanceof ServerLevel level) entityData.set(STAGE, remains.stage(Herds.of(level).now()).ordinal());
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder data) {
		data.define(ANIMAL, "");
		data.define(LOOKS, "{}");
		data.define(YOUNG, false);
		data.define(FALLS, false);
		data.define(STAGE, 0);
	}

	public @Nullable EntityType<?> animal() {
		Identifier id = Identifier.tryParse(entityData.get(ANIMAL));
		return id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
	}

	public String looks() {
		return entityData.get(LOOKS);
	}

	public boolean young() {
		return entityData.get(YOUNG);
	}

	public boolean falls() {
		return entityData.get(FALLS);
	}

	public Stage stage() {
		return Stage.values()[entityData.get(STAGE)];
	}

	public @Nullable Remains remains() {
		return remains;
	}

	@Override
	public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
		super.onSyncedDataUpdated(accessor);
		if (ANIMAL.equals(accessor) || YOUNG.equals(accessor)) refreshDimensions();
	}

	@Override
	public EntityDimensions getDimensions(Pose pose) {
		EntityType<?> animal = animal();
		if (animal == null) return super.getDimensions(pose);
		float part = young() ? 0.5F : 1;
		return EntityDimensions.scalable(Math.max(animal.getWidth(), animal.getHeight() * 0.8F) * part, Math.max(animal.getWidth() * 0.7F * part, 0.25F));
	}

	@Override
	protected double getDefaultGravity() {
		return 0.04;
	}

	@Override
	public void tick() {
		super.tick();
		if (!(level() instanceof ServerLevel level) || remains == null) return;
		if (!onGround() || tickCount % 20 == 0) {
			applyGravity();
			if (isInWater()) setDeltaMovement(getDeltaMovement().multiply(0.8, 0.8, 0.8));
			move(MoverType.SELF, getDeltaMovement());
			if (onGround()) setDeltaMovement(Vec3.ZERO);
			Carcasses.of(level).moved(remains, getX(), getY(), getZ());
		}
		if (tickCount % 20 == 0) entityData.set(STAGE, remains.stage(Herds.of(level).now()).ordinal());
	}

	@Override
	public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
		if (!(level() instanceof ServerLevel level) || remains == null) return InteractionResult.SUCCESS;
		ItemStack tool = player.getItemInHand(hand);
		switch (stage()) {
			case FRESH -> {
				if (!tool.is(ItemTags.SWORDS) && !tool.is(ItemTags.AXES)) return say(player, "tool");
				anger(level, player);
				List<ItemStack> pieces = remains.cut() ? meat(level) : List.of();
				if (pieces.isEmpty()) return say(player, "nothing");
				// meat first, then the skin if there is one
				boolean meat = remains.pieces() == 1;
				ItemStack piece = pieces.stream().filter(p -> p.has(DataComponents.FOOD) == meat).findFirst().orElse(pieces.getFirst());
				spawnAtLocation(level, piece.copyWithCount(1));
				tool.hurtAndBreak(1, player, hand.asEquipmentSlot());
				playSound(SoundEvents.SHEEP_SHEAR, 0.7F, 0.7F);
			}
			case SPOILED -> {
				if (!remains.cut()) return say(player, "nothing");
				spawnAtLocation(level, new ItemStack(Items.ROTTEN_FLESH));
				playSound(SoundEvents.SLIME_SQUISH, 0.6F, 0.8F);
			}
			case SKELETON -> {
				spawnAtLocation(level, new ItemStack(Items.BONE, remains.young ? 1 : 1 + random.nextInt(getBbWidth() > 1 ? 3 : 2)));
				playSound(SoundEvents.SKELETON_HURT, 0.8F, 0.7F);
				Carcasses.of(level).remove(remains);
			}
		}
		return InteractionResult.SUCCESS;
	}

	private static InteractionResult say(Player player, String what) {
		player.sendOverlayMessage(Component.translatable("message.ecology.carcass." + what));
		return InteractionResult.SUCCESS;
	}

	/** The same things the animal drops when a person kills it. */
	private List<ItemStack> meat(ServerLevel level) {
		if (!(remains.animal.create(level, EntitySpawnReason.LOAD) instanceof LivingEntity animal)) return List.of();
		animal.snapTo(getX(), getY(), getZ());
		List<ItemStack> pieces = new ArrayList<>();
		animal.getLootTable().ifPresent(table -> animal.dropFromLootTable(level, level.damageSources().generic(), true, table, stack -> {
			if (!stack.isEmpty()) pieces.add(stack);
		}));
		return pieces;
	}

	/** Those who eat here do not share. */
	private void anger(ServerLevel level, Player player) {
		for (Pack pack : Packs.of(level).all()) pack.defend(this, player, GUARDED);
	}

	@Override
	public boolean isPickable() {
		return true;
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
		return false;
	}

	@Override
	public boolean shouldBeSaved() {
		return false;
	}

	@Override
	protected void readAdditionalSaveData(ValueInput input) {
	}

	@Override
	protected void addAdditionalSaveData(ValueOutput output) {
	}
}
