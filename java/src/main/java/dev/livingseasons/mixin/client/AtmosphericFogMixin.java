package dev.livingseasons.mixin.client;

import dev.livingseasons.client.Ambience;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Blizzards close in to a grey-blue whiteout. */
@Mixin(AtmosphericFogEnvironment.class)
public class AtmosphericFogMixin {
	@Inject(method = "setupFog", at = @At("TAIL"))
	private void livingSeasons$whiteout(FogData fog, Camera camera, ClientLevel level, float distance, DeltaTracker delta, CallbackInfo ci) {
		float b = Ambience.blizzard;
		if (b <= 0) return;
		fog.environmentalStart = Mth.lerp(b, Math.min(fog.environmentalStart, 64), 2);
		fog.environmentalEnd = Mth.lerp(b, Math.min(fog.environmentalEnd, 256), 38);
		fog.skyEnd = Mth.lerp(b, fog.skyEnd, 38);
		fog.cloudEnd = Mth.lerp(b, fog.cloudEnd, 38);
	}

	@Inject(method = "getBaseColor", at = @At("RETURN"), cancellable = true)
	private void livingSeasons$grey(ClientLevel level, Camera camera, int renderDistance, float partial, CallbackInfoReturnable<Integer> cir) {
		float b = Ambience.blizzard;
		if (b <= 0) return;
		int c = cir.getReturnValue();
		// Keep night dark: scale the whiteout by how bright the sky already is.
		float bright = Math.clamp(Math.max(ARGB.redFloat(c), Math.max(ARGB.greenFloat(c), ARGB.blueFloat(c))) * 1.35F, 0.06F, 1);
		cir.setReturnValue(ARGB.srgbLerp(b, c, ARGB.colorFromFloat(1, 0.67F * bright, 0.70F * bright, 0.78F * bright)));
	}
}
