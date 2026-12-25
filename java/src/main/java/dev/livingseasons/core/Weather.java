package dev.livingseasons.core;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/** What the sky does in each season. Every spell is rolled at random, from dice that suit the time of year. */
public class Weather {
	private static final int DAY = 24000;

	/** One stretch of weather, in ticks. */
	public record Spell(boolean wet, boolean thunder, boolean blizzard, int length) {
	}

	/** wet: length of a rainy or snowy spell; dry: of the gap after it. In thousandths of a day, shortest and longest. */
	private record Climate(int wetMin, int wetMax, int dryMin, int dryMax, double thunder) {
		double share() {
			double wet = wetMin + wetMax;
			return wet / (wet + dryMin + dryMax);
		}
	}

	private static final Climate SPRING = new Climate(120, 400, 250, 1100, 0.12);
	private static final Climate SUMMER = new Climate(80, 250, 900, 3000, 0.6);
	private static final Climate DROUGHT = new Climate(0, 0, 500, 1000, 0);
	private static final Climate FALL = new Climate(250, 900, 350, 1300, 0.08);
	private static final Climate WINTER = new Climate(250, 750, 500, 2000, 0);

	private static Climate climate(SeasonClock clock) {
		double y = clock.year();
		if (clock.freezing(66)) return WINTER;
		if (clock.drought() > 0.25) return DROUGHT;
		return y < 1 ? SPRING : y < 2 ? SUMMER : FALL;
	}

	/** True while nothing at all falls from the sky. */
	public static boolean parched(SeasonClock clock) {
		return climate(clock) == DROUGHT;
	}

	/** What comes after the weather there is now. With fresh set there is no "now": the season was jumped to. */
	public static Spell next(SeasonClock clock, boolean wetNow, boolean fresh, boolean blizzards, RandomSource random) {
		Climate c = climate(clock);
		boolean wet = c != DROUGHT && (fresh ? random.nextDouble() < c.share() : !wetNow);
		int min = wet ? c.wetMin : c.dryMin, max = wet ? c.wetMax : c.dryMax;
		int length = (min + random.nextInt(max - min + 1)) * DAY / 1000;
		return new Spell(wet, wet && random.nextDouble() < c.thunder, wet && c == WINTER && blizzards && random.nextInt(5) < 2, length);
	}

	/** Every other thunderstorm is a severe one. */
	public static boolean severe(RandomSource random) {
		return random.nextBoolean();
	}

	/** How many mornings out of ten are foggy: most in fall and spring, none when it is too dry or too cold. */
	public static double fogChance(SeasonClock clock) {
		Climate c = climate(clock);
		return c == FALL ? 0.4 : c == SPRING ? 0.3 : c == SUMMER ? 0.1 : 0;
	}

	/** Which morning this is, or which one comes next. A new one starts before dawn. */
	public static long morning(long dayTime) {
		return Math.floorDiv(dayTime + 4000, 24000L);
	}

	/** Is it a foggy one? The same answer however often it is asked, so nothing has to be remembered. */
	public static boolean foggy(SeasonClock clock, long morning, long seed) {
		return hash(morning * 104729 + seed) < fogChance(clock);
	}

	/** How thick fog is at this time of day, 0 to 1: it gathers before dawn and the sun has burned it off by the middle of the morning. */
	public static float fogAt(long dayTime) {
		double t = Math.floorMod(dayTime + 4000, 24000L);
		return (float) (Math.clamp((t - 1500) / 2000, 0, 1) * (1 - Math.clamp((t - 5000) / 3000, 0, 1)));
	}

	private static double hash(long n) {
		n = (n ^ n >>> 30) * 0xbf58476d1ce4e5b9L;
		n = (n ^ n >>> 27) * 0x94d049bb133111ebL;
		return ((n ^ n >>> 31) & 0xFFFFF) / (double) 0x100000;
	}

	private static double wave(double t) {
		long i = (long) Math.floor(t);
		double f = t - i;
		f = f * f * (3 - 2 * f);
		return Mth.lerp(f, hash(i * 7919 + 13), hash((i + 1) * 7919 + 13));
	}

	/** How hard it blows, 0 to 1: windiest in fall, stillest in summer, stronger in bad weather, and never steady. Both sides work it out alike. */
	public static double wind(SeasonClock clock, long time, double rain) {
		double y = clock.year();
		// 0.6 in the middle of fall, 0.24 in the middle of summer.
		double season = 0.42 + 0.18 * Math.sin((y - 1.5) * Math.PI - Math.PI / 2) * (y > 1 && y < 3 ? 1 : 0.3);
		double calm = wave(time / 5000.0), gust = wave(time / 90.0);
		return Math.clamp(season * (0.35 + 1.1 * calm) + rain * (clock.blizzard() ? 0.6 : clock.severe() ? 0.5 : 0.2) + (gust - 0.5) * 0.35, 0, 1);
	}
}
