package ecology.core;

/**
 * How a species travels. The same numbers drive both forms of a herd: loaded animals walk in bouts,
 * an unloaded herd moves at the average those bouts add up to.
 *
 * @param walkSpeed    blocks per second while walking
 * @param walkSeconds  length of one stretch of walking
 * @param pauseSeconds length of the grazing stop after it
 * @param length       blocks from the front of a moving herd to its back
 * @param width        blocks animals keep to either side of the trail
 * @param lostPer1000Blocks chance for each animal to be left behind on 1000 blocks of travel
 */
public record Travel(double walkSpeed, int walkSeconds, int pauseSeconds, double length, double width,
                     double lostPer1000Blocks) {
	public double averageSpeed() {
		return walkSpeed * walkSeconds / (walkSeconds + pauseSeconds);
	}

	/** Whether a herd with this clock is in the walking part of its rhythm. */
	public boolean walking(long second) {
		return Math.floorMod(second, (long) (walkSeconds + pauseSeconds)) < walkSeconds;
	}
}
