package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** A click with a dye colors it, like a couch. */
public class ArmchairBlock extends PlainSeatBlock {
	private static final VoxelShape SHAPE = Shapes.or(Block.box(1, 0, 2, 15, 9, 15), Block.box(1, 6, 12, 15, 20, 15.5), Block.box(1, 6, 1.5, 3.5, 12, 12), Block.box(12.5, 6, 1.5, 15, 12, 12));

	public ArmchairBlock(Properties props) {
		super(props, 9, SHAPE);
	}

	@Override
	protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
		return simpleCodec(ArmchairBlock::new);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		if (!(stack.getItem() instanceof DyeItem dye)) return super.useItemOn(stack, s, level, pos, player, hand, hit);
		Block to = ModBlocks.armchair(dye.getDyeColor());
		if (s.is(to)) return InteractionResult.CONSUME;
		if (!level.isClientSide()) {
			level.setBlock(pos, to.withPropertiesOf(s), UPDATE_ALL);
			level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1, 1);
			stack.consume(1, player);
		}
		return InteractionResult.SUCCESS;
	}
}
