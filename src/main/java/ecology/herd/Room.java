package ecology.herd;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * The ground an animal can walk to from where it stands, up to a limit, by the game's own rules for walking. If the
 * limit is not reached, the animal is shut in: by a fence, by walls, or by nature.
 */
public final class Room {
	/** Enough ground to call it free. */
	private static final int LIMIT = 600, REACH = 32;

	private final LongOpenHashSet ground = new LongOpenHashSet();
	private boolean open;
	private int dry, sky;
	private boolean fenced;

	private Room() {
	}

	static Room around(ServerLevel level, Mob animal) {
		Room room = new Room();
		BlockPos middle = animal.blockPosition();
		WalkNodeEvaluator rules = new WalkNodeEvaluator();
		rules.setCanFloat(true);
		rules.prepare(new PathNavigationRegion(level, middle.offset(-REACH, -REACH, -REACH), middle.offset(REACH, REACH, REACH)), animal);
		try {
			ArrayDeque<Node> open = new ArrayDeque<>();
			Node[] next = new Node[32];
			Node start = rules.getStart();
			open.add(start);
			room.ground.add(BlockPos.asLong(start.x, start.y, start.z));
			while (!open.isEmpty()) {
				Node node = open.poll();
				room.count(level, node);
				if (room.ground.size() >= LIMIT || Math.abs(node.x - middle.getX()) >= REACH - 2 || Math.abs(node.z - middle.getZ()) >= REACH - 2) {
					room.open = true;
					break;
				}
				int n = rules.getNeighbors(next, node);
				for (int i = 0; i < n; i++) {
					if (next[i].costMalus >= 0 && room.ground.add(BlockPos.asLong(next[i].x, next[i].y, next[i].z))) open.add(next[i]);
				}
			}
			// those still waiting were reached as well
			for (Node node : open) room.count(level, node);
		} finally {
			rules.done();
		}
		return room;
	}

	private void count(ServerLevel level, Node node) {
		BlockPos pos = new BlockPos(node.x, node.y, node.z);
		if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) return;
		dry++;
		// leaves let enough light through
		if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, node.x, node.z) <= node.y + 1) sky++;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			BlockState state = level.getBlockState(pos.relative(d));
			fenced |= state.is(BlockTags.FENCES) || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.WALLS) || state.is(BlockTags.DOORS);
		}
	}

	/** Whether there is a way out. */
	public boolean open() {
		return open;
	}

	/** Shut in by something people build. */
	public boolean penned() {
		return !open && fenced;
	}

	/** Blocks of ground without water, counted up to the limit. */
	public int dry() {
		return dry;
	}

	public double sky() {
		return dry == 0 ? 0 : (double) sky / dry;
	}

	public boolean contains(Entity e) {
		BlockPos p = e.blockPosition();
		for (int up = -2; up <= 1; up++) {
			for (int i = 0; i < 9; i++) {
				if (ground.contains(BlockPos.asLong(p.getX() + i % 3 - 1, p.getY() + up, p.getZ() + i / 3 - 1))) return true;
			}
		}
		return false;
	}
}
