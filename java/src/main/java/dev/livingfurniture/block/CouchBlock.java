package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/** Couches side by side become one long couch, of any colors. Round a corner they make a corner couch. */
public class CouchBlock extends SeatBlock {
	/** What a side ends in. */
	public enum End implements StringRepresentable {
		ARM, OPEN, BACK;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(java.util.Locale.ROOT);
		}
	}

	/** Left and right are those of somebody sitting on it. */
	public static final EnumProperty<End> LEFT = EnumProperty.create("left", End.class), RIGHT = EnumProperty.create("right", End.class);

	private static final Map<Direction, VoxelShape> SEAT = Shapes.rotateHorizontal(Shapes.or(Block.box(0, 0, 0, 16, 9, 16), Block.box(0, 9, 12, 16, 17, 16)));
	private static final Map<End, Map<Direction, VoxelShape>> LEFTS = ends(Block.box(0, 9, 0, 3, 13, 12), Block.box(0, 9, 0, 4, 17, 12)),
		RIGHTS = ends(Block.box(13, 9, 0, 16, 13, 12), Block.box(12, 9, 0, 16, 17, 12));

	private static Map<End, Map<Direction, VoxelShape>> ends(VoxelShape arm, VoxelShape back) {
		Map<End, Map<Direction, VoxelShape>> m = new EnumMap<>(End.class);
		m.put(End.ARM, Shapes.rotateHorizontal(arm));
		m.put(End.BACK, Shapes.rotateHorizontal(back));
		return m;
	}

	private final Map<BlockState, VoxelShape> shapes;

	public CouchBlock(Properties props) {
		super(props, 9 / 16.0);
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(LEFT, End.ARM).setValue(RIGHT, End.ARM));
		shapes = new java.util.HashMap<>();
		for (BlockState s : stateDefinition.getPossibleStates()) {
			Direction f = s.getValue(FACING);
			VoxelShape v = SEAT.get(f);
			if (s.getValue(LEFT) != End.OPEN) v = Shapes.or(v, LEFTS.get(s.getValue(LEFT)).get(f));
			if (s.getValue(RIGHT) != End.OPEN) v = Shapes.or(v, RIGHTS.get(s.getValue(RIGHT)).get(f));
			shapes.put(s, v);
		}
	}

	@Override
	protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
		return simpleCodec(CouchBlock::new);
	}

	/** A click with a dye colors it. */
	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		if (!(stack.getItem() instanceof DyeItem dye)) return super.useItemOn(stack, s, level, pos, player, hand, hit);
		Block to = ModBlocks.couch(dye.getDyeColor());
		if (s.is(to)) return InteractionResult.CONSUME;
		if (!level.isClientSide()) {
			level.setBlock(pos, to.withPropertiesOf(s), UPDATE_ALL);
			level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1, 1);
			stack.consume(1, player);
		}
		return InteractionResult.SUCCESS;
	}

	/** Looks at its neighbors and shapes itself to them. */
	private static BlockState joined(BlockState s, BlockGetter level, BlockPos pos) {
		Direction f = s.getValue(FACING), left = f.getCounterClockWise(), right = f.getClockWise();
		// A couch right in front that faces sideways makes this one the corner. It has its back on the outside.
		BlockState front = level.getBlockState(pos.relative(f));
		Direction turned = front.getBlock() instanceof CouchBlock ? front.getValue(FACING) : null;
		return s.setValue(LEFT, turned == right ? End.BACK : goesOn(level, pos, f, left) ? End.OPEN : End.ARM)
			.setValue(RIGHT, turned == left ? End.BACK : goesOn(level, pos, f, right) ? End.OPEN : End.ARM);
	}

	/** Whether the couch goes on at that side: one that faces the same way, or a corner that this one runs into. */
	private static boolean goesOn(BlockGetter level, BlockPos pos, Direction facing, Direction side) {
		BlockState n = level.getBlockState(pos.relative(side));
		return n.getBlock() instanceof CouchBlock && (n.getValue(FACING) == facing || n.getValue(FACING) == side.getOpposite());
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		return joined(super.getStateForPlacement(c), c.getLevel(), c.getClickedPos());
	}

	@Override
	protected BlockState updateShape(BlockState s, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState other, RandomSource random) {
		return side.getAxis().isHorizontal() ? joined(s, level, pos) : s;
	}

	@Override
	protected BlockState mirror(BlockState s, Mirror m) {
		return m == Mirror.NONE ? s : super.mirror(s, m).setValue(LEFT, s.getValue(RIGHT)).setValue(RIGHT, s.getValue(LEFT));
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return shapes.get(s);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		b.add(FACING, LEFT, RIGHT);
	}
}
