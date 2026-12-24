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

/** Blizzards close in to a grey whiteout. Indoors it begins beyond the walls. */
@Mixin(AtmosphericFogEnvironment.class)
public class AtmosphericFogMixin {
	@Inject(method = "setupFog", at = @At("TAIL"))
	private void livingSeasons$whiteout(FogData fog, Camera camera, ClientLevel level, float distance, DeltaTracker delta, CallbackInfo ci) {
		float b = Ambience.blizzard;
		if (b <= 0) return;
		float end = Math.max(38, Ambience.room + 20);
		fog.environmentalStart = Mth.lerp(b, Math.min(fog.environmentalStart, 64), 2 + Ambience.room);
		fog.environmentalEnd = Mth.lerp(b, Math.min(fog.environmentalEnd, 256), end);
		fog.skyEnd = Mth.lerp(b, fog.skyEnd, end);
		fog.cloudEnd = Mth.lerp(b, fog.cloudEnd, end);
	}

	@Inject(method = "getBaseColor", at = @At("RETURN"), cancellable = true)
	private void livingSeasons$grey(ClientLevel level, Camera camera, int renderDistance, float partial, CallbackInfoReturnable<Integer> cir) {
		float b = Ambience.blizzard;
		if (b <= 0) return;
		cir.setReturnValue(Ambience.grey(cir.getReturnValue()));
	}
}
