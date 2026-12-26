package dev.livingseasons.world;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.block.LeafPileBlock;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

public class FallLeaves {
	private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	/** Layers needed to break a fall. */
	private static final int DEEP = 4;

	/** Goes down through the canopy of one column, letting leaves drop. */
	public static void drop(ServerLevel level, SeasonClock clock, LevelChunk chunk, int x, int z, double boost) {
		int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
		int floor = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
		if (top - floor < 1 && !(chunk.getBlockState(new BlockPos(x, top, z)).getBlock() instanceof LeavesBlock)) return;
		ChunkMemory memory = ChunkMemory.of(chunk);
		for (int y = top; y > top - 24 && y > level.getMinY(); y--) {
			BlockPos p = new BlockPos(x, y, z);
			BlockState s = chunk.getBlockState(p);
			if (!(s.getBlock() instanceof LeavesBlock)) {
				if (s.blocksMotion() && !s.is(BlockTags.LOGS)) return;
				continue;
			}
			if (!s.is(ModBlocks.DECIDUOUS) || s.getValue(LeavesBlock.PERSISTENT)) continue;
			if (level.random.nextDouble() >= clock.leafDrop(y) * 0.03 * boost) continue;
			if (y == top) SnowPhysics.setDepth(level, x, top + 1, z, 0);
			memory.put(p, s);
			level.setBlock(p, Blocks.AIR.defaultBlockState(), QUIET);
			if (!CatchUp.running()) level.sendParticles(LivingSeasons.DRIFTING_LEAF, x + 0.5, y + 0.3, z + 0.5, 2, 0.4, 0.3, 0.4, 0);
			blow(level, clock, x, z);
		}
	}

	/** A tornado strips one column of its canopy. The leaves grow back like any others. */
	static void tear(ServerLevel level, int x, int z) {
		LevelChunk chunk = SnowPhysics.chunk(level, x, z);
		if (chunk == null) return;
		int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
		for (int y = top; y > top - 24 && y > level.getMinY(); y--) {
			BlockPos p = new BlockPos(x, y, z);
			BlockState s = chunk.getBlockState(p);
			if (!(s.getBlock() instanceof LeavesBlock)) {
				if (s.blocksMotion() && !s.is(BlockTags.LOGS)) return;
				continue;
			}
			if (s.getValue(LeavesBlock.PERSISTENT) || !Seasonal.is(level.getBiome(p).value())) continue;
			if (y == top) SnowPhysics.setDepth(level, x, top + 1, z, 0);
			ChunkMemory.of(chunk).put(p, s);
			level.setBlock(p, Blocks.AIR.defaultBlockState(), QUIET);
			level.sendParticles(LivingSeasons.DRIFTING_LEAF, x + 0.5, y + 0.3, z + 0.5, 3, 0.5, 0.5, 0.5, 0.3);
		}
	}

	/** Leaves come back where they were, provided the trunk is still standing. */
	public static void regrow(ServerLevel level, SeasonClock clock, LevelChunk chunk, int x, int z, double boost) {
		ChunkMemory memory = ChunkMemory.of(chunk);
		for (var e : memory.column(x, z)) {
			if (!(e.getValue().getBlock() instanceof LeavesBlock) || !clock.leavesRegrow(e.getKey().getY())) continue;
			if (level.random.nextDouble() >= 0.02 * boost) continue;
			BlockPos p = e.getKey();
			memory.forget(p);
			if (level.getBlockState(p).isAir() && nearLog(level, p)) level.setBlock(p, e.getValue(), QUIET);
		}
	}

	private static boolean nearLog(ServerLevel level, BlockPos p) {
		for (BlockPos q : BlockPos.betweenClosed(p.offset(-4, -3, -4), p.offset(4, 2, 4)))
			if (level.hasChunkAt(q) && level.getBlockState(q).is(BlockTags.LOGS)) return true;
		return false;
	}

	/** Some leaves ride the wind until a wall shelters them. The rest settle in heaps around the tree. */
	public static void blow(ServerLevel level, SeasonClock clock, int x, int z) {
		var random = level.random;
		if (random.nextInt(5) > 1 && SnowPhysics.shelter(level, clock, x, z) <= 0) {
			BlockPos to = SnowPhysics.lee(level, clock, x, z, 32, true);
			if (to != null) {
				add(level, to.getX(), to.getZ(), 2);
				return;
			}
		}
		int cx = x + (int) Math.round(clock.windX() * random.nextDouble() * 2 + random.nextInt(3) - 1), cz = z + (int) Math.round(clock.windZ() * random.nextDouble() * 2 + random.nextInt(3) - 1);
		int g = ground(level, cx, cz);
		if (g != SnowPhysics.NONE && pile(level, cx, g, cz) < heap(cx, cz) && !level.getBlockState(new BlockPos(cx, g - 1, cz)).is(BlockTags.LOGS)) add(level, cx, cz, 2);
	}

	/** How deep leaves lie in the open: patchy, from a thin cover to heaps deep enough to land in. */
	private static int heap(int x, int z) {
		return 1 + (int) (SeasonClock.noise(x >> 1, 7, z >> 1) * 6);
	}

	/** Wind picks loose piles up again and carries them to the nearest wall. */
	public static void sweep(ServerLevel level, SeasonClock clock, int x, int g, int z) {
		int have = pile(level, x, g, z);
		if (have <= heap(x, z) || SnowPhysics.shelter(level, clock, x, z) > 0) return;
		// Pinned against a wall.
		int wall = SnowPhysics.facing(level, clock, x, z);
		if (wall > 0 && have <= SnowPhysics.front(level, clock, x, z, wall, true)) return;
		BlockPos to = SnowPhysics.lee(level, clock, x, z, 24, true);
		if (to == null) return;
		set(level, x, g, z, have, have - 1);
		add(level, to.getX(), to.getZ(), 1);
	}

	public static int pile(ServerLevel level, int x, int g, int z) {
		int n = 0;
		for (BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, g, z); level.getBlockState(p).is(ModBlocks.LEAF_PILE); p.move(Direction.UP))
			n += level.getBlockState(p).getValue(LeafPileBlock.LAYERS);
		return n;
	}

	public static void add(ServerLevel level, int x, int z, int layers) {
		LevelChunk c = SnowPhysics.chunk(level, x, z);
		if (c == null) return;
		for (int i = 0; i < layers; i++) {
			// Settle toward the lowest neighbour so heaps get sloping sides.
			int cx = x, cz = z;
			for (int step = 0; step < 4; step++) {
				int g = ground(level, cx, cz), n = pile(level, cx, g, cz), bx = cx, bz = cz;
				for (Direction d : Direction.Plane.HORIZONTAL) {
					int nx = cx + d.getStepX(), nz = cz + d.getStepZ(), ng = ground(level, nx, nz);
					if (ng == g && n - pile(level, nx, ng, nz) >= 4 && free(level, nx, ng, nz)) {
						bx = nx;
						bz = nz;
					}
				}
				if (bx == cx && bz == cz) break;
				cx = bx;
				cz = bz;
			}
			int g = ground(level, cx, cz);
			if (g != SnowPhysics.NONE && free(level, cx, g, cz)) {
				int n = pile(level, cx, g, cz);
				set(level, cx, g, cz, n, n + 1);
			}
		}
	}

	private static int ground(ServerLevel level, int x, int z) {
		LevelChunk c = SnowPhysics.chunk(level, x, z);
		return c == null ? SnowPhysics.NONE : c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
	}

	private static boolean free(ServerLevel level, int x, int g, int z) {
		BlockPos p = new BlockPos(x, g, z);
		BlockState s = level.getBlockState(p);
		return (s.isAir() || s.is(ModBlocks.LEAF_PILE) || SnowPhysics.isTuft(s)) && level.getBlockState(p.below()).getFluidState().isEmpty()
			&& ModBlocks.LEAF_PILE.defaultBlockState().canSurvive(level, p);
	}

	private static void set(ServerLevel level, int x, int g, int z, int old, int now) {
		LevelChunk c = SnowPhysics.chunk(level, x, z);
		for (int i = Math.max(old, now) / 8; i >= 0; i--) {
			BlockPos p = new BlockPos(x, g + i, z);
			BlockState was = level.getBlockState(p);
			int n = Math.clamp(now - i * 8, 0, 8);
			if (n > 0) {
				if (SnowPhysics.isTuft(was) && !was.hasProperty(net.minecraft.world.level.block.DoublePlantBlock.HALF)) ChunkMemory.of(c).put(p, was);
				level.setBlock(p, ModBlocks.LEAF_PILE.defaultBlockState().setValue(LeafPileBlock.LAYERS, n), QUIET);
			} else if (was.is(ModBlocks.LEAF_PILE)) level.setBlock(p, Blocks.AIR.defaultBlockState(), QUIET);
		}
		if (now == 0) SnowPhysics.restorePlants(level, c, x, z);
	}

	/** Piles rot away during spring. */
	public static void rot(ServerLevel level, int x, int g, int z) {
		int have = pile(level, x, g, z);
		if (have > 0) set(level, x, g, z, have, have - 1);
	}

	public static boolean cushions(ServerLevel level, Entity entity) {
		BlockPos feet = BlockPos.containing(entity.position());
		for (BlockPos p : new BlockPos[]{feet, feet.above()}) {
			BlockState s = level.getBlockState(p);
			if (s.is(ModBlocks.LEAF_PILE) && (s.getValue(LeafPileBlock.LAYERS) >= DEEP || !p.equals(feet))) {
				burst(level, entity.position(), 60);
				level.playSound(null, p, SoundEvents.AZALEA_LEAVES_BREAK, SoundSource.BLOCKS, 1.5F, 0.7F);
				return true;
			}
		}
		return false;
	}

	public static void burst(ServerLevel level, Vec3 at, int count) {
		level.sendParticles(LivingSeasons.DRIFTING_LEAF, at.x, at.y + 1, at.z, count, 0.6, 0.6, 0.6, 0.25);
	}
}
