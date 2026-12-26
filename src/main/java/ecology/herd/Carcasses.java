package ecology.herd;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import ecology.Ecology;
import ecology.core.Point;
import ecology.entity.Carcass;
import ecology.entity.EcologyEntities;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.TagValueOutput;
import org.jspecify.annotations.Nullable;

/**
 * What is left where hunters killed something. Each is a record that grows older everywhere; near a player it is also an
 * entity that shows it. Herds stay away from places where several lie.
 */
public final class Carcasses extends SavedData {
	/** Days of the game until it is spoiled, then a skeleton, then gone. */
	public static final double FRESH = 1, SPOILED = 2.5, SKELETON = 12.5;
	/** So many lying this close to a place make it dangerous. */
	private static final int SEVERAL = 2;
	private static final double AROUND = 64;
	private static final double SHOWN = 128;
	/** What decides how an animal looks, of all that Minecraft saves of it. */
	private static final Set<String> LOOKS = Set.of("variant", "Variant", "Color", "Sheared");

	public enum Stage {
		FRESH, SPOILED, SKELETON
	}

	/** One of them. */
	public static final class Remains {
		private static final Codec<Remains> CODEC = RecordCodecBuilder.create(i -> i.group(
				UUIDUtil.CODEC.fieldOf("id").forGetter(r -> r.id),
				BuiltInRegistries.ENTITY_TYPE.byNameCodec().fieldOf("animal").forGetter(r -> r.animal),
				CompoundTag.CODEC.optionalFieldOf("looks", new CompoundTag()).forGetter(r -> r.looks),
				Codec.BOOL.optionalFieldOf("young", false).forGetter(r -> r.young),
				Codec.DOUBLE.fieldOf("x").forGetter(r -> r.x),
				Codec.DOUBLE.optionalFieldOf("y").forGetter(r -> Optional.ofNullable(r.y)),
				Codec.DOUBLE.fieldOf("z").forGetter(r -> r.z),
				Codec.FLOAT.optionalFieldOf("yaw", 0F).forGetter(r -> r.yaw),
				Codec.LONG.fieldOf("died").forGetter(r -> r.died),
				Codec.INT.optionalFieldOf("taken", 0).forGetter(r -> r.taken)
		).apply(i, (id, animal, looks, young, x, y, z, yaw, died, taken) -> new Remains(id, animal, looks, young, x, y.orElse(null), z, yaw, died, taken)));

		public final UUID id;
		public final EntityType<?> animal;
		public final CompoundTag looks;
		public final boolean young;
		private double x, z;
		/** Not known if nobody was there to see the ground. */
		private @Nullable Double y;
		public final float yaw;
		/** By the clock of {@link Herds}. Something that eats from it makes it older. */
		private long died;
		/** Pieces that people cut off. */
		private int taken;

		private Remains(UUID id, EntityType<?> animal, CompoundTag looks, boolean young, double x, @Nullable Double y, double z, float yaw, long died, int taken) {
			this.id = id;
			this.animal = animal;
			this.looks = looks;
			this.young = young;
			this.x = x;
			this.y = y;
			this.z = z;
			this.yaw = yaw;
			this.died = died;
			this.taken = taken;
		}

		public Point at() {
			return new Point(x, z);
		}

		public double days(long now) {
			return (double) (now - died) / Herds.DAY;
		}

		public Stage stage(long now) {
			double days = days(now);
			return days < FRESH ? Stage.FRESH : days < SPOILED ? Stage.SPOILED : Stage.SKELETON;
		}

		/** Large animals give two pieces, others one. */
		public boolean cut() {
			int most = !young && animal.getWidth() >= 0.9F && animal.getHeight() >= 1.35F ? 2 : 1;
			if (taken >= most) return false;
			taken++;
			return true;
		}

		/** How many were cut off so far. */
		public int pieces() {
			return taken;
		}

		/** A fox or a day passes: there is less of it. */
		public void older(double days) {
			died -= (long) (days * Herds.DAY);
		}
	}

	private static final Codec<Carcasses> CODEC = RecordCodecBuilder.create(i -> i.group(
			Remains.CODEC.listOf().fieldOf("carcasses").forGetter(c -> c.all)
	).apply(i, Carcasses::new));
	private static final SavedDataType<Carcasses> TYPE = new SavedDataType<>(Ecology.id("carcasses"), Carcasses::new, CODEC, null);

	private final List<Remains> all;
	private final Map<UUID, Carcass> shown = new HashMap<>();

	private Carcasses() {
		this(List.of());
	}

	private Carcasses(List<Remains> all) {
		this.all = new ArrayList<>(all);
	}

	public static Carcasses of(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	public List<Remains> all() {
		return List.copyOf(all);
	}

	/** A hunter killed this animal: it lies where it fell, and there is nothing else left of it. */
	public void leave(ServerLevel level, Animal victim) {
		TagValueOutput data = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, victim.registryAccess());
		victim.saveWithoutId(data);
		Remains remains = new Remains(UUID.randomUUID(), victim.getType(), looks(data.buildResult()), victim.isBaby(),
				victim.getX(), victim.getY(), victim.getZ(), victim.yBodyRot, Herds.of(level).now(), 0);
		all.add(remains);
		show(level, remains);
		victim.discard();
		setDirty();
	}

	/** The same for one that was only a record. */
	void leave(ServerLevel level, EntityType<?> animal, Member victim, Point at) {
		var random = level.getRandom();
		all.add(new Remains(UUID.randomUUID(), animal, victim.data().map(Carcasses::looks).orElseGet(CompoundTag::new), victim.age() < 0,
				at.x() + random.nextInt(17) - 8, null, at.z() + random.nextInt(17) - 8, random.nextFloat() * 360, Herds.of(level).now(), 0));
		setDirty();
	}

	private static CompoundTag looks(CompoundTag data) {
		CompoundTag looks = new CompoundTag();
		for (String key : LOOKS) if (data.contains(key)) looks.put(key, data.get(key));
		return looks;
	}

	/** Whether several died near here. */
	public boolean dangerous(Point p) {
		int near = 0;
		for (Remains r : all) if (r.at().distance(p) < AROUND && ++near >= SEVERAL) return true;
		return false;
	}

	void second(ServerLevel level, long now) {
		if (all.isEmpty()) return;
		all.removeIf(r -> {
			if (r.days(now) < SKELETON) return false;
			gone(r);
			return true;
		});
		shown.values().removeIf(Carcass::isRemoved);
		for (Remains r : all) if (!shown.containsKey(r.id)) show(level, r);
		setDirty();
	}

	/** Nothing is left of it. */
	public void remove(Remains remains) {
		all.remove(remains);
		gone(remains);
		setDirty();
	}

	/** For tests. */
	public void remove(Predicate<Remains> which) {
		all().stream().filter(which).forEach(this::remove);
	}

	private void gone(Remains remains) {
		Carcass entity = shown.remove(remains.id);
		if (entity != null) entity.discard();
	}

	private void show(ServerLevel level, Remains r) {
		if (Herds.playerDistance(level, r.at()) > SHOWN) return;
		int x = Mth.floor(r.x), z = Mth.floor(r.z);
		if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null || !level.isPositionEntityTicking(new BlockPos(x, level.getSeaLevel(), z))) return;
		if (r.y == null) r.y = (double) level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		Carcass entity = EcologyEntities.CARCASS.create(level, EntitySpawnReason.LOAD);
		if (entity == null) return;
		entity.of(r, r.days(Herds.of(level).now()) * Herds.DAY < 2);
		entity.snapTo(r.x, r.y, r.z, r.yaw, 0);
		if (level.addFreshEntity(entity)) shown.put(r.id, entity);
	}

	/** It rolled down a slope, or the block below it was taken away. */
	public void moved(Remains r, double x, double y, double z) {
		r.x = x;
		r.y = y;
		r.z = z;
	}
}
