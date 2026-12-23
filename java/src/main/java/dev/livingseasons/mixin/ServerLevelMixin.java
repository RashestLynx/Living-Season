package dev.livingseasons.mixin;

import dev.livingseasons.world.SeasonEngine;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public class ServerLevelMixin {
	@Inject(method = "tickChunk", at = @At("TAIL"))
	private void livingSeasons$tick(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
		SeasonEngine.tickChunk((ServerLevel) (Object) this, chunk);
	}
}
