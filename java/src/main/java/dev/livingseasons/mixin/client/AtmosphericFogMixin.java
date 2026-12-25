package dev.livingseasons.mixin.client;

import dev.livingseasons.client.Ambience;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fog in the morning, and blizzards that close in to a grey whiteout. Indoors both begin beyond the walls. */
@Mixin(AtmosphericFogEnvironment.class)
public class AtmosphericFogMixin {
	@Inject(method = "setupFog", at = @At("TAIL"))
	private void livingSeasons$whiteout(FogData fog, Camera camera, ClientLevel level, float distance, DeltaTracker delta, CallbackInfo ci) {
		float f = Ambience.fog, b = Ambience.blizzard;
		if (f > 0) {
			float far = Math.max(72 - 26 * Ambience.water, Ambience.room + 34);
			fog.environmentalStart = Mth.lerp(f, Math.min(fog.environmentalStart, 96), Ambience.room);
			fog.environmentalEnd = Mth.lerp(f, Math.min(fog.environmentalEnd, 320), far);
			fog.skyEnd = Mth.lerp(f, fog.skyEnd, far * 1.5F);
			fog.cloudEnd = Mth.lerp(f, fog.cloudEnd, far * 1.5F);
		}
		if (b <= 0) return;
		float end = Math.max(38, Ambience.room + 20);
		fog.environmentalStart = Mth.lerp(b, Math.min(fog.environmentalStart, 64), 2 + Ambience.room);
		fog.environmentalEnd = Mth.lerp(b, Math.min(fog.environmentalEnd, 256), end);
		fog.skyEnd = Mth.lerp(b, fog.skyEnd, end);
		fog.cloudEnd = Mth.lerp(b, fog.cloudEnd, end);
	}

	@Inject(method = "getBaseColor", at = @At("RETURN"), cancellable = true)
	private void livingSeasons$grey(ClientLevel level, Camera camera, int renderDistance, float partial, CallbackInfoReturnable<Integer> cir) {
		if (Ambience.veil() <= 0) return;
		cir.setReturnValue(Ambience.grey(cir.getReturnValue()));
	}
}
