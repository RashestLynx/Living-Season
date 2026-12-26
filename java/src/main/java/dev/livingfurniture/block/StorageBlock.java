package dev.livingfurniture.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/** What the fridge, the freezer and the nightstand share: 27 slots behind a door that opens. */
public abstract class StorageBlock extends BaseEntityBlock {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty OPEN = BlockStateProperties.OPEN;

	private static final Map<Direction, VoxelShape> WHOLE = new EnumMap<>(Direction.class);

	static {
		for (Direction d : Direction.values()) WHOLE.put(d, Shapes.create(new AABB(0, 0, 0, 1, 1, 1).expandTowards(d.getStepX(), d.getStepY(), d.getStepZ())));
	}

	public StorageBlock(Properties props) {
		super(props);
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(OPEN, false));
	}

	/** With Living Seasons, food inside ages this many times slower. */
	public abstract int slower();

	/** The window that opens. */
	public MenuProvider menu(BlockState s, Level level, BlockPos pos, StorageEntity box) {
		return box;
	}

	/** Where the things are kept. */
	protected BlockPos store(BlockState s, BlockPos pos) {
		return pos;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!level.isClientSide() && level.getBlockEntity(store(s, pos)) instanceof StorageEntity box) player.openMenu(menu(s, level, store(s, pos), box));
		return InteractionResult.SUCCESS;
	}

	/** Which way the block is that belongs to this one, if there is one. */
	protected Direction partner(BlockState s) {
		return null;
	}

	/** Looking at one block outlines both. Walking into it is still a matter of single blocks. */
	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		Direction d = partner(s);
		if (d == null || !(c instanceof EntityCollisionContext e) || e.getEntity() == null || !level.getBlockState(pos.relative(d)).is(this)) return Shapes.block();
		return WHOLE.get(d);
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return Shapes.block();
	}

	/** The door as people see it. */
	void setOpen(Level level, BlockPos pos, BlockState s, boolean open) {
		level.setBlock(pos, s.setValue(OPEN, open), UPDATE_ALL);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState s) {
		return new StorageEntity(pos, s);
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState s, BlockEntityType<T> type) {
		return level.isClientSide() && slower() > 1 ? createTickerHelper(type, ModBlocks.STORAGE, StorageEntity::swing) : null;
	}

	@Override
	protected void tick(BlockState s, ServerLevel level, BlockPos pos, RandomSource random) {
		if (level.getBlockEntity(pos) instanceof StorageEntity box) box.recheckOpen();
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState s, ServerLevel level, BlockPos pos, boolean moved) {
		Containers.updateNeighboursAfterDestroy(s, level, pos);
	}

	@Override
	protected boolean hasAnalogOutputSignal(BlockState s) {
		return true;
	}

	@Override
	protected int getAnalogOutputSignal(BlockState s, Level level, BlockPos pos, Direction side) {
		return AbstractContainerMenu.getRedstoneSignalFromBlockEntity(level.getBlockEntity(store(s, pos)));
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		return defaultBlockState().setValue(FACING, c.getHorizontalDirection().getOpposite());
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
		b.add(FACING, OPEN);
	}
}
