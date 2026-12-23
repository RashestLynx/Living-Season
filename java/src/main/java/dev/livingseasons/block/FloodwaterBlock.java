package dev.livingseasons.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Optional;

/**
 * Meltwater standing on land. One level of water per layer of snow that melted. It looks and swims like water,
 * but the mod moves it around itself, so it can never spread out of control or become an infinite source.
 */
public class FloodwaterBlock extends Block implements BucketPickup {
	public static final MapCodec<FloodwaterBlock> CODEC = simpleCodec(FloodwaterBlock::new);
	public static final IntegerProperty DEPTH = IntegerProperty.create("depth", 1, 8);
	/** Grass stays visible under the surface. */
	public static final BooleanProperty GRASS = BooleanProperty.create("grass");

	public FloodwaterBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(DEPTH, 8).setValue(GRASS, false));
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return CODEC;
	}

	@Override
	protected FluidState getFluidState(BlockState state) {
		int d = state.getValue(DEPTH);
		return d == 8 ? Fluids.WATER.getSource(false) : Fluids.WATER.getFlowing(d, false);
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return state.getValue(GRASS) ? RenderShape.MODEL : RenderShape.INVISIBLE;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	@Override
	public ItemStack pickupBlock(LivingEntity user, LevelAccessor level, BlockPos pos, BlockState state) {
		if (state.getValue(DEPTH) < 8) return ItemStack.EMPTY;
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL_IMMEDIATE);
		return new ItemStack(Items.WATER_BUCKET);
	}

	@Override
	public Optional<SoundEvent> getPickupSound() {
		return Fluids.WATER.getPickupSound();
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(DEPTH, GRASS);
	}
}
