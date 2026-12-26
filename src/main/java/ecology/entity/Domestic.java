package ecology.entity;

import com.mojang.serialization.Codec;
import ecology.Ecology;
import ecology.herd.Herds;
import ecology.herd.Need;
import java.util.EnumSet;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.cow.AbstractCow;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/**
 * Animals that belong to people. They never join a wild herd, stay around their home without a fence, and only breed
 * when a player feeds them.
 */
public final class Domestic {
	/** Times a player must have bred an animal before it counts as domesticated. Its young do from birth. */
	private static final int TRUST = 2;

	/** The ear tag; the client needs to know, to draw it. */
	public static final AttachmentType<Boolean> TAGGED = AttachmentRegistry.create(Ecology.id("domesticated"),
			b -> b.persistent(Codec.BOOL).syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.all()));
	private static final AttachmentType<BlockPos> HOME = AttachmentRegistry.createPersistent(Ecology.id("home"), BlockPos.CODEC);
	private static final AttachmentType<Integer> BRED = AttachmentRegistry.createPersistent(Ecology.id("times_bred"), Codec.INT);
	/** Came with a village. Set while the land is generated, when nothing can be sent to players yet. */
	private static final AttachmentType<Boolean> VILLAGE = AttachmentRegistry.createPersistent(Ecology.id("village"), Codec.BOOL);

	private Domestic() {
	}

	public static void register() {
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
				level instanceof ServerLevel server && entity instanceof Animal animal && !player.isSpectator()
						? interact(server, player, hand, animal) : InteractionResult.PASS);
	}

	public static boolean is(Entity animal) {
		return animal.getAttachedOrElse(TAGGED, false);
	}

	public static void make(Animal animal) {
		animal.setAttached(TAGGED, true);
		settle(animal);
	}

	/** From now on this is home. */
	public static void settle(Animal animal) {
		animal.setAttached(HOME, animal.blockPosition());
	}

	public static @Nullable BlockPos home(Animal animal) {
		return animal.getAttached(HOME);
	}

	public static void fromVillage(Animal animal) {
		animal.setAttached(VILLAGE, true);
	}

	/** Called when an animal enters the world. */
	public static void entered(Animal animal) {
		if (animal.removeAttached(VILLAGE) != null) make(animal);
	}

	/** A player bred these two. */
	public static void bred(Animal parent, Animal partner, @Nullable Entity young) {
		if (young instanceof Animal calf) make(calf);
		for (Animal a : new Animal[] {parent, partner}) {
			int times = a.getAttachedOrElse(BRED, 0) + 1;
			a.setAttached(BRED, times);
			if (times >= TRUST && !is(a)) make(a);
		}
	}

	/** Feeding in poor conditions is refused, so no food is wasted. A closer look tells what is wrong. */
	private static InteractionResult interact(ServerLevel level, Player player, InteractionHand hand, Animal animal) {
		var species = Herds.speciesOf(level, animal);
		if (species.isEmpty()) return InteractionResult.PASS;
		ItemStack held = player.getItemInHand(hand);
		if (player.isShiftKeyDown() && hand == InteractionHand.MAIN_HAND && held.isEmpty()) {
			MutableComponent text = Component.empty().append(animal.getDisplayName()).append(": ");
			if (is(animal)) text.append(Component.translatable("ecology.domesticated")).append(", ");
			player.sendOverlayMessage(text.append(Need.describe(Need.missing(level, animal, species.get()))));
			return InteractionResult.PASS;
		}
		if (animal instanceof AbstractCow && !animal.isBaby() && held.is(Items.BUCKET) && Stress.is(animal)) {
			player.sendOverlayMessage(Component.translatable("ecology.no_milk", animal.getDisplayName()));
			return InteractionResult.FAIL;
		}
		if (!wouldBreed(animal, held)) return InteractionResult.PASS;
		EnumSet<Need> missing = Need.missing(level, animal, species.get());
		if (missing.isEmpty()) return InteractionResult.PASS;
		player.sendOverlayMessage(Component.translatable("ecology.no_calves", animal.getDisplayName(), Need.describe(missing)));
		level.sendParticles(ParticleTypes.SMOKE, animal.getX(), animal.getY(1), animal.getZ(), 6, 0.3, 0.2, 0.3, 0.01);
		return InteractionResult.FAIL;
	}

	private static boolean wouldBreed(Animal animal, ItemStack food) {
		if (animal.getAge() != 0 || !animal.canFallInLove()) return false;
		// horses eat much, but only this makes them breed
		if (animal instanceof AbstractHorse horse) {
			return horse.isTamed() && (food.is(Items.GOLDEN_CARROT) || food.is(Items.GOLDEN_APPLE) || food.is(Items.ENCHANTED_GOLDEN_APPLE));
		}
		return animal.isFood(food);
	}
}
