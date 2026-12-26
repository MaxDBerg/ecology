package ecology.herd;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import ecology.Ecology;
import ecology.core.Point;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** What /ecology show sends to a player twice a second: the herds around, what they are up to and where they want to go. */
public record HerdView(List<Entry> herds) implements CustomPacketPayload {
	/** A height nobody knows here; the player's game looks at its own land. */
	public static final double NO_HEIGHT = -10_000;
	private static final double RANGE = 400;
	private static final int EVERY = 10;
	private static final Set<UUID> WATCHING = new HashSet<>();

	/**
	 * @param text    lines to show above it
	 * @param color   red, green and blue, by what it is doing
	 * @param members ids of its animals while they are in the world
	 * @param low     corner of the box around them
	 * @param way     where it wants to go, from where it is
	 * @param pasture middle of the land it grazes on while it rests
	 */
	public record Entry(List<String> text, int color, List<Integer> members, Vec3 low, Vec3 high, List<Vec3> way, Optional<Vec3> pasture, double pastureSize) {
		private static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.STRING.listOf().fieldOf("text").forGetter(Entry::text),
				Codec.INT.fieldOf("color").forGetter(Entry::color),
				Codec.INT.listOf().fieldOf("members").forGetter(Entry::members),
				Vec3.CODEC.fieldOf("low").forGetter(Entry::low),
				Vec3.CODEC.fieldOf("high").forGetter(Entry::high),
				Vec3.CODEC.listOf().fieldOf("way").forGetter(Entry::way),
				Vec3.CODEC.optionalFieldOf("pasture").forGetter(Entry::pasture),
				Codec.DOUBLE.fieldOf("pasture_size").forGetter(Entry::pastureSize)
		).apply(i, Entry::new));

		public boolean loaded() {
			return !members.isEmpty();
		}
	}

	public static final Type<HerdView> TYPE = new Type<>(Ecology.id("herds"));

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().registerLarge(TYPE,
				ByteBufCodecs.fromCodecWithRegistries(Entry.CODEC.listOf().xmap(HerdView::new, HerdView::herds)), 1 << 20);
		ServerPlayConnectionEvents.DISCONNECT.register((connection, server) -> WATCHING.remove(connection.player.getUUID()));
	}

	@Override
	public Type<HerdView> type() {
		return TYPE;
	}

	/** Returns whether the player sees the herds from now on. */
	static boolean toggle(ServerPlayer player) {
		if (WATCHING.add(player.getUUID())) return true;
		WATCHING.remove(player.getUUID());
		if (ServerPlayNetworking.canSend(player, TYPE)) ServerPlayNetworking.send(player, new HerdView(List.of()));
		return false;
	}

	static void tick(ServerLevel level, List<Herd> herds, List<Pack> packs) {
		if (WATCHING.isEmpty() || level.getGameTime() % EVERY != 0) return;
		for (ServerPlayer player : level.players()) {
			if (!WATCHING.contains(player.getUUID()) || !ServerPlayNetworking.canSend(player, TYPE)) continue;
			Point here = new Point(player.getX(), player.getZ());
			ServerPlayNetworking.send(player, new HerdView(Stream.concat(
					herds.stream().filter(h -> h.size() > 0 && h.centre().distance(here) < RANGE).map(h -> h.view(level)),
					packs.stream().filter(p -> p.size() > 0 && p.at().distance(here) < RANGE).map(Pack::view)).toList()));
		}
	}
}
