package dev.livingseasons.client;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.core.Tornado;
import dev.livingseasons.net.SeasonPayload;
import dev.livingseasons.net.TornadoPayload;
import dev.livingseasons.world.Spoilage;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

public class LivingSeasonsClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		BlockRenderLayerMap.putBlock(ModBlocks.SNOWY_GRASS, ChunkSectionLayer.CUTOUT);
		BlockRenderLayerMap.putBlock(ModBlocks.FLOODWATER, ChunkSectionLayer.CUTOUT);
		BlockRenderLayerMap.putBlock(ModBlocks.WILDFIRE, ChunkSectionLayer.CUTOUT);
		BlockRenderLayerMap.putBlock(ModBlocks.THIN_ICE, ChunkSectionLayer.TRANSLUCENT);
		SeasonColors.register();
		WarmthBar.register();
		ColdBoxDoors.register();
		FrostModel.register();

		var particles = ParticleFactoryRegistry.getInstance();
		particles.register(LivingSeasons.DRIFTING_LEAF, SeasonParticles.Leaf::provider);
		particles.register(LivingSeasons.SNOW_STREAK, SeasonParticles.Streak::provider);
		particles.register(LivingSeasons.WIND_LINE, SeasonParticles.WindLine::provider);
		particles.register(LivingSeasons.MIST, SeasonParticles.Mist::provider);
		particles.register(LivingSeasons.FOOTPRINT, Footprints.Print::provider);
		particles.register(LivingSeasons.SNOW_POWDER, SeasonParticles.Powder::provider);

		particles.register(LivingSeasons.FUNNEL, Funnel.Ring::provider);
		particles.register(LivingSeasons.DEBRIS, Funnel.Debris::provider);

		ClientPlayNetworking.registerGlobalReceiver(TornadoPayload.TYPE, (payload, context) -> {
			if (!Minecraft.getInstance().hasSingleplayerServer()) Tornado.current = payload.tornado();
		});
		ClientPlayNetworking.registerGlobalReceiver(SeasonPayload.TYPE, (payload, context) -> {
			// In singleplayer the server thread already keeps the shared clock up to date.
			if (Minecraft.getInstance().hasSingleplayerServer()) return;
			SeasonClock.current = payload.clock();
			Spoilage.now = payload.food();
		});
		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			Long until = stack.get(Spoilage.SPOILS);
			if (until == null) return;
			double days = (until - Spoilage.now) / 24000.0;
			var text = days < 1 ? Component.translatable("living_seasons.food.today") : Component.translatable("living_seasons.food.days", (int) Math.ceil(days));
			lines.add(text.withStyle(days < 1 ? ChatFormatting.RED : days < 3 ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
		});
		// A "Seasons" button under the pause menu. On someone else's server the settings are theirs, so it stays hidden.
		ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
			if (!(screen instanceof PauseScreen pause) || !pause.showsPauseMenu() || !mc.hasSingleplayerServer()) return;
			var buttons = Screens.getButtons(screen);
			int bottom = buttons.stream().filter(b -> b instanceof Button).mapToInt(b -> b.getY() + b.getHeight()).max().orElse(height / 2);
			buttons.add(Button.builder(Component.translatable("living_seasons.settings.button"), b -> mc.setScreen(new SeasonScreen(screen)))
				.bounds(width / 2 - 102, Math.min(bottom + 4, height - 20), 204, 20).build());
		});
		ClientTickEvents.END_WORLD_TICK.register(level -> {
			Minecraft mc = Minecraft.getInstance();
			if (mc.isPaused()) return;
			if (!mc.hasSingleplayerServer()) SeasonClock.current = SeasonClock.current.advance(1);
			Tornado t = Tornado.current;
			if (t != null && !mc.hasSingleplayerServer()) Tornado.current = t.over() ? null : t.older();
			SeasonColors.refresh(mc, level);
			Ambience.tick(mc, level);
			Funnel.show(mc, level);
			WindSound.keepPlaying(mc, level);
		});
	}
}
