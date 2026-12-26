package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/** Two blocks tall. The lower one holds everything. */
public class FridgeBlock extends StorageBlock {
	public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;

	public FridgeBlock(Properties props) {
		super(props);
		registerDefaultState(defaultBlockState().setValue(HALF, DoubleBlockHalf.LOWER));
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return simpleCodec(FridgeBlock::new);
	}

	@Override
	public int slower() {
		return 12;
	}

	private static boolean top(BlockState s) {
		return s.getValue(HALF) == DoubleBlockHalf.UPPER;
	}

	@Override
	protected Direction partner(BlockState s) {
		return top(s) ? Direction.DOWN : Direction.UP;
	}

	@Override
	protected BlockPos store(BlockState s, BlockPos pos) {
		return top(s) ? pos.below() : pos;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState s) {
		return top(s) ? null : super.newBlockEntity(pos, s);
	}

	@Override
	void setOpen(Level level, BlockPos pos, BlockState s, boolean open) {
		super.setOpen(level, pos, s, open);
		BlockState above = level.getBlockState(pos.above());
		if (above.is(this) && top(above)) super.setOpen(level, pos.above(), above, open);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		BlockPos above = c.getClickedPos().above();
		return above.getY() <= c.getLevel().getMaxY() && c.getLevel().getBlockState(above).canBeReplaced(c) ? super.getStateForPlacement(c) : null;
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState s, LivingEntity by, ItemStack stack) {
		level.setBlock(pos.above(), s.setValue(HALF, DoubleBlockHalf.UPPER), UPDATE_ALL);
	}

	@Override
	protected BlockState updateShape(BlockState s, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState other, RandomSource random) {
		if (side == (top(s) ? Direction.DOWN : Direction.UP) && !(other.is(this) && top(other) != top(s))) return Blocks.AIR.defaultBlockState();
		return super.updateShape(s, level, ticks, pos, side, next, other, random);
	}

	/** In creative mode, breaking the top must not leave the bottom behind as an item. */
	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState s, Player player) {
		BlockPos below = pos.below();
		if (!level.isClientSide() && player.isCreative() && top(s) && level.getBlockState(below).is(this)) level.setBlock(below, Blocks.AIR.defaultBlockState(), UPDATE_ALL | UPDATE_SUPPRESS_DROPS);
		return super.playerWillDestroy(level, pos, s, player);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		super.createBlockStateDefinition(b);
		b.add(HALF);
	}
}
