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

/** Leaves in the air during fall, and the whiteout of a blizzard. */
public class Ambience {
	/** 0..1, eased so blizzards roll in and out. */
	public static float blizzard;
	/** How far the clear air of a room reaches before the fog begins, eased as you walk in and out. */
	public static float room;
	private static int roomAhead;

	/** The colour of the sky or fog, turned grey by the blizzard. Night stays dark: the grey is as bright as the colour was. */
	public static int grey(int c) {
		float bright = Math.clamp(Math.max(ARGB.redFloat(c), Math.max(ARGB.greenFloat(c), ARGB.blueFloat(c))) * 1.35F, 0.06F, 1);
		return ARGB.srgbLerp(blizzard, c, ARGB.colorFromFloat(1, 0.70F * bright, 0.72F * bright, 0.74F * bright));
	}

	public static void tick(Minecraft mc, ClientLevel level) {
		SeasonClock clock = SeasonClock.current;
		Vec3 eye = mc.gameRenderer.getMainCamera().position();
		BlockPos at = BlockPos.containing(eye);
		boolean here = level.dimension() == Level.OVERWORLD && clock.blizzard() && level.getRainLevel(1) > 0.2F
			&& level.getBiome(at).value().getPrecipitationAt(at, level.getSeaLevel()) == Biome.Precipitation.SNOW;
		boolean open = level.canSeeSky(at);
		if (!here) roomAhead = 0;
		else if (level.getGameTime() % 5 == 0) roomAhead = Indoors.room(level, at);
		boolean deep = roomAhead == Indoors.DEEP;
		if (!deep) room = Mth.approach(room, roomAhead, 0.5F);
		blizzard = Mth.approach(blizzard, !here || deep ? 0 : open || roomAhead > 0 ? 1 : 0.45F, 0.02F);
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
