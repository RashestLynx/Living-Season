package dev.livingseasons.test;

import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.core.Tornado;
import dev.livingseasons.core.Weather;
import dev.livingseasons.world.Indoors;
import dev.livingseasons.world.SeasonEngine;
import dev.livingseasons.world.Twister;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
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

	/** Foggy mornings come with spring and fall, lie from dawn to mid-morning, and only under a dry sky. */
	@GameTest
	public void morningsAreFoggy(GameTestHelper helper) {
		List<String> wrong = new ArrayList<>();
		double[] at = {0.5, 1.15, 1.8, 2.5, 3.4}, want = {0.3, 0.1, 0, 0.4, 0}, got = new double[5];
		int row = 0, longest = 0;
		for (int s = 0; s < 5; s++) {
			SeasonClock clock = new SeasonClock(at[s], 0, 1, 0, false);
			for (int m = 0; m < 20000; m++) {
				boolean foggy = Weather.foggy(clock, m, 987654321L);
				got[s] += foggy ? 1 / 20000.0 : 0;
				if (s == 3) longest = Math.max(longest, row = foggy ? row + 1 : 0);
			}
			if (Math.abs(got[s] - want[s]) > 0.015) wrong.add("season " + s + ": " + got[s]);
		}
		if (longest > 14) wrong.add(longest + " in a row");
		// Sunrise, noon, dusk, midnight, and the time a bed wakes you at.
		if (Weather.fogAt(23500) != 1 || Weather.fogAt(24000) != 1 || Weather.fogAt(6000) != 0 || Weather.fogAt(12000) != 0 || Weather.fogAt(18000) != 0) wrong.add("time of day");
		if (Weather.morning(23500) != Weather.morning(24000 + 3000) || Weather.morning(18000) == Weather.morning(23000)) wrong.add("one morning in two");
		float was = 0;
		for (int t = 20000; t <= 24000 + 6000; t += 10) {
			float f = Weather.fogAt(t);
			if (Math.abs(f - was) > 0.01F) wrong.add("jump at " + t);
			was = f;
		}
		System.out.println("[claim " + (wrong.isEmpty() ? "ok]   " : "FAIL] ") + "foggy mornings " + java.util.Arrays.toString(got) + " longest row " + longest + " " + wrong);
		if (wrong.isEmpty()) helper.succeed();
		else helper.fail(Component.literal(wrong.toString()));
	}

	/** Fall comes down the mountain: at any moment a higher tree is at least as far along, and even a hill is clearly ahead. */
	@GameTest
	public void fallRollsDownhill(GameTestHelper helper) {
		List<String> wrong = new ArrayList<>();
		int[] heights = {66, 80, 95, 110, 130};
		double[] half = new double[heights.length], bare = new double[heights.length];
		for (double year = 1.5; year < 3.5; year += 0.005) {
			SeasonClock c = new SeasonClock(year, 0, 1, 0, false);
			for (int i = 0; i < heights.length; i++) {
				if (half[i] == 0 && c.leafTurn(heights[i]) >= 0.5) half[i] = year;
				if (bare[i] == 0 && c.leafDrop(heights[i]) >= 0.5) bare[i] = year;
			}
			for (int y = 60; y < 200; y++) {
				if (c.leafTurn(y + 1) < c.leafTurn(y) || c.leafDrop(y + 1) < c.leafDrop(y)) wrong.add("lower first at " + y + " in " + year);
				if (c.leafDrop(y) > 0 && (c.leavesRegrow(y) || c.leafTurn(y) < 0.75)) wrong.add("dropped green or regrowing at " + y + " in " + year);
			}
		}
		for (int i = 1; i < heights.length; i++) if (half[i - 1] - half[i] < 0.09 || bare[i - 1] - bare[i] < 0.09) wrong.add("no lead at " + heights[i]);
		System.out.println("[claim " + (wrong.isEmpty() ? "ok]   " : "FAIL] ") + "fall rolls downhill: heights " + java.util.Arrays.toString(heights) + " half turned " + java.util.Arrays.toString(half) + " half bare " + java.util.Arrays.toString(bare));
		if (wrong.isEmpty()) helper.succeed();
		else helper.fail(Component.literal(wrong.size() + " wrong, first: " + wrong.getFirst()));
	}

	/** The fog of a blizzard stays outside: a roof is measured to its edge, and trees are not a roof. */
	@GameTest
	public void fogStaysOutside(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos at = helper.absolutePos(BlockPos.ZERO).atY(200);
		int[] seen = new int[5];
		seen[0] = Indoors.room(level, at);
		roof(level, at, 4, Blocks.OAK_LEAVES.defaultBlockState());
		seen[1] = Indoors.room(level, at);
		roof(level, at, 4, Blocks.GLASS.defaultBlockState());
		seen[2] = Indoors.room(level, at);
		seen[3] = Indoors.room(level, at.east(5));
		roof(level, at, 25, Blocks.STONE.defaultBlockState());
		seen[4] = Indoors.room(level, at);
		roof(level, at, 25, Blocks.AIR.defaultBlockState());
		boolean ok = seen[0] == 0 && seen[1] == 0 && seen[2] >= 5 && seen[2] <= 7 && seen[3] == 0 && seen[4] == Indoors.DEEP;
		String text = "open " + seen[0] + ", tree " + seen[1] + ", house " + seen[2] + ", at its door " + seen[3] + ", deep inside " + seen[4];
		System.out.println("[claim " + (ok ? "ok]   " : "FAIL] ") + "fog stays outside: " + text);
		if (ok) helper.succeed();
		else helper.fail(Component.literal(text));
	}

	private static void roof(ServerLevel level, BlockPos at, int r, net.minecraft.world.level.block.state.BlockState with) {
		for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, 3, -r), at.offset(r, 3, r))) level.setBlock(p, with, 2);
	}

	/** Four in ten severe storms, always far off, and what it catches in the open flies while a house stands. */
	@GameTest(maxTicks = 200)
	public void tornadoesStayFar(GameTestHelper helper) {
		RandomSource random = RandomSource.create(7);
		int hits = 0, formed = 0;
		double least = 1e9, most = 0;
		for (int i = 0; i < 10000; i++) if (Tornado.strikes(random)) hits++;
		List<double[]> people = List.of(new double[]{0, 0}, new double[]{90, 40});
		for (int i = 0; i < 2000; i++) {
			Tornado t = Tornado.form(people, Tornado.roll(random), random);
			if (t == null) continue;
			formed++;
			for (double[] p : people) least = Math.min(least, t.closest(p[0], p[1]));
			most = Math.max(most, Math.min(Math.hypot(t.x(), t.z()), Math.hypot(t.x() - 90, t.z() - 40)));
		}
		ServerLevel level = helper.getLevel();
		BlockPos at = helper.absolutePos(new BlockPos(0, 1, 0)).atY(150);
		roof(level, at, 9, Blocks.STONE.defaultBlockState());
		BlockPos floor = at.above(4);
		var out = net.minecraft.world.entity.EntityType.COW.create(level, net.minecraft.world.entity.EntitySpawnReason.EVENT);
		var in = net.minecraft.world.entity.EntityType.COW.create(level, net.minecraft.world.entity.EntitySpawnReason.EVENT);
		out.snapTo(floor.getX() + 4.5, floor.getY(), floor.getZ() + 0.5);
		in.snapTo(floor.getX() - 3.5, floor.getY(), floor.getZ() + 0.5);
		level.addFreshEntity(out);
		level.addFreshEntity(in);
		// It must be the wind that moves them, not their own feet.
		out.removeAllGoals(g -> true);
		in.removeAllGoals(g -> true);
		for (int dx = -5; dx <= -2; dx++) for (int dz = -2; dz <= 2; dz++) level.setBlock(floor.offset(dx, 3, dz), Blocks.OAK_PLANKS.defaultBlockState(), 2);
		Tornado here = new Tornado(floor.getX(), floor.getZ(), 0, 0, 300, 1000, 5, false, 0);
		double[] high = {0};
		for (int i = 1; i <= 60; i++) helper.runAfterDelay(i, () -> {
			Twister.rage(level, here);
			high[0] = Math.max(high[0], out.getY() - floor.getY());
		});
		int count = hits, made = formed;
		double close = least, far = most;
		helper.runAfterDelay(65, () -> {
			int planks = 0;
			for (int dx = -5; dx <= -2; dx++) for (int dz = -2; dz <= 2; dz++) if (level.getBlockState(floor.offset(dx, 3, dz)).is(Blocks.OAK_PLANKS)) planks++;
			boolean calm = in.getY() - floor.getY() < 1.5 && Math.abs(in.getX() - floor.getX() + 3.5) < 6;
			out.discard();
			in.discard();
			for (BlockPos p : BlockPos.betweenClosed(at.offset(-9, 3, -9), at.offset(9, 8, 9))) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
			boolean ok = Math.abs(count - 4000) < 200 && made > 1900 && close >= Tornado.NEAREST - 1 && far < 320 && high[0] > 5 && planks == 20 && calm;
			String text = "%d of 10000 storms, %d of 2000 found room, closest %.0f, furthest start %.0f, cow outside flew %.1f high, cow inside calm %s, roof %d of 20".formatted(count, made, close, far, high[0], calm, planks);
			System.out.println("[claim " + (ok ? "ok]   " : "FAIL] ") + "tornadoes: " + text);
			if (ok) helper.succeed();
			else helper.fail(Component.literal(text));
		});
	}

	/** Each category does more to the land than the one before, and none of them touches a house. */
	@GameTest
	public void categories(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		int r = 22;
		BlockPos at = helper.absolutePos(new BlockPos(0, 1, 0)).atY(170);
		for (int x = -r - 4; x <= r + 4; x += 4) for (int z = -r - 4; z <= r + 4; z += 4) level.getChunk(at.offset(x, 0, z));
		StringBuilder text = new StringBuilder();
		boolean ok = true;
		int[] rolled = new int[5];
		RandomSource random = RandomSource.create(3);
		for (int i = 0; i < 10000; i++) rolled[Tornado.roll(random) - 1]++;
		for (int n : rolled) ok &= Math.abs(n - 2000) < 200;
		int[] last = new int[6];
		int[] digs = {0, 0, 1, 2, 4}, draws = {1, 1, 2, 3, 5};
		for (int category = 1; category <= 5; category++) {
			// West: a meadow with a small and a big tree and a cabin. East: water. All of it six deep.
			for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, -7, -r), at.offset(r, 20, r))) {
				int y = p.getY() - at.getY();
				boolean land = p.getX() < at.getX() + 4 || p.getX() > at.getX() + r - 2 || Math.abs(p.getZ() - at.getZ()) > r - 2;
				level.setBlock(p, (y > 1 ? Blocks.AIR : y == -7 ? Blocks.STONE : land ? y == 1 ? Blocks.SHORT_GRASS : y == 0 ? Blocks.GRASS_BLOCK : Blocks.DIRT : y == 1 ? Blocks.AIR : Blocks.WATER).defaultBlockState(), 2 | 16);
			}
			BlockPos small = at.offset(-2, 1, 3), big = at.offset(-4, 1, -4), cabin = at.offset(-8, 1, 6);
			for (int y = 0; y < 5; y++) level.setBlock(small.above(y), Blocks.OAK_LOG.defaultBlockState(), 2 | 16);
			for (BlockPos p : BlockPos.betweenClosed(big, big.offset(1, 14, 1))) level.setBlock(p, Blocks.SPRUCE_LOG.defaultBlockState(), 2 | 16);
			level.setBlock(small.above(5), Blocks.OAK_LEAVES.defaultBlockState(), 2 | 16);
			level.setBlock(big.above(15), Blocks.SPRUCE_LEAVES.defaultBlockState(), 2 | 16);
			int house = 0;
			for (BlockPos p : BlockPos.betweenClosed(cabin, cabin.offset(3, 3, 3))) level.setBlock(p, (p.getY() == cabin.getY() + 3 ? Blocks.OAK_PLANKS : Blocks.OAK_LOG).defaultBlockState(), 2 | 16);
			Twister.forget();
			Tornado t = new Tornado(at.getX() + 0.5, at.getZ() + 0.5, 0, 0, 300, 1000, category, false, 0);
			for (int i = 0; i < 1500; i++) Twister.rage(level, t);
			int bare = 0, dug = 0, deepest = 0, drawn = 0;
			for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
				BlockPos p = at.offset(x, 0, z);
				boolean land = x < 4;
				if (Math.abs(z) > r - 2 || x > r - 2) continue;
				if (land && level.getBlockState(p.above()).isAir()) bare++;
				int d = 0;
				while (d < 7 && level.getBlockState(p.below(d)).isAir()) d++;
				if (land && d > 0) dug++;
				if (land) deepest = Math.max(deepest, d);
				else drawn = Math.max(drawn, d);
			}
			for (BlockPos p : BlockPos.betweenClosed(cabin, cabin.offset(3, 3, 3))) if (!level.getBlockState(p).isAir()) house++;
			boolean smallUp = level.getBlockState(small).is(Blocks.OAK_LOG), bigUp = level.getBlockState(big).is(Blocks.SPRUCE_LOG);
			ok &= house == 64 && bare > last[0] && dug >= last[1] && deepest == digs[category - 1] && drawn == draws[category - 1] && smallUp == category < 3 && bigUp == category < 5;
			last[0] = bare;
			last[1] = dug;
			text.append("%d: bare %d, dug %d up to %d deep, water %d, small tree %s, big tree %s, cabin %d of 64. ".formatted(category, bare, dug, deepest, drawn, smallUp ? "up" : "down", bigUp ? "up" : "down", house));
		}
		for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, -7, -r), at.offset(r, 20, r))) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
		System.out.println("[claim " + (ok ? "ok]   " : "FAIL] ") + "categories: " + java.util.Arrays.toString(rolled) + " " + text);
		if (ok) helper.succeed();
		else helper.fail(Component.literal(text.toString()));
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
		SeasonEngine.setFog(level);
		boolean fog = SeasonClock.current.fog() == 1 && !level.getLevelData().isRaining();
		SeasonEngine.setStorm(level, true, false);
		fog &= SeasonClock.current.fog() == 0;
		SeasonEngine.setStorm(level, false, false);
		fog &= SeasonClock.current.fog() == 0;
		System.out.println("[claim " + (fog ? "ok]   " : "FAIL] ") + "fog comes when asked for and goes with other weather");
		level.setRainLevel(0);
		SeasonClock.current = before;
		rules.set(GameRules.ADVANCE_WEATHER, cycle, level.getServer());
		boolean ok = lasted[0] == 11000 && lasted[1] == 11000 && lasted[2] < 400 && fog;
		String seen = "ticks of rain in the drought: chosen " + lasted[0] + ", /weather " + lasted[1] + ", rolled " + lasted[2];
		System.out.println("[claim " + (ok ? "ok]   " : "FAIL] ") + "chosen rain lasts: " + seen);
		if (ok) helper.succeed();
		else helper.fail(Component.literal(seen));
	}
}
