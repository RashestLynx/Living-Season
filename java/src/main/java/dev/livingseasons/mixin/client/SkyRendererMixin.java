package dev.livingseasons.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.livingseasons.client.Ambience;
import dev.livingseasons.core.SeasonClock;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.SkyRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.MoonPhase;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The sun leans south: low in winter, climbing through spring. Melting uses the same angle. Blizzards and fog turn the sky grey. */
@Mixin(SkyRenderer.class)
public class SkyRendererMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void livingSeasons$overcast(ClientLevel level, float partial, Camera camera, SkyRenderState state, CallbackInfo ci) {
		float veil = Ambience.veil();
		if (veil <= 0 || state.skybox != DimensionType.Skybox.OVERWORLD) return;
		state.skyColor = Ambience.grey(state.skyColor);
		// Neither the glow of sunrise nor the stars get through, and the sun only as a pale disc.
		state.sunriseAndSunsetColor = ARGB.color((int) (ARGB.alpha(state.sunriseAndSunsetColor) * Math.max(0, 1 - veil * 1.25F)), state.sunriseAndSunsetColor);
		state.starBrightness *= 1 - veil;
		state.rainBrightness *= 1 - veil * 0.6F;
	}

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
