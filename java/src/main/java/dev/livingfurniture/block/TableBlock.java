package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.Map;

/** Tables of one kind next to each other become one big table: only the outer corners keep a leg. */
public class TableBlock extends Block {
	private final int under, top, leg;
	private final Map<BlockState, VoxelShape> shapes = new HashMap<>();

	/** The table top is between two heights, its legs are so wide. All in pixels. */
	public TableBlock(Properties props, int under, int top, int leg) {
		super(props);
		this.under = under;
		this.top = top;
		this.leg = leg;
		BlockState s = defaultBlockState();
		for (Direction d : Direction.Plane.HORIZONTAL) s = s.setValue(side(d), false);
		registerDefaultState(s);
		for (BlockState b : stateDefinition.getPossibleStates()) shapes.put(b, shape(b));
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return simpleCodec(p -> new TableBlock(p, under, top, leg));
	}

	private static BooleanProperty side(Direction d) {
		return PipeBlock.PROPERTY_BY_DIRECTION.get(d);
	}

	private VoxelShape shape(BlockState s) {
		VoxelShape v = Block.box(0, under, 0, 16, top, 16);
		for (Direction x : new Direction[]{Direction.WEST, Direction.EAST}) for (Direction z : new Direction[]{Direction.NORTH, Direction.SOUTH}) {
			if (s.getValue(side(x)) || s.getValue(side(z))) continue;
			int x0 = x == Direction.WEST ? 1 : 15 - leg, z0 = z == Direction.NORTH ? 1 : 15 - leg;
			v = Shapes.or(v, Block.box(x0, 0, z0, x0 + leg, under, z0 + leg));
		}
		return v;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext c) {
		BlockState s = defaultBlockState();
		for (Direction d : Direction.Plane.HORIZONTAL) s = s.setValue(side(d), c.getLevel().getBlockState(c.getClickedPos().relative(d)).is(this));
		return s;
	}

	@Override
	protected BlockState updateShape(BlockState s, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState other, RandomSource random) {
		return side.getAxis().isHorizontal() ? s.setValue(side(side), other.is(this)) : s;
	}

	@Override
	protected BlockState rotate(BlockState s, Rotation r) {
		BlockState to = s;
		for (Direction d : Direction.Plane.HORIZONTAL) to = to.setValue(side(r.rotate(d)), s.getValue(side(d)));
		return to;
	}

	@Override
	protected BlockState mirror(BlockState s, Mirror m) {
		BlockState to = s;
		for (Direction d : Direction.Plane.HORIZONTAL) to = to.setValue(side(m.mirror(d)), s.getValue(side(d)));
		return to;
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return shapes.get(s);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		b.add(PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST);
	}
}
