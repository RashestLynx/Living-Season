package dev.livingseasons.mixin;

import dev.livingseasons.world.Winter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** In winter a campfire burns out unless somebody puts wood on it. */
@Mixin(CampfireBlockEntity.class)
public class CampfireBlockEntityMixin {
	@Inject(method = "cookTick", at = @At("TAIL"))
	private static void livingSeasons$burn(ServerLevel level, BlockPos pos, BlockState state, CampfireBlockEntity fire, net.minecraft.world.item.crafting.RecipeManager.CachedCheck<?, ?> check, CallbackInfo ci) {
		Winter.burn(level, pos, state, fire);
	}
}
