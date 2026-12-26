package ecology.client;

import ecology.Ecology;
import net.minecraft.client.model.QuadrupedModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.MeshTransformer;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

/** Placeholder shape: humped back, hair to the knees, low head with horns that drop and turn up. */
public class MuskoxModel extends QuadrupedModel<LivingEntityRenderState> {
	public static final ModelLayerLocation ADULT = new ModelLayerLocation(Ecology.id("muskox"), "main");
	public static final ModelLayerLocation CALF = new ModelLayerLocation(Ecology.id("muskox_calf"), "main");

	public MuskoxModel(ModelPart root) {
		super(root);
	}

	public static LayerDefinition createAdult() {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();
		root.addOrReplaceChild("body", CubeListBuilder.create()
				.texOffs(0, 0).addBox(-7, -8, -12, 14, 15, 24)
				.texOffs(0, 39).addBox(-6, -11, -11, 12, 3, 12), PartPose.offset(0, 11, 0));
		root.addOrReplaceChild("head", CubeListBuilder.create()
				.texOffs(76, 0).addBox(-4, -4, -9, 8, 10, 9)
				.texOffs(76, 19).addBox(-5, -5, -7, 10, 2, 5)
				.texOffs(106, 19).addBox(-7, -4, -6, 2, 7, 3)
				.texOffs(106, 19).addBox(5, -4, -6, 2, 7, 3)
				.texOffs(106, 29).addBox(-8, 1, -8, 2, 2, 3)
				.texOffs(106, 29).addBox(6, 1, -8, 2, 2, 3), PartPose.offset(0, 9, -11));
		CubeListBuilder leg = CubeListBuilder.create().texOffs(48, 39).addBox(-2, 0, -2, 4, 8, 4);
		root.addOrReplaceChild("right_hind_leg", leg, PartPose.offset(-4, 16, 8));
		root.addOrReplaceChild("left_hind_leg", leg, PartPose.offset(4, 16, 8));
		root.addOrReplaceChild("right_front_leg", leg, PartPose.offset(-4, 16, -7));
		root.addOrReplaceChild("left_front_leg", leg, PartPose.offset(4, 16, -7));
		return LayerDefinition.create(mesh, 128, 64);
	}

	public static LayerDefinition createCalf() {
		return createAdult().apply(MeshTransformer.scaling(0.5F));
	}
}
