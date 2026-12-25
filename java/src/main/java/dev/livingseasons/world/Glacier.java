package dev.livingseasons.world;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.GlacierBlock;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/**
 * Glaciers. Ice gathers in the high hollows, where more snow falls in winter than summer can melt, and creeps down the
 * valleys as tongues. How thick it wants to be follows from the shape of the land and the time of year, so it advances in
 * winter, retreats in summer, and never runs away. Each visit takes a column one step closer to that.
 */
public class Glacier {
	public static final int THICKEST = 14;
	/** Below this there is never any ice, so most of the world is done with after one comparison. */
	private static final int LOWEST = 72;
	/** Height above which ice lasts, at the end of winter. By the end of summer it has gone up by SWING. */
	private static final double LINE_COLD = 98, LINE_MILD = 128, SWING = 30;

	/** The land under the ice, looked at every four blocks and kept for ten minutes. */
	private record Node(int height, boolean wood, boolean built, long until) {
	}

	private static final Long2ObjectOpenHashMap<Node> NODES = new Long2ObjectOpenHashMap<>();
	private static final int KEEP = 12000;

	public static void clear() {
		NODES.clear();
	}

	private static Node node(ServerLevel level, int x, int z) {
		long key = ChunkPos.asLong(x, z), now = level.getGameTime();
		Node had = NODES.get(key);
		if (had != null && had.until > now) return had;
		LevelChunk c = SnowPhysics.chunk(level, x, z);
		if (c == null) return null;
		int bare = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
		BlockState s = c.getBlockState(new BlockPos(x, bare - 1, z));
		boolean log = s.is(BlockTags.LOGS), wood = log || SnowPhysics.ground(level, x, z) != bare;
		boolean built = !wood && s.getFluidState().isEmpty() && !(s.getBlock() instanceof IceBlock) && !s.is(ModBlocks.THIN_ICE) && !natural(s);
		if (NODES.size() > 200_000) NODES.clear();
		Node n = new Node(log ? SnowPhysics.windbreak(level, x, z) : bed(c, x, bare, z), wood, built, now + KEEP);
		NODES.put(key, n);
		return n;
	}

	private static boolean natural(BlockState s) {
		return (s.is(ModBlocks.NATURAL_GROUND) || s.is(ModBlocks.BURNED_GROUND)) && !s.is(Blocks.FARMLAND) && !s.is(Blocks.DIRT_PATH) && !s.is(Blocks.ICE) && !(s.getBlock() instanceof LeavesBlock);
	}

	/** The land under a glacier. Everywhere else just what was asked about. */
	public static int bed(LevelChunk c, int x, int g, int z) {
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, g - 1, z);
		int bed = g;
		// Somebody may have dug a tunnel through it.
		for (int y = g - 1, gap = 0; y > g - 40 && gap < 6; y--) {
			BlockState s = c.getBlockState(p.setY(y));
			if (s.is(ModBlocks.GLACIER)) {
				bed = y;
				gap = 0;
			} else if (y == g - 1 || !s.isAir() && !SnowPhysics.isSnow(s)) break;
			else gap++;
		}
		return bed;
	}

	/** Repeatable noise without edges. */
	private static double smooth(int x, int y, int z, double size) {
		int X = (int) Math.floor(x / size), Z = (int) Math.floor(z / size);
		double u = x / size - X, v = z / size - Z;
		return (SeasonClock.noise(X, y, Z) * (1 - u) + SeasonClock.noise(X + 1, y, Z) * u) * (1 - v) + (SeasonClock.noise(X, y, Z + 1) * (1 - u) + SeasonClock.noise(X + 1, y, Z + 1) * u) * v;
	}

	/** How many blocks of ice this column would like to have, or -1 where too little of the land around is loaded to tell. */
	public static int thickness(ServerLevel level, SeasonClock clock, int x, int z, int bed, boolean cold) {
		if (!SeasonConfig.INSTANCE.glaciers || bed < LOWEST) return 0;
		double sum = 0, high = 0, wood = 0, missing = 0, sx = 0, sz = 0, xx = 0, zz = 0;
		for (int nx = Math.ceilDiv(x - 9, 4) * 4; nx <= x + 9; nx += 4) for (int nz = Math.ceilDiv(z - 9, 4) * 4; nz <= z + 9; nz += 4) {
			int dx = nx - x, dz = nz - z;
			double w = (10 - Math.abs(dx)) * (10 - Math.abs(dz));
			Node n = node(level, nx, nz);
			if (n == null) {
				missing += w;
				continue;
			}
			// Ice keeps well away from anything somebody built.
			if (n.built) return 0;
			int up = n.height - bed;
			sum += w;
			high += w * up;
			if (n.wood) wood += w;
			sx += w * dx * up;
			sz += w * dz * up;
			xx += w * dx * dx;
			zz += w * dz * dz;
		}
		if (missing > sum * 0.5) return -1;
		double hollow = high / sum, mean = bed + hollow, slope = Math.hypot(sx / xx, sz / zz), all = 0, wide = 0;
		for (int nx = Math.ceilDiv(x - 23, 8) * 8; nx <= x + 23; nx += 8) for (int nz = Math.ceilDiv(z - 23, 8) * 8; nz <= z + 23; nz += 8) {
			Node n = node(level, nx, nz);
			if (n == null) continue;
			double w = (24 - Math.abs(nx - x)) * (24 - Math.abs(nz - z));
			all += w;
			wide += w * n.height;
		}
		double valley = all > 0 ? wide / all - mean : 0;
		double line = (cold ? LINE_COLD : LINE_MILD) + SWING * (0.5 - 0.5 * Math.cos(clock.year() * Math.PI / 2)) - Math.clamp(valley * 4, 0, 34);
		// Cliffs are too steep for it, and forests grow where it does not come.
		double fed = Math.clamp((mean - line) / 5, 0, 5) * Math.clamp(1.8 - slope, 0, 1) * Math.clamp(1 - wood / sum * 3, 0, 1);
		if (fed <= 0) return 0;
		double t = fed + Math.min(1, fed) * (Math.clamp(hollow, -4, 8) + Math.clamp(valley * 0.5, 0, 4));
		// No thin scraps of ice.
		if (t < 1.6) return 0;
		// Where it bends over a slope it tears open. The cracks travel down the mountain with the ice.
		if (t >= 4 && slope > 0.3 && smooth(x, 31, z, 14) > 0.42) {
			double at = mean / 5 + SeasonEngine.total() * 1.5 + smooth(x, 33, z, 9) * 0.8;
			if (at - Math.floor(at) < 0.26) t = Math.max(1, t - 7);
		}
		return Math.clamp((int) Math.floor(t), 0, THICKEST);
	}

	/** The wind sweeps the ice: a dusting of snow in some places, bare blue ice in others. More than that is pressed into it. */
	static int dusting(int x, int z) {
		return Math.clamp((int) Math.floor((smooth(x, 41, z, 11) - 0.45) * 12), 0, 2);
	}

	/** Takes a column up to `steps` blocks closer to what it should be. True if anything changed. */
	public static boolean visit(ServerLevel level, SeasonClock clock, LevelChunk chunk, int x, int z, int steps, boolean cold) {
		int g = SnowPhysics.ground(level, x, z);
		if (g == SnowPhysics.NONE || g < LOWEST || steps <= 0) return false;
		if (g != chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1) return false;
		BlockPos top = new BlockPos(x, g - 1, z);
		if (!natural(level.getBlockState(top)) || level.getBiome(top).is(BiomeTags.IS_OCEAN)) return false;
		int bed = bed(chunk, x, g, z), have = g - bed, want = thickness(level, clock, x, z, bed, cold);
		if (want < 0) return false;
		if (want > have) {
			// It grows out of snow, so only while it is cold.
			if (!cold && !clock.freezing(g) && !CatchUp.running()) return false;
			return grow(level, chunk, x, g, z, bed, Math.min(want, have + steps));
		}
		if (have == 0) return false;
		if (SnowPhysics.depth(level, x, g, z) > dusting(x, z)) SnowPhysics.setDepth(level, x, g, z, dusting(x, z));
		if (want < have) return shrink(level, clock, chunk, x, g, z, bed, Math.max(want, have - steps), want);
		return calve(level, x, g, z, bed, steps);
	}

	/** Signs of somebody living here that the look over the land may have missed. */
	private static boolean busy(ServerLevel level, int x, int g, int z) {
		if (SnowPhysics.warm(level, x, g, z)) return true;
		for (BlockPos p : BlockPos.betweenClosed(x - 4, g - 3, z - 4, x + 4, g + 3, z + 4)) {
			if (!level.hasChunkAt(p)) continue;
			BlockState s = level.getBlockState(p);
			if (s.isAir() || natural(s)) continue;
			if (s.hasBlockEntity() || s.is(BlockTags.DOORS) || s.is(BlockTags.PLANKS) || s.is(BlockTags.TRAPDOORS) || s.is(BlockTags.FENCES) || s.is(BlockTags.RAILS) || s.is(Blocks.LADDER) || s.is(Blocks.FARMLAND)
				|| s.is(Blocks.DIRT_PATH) || s.is(Blocks.CRAFTING_TABLE) || s.getBlock() instanceof TransparentBlock && !(s.getBlock() instanceof IceBlock) || s.getLightEmission() > 9 && s.getFluidState().isEmpty()) return true;
		}
		return !CatchUp.running() && !level.getEntitiesOfClass(LivingEntity.class, new AABB(new BlockPos(x, g, z)).inflate(2, 1, 2)).isEmpty();
	}

	private static boolean grow(ServerLevel level, LevelChunk chunk, int x, int g, int z, int bed, int to) {
		if (busy(level, x, g, z)) return false;
		int snow = SnowPhysics.depth(level, x, g, z), have = g - bed, i = have;
		if (snow > 0) SnowPhysics.setDepth(level, x, g, z, 0);
		for (; i < to; i++) {
			BlockPos p = new BlockPos(x, bed + i, z);
			BlockState was = level.getBlockState(p);
			if (!was.isAir() && !was.canBeReplaced() && !was.is(Blocks.POWDER_SNOW) && !(was.getBlock() instanceof VegetationBlock) || was.is(ModBlocks.WILDFIRE) || was.is(Blocks.WATER)) break;
			boolean plant = was.getFluidState().isEmpty() && !was.isAir() && !was.is(ModBlocks.LEAF_PILE) && !was.is(ModBlocks.FLOODWATER) && !was.is(ModBlocks.HELD_LIGHT);
			if (plant && was.getBlock() instanceof DoublePlantBlock && level.getBlockState(p.above()).is(was.getBlock())) {
				ChunkMemory.of(chunk).put(p.above(), level.getBlockState(p.above()));
				level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			}
			if (plant) ChunkMemory.of(chunk).put(p, was);
			level.setBlock(p, ModBlocks.GLACIER.defaultBlockState().setValue(GlacierBlock.BLUE, i < 2 ? 2 : i < 5 ? 1 : 0), Block.UPDATE_ALL);
		}
		// A block of ice is pressed out of the snow that lay here, and some is left on top.
		if (snow > 0) SnowPhysics.setDepth(level, x, SnowPhysics.ground(level, x, z), z, Math.min(snow, i > 0 ? dusting(x, z) : snow));
		if (i > have) groan(level, x, g, z);
		return true;
	}

	private static boolean shrink(ServerLevel level, SeasonClock clock, LevelChunk chunk, int x, int g, int z, int bed, int to, int want) {
		int snow = SnowPhysics.depth(level, x, g, z), have = g - bed;
		// Snow keeps the sun off it. A crack opens all the same.
		if (snow > 0 && have - want < 3 && !CatchUp.running()) return false;
		if (snow > 0) SnowPhysics.setDepth(level, x, g, z, 0);
		for (int i = have - 1; i >= to; i--) {
			BlockPos p = new BlockPos(x, bed + i, z);
			if (level.getBlockState(p).is(ModBlocks.GLACIER)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		}
		if (to == 0) SnowPhysics.restorePlants(level, chunk, x, z);
		else if (snow > 0) SnowPhysics.setDepth(level, x, bed + to, z, snow);
		if (SeasonConfig.INSTANCE.floods && !CatchUp.longAgo() && !clock.freezing(g) && level.random.nextInt(4) == 0) Meltwater.pour(x, z, 1);
		groan(level, x, g, z);
		return true;
	}

	/** Where the ice meets water, pieces break off the front and drift away. */
	private static boolean calve(ServerLevel level, int x, int g, int z, int bed, int steps) {
		if (CatchUp.running() || g - bed < 2 || level.random.nextDouble() >= 0.12 * steps) return false;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			int nx = x + d.getStepX(), nz = z + d.getStepZ(), ng = SnowPhysics.ground(level, nx, nz);
			if (ng == SnowPhysics.NONE || ng > bed + 2 || !level.getBlockState(new BlockPos(nx, ng - 1, nz)).is(Blocks.WATER)) continue;
			SnowPhysics.setDepth(level, x, g, z, 0);
			for (int y = g - 1; y >= g - 2; y--) level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			int far = 1 + level.random.nextInt(3);
			BlockPos f = new BlockPos(x + d.getStepX() * far, ng - 1, z + d.getStepZ() * far);
			LevelChunk c = SnowPhysics.chunk(level, f.getX(), f.getZ());
			if (c != null && level.getBlockState(f).is(Blocks.WATER) && level.getFluidState(f).isSource() && level.getBlockState(f.above()).isAir()) {
				ChunkMemory.of(c).put(f, Blocks.WATER.defaultBlockState());
				level.setBlock(f, Blocks.ICE.defaultBlockState(), Block.UPDATE_ALL);
			}
			level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ModBlocks.GLACIER.defaultBlockState()), nx + 0.5, ng + 1, nz + 0.5, 40, 0.5, 0.8, 0.5, 0.1);
			level.sendParticles(ParticleTypes.SPLASH, nx + 0.5, ng + 0.1, nz + 0.5, 60, 0.7, 0.1, 0.7, 0.2);
			level.playSound(null, new BlockPos(x, g, z), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.7F, 0.5F);
			level.playSound(null, new BlockPos(x, g, z), SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 2, 0.5F);
			return true;
		}
		return false;
	}

	/** The ice is never quite silent. */
	private static void groan(ServerLevel level, int x, int y, int z) {
		if (!CatchUp.running() && level.random.nextInt(5) == 0) level.playSound(null, new BlockPos(x, y, z), SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.2F, 0.5F + level.random.nextFloat() * 0.1F);
	}
}
