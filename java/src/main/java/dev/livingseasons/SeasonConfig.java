package dev.livingseasons;

import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/** config/living_seasons.json */
public class SeasonConfig {
	/** Minecraft days in a year. A Minecraft day is 20 real minutes, so 365 is about 5 real days. 26280 follows the real-life calendar. */
	public double daysPerYear = 365;
	/** Keep the calendar moving on the real clock while nobody is playing. */
	public boolean timePassesWhileAway = true;
	/** Where a brand new world starts: 0 spring, 1 summer, 2 fall, 3 winter. 0.7 = early May: by then the highest hills are green too, and winter is far off. */
	public double startYear = 0.7;
	/** Food goes bad with the time played. */
	public boolean foodSpoils = true;
	/** Getting through the winter: the cold outside, firewood, scarce animals. 0 = off, 1 = easy, 2 = normal, 3 = hard. */
	public int winterSurvival = 2;
	public boolean leavesFall = true;
	public boolean roofsCollapse = true;
	public boolean avalanches = true;
	public boolean blizzards = true;
	public boolean floods = true;
	/** Ice that gathers in high valleys, advances in winter and retreats in summer. */
	public boolean glaciers = true;
	/** Sand that the wind heaps up in deserts and moves along. */
	public boolean dunes = true;
	public boolean wildfires = true;
	/** Half of all thunderstorms: strong wind and lightning all around. */
	public boolean severeStorms = true;
	/** Four in ten severe storms bring one, far away. */
	public boolean tornadoes = true;
	/** Fog that gathers before dawn in low land and over water, mostly in spring and fall. */
	public boolean foggyMornings = true;
	/** Everybody who walks through snow leaves a trail. */
	public boolean footprints = true;
	/** How many chunks away the land has seasons. Only land the game shows (its render distance) can have them. */
	public int seasonDistance = 32;
	/** Average number of dry-lightning strikes near each player during a summer drought. 0 disables them. */
	public double droughtLightningPerSummer = 1.5;
	/** Fraction of melted layers that runs off as water instead of soaking into the ground. */
	public double meltwaterRunoff = 0.3;

	public static SeasonConfig INSTANCE = new SeasonConfig();

	public void save() {
		try {
			Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("living_seasons.json"), new GsonBuilder().setPrettyPrinting().create().toJson(this));
		} catch (Exception e) {
			LivingSeasons.LOG.warn("Could not save settings", e);
		}
	}

	public static void load() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("living_seasons.json");
		var gson = new GsonBuilder().setPrettyPrinting().create();
		try {
			if (Files.exists(file)) {
				SeasonConfig read = gson.fromJson(Files.readString(file), SeasonConfig.class);
				if (read != null) INSTANCE = read;
			}
			// New worlds used to start in late August, and older settings files still say so.
			if (INSTANCE.startYear == 1.9) INSTANCE.startYear = new SeasonConfig().startYear;
			if (!(INSTANCE.daysPerYear >= 1)) INSTANCE.daysPerYear = 1;
			INSTANCE.seasonDistance = Math.clamp(INSTANCE.seasonDistance, 4, 32);
			Files.writeString(file, gson.toJson(INSTANCE));
		} catch (Exception e) {
			LivingSeasons.LOG.warn("Could not read {}, using defaults", file, e);
			INSTANCE = new SeasonConfig();
		}
	}
}
