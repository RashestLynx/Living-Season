package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** A stool, an armchair or a toilet: one block to sit on. */
public class PlainSeatBlock extends SeatBlock {
	private final Map<Direction, VoxelShape> shapes;
	private final double height;
	private final VoxelShape shape;

	/** How high people sit, in pixels, and its shape facing north. */
	public PlainSeatBlock(Properties props, double height, VoxelShape shape) {
		super(props, height / 16);
		this.height = height;
		this.shape = shape;
		shapes = Shapes.rotateHorizontal(shape);
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
	}

	@Override
	protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
		return simpleCodec(p -> new PlainSeatBlock(p, height, shape));
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return shapes.get(s.getValue(FACING));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		b.add(FACING);
	}
}
