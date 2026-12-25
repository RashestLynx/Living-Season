package dev.livingseasons.client;

import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.Seasonal;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.GrassColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;

/** Colours of leaves and grass by time of year and height, and re-meshing chunks as they change. */
public class SeasonColors {
	private static final int RUST = 0xA8381A, ORANGE = 0xC4661C, GOLD = 0xB98E22, OLIVE = 0x85802A;
	private static final int RIME = 0xFFD9E6EA;
	private static final int GRASS_FALL = 0x948A3C, GRASS_DRY = 0xBFA043, GRASS_WINTER = 0x848238, GRASS_DEAD = 0x8A6E48;

	private static final Long2IntOpenHashMap SEEN = new Long2IntOpenHashMap();
	private static ClientLevel seenLevel;
	private static int cursor;

	public static void register() {
		ColorProviderRegistry.BLOCK.register((s, view, pos, tint) -> leaves(view, pos, view == null || pos == null ? 0xFF48B518 : BiomeColors.getAverageFoliageColor(view, pos), false),
			Blocks.OAK_LEAVES, Blocks.DARK_OAK_LEAVES);
		ColorProviderRegistry.BLOCK.register((s, view, pos, tint) -> leaves(view, pos, 0xFF80A755, true), Blocks.BIRCH_LEAVES);
		ColorProviderRegistry.BLOCK.register((s, view, pos, tint) -> pos == null ? ORANGE | 0xFF000000 : foliage(pos, false), ModBlocks.LEAF_PILE);
		ColorProviderRegistry.BLOCK.register(SeasonColors::grass, Blocks.GRASS_BLOCK, Blocks.SHORT_GRASS, Blocks.FERN, Blocks.BUSH, Blocks.TALL_GRASS, Blocks.LARGE_FERN,
			ModBlocks.SNOWY_GRASS, ModBlocks.FLOODWATER);
	}

	static boolean seasonal(BlockPos pos) {
		Level level = Minecraft.getInstance().level;
		return level != null && level.dimension() == Level.OVERWORLD && Seasonal.is(level.getBiome(pos).value());
	}

	/** Whole patches share a colour, with the odd block that disagrees. */
	private static int foliage(BlockPos pos, boolean birch) {
		double patch = SeasonClock.noise(pos.getX() >> 2, 0, pos.getZ() >> 2) * 0.65 + SeasonClock.noise(pos.getX(), pos.getY(), pos.getZ()) * 0.35;
		int c = birch ? (patch < 0.55 ? GOLD : patch < 0.8 ? OLIVE : ORANGE) : patch < 0.38 ? RUST : patch < 0.6 ? ORANGE : patch < 0.78 ? GOLD : OLIVE;
		return ARGB.opaque(c);
	}

	private static int leaves(BlockAndTintGetter view, BlockPos pos, int green, boolean birch) {
		green = ARGB.opaque(green);
		if (view == null || pos == null) return green;
		double turn = SeasonClock.current.leafTurn(pos.getY());
		if (turn <= 0 || !seasonal(pos)) return green;
		// Block by block, not a smooth fade.
		double onset = SeasonClock.noise(pos.getX(), pos.getY(), pos.getZ()) * 0.7;
		double amount = Math.clamp((turn - onset) / 0.3, 0, 1);
		return amount <= 0 ? green : ARGB.srgbLerp((float) amount, green, foliage(pos, birch));
	}

	private static int grass(BlockState s, BlockAndTintGetter view, BlockPos pos, int tint) {
		if (view == null || pos == null) return GrassColor.getDefaultColor();
		if (s.hasProperty(DoublePlantBlock.HALF) && s.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER) pos = pos.below();
		int green = ARGB.opaque(BiomeColors.getAverageGrassColor(view, pos));
		SeasonClock clock = SeasonClock.current;
		double turn = clock.leafTurn(pos.getY()), dry = clock.drought();
		float white = clock.rime() > 0 ? rime(clock, view, pos) : 0;
		if (turn <= 0 && dry <= 0 && white <= 0 || !seasonal(pos)) return green;
		int c = green;
		if (turn > 0) {
			double l = clock.localYear(pos.getY());
			int target = l > 2.8 || l < 1 ? GRASS_WINTER : GRASS_FALL;
			c = ARGB.srgbLerp((float) turn, c, ARGB.opaque(target));
		}
		if (dry > 0) {
			// Yellowing spreads in patches.
			double patch = SeasonClock.noise(pos.getX() >> 3, 1, pos.getZ() >> 3) * 0.35 + SeasonClock.noise(pos.getX(), 2, pos.getZ()) * 0.15;
			c = ARGB.srgbLerp((float) Math.clamp((dry - patch) / 0.5, 0, 1), c, ARGB.opaque(GRASS_DRY));
		}
		// Tufts wither with the ground they stand on.
		if (!s.is(Blocks.GRASS_BLOCK) && !s.is(ModBlocks.FLOODWATER) && FrostModel.dead(view, pos.below())) c = ARGB.opaque(GRASS_DEAD);
		// Rime on every blade that stands on frozen ground.
		if (!s.is(Blocks.GRASS_BLOCK) && !s.is(ModBlocks.FLOODWATER) && clock.frosty(pos.getY()) && FrostModel.frosted(view, pos.below())) c = ARGB.srgbLerp(0.6F, c, RIME);
		else if (white > 0 && !s.is(ModBlocks.FLOODWATER)) c = ARGB.srgbLerp(white, c, RIME);
		return c;
	}

	/** How far light frost comes. The grass is drawn anew for each step. */
	private static int step(SeasonClock clock) {
		return Math.round(clock.rime() * 2);
	}

	/** Light frost on living grass under the open sky, whiter in some spots than in others. */
	private static float rime(SeasonClock clock, BlockAndTintGetter view, BlockPos pos) {
		BlockPos over = view.getBlockState(pos).is(Blocks.GRASS_BLOCK) ? pos.above() : pos;
		if (view.getBrightness(net.minecraft.world.level.LightLayer.SKY, over) < 14) return 0;
		return step(clock) / 2F * (0.35F + 0.4F * (float) SeasonClock.noise(pos.getX(), 5, pos.getZ()));
	}

	/** How many levels of this section have frost. */
	private static int frost(SeasonClock clock, int bottom) {
		int n = 0;
		for (int y = 1; y <= 16; y++) if (clock.frosty(bottom + y)) n++;
		return n;
	}

	/** A number that changes whenever the colours in the section starting at this height have visibly moved on. Its top turns well before its bottom. */
	private static int phase(SeasonClock clock, int bottom) {
		int y = bottom + 8;
		return step(clock) + 3 * ((((int) (clock.leafTurn(bottom) * 14) * 15 + (int) (clock.leafTurn(bottom + 15) * 14)) * 100 + (int) (clock.drought() * 10) * 2 + (clock.localYear(y) > 2.8 || clock.localYear(y) < 1 ? 1 : 0)) * 17 + frost(clock, bottom) + 400_000 * ((int) (clock.wither(bottom) * 14) * 15 + (int) (clock.wither(bottom + 15) * 14)));
	}

	public static void refresh(Minecraft mc, ClientLevel level) {
		if (level != seenLevel) {
			seenLevel = level;
			SEEN.clear();
			cursor = 0;
		}
		if (level.dimension() != Level.OVERWORLD || mc.player == null) return;
		SeasonClock clock = SeasonClock.current;
		int radius = mc.options.getEffectiveRenderDistance(), side = radius * 2 + 1;
		int cx = mc.player.chunkPosition().x, cz = mc.player.chunkPosition().z;
		// Every one of these has to be drawn anew, so a slow computer gets fewer at a time.
		int budget = Math.clamp(mc.getFps() / 2, 4, 24);
		// Walk the loaded area a slice at a time, re-meshing only sections whose colours changed.
		for (int n = 0; n < Math.max(16, side * side / 20) && budget > 0; n++) {
			cursor = (cursor + 1) % (side * side);
			int x = cx - radius + cursor % side, z = cz - radius + cursor / side;
			LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
			if (chunk == null) continue;
			for (int i = 0; i < chunk.getSectionsCount(); i++) {
				if (chunk.getSection(i).hasOnlyAir()) continue;
				int sy = chunk.getSectionYFromSectionIndex(i);
				if (sy < 2) continue;
				int phase = phase(clock, sy * 16) + 1;
				if (SEEN.put(SectionPos.asLong(x, sy, z), phase) != phase) {
					mc.levelRenderer.setSectionDirty(x, sy, z);
					budget--;
				}
			}
		}
		if (SEEN.size() > 60000) SEEN.clear();
	}
}
