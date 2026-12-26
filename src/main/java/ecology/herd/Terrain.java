package ecology.herd;

import ecology.core.Point;
import ecology.core.Route;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/** The real ground, for the part of a route that is loaded. */
final class Terrain {
	private static final int MAX_NODES = 4000, REACH = 96;

	private final ServerLevel level;
	private final Map<Long, Integer> trail = new HashMap<>();

	Terrain(ServerLevel level) {
		this.level = level;
	}

	/** hasChunk also says yes to land that is still being generated, and reading that freezes the game until it is done. */
	private boolean ready(int chunkX, int chunkZ) {
		return level.getChunkSource().getChunkNow(chunkX, chunkZ) != null;
	}

	boolean known(Point p) {
		return ready(Mth.floor(p.x()) >> 4, Mth.floor(p.z()) >> 4);
	}

	/**
	 * Where a big animal's feet are when it stands at x, z. It covers two by two blocks, as in the game's own path
	 * finding, so the highest of the four counts. A trunk or a wall shows up as a very high place.
	 */
	int height(Point p) {
		return height(Mth.floor(p.x()), Mth.floor(p.z()));
	}

	int height(int x, int z) {
		return Math.max(Math.max(column(x, z), column(x + 1, z)), Math.max(column(x, z + 1), column(x + 1, z + 1)));
	}

	private int column(int x, int z) {
		if (!ready(x >> 4, z >> 4)) return level.getMinY();
		return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
	}

	/** Low branches: leaves are not part of the height, but an animal cannot walk through them. */
	private boolean overgrown(int x, int z, int feet) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < 8; i++) {
			pos.set(x + (i & 1), feet + (i >> 1 & 1), z + (i >> 2));
			if (ready(pos.getX() >> 4, pos.getZ() >> 4) && level.getBlockState(pos).is(BlockTags.LEAVES)) return true;
		}
		return false;
	}

	boolean water(int x, int z) {
		return !level.getFluidState(new BlockPos(x, column(x, z) - 1, z)).isEmpty();
	}

	/** A place up to 24 blocks to either side of the goal that saves climbing and swimming. */
	Point levelGround(Point from, Point goal) {
		double distance = Math.max(from.distance(goal), 1);
		double sideX = -(goal.z() - from.z()) / distance, sideZ = (goal.x() - from.x()) / distance;
		int start = height(Mth.floor(from.x()), Mth.floor(from.z()));
		Point best = goal;
		double least = Double.MAX_VALUE;
		for (int side = -24; side <= 24; side += 4) {
			Point p = goal.plus(sideX * side, sideZ * side);
			if (!known(p)) continue;
			int x = Mth.floor(p.x()), z = Mth.floor(p.z());
			double cost = Math.abs(height(x, z) - start) + 0.3 * Math.abs(side) + (water(x, z) ? 20 : 0) + (overgrown(x, z, height(x, z)) ? 40 : 0);
			if (cost < least) {
				least = cost;
				best = p;
			}
		}
		return best;
	}

	/**
	 * The way over real ground, found by the game's own path finding with an animal of this herd as the measure,
	 * so every step is one the animals can take. Ends short of the goal if the goal cannot be reached.
	 */
	Route plan(Mob scout, Point from, Point to, boolean last) {
		int y = footing(from);
		scout.snapTo(from.x(), y, from.z(), 0, 0);
		scout.setOnGround(true);
		WalkNodeEvaluator rules = new WalkNodeEvaluator();
		rules.setCanFloat(true);
		BlockPos start = BlockPos.containing(from.x(), y, from.z());
		BlockPos goal = BlockPos.containing(to.x(), height(to), to.z());
		PathNavigationRegion region = new PathNavigationRegion(level, start.offset(-REACH, -REACH, -REACH), start.offset(REACH, REACH, REACH));
		Path path = new PathFinder(rules, MAX_NODES).findPath(region, scout, Set.of(goal), REACH * 2, 1, 1);
		if (path == null || path.getNodeCount() < 2 || !path.canReach() && path.getNodeCount() < 8 && from.distance(to) > 8) {
			// the end of the journey may be close and still out of reach: then this is far enough
			if (last && from.distance(to) < 40) return new Route(List.of(from));
			// shut in, for example below a cliff: go straight up it, and let the herd lift those that cannot follow
			return new Route(List.of(from, to));
		}
		List<Point> points = new ArrayList<>();
		points.add(from);
		for (int i = 1; i < path.getNodeCount(); i++) {
			Node node = path.getNode(i);
			points.add(new Point(node.x + 0.5, node.z + 0.5));
			trail.put(BlockPos.asLong(node.x, 0, node.z), node.y);
		}
		return new Route(points);
	}

	boolean surveyed(Point p) {
		return trail.containsKey(BlockPos.asLong(Mth.floor(p.x()), 0, Mth.floor(p.z())));
	}

	/** Height of an animal's feet on the trail; next to it, a good guess. */
	int footing(Point p) {
		Integer y = trail.get(BlockPos.asLong(Mth.floor(p.x()), 0, Mth.floor(p.z())));
		return y != null ? y : height(p);
	}

	/** Whether an animal can walk beside the trail here rather than on it. */
	boolean sameGround(Point trail, Point beside) {
		if (!known(trail) || !known(beside)) return false;
		int x = Mth.floor(beside.x()), z = Mth.floor(beside.z());
		return !water(x, z) && !overgrown(x, z, height(x, z)) && Math.abs(height(x, z) - footing(trail)) <= 1;
	}
}
