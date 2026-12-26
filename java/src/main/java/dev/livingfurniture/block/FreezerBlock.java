package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/** One block. Two side by side make a large one, by the same rules as chests. */
public class FreezerBlock extends StorageBlock {
	public static final EnumProperty<ChestType> TYPE = BlockStateProperties.CHEST_TYPE;

	public FreezerBlock(Properties props) {
		super(props);
		registerDefaultState(defaultBlockState().setValue(TYPE, ChestType.SINGLE));
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return simpleCodec(FreezerBlock::new);
	}

	@Override
	public int slower() {
		return 30;
	}

	/** Where the other half is. */
	private static Direction toward(BlockState s) {
		Direction f = s.getValue(FACING);
		return s.getValue(TYPE) == ChestType.LEFT ? f.getClockWise() : f.getCounterClockWise();
	}

	@Override
	protected Direction partner(BlockState s) {
		return s.getValue(TYPE) == ChestType.SINGLE ? null : toward(s);
	}

	private static StorageEntity otherHalf(BlockState s, Level level, BlockPos pos) {
		if (s.getValue(TYPE) == ChestType.SINGLE) return null;
		return level.getBlockEntity(pos.relative(toward(s))) instanceof StorageEntity b && b.getBlockState().is(s.getBlock()) ? b : null;
	}

	@Override
	public MenuProvider menu(BlockState s, Level level, BlockPos pos, StorageEntity here) {
		StorageEntity there = otherHalf(s, level, pos);
		if (there == null) return here;
		boolean right = s.getValue(TYPE) == ChestType.RIGHT;
		StorageEntity a = right ? here : there, b = right ? there : here;
		return new MenuProvider() {
			@Override
			public Component getDisplayName() {
				return a.hasCustomName() ? a.getDisplayName() : b.hasCustomName() ? b.getDisplayName() : Component.translatable("container.living_furniture.large_freezer");
			}

			@Override
			public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
				if (!a.canOpen(player) || !b.canOpen(player)) return null;
				a.unpackLootTable(player);
				b.unpackLootTable(player);
				return ChestMenu.sixRows(id, inventory, new CompoundContainer(a, b));
			}
		};
	}

	@Override
	protected int getAnalogOutputSignal(BlockState s, Level level, BlockPos pos, Direction side) {
		if (!(level.getBlockEntity(pos) instanceof StorageEntity here)) return 0;
		StorageEntity there = otherHalf(s, level, pos);
		Container all = there == null ? here : new CompoundContainer(here, there);
		return AbstractContainerMenu.getRedstoneSignalFromContainer(all);
	}

	/** The way a freezer on that side faces, if it still stands alone. */
	private Direction alone(BlockPlaceContext c, Direction side) {
		BlockState s = c.getLevel().getBlockState(c.getClickedPos().relative(side));
		return s.is(this) && s.getValue(TYPE) == ChestType.SINGLE ? s.getValue(FACING) : null;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		Direction facing = c.getHorizontalDirection().getOpposite(), face = c.getClickedFace();
		ChestType type = ChestType.SINGLE;
		if (c.isSecondaryUseActive()) {
			// Sneaking: only with the one that was clicked.
			Direction d = face.getAxis().isHorizontal() ? alone(c, face.getOpposite()) : null;
			if (d != null && d.getAxis() != face.getAxis()) {
				facing = d;
				type = d.getClockWise() == face.getOpposite() ? ChestType.LEFT : ChestType.RIGHT;
			}
		} else if (alone(c, facing.getClockWise()) == facing) type = ChestType.LEFT;
		else if (alone(c, facing.getCounterClockWise()) == facing) type = ChestType.RIGHT;
		return defaultBlockState().setValue(FACING, facing).setValue(TYPE, type);
	}

	@Override
	protected BlockState updateShape(BlockState s, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState other, RandomSource random) {
		ChestType type = s.getValue(TYPE);
		if (other.is(this) && side.getAxis().isHorizontal()) {
			ChestType its = other.getValue(TYPE);
			if (type == ChestType.SINGLE && its != ChestType.SINGLE && s.getValue(FACING) == other.getValue(FACING) && toward(other) == side.getOpposite()) return s.setValue(TYPE, its.getOpposite());
		} else if (type != ChestType.SINGLE && toward(s) == side) return s.setValue(TYPE, ChestType.SINGLE);
		return super.updateShape(s, level, ticks, pos, side, next, other, random);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		super.createBlockStateDefinition(b);
		b.add(TYPE);
	}
}
