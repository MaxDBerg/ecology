package ecology.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** A path over the map, measured in blocks from its start. Holds corner points only. */
public final class Route {
	private static final int MAX_CELLS = 30_000;

	private final List<Point> corners;
	private final double[] at;

	public Route(List<Point> corners) {
		if (corners.isEmpty()) throw new IllegalArgumentException("empty route");
		this.corners = List.copyOf(corners);
		at = new double[corners.size()];
		for (int i = 1; i < at.length; i++) at[i] = at[i - 1] + corners.get(i - 1).distance(corners.get(i));
	}

	public List<Point> corners() {
		return corners;
	}

	public double length() {
		return at[at.length - 1];
	}

	public Point pointAt(double progress) {
		if (progress <= 0) return corners.getFirst();
		if (progress >= length()) return corners.getLast();
		int i = segment(progress);
		return corners.get(i).lerp(corners.get(i + 1), (progress - at[i]) / (at[i + 1] - at[i]));
	}

	/** Progress of the route point nearest to p, looking only between two progress values. */
	public double nearest(Point p, double from, double to) {
		double best = Math.clamp(from, 0, length());
		double bestDistance = Double.MAX_VALUE;
		for (double s = best; s <= Math.min(to, length()); s += 1) {
			double d = pointAt(s).distance(p);
			if (d < bestDistance) {
				bestDistance = d;
				best = s;
			}
		}
		return best;
	}

	private int segment(double progress) {
		int i = 0;
		while (i < at.length - 2 && at[i + 1] <= progress) i++;
		return i;
	}

	/** This route with the stretch between two progress values replaced by another way there. */
	public Route splice(double from, double to, Route middle) {
		List<Point> points = new ArrayList<>();
		for (int i = 0; i < at.length && at[i] < from; i++) points.add(corners.get(i));
		points.addAll(middle.corners);
		for (int i = 0; i < at.length; i++) if (at[i] > to) points.add(corners.get(i));
		return new Route(points);
	}

	/** How hard it is to step from one block position to a neighbouring one. 1 = easy; must be at least 1. */
	@FunctionalInterface
	public interface Ground {
		double cost(int fromX, int fromZ, int x, int z);
	}

	/**
	 * Cheapest way from one point to another. Falls back to a straight line if the search gets too big.
	 *
	 * @param size blocks per step: large for long routes over unseen land, 1 over known ground
	 */
	public static Route plan(Point from, Point to, int size, Ground ground) {
		Cell start = Cell.of(from, size), goal = Cell.of(to, size);
		if (start.equals(goal)) return new Route(List.of(from, to));

		Map<Cell, Cell> cameFrom = new HashMap<>();
		Map<Cell, Double> cost = new HashMap<>();
		PriorityQueue<Step> open = new PriorityQueue<>();
		cost.put(start, 0.0);
		open.add(new Step(start, start.distance(goal), 0));

		while (!open.isEmpty() && cost.size() < MAX_CELLS) {
			Step step = open.poll();
			Cell cell = step.cell;
			if (step.cost > cost.get(cell)) continue;
			if (cell.equals(goal)) return new Route(straighten(from, to, goal, cameFrom, size));
			for (int dx = -1; dx <= 1; dx++) {
				for (int dz = -1; dz <= 1; dz++) {
					if (dx == 0 && dz == 0) continue;
					Cell next = new Cell(cell.x + dx, cell.z + dz);
					double hard = ground.cost(cell.blockX(size), cell.blockZ(size), next.blockX(size), next.blockZ(size));
					double total = step.cost + Math.hypot(dx, dz) * hard;
					if (total < cost.getOrDefault(next, Double.MAX_VALUE)) {
						cost.put(next, total);
						cameFrom.put(next, cell);
						open.add(new Step(next, total + next.distance(goal), total));
					}
				}
			}
		}
		return new Route(List.of(from, to));
	}

	/** Cell path to corner points, dropping points in the middle of a straight run. */
	private static List<Point> straighten(Point from, Point to, Cell goal, Map<Cell, Cell> cameFrom, int size) {
		List<Cell> cells = new ArrayList<>();
		for (Cell c = goal; c != null; c = cameFrom.get(c)) cells.add(c);
		Collections.reverse(cells);
		List<Point> points = new ArrayList<>();
		points.add(from);
		for (int i = 1; i < cells.size() - 1; i++) {
			Cell a = cells.get(i - 1), b = cells.get(i), c = cells.get(i + 1);
			if (b.x - a.x != c.x - b.x || b.z - a.z != c.z - b.z) {
				points.add(new Point(b.blockX(size) + 0.5, b.blockZ(size) + 0.5));
			}
		}
		points.add(to);
		return points;
	}

	private record Step(Cell cell, double estimate, double cost) implements Comparable<Step> {
		@Override
		public int compareTo(Step other) {
			return Double.compare(estimate, other.estimate);
		}
	}

	private record Cell(int x, int z) {
		static Cell of(Point p, int size) {
			return new Cell(Math.floorDiv((int) Math.floor(p.x()), size), Math.floorDiv((int) Math.floor(p.z()), size));
		}

		int blockX(int size) {
			return x * size + size / 2;
		}

		int blockZ(int size) {
			return z * size + size / 2;
		}

		double distance(Cell o) {
			return Math.hypot(x - o.x, z - o.z);
		}
	}
}
