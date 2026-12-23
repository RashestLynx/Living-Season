package dev.livingseasons.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Holds you if you walk. Cracks, then gives way, if you sprint. Thickens into real ice over the winter. */
public class ThinIceBlock extends HalfTransparentBlock {
	public static final MapCodec<ThinIceBlock> CODEC = simpleCodec(ThinIceBlock::new);
	public static final IntegerProperty AGE = BlockStateProperties.AGE_3;
	public static final IntegerProperty CRACKS = IntegerProperty.create("cracks", 0, 3);

	public ThinIceBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(AGE, 0).setValue(CRACKS, 0));
	}

	@Override
	protected MapCodec<? extends HalfTransparentBlock> codec() {
		return CODEC;
	}

	@Override
	protected boolean skipRendering(BlockState state, BlockState adjacent, Direction side) {
		return adjacent.is(Blocks.ICE) || super.skipRendering(state, adjacent, side);
	}

	@Override
	public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
		if (level instanceof ServerLevel server && entity instanceof Player && entity.isSprinting() && entity.tickCount % 5 == 0) crack(server, pos);
		super.stepOn(level, pos, state, entity);
	}

	@Override
	public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, double distance) {
		if (level instanceof ServerLevel server && entity instanceof Player && (entity.isSprinting() || distance > 1.5)) crack(server, pos);
		super.fallOn(level, state, pos, entity, distance);
	}

	/** Spreads cracks around pos; ice that was already badly cracked underfoot shatters into a hole. */
	public static void crack(ServerLevel level, BlockPos pos) {
		BlockState here = level.getBlockState(pos);
		if (!here.is(ModBlocks.THIN_ICE)) return;
		if (here.getValue(CRACKS) >= 3) {
			for (BlockPos p : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 0, 1))) {
				BlockState s = level.getBlockState(p);
				if (!s.is(ModBlocks.THIN_ICE)) continue;
				level.setBlock(p, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
				level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), p.getX() + 0.5, p.getY() + 1.1, p.getZ() + 0.5, 8, 0.4, 0.1, 0.4, 0.08);
			}
			level.sendParticles(ParticleTypes.SPLASH, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 40, 1, 0.1, 1, 0.2);
			level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.2F, 0.7F);
			return;
		}
		for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
			int far = Math.max(Math.abs(dx), Math.abs(dz));
			if (far > 0 && level.random.nextInt(far + 1) != 0) continue;
			BlockPos p = pos.offset(dx, 0, dz);
			BlockState s = level.getBlockState(p);
			if (s.is(ModBlocks.THIN_ICE)) level.setBlock(p, s.setValue(CRACKS, Math.min(3, s.getValue(CRACKS) + 1)), Block.UPDATE_CLIENTS);
		}
		level.playSound(null, pos, SoundEvents.GLASS_HIT, SoundSource.BLOCKS, 1F, 0.6F + level.random.nextFloat() * 0.3F);
	}

	@Override
	public void destroy(LevelAccessor level, BlockPos pos, BlockState state) {
		level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AGE, CRACKS);
	}
}
