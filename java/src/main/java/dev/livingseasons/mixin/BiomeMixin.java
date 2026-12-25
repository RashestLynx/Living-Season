package dev.livingseasons.mixin;

import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.Seasonal;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rain turns to snow when it is winter at this height, and in a snow shower. */
@Mixin(Biome.class)
public class BiomeMixin {
	@Inject(method = "getPrecipitationAt", at = @At("RETURN"), cancellable = true)
	private void livingSeasons$snow(BlockPos pos, int seaLevel, CallbackInfoReturnable<Biome.Precipitation> cir) {
		if (cir.getReturnValue() == Biome.Precipitation.RAIN && Seasonal.is((Biome) (Object) this) && (SeasonClock.current.freezing(pos.getY()) || SeasonClock.current.flurry()))
			cir.setReturnValue(Biome.Precipitation.SNOW);
	}
}
