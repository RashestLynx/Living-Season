package dev.livingseasons.client;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.Indoors;
import dev.livingseasons.world.Seasonal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Leaves in the air during fall, fog in the morning, and the whiteout of a blizzard. */
public class Ambience {
	/** 0..1, eased so blizzards roll in and out. */
	public static float blizzard;
	/** How far the clear air of a room reaches before the fog begins, eased as you walk in and out. */
	public static float room;
	private static int roomAhead;
	/** Snow is falling right here. */
	public static boolean snowing;
	/** How thick the morning fog is right here, eased. 0..1. */
	public static float fog;
	/** 0..1, how much of the land around is water: fog is thicker there. */
	public static float water;
	/** How high the low land around the camera lies. Fog fills it to a few blocks above. */
	private static int low;
	private static float waterAhead;
	private static final int FOG_DEPTH = 9, FOG_EDGE = 12;

	/** How much of the sky is hidden, by either. */
	public static float veil() {
		return Math.max(blizzard, fog * 0.8F);
	}

	/** The colour of the sky or fog, turned grey by the blizzard, and paler by fog. Night stays dark: the grey is as bright as the colour was. */
	public static int grey(int c) {
		float bright = Math.clamp(Math.max(ARGB.redFloat(c), Math.max(ARGB.greenFloat(c), ARGB.blueFloat(c))) * 1.35F, 0.06F, 1);
		float pale = blizzard > fog ? 0 : 0.1F;
		return ARGB.srgbLerp(veil(), c, ARGB.colorFromFloat(1, (0.70F + pale) * bright, (0.72F + pale) * bright, (0.74F + pale) * bright));
	}

	/** Fog lies in valleys and hollows and over water: finds the low land around here. */
	private static void survey(ClientLevel level, BlockPos at) {
		int[] heights = new int[17];
		int n = 0, wet = 0;
		for (int i = 0; i < 17; i++) {
			double a = i * 2.4, r = i * 3;
			int x = at.getX() + (int) (Math.cos(a) * r), z = at.getZ() + (int) (Math.sin(a) * r);
			if (!level.hasChunk(x >> 4, z >> 4)) continue;
			int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
			heights[n++] = g;
			if (!level.getFluidState(new BlockPos(x, g - 1, z)).isEmpty()) wet++;
		}
		if (n == 0) return;
		java.util.Arrays.sort(heights, 0, n);
		low = heights[n / 4];
		waterAhead = Math.min(1, wet * 2F / n);
	}

	public static void tick(Minecraft mc, ClientLevel level) {
		SeasonClock clock = SeasonClock.current;
		Vec3 eye = mc.gameRenderer.getMainCamera().position();
		BlockPos at = BlockPos.containing(eye);
		snowing = level.getRainLevel(1) > 0.2F && level.getBiome(at).value().getPrecipitationAt(at, level.getSeaLevel()) == Biome.Precipitation.SNOW;
		boolean here = level.dimension() == Level.OVERWORLD && clock.blizzard() && snowing;
		Footprints.tick(level, eye);
		boolean open = level.canSeeSky(at);
		boolean misty = level.dimension() == Level.OVERWORLD && clock.fog() > 0 && Seasonal.is(level.getBiome(at).value());
		if (level.getGameTime() % 5 == 0) {
			roomAhead = here || misty ? Indoors.room(level, at) : 0;
			if (misty) survey(level, at);
		}
		boolean deep = roomAhead == Indoors.DEEP;
		if (!deep) room = Mth.approach(room, roomAhead, 0.5F);
		blizzard = Mth.approach(blizzard, !here || deep ? 0 : open || roomAhead > 0 ? 1 : 0.45F, 0.02F);
		water = Mth.approach(water, waterAhead, 0.01F);
		fog = Mth.approach(fog, !misty || deep ? 0 : clock.fog() * Math.clamp((low + FOG_DEPTH + FOG_EDGE - (float) eye.y) / FOG_EDGE, 0, 1), 0.01F);
		var random = level.random;
		double wx = clock.windX(), wz = clock.windZ();

		if (blizzard > 0.1F) {
			for (int i = 0; i < 45 * blizzard; i++) {
				double x = eye.x + (random.nextDouble() - 0.5) * 26 - wx * 5, y = eye.y + (random.nextDouble() - 0.35) * 12, z = eye.z + (random.nextDouble() - 0.5) * 26 - wz * 5;
				if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z)) > y) continue;
				double v = 0.55 + random.nextDouble() * 0.4;
				level.addParticle(LivingSeasons.SNOW_STREAK, x, y, z, wx * v, -0.18, wz * v);
			}
		}

		if (misty && random.nextFloat() < clock.fog()) {
			double a = random.nextDouble() * Math.PI * 2, r = 10 + random.nextDouble() * 50, x = eye.x + Math.cos(a) * r, z = eye.z + Math.sin(a) * r;
			int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
			if (g <= low + 4 && level.canSeeSky(BlockPos.containing(x, g + 1, z))) level.addParticle(LivingSeasons.MIST, x, g + 0.5 + random.nextDouble() * 2.5, z, wx * 0.015, 0, wz * 0.015);
		}

		if (level.dimension() != Level.OVERWORLD) return;
		double wind = dev.livingseasons.core.Weather.wind(clock, level.getGameTime(), level.getRainLevel(1));
		for (int i = 0; i < 2 && blizzard < 0.1F; i++) {
			if (random.nextDouble() >= (wind - 0.3) * 1.6) continue;
			double x = eye.x + (random.nextDouble() - 0.5) * 36 - wx * 8, y = eye.y + (random.nextDouble() - 0.3) * 10, z = eye.z + (random.nextDouble() - 0.5) * 36 - wz * 8;
			if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z)) < y) level.addParticle(LivingSeasons.WIND_LINE, x, y, z, wx * (0.2 + wind * 0.5), 0, wz * (0.2 + wind * 0.5));
		}
		for (int i = 0; i < 30; i++) {
			int x = Mth.floor(eye.x) + random.nextInt(49) - 24, z = Mth.floor(eye.z) + random.nextInt(49) - 24;
			int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
			double l = clock.leafYear(top);
			if (l < 2.3 || l > 3.15) continue;
			BlockPos p = new BlockPos(x, top, z);
			if (level.getBlockState(p).is(ModBlocks.DECIDUOUS) && Seasonal.is(level.getBiome(p).value()))
				level.addParticle(LivingSeasons.DRIFTING_LEAF, x + random.nextDouble(), top + 1.1, z + random.nextDouble(), wx * 0.1, 0.02, wz * 0.1);
		}
	}
}
