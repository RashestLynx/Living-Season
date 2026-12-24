package dev.livingseasons.core;

import net.minecraft.util.RandomSource;

import java.util.List;

/**
 * A tornado, shared by both sides: where it was when it formed, which way it drifts, and how old it is.
 * It forms far from everybody and passes at a distance. Whoever wants a closer look has to walk there.
 */
public record Tornado(double startX, double startZ, double driftX, double driftZ, int age, int life) {
	/** Blocks between anybody and the closest it comes to where they stood when it formed. */
	public static final int NEAREST = 140, FURTHEST = 190;
	/** Blocks a tick: a slow walk. */
	private static final double PACE = 0.05;
	private static final int FADE = 300;
	/** Blocks from low ground to the clouds. */
	public static final double HEIGHT = 128;
	/** The game's clouds hide whatever is above them. */
	private static final double CLOUDS = 192;

	/** The one there is now, if any. */
	public static volatile Tornado current;

	/** Four in ten severe thunderstorms bring one. */
	public static boolean strikes(RandomSource random) {
		return random.nextInt(10) < 4;
	}

	/** Somewhere on the horizon of the first of these people, and far from the others too. Null if they are too spread out for that. */
	public static Tornado form(List<double[]> people, RandomSource random) {
		for (int attempt = 0; attempt < 40 && !people.isEmpty(); attempt++) {
			double[] who = people.get(random.nextInt(people.size()));
			double a = random.nextDouble() * Math.PI * 2, r = NEAREST + random.nextDouble() * (FURTHEST - NEAREST), side = random.nextBoolean() ? 1 : -1;
			int life = 3600 + random.nextInt(2400);
			// Across their view: closest halfway through its life.
			double dx = -Math.sin(a) * PACE * side, dz = Math.cos(a) * PACE * side;
			Tornado t = new Tornado(who[0] + Math.cos(a) * r - dx * life / 2, who[1] + Math.sin(a) * r - dz * life / 2, dx, dz, 0, life);
			if (people.stream().allMatch(p -> t.closest(p[0], p[1]) >= NEAREST - 1)) return t;
		}
		return null;
	}

	/** The closest it ever comes to this place. */
	public double closest(double px, double pz) {
		double least = Double.MAX_VALUE;
		for (int t = 0; t <= life; t += 40) least = Math.min(least, Math.hypot(startX + driftX * t - px, startZ + driftZ * t - pz));
		return least;
	}

	public double x() {
		return startX + driftX * age;
	}

	public double z() {
		return startZ + driftZ * age;
	}

	public Tornado older() {
		return new Tornado(startX, startZ, driftX, driftZ, age + 1, life);
	}

	/** The storm is over: it thins out and is gone. */
	public Tornado dying() {
		return new Tornado(startX, startZ, driftX, driftZ, age, Math.min(life, age + FADE));
	}

	public boolean over() {
		return age >= life;
	}

	/** 0 to 1: how far it has come down from the clouds. Near 1 it touches the ground. */
	public double strength() {
		return Math.clamp(Math.min(age, life - age) / (double) FADE, 0, 1);
	}

	/** No two are alike: 1 for a slim one, up to 1.7 for a wedge. */
	public double width() {
		return 1 + 0.7 * (Math.floorMod((long) Math.floor(startX * 7 + startZ * 13), 100) / 99.0);
	}

	/** Blocks from this ground up to the clouds. */
	public static double height(double ground) {
		return Math.clamp(CLOUDS - ground, 50, HEIGHT + 10);
	}

	/** From the middle to the edge at this share of its height: a rope at the ground that flares out where it meets the clouds. */
	public static double radius(double h) {
		return 4.5 + 24 * Math.pow(h, 1.4) + 26 * Math.pow(h, 4);
	}
}
