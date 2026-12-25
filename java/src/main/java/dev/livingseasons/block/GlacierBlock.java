package dev.livingseasons.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Ice of a glacier. The deeper it lies, the clearer and bluer it has been pressed. */
public class GlacierBlock extends Block {
	public static final IntegerProperty BLUE = IntegerProperty.create("blue", 0, 2);

	public GlacierBlock(Properties props) {
		super(props);
		registerDefaultState(defaultBlockState().setValue(BLUE, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(BLUE);
	}
}
