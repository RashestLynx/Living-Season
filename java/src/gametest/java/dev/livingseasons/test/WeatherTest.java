package dev.livingseasons.test;

import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.core.Weather;
import dev.livingseasons.world.SeasonEngine;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.ArrayList;
import java.util.List;

/** Forty years of rolled weather: does each season come out the way it should? */
public class WeatherTest {
	@GameTest
	public void seasonsHaveTheirOwnWeather(GameTestHelper helper) {
		RandomSource random = RandomSource.create(5);
		double[] at = {0.5, 1.15, 1.8, 2.5, 3.4}, wet = new double[5], wind = new double[5], thunder = new double[5], blizzard = new double[5], calmest = new double[5];
		int[] shortest = new int[5], longest = new int[5];
		String[] names = {"spring", "early summer", "drought", "fall", "winter"};
		for (int s = 0; s < 5; s++) {
			SeasonClock clock = new SeasonClock(at[s], 0, 1, 0, false);
			boolean now = false;
			double total = 0, storms = 0;
			shortest[s] = Integer.MAX_VALUE;
			for (int i = 0; i < 4000; i++) {
				Weather.Spell spell = Weather.next(clock, now, i == 0, true, random);
				now = spell.wet();
				total += spell.length();
				shortest[s] = Math.min(shortest[s], spell.length());
				longest[s] = Math.max(longest[s], spell.length());
				if (!now) continue;
				storms++;
				wet[s] += spell.length();
				if (spell.thunder()) thunder[s]++;
				if (spell.blizzard()) blizzard[s]++;
			}
			wet[s] /= total;
			if (storms > 0) {
				thunder[s] /= storms;
				blizzard[s] /= storms;
			}
			calmest[s] = 1;
			for (int i = 0; i < 20000; i++) {
				double w = Weather.wind(clock, i * 37L, 0);
				wind[s] += w / 20000;
				calmest[s] = Math.min(calmest[s], w);
			}
			System.out.printf("[weather] %-12s wet %.0f%% of the time, thunder in %.0f%% of storms, blizzard in %.0f%%, spells %.1f to %.1f min, wind %.2f on average, %.2f at its stillest%n",
				names[s], wet[s] * 100, thunder[s] * 100, blizzard[s] * 100, shortest[s] / 1200.0, longest[s] / 1200.0, wind[s], calmest[s]);
		}
		List<String> wrong = new ArrayList<>();
		if (wet[2] != 0) wrong.add("rain in the drought");
		if (!(wet[1] < wet[0] && wet[0] < wet[3])) wrong.add("rain by season");
		if (!(thunder[1] > 0.5 && thunder[4] == 0)) wrong.add("thunder");
		if (blizzard[0] + blizzard[1] + blizzard[3] != 0 || Math.abs(blizzard[4] - 0.4) > 0.05) wrong.add("blizzards");
		if (!(wind[3] > wind[0] && wind[0] > wind[2])) wrong.add("wind by season");
		System.out.println("[claim " + (wrong.isEmpty() ? "ok]   " : "FAIL] ") + "weather suits the season " + wrong);
		if (wrong.isEmpty()) helper.succeed();
		else helper.fail(Component.literal(wrong.toString()));
	}

	/** Rain somebody asked for lasts, even in the drought. Rain that was only rolled stops when the drought comes. */
	@GameTest
	public void chosenRainLasts(GameTestHelper helper) throws ReflectiveOperationException {
		ServerLevel level = helper.getLevel();
		var weather = SeasonEngine.class.getDeclaredMethod("weather", ServerLevel.class);
		var asked = SeasonEngine.class.getDeclaredField("asked");
		weather.setAccessible(true);
		asked.setAccessible(true);
		var rules = level.getGameRules();
		boolean cycle = rules.get(GameRules.ADVANCE_WEATHER);
		SeasonClock before = SeasonClock.current;
		rules.set(GameRules.ADVANCE_WEATHER, true, level.getServer());
		int[] lasted = new int[3];
		for (int way = 0; way < 3; way++) {
			SeasonEngine.setStorm(level, way != 1, false);
			SeasonClock.current = new SeasonClock(1.7, 0, 1, 0, false);
			if (way == 1) level.setWeatherParameters(0, 15000, true, false);
			if (way == 2) asked.set(null, false);
			while (level.getLevelData().isRaining() && lasted[way] < 11000) {
				weather.invoke(null, level);
				// The visible rain follows the weather slowly. Here it has to be there at once.
				level.setRainLevel(1);
				lasted[way]++;
			}
		}
		SeasonEngine.setStorm(level, false, false);
		level.setRainLevel(0);
		SeasonClock.current = before;
		rules.set(GameRules.ADVANCE_WEATHER, cycle, level.getServer());
		boolean ok = lasted[0] == 11000 && lasted[1] == 11000 && lasted[2] < 400;
		String seen = "ticks of rain in the drought: chosen " + lasted[0] + ", /weather " + lasted[1] + ", rolled " + lasted[2];
		System.out.println("[claim " + (ok ? "ok]   " : "FAIL] ") + "chosen rain lasts: " + seen);
		if (ok) helper.succeed();
		else helper.fail(Component.literal(seen));
	}
}
