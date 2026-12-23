package dev.livingseasons.mixin;

import dev.livingseasons.world.Avalanche;
import dev.livingseasons.world.SeasonEngine;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerExplosion.class)
public class ServerExplosionMixin {
	@Shadow @Final private ServerLevel level;
	@Shadow @Final private Vec3 center;

	@Inject(method = "explode", at = @At("HEAD"))
	private void livingSeasons$trigger(CallbackInfoReturnable<Integer> cir) {
		if (level.dimension() != ServerLevel.OVERWORLD) return;
		int x = (int) Math.floor(center.x), z = (int) Math.floor(center.z);
		SeasonEngine.later(2, () -> {
			for (int i = 0; i < 4; i++) if (Avalanche.trigger(level, x + (i - 2) * 4, z + ((i * 3) % 4 - 2) * 4)) return;
		});
	}
}
