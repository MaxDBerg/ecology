package ecology.core;

/** A place on the map. Height is left out: it is only known where chunks are loaded. */
public record Point(double x, double z) {
	public double distance(Point o) {
		return Math.hypot(x - o.x, z - o.z);
	}

	/** Distance the way chunk loading measures it: a square around the player. */
	public double squareDistance(Point o) {
		return Math.max(Math.abs(x - o.x), Math.abs(z - o.z));
	}

	public Point lerp(Point o, double t) {
		return new Point(x + (o.x - x) * t, z + (o.z - z) * t);
	}

	public Point plus(double dx, double dz) {
		return new Point(x + dx, z + dz);
	}
}
