package dev.livingfurniture.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

/** Something to sit on. */
public abstract class SeatBlock extends HorizontalDirectionalBlock {
	/** How high people sit, in blocks. */
	private final double height;

	protected SeatBlock(Properties props, double height) {
		super(props);
		this.height = height;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (player.isSecondaryUseActive() || player.isPassenger()) return InteractionResult.PASS;
		if (level.isClientSide()) return InteractionResult.SUCCESS;
		if (!level.getEntitiesOfClass(SeatEntity.class, new AABB(pos)).isEmpty()) return InteractionResult.PASS;
		Direction f = s.getValue(FACING);
		SeatEntity seat = new SeatEntity(ModBlocks.SEAT, level);
		// A little toward the front, away from the back.
		seat.setPos(pos.getX() + 0.5 + f.getStepX() * 0.1, pos.getY() + height, pos.getZ() + 0.5 + f.getStepZ() * 0.1);
		seat.setYRot(f.toYRot());
		level.addFreshEntity(seat);
		player.startRiding(seat);
		return InteractionResult.SUCCESS;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		return defaultBlockState().setValue(FACING, c.getHorizontalDirection().getOpposite());
	}
}
