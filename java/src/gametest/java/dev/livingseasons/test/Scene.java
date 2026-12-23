package dev.livingseasons.test;

import dev.livingseasons.world.SeasonEngine;
import dev.livingseasons.world.SnowPhysics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.IntPredicate;
import java.util.function.Predicate;

/** The set from the video: a mountain behind a red-roofed house, a flat-roofed hut, a farm and a river. North is uphill. */
public class Scene {
	static final int W = 48, NORTH = -78, SOUTH = 46;
	final ServerLevel level;
	final int ox, oz, y;

	Scene(ServerLevel level, int ox, int oz, int groundY) {
		this.level = level;
		this.ox = ox;
		this.oz = oz;
		this.y = groundY;
	}

	BlockPos at(int x, int dy, int z) {
		return new BlockPos(ox + x, y + dy, oz + z);
	}

	void set(int x, int dy, int z, BlockState s) {
		level.setBlock(at(x, dy, z), s, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
	}

	BlockState get(int x, int dy, int z) {
		return level.getBlockState(at(x, dy, z));
	}

	static int hill(int x, int z) {
		return z >= -18 ? 0 : Math.min(46, (int) ((-18 - z) * 0.8));
	}

	int depth(int x, int z) {
		return SnowPhysics.depth(level, ox + x, oz + z);
	}

	void load() {
		for (int x = -W - 16; x <= W + 16; x += 16) for (int z = NORTH - 16; z <= SOUTH + 16; z += 16) {
			level.setChunkForced((ox + x) >> 4, (oz + z) >> 4, true);
			level.getChunk((ox + x) >> 4, (oz + z) >> 4);
		}
	}

	void build() {
		for (int x = -W; x <= W; x++) for (int z = NORTH; z <= SOUTH; z++) {
			int h = hill(x, z);
			for (int k = 0; k <= h; k++) set(x, k - 1, z, k == h ? Blocks.GRASS_BLOCK.defaultBlockState() : k > h - 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState());
			if (z < 30 && Math.floorMod(x * 7 + z * 13 + x * z, 9) == 0) set(x, h, z, Blocks.SHORT_GRASS.defaultBlockState());
		}
		// River with a sandy bank.
		for (int x = -W; x <= W; x++) for (int z = 29; z <= 40; z++) {
			boolean bank = z == 29 || z == 40;
			for (int k = -3; k <= -1; k++) set(x, k, z, bank && k == -1 ? Blocks.SAND.defaultBlockState() : bank || k == -3 ? Blocks.DIRT.defaultBlockState() : Blocks.WATER.defaultBlockState());
		}
		// Farm.
		for (int x = -22; x <= -9; x++) for (int z = 19; z <= 27; z++) {
			set(x, 0, z, Blocks.AIR.defaultBlockState());
			set(x, -1, z, Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
			set(x, 0, z, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, z < 23 ? 7 : 3));
		}
		house();
		hut();
		// A forest on the west side of the slope only. The slope behind the house has been cut.
		for (int x = -W + 3; x <= -20; x += 5) for (int z = NORTH + 6; z <= -20; z += 5) tree(x + Math.floorMod(z, 3), z, (x + z) % 3 == 0);
		for (int x = 16; x <= W - 4; x += 7) for (int z = 12; z <= 24; z += 6) tree(x, z, x % 2 == 0);
		for (int x = -W + 4; x <= -18; x += 6) for (int z = -13; z <= 6; z += 5) tree(x, z, z % 2 == 0);
		// A line of torches from the house to the river.
		for (int z = 3; z <= 27; z += 4) {
			set(0, 0, z, Blocks.TORCH.defaultBlockState());
		}
	}

	/** 13 x 7 with a steep stair roof running east-west, eaves at dy 4. */
	void house() {
		for (int x = -6; x <= 6; x++) for (int z = -9; z <= -3; z++) for (int k = 0; k < 5; k++) {
			boolean wall = x == -6 || x == 6 || z == -9 || z == -3;
			boolean corner = Math.abs(x) == 6 && (z == -9 || z == -3);
			set(x, k, z, !wall ? Blocks.AIR.defaultBlockState() : corner ? Blocks.STRIPPED_DARK_OAK_WOOD.defaultBlockState() : k == 0 ? Blocks.COBBLESTONE.defaultBlockState()
				: k == 2 && Math.abs(x) == 3 ? Blocks.GLASS.defaultBlockState() : Blocks.OAK_PLANKS.defaultBlockState());
		}
		for (int k = 0; k < 2; k++) set(0, k, -3, Blocks.AIR.defaultBlockState());
		for (int row = 0; row <= 5; row++) for (int x = -7; x <= 7; x++) {
			int south = -1 - row, north = -11 + row;
			if (south == north) {
				set(x, 3 + row, south, Blocks.MANGROVE_PLANKS.defaultBlockState());
				continue;
			}
			set(x, 3 + row, south, Blocks.MANGROVE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
			set(x, 3 + row, north, Blocks.MANGROVE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
			if (Math.abs(x) == 6) for (int z = north + 1; z < south; z++) set(x, 3 + row, z, Blocks.OAK_PLANKS.defaultBlockState());
		}
	}

	/** 9 x 7 hut with a flat plank roof at dy 3. */
	void hut() {
		for (int x = 22; x <= 30; x++) for (int z = -8; z <= -2; z++) {
			boolean wall = x == 22 || x == 30 || z == -8 || z == -2;
			for (int k = 0; k < 3; k++) set(x, k, z, wall ? Blocks.OAK_PLANKS.defaultBlockState() : Blocks.AIR.defaultBlockState());
			set(x, 3, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
		}
	}

	void tree(int x, int z, boolean birch) {
		int h = hill(x, z);
		BlockState log = (birch ? Blocks.BIRCH_LOG : Blocks.OAK_LOG).defaultBlockState();
		BlockState leaf = (birch ? Blocks.BIRCH_LEAVES : Blocks.OAK_LEAVES).defaultBlockState().setValue(LeavesBlock.DISTANCE, 1);
		for (int dy = 3; dy <= 6; dy++) {
			int r = dy < 5 ? 2 : 1;
			for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
				if (Math.abs(dx) == r && Math.abs(dz) == r && dy != 3 && dy != 5) continue;
				if (get(x + dx, h + dy, z + dz).isAir()) set(x + dx, h + dy, z + dz, leaf);
			}
		}
		for (int k = 0; k < 6; k++) set(x, h + k, z, log);
	}

	int count(Predicate<BlockState> test, IntPredicate xs, IntPredicate zs) {
		int n = 0;
		for (int x = -W; x <= W; x++) if (xs.test(x)) for (int z = NORTH; z <= SOUTH; z++) if (zs.test(z))
			for (int k = -3; k <= hill(x, z) + 14; k++) if (test.test(get(x, k, z))) n++;
		return n;
	}

	int count(Predicate<BlockState> test) {
		return count(test, x -> true, z -> true);
	}

	/** Mean snow depth over an area. */
	double snow(int x0, int x1, int z0, int z1) {
		double sum = 0;
		for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) sum += depth(x, z);
		return sum / ((x1 - x0 + 1) * (z1 - z0 + 1));
	}

	/** Gives every column its share of season work without waiting for real ticks. */
	void simulate(int visits) {
		int w = 2 * W + 1, h = SOUTH - NORTH + 1;
		for (int i = 0; i < visits * w * h; i++) {
			int x = ox - W + level.random.nextInt(w), z = oz + NORTH + level.random.nextInt(h);
			var chunk = SnowPhysics.chunk(level, x, z);
			if (chunk != null) SeasonEngine.visit(level, chunk, x, z, 1);
		}
	}
}
