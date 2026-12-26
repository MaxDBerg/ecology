package ecology.client;

import com.mojang.blaze3d.vertex.PoseStack;
import ecology.Ecology;
import ecology.entity.EcologyEntities;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;

/** The yellow tags on both sides of a domesticated animal's head. */
public class EarTag<S extends LivingEntityRenderState, M extends EntityModel<S>> extends RenderLayer<S, M> {
	public static final RenderStateDataKey<Boolean> WORN = RenderStateDataKey.create(() -> "ecology ear tag");
	static final ModelLayerLocation LAYER = new ModelLayerLocation(Ecology.id("ear_tag"), "main");
	private static final Identifier TEXTURE = Ecology.id("textures/entity/ear_tag.png");

	/** Where the tag hangs, in sixteenths of a block from the point the head turns around: out from the middle, down, back. */
	private record Place(float out, float down, float back) {
	}

	private record Places(Place adult, Place young) {
	}

	private static final Map<EntityType<?>, Places> PLACES = Map.of(
			EcologyEntities.MUSKOX, new Places(new Place(4, 1, -2), new Place(4, 1, -2)),
			EntityTypes.COW, new Places(new Place(4, -2, -3), new Place(3, -3, -3)),
			EntityTypes.SHEEP, new Places(new Place(3.6F, -2, -3), new Place(2.8F, -3, -1.5F)),
			EntityTypes.PIG, new Places(new Place(4, -3, -4), new Place(3.5F, -3, -2.5F)),
			EntityTypes.CHICKEN, new Places(new Place(2, -5, -1), new Place(2, -5, -1)),
			EntityTypes.HORSE, new Places(new Place(3, -10, 2), new Place(3, -9, -1)));

	private final Places places;
	private final ModelPart tag;

	private EarTag(RenderLayerParent<S, M> parent, Places places, ModelPart tag) {
		super(parent);
		this.places = places;
		this.tag = tag;
	}

	static LayerDefinition create() {
		MeshDefinition mesh = new MeshDefinition();
		mesh.getRoot().addOrReplaceChild("tag", CubeListBuilder.create().texOffs(0, 0).addBox(-0.2F, 0, -0.75F, 0.4F, 2, 1.5F), PartPose.ZERO);
		return LayerDefinition.create(mesh, 16, 16);
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	static void register(EntityType<? extends LivingEntity> type, LivingEntityRenderer<?, ?, ?> renderer,
			LivingEntityRenderLayerRegistrationCallback.RegistrationHelper helper, EntityRendererProvider.Context context) {
		Places places = PLACES.get(type);
		if (places != null) helper.register(new EarTag(renderer, places, context.bakeLayer(LAYER)));
	}

	@Override
	public void submit(PoseStack pose, SubmitNodeCollector collector, int light, S state, float yRot, float xRot) {
		if (state.isInvisible || !state.getDataOrDefault(WORN, false)) return;
		ModelPart root = getParentModel().root();
		// chicks have no head of their own
		String head = root.hasChild("head") ? "head" : "head_parts";
		if (!root.hasChild(head)) return;
		Place place = state.isBaby ? places.young : places.adult;
		pose.pushPose();
		root.translateAndRotate(pose);
		root.getChild(head).translateAndRotate(pose);
		for (int side = -1; side <= 1; side += 2) {
			pose.pushPose();
			pose.translate(side * (place.out + 0.2F) / 16, place.down / 16, place.back / 16);
			collector.submitModelPart(tag, pose, RenderTypes.entityCutout(TEXTURE), light, LivingEntityRenderer.getOverlayCoords(state, 0), null);
			pose.popPose();
		}
		pose.popPose();
	}
}
