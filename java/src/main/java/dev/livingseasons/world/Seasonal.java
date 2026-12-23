package dev.livingseasons.world;

import net.minecraft.world.level.biome.Biome;

public class Seasonal {
	/** Temperate places have seasons. Deserts, savannas, jungles, badlands and other dimensions do not. */
	public static boolean is(Biome biome) {
		return biome.hasPrecipitation() && biome.getBaseTemperature() < 0.95F;
	}
}
