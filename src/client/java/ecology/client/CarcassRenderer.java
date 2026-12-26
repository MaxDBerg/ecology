package ecology.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.math.Axis;
import ecology.Ecology;
import ecology.entity.Carcass;
import ecology.herd.Carcasses.Stage;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.storage.TagValueInput;
import org.jspecify.annotations.Nullable;

/** Draws the animal itself lying on its side, darker once it spoils, and in the end its bones. */
public class CarcassRenderer extends EntityRenderer<Carcass, CarcassRenderer.State> {
	/** Colour an animal is mixed with. */
	public static final RenderStateDataKey<Integer> TINT = RenderStateDataKey.create(() -> "ecology carcass tint");
	private static final int SPOILED = 0xFF8C8A5E;
	private static final Identifier BONES = Ecology.id("textures/entity/skeleton.png");

	public static class State extends EntityRenderState {
		@Nullable LivingEntityRenderState body;
		float yaw, raise, size;
	}

	/** The animals that lend their looks. They are never in the world. */
	private final Map<Carcass, LivingEntity> bodies = new WeakHashMap<>();
	private final ModelPart skeleton;

	public CarcassRenderer(EntityRendererProvider.Context context) {
		super(context);
		skeleton = context.bakeLayer(SkeletonModel.LAYER);
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(Carcass carcass, State state, float partialTicks) {
		super.extractRenderState(carcass, state, partialTicks);
		state.yaw = carcass.getYRot();
		state.body = null;
		var animal = carcass.animal();
		if (animal == null) return;
		// a cow is 0.9 wide and 1.4 high
		state.size = (animal.getWidth() + animal.getHeight()) / 2.3F * (carcass.young() ? 0.5F : 1);
		if (carcass.stage() == Stage.SKELETON) return;
		LivingEntity body = bodies.computeIfAbsent(carcass, CarcassRenderer::body);
		if (body == null) return;
		body.snapTo(carcass.getX(), carcass.getY(), carcass.getZ(), state.yaw, 0);
		body.yBodyRot = body.yBodyRotO = body.yHeadRot = body.yHeadRotO = state.yaw;
		if (!(entityRenderDispatcher.extractEntity(body, partialTicks) instanceof LivingEntityRenderState lying)) return;
		float lies = carcass.falls() ? Math.min((carcass.tickCount + partialTicks) / 14, 1) : 1;
		lying.deathTime = 1 + lies * 20;
		lying.hasRedOverlay = false;
		lying.nameTag = null;
		lying.lightCoords = state.lightCoords;
		lying.setData(TINT, carcass.stage() == Stage.SPOILED ? SPOILED : -1);
		// turned around its feet, half of it would be in the ground
		state.raise = animal.getWidth() * (carcass.young() ? 0.5F : 1) * 0.33F * lies;
		state.body = lying;
	}

	private static @Nullable LivingEntity body(Carcass carcass) {
		if (!(carcass.animal().create(carcass.level(), EntitySpawnReason.LOAD) instanceof LivingEntity body)) return null;
		// some models look different for each id
		body.setId(carcass.getId());
		try {
			body.load(TagValueInput.create(ProblemReporter.DISCARDING, carcass.registryAccess(), TagParser.parseCompoundFully(carcass.looks())));
		} catch (CommandSyntaxException e) {
			Ecology.LOGGER.warn("Carcass with unreadable looks {}", carcass.looks());
		}
		if (body instanceof Animal animal) animal.setBaby(carcass.young());
		return body;
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
		pose.pushPose();
		if (state.body != null) {
			pose.translate(0, state.raise, 0);
			submitBody(state.body, pose, collector, camera);
		} else if (state.size > 0) {
			pose.rotateDegrees(Axis.YP, 180 - state.yaw);
			pose.scale(state.size, state.size, state.size);
			collector.submitModelPart(skeleton, pose, RenderTypes.entityCutout(BONES), state.lightCoords, OverlayTexture.NO_OVERLAY, null);
		}
		pose.popPose();
		super.submit(state, pose, collector, camera);
	}

	@SuppressWarnings("unchecked")
	private void submitBody(LivingEntityRenderState body, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
		((EntityRenderer<?, LivingEntityRenderState>) (EntityRenderer<?, ?>) entityRenderDispatcher.getRenderer(body)).submit(body, pose, collector, camera);
	}
}
