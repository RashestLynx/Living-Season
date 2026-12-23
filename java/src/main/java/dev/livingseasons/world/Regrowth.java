package dev.livingseasons.world;

import dev.livingseasons.block.BurnedGroundBlock;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Burned ground grows trees fastest: a stump, then a rising trunk, then the crown, then grass creeping back in. */
public class Regrowth {
	public static void grow(ServerLevel level, SeasonClock clock, int x, int g, int z, double boost) {
		BlockPos soil = new BlockPos(x, g - 1, z);
		// Under a growing trunk the surface is the top of the trunk, so walk back down.
		int trunk = 0;
		while (trunk < 9 && level.getBlockState(soil).is(BlockTags.LOGS)) {
			soil = soil.below();
			trunk++;
		}
		BlockState s = level.getBlockState(soil);
		if (!s.is(ModBlocks.BURNED_GROUND) || clock.dormant(g)) return;
		boolean fertile = s.getValue(BurnedGroundBlock.FERTILE);
		if (trunk > 0) {
			if (level.random.nextDouble() >= 0.16 * boost) return;
			int target = 4 + (int) (SeasonClock.noise(x, 7, z) * 3);
			BlockPos top = soil.above(trunk);
			if (trunk < target && level.getBlockState(top.above()).isAir()) level.setBlock(top.above(), level.getBlockState(top), Block.UPDATE_ALL);
			else {
				crown(level, top);
				level.setBlock(soil, Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL);
			}
			return;
		}
		if (SnowPhysics.depth(level, x, g, z) > 0) return;
		if (level.random.nextDouble() < (fertile ? 0.02 : 0.0006) * boost && level.getBlockState(soil.above()).isAir() && roomForTree(level, soil)) {
			boolean birch = SeasonClock.noise(x >> 3, 3, z >> 3) * 0.6 + SeasonClock.noise(x, 5, z) * 0.4 > 0.6;
			boolean cold = level.getBiome(soil).value().getBaseTemperature() < 0.4F;
			level.setBlock(soil.above(), (cold ? Blocks.SPRUCE_LOG : birch ? Blocks.BIRCH_LOG : Blocks.OAK_LOG).defaultBlockState(), Block.UPDATE_ALL);
			return;
		}
		double grass = 0.0008;
		for (Direction d : Direction.Plane.HORIZONTAL) for (int dy = -1; dy <= 1; dy++)
			if (level.getBlockState(soil.relative(d).above(dy)).is(Blocks.GRASS_BLOCK)) grass += 0.006;
		if (level.random.nextDouble() < grass * boost) {
			level.setBlock(soil, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
			if (level.random.nextInt(4) == 0 && level.getBlockState(soil.above()).isAir()) level.setBlock(soil.above(), Blocks.SHORT_GRASS.defaultBlockState(), Block.UPDATE_ALL);
		}
	}

	private static boolean roomForTree(ServerLevel level, BlockPos soil) {
		for (BlockPos p : BlockPos.betweenClosed(soil.offset(-2, 0, -2), soil.offset(2, 3, 2)))
			if (!level.hasChunkAt(p) || level.getBlockState(p).is(BlockTags.LOGS)) return false;
		for (int y = 1; y <= 8; y++) if (!level.getBlockState(soil.above(y)).isAir()) return false;
		return true;
	}

	private static void crown(ServerLevel level, BlockPos top) {
		BlockState log = level.getBlockState(top);
		BlockState leaf = (log.is(Blocks.BIRCH_LOG) ? Blocks.BIRCH_LEAVES : log.is(Blocks.SPRUCE_LOG) ? Blocks.SPRUCE_LEAVES : Blocks.OAK_LEAVES).defaultBlockState();
		for (int dy = -2; dy <= 1; dy++) {
			int r = dy < 0 ? 2 : 1;
			for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
				boolean corner = Math.abs(dx) == r && Math.abs(dz) == r;
				if (corner && (dy == 1 || level.random.nextInt(2) == 0)) continue;
				BlockPos p = top.offset(dx, dy, dz);
				if (level.hasChunkAt(p) && level.getBlockState(p).isAir())
					level.setBlock(p, leaf.setValue(LeavesBlock.DISTANCE, Math.clamp(Math.abs(dx) + Math.abs(dz) + Math.max(dy, 0), 1, 6)), Block.UPDATE_ALL);
			}
		}
	}
}
