package dev.livingseasons.block;

import com.mojang.serialization.MapCodec;
import dev.livingseasons.world.FallLeaves;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Leaves stack in layers like snow, but you sink straight into them. */
public class LeafPileBlock extends Block {
	public static final MapCodec<LeafPileBlock> CODEC = simpleCodec(LeafPileBlock::new);
	public static final IntegerProperty LAYERS = BlockStateProperties.LAYERS;
	private static final VoxelShape[] SHAPES = Block.boxes(8, i -> Block.column(16, 0, i * 2));

	public LeafPileBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(LAYERS, 1));
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return CODEC;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPES[state.getValue(LAYERS)];
	}

	@Override
	protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
		BlockState below = level.getBlockState(pos.below());
		return below.is(this) ? below.getValue(LAYERS) == 8 : Block.isFaceFull(below.getCollisionShape(level, pos.below()), Direction.UP)
			|| below.is(Blocks.FARMLAND) || below.is(Blocks.DIRT_PATH);
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction dir, BlockPos nPos, BlockState nState, RandomSource random) {
		return state.canSurvive(level, pos) ? state : Blocks.AIR.defaultBlockState();
	}

	@Override
	protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
		int n = state.getValue(LAYERS);
		if (context.getItemInHand().is(asItem()) && n < 8) return !context.replacingClickedOnBlock() || context.getClickedFace() == Direction.UP;
		return n == 1;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState there = context.getLevel().getBlockState(context.getClickedPos());
		return there.is(this) ? there.setValue(LAYERS, Math.min(8, there.getValue(LAYERS) + 1)) : super.getStateForPlacement(context);
	}

	@Override
	protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier applier, boolean intersects) {
		if (!(entity instanceof LivingEntity) || state.getValue(LAYERS) < 3) return;
		Vec3 v = entity.getDeltaMovement();
		if (level instanceof ServerLevel server && (v.y < -0.35 || (v.horizontalDistanceSqr() > 0.01 && level.random.nextInt(6) == 0))) {
			FallLeaves.burst(server, entity.position(), v.y < -0.35 ? 30 : 2);
		}
		entity.setDeltaMovement(v.multiply(0.8, 0.9, 0.8));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LAYERS);
	}
}
