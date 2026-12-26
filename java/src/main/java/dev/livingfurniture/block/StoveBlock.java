package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** Food and fuel go in, and it cooks once it is closed. Things that belong together become a dish, see Meals. */
public class StoveBlock extends CaseBlock {
	public static final BooleanProperty LIT = BlockStateProperties.LIT;

	public StoveBlock(Properties props) {
		super(props, Shapes.or(Block.box(0, 0, 1, 16, 16, 16), Block.box(0, 16, 14, 16, 20, 16)));
		registerDefaultState(defaultBlockState().setValue(LIT, false));
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return simpleCodec(StoveBlock::new);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState s) {
		return new StoveEntity(pos, s);
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState s, BlockEntityType<T> type) {
		return level.isClientSide() ? null : createTickerHelper(type, ModBlocks.STOVES, StoveEntity::tick);
	}

	@Override
	public void animateTick(BlockState s, Level level, BlockPos pos, RandomSource random) {
		if (!s.getValue(LIT)) return;
		if (random.nextInt(8) == 0) level.playLocalSound(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, SoundEvents.SMOKER_SMOKE, SoundSource.BLOCKS, 0.7F, 1, false);
		if (random.nextInt(3) == 0) level.addParticle(net.minecraft.core.particles.ParticleTypes.SMOKE, pos.getX() + 0.3 + random.nextDouble() * 0.4, pos.getY() + 1.1, pos.getZ() + 0.3 + random.nextDouble() * 0.4, 0, 0.02, 0);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		super.createBlockStateDefinition(b);
		b.add(LIT);
	}
}
