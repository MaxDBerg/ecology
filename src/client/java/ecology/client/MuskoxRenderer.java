package ecology.client;

import com.mojang.blaze3d.vertex.PoseStack;
import ecology.Ecology;
import ecology.entity.Muskox;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;

public class MuskoxRenderer extends MobRenderer<Muskox, LivingEntityRenderState, MuskoxModel> {
	private static final Identifier TEXTURE = Ecology.id("textures/entity/muskox.png");

	private final MuskoxModel adult;
	private final MuskoxModel calf;

	public MuskoxRenderer(EntityRendererProvider.Context context) {
		super(context, new MuskoxModel(context.bakeLayer(MuskoxModel.ADULT)), 0.9F);
		adult = model;
		calf = new MuskoxModel(context.bakeLayer(MuskoxModel.CALF));
	}

	@Override
	public void submit(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
		model = state.isBaby ? calf : adult;
		super.submit(state, pose, collector, camera);
	}

	@Override
	public Identifier getTextureLocation(LivingEntityRenderState state) {
		return TEXTURE;
	}

	@Override
	public LivingEntityRenderState createRenderState() {
		return new LivingEntityRenderState();
	}
}
