package dev.livingseasons.world;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.FloodwaterBlock;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The spring sun, and where the snow goes. Sunlit snow melts first, so what is left traces every shadow.
 * Each melted layer becomes one level of water that runs downhill into hollows and rivers and makes them rise.
 */
public class Meltwater {
	private static final Long2IntOpenHashMap RUNOFF = new Long2IntOpenHashMap();
	private static final int POND = 220, RIVER_REACH = 900;

	public static void clear() {
		RUNOFF.clear();
	}

	/** Fraction (0..1) of the day this spot is in direct sun, with the sun leaning toward the south. */
	public static double sun(ServerLevel level, SeasonClock clock, int x, double y, int z) {
		double e = clock.noonSun();
		int lit = 0;
		for (int i = -1; i <= 1; i++) {
			double h = Math.toRadians(i * 40);
			double dx = Math.sin(h), dy = Math.cos(h) * Math.sin(e), dz = Math.cos(h) * Math.cos(e);
			boolean blocked = false;
			for (double t = 0.8; t < 26 && !blocked; t += 0.8) {
				int cx = (int) Math.floor(x + 0.5 + dx * t), cz = (int) Math.floor(z + 0.5 + dz * t);
				if (cx == x && cz == z) continue;
				var c = SnowPhysics.chunk(level, cx, cz);
				if (c != null && c.getHeight(Heightmap.Types.MOTION_BLOCKING, cx & 15, cz & 15) + 1 > y + dy * t) blocked = true;
			}
			if (!blocked) lit += i == 0 ? 2 : 1;
		}
		return lit / 4.0;
	}

	public static void melt(ServerLevel level, SeasonClock clock, int x, int g, int z, int d, double boost) {
		double thaw = clock.thaw(g);
		boolean day = level.isBrightOutside() || clock.yearPerTick() > 4.0 / (24000 * 8);
		if (!day || thaw <= 0) return;
		double sun = sun(level, clock, x, g + d / 8.0, z);
		// Direct noon light does the work. Shade melts slowly from the start and goes for good late in spring.
		double rate = sun >= 0.5 ? 0.45 * sun * thaw : clock.shadeThaws(g) ? 0.3 : 0.03 * thaw;
		rate *= boost;
		int layers = (int) rate + (level.random.nextDouble() < rate - (int) rate ? 1 : 0);
		if (layers == 0) return;
		layers = Math.min(layers, d);
		SnowPhysics.setDepth(level, x, g, z, d - layers);
		if (!SeasonConfig.INSTANCE.floods || CatchUp.longAgo()) return;
		// Deep drifts and avalanche debris shed more than the ground can soak up.
		double runoff = SeasonConfig.INSTANCE.meltwaterRunoff * (d > 16 ? 2 : 1);
		for (int i = 0; i < layers; i++) if (level.random.nextDouble() < runoff) RUNOFF.addTo(ChunkPos.asLong(x, z), 1);
	}

	/** Test and command hook: water appearing at a column. */
	public static void pour(int x, int z, int units) {
		RUNOFF.addTo(ChunkPos.asLong(x, z), units);
	}

	public static void tick(ServerLevel level) {
		for (int n = 0; n < 24 && !RUNOFF.isEmpty(); n++) {
			var it = RUNOFF.long2IntEntrySet().fastIterator();
			var e = it.next();
			long c = e.getLongKey();
			int units = e.getIntValue();
			it.remove();
			run(level, ChunkPos.getX(c), ChunkPos.getZ(c), units);
		}
	}

	/** Right beside land that is not loaded. Water there would make the whole game wait for that land. */
	private static boolean edge(ServerLevel level, int x, int z) {
		if ((x + 2 & 15) > 3 && (z + 2 & 15) > 3) return false;
		for (int dx = -2; dx <= 2; dx += 4) for (int dz = -2; dz <= 2; dz += 4) if (SnowPhysics.chunk(level, x + dx, z + dz) == null) return true;
		return false;
	}

	/** Bare ground height, treating floodwater and snow as if they were not there. */
	private static int bed(ServerLevel level, int x, int z) {
		var c = SnowPhysics.chunk(level, x, z);
		if (c == null || edge(level, x, z)) return SnowPhysics.NONE;
		int y = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
		return c.getBlockState(new BlockPos(x, y - 1, z)).is(ModBlocks.FLOODWATER) ? y - 1 : y;
	}

	private static boolean river(ServerLevel level, int x, int g, int z) {
		BlockState s = level.getBlockState(new BlockPos(x, g - 1, z));
		return s.is(Blocks.WATER) || s.is(Blocks.ICE) || s.is(ModBlocks.THIN_ICE);
	}

	private static int water(ServerLevel level, int x, int g, int z) {
		BlockState s = level.getBlockState(new BlockPos(x, g, z));
		return s.is(ModBlocks.FLOODWATER) ? s.getValue(FloodwaterBlock.DEPTH) : 0;
	}

	private static boolean floodable(ServerLevel level, int x, int g, int z) {
		BlockState s = level.getBlockState(new BlockPos(x, g, z));
		return s.isAir() || s.is(ModBlocks.FLOODWATER) || s.is(ModBlocks.LEAF_PILE) || SnowPhysics.isTuft(s)
			|| s.getBlock() instanceof CropBlock || s.canBeReplaced() && s.getFluidState().isEmpty() && !SnowPhysics.isSnow(s);
	}

	/** Runs downhill to the lowest place it can reach, then fills it one level at a time, spilling over any rim. */
	private static void run(ServerLevel level, int x, int z, int units) {
		int g = bed(level, x, z);
		for (int hop = 0; hop < 40 && g != SnowPhysics.NONE; hop++) {
			for (int step = 0; step < 96; step++) {
				int bx = x, bz = z, bg = g;
				for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
					int n = bed(level, x + dx, z + dz);
					if (n != SnowPhysics.NONE && n < bg) {
						bg = n;
						bx = x + dx;
						bz = z + dz;
					}
				}
				if (bg == g) break;
				x = bx;
				z = bz;
				g = bg;
			}
			boolean river = river(level, x, g, z);
			if (river && level.getBiome(new BlockPos(x, g, z)).is(BiomeTags.IS_OCEAN)) return;
			// Look outward over the level: either there is lower ground to spill to, or this is where it pools.
			LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
			LongOpenHashSet seen = new LongOpenHashSet();
			queue.enqueue(ChunkPos.asLong(x, z));
			seen.add(ChunkPos.asLong(x, z));
			long spill = Long.MIN_VALUE;
			boolean closed = true;
			int land = 0;
			var pool = new it.unimi.dsi.fastutil.longs.LongArrayList();
			while (!queue.isEmpty() && spill == Long.MIN_VALUE) {
				long c = queue.dequeueLong();
				int cx = ChunkPos.getX(c), cz = ChunkPos.getZ(c);
				pool.add(c);
				if (!river(level, cx, g, cz)) land++;
				if (land > POND || pool.size() > RIVER_REACH) {
					closed = false;
					break;
				}
				for (Direction d : Direction.Plane.HORIZONTAL) {
					int nx = cx + d.getStepX(), nz = cz + d.getStepZ();
					long n = ChunkPos.asLong(nx, nz);
					if (!seen.add(n)) continue;
					int ng = bed(level, nx, nz);
					if (ng == SnowPhysics.NONE || ng > g) continue;
					if (ng < g) {
						spill = n;
						break;
					}
					if (floodable(level, nx, g, nz)) queue.enqueue(n);
				}
			}
			if (spill != Long.MIN_VALUE) {
				x = ChunkPos.getX(spill);
				z = ChunkPos.getZ(spill);
				g = bed(level, x, z);
				continue;
			}
			// Open plains soak it up unless there is a lot of it in one place.
			if (!closed && !river && units < 4 && level.random.nextInt(3) != 0) return;
			fill(level, g, pool, units);
			return;
		}
	}

	private static void fill(ServerLevel level, int g, it.unimi.dsi.fastutil.longs.LongArrayList pool, int units) {
		LongOpenHashSet in = new LongOpenHashSet(pool);
		for (int u = 0; u < units; u++) {
			boolean placed = false;
			for (int i = 0; i < pool.size() && !placed; i++) {
				long c = pool.getLong(i);
				int x = ChunkPos.getX(c), z = ChunkPos.getZ(c), w = water(level, x, g, z);
				if (w >= 8 || !floodable(level, x, g, z)) continue;
				// Same rule as snow: never two levels above the water next to it.
				boolean tooTall = false;
				for (Direction d : Direction.Plane.HORIZONTAL) {
					int nx = x + d.getStepX(), nz = z + d.getStepZ();
					if (in.contains(ChunkPos.asLong(nx, nz)) && w - water(level, nx, g, nz) >= 1 && floodable(level, nx, g, nz)) tooTall = true;
				}
				if (tooTall) continue;
				raise(level, new BlockPos(x, g, z), w + 1);
				placed = true;
			}
			if (!placed) return;
		}
	}

	private static void raise(ServerLevel level, BlockPos p, int depth) {
		BlockState was = level.getBlockState(p);
		if (was.is(ModBlocks.FLOODWATER)) {
			level.setBlock(p, was.setValue(FloodwaterBlock.DEPTH, depth), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			return;
		}
		boolean tuft = was.is(Blocks.SHORT_GRASS) || was.is(Blocks.FERN);
		if (was.getBlock() instanceof CropBlock) level.destroyBlock(p, true); // the harvest floats away
		else if (!was.isAir() && !was.is(ModBlocks.LEAF_PILE) && !was.is(ModBlocks.HELD_LIGHT) && !(was.getBlock() instanceof net.minecraft.world.level.block.DoublePlantBlock)) ChunkMemory.of(level.getChunkAt(p)).put(p, was);
		level.setBlock(p, ModBlocks.FLOODWATER.defaultBlockState().setValue(FloodwaterBlock.DEPTH, depth).setValue(FloodwaterBlock.GRASS, tuft), Block.UPDATE_ALL);
	}

	private static boolean small(ServerLevel level, int x, int g, int z) {
		int wet = 0;
		for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) if (level.getBlockState(new BlockPos(x + dx, g, z + dz)).is(ModBlocks.FLOODWATER)) wet++;
		return wet < 30;
	}

	/** Summer: shallow edges go first, so small ponds vanish and big ones only shrink. */
	public static void evaporate(ServerLevel level, SeasonClock clock, int x, int z, double boost) {
		int g = bed(level, x, z); // under trees too
		if (g == SnowPhysics.NONE) return;
		BlockPos p = new BlockPos(x, g, z);
		BlockState s = level.getBlockState(p);
		if (!s.is(ModBlocks.FLOODWATER)) return;
		int w = s.getValue(FloodwaterBlock.DEPTH);
		int open = 0;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			int nx = x + d.getStepX(), nz = z + d.getStepZ();
			if (bed(level, nx, nz) == g && water(level, nx, g, nz) < w) open++;
		}
		double chance = river(level, x, g, z) ? 0.12 : w <= 3 ? 0.12 : open == 0 ? 0.002 : small(level, x, g, z) ? 0.08 : 0.012;
		if (level.random.nextDouble() >= chance * boost) return;
		if (w > 1) level.setBlock(p, s.setValue(FloodwaterBlock.DEPTH, w - 1), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		else dry(level, p);
	}

	public static void dry(ServerLevel level, BlockPos p) {
		boolean tuft = level.getBlockState(p).getValue(FloodwaterBlock.GRASS);
		level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		SnowPhysics.restorePlants(level, level.getChunkAt(p), p.getX(), p.getZ());
		if (tuft && level.getBlockState(p).isAir() && Blocks.SHORT_GRASS.defaultBlockState().canSurvive(level, p))
			level.setBlock(p, Blocks.SHORT_GRASS.defaultBlockState(), Block.UPDATE_ALL);
	}
}
