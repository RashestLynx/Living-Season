package dev.livingseasons.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.livingseasons.core.SeasonClock;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.world.level.MoonPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The sun leans south: low in winter, climbing through spring. Melting uses the same angle. */
@Mixin(SkyRenderer.class)
public class SkyRendererMixin {
	@Inject(method = "renderSunMoonAndStars", at = @At("HEAD"))
	private void livingSeasons$lean(PoseStack pose, float sun, float moon, float star, MoonPhase phase, float rain, float stars, CallbackInfo ci) {
		pose.pushPose();
		pose.mulPose(Axis.XP.rotation((float) (Math.PI / 2 - SeasonClock.current.noonSun())));
	}

	@Inject(method = "renderSunMoonAndStars", at = @At("RETURN"))
	private void livingSeasons$restore(PoseStack pose, float sun, float moon, float star, MoonPhase phase, float rain, float stars, CallbackInfo ci) {
		pose.popPose();
	}
}
