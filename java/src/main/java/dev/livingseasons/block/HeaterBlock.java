package dev.livingseasons.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A stove for indoors. It burns coal, and under a roof it warms far more of a house than a campfire does. Two side by side make one long heater that reaches farther. */
public class HeaterBlock extends BaseEntityBlock {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	public static final EnumProperty<ChestType> TYPE = BlockStateProperties.CHEST_TYPE;
	private static final VoxelShape ALONG_X = Block.box(0, 0, 2, 16, 16, 14), ALONG_Z = Block.box(2, 0, 0, 14, 16, 16);

	public HeaterBlock(Properties props) {
		super(props);
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(LIT, false).setValue(TYPE, ChestType.SINGLE));
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return simpleCodec(HeaterBlock::new);
	}

	/** How many coals this is worth. */
	private static int worth(ItemStack s) {
		return s.is(Items.COAL) || s.is(Items.CHARCOAL) ? 1 : s.is(Items.COAL_BLOCK) ? 9 : 0;
	}

	@Override
	protected InteractionResult useItemOn(ItemStack held, BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		int worth = worth(held);
		if (worth == 0) return held.isEmpty() ? InteractionResult.TRY_WITH_EMPTY_HAND : InteractionResult.PASS;
		if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof HeaterEntity heater)) return InteractionResult.SUCCESS;
		if (!heater.add(worth)) {
			tell(player, "full", heater);
			return InteractionResult.SUCCESS;
		}
		held.consume(1, player);
		level.playSound(null, pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.7F, 0.7F);
		turn(level, pos, s, true);
		tell(player, "on", heater);
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof HeaterEntity heater)) return InteractionResult.SUCCESS;
		if (heater.lasts() <= 0) tell(player, "empty", heater);
		else {
			turn(level, pos, s, !s.getValue(LIT));
			tell(player, s.getValue(LIT) ? "off" : "on", heater);
		}
		return InteractionResult.SUCCESS;
	}

	private static void tell(Player player, String what, HeaterEntity heater) {
		player.displayClientMessage(Component.translatable("living_seasons.heater." + what, Math.max(1, Math.round(heater.lasts() / 1200.0))), true);
	}

	static void turn(Level level, BlockPos pos, BlockState s, boolean on) {
		if (s.getValue(LIT) == on) return;
		level.setBlock(pos, s.setValue(LIT, on), UPDATE_ALL);
		Direction d = partner(s);
		if (d != null) {
			BlockState other = level.getBlockState(pos.relative(d));
			if (other.is(s.getBlock()) && other.getValue(LIT) != on) level.setBlock(pos.relative(d), other.setValue(LIT, on), UPDATE_ALL);
		}
		level.playSound(null, pos, on ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.4F, 1);
	}

	@Override
	public void animateTick(BlockState s, Level level, BlockPos pos, RandomSource random) {
		if (s.getValue(LIT) && random.nextInt(12) == 0)
			level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, SoundEvents.FURNACE_FIRE_CRACKLE, SoundSource.BLOCKS, 0.6F, 1, false);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState s) {
		return new HeaterEntity(pos, s);
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState s, BlockEntityType<T> type) {
		return level.isClientSide() || !s.getValue(LIT) ? null : createTickerHelper(type, ModBlocks.HEATER_ENTITY, HeaterEntity::burn);
	}

	/** Which way the other half of a long one is. */
	static Direction partner(BlockState s) {
		Direction f = s.getValue(FACING);
		return switch (s.getValue(TYPE)) {
			case SINGLE -> null;
			case LEFT -> f.getClockWise();
			case RIGHT -> f.getCounterClockWise();
		};
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return s.getValue(FACING).getAxis() == Direction.Axis.Z ? ALONG_X : ALONG_Z;
	}

	/** Looking at one half outlines both. */
	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		VoxelShape one = getCollisionShape(s, level, pos, c);
		Direction d = partner(s);
		if (d == null || !(c instanceof EntityCollisionContext e) || e.getEntity() == null || !level.getBlockState(pos.relative(d)).is(this)) return one;
		return Shapes.create(one.bounds().expandTowards(d.getStepX(), 0, d.getStepZ()));
	}

	/** The heater on that side, if it still stands alone and faces this way. */
	private BlockState alone(BlockPlaceContext c, Direction side, Direction facing) {
		BlockState s = c.getLevel().getBlockState(c.getClickedPos().relative(side));
		return s.is(this) && s.getValue(TYPE) == ChestType.SINGLE && s.getValue(FACING) == facing ? s : null;
	}

	/** It joins one beside it, and burns if that one does. Sneaking keeps it by itself. */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		Direction facing = c.getHorizontalDirection().getOpposite();
		BlockState mine = defaultBlockState().setValue(FACING, facing);
		if (c.isSecondaryUseActive()) return mine;
		BlockState o = alone(c, facing.getClockWise(), facing);
		if (o != null) return mine.setValue(TYPE, ChestType.LEFT).setValue(LIT, o.getValue(LIT));
		o = alone(c, facing.getCounterClockWise(), facing);
		return o == null ? mine : mine.setValue(TYPE, ChestType.RIGHT).setValue(LIT, o.getValue(LIT));
	}

	@Override
	protected BlockState updateShape(BlockState s, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState other, RandomSource random) {
		ChestType type = s.getValue(TYPE);
		if (other.is(this) && side.getAxis().isHorizontal()) {
			if (type == ChestType.SINGLE && other.getValue(TYPE) != ChestType.SINGLE && s.getValue(FACING) == other.getValue(FACING) && partner(other) == side.getOpposite()) return s.setValue(TYPE, other.getValue(TYPE).getOpposite());
		} else if (type != ChestType.SINGLE && partner(s) == side) return s.setValue(TYPE, ChestType.SINGLE);
		return super.updateShape(s, level, ticks, pos, side, next, other, random);
	}

	@Override
	protected BlockState rotate(BlockState s, Rotation r) {
		return s.setValue(FACING, r.rotate(s.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState s, Mirror m) {
		return s.rotate(m.getRotation(s.getValue(FACING)));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		b.add(FACING, LIT, TYPE);
	}
}
