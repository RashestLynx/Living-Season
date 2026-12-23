package dev.livingseasons.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** What a wildfire leaves behind. FERTILE marks ground where a tree burned: that is where the forest returns first. */
public class BurnedGroundBlock extends Block {
	public static final MapCodec<BurnedGroundBlock> CODEC = simpleCodec(BurnedGroundBlock::new);
	public static final BooleanProperty FERTILE = BooleanProperty.create("fertile");

	public BurnedGroundBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(FERTILE, false));
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return CODEC;
	}

	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		if (random.nextInt(60) == 0) level.addParticle(ParticleTypes.SMOKE, pos.getX() + random.nextDouble(), pos.getY() + 1.05, pos.getZ() + random.nextDouble(), 0, 0.02, 0);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FERTILE);
	}
}
