package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** Side by side they become one wide television. A click turns all of it on or off. */
public class TvBlock extends RowBlock {
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	/** No television goes on for longer than this. */
	private static final int MOST = 64;

	public TvBlock(Properties props) {
		super(props, 0, Block.box(0, 0, 6, 16, 16, 11));
		registerDefaultState(defaultBlockState().setValue(LIT, false));
	}

	@Override
	protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
		return simpleCodec(TvBlock::new);
	}

	/** A new one next to one that is on comes on, too. */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		BlockState s = super.getStateForPlacement(c);
		Direction f = s.getValue(FACING);
		boolean on = s.getValue(LEFT) && c.getLevel().getBlockState(c.getClickedPos().relative(f.getCounterClockWise())).getValue(LIT)
			|| s.getValue(RIGHT) && c.getLevel().getBlockState(c.getClickedPos().relative(f.getClockWise())).getValue(LIT);
		return s.setValue(LIT, on);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) return InteractionResult.SUCCESS;
		boolean on = !s.getValue(LIT);
		level.setBlock(pos, s.setValue(LIT, on), UPDATE_ALL);
		Direction f = s.getValue(FACING);
		for (Direction d : List.of(f.getCounterClockWise(), f.getClockWise())) {
			BlockPos p = pos.relative(d);
			for (int i = 0; i < MOST; i++, p = p.relative(d)) {
				BlockState n = level.getBlockState(p);
				if (!n.is(this) || n.getValue(FACING) != f) break;
				level.setBlock(p, n.setValue(LIT, on), UPDATE_ALL);
			}
		}
		level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3F, on ? 1.2F : 1);
		return InteractionResult.SUCCESS;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		super.createBlockStateDefinition(b);
		b.add(LIT);
	}
}
