package dev.livingseasons.test;

import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.core.Weather;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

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
}
