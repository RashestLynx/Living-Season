package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.Map;

/**
 * Light nobody sees or touches. No block shines brighter than 15, which does not reach the corners of a big room, so a
 * lit chandelier puts some of these around it, never past a wall. Each knows where its chandelier is and goes when that
 * does not want it any more. Building into one just replaces it. bedrock/behavior/scripts/glow.js does the same.
 */
public class GlowBlock extends Block {
	static final int EVERY = 100;
	private static final int STRAIGHT = 8, DIAGONAL = 6, DOWN = 8, NEAREST = 2;
	private static final int[][] WAYS = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}};
	/** From the chandelier: which way, how many steps, and how far below it. */
	private static final IntegerProperty WAY = IntegerProperty.create("way", 0, 7), FAR = IntegerProperty.create("far", NEAREST, STRAIGHT), DROP = IntegerProperty.create("drop", 0, DOWN);

	public GlowBlock(Properties props) {
		super(props);
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return simpleCodec(GlowBlock::new);
	}

	private static boolean open(Level level, BlockPos p) {
		BlockState s = level.getBlockState(p);
		return s.getFluidState().isEmpty() && (s.getBlock() instanceof LightBlock || s.getCollisionShape(level, p).isEmpty());
	}

	/** Where a chandelier here wants its lights, or null while part of the room is not loaded. */
	private static Map<BlockPos, BlockState> spots(ServerLevel level, BlockPos lamp) {
		if (!level.hasChunksAt(lamp.offset(-STRAIGHT, 0, -STRAIGHT), lamp.offset(STRAIGHT, 0, STRAIGHT))) return null;
		Map<BlockPos, BlockState> all = new HashMap<>();
		ring(level, lamp, 0, all);
		// A second ring at the height of people's heads, unless the ceiling is very low.
		int room = 0;
		while (room <= DOWN && !level.isOutsideBuildHeight(lamp.below(room + 1)) && open(level, lamp.below(room + 1))) room++;
		if (room >= 3) ring(level, lamp, room - 1, all);
		return all;
	}

	private static void ring(ServerLevel level, BlockPos lamp, int drop, Map<BlockPos, BlockState> all) {
		for (int way = 0; way < WAYS.length; way++) {
			int dx = WAYS[way][0], dz = WAYS[way][1], best = 0;
			BlockPos p = lamp.below(drop);
			for (int far = 1; far <= (dx != 0 && dz != 0 ? DIAGONAL : STRAIGHT); far++) {
				// Not through the crack where two walls meet.
				if (dx != 0 && dz != 0 && !(open(level, p.offset(dx, 0, 0)) && open(level, p.offset(0, 0, dz)))) break;
				p = p.offset(dx, 0, dz);
				if (!open(level, p)) break;
				BlockState s = level.getBlockState(p);
				if (far >= NEAREST && (s.isAir() || s.is(ModBlocks.GLOW))) best = far;
			}
			if (best > 0) all.put(lamp.offset(dx * best, -drop, dz * best), ModBlocks.GLOW.defaultBlockState().setValue(WAY, way).setValue(FAR, best).setValue(DROP, drop));
		}
	}

	static void spread(ServerLevel level, BlockPos lamp) {
		Map<BlockPos, BlockState> spots = spots(level, lamp);
		if (spots != null) spots.forEach((p, s) -> {
			if (level.getBlockState(p).isAir()) level.setBlock(p, s, UPDATE_CLIENTS);
		});
	}

	/** Those this misses go by themselves, a little later. */
	static void clear(ServerLevel level, BlockPos lamp) {
		Map<BlockPos, BlockState> spots = spots(level, lamp);
		if (spots != null) spots.forEach((p, s) -> {
			if (level.getBlockState(p) == s) level.setBlock(p, Blocks.AIR.defaultBlockState(), UPDATE_CLIENTS);
		});
	}

	@Override
	protected void onPlace(BlockState s, Level level, BlockPos pos, BlockState old, boolean moved) {
		level.scheduleTick(pos, this, EVERY);
	}

	@Override
	protected void tick(BlockState s, ServerLevel level, BlockPos pos, RandomSource random) {
		int[] way = WAYS[s.getValue(WAY)];
		int far = s.getValue(FAR);
		BlockPos lamp = pos.offset(-way[0] * far, s.getValue(DROP), -way[1] * far);
		Map<BlockPos, BlockState> spots = spots(level, lamp);
		if (spots != null) {
			BlockState l = level.getBlockState(lamp);
			boolean lit = l.getBlock() instanceof LightBlock b && b.hangs() && l.getValue(LightBlock.LIT);
			if (!lit || spots.get(pos) != s) {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), UPDATE_CLIENTS);
				return;
			}
		}
		level.scheduleTick(pos, this, EVERY);
	}

	@Override
	protected RenderShape getRenderShape(BlockState s) {
		return RenderShape.INVISIBLE;
	}

	@Override
	protected boolean propagatesSkylightDown(BlockState s) {
		return true;
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return Shapes.empty();
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		b.add(WAY, FAR, DROP);
	}
}
