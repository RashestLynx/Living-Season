package dev.livingseasons.mixin;

import dev.livingseasons.world.Winter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Few new animals turn up in winter. */
@Mixin(PathfinderMob.class)
public class PathfinderMobMixin {
	@Inject(method = "checkSpawnRules", at = @At("HEAD"), cancellable = true)
	private void livingSeasons$gone(LevelAccessor level, EntitySpawnReason why, CallbackInfoReturnable<Boolean> cir) {
		if (Winter.gone((PathfinderMob) (Object) this, level, why)) cir.setReturnValue(false);
	}
}
