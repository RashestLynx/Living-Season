package dev.livingdeer.client;

import dev.livingdeer.LivingDeer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

public class LivingDeerClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		EntityModelLayerRegistry.registerModelLayer(DeerRenderer.DEER_LAYER, DeerGeometry::deer);
		EntityModelLayerRegistry.registerModelLayer(DeerRenderer.REINDEER_LAYER, DeerGeometry::reindeer);
		EntityRendererRegistry.register(LivingDeer.DEER, DeerRenderer::deer);
		EntityRendererRegistry.register(LivingDeer.REINDEER, DeerRenderer::reindeer);
	}
}
