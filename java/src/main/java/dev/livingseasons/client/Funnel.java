package dev.livingseasons.client;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.core.Tornado;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The tornado as seen from here: a stack of rings of streaked cloud that overlap into one smooth funnel, each turning.
 * Beyond the edge of the visible world it is drawn nearer and smaller by the same amount, which looks just the same,
 * so it can be made out on the horizon whatever the render distance. Over water it is a waterspout: slimmer, paler,
 * and with a ring of white spray at its foot where the dust would be.
 */
public abstract class Funnel extends SingleQuadParticle {
	/** The dust cloud thrown up at the foot, and the low dark cloud it all hangs from. */
	private static final int DUST = 9, WALL = 7;
	/** Heights of the rings of the funnel itself, closer together where it is thin. */
	private static final double[] HEIGHTS = heights();
	private static final Ring[] SHOWN = new Ring[DUST + HEIGHTS.length + WALL];
	private static ClientLevel shownIn;
	private static int ticks;
	private static double ground = 63;

	private static double[] heights() {
		List<Double> all = new ArrayList<>();
		for (double h = 0; h < 1; h += Tornado.radius(h) * 0.07 / Tornado.HEIGHT) all.add(h);
		return all.stream().mapToDouble(d -> d).toArray();
	}

	static void show(Minecraft mc, ClientLevel level) {
		Tornado t = Tornado.current;
		if (t == null || level.dimension() != Level.OVERWORLD) return;
		int x = Mth.floor(t.x()), z = Mth.floor(t.z());
		boolean fresh = t.age() < 10;
		if (fresh) ground = 63;
		if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null) {
			double step = fresh ? 400 : 0.2;
			ground += Math.clamp(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - ground, -step, step);
		}
		Vec3 eye = mc.gameRenderer.getMainCamera().position();
		var random = level.random;
		if (shownIn != level) java.util.Arrays.fill(SHOWN, null);
		shownIn = level;
		ticks++;
		for (int i = 0; i < SHOWN.length; i++)
			// The game may throw particles away without telling them, so go by whether they still move.
			if ((SHOWN[i] == null || !SHOWN[i].isAlive() || ticks - SHOWN[i].seen > 3) && mc.particleEngine.createParticle(LivingSeasons.FUNNEL, eye.x, eye.y, eye.z, i, 0, 0) instanceof Ring ring) SHOWN[i] = ring;
		// The stronger it is, the more it throws up. Over water that is spray.
		for (int i = 0; i < 1 + t.category() / 2 + (int) (t.wet() * (1 + t.category())); i++) level.addParticle(LivingSeasons.DEBRIS, true, true, eye.x, eye.y, eye.z, random.nextDouble() * 0.3, random.nextDouble() * Math.PI * 2, 0);
		double far = Math.hypot(t.x() - eye.x, t.z() - eye.z);
		if (level.getGameTime() % 50 == 0) {
			// A low rumble from that way, just loud enough to turn your head.
			float loud = (float) (t.strength() * Math.clamp(1.2 - far / 260, 0.12, 1));
			level.playLocalSound(eye.x + (t.x() - eye.x) / far * 8, eye.y, eye.z + (t.z() - eye.z) / far * 8, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, loud, 0.5F, false);
		}
	}

	private Funnel(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
		super(level, x, y, z, sprites.first());
		hasPhysics = false;
		alpha = 0;
	}

	@Override
	public void tick() {
		xo = x;
		yo = y;
		zo = z;
		age++;
		Tornado t = Tornado.current;
		if (t == null || age >= lifetime) remove();
		else place(t);
	}

	abstract void place(Tornado t);

	/**
	 * Puts it this far from the middle of the funnel at height h, seen from here at the right size. The layer sets which of
	 * two overlapping rings lies in front: whichever is nearer along the line of sight hides the one behind it completely.
	 */
	void put(Tornado t, double h, double aside, double dz, double size, int layer) {
		Minecraft mc = Minecraft.getInstance();
		var camera = mc.gameRenderer.getMainCamera();
		Vec3 eye = camera.position();
		double time = t.age() * 0.012, up = Math.clamp(h, 0, 1);
		// The funnel bends and sways, more so towards the top.
		double px = t.x() + aside + Math.sin(up * 3.5 + time) * 11 * up, pz = t.z() + dz + Math.cos(up * 2.8 + time * 0.8) * 11 * up, py = ground + h * Tornado.height(ground);
		double far = Math.max(1, Math.hypot(t.x() - eye.x, t.z() - eye.z)), k = Math.min(1, mc.options.getEffectiveRenderDistance() * 16 * 0.75 / far);
		if (layer >= 0) {
			var to = camera.forwardVector();
			double depth = (px - eye.x) * to.x() + (py - eye.y) * to.y() + (pz - eye.z) * to.z();
			if (depth > far * 0.3) k = Math.clamp((far * k - layer * 0.02) / depth, k * 0.4, k * 2.5);
		}
		setPos(eye.x + (px - eye.x) * k, eye.y + (py - eye.y) * k, eye.z + (pz - eye.z) * k);
		quadSize = (float) (size * k);
	}

	/** 1 by day, 0 at night. */
	double day() {
		return Math.clamp(0.5 + 2.2 * Math.sin(level.getDayTime() % 24000 / 12000.0 * Math.PI), 0, 1);
	}

	/** Far land may not be loaded, so the light there is unknown. The colour already takes care of night. */
	@Override
	protected int getLightColor(float partial) {
		return 0xF000F0;
	}

	@Override
	protected Layer getLayer() {
		return Layer.TRANSLUCENT;
	}

	/** One ring, there for as long as the tornado is. */
	static class Ring extends Funnel {
		private static final int FRAMES = 64;
		private final SpriteSet sprites;
		private final int number;
		private int seen;

		Ring(ClientLevel level, double x, double y, double z, int number, SpriteSet sprites) {
			super(level, x, y, z, sprites);
			this.number = number;
			this.sprites = sprites;
			lifetime = Integer.MAX_VALUE;
			seen = ticks;
		}

		@Override
		void place(Tornado t) {
			if (SHOWN[number] != this && SHOWN[number] != null) {
				remove();
				return;
			}
			seen = ticks;
			int i = number - DUST;
			double climb = t.age() * 0.09, down = t.strength(), day = day(), wide = t.width(), wet = t.wet();
			// Lumps that travel up the funnel, so its outline is never still.
			double lump = Math.sin(number * 0.19 - climb) * 0.6 + Math.sin(number * 0.43 - climb * 1.7 + 2) * 0.4;
			// Each ring is a step further round than the one below, so the streaks wind up the funnel, but never evenly.
			double turn = t.age() * 1.5 + number + 3.5 * Math.sin(number * 0.11 + 1) + 2.5 * Math.sin(number * 0.27 - climb * 0.4);
			float alpha, light, sky = (float) Mth.lerp(day, 0.012, 0.2);
			if (i < 0) {
				// Dust: a bowl that is widest a little above the ground.
				double up = (double) number / DUST;
				put(t, (1 + up * Mth.lerp(wet, 17, 11)) / Tornado.height(ground), 0, 0, (9 + 17 * Math.sin(Math.PI * (0.2 + 0.7 * up))) * Math.sqrt(wide) * (1 + 0.16 * Math.sin(number * 1.7 - climb * 1.3)), number);
				alpha = (float) (Mth.lerp(wet, 0.36, 0.5) * (1 - up * 0.68) * Math.clamp((down - 0.75) * 4, 0, 1));
				light = (float) Mth.lerp(day, 0.05, 0.33);
				float spray = (float) Mth.lerp(day, 0.12, 1), w = (float) wet;
				setColor(Mth.lerp(w, light * 1.08F, spray * 0.9F), Mth.lerp(w, light * 0.98F, spray * 0.97F), Mth.lerp(w, light * 0.82F, spray));
			} else if (i >= HEIGHTS.length) {
				// The cloud it hangs from, darker than the sky around it and wider the higher up.
				int n = i - HEIGHTS.length;
				put(t, 0.87 + n * 0.022, 0, 0, (46 + n * 8) * Math.sqrt(wide) * (1 + 0.06 * lump), number);
				turn = turn * 0.35 + n * 9;
				alpha = (float) (0.5 * Math.clamp(down * 3, 0, 1));
				setColor(sky * 0.92F, sky * 0.95F, sky * 1.08F);
			} else {
				double h = HEIGHTS[i];
				put(t, h, 0, 0, Tornado.radius(h) * wide * (1 - 0.35 * wet * (1 - h)) * (1 + 0.07 * lump), number);
				// It comes down out of the cloud, and is drawn up into it again at the end.
				double shown = Math.clamp((down * 1.25 - (1 - h)) / 0.25, 0, 1);
				alpha = (float) (0.42 * shown);
				light = (float) (Mth.lerp(day, 0.07, 0.5 + 0.1 * wet) * (1 + 0.1 * lump));
				float up = (float) Math.clamp((h - 0.4) / 0.5, 0, 1);
				up = up * up * (3 - 2 * up);
				float blue = (float) wet;
				setColor(Mth.lerp(up, light * (1 - 0.12F * blue), sky), Mth.lerp(up, light * 1.01F, sky * 1.03F), Mth.lerp(up, light * (1.06F + 0.08F * blue), sky * 1.17F));
			}
			setSprite(sprites.get(Math.floorMod((int) turn, FRAMES), FRAMES - 1));
			setAlpha(alpha);
		}

		static ParticleProvider<SimpleParticleType> provider(SpriteSet sprites) {
			return (type, level, x, y, z, number, a, b, random) -> new Ring(level, x, y, z, (int) number, sprites);
		}
	}

	/** Something torn loose, whipped round the foot. */
	static class Debris extends Funnel {
		private final double h, start, wide = (7 + random.nextDouble() * 20) * (Tornado.current == null ? 1 : Math.sqrt(Tornado.current.width())), size = 0.25 + random.nextDouble() * 0.4;

		Debris(ClientLevel level, double x, double y, double z, double h, double start, SpriteSet sprites) {
			super(level, x, y, z, sprites);
			this.h = h;
			this.start = start;
			lifetime = 40 + random.nextInt(40);
			if (Tornado.current != null) place(Tornado.current);
			xo = this.x;
			yo = this.y;
			zo = this.z;
		}

		@Override
		void place(Tornado t) {
			double a = start + age * 0.55 / Math.sqrt(wide);
			put(t, h + age * 0.0006, Math.cos(a) * wide, Math.sin(a) * wide, size * (1 - 0.4 * t.wet()), -1);
			setAlpha((float) (Math.clamp((t.strength() - 0.75) * 4, 0, 1) * Math.sin(Math.PI * (age + 0.5) / (lifetime + 1))));
			float light = (float) Mth.lerp(day(), 0.03, 0.13);
			float spray = (float) Mth.lerp(day(), 0.1, 0.85), w = (float) t.wet();
			setColor(Mth.lerp(w, light * 1.2F, spray * 0.88F), Mth.lerp(w, light, spray * 0.96F), Mth.lerp(w, light * 0.8F, spray));
		}

		static ParticleProvider<SimpleParticleType> provider(SpriteSet sprites) {
			return (type, level, x, y, z, h, start, unused, random) -> new Debris(level, x, y, z, h, start, sprites);
		}
	}
}
