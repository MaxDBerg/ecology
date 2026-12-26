package ecology.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LandTest {
	@Test
	void everySquareHasOneMiddleChunkAndItLiesInside() {
		int middles = 0;
		for (int x = -36; x < 36; x++) {
			for (int z = -36; z < 36; z++) {
				var square = Land.middleOf(x, z);
				if (square.isEmpty()) continue;
				middles++;
				assertEquals(square.getAsLong(), Land.of(new Point(x * 16 + 8, z * 16 + 8)));
				assertEquals(new Point(x * 16 + 8, z * 16 + 8), Land.middle(square.getAsLong()));
			}
		}
		assertEquals(144, middles);
	}

	@Test
	void coordinatesSurviveNegativeNumbers() {
		for (int x : new int[] {-70000, -1, 0, 1, 70000}) {
			for (int z : new int[] {-70000, -1, 0, 1, 70000}) {
				assertEquals(x, Land.x(Land.square(x, z)));
				assertEquals(z, Land.z(Land.square(x, z)));
			}
		}
	}

	@Test
	void onlyKnownLandWithoutHerdsIsFree() {
		Land land = new Land();
		long here = Land.square(0, 0), full = Land.square(1, 0), free = Land.square(-1, 1), far = Land.square(5, 0);
		for (long s : List.of(here, full, free, far)) assertTrue(land.discover(s, 10));
		assertFalse(land.discover(here, 20));
		assertEquals(List.of(free), land.free(here, 3, Set.of(here, full)));
		assertEquals(1, Land.steps(here, land.unknown(here, 1, 4).getAsLong()));
	}

	@Test
	void wideSquaresOfOlderWorldsCoverTheSameLand() {
		Land land = Land.readWide(new long[] {Land.square(-1, 2), 30});
		assertEquals(4, land.size());
		for (Point p : List.of(new Point(-1, 385), new Point(-191, 575), new Point(-1, 575), new Point(-191, 385))) assertEquals(30, land.lastInhabited(Land.of(p)));
		assertFalse(land.isKnown(Land.of(new Point(1, 385))));
	}

	@Test
	void savedAndReadBack() {
		Land land = new Land();
		land.discover(Land.square(-3, 9), 5);
		land.inhabited(Land.square(-3, 9), 70);
		land.inhabited(Land.square(1, 1), 70);
		Land again = Land.read(land.write());
		assertEquals(1, again.size());
		assertEquals(70, again.lastInhabited(Land.square(-3, 9)));
	}
}
