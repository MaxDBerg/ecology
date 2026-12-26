package ecology.client;

import ecology.entity.EcologyEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.client.core.registries.BuiltInClientRegistries;

public class EcologyClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ModelLayerRegistry.registerModelLayer(MuskoxModel.ADULT, MuskoxModel::createAdult);
		ModelLayerRegistry.registerModelLayer(MuskoxModel.CALF, MuskoxModel::createCalf);
		EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, EcologyEntities.MUSKOX, MuskoxRenderer::new);
	}
}
