package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A lamp or a chandelier. A click turns it on or off. A chandelier also lights the room around it, see GlowBlock. */
public class LightBlock extends Block {
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	private static final VoxelShape LAMP = Shapes.or(Block.box(5, 0, 5, 11, 1, 11), Block.box(7, 1, 7, 9, 8, 9), Block.box(3, 8, 3, 13, 16, 13));
	private static final VoxelShape CHANDELIER = Shapes.or(Block.box(0, 4, 0, 16, 11, 16), Block.box(6, 11, 6, 10, 16, 10));
	/** From the ceiling. */
	private final boolean hangs;

	public LightBlock(Properties props, boolean hangs) {
		super(props);
		this.hangs = hangs;
		registerDefaultState(defaultBlockState().setValue(LIT, true));
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return simpleCodec(p -> new LightBlock(p, hangs));
	}

	boolean hangs() {
		return hangs;
	}

	static int light(BlockState s) {
		return s.getValue(LIT) ? 15 : 0;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) return InteractionResult.SUCCESS;
		boolean on = !s.getValue(LIT);
		level.setBlock(pos, s.setValue(LIT, on), UPDATE_ALL);
		if (hangs) level.playSound(null, pos, on ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.CANDLE_EXTINGUISH, SoundSource.BLOCKS, 0.7F, 1);
		if (hangs && on) GlowBlock.spread((ServerLevel) level, pos);
		else if (hangs) GlowBlock.clear((ServerLevel) level, pos);
		else level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3F, on ? 0.6F : 0.5F);
		return InteractionResult.SUCCESS;
	}

	@Override
	protected void onPlace(BlockState s, Level level, BlockPos pos, BlockState old, boolean moved) {
		if (hangs && s.getValue(LIT)) level.scheduleTick(pos, this, 1);
	}

	/** Looks at the room again now and then: walls come and go. */
	@Override
	protected void tick(BlockState s, ServerLevel level, BlockPos pos, RandomSource random) {
		if (!hangs || !s.getValue(LIT)) return;
		GlowBlock.spread(level, pos);
		level.scheduleTick(pos, this, GlowBlock.EVERY);
	}

	/** Gets chandeliers going that were hung before they could light a room. */
	@Override
	protected boolean isRandomlyTicking(BlockState s) {
		return hangs && s.getValue(LIT);
	}

	@Override
	protected void randomTick(BlockState s, ServerLevel level, BlockPos pos, RandomSource random) {
		if (!level.getBlockTicks().hasScheduledTick(pos, this)) level.scheduleTick(pos, this, 1);
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState s, ServerLevel level, BlockPos pos, boolean moved) {
		if (hangs) GlowBlock.clear(level, pos);
	}

	@Override
	protected boolean canSurvive(BlockState s, LevelReader level, BlockPos pos) {
		return !hangs || canSupportCenter(level, pos.above(), Direction.DOWN);
	}

	@Override
	protected BlockState updateShape(BlockState s, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState other, RandomSource random) {
		return side == Direction.UP && !canSurvive(s, level, pos) ? Blocks.AIR.defaultBlockState() : s;
	}

	@Override
	protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext c) {
		return hangs ? CHANDELIER : LAMP;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
		b.add(LIT);
	}
}
