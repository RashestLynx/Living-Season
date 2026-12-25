package dev.livingseasons.core;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/** What the sky does in each month. Every spell is rolled at random, from dice that suit the time of year. */
public class Weather {
	private static final int DAY = 24000;

	private static final int JULY = 4, AUGUST = 5;

	/** One stretch of weather, in ticks. flurry: a snow shower while it does not freeze. */
	public record Spell(boolean wet, boolean thunder, boolean blizzard, boolean flurry, int length) {
	}

	/**
	 * wet: length of a rainy or snowy spell; dry: of the gap after it. In thousandths of a day, shortest and longest.
	 * Then how often a storm has thunder, how often it is a blizzard, and how often a snow shower while it does not freeze.
	 */
	private record Climate(int wetMin, int wetMax, int dryMin, int dryMax, double thunder, double blizzard, double shower) {
		double share() {
			double wet = wetMin + wetMax;
			return wet / (wet + dryMin + dryMax);
		}
	}

	private static final Climate[] CLIMATE = {
		new Climate(120, 400, 300, 1200, 0.03, 0, 0.4), // March: rain, and snow showers between mild days
		new Climate(300, 900, 200, 700, 0.15, 0, 0), // April: the wettest month
		new Climate(100, 350, 600, 1800, 0.2, 0, 0),
		new Climate(80, 250, 1000, 3000, 0.5, 0, 0),
		new Climate(120, 350, 200, 1200, 0.85, 0, 0), // July: storms in the afternoon
		new Climate(0, 0, 500, 1000, 0, 0, 0), // August: not a drop
		new Climate(150, 450, 1000, 2600, 0.12, 0, 0),
		new Climate(200, 600, 500, 1600, 0.06, 0, 0),
		new Climate(250, 900, 350, 1300, 0.02, 0.1, 0.5), // November: rain, then flurries
		new Climate(300, 1000, 400, 1400, 0, 0.15, 0), // December: steady snow
		new Climate(400, 1100, 300, 1000, 0, 0.5, 0), // January: the worst of it
		new Climate(200, 600, 800, 2400, 0, 0.35, 0), // February: fewer storms, some of them late blizzards
	};

	private static Climate climate(SeasonClock clock) {
		return CLIMATE[parched(clock) ? AUGUST : clock.month()];
	}

	/** True while nothing at all falls from the sky: August and the first days of September. */
	public static boolean parched(SeasonClock clock) {
		return clock.month() == AUGUST || clock.year() >= 2 && clock.year() < 2.05;
	}

	/** Is it a time of year for snow showers on ground that is not frozen? */
	public static boolean showery(SeasonClock clock) {
		return climate(clock).shower > 0;
	}

	/**
	 * What comes after the weather there is now. With fresh set there is no "now": the season was jumped to.
	 * With the time of day given, and not -1, dry spells in July last until some afternoon.
	 */
	public static Spell next(SeasonClock clock, boolean wetNow, boolean fresh, boolean blizzards, long time, RandomSource random) {
		Climate c = climate(clock);
		boolean cold = clock.freezing(66), wet = c.wetMax > 0 && (fresh ? random.nextDouble() < c.share() : !wetNow);
		int min = wet ? c.wetMin : c.dryMin, max = wet ? c.wetMax : c.dryMax;
		int length = (min + random.nextInt(max - min + 1)) * DAY / 1000;
		if (!wet && time >= 0 && clock.month() == JULY) length += (int) Math.floorMod(6500 + random.nextInt(3500) - time - length, (long) DAY);
		boolean flurry = wet && !cold && random.nextDouble() < c.shower;
		return new Spell(wet, wet && !cold && !flurry && random.nextDouble() < c.thunder, wet && cold && blizzards && random.nextDouble() < c.blizzard, flurry, length);
	}

	/** Every other thunderstorm is a severe one. */
	public static boolean severe(RandomSource random) {
		return random.nextBoolean();
	}

	private static final double[] FOGGY = {0.2, 0.3, 0.25, 0.1, 0.08, 0, 0.5, 0.4, 0.3, 0, 0, 0};

	/** How many mornings are foggy: most in early fall, none when it is too dry or too cold. */
	public static double fogChance(SeasonClock clock) {
		return parched(clock) || clock.freezing(66) ? 0 : FOGGY[clock.month()];
	}

	/** How many nights leave a light frost: many in March, the last ones early in May, the first ones in October. In winter the ground is frozen anyway. */
	public static double frostChance(SeasonClock clock) {
		double y = clock.year();
		return y < 0.75 ? 0.6 - 0.6 * y : y > 2.33 && y < 2.9 ? 0.35 + 0.8 * (y - 2.33) : 0;
	}

	public static boolean frostyNight(SeasonClock clock, long morning, long seed) {
		return hash(morning * 130363 + seed + 7) < frostChance(clock);
	}

	/** How white the grass is at this time of day, 0 to 1: it comes late at night, and the sun has melted it well before noon. */
	public static float rimeAt(long dayTime) {
		double t = Math.floorMod(dayTime + 4000, 24000L);
		return (float) (Math.clamp((t - 1000) / 3000, 0, 1) * (1 - Math.clamp((t - 5500) / 3000, 0, 1)));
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

	private static double hump(double y, double at, double wide) {
		return Math.max(0, 1 - (y - at) * (y - at) / (wide * wide));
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

	/** How hard it blows, 0 to 1: windiest in November, stillest in August, stronger in bad weather, and never steady. Both sides work it out alike. */
	public static double wind(SeasonClock clock, long time, double rain) {
		double y = clock.year();
		double season = 0.4 + 0.22 * hump(y, 2.8, 0.7) + 0.06 * hump(y, 0.1, 0.6) - 0.16 * hump(y, 1.7, 0.8);
		double calm = wave(time / 5000.0), gust = wave(time / 90.0);
		return Math.clamp(season * (0.35 + 1.1 * calm) + rain * (clock.blizzard() ? 0.6 : clock.severe() ? 0.5 : 0.2) + (gust - 0.5) * 0.35, 0, 1);
	}
}
