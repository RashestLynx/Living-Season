package dev.livingseasons.world;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.*;

/**
 * Snow is measured per column, in layers (8 layers = one block), sitting on the "ground": the first free position above
 * the highest solid block. Vanilla heightmaps ignore snow layers, so the ground never moves when snow piles up.
 */
public class SnowPhysics {
	public static final int NONE = Integer.MIN_VALUE;
	/** Block light at which snow melts: a torch keeps a path about five blocks wide open. */
	public static final int MELT_LIGHT = 12;
	public static final int ROOF_LIMIT = 8;
	private static final int STEEP_ROOF_LIMIT = 4;
	private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	// ---------------------------------------------------------------- columns

	public static LevelChunk chunk(ServerLevel level, int x, int z) {
		return level.getChunkSource().getChunkNow(x >> 4, z >> 4);
	}

	/** First free y above solid ground (or above water), or NONE if the chunk is not loaded. */
	public static int ground(ServerLevel level, int x, int z) {
		LevelChunk c = chunk(level, x, z);
		if (c == null) return NONE;
		int y = c.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
		return c.getBlockState(new BlockPos(x, y - 1, z)).is(ModBlocks.FLOODWATER) ? y - 1 : y;
	}

	public static boolean isSnow(BlockState s) {
		return s.is(Blocks.SNOW) || s.is(ModBlocks.SNOWY_GRASS);
	}

	public static int depth(ServerLevel level, int x, int z) {
		int g = ground(level, x, z);
		return g == NONE ? 0 : depth(level, x, g, z);
	}

	public static int depth(ServerLevel level, int x, int g, int z) {
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, g, z);
		int d = 0;
		for (; ; p.move(Direction.UP)) {
			BlockState s = level.getBlockState(p);
			if (!isSnow(s)) return d;
			int n = s.getValue(SnowLayerBlock.LAYERS);
			d += n;
			if (n < 8) return d;
		}
	}

	/** Extra surfaces, on top of vanilla's full faces, that hold snow: roofs made of stairs, farmland and paths. */
	public static boolean holdsSnow(BlockState below) {
		return below.getBlock() instanceof StairBlock && below.getValue(StairBlock.HALF) == Half.BOTTOM
			|| below.is(Blocks.FARMLAND) || below.is(Blocks.DIRT_PATH) || below.getBlock() instanceof LeavesBlock;
	}

	private static boolean coverable(BlockState s) {
		return s.isAir() || isSnow(s) || s.is(ModBlocks.LEAF_PILE)
			|| (s.getFluidState().isEmpty() && !s.is(ModBlocks.WILDFIRE) && !s.is(BlockTags.FIRE)
			&& (s.canBeReplaced() || s.getBlock() instanceof VegetationBlock) && !(s.getBlock() instanceof SaplingBlock));
	}

	public static boolean isTuft(BlockState s) {
		return s != null && (s.is(Blocks.SHORT_GRASS) || s.is(Blocks.FERN) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.LARGE_FERN));
	}

	/** What somebody sowed. Snow kills it: unlike the wild plants, it does not come back in spring. */
	public static boolean isCrop(BlockState s) {
		return s.is(BlockTags.CROPS) || s.getBlock() instanceof net.minecraft.world.level.block.AttachedStemBlock;
	}

	public static boolean warm(ServerLevel level, int x, int g, int z) {
		return level.getBrightness(LightLayer.BLOCK, new BlockPos(x, g, z)) >= MELT_LIGHT;
	}

	/** Can snow lie here at all? Not on water or ice, not next to a torch. */
	public static boolean canLie(ServerLevel level, int x, int g, int z) {
		BlockPos p = new BlockPos(x, g, z);
		if (!coverable(level.getBlockState(p)) || warm(level, x, g, z)) return false;
		return Blocks.SNOW.defaultBlockState().canSurvive(level, p);
	}

	/** Rewrites a column so it is exactly `layers` deep. Returns the depth actually reached. */
	public static int setDepth(ServerLevel level, int x, int g, int z, int layers) {
		LevelChunk c = chunk(level, x, z);
		if (c == null || g == NONE) return 0;
		ChunkMemory memory = ChunkMemory.of(c);
		int old = depth(level, x, g, z);
		if (old == layers) return old;
		if (layers > 0 && old == 0 && !canLie(level, x, g, z)) return 0;
		BlockPos base = new BlockPos(x, g, z);

		int cells = Math.max((old + 7) / 8, (layers + 7) / 8);
		if (layers > old) {
			for (int i = old / 8; i < (layers + 7) / 8; i++) {
				BlockState s = level.getBlockState(base.above(i));
				if (i == 0 ? coverable(s) : s.isAir() || isSnow(s) || coverable(s)) continue;
				layers = Math.max(old, i * 8);
				break;
			}
		}
		// Top down when shrinking and bottom up when growing, so nothing is ever left hanging.
		for (int k = 0; k < cells; k++) {
			int i = layers < old ? cells - 1 - k : k;
			BlockPos p = base.above(i);
			BlockState was = level.getBlockState(p);
			int n = Math.clamp(layers - i * 8, 0, 8);
			if (n > 0 && !isSnow(was) && !was.isAir() && !was.is(ModBlocks.LEAF_PILE) && !was.is(ModBlocks.HELD_LIGHT)) {
				if (!isCrop(was) && (i == 0 || was.getBlock() instanceof DoublePlantBlock)) memory.put(p, was);
				if (was.getBlock() instanceof DoublePlantBlock && level.getBlockState(p.above()).is(was.getBlock())) {
					if (!isCrop(was)) memory.put(p.above(), level.getBlockState(p.above()));
					level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), QUIET);
				}
			}
			BlockState now;
			if (n > 0) {
				now = (n < 8 && i == 0 && isTuft(memory.get(p)) ? ModBlocks.SNOWY_GRASS : Blocks.SNOW).defaultBlockState().setValue(SnowLayerBlock.LAYERS, n);
			} else {
				if (!isSnow(was)) continue;
				now = Blocks.AIR.defaultBlockState();
			}
			if (was != now) level.setBlock(p, now, i == 0 && isSnow(was) != isSnow(now) ? Block.UPDATE_ALL : QUIET);
		}
		if (layers == 0) restorePlants(level, c, x, z);
		return layers;
	}

	/** Puts back whatever was growing here before the snow (or the flood) covered it. */
	public static void restorePlants(ServerLevel level, LevelChunk c, int x, int z) {
		ChunkMemory memory = ChunkMemory.of(c);
		var remembered = new ArrayList<>(memory.column(x, z));
		remembered.sort(Comparator.comparingInt(e -> e.getKey().getY()));
		for (var e : remembered) {
			BlockState s = e.getValue();
			if (s.getBlock() instanceof LeavesBlock || !s.getFluidState().isEmpty()) continue;
			BlockState there = level.getBlockState(e.getKey());
			if (isSnow(there) || there.is(ModBlocks.FLOODWATER) || there.is(ModBlocks.HELD_LIGHT)) continue;
			memory.forget(e.getKey());
			boolean upper = s.hasProperty(DoublePlantBlock.HALF) && level.getBlockState(e.getKey().below()).is(s.getBlock());
			if (there.isAir() && (upper || s.canSurvive(level, e.getKey()))) level.setBlock(e.getKey(), s, QUIET);
		}
	}

	/**
	 * Snow that lies neither on the ground nor on top of the tree. It was left behind when the leaves under it went, or
	 * covered when new ones grew above it. Hanging in the air it drops at once, and once it thaws up to `layers` of the rest go.
	 */
	public static void leftover(ServerLevel level, LevelChunk c, int x, int z, int layers) {
		int g = ground(level, x, z), bare = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
		int top = Math.min(g + 32, c.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15));
		if (g == NONE || top < bare) return;
		int onTree = g + (depth(level, x, g, z) + 7) / 8, onGround = bare + (depth(level, x, bare, z) + 7) / 8;
		for (int y = top; y >= bare; y--) {
			if (y >= g && y < onTree || y < onGround) continue;
			BlockPos p = new BlockPos(x, y, z);
			BlockState s = c.getBlockState(p);
			if (!isSnow(s)) continue;
			int left = c.getBlockState(p.below()).isAir() ? 0 : s.getValue(SnowLayerBlock.LAYERS) - layers;
			if (left <= 0) level.setBlock(p, Blocks.AIR.defaultBlockState(), QUIET);
			else if (layers > 0) level.setBlock(p, s.setValue(SnowLayerBlock.LAYERS, left), QUIET);
		}
	}

	// ---------------------------------------------------------------- falling and sliding

	/** Snow gets deeper with altitude, and the canopy only ever holds a dusting. */
	public static int snowfallCap(ServerLevel level, int x, int g, int z) {
		BlockState below = level.getBlockState(new BlockPos(x, g - 1, z));
		if (below.getBlock() instanceof LeavesBlock) return 2;
		if (below.is(ModBlocks.GLACIER)) return Glacier.dusting(x, z);
		return 14 + Math.clamp((g - 66) / 3, 0, 20);
	}

	/** Falling snow evens itself out: a flake lands on the lowest of the level columns around it. */
	public static void snowfall(ServerLevel level, int x, int g, int z, int layers) {
		int low = depth(level, x, g, z), bx = x, bz = z;
		for (Direction dir : Direction.Plane.HORIZONTAL) {
			int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
			if (ground(level, nx, nz) != g || !canLie(level, nx, g, nz)) continue;
			int d = depth(level, nx, g, nz);
			// A column kept bare by the wind stays bare.
			if (d < low && d > 0) {
				low = d;
				bx = nx;
				bz = nz;
			}
		}
		deposit(level, bx, bz, layers);
	}

	/** One layer of snow lands on a column, then the one rule is applied. */
	public static void deposit(ServerLevel level, int x, int z, int layers) {
		int g = ground(level, x, z);
		if (g == NONE) return;
		int was = depth(level, x, g, z);
		if (CatchUp.running()) {
			// Nobody comes home to a wrecked house: roofs fill up to the brink but hold until you are there to see it.
			int limit = steepRoof(level, x, g, z) ? STEEP_ROOF_LIMIT : unsupportedRoof(level, x, g, z) ? ROOF_LIMIT : 0;
			if (limit > 0) {
				if (was < limit - 1) setDepth(level, x, g, z, Math.min(limit - 1, was + layers));
				return;
			}
		}
		int now = setDepth(level, x, g, z, was + layers);
		if (now <= was) return;
		if (steepRoof(level, x, g, z)) {
			if (now >= STEEP_ROOF_LIMIT) dumpRoof(level, x, g, z);
		} else if (now >= ROOF_LIMIT && SeasonConfig.INSTANCE.roofsCollapse && collapseRoof(level, x, g, z)) {
			return;
		} else {
			// Every layer finds its own way down, or a sped up winter would be full of pillars.
			for (int i = now - was; i > 0 && slide(level, x, z) > 0; i--);
		}
	}

	/**
	 * Mountain snow has one rule: a pile two layers taller than its downhill neighbour slides.
	 * On level ground snow holds a gentler heap instead, five layers per block.
	 */
	public static int slide(ServerLevel level, int x, int z) {
		int steps = 0;
		for (; steps < 48; steps++) {
			int g = ground(level, x, z), d = depth(level, x, g, z);
			if (d < 2) break;
			int best = 0, bx = 0, bz = 0;
			for (Direction dir : Direction.Plane.HORIZONTAL) {
				int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
				int ng = ground(level, nx, nz);
				if (ng == NONE || ng > g || ng < g - 2 || !canLie(level, nx, ng, nz)) continue;
				int excess = d - depth(level, nx, ng, nz) - (ng < g ? 2 : 6);
				if (excess + 1 > best) {
					best = excess + 1;
					bx = nx;
					bz = nz;
				}
			}
			if (best == 0) break;
			int bg = ground(level, bx, bz);
			int bd = depth(level, bx, bg, bz);
			if (setDepth(level, bx, bg, bz, bd + 1) <= bd) break;
			setDepth(level, x, g, z, d - 1);
			if (!CatchUp.running()) level.sendParticles(LivingSeasons.SNOW_POWDER, bx + 0.5, bg + bd / 8.0 + 0.3, bz + 0.5, 1, 0.3, 0.1, 0.3, 0.01);
			x = bx;
			z = bz;
		}
		return steps;
	}

	// ---------------------------------------------------------------- roofs

	private static boolean steepRoof(ServerLevel level, int x, int g, int z) {
		return level.getBlockState(new BlockPos(x, g - 1, z)).getBlock() instanceof StairBlock;
	}

	/** Roof columns already on their way down. */
	private static final Set<BlockPos> SLIDING = new HashSet<>();

	public static void clear() {
		SLIDING.clear();
	}

	/** The whole side of a steep roof lets go, lowest row first, and lands in front of the wall below. */
	public static void dumpRoof(ServerLevel level, int x, int g, int z) {
		if (SLIDING.contains(new BlockPos(x, g, z))) return;
		Direction downhill = level.getBlockState(new BlockPos(x, g - 1, z)).getValue(StairBlock.FACING).getOpposite();
		record Cell(int x, int g, int z) {
		}
		List<Cell> side = new ArrayList<>();
		Set<Cell> seen = new HashSet<>();
		ArrayDeque<Cell> queue = new ArrayDeque<>();
		queue.add(new Cell(x, g, z));
		seen.add(queue.peek());
		while (!queue.isEmpty() && side.size() < 400) {
			Cell c = queue.poll();
			side.add(c);
			for (Direction dir : Direction.Plane.HORIZONTAL) {
				int nx = c.x + dir.getStepX(), nz = c.z + dir.getStepZ(), ng = ground(level, nx, nz);
				if (ng == NONE || Math.abs(ng - c.g) > 1) continue;
				BlockState s = level.getBlockState(new BlockPos(nx, ng - 1, nz));
				if (!(s.getBlock() instanceof StairBlock) || s.getValue(StairBlock.FACING).getOpposite() != downhill) continue;
				Cell n = new Cell(nx, ng, nz);
				if (seen.add(n)) queue.add(n);
			}
		}
		int lowest = side.stream().mapToInt(Cell::g).min().orElse(g);
		level.playSound(null, new BlockPos(x, g, z), SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, 2, 0.5F);
		for (Cell c : side) {
			BlockPos key = new BlockPos(c.x, c.g, c.z);
			if (!SLIDING.add(key)) continue;
			SeasonEngine.later(1 + (c.g - lowest) * 3, () -> {
				SLIDING.remove(key);
				int d = ground(level, c.x, c.z) == c.g ? depth(level, c.x, c.g, c.z) : 0;
				if (d == 0) return;
				setDepth(level, c.x, c.g, c.z, 0);
				int ex = c.x, ez = c.z, eg = c.g;
				for (int i = 0; i < 24; i++) {
					ex += downhill.getStepX();
					ez += downhill.getStepZ();
					eg = ground(level, ex, ez);
					if (eg == NONE) return;
					if (!steepRoof(level, ex, eg, ez)) break;
				}
				for (int i = 0; i < d; i++) {
					int out = level.random.nextInt(10);
					int k = out < 5 ? 0 : out < 8 ? 1 : 2;
					heap(level, ex + downhill.getStepX() * k, ez + downhill.getStepZ() * k, c.g);
				}
				level.sendParticles(LivingSeasons.SNOW_POWDER, ex + 0.5, eg + 1.2, ez + 0.5, 5, 0.5, 0.6, 0.5, 0.05);
				level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SNOW_BLOCK.defaultBlockState()), ex + 0.5, eg + 1.5, ez + 0.5, 6, 0.4, 0.8, 0.4, 0.1);
				if (level.random.nextInt(4) == 0) level.playSound(null, new BlockPos(ex, eg, ez), SoundEvents.SNOW_FALL, SoundSource.BLOCKS, 2, 0.6F);
			});
		}
	}

	/** Drops one layer without letting it climb back above the height it fell from. */
	private static void heap(ServerLevel level, int x, int z, int from) {
		int g = ground(level, x, z);
		if (g == NONE || g >= from) return;
		int d = depth(level, x, g, z);
		// Two and a half blocks is plenty for a front door; most of the rest bursts into powder.
		if (d > 20 && level.random.nextInt(8) != 0) return;
		if (g + (d + 1) / 8.0 < from - 1 && setDepth(level, x, g, z, d + 1) > d) slide(level, x, z);
	}

	private static boolean hollowUnder(ServerLevel level, int x, int g, int z) {
		BlockPos roof = new BlockPos(x, g - 1, z);
		return !level.getBlockState(roof.below()).blocksMotion() && !level.getBlockState(roof.below(2)).blocksMotion()
			&& level.getBlockState(roof.below()).getFluidState().isEmpty();
	}

	/** A roof block with air below it on every side: nothing nearby is holding it up. */
	private static boolean unsupportedRoof(ServerLevel level, int x, int g, int z) {
		BlockState s = level.getBlockState(new BlockPos(x, g - 1, z));
		if (s.is(ModBlocks.NATURAL_GROUND) || s.is(ModBlocks.SNOW_PROOF_ROOF) || s.is(BlockTags.LOGS) || s.getBlock() instanceof LeavesBlock
			|| s.hasBlockEntity() || s.getDestroySpeed(level, new BlockPos(x, g - 1, z)) < 0 || !hollowUnder(level, x, g, z)) return false;
		for (Direction dir : Direction.Plane.HORIZONTAL) {
			if (!hollowUnder(level, x + dir.getStepX(), g, z + dir.getStepZ())) return false;
			if (!level.getBlockState(new BlockPos(x + dir.getStepX(), g - 1, z + dir.getStepZ())).blocksMotion()) return false;
		}
		return true;
	}

	/** Flat roofs break at eight. Takes the unsupported middle with it and drops the snow inside. */
	public static boolean collapseRoof(ServerLevel level, int x, int g, int z) {
		if (!unsupportedRoof(level, x, g, z)) return false;
		List<BlockPos> hole = new ArrayList<>();
		Set<BlockPos> seen = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		queue.add(new BlockPos(x, g, z));
		seen.add(queue.peek());
		while (!queue.isEmpty() && hole.size() < 64) {
			BlockPos p = queue.poll();
			hole.add(p);
			for (Direction dir : Direction.Plane.HORIZONTAL) {
				BlockPos n = p.relative(dir);
				if (!seen.contains(n) && ground(level, n.getX(), n.getZ()) == g && depth(level, n.getX(), g, n.getZ()) >= ROOF_LIMIT - 2
					&& unsupportedRoof(level, n.getX(), g, n.getZ())) {
					seen.add(n);
					queue.add(n);
				}
			}
		}
		int[] loads = new int[hole.size()];
		for (int i = 0; i < loads.length; i++) {
			BlockPos p = hole.get(i);
			loads[i] = depth(level, p.getX(), g, p.getZ());
			setDepth(level, p.getX(), g, p.getZ(), 0);
		}
		for (BlockPos p : hole) level.destroyBlock(p.below(), true);
		level.playSound(null, hole.getFirst(), SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 1.5F, 0.6F);
		for (int i = 0; i < loads.length; i++) {
			BlockPos p = hole.get(i);
			int floor = ground(level, p.getX(), p.getZ());
			if (floor == NONE || floor >= g) continue;
			setDepth(level, p.getX(), floor, p.getZ(), depth(level, p.getX(), floor, p.getZ()) + loads[i]);
			level.sendParticles(LivingSeasons.SNOW_POWDER, p.getX() + 0.5, floor + 1, p.getZ() + 0.5, 6, 0.4, 0.5, 0.4, 0.04);
		}
		return true;
	}

	// ---------------------------------------------------------------- wind

	/** Height of whatever blocks the wind here. Tree trunks and canopies let it through. */
	static int windbreak(ServerLevel level, int x, int z) {
		LevelChunk c = chunk(level, x, z);
		if (c == null) return NONE;
		int y = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y - 1, z);
		BlockState s = c.getBlockState(p);
		while (y > level.getMinY() && (s.is(BlockTags.LOGS) || s.getBlock() instanceof LeavesBlock || s.isAir() || !s.blocksMotion() && s.getFluidState().isEmpty()
			|| s.is(ModBlocks.FLOODWATER))) {
			y--;
			s = c.getBlockState(p.move(Direction.DOWN));
		}
		return y;
	}

	/** How many layers can lie at this spot before they stick up into the wind. 0 = fully exposed. */
	public static int shelter(ServerLevel level, SeasonClock clock, int x, int z) {
		int here = windbreak(level, x, z);
		if (here == NONE) return 0;
		int best = 0, prev = here;
		for (int d = 1; d <= 14; d++) {
			int h = windbreak(level, x - Math.round(clock.windX() * d), z - Math.round(clock.windZ() * d));
			if (h == NONE) break;
			// Only a wall counts: ground that merely slopes does not shelter anything.
			if (h - prev >= 2) best = Math.max(best, (int) ((h - here) * 8 - (d - 1) * 5));
			prev = h;
		}
		return Math.max(0, best);
	}

	/** How far away the wall is that the wind hits next, up to six blocks. 0 = none. */
	public static int facing(ServerLevel level, SeasonClock clock, int x, int z) {
		int prev = windbreak(level, x, z);
		for (int d = 1; d <= 6 && prev != NONE; d++) {
			int h = windbreak(level, x + Math.round(clock.windX() * d), z + Math.round(clock.windZ() * d));
			if (h != NONE && h - prev >= 2) return d;
			prev = h;
		}
		return 0;
	}

	/**
	 * How deep snow or leaves may lie that far in front of a wall the wind hits.
	 * Leaves are pinned against it. Snow is swept away right at the wall and makes a low drift a little way out.
	 */
	public static int front(ServerLevel level, SeasonClock clock, int x, int z, int d, boolean leaves) {
		// Not the same everywhere, or it looks like a hedge.
		if (leaves) return d == 1 ? 1 + (int) (SeasonClock.noise(x, 53, z) * 5) : d == 2 ? (int) (SeasonClock.noise(x, 53, z) * 3) : 0;
		if (d <= 1) return 0;
		// A little higher than what lies in the open, farther upwind.
		int g = ground(level, x, z), open = 0, n = 0;
		for (int far = 6; far <= 10; far += 2) {
			int ox = x - Math.round(clock.windX() * far), oz = z - Math.round(clock.windZ() * far), og = ground(level, ox, oz);
			if (og == NONE || Math.abs(og - g) > 1) continue;
			open += depth(level, ox, og, oz);
			n++;
		}
		if (n > 0) open = Math.round((float) open / n);
		int gap = Math.min(4, open * 3 / 10), peak = Math.min(14, open + Math.min(4, open + 1));
		int deep = d == 2 ? gap : d == 3 ? Math.min(gap + 5, peak - 1) : d == 4 ? peak : d == 5 ? Math.max(peak - 2, 0) : Math.min(open + 1, 14);
		// Never so much that it breaks a roof.
		return deep >= ROOF_LIMIT && unsupportedRoof(level, x, g, z) ? ROOF_LIMIT - 1 : deep;
	}

	/** Finds where something blown from here comes to rest: the first sheltered column downwind with room left. Some of it does not get past the wall. */
	public static BlockPos lee(ServerLevel level, SeasonClock clock, int x, int z, int reach, boolean leaves) {
		double side = (level.random.nextDouble() - 0.5) * 0.5;
		double dx = clock.windX() - clock.windZ() * side, dz = clock.windZ() + clock.windX() * side;
		int spin = level.random.nextInt(3) - 1;
		boolean stops = level.random.nextInt(4) == 0;
		for (int d = 1; d <= reach; d++) {
			int cx = x + (int) Math.round(dx * d) + (Math.abs(clock.windZ()) > 0.5 ? spin : 0), cz = z + (int) Math.round(dz * d) + (Math.abs(clock.windX()) > 0.5 ? spin : 0);
			int room = shelter(level, clock, cx, cz);
			if (room == 0) {
				int wall = stops ? facing(level, clock, cx, cz) : 0, y = wall > 0 ? ground(level, cx, cz) : NONE;
				if (y != NONE && (leaves ? FallLeaves.pile(level, cx, y, cz) : depth(level, cx, y, cz)) < front(level, clock, cx, cz, wall, leaves)) return new BlockPos(cx, y, cz);
				continue;
			}
			int g = ground(level, cx, cz);
			if (g == NONE) return null;
			int have = leaves ? FallLeaves.pile(level, cx, g, cz) : depth(level, cx, g, cz);
			if (have < (leaves ? Math.min(room, 14) : room)) return new BlockPos(cx, g, cz);
		}
		return null;
	}

	/** What the wind sweeps off right in front of a wall swirls back and lands in the drift a little way out. */
	private static BlockPos swirl(ServerLevel level, SeasonClock clock, int x, int g, int z, int wall) {
		if (wall > 2 || level.random.nextInt(3) == 0) return null;
		int back = 3 + level.random.nextInt(3) - wall, cx = x - Math.round(clock.windX() * back), cz = z - Math.round(clock.windZ() * back), y = ground(level, cx, cz);
		if (y == NONE || Math.abs(y - g) > 1) return null;
		int there = facing(level, clock, cx, cz);
		return there > 0 && depth(level, cx, y, cz) < front(level, clock, cx, cz, there, false) ? new BlockPos(cx, y, cz) : null;
	}

	/** Wind does to snow what it did to leaves: little on the side it hits, and the other side buried to the roof. */
	public static boolean drift(ServerLevel level, SeasonClock clock, int x, int g, int z, int d) {
		if (d < 1 || level.getBlockState(new BlockPos(x, g - 1, z)).getBlock() instanceof LeavesBlock || steepRoof(level, x, g, z)) return false;
		int room = shelter(level, clock, x, z);
		int wall = room == 0 ? facing(level, clock, x, z) : 0;
		boolean bare = wall > 0;
		if (d <= room || bare && d <= front(level, clock, x, z, wall, false) || !bare && d < 4) return false;
		// In the open only some of the gusts take anything along.
		if (!bare && level.random.nextInt(6) != 0) return true;
		BlockPos to = bare ? swirl(level, clock, x, g, z, wall) : null;
		if (to == null) to = lee(level, clock, x, z, 28, false);
		if (!bare && to == null) return false;
		setDepth(level, x, g, z, d - 1);
		if (to != null) {
			int have = depth(level, to.getX(), to.getY(), to.getZ());
			setDepth(level, to.getX(), to.getY(), to.getZ(), have + 1);
			slide(level, to.getX(), to.getZ());
		}
		// Taking snow away can leave the pile uphill too tall.
		for (Direction dir : Direction.Plane.HORIZONTAL) {
			int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
			if (ground(level, nx, nz) > g) slide(level, nx, nz);
		}
		return true;
	}
}
