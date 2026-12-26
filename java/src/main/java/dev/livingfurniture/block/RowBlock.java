package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** Benches and bathtubs: side by side, those of one kind become one long one. Left and right are those of somebody sitting on it. */
public class RowBlock extends SeatBlock {
	public static final BooleanProperty LEFT = BooleanProperty.create("left"), RIGHT = BooleanProperty.create("right");
	private final Map<Direction, VoxelShape> shapes;
	private final double height;
	private final VoxelShape shape;

	public RowBlock(Properties props, double height, VoxelShape shape) {
		super(props, height / 16);
		this.height = height;
		this.shape = shape;
		shapes = Shapes.rotateHorizontal(shape);
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(LEFT, false).setValue(RIGHT, false));
	}

	@Override
	protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
		return simpleCodec(p -> new RowBlock(p, height, shape));
	}

	private boolean goesOn(BlockState s, BlockGetter level, BlockPos pos, Direction side) {
		BlockState n = level.getBlockState(pos.relative(side));
		return n.is(this) && n.getValue(FACING) == s.getValue(FACING);
	}

	private BlockState joined(BlockState s, BlockGetter level, BlockPos pos) {
		Direction f = s.getValue(FACING);
		return s.setValue(LEFT, goesOn(s, level, pos, f.getCounterClockWise())).setValue(RIGHT, goesOn(s, level, pos, f.getClockWise()));
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		return joined(super.getStateForPlacement(c), c.getLevel(), c.getClickedPos());
	}

	@Override
	protected BlockState updateShape(BlockState s, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState other, RandomSource random) {
		return side.getAxis().isHorizontal() ? joined(s, level, pos) : s;
	}

	@Override
	protected BlockState mirror(BlockState s, Mirror m) {
		return m == Mirror.NONE ? s : super.mirror(s, m).setValue(LEFT, s.getValue(RIGHT)).setValue(RIGHT, s.getValue(LEFT));
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return shapes.get(s.getValue(FACING));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		b.add(FACING, LEFT, RIGHT);
	}
}
