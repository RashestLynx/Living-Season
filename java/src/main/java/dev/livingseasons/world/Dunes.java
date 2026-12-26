package dev.livingseasons.world;

import com.mojang.serialization.Codec;
import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.DuneSandBlock;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/**
 * Dunes. The wind lifts one layer of sand at a time and drops it five blocks on. Behind anything that stands up there is
 * no wind: sand that lands there stays, and none is lifted. Sand piled too steep slides. That is all there is to it, and
 * dunes grow, wander with the wind, small ones faster than big ones, bury what is in their way and leave it again.
 * Only sand on top of the land moves, never the land itself.
 */
public class Dunes {
	/** How often in a Minecraft day the wind tries each column. A dune eight blocks tall then moves about half a block a day. */
	private static final double LIFTS_PER_DAY = 4;
	private static final int HOP = 5, MOST_HOPS = 8;
	/** Layers per block. SHADOW: how fast the shelter behind something gets lower, fifteen degrees. STEEPEST: more than this slides, and it can still be walked up. */
	private static final double SHADOW = 2.14;
	private static final int STEEPEST = 4;
	private static final int FARTHEST_SHADOW = 48;
	/** Layers. Sand does not blow up a wall higher than WALL, and flies over holes deeper than HOLE. */
	private static final int WALL = 10, HOLE = 48;
	/** Of what the land missed while nobody was near, this many days are made up for. */
	private static final double MOST_DAYS = 12;
	private static final long BUDGET_NS = 3_000_000;
	/** The dunes a desert starts with: blocks from one to the next, and layers at the highest. */
	private static final double APART = 52, TALLEST = 72;
	/** Blocks around anything built, and along the edge of the desert, where no dune starts, and where they reach full height. */
	private static final int CLEAR = 5, FULL = 16;
	private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	/** Up to when the wind has worked on a chunk, in seasons. Land without it has no dunes yet. */
	private static final AttachmentType<Double> BLOWN = AttachmentRegistry.createPersistent(LivingSeasons.id("dunes"), Codec.DOUBLE);

	private static class Field {
		final LevelChunk chunk;
		/** With dunes turned off: has it been cleared? */
		boolean swept;
		final BitSet desert = new BitSet(256);
		double done;

		Field(ServerLevel level, LevelChunk chunk) {
			this.chunk = chunk;
			for (int i = 0; i < 256; i++) {
				int x = chunk.getPos().getMinBlockX() + (i & 15), z = chunk.getPos().getMinBlockZ() + (i >> 4);
				if (level.getBiome(new BlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1, z)).is(Biomes.DESERT)) desert.set(i);
			}
		}
	}

	/** Land that is awake. The next list is put together while the last one is in use. */
	private static Long2ObjectOpenHashMap<Field> fields = new Long2ObjectOpenHashMap<>(), coming = new Long2ObjectOpenHashMap<>();
	private static List<Field> work = List.of();
	/** Layers that blew out over the edge. As many blow in on the other side, or the desert would run out of sand. */
	private static int adrift;

	public static void init() {
	}

	public static void clear() {
		fields = new Long2ObjectOpenHashMap<>();
		coming = new Long2ObjectOpenHashMap<>();
		work = List.of();
		adrift = 0;
	}

	// ---------------------------------------------------------------- columns

	/** First free y above the ground. Dune sand is not ground, and neither is a cactus. */
	private static int bed(LevelChunk c, int x, int z) {
		int g = c.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, g - 1, z);
		while (c.getBlockState(p).is(Blocks.CACTUS)) p.setY(--g - 1);
		return g;
	}

	private static int depth(LevelChunk c, int x, int g, int z) {
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, g, z);
		for (int d = 0; ; p.move(Direction.UP)) {
			BlockState s = c.getBlockState(p);
			if (!s.is(ModBlocks.DUNE_SAND)) return d;
			int n = s.getValue(DuneSandBlock.LAYERS);
			d += n;
			if (n < 8) return d;
		}
	}

	/** Layers of dune sand here. */
	public static int depth(ServerLevel level, int x, int z) {
		LevelChunk c = SnowPhysics.chunk(level, x, z);
		return c == null ? 0 : depth(c, x, bed(c, x, z), z);
	}

	/** The surface, sand and all, in layers. */
	private static int height(ServerLevel level, int x, int z) {
		LevelChunk c = SnowPhysics.chunk(level, x, z);
		if (c == null) return SnowPhysics.NONE;
		int g = bed(c, x, z);
		return g * 8 + depth(c, x, g, z);
	}

	/** Awake, and desert. */
	private static boolean open(int x, int z) {
		Field f = fields.get(ChunkPos.asLong(x >> 4, z >> 4));
		return f != null && f.desert.get((x & 15) | (z & 15) << 4);
	}

	/** Wild things that sand buries, and that are there again when it has gone. */
	private static boolean coverable(BlockState s) {
		return s.isAir() || s.is(ModBlocks.DUNE_SAND) || s.is(ModBlocks.HELD_LIGHT) || s.is(Blocks.DEAD_BUSH) || s.is(Blocks.SHORT_DRY_GRASS) || s.is(Blocks.TALL_DRY_GRASS) || s.is(Blocks.CACTUS) || s.is(Blocks.CACTUS_FLOWER);
	}

	private static boolean canLie(ServerLevel level, int x, int g, int z) {
		BlockPos p = new BlockPos(x, g, z);
		if (!coverable(level.getBlockState(p))) return false;
		BlockState below = level.getBlockState(p.below());
		return below.is(Blocks.DIRT_PATH) || below.isFaceSturdy(level, p.below(), Direction.UP);
	}

	/** Takes a cactus away before the sand touches it, which would break it. */
	private static void uproot(ServerLevel level, BlockPos at) {
		LevelChunk c = SnowPhysics.chunk(level, at.getX(), at.getZ());
		if (c == null || !c.getBlockState(at).is(Blocks.CACTUS)) return;
		BlockPos.MutableBlockPos p = at.mutable();
		while (c.getBlockState(p.move(Direction.DOWN)).is(Blocks.CACTUS)) ;
		int from = p.getY() + 1, to = from;
		for (BlockState s; (s = c.getBlockState(p.setY(to))).is(Blocks.CACTUS) || s.is(Blocks.CACTUS_FLOWER); to++) ChunkMemory.of(c).put(p, s);
		while (--to >= from) level.setBlock(p.setY(to), Blocks.AIR.defaultBlockState(), QUIET);
	}

	/** Rewrites a column so it is `layers` deep. Returns the depth reached. */
	public static int setDepth(ServerLevel level, int x, int z, int layers) {
		LevelChunk c = SnowPhysics.chunk(level, x, z);
		if (c == null) return 0;
		int g = bed(c, x, z), old = depth(c, x, g, z);
		if (layers == old || layers > 0 && old == 0 && !canLie(level, x, g, z)) return old;
		BlockPos base = new BlockPos(x, g, z);
		for (int i = old / 8; i < (layers + 7) / 8; i++) if (!coverable(level.getBlockState(base.above(i)))) {
			layers = Math.max(old, i * 8);
			break;
		}
		int cells = (Math.max(old, layers) + 7) / 8;
		// Top down when shrinking and bottom up when growing, so nothing is ever left hanging.
		for (int k = 0; k < cells; k++) {
			int i = layers < old ? cells - 1 - k : k, n = Math.clamp(layers - i * 8, 0, 8);
			BlockPos p = base.above(i);
			BlockState was = level.getBlockState(p);
			if (n > 0 && !was.is(ModBlocks.DUNE_SAND)) {
				uproot(level, p);
				for (Direction d : Direction.Plane.HORIZONTAL) uproot(level, p.relative(d));
				if (!was.isAir() && !was.is(ModBlocks.HELD_LIGHT) && !was.is(Blocks.CACTUS)) ChunkMemory.of(c).put(p, was);
			}
			BlockState now = n > 0 ? ModBlocks.DUNE_SAND.defaultBlockState().setValue(DuneSandBlock.LAYERS, n) : was.is(ModBlocks.DUNE_SAND) ? Blocks.AIR.defaultBlockState() : was;
			if (was != now) level.setBlock(p, now, QUIET);
		}
		if (layers == 0) {
			restore(level, c, x, z);
			// A cactus next to it may have waited for this.
			for (Direction d : Direction.Plane.HORIZONTAL) {
				int nx = x + d.getStepX(), nz = z + d.getStepZ();
				LevelChunk n = SnowPhysics.chunk(level, nx, nz);
				if (n != null && depth(level, nx, nz) == 0) restore(level, n, nx, nz);
			}
		}
		return layers;
	}

	/** Puts back what grew here. A cactus waits until there is no sand beside it either. */
	private static void restore(ServerLevel level, LevelChunk c, int x, int z) {
		ChunkMemory memory = ChunkMemory.of(c);
		var remembered = memory.column(x, z);
		if (remembered.isEmpty()) return;
		for (var e : remembered.stream().sorted(Comparator.comparingInt(e -> e.getKey().getY())).toList()) {
			if (!coverable(e.getValue())) continue;
			BlockState there = level.getBlockState(e.getKey());
			if (there.is(ModBlocks.DUNE_SAND)) return;
			if (there.isAir()) {
				if (!e.getValue().canSurvive(level, e.getKey())) return;
				level.setBlock(e.getKey(), e.getValue(), QUIET);
			}
			memory.forget(e.getKey());
		}
	}

	// ---------------------------------------------------------------- the wind

	/** Is this spot behind something, out of the wind? */
	private static boolean sheltered(ServerLevel level, SeasonClock clock, int x, int z, int h) {
		for (int i = 1; i <= FARTHEST_SHADOW; i += i < 12 ? 1 : 2) {
			int up = height(level, x - Math.round(clock.windX() * i), z - Math.round(clock.windZ() * i));
			if (up == SnowPhysics.NONE) return false;
			if (up - h > i * SHADOW) return true;
		}
		return false;
	}

	/** The wind's one try at a column. */
	private static void blow(ServerLevel level, SeasonClock clock, int x, int z, boolean show) {
		if (!open(x, z)) return;
		var random = level.random;
		float wx = clock.windX(), wz = clock.windZ();
		if (adrift > 0 && !open(x - Math.round(wx * HOP), z - Math.round(wz * HOP)) && add(level, x, z)) adrift--;
		int d = depth(level, x, z), h = height(level, x, z);
		if (d == 0) {
			LevelChunk c = SnowPhysics.chunk(level, x, z);
			if (c != null) restore(level, c, x, z);
			return;
		}
		if (sheltered(level, clock, x, z, h)) return;
		int px = x, pz = z, ph = h, tx = x, tz = z;
		boolean gone = false, landed = false;
		for (int hop = 0; hop < MOST_HOPS && !landed && !gone; hop++) {
			int fx = px, fz = pz;
			for (int i = 1; i <= HOP; i++) {
				int nx = fx + Math.round(wx * i), nz = fz + Math.round(wz * i);
				if (!open(nx, nz)) {
					gone = true;
					break;
				}
				int nh = height(level, nx, nz);
				if (nh - ph > WALL) {
					// It drops at the foot of the wall.
					landed = true;
					break;
				}
				px = nx;
				pz = nz;
				ph = Math.max(nh, h - HOLE);
			}
			if (gone) break;
			int at = height(level, px, pz);
			if (h - at > HOLE) {
				landed = false;
				continue;
			}
			// Sand bounces off hard ground more often than off sand.
			landed |= random.nextDouble() < (depth(level, px, pz) > 0 ? 0.6 : 0.4) || sheltered(level, clock, px, pz, at);
			tx = px;
			tz = pz;
		}
		if (!gone && (tx == x && tz == z || !add(level, tx, tz))) return;
		if (gone) adrift = Math.min(adrift + 1, 100_000);
		setDepth(level, x, z, d - 1);
		cave(level, x, z);
		if (show && random.nextInt(2) == 0) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SAND.defaultBlockState()), x + 0.5, h / 8.0 + 0.15, z + 0.5, 2, 0.3, 0.05, 0.3, 0.05);
	}

	/** One layer lands, and slides on if that makes it too steep. False if it cannot lie here. */
	private static boolean add(ServerLevel level, int x, int z) {
		int was = depth(level, x, z);
		if (setDepth(level, x, z, was + 1) <= was) return false;
		for (int steps = 0; steps < 64; steps++) {
			int h = height(level, x, z), low = h - STEEPEST, bx = 0, bz = 0;
			boolean slides = false;
			for (Direction dir : Direction.Plane.HORIZONTAL) {
				int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
				if (!open(nx, nz)) continue;
				int nh = height(level, nx, nz);
				if (nh >= low || h - nh > HOLE) continue;
				low = nh;
				bx = nx;
				bz = nz;
				slides = true;
			}
			if (!slides || !move(level, x, z, bx, bz)) break;
			x = bx;
			z = bz;
		}
		return true;
	}

	/** Where sand was taken away, what stands too steep beside it comes down. */
	private static void cave(ServerLevel level, int x, int z) {
		for (int steps = 0; steps < 64; steps++) {
			int high = height(level, x, z) + STEEPEST, bx = 0, bz = 0;
			boolean slides = false;
			for (Direction dir : Direction.Plane.HORIZONTAL) {
				int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
				if (!open(nx, nz) || depth(level, nx, nz) == 0) continue;
				int nh = height(level, nx, nz);
				if (nh <= high) continue;
				high = nh;
				bx = nx;
				bz = nz;
				slides = true;
			}
			if (!slides || !move(level, bx, bz, x, z)) return;
			x = bx;
			z = bz;
		}
	}

	private static boolean move(ServerLevel level, int x, int z, int toX, int toZ) {
		int d = depth(level, x, z), there = depth(level, toX, toZ);
		if (d == 0 || setDepth(level, toX, toZ, there + 1) <= there) return false;
		setDepth(level, x, z, d - 1);
		return true;
	}

	// ---------------------------------------------------------------- the first dunes

	private static double smooth(double x, int y, double z, double size) {
		int X = (int) Math.floor(x / size), Z = (int) Math.floor(z / size);
		double u = x / size - X, v = z / size - Z;
		u = u * u * (3 - 2 * u);
		v = v * v * (3 - 2 * v);
		return (SeasonClock.noise(X, y, Z) * (1 - u) + SeasonClock.noise(X + 1, y, Z) * u) * (1 - v) + (SeasonClock.noise(X, y, Z + 1) * (1 - u) + SeasonClock.noise(X + 1, y, Z + 1) * u) * v;
	}

	/** Where the wind blew before anybody came, in degrees. The same all over the world, or the first dunes would not fit together. New worlds start with this wind. */
	static double heading(ServerLevel level) {
		return SeasonClock.noise((int) level.getSeed(), 57, (int) (level.getSeed() >> 32)) * 360;
	}

	/** Layers of sand the wind has left here before anybody came: long slopes facing the wind, steep ones behind. */
	public static double first(ServerLevel level, int x, int z) {
		double heading = Math.toRadians(heading(level)), c = Math.cos(heading), s = Math.sin(heading), along = x * c + z * s, across = z * c - x * s;
		double tall = TALLEST * Math.clamp((smooth(along, 51, across, 70) - 0.3) * 2.2, 0, 1);
		if (tall < 6) return 0;
		double at = along + smooth(along, 53, across, 45) * 50, t = at - Math.floor(at / APART) * APART;
		double lee = tall / (STEEPEST - 0.5), crest = APART - lee, up = Math.min(1, t / crest);
		return tall * (t < crest ? up * up * (3 - 2 * up) : 1 - (t - crest) / lee);
	}

	/** Nothing but land the desert came with. */
	private static boolean wild(ServerLevel level, LevelChunk c, int x, int z) {
		int g = bed(c, x, z);
		BlockPos p = new BlockPos(x, g, z);
		BlockState s = c.getBlockState(p.below());
		return coverable(c.getBlockState(p)) && (s.is(BlockTags.SAND) || s.is(Blocks.SANDSTONE) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY))
			&& level.getBiome(p).is(Biomes.DESERT);
	}

	/** Gives land its first dunes, once. The chunks around it have to be there. */
	static void begin(ServerLevel level, LevelChunk chunk) {
		begin(level, chunk, false);
	}

	/** any: is it known that some of it is desert? */
	private static void begin(ServerLevel level, LevelChunk chunk, boolean any) {
		if (!SeasonConfig.INSTANCE.dunes || chunk.hasAttached(BLOWN)) return;
		int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
		// Most land is no desert. Biomes are four blocks wide, so sixteen looks are enough to tell.
		for (int i = 0; i < 16 && !any; i++) {
			int x = x0 + 2 + i % 4 * 4, z = z0 + 2 + i / 4 * 4;
			any = level.getBiome(new BlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1, z)).is(Biomes.DESERT);
		}
		if (!any) return;
		List<int[]> kept = new ArrayList<>();
		for (int x = x0 - FULL; x < x0 + 16 + FULL; x += 2) for (int z = z0 - FULL; z < z0 + 16 + FULL; z += 2) {
			LevelChunk c = SnowPhysics.chunk(level, x, z);
			if (c == null) return;
			if (!wild(level, c, x, z)) kept.add(new int[]{x, z});
		}
		for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
			double d = first(level, x, z), near = FULL;
			if (d < 1) continue;
			for (int[] k : kept) near = Math.min(near, Math.hypot(k[0] - x, k[1] - z));
			int layers = (int) (d * Math.clamp((near - CLEAR) / (FULL - CLEAR), 0, 1));
			if (layers > 0) setDepth(level, x, z, layers);
		}
		chunk.setAttached(BLOWN, SeasonEngine.total());
	}

	/** With dunes turned off the sand goes, and the land is as it was. */
	private static void end(ServerLevel level, LevelChunk chunk) {
		for (int i = 0; i < 256; i++) setDepth(level, chunk.getPos().getMinBlockX() + (i & 15), chunk.getPos().getMinBlockZ() + (i >> 4), 0);
		chunk.removeAttached(BLOWN);
	}

	// ---------------------------------------------------------------- ticking

	/** Called for every chunk that is awake. */
	public static void awake(ServerLevel level, LevelChunk chunk) {
		if (level.getGameTime() % 20 != 0) return;
		long key = chunk.getPos().toLong();
		Field old = fields.get(key);
		coming.put(key, old != null && old.chunk == chunk ? old : new Field(level, chunk));
	}

	public static void tick(ServerLevel level) {
		long until = System.nanoTime() + BUDGET_NS;
		if (!coming.isEmpty()) {
			fields = coming;
			coming = new Long2ObjectOpenHashMap<>();
			work = new ArrayList<>();
			for (Field f : fields.values()) if (!f.desert.isEmpty()) work.add(f);
		}
		if (work.isEmpty()) return;
		double total = SeasonEngine.total(), days = SeasonConfig.INSTANCE.daysPerYear / 4, each = 1 / (days * LIFTS_PER_DAY * 256);
		int start = level.random.nextInt(work.size()), idle = 0;
		// A few looks at every chunk in turn: they all have to move on together, or sand would heap up between them.
		for (int i = start; idle < work.size() && System.nanoTime() < until; i++) {
			Field f = work.get(i % work.size());
			idle++;
			if (SnowPhysics.chunk(level, f.chunk.getPos().getMinBlockX(), f.chunk.getPos().getMinBlockZ()) != f.chunk) continue;
			Double blown = f.chunk.getAttached(BLOWN);
			if (!SeasonConfig.INSTANCE.dunes) {
				// Sand may also have blown in before the chunk got dunes of its own.
				if (blown != null || !f.swept) end(level, f.chunk);
				f.swept = true;
				continue;
			}
			f.swept = false;
			if (blown == null) {
				if (i - start < work.size()) begin(level, f.chunk, true);
				continue;
			}
			f.done = Math.max(Math.max(f.done, blown), total - MOST_DAYS / days);
			double owed = (total - f.done) / each;
			if (owed < 1) continue;
			idle = 0;
			for (int n = (int) Math.min(owed, 8); n > 0; n--) {
				blow(level, SeasonClock.current, f.chunk.getPos().getMinBlockX() + level.random.nextInt(16), f.chunk.getPos().getMinBlockZ() + level.random.nextInt(16), owed < 100);
				f.done += each;
			}
			// Half a day at a time, or the chunk would have to be saved again and again.
			if (f.done - blown > 0.5 / days) f.chunk.setAttached(BLOWN, f.done);
		}
	}

	/** Lets this many days of wind blow over some chunks at once, for tests. */
	public static void simulate(ServerLevel level, SeasonClock clock, List<LevelChunk> chunks, double days) {
		fields = new Long2ObjectOpenHashMap<>();
		for (LevelChunk c : chunks) fields.put(c.getPos().toLong(), new Field(level, c));
		for (long n = (long) (days * LIFTS_PER_DAY * 256 * chunks.size()); n > 0; n--) {
			LevelChunk c = chunks.get(level.random.nextInt(chunks.size()));
			blow(level, clock, c.getPos().getMinBlockX() + level.random.nextInt(16), c.getPos().getMinBlockZ() + level.random.nextInt(16), false);
		}
		clear();
	}

	/** Lays the first dunes on some chunks, or takes them away again, for tests. */
	public static void lay(ServerLevel level, List<LevelChunk> chunks, boolean on) {
		for (LevelChunk c : chunks) if (on) begin(level, c);
		else end(level, c);
	}
}
