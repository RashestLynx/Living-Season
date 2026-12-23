package dev.livingseasons.world;

import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.block.ThinIceBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** Lakes freeze from the shore in: thin ice first, thick ice later. Only water the season froze thaws again. */
public class IceWork {
	public static void freeze(ServerLevel level, LevelChunk chunk, int x, int g, int z, double boost) {
		BlockPos p = new BlockPos(x, g - 1, z);
		BlockState s = level.getBlockState(p);
		if (s.is(ModBlocks.THIN_ICE)) {
			if (SnowPhysics.warm(level, x, g, z)) {
				level.setBlock(p, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
				return;
			}
			if (level.random.nextDouble() < 0.12 * boost && s.getValue(ThinIceBlock.CRACKS) > 0) {
				level.setBlock(p, s.setValue(ThinIceBlock.CRACKS, s.getValue(ThinIceBlock.CRACKS) - 1), Block.UPDATE_CLIENTS);
			} else if (level.random.nextDouble() < 0.045 * boost) {
				int age = s.getValue(ThinIceBlock.AGE);
				if (age < 3) level.setBlock(p, s.setValue(ThinIceBlock.AGE, age + 1), Block.UPDATE_CLIENTS);
				else {
					ChunkMemory.of(chunk).put(p, Blocks.WATER.defaultBlockState());
					level.setBlock(p, Blocks.ICE.defaultBlockState(), Block.UPDATE_ALL);
				}
			}
			return;
		}
		if (!s.is(Blocks.WATER) || s.getValue(LiquidBlock.LEVEL) != 0 || level.random.nextDouble() >= 0.35 * boost) return;
		if (SnowPhysics.warm(level, x, g, z) || !level.getBlockState(p.above()).isAir() || level.getBiome(p).is(BiomeTags.IS_OCEAN)) return;
		boolean shore = false;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			BlockPos n = p.relative(d);
			if (level.hasChunkAt(n) && level.getBlockState(n).getFluidState().isEmpty()) shore = true;
		}
		if (shore) level.setBlock(p, ModBlocks.THIN_ICE.defaultBlockState(), Block.UPDATE_ALL);
	}

	public static void thaw(ServerLevel level, LevelChunk chunk, int x, int g, int z, double chance) {
		BlockPos p = new BlockPos(x, g - 1, z);
		BlockState s = level.getBlockState(p);
		boolean ours = s.is(ModBlocks.THIN_ICE) || s.is(Blocks.ICE) && ChunkMemory.of(chunk).get(p) != null;
		if (ours && level.random.nextDouble() < chance) {
			ChunkMemory.of(chunk).forget(p);
			level.setBlock(p, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
		}
	}
}
