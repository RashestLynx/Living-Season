package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** Desks, dressers, bookcases, kitchen counters and wall cabinets: 27 slots in a shape of its own. */
public class CaseBlock extends StorageBlock {
	private final Map<Direction, VoxelShape> shapes;
	private final VoxelShape shape;

	public CaseBlock(Properties props, VoxelShape shape) {
		super(props);
		this.shape = shape;
		shapes = Shapes.rotateHorizontal(shape);
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return simpleCodec(p -> new CaseBlock(p, shape));
	}

	@Override
	public int slower() {
		return 1;
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return shapes.get(s.getValue(FACING));
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return getShape(s, level, pos, c);
	}
}
