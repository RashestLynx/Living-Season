package dev.livingseasons.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Sand the wind has carried here, in layers like snow. The land under it is never touched, so it can always blow away again. */
public class DuneSandBlock extends Block {
	public static final IntegerProperty LAYERS = BlockStateProperties.LAYERS;
	private static final VoxelShape[] SHAPES = Block.boxes(8, i -> Block.column(16, 0, i * 2));

	public DuneSandBlock(Properties props) {
		super(props);
		registerDefaultState(defaultBlockState().setValue(LAYERS, 1));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LAYERS);
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPES[s.getValue(LAYERS)];
	}

	@Override
	protected boolean useShapeForLightOcclusion(BlockState s) {
		return true;
	}

	@Override
	protected float getShadeBrightness(BlockState s, BlockGetter level, BlockPos pos) {
		return s.getValue(LAYERS) == 8 ? 0.2F : 1;
	}

	@Override
	protected boolean isPathfindable(BlockState s, PathComputationType type) {
		return type == PathComputationType.LAND && s.getValue(LAYERS) < 5;
	}

	@Override
	protected boolean canBeReplaced(BlockState s, BlockPlaceContext context) {
		return s.getValue(LAYERS) == 1;
	}
}
