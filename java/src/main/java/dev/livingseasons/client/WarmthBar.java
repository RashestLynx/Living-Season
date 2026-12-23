package dev.livingseasons.client;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.item.Warmth;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudStatusBarHeightRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/** Ten little flames above the hunger bar, shown only while you are cold. */
public class WarmthBar {
	private static final Identifier ID = LivingSeasons.id("warmth_bar");
	private static final Identifier FULL = LivingSeasons.id("hud/warmth_full"), HALF = LivingSeasons.id("hud/warmth_half"), EMPTY = LivingSeasons.id("hud/warmth_empty");

	private static boolean shown(Player p) {
		return p != null && !p.isCreative() && !p.isSpectator() && Warmth.left(p) < 1;
	}

	public static void register() {
		HudElementRegistry.attachElementAfter(VanillaHudElements.AIR_BAR, ID, (g, delta) -> {
			Minecraft mc = Minecraft.getInstance();
			Player p = mc.player;
			if (!shown(p)) return;
			int halves = Mth.ceil(Warmth.left(p) * 20), right = g.guiWidth() / 2 + 91, y = g.guiHeight() - HudStatusBarHeightRegistry.getHeight(ID);
			for (int i = 0; i < 10; i++) {
				// The last flames flicker.
				int jump = halves <= 6 && (p.tickCount + i * 3) % 8 == 0 ? 1 : 0;
				g.blitSprite(RenderPipelines.GUI_TEXTURED, i * 2 + 1 < halves ? FULL : i * 2 + 1 == halves ? HALF : EMPTY, right - i * 8 - 9, y - jump, 9, 9);
			}
		});
		HudStatusBarHeightRegistry.addRight(ID, p -> shown(p) ? 10 : 0);
	}
}
