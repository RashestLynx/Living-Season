package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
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

/** Two blocks tall. A click on either turns it on or off. */
public class FloorLampBlock extends Block {
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
	private static final VoxelShape LOWER = Shapes.or(Block.box(5, 0, 5, 11, 1, 11), Block.box(7, 1, 7, 9, 20, 9), Block.box(3, 20, 3, 13, 28, 13)), UPPER = LOWER.move(0, -1, 0);

	public FloorLampBlock(Properties props) {
		super(props);
		registerDefaultState(defaultBlockState().setValue(LIT, true).setValue(HALF, DoubleBlockHalf.LOWER));
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return simpleCodec(FloorLampBlock::new);
	}

	private static boolean top(BlockState s) {
		return s.getValue(HALF) == DoubleBlockHalf.UPPER;
	}

	static int light(BlockState s) {
		return top(s) && s.getValue(LIT) ? 15 : 0;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) return InteractionResult.SUCCESS;
		boolean on = !s.getValue(LIT);
		level.setBlock(pos, s.setValue(LIT, on), UPDATE_ALL);
		BlockPos other = top(s) ? pos.below() : pos.above();
		BlockState o = level.getBlockState(other);
		if (o.is(this)) level.setBlock(other, o.setValue(LIT, on), UPDATE_ALL);
		level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3F, on ? 0.6F : 0.5F);
		return InteractionResult.SUCCESS;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		BlockPos above = c.getClickedPos().above();
		return above.getY() <= c.getLevel().getMaxY() && c.getLevel().getBlockState(above).canBeReplaced(c) ? defaultBlockState() : null;
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState s, LivingEntity by, ItemStack stack) {
		level.setBlock(pos.above(), s.setValue(HALF, DoubleBlockHalf.UPPER), UPDATE_ALL);
	}

	@Override
	protected BlockState updateShape(BlockState s, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState other, RandomSource random) {
		return side == (top(s) ? Direction.DOWN : Direction.UP) && !(other.is(this) && top(other) != top(s)) ? Blocks.AIR.defaultBlockState() : s;
	}

	/** In creative mode, breaking the top must not leave the bottom behind as an item. */
	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState s, Player player) {
		BlockPos below = pos.below();
		if (!level.isClientSide() && player.isCreative() && top(s) && level.getBlockState(below).is(this)) level.setBlock(below, Blocks.AIR.defaultBlockState(), UPDATE_ALL | UPDATE_SUPPRESS_DROPS);
		return super.playerWillDestroy(level, pos, s, player);
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return top(s) ? UPPER : LOWER;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		b.add(LIT, HALF);
	}
}
