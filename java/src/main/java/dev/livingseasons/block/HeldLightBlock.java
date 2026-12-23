package dev.livingseasons.block;

import com.mojang.serialization.MapCodec;
import dev.livingseasons.item.WarmArmor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The glow of a torch in somebody's hand. Invisible, follows them around, and goes out by itself once they have gone. */
public class HeldLightBlock extends Block {
	public static final MapCodec<HeldLightBlock> CODEC = simpleCodec(HeldLightBlock::new);

	public HeldLightBlock(Properties properties) {
		super(properties);
	}

	/** Called every tick for every player. */
	public static void follow(ServerLevel level, ServerPlayer p) {
		if (p.isSpectator() || !WarmArmor.holdsTorch(p)) return;
		BlockPos at = BlockPos.containing(p.getEyePosition());
		if (!level.getBlockState(at).isAir()) return;
		level.setBlock(at, ModBlocks.HELD_LIGHT.defaultBlockState(), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
		level.scheduleTick(at, ModBlocks.HELD_LIGHT, 4);
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		for (ServerPlayer p : level.players())
			if (!p.isSpectator() && WarmArmor.holdsTorch(p) && BlockPos.containing(p.getEyePosition()).equals(pos)) {
				level.scheduleTick(pos, this, 4);
				return;
			}
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return CODEC;
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.INVISIBLE;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	@Override
	protected boolean propagatesSkylightDown(BlockState state) {
		return true;
	}
}
