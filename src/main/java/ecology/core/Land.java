package ecology.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * The world divided into squares, each with room for one herd. A square becomes known when its middle is generated;
 * land that is not known counts as inhabited, as nobody has looked yet.
 */
public final class Land {
	public static final int CHUNKS = 6, BLOCKS = CHUNKS * 16;

	/** For every known square the second in which a herd was last there, or in which it became known. */
	private final Map<Long, Long> known = new HashMap<>();
	private final List<Long> order = new ArrayList<>();

	public static long square(int x, int z) {
		return (long) x << 32 | z & 0xFFFFFFFFL;
	}

	public static int x(long square) {
		return (int) (square >> 32);
	}

	public static int z(long square) {
		return (int) square;
	}

	public static long of(Point p) {
		return square(Math.floorDiv((int) Math.floor(p.x()), BLOCKS), Math.floorDiv((int) Math.floor(p.z()), BLOCKS));
	}

	/** The square a chunk belongs to if it is the middle of one, otherwise nothing. */
	public static OptionalLong middleOf(int chunkX, int chunkZ) {
		if (Math.floorMod(chunkX, CHUNKS) != CHUNKS / 2 || Math.floorMod(chunkZ, CHUNKS) != CHUNKS / 2) return OptionalLong.empty();
		return OptionalLong.of(square(Math.floorDiv(chunkX, CHUNKS), Math.floorDiv(chunkZ, CHUNKS)));
	}

	public static Point middle(long square) {
		return new Point(x(square) * (double) BLOCKS + BLOCKS / 2.0 + 8, z(square) * (double) BLOCKS + BLOCKS / 2.0 + 8);
	}

	/** Squares from one to the other, diagonals counting as one. */
	public static int steps(long a, long b) {
		return Math.max(Math.abs(x(a) - x(b)), Math.abs(z(a) - z(b)));
	}

	/** Returns false if it was known already. */
	public boolean discover(long square, long now) {
		if (known.putIfAbsent(square, now) != null) return false;
		order.add(square);
		return true;
	}

	public void inhabited(long square, long now) {
		known.computeIfPresent(square, (s, before) -> Math.max(before, now));
	}

	public boolean isKnown(long square) {
		return known.containsKey(square);
	}

	public long lastInhabited(long square) {
		return known.getOrDefault(square, 0L);
	}

	public int size() {
		return order.size();
	}

	public long any(RandomGenerator random) {
		return order.get(random.nextInt(order.size()));
	}

	/** Known squares without a herd at most this many steps away, nearest first. */
	public List<Long> free(long from, int reach, Set<Long> taken) {
		List<Long> free = new ArrayList<>();
		for (int steps = 1; steps <= reach; steps++) {
			for (long s : ring(from, steps)) if (isKnown(s) && !taken.contains(s)) free.add(s);
		}
		return free;
	}

	/** The nearest square nobody has seen. */
	public OptionalLong unknown(long from, int least, int reach) {
		for (int steps = least; steps <= reach; steps++) {
			for (long s : ring(from, steps)) if (!isKnown(s)) return OptionalLong.of(s);
		}
		return OptionalLong.empty();
	}

	private static List<Long> ring(long from, int steps) {
		List<Long> ring = new ArrayList<>();
		for (int dx = -steps; dx <= steps; dx++) {
			for (int dz = -steps; dz <= steps; dz++) {
				if (Math.max(Math.abs(dx), Math.abs(dz)) == steps) ring.add(square(x(from) + dx, z(from) + dz));
			}
		}
		return ring;
	}

	/** Square and time, one after the other, for saving. */
	public long[] write() {
		long[] all = new long[order.size() * 2];
		for (int i = 0; i < order.size(); i++) {
			all[i * 2] = order.get(i);
			all[i * 2 + 1] = known.get(order.get(i));
		}
		return all;
	}

	/** Up to version 0.5 squares were twice as wide: each becomes four. */
	public static Land readWide(long[] all) {
		Land land = new Land();
		for (int i = 0; i + 1 < all.length; i += 2) {
			for (int part = 0; part < 4; part++) land.discover(square(x(all[i]) * 2 + part % 2, z(all[i]) * 2 + part / 2), all[i + 1]);
		}
		return land;
	}

	public static Land read(long[] all) {
		Land land = new Land();
		for (int i = 0; i + 1 < all.length; i += 2) land.discover(all[i], all[i + 1]);
		return land;
	}
}
