package dev.livingseasons.core;

/**
 * Immutable picture of "what time of year is it", shared by both sides.
 *
 * year runs 0..4: 0 = spring, 1 = summer, 2 = fall, 3 = winter.
 * Everything that depends on altitude goes through {@link #localYear}: higher blocks are
 * colder, so fall reaches them first and spring reaches them last.
 *
 * flurry: it is snowing although it does not freeze, a snow shower in early spring or late fall.
 * rime: how white the grass is after a frosty night, 0 to 1.
 */
public record SeasonClock(double year, double yearPerTick, float windX, float windZ, boolean blizzard, boolean severe, float fog, boolean flurry, float rime) {
	/** Is the ground frozen at this height? The edge is a clean line that comes down from the peaks in winter and goes back up in spring, all gone by a tenth of it. */
	public boolean frosty(double y) {
		return year < 1 ? year < 0.02 + 0.06 * Math.clamp((y - 66) / 110.0, 0, 1) : localYear(y) >= 2.9;
	}

	public SeasonClock(double year, double yearPerTick, float windX, float windZ, boolean blizzard) {
		this(year, yearPerTick, windX, windZ, blizzard, false, 0, false, 0);
	}

	public SeasonClock(double year, double yearPerTick, float windX, float windZ, boolean blizzard, boolean severe) {
		this(year, yearPerTick, windX, windZ, blizzard, severe, 0, false, 0);
	}

	public static final double SPRING = 0, SUMMER = 1, FALL = 2, WINTER = 3;
	private static final double COLDEST = 3.5, WARMEST = 1.5;
	/** How far (in seasons) the highest peaks run ahead of the valley. */
	private static final double MAX_SHIFT = 0.5;

	/** Latest known clock. Written by the server thread, or by the client when on a remote server. */
	public static volatile SeasonClock current = new SeasonClock(1.6, 0, 1, 0, false);

	public static double wrap(double y) {
		y %= 4;
		return y < 0 ? y + 4 : y;
	}

	/** One for every month. */
	public static final String[] STAGES = {"Early Spring", "Mid-Spring", "Late Spring", "Early Summer", "Midsummer", "Late Summer", "Early Fall", "Mid-Fall", "Late Fall", "Early Winter", "Midwinter", "Late Winter"};
	/** How heavily it snows in each of them: lightly in the snow showers of March and November, most of all in January. */
	private static final double[] SNOWS = {0.6, 1, 1, 1, 1, 1, 1, 1, 0.6, 0.8, 1.4, 1};
	private static final String[] MONTHS = {"March", "April", "May", "June", "July", "August", "September", "October", "November", "December", "January", "February"};
	private static final int[] DAYS = {31, 30, 31, 30, 31, 31, 30, 31, 30, 31, 31, 28};

	/** Calendar date, with spring starting on 1 March. */
	public String date() {
		int day = dayOfYear(), m = 0;
		while (day >= DAYS[m]) day -= DAYS[m++];
		return (day + 1) + " " + MONTHS[m];
	}

	private int dayOfYear() {
		return Math.min(364, (int) (wrap(year) / 4 * 365));
	}

	/** 0 is March. */
	public int month() {
		int day = dayOfYear(), m = 0;
		while (day >= DAYS[m]) day -= DAYS[m++];
		return m;
	}

	public String stage() {
		return STAGES[month()];
	}

	/** When a part of the year starts, or this much of the way into it. Months are not all equally long. */
	public static double stageStart(int i, double share) {
		int day = 0;
		for (int m = 0; m < i; m++) day += DAYS[m];
		return (day + DAYS[i] * share + 0.01) / 365 * 4;
	}

	public double snows() {
		return SNOWS[month()];
	}

	public Season season() {
		return Season.values()[(int) wrap(year)];
	}

	/** The time of year as felt at height y. */
	public double localYear(double y) {
		double shift = Math.clamp((y - 66) / 110.0, 0, 1) * MAX_SHIFT;
		double yr = wrap(year);
		if (yr >= WARMEST && yr <= COLDEST) return Math.min(yr + shift, COLDEST);
		double sinceCold = wrap(yr - COLDEST);
		return wrap(COLDEST + Math.max(0, sinceCold - shift));
	}

	/**
	 * The time of year as the trees feel it. Fall takes a good while to come down even a modest hill, so the
	 * leaves run further ahead with height than the cold does. The rest of the year is the same as {@link #localYear}.
	 */
	public double leafYear(double y) {
		double yr = wrap(year);
		if (yr < WARMEST || yr > COLDEST) return localYear(y);
		return Math.min(yr + Math.clamp((y - 66) / 64.0, 0, 1) * MAX_SHIFT, COLDEST);
	}

	private static double ramp(double x, double from, double to) {
		return Math.clamp((x - from) / (to - from), 0, 1);
	}

	/** 0 = green, 1 = fully turned. */
	public double leafTurn(double y) {
		double l = leafYear(y);
		// Green again by the time the new leaves come out.
		if (l < 0.5) return 1 - ramp(l, 0.05, 0.2);
		return ramp(l, 2.25, 2.5);
	}

	/** 0 = alive, 1 = all the grass has died back to bare earth. It goes late in fall and comes back with spring. */
	public double wither(double y) {
		double l = localYear(y);
		return l < 1 ? 1 - ramp(l, 0.04, 0.2) : ramp(l, 2.55, 2.85);
	}

	/** Has the grass in this very spot died? It goes in patches. */
	public boolean dead(int x, int y, int z) {
		double w = wither(y);
		return w > 0 && w > noise(x >> 1, 17, z >> 1) * 0.5 + noise(x, 19, z) * 0.35 + 0.05;
	}

	/** Chance weight for a deciduous leaf to let go. */
	public double leafDrop(double y) {
		double l = leafYear(y);
		return l > 2.45 ? ramp(l, 2.45, 3.05) : 0;
	}

	public boolean leavesRegrow(double y) {
		double l = localYear(y);
		return l > 0.2 && l < 2.0;
	}

	/** Precipitation falls as snow and water freezes. */
	public boolean freezing(double y) {
		double l = localYear(y);
		return l >= 2.88;
	}

	/** 0 = no thaw. Melting is under way from the first day of spring, and at its height a third of the way in. */
	public double thaw(double y) {
		if (freezing(y)) return 0;
		double l = localYear(y);
		return l < 2 ? 0.15 + 0.85 * ramp(l, 0, 0.35) : 0.15;
	}

	/** Late in spring it is warm enough for shaded snow to go quickly too. */
	public boolean shadeThaws(double y) {
		double l = localYear(y);
		return l > 0.75 && l < 2.4;
	}

	/** Nothing grows in winter. */
	public boolean dormant(double y) {
		double l = localYear(y);
		return l >= 2.88 || l < 0.12;
	}

	/** 0..1 how yellow and flammable the grass is: a little from early July on, between the storms, most in August, and over by the middle of September. */
	public double drought() {
		double yr = wrap(year);
		return yr > 1 && yr < 2.2 ? Math.max(0.4 * ramp(yr, 1.34, 1.42), ramp(yr, 1.6, 1.75)) * (1 - ramp(yr, 2, 2.2)) : 0;
	}

	public boolean evaporating() {
		double yr = wrap(year);
		return yr >= 1.0 && yr < 2.3;
	}

	/** Elevation of the noon sun in radians: low in winter, high in summer. The sun leans south. */
	public double noonSun() {
		return Math.toRadians(52 - 24 * Math.cos((wrap(year) - WARMEST) * Math.PI / 2 + Math.PI));
	}

	public SeasonClock advance(double ticks) {
		return new SeasonClock(wrap(year + yearPerTick * ticks), yearPerTick, windX, windZ, blizzard, severe, fog, flurry, rime);
	}

	/** Cheap deterministic noise, used so colours and drops look patchy rather than uniform. */
	public static double noise(int x, int y, int z) {
		long h = x * 3129871L ^ z * 116129781L ^ y * 42317861L;
		h = h * h * 42317861L + h * 11L;
		h ^= h >>> 31;
		return ((h >> 16) & 0xFFFF) / 65536.0;
	}
}
