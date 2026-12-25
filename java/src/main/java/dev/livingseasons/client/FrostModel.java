package dev.livingseasons.client;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.core.SeasonClock;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.Predicate;

/**
 * Bare ground is frosted over in winter. Only drawn on top: the blocks in the world stay the dirt and grass they are.
 */
public record FrostModel(BlockStateModel ground) implements BlockStateModel {
	private static final Direction[] SEEN = {Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

	public static void register() {
		ModelLoadingPlugin.register(c -> c.modifyBlockModelAfterBake().register((model, at) -> isGround(at.state()) ? new FrostModel(model) : model));
	}

	private static boolean isGround(BlockState s) {
		return s.is(Blocks.GRASS_BLOCK) && !s.getValue(SnowyDirtBlock.SNOWY) || s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.FARMLAND);
	}

	static boolean frosted(BlockAndTintGetter view, BlockPos pos) {
		if (!SeasonClock.current.frosty(pos.getY() + 1)) return false;
		BlockPos over = pos.above();
		// Not in caves and not indoors.
		return view.getBrightness(LightLayer.SKY, over) >= 10 && !view.getBlockState(over).canOcclude() && SeasonColors.seasonal(pos);
	}

	@Override
	public void emitQuads(QuadEmitter to, BlockAndTintGetter view, BlockPos pos, BlockState s, RandomSource random, Predicate<Direction> hidden) {
		ground.emitQuads(to, view, pos, s, random, hidden);
		if (!frosted(view, pos)) return;
		boolean field = s.is(Blocks.FARMLAND);
		String own = field ? "frost_field" : s.is(Blocks.GRASS_BLOCK) ? "frost_grass" : "frost_dirt";
		float high = field ? 15 / 16F : 1;
		for (Direction d : SEEN) {
			boolean top = d == Direction.UP;
			Direction cull = top && field ? null : d;
			if (cull != null && hidden.test(cull)) continue;
			TextureAtlasSprite sprite = sprite(top ? own : "frost_side");
			if (top) to.square(d, 0, 0, 1, 1, 1 - high);
			else to.square(d, 0, 0, 1, high, 0);
			to.spriteBake(sprite, MutableQuadView.BAKE_LOCK_UV);
			to.color(-1, -1, -1, -1).renderLayer(ChunkSectionLayer.CUTOUT).cullFace(cull).emit();
		}
	}

	private static TextureAtlasSprite sprite(String name) {
		return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS).getSprite(LivingSeasons.id("block/" + name));
	}

	@Override
	public void collectParts(RandomSource random, List<BlockModelPart> parts) {
		ground.collectParts(random, parts);
	}

	@Override
	public TextureAtlasSprite particleIcon() {
		return ground.particleIcon();
	}
}
