package dev.livingseasons.mixin;

import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.Seasonal;
import dev.livingseasons.world.Winter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Nothing grows in winter. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public class BlockStateBaseMixin {
	@Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
	private void livingSeasons$dormant(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
		if (level.dimension() == ServerLevel.OVERWORLD && SeasonClock.current.dormant(pos.getY())
			&& ((BlockState) (Object) this).is(ModBlocks.WINTER_DORMANT) && Seasonal.is(level.getBiome(pos).value())) {
			// Berries do not last into the winter either.
			BlockState s = (BlockState) (Object) this;
			if (s.is(Blocks.SWEET_BERRY_BUSH) && s.getValue(SweetBerryBushBlock.AGE) > 1 && Winter.harsh() > 0 && SeasonClock.current.freezing(pos.getY())) level.setBlock(pos, s.setValue(SweetBerryBushBlock.AGE, 1), 2);
			ci.cancel();
		}
	}
}
