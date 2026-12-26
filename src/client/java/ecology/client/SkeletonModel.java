package ecology.client;

import ecology.Ecology;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;

/** The bones of a four-legged animal lying on its side, as large as a cow. Up is up here, unlike in the game's own models. */
final class SkeletonModel {
	static final ModelLayerLocation LAYER = new ModelLayerLocation(Ecology.id("skeleton"), "main");

	private SkeletonModel() {
	}

	static LayerDefinition create() {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();
		root.addOrReplaceChild("spine", CubeListBuilder.create().texOffs(0, 0).addBox(-6, 1, -8, 2, 2, 17), PartPose.ZERO);
		for (int i = 0; i < 5; i++) {
			float z = -6 + i * 2.6F, tall = i == 0 || i == 4 ? 4 : 5.5F;
			// up from the spine, over the top and down again
			root.addOrReplaceChild("rib" + i, CubeListBuilder.create()
					.texOffs(40, 0).addBox(-5.5F, 2, z, 1, tall, 1)
					.texOffs(40, 8).addBox(-5.5F, 2 + tall, z, 8, 1, 1)
					.texOffs(46, 0).addBox(1.7F, 3.5F, z, 1, tall - 1.5F, 1)
					.texOffs(40, 11).addBox(-5, 0, z, 7, 1, 1), PartPose.ZERO);
		}
		root.addOrReplaceChild("hip", CubeListBuilder.create().texOffs(22, 0).addBox(-5, 0, 7, 4, 4, 3), PartPose.ZERO);
		root.addOrReplaceChild("skull", CubeListBuilder.create()
				.texOffs(0, 20).addBox(-2.5F, 0, -6, 5, 5, 6)
				.texOffs(24, 20).addBox(-1.5F, 0, -10, 3, 3, 4), PartPose.offsetAndRotation(-5, 0, -10, 0, 0.35F, 0));
		leg(root, "front1", -5.5F, 0.15F);
		leg(root, "front2", -3.5F, -0.25F);
		leg(root, "hind1", 7, -0.2F);
		leg(root, "hind2", 9, 0.25F);
		return LayerDefinition.create(mesh, 64, 32);
	}

	private static void leg(PartDefinition root, String name, float z, float turn) {
		root.addOrReplaceChild(name, CubeListBuilder.create().texOffs(40, 14).addBox(0, 0, -0.75F, 7, 1.5F, 1.5F).texOffs(40, 18).addBox(7, 0, -0.5F, 5, 1, 1),
				PartPose.offsetAndRotation(0, 0, z, 0, turn, 0));
	}
}
