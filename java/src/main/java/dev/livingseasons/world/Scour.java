package dev.livingseasons.world;

import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.Tornado;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What a tornado does to the land, by category:
 * 1 strips leaves and some plants, and ruffles the water.
 * 2 strips every plant, and grass down to patches of bare dirt.
 * 3 also snaps small trees, takes the topsoil, and hollows the water two deep.
 * 4 fells most trees and digs two deep.
 * 5 fells them all and leaves a wide trench four deep.
 * Only natural land is touched: anything with something built on it or right beside it is left alone.
 */
public class Scour {
	private static final int[] TRIES = {3, 5, 8, 12, 20}, DIG = {0, 0, 1, 2, 4}, DRAW = {1, 1, 2, 3, 5}, LOGS = {0, 0, 10, 40, 300};
	private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {2, 2}, {2, -2}, {-2, 2}, {-2, -2}, {3, 0}, {-3, 0}, {0, 3}, {0, -3}};
	/** How high each column was before it came, so that it digs only so deep. */
	private static final Map<Long, Integer> BEFORE = new HashMap<>();
	/** Logs already found to belong to something built, or to too big a tree. */
	private static final Set<BlockPos> STANDING = new HashSet<>();

	static void clear() {
		BEFORE.clear();
		STANDING.clear();
	}

	static void tick(ServerLevel level, Tornado t) {
		var random = level.random;
		for (int i = 0; i < TRIES[t.category() - 1]; i++) {
			// Evenly over the track, which is worst in the middle.
			double a = random.nextDouble() * Math.PI * 2, out = Math.sqrt(random.nextDouble()), r = out * t.track();
			int x = (int) Math.floor(t.x() + Math.cos(a) * r), z = (int) Math.floor(t.z() + Math.sin(a) * r);
			FallLeaves.tear(level, x, z);
			hit(level, x, z, t.category(), 1 - out * out);
		}
	}

	/** might: 1 in the middle of the track, 0 at its edge. */
	private static void hit(ServerLevel level, int x, int z, int category, double might) {
		LevelChunk chunk = SnowPhysics.chunk(level, x, z);
		if (chunk == null) return;
		BlockPos p = top(chunk, x, z);
		BlockState s = chunk.getBlockState(p);
		if (s.is(BlockTags.LOGS)) {
			if (LOGS[category - 1] > 0) fell(level, p, LOGS[category - 1]);
			return;
		}
		BlockState over = chunk.getBlockState(p.above());
		if (!wild(over) || !untouched(level, x, z)) return;
		int gone = BEFORE.computeIfAbsent(BlockPos.asLong(x, 0, z), k -> p.getY()) - p.getY();
		var random = level.random;
		if (s.is(Blocks.WATER) || s.is(Blocks.KELP) || s.is(Blocks.KELP_PLANT) || s.is(Blocks.SEAGRASS) || s.is(Blocks.TALL_SEAGRASS)) {
			// The water around it runs back in, so the sea heals. A small pond may not.
			if (gone >= Math.ceil(DRAW[category - 1] * might)) return;
			level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			level.sendParticles(ParticleTypes.SPLASH, x + 0.5, p.getY() + 1, z + 0.5, 12, 0.5, 0.3, 0.5, 0.3);
			return;
		}
		if (!over.isAir()) {
			if (category == 1 && random.nextInt(3) > 0) return;
			level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		}
		if (loose(s) && gone < Math.round(DIG[category - 1] * might) && deep(chunk, p)) {
			level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), x + 0.5, p.getY() + 1, z + 0.5, 10, 0.4, 0.4, 0.4, 0.3);
		} else if (category >= 2 && s.is(Blocks.GRASS_BLOCK) && random.nextDouble() < might * category / 4) {
			level.setBlock(p, (category >= 4 ? Blocks.COARSE_DIRT : Blocks.DIRT).defaultBlockState(), Block.UPDATE_ALL);
		}
	}

	private static BlockPos top(LevelChunk chunk, int x, int z) {
		return new BlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15), z);
	}

	/** Nothing there, or something that grew by itself. */
	private static boolean wild(BlockState s) {
		return s.isAir() || s.canBeReplaced() || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || s.is(BlockTags.LEAVES) || s.is(Blocks.BROWN_MUSHROOM) || s.is(Blocks.RED_MUSHROOM)
			|| s.is(Blocks.SUGAR_CANE) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.LILY_PAD);
	}

	private static boolean loose(BlockState s) {
		return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.SNOW_BLOCK) || s.is(ModBlocks.BURNED_GROUND);
	}

	private static boolean land(BlockState s) {
		return loose(s) || s.is(ModBlocks.NATURAL_GROUND) && !s.is(Blocks.FARMLAND) && !s.is(Blocks.DIRT_PATH);
	}

	/** Solid land all the way: not a roof of earth, nor the lid of a cellar. */
	private static boolean deep(LevelChunk chunk, BlockPos p) {
		for (int i = 1; i <= 3; i++) if (!land(chunk.getBlockState(p.below(i)))) return false;
		return true;
	}

	/** No walls, roofs, paths or fields here or within three blocks. */
	private static boolean untouched(ServerLevel level, int x, int z) {
		for (int[] d : AROUND) {
			LevelChunk chunk = SnowPhysics.chunk(level, x + d[0], z + d[1]);
			if (chunk == null) return false;
			BlockPos p = top(chunk, x + d[0], z + d[1]);
			BlockState s = chunk.getBlockState(p);
			if (!land(s) && !s.is(BlockTags.LOGS) && !s.is(BlockTags.ICE) && s.getFluidState().isEmpty() && !wild(s) || !wild(chunk.getBlockState(p.above()))) return false;
		}
		return true;
	}

	/** Takes down a whole tree, if that is what this log belongs to and it is not too big. */
	private static void fell(ServerLevel level, BlockPos start, int most) {
		if (STANDING.contains(start)) return;
		Set<BlockPos> logs = new HashSet<>();
		ArrayDeque<BlockPos> todo = new ArrayDeque<>();
		logs.add(start);
		todo.add(start);
		boolean leaves = false, rooted = false, built = false;
		while (!todo.isEmpty() && logs.size() <= most && !built) {
			BlockPos at = todo.poll();
			if (level.getBlockState(at.below()).is(BlockTags.DIRT)) rooted = true;
			for (BlockPos q : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
				LevelChunk chunk = SnowPhysics.chunk(level, q.getX(), q.getZ());
				if (chunk == null) return;
				BlockState s = chunk.getBlockState(q);
				if (s.is(BlockTags.LOGS)) {
					if (logs.add(q.immutable())) todo.add(q.immutable());
				} else if (s.getBlock() instanceof LeavesBlock) {
					if (s.getValue(LeavesBlock.PERSISTENT)) built = true;
					leaves = true;
				} else if (s.isAir()) {
					BlockState was = ChunkMemory.of(chunk).get(q);
					if (was != null && was.getBlock() instanceof LeavesBlock) leaves = true;
				} else if (!land(s) && !wild(s) && s.getFluidState().isEmpty() && !s.is(Blocks.BEE_NEST) && !s.is(Blocks.COCOA) && !s.is(BlockTags.ICE)) built = true;
			}
		}
		if (built || !leaves || !rooted || logs.size() > most) {
			STANDING.addAll(logs);
			return;
		}
		for (BlockPos p : logs) {
			BlockState s = level.getBlockState(p);
			level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 6, 0.4, 0.4, 0.4, 0.3);
		}
	}
}
