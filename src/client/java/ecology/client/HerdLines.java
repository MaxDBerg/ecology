package ecology.client;

import ecology.herd.HerdView;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Draws what {@link HerdView} tells: a box around each herd, its state above it and a line to where it wants to go. */
public final class HerdLines {
	private static List<HerdView.Entry> herds = List.of();

	private HerdLines() {
	}

	static void register() {
		ClientPlayNetworking.registerGlobalReceiver(HerdView.TYPE, (view, context) -> herds = view.herds());
		ClientTickEvents.END_CLIENT_TICK.register(HerdLines::draw);
	}

	/** For tests. */
	public static List<HerdView.Entry> shown() {
		return herds;
	}

	private static void draw(Minecraft game) {
		if (game.level == null || game.player == null) {
			herds = List.of();
			return;
		}
		for (HerdView.Entry herd : herds) {
			int color = 0xFF000000 | herd.color(), faint = 0x90000000 | herd.color();
			Vec3 top;
			if (herd.loaded()) {
				AABB box = null;
				for (int id : herd.members()) {
					Entity animal = game.level.getEntity(id);
					if (animal == null) continue;
					Gizmos.cuboid(animal.getBoundingBox(), GizmoStyle.stroke(faint, 1.5F)).setAlwaysOnTop();
					box = box == null ? animal.getBoundingBox() : box.minmax(animal.getBoundingBox());
				}
				if (box == null) box = new AABB(herd.low(), herd.high());
				Gizmos.cuboid(box.inflate(0.4), GizmoStyle.stroke(color, 3)).setAlwaysOnTop();
				top = new Vec3((box.minX + box.maxX) / 2, box.maxY + 1.2, (box.minZ + box.maxZ) / 2);
			} else {
				// only a record: a pole where its animals would be
				Vec3 foot = onGround(game, herd.low());
				top = foot.add(0, 14, 0);
				Gizmos.line(foot, top, color, 3).setAlwaysOnTop();
			}
			// readable from afar as well
			float scale = (float) Math.clamp(top.distanceTo(game.player.getEyePosition()) / 11, 0.6, 36.0);
			// stacked upwards on the screen, not in the world, so that lines stay apart when seen from above
			Vec3 up = game.player.getUpVector(1);
			for (int i = 0; i < herd.text().size(); i++) {
				Vec3 at = top.add(up.scale((herd.text().size() - i) * scale * 0.68));
				Gizmos.billboardText(herd.text().get(i), at, TextGizmo.Style.forColorAndCentered(i == 0 ? 0xFFFFFFFF : color).withScale(scale)).setAlwaysOnTop();
			}
			way(game, herd.way(), color);
			herd.pasture().ifPresent(p -> Gizmos.circle(onGround(game, p).add(0, 0.2, 0), (float) herd.pastureSize(), GizmoStyle.stroke(faint, 1.5F)));
		}
	}

	private static void way(Minecraft game, List<Vec3> way, int color) {
		Vec3 last = null;
		for (int i = 0; i < way.size(); i++) {
			Vec3 at = onGround(game, way.get(i)).add(0, 0.4, 0);
			if (last != null) {
				if (i == way.size() - 1) Gizmos.arrow(last, at, color, 4).setAlwaysOnTop();
				else Gizmos.line(last, at, color, 4).setAlwaysOnTop();
			}
			last = at;
		}
		if (last != null && way.size() > 1) Gizmos.circle(last, 1.5F, GizmoStyle.stroke(color, 3)).setAlwaysOnTop();
	}

	private static Vec3 onGround(Minecraft game, Vec3 p) {
		if (p.y > HerdView.NO_HEIGHT) return p;
		int x = Mth.floor(p.x), z = Mth.floor(p.z);
		double y = game.level.hasChunk(x >> 4, z >> 4) ? game.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) : game.player.getY();
		return new Vec3(p.x, y, p.z);
	}
}
