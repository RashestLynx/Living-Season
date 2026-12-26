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

/** Running water: fills buckets and bottles. */
public class SinkBlock extends HorizontalDirectionalBlock {
	private final Map<Direction, VoxelShape> shapes;
	private final VoxelShape shape;

	public SinkBlock(Properties props, VoxelShape shape) {
		super(props);
		this.shape = shape;
		shapes = Shapes.rotateHorizontal(shape);
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
	}

	@Override
	protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
		return simpleCodec(p -> new SinkBlock(p, shape));
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		boolean bucket = stack.is(Items.BUCKET);
		if (!bucket && !stack.is(Items.GLASS_BOTTLE)) return super.useItemOn(stack, s, level, pos, player, hand, hit);
		if (!level.isClientSide()) {
			ItemStack full = bucket ? new ItemStack(Items.WATER_BUCKET) : net.minecraft.world.item.alchemy.PotionContents.createItemStack(Items.POTION, net.minecraft.world.item.alchemy.Potions.WATER);
			player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, full));
			level.playSound(null, pos, bucket ? SoundEvents.BUCKET_FILL : SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 1, 1);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		return defaultBlockState().setValue(FACING, c.getHorizontalDirection().getOpposite());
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
