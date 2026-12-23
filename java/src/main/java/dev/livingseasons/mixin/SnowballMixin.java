package dev.livingseasons.mixin;

import dev.livingseasons.world.Avalanche;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "I threw one snowball." */
@Mixin(Snowball.class)
public class SnowballMixin {
	@Inject(method = "onHit", at = @At("HEAD"))
	private void livingSeasons$trigger(HitResult hit, CallbackInfo ci) {
		if (hit instanceof BlockHitResult block && ((Snowball) (Object) this).level() instanceof ServerLevel level && level.dimension() == ServerLevel.OVERWORLD)
			Avalanche.trigger(level, block.getBlockPos().getX(), block.getBlockPos().getZ());
	}
}
