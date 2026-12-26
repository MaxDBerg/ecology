package ecology.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RouteTest {
	@Test
	void measuresAlongCorners() {
		Route r = new Route(List.of(new Point(0, 0), new Point(10, 0), new Point(10, 20)));
		assertEquals(30, r.length());
		assertEquals(new Point(10, 5), r.pointAt(15));
		assertEquals(new Point(0, 0), r.pointAt(-5));
		assertEquals(new Point(10, 20), r.pointAt(99));
		assertEquals(15, r.nearest(new Point(12, 5), 0, 30));
	}

	@Test
	void singlePointRouteStaysPut() {
		Route r = new Route(List.of(new Point(3, 4)));
		assertEquals(0, r.length());
		assertEquals(new Point(3, 4), r.pointAt(7));
	}

	@Test
	void goesAroundHardGround() {
		Route.Ground lake = (fx, fz, x, z) -> Math.abs(x - 200) < 40 && Math.abs(z) < 100 ? 50 : 1;
		Route r = Route.plan(new Point(0, 0), new Point(400, 0), 16, lake);
		for (double s = 0; s < r.length(); s++) {
			Point p = r.pointAt(s);
			assertTrue(!(Math.abs(p.x() - 200) < 30 && Math.abs(p.z()) < 90), "walks through the lake at " + p);
		}
		assertEquals(new Point(400, 0), r.corners().getLast());
	}

	@Test
	void crossesARiverItCannotAvoid() {
		Route r = Route.plan(new Point(0, 0), new Point(400, 0), 16, (fx, fz, x, z) -> Math.abs(x - 200) < 16 ? 10 : 1);
		assertTrue(r.length() < 460, "detour of " + r.length());
	}

	@Test
	void givesUpToAStraightLineWhenFar() {
		Route r = Route.plan(new Point(0, 0), new Point(1_000_000, 0), 16, (fx, fz, x, z) -> 3);
		assertEquals(2, r.corners().size());
	}

	@Test
	void spliceReplacesOnlyTheMiddle() {
		Route r = new Route(List.of(new Point(0, 0), new Point(50, 0), new Point(100, 0)));
		Route detour = new Route(List.of(new Point(20, 0), new Point(40, 30), new Point(60, 0)));
		Route s = r.splice(20, 60, detour);
		assertEquals(List.of(new Point(0, 0), new Point(20, 0), new Point(40, 30), new Point(60, 0), new Point(100, 0)), s.corners());
		assertEquals(r.pointAt(15), s.pointAt(15));
	}

	@Test
	void findsTheGapInAWall() {
		Route r = Route.plan(new Point(0, 0), new Point(40, 0), 1, (fx, fz, x, z) -> x == 20 && z != 12 ? 60 : 1);
		assertEquals(12, r.pointAt(r.nearest(new Point(20.5, 12.5), 0, r.length())).z(), 1);
	}

	@Test
	void walkingRhythmMatchesAverage() {
		Travel t = new Travel(1.2, 40, 40, 14, 4, 0);
		double walked = 0;
		for (int s = 0; s < 800; s++) if (t.walking(s)) walked += t.walkSpeed();
		assertEquals(t.averageSpeed() * 800, walked, 1e-6);
	}
}
