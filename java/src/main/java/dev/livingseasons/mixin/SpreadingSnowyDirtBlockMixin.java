package dev.livingseasons.mixin;

import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.world.SnowPhysics;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.SpreadingSnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Grass survives a winter under deep snow and a spring under floodwater. */
@Mixin(SpreadingSnowyDirtBlock.class)
public class SpreadingSnowyDirtBlockMixin {
	@Inject(method = "canBeGrass", at = @At("HEAD"), cancellable = true)
	private static void livingSeasons$survive(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		BlockState above = level.getBlockState(pos.above());
		if (SnowPhysics.isSnow(above) || above.is(ModBlocks.FLOODWATER)) cir.setReturnValue(true);
	}
}
