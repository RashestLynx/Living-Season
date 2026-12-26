package dev.livingfurniture.client;

import dev.livingfurniture.block.ModBlocks;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.renderer.entity.NoopRenderer;

public class LivingFurnitureClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		EntityRendererRegistry.register(ModBlocks.SEAT, NoopRenderer::new);
		ColdDoors.register();
	}
}
