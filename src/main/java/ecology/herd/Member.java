package ecology.herd;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/**
 * One animal of a herd as it is written down.
 *
 * @param data     the animal as Minecraft saves it: colour, health, name and so on; empty before it first appears
 * @param age      ticks until adult, negative while a calf, as Minecraft counts it
 * @param position where it last stood; only used if the herd has not moved on since
 */
public record Member(Optional<CompoundTag> data, int age, Vec3 position, float yaw) {
	public static final Codec<Member> CODEC = RecordCodecBuilder.create(i -> i.group(
			CompoundTag.CODEC.optionalFieldOf("data").forGetter(Member::data),
			Codec.INT.optionalFieldOf("age", 0).forGetter(Member::age),
			Vec3.CODEC.fieldOf("position").forGetter(Member::position),
			Codec.FLOAT.optionalFieldOf("yaw", 0F).forGetter(Member::yaw)
	).apply(i, Member::new));

	Member older(int ticks) {
		return age < 0 ? new Member(data, Math.min(age + ticks, 0), position, yaw) : this;
	}
}
