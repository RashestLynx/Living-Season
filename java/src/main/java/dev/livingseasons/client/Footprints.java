package dev.livingseasons.client;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Everybody who walks through snow leaves a trail. It is only drawn, never saved. */
public class Footprints {
	/** Ticks a print stays, and how much sooner falling snow fills it. */
	private static final int LASTS = 4800, SNOWFALL = 6, MOST = 1200;
	private static final double RANGE = 40;
	private static final int NONE = -1, BOOT = 0, HOOF = 1, PAW = 2, BIRD = 3;

	private static final class Walker {
		Vec3 last;
		boolean left;
		long seen;

		Walker(Vec3 at) {
			last = at;
		}
	}

	private static final Map<Integer, Walker> WALKERS = new HashMap<>();
	private static final ArrayDeque<Print> PRINTS = new ArrayDeque<>();

	/** How high the snow at this spot reaches, or NaN without any. */
	private static double top(ClientLevel level, double x, double y, double z) {
		BlockPos p = BlockPos.containing(x, y + 0.05, z);
		BlockState s = level.getBlockState(p);
		if (s.getBlock() instanceof SnowLayerBlock) return p.getY() + s.getValue(SnowLayerBlock.LAYERS) / 8.0;
		// A print looks from just below itself, so from inside the block it is on.
		if (s.is(Blocks.SNOW_BLOCK)) return level.getBlockState(p.above()).isAir() ? p.getY() + 1 : Double.NaN;
		return s.isAir() && level.getBlockState(p.below()).is(Blocks.SNOW_BLOCK) ? p.getY() : Double.NaN;
	}

	private static int kind(LivingEntity who) {
		EntityType<?> type = who.getType();
		if (type == EntityType.CHICKEN || type == EntityType.PARROT) return BIRD;
		if (type == EntityType.POLAR_BEAR || type == EntityType.PANDA || type == EntityType.TURTLE) return PAW;
		if (who instanceof Animal) return who.getBbWidth() / who.getAgeScale() >= 0.85 ? HOOF : PAW;
		// Whatever stands upright has two feet. Spiders and slimes leave nothing.
		return who.getBbHeight() > who.getBbWidth() * 1.5F ? BOOT : NONE;
	}

	public static void tick(ClientLevel level, Vec3 eye) {
		if (!SeasonConfig.INSTANCE.footprints) return;
		long now = level.getGameTime();
		for (Entity e : level.entitiesForRendering()) {
			if (!(e instanceof LivingEntity who) || !who.onGround() || who.isInvisible() || who.isSpectator() || who.distanceToSqr(eye) > RANGE * RANGE) continue;
			Vec3 at = who.position();
			Walker w = WALKERS.computeIfAbsent(who.getId(), id -> new Walker(at));
			w.seen = now;
			double dx = at.x - w.last.x, dz = at.z - w.last.z, gone = Math.sqrt(dx * dx + dz * dz), wide = who.getBbWidth();
			if (gone > 6) w.last = at;
			else if (gone >= 0.35 + wide * 0.5) {
				w.last = at;
				w.left = !w.left;
				double side = (w.left ? 1 : -1) * wide * 0.22, x = at.x + dz / gone * side, z = at.z - dx / gone * side, y = top(level, x, at.y, z);
				if (Double.isNaN(y)) continue;
				int kind = kind(who);
				if (kind != NONE) level.addParticle(LivingSeasons.FOOTPRINT, x, y + 0.015, z, Math.atan2(-dx, dz), kind, Mth.clamp(wide / 0.6, 0.7, 1.8));
			}
		}
		if (now % 100 == 0) WALKERS.values().removeIf(w -> now - w.seen > 200);
	}

	public static class Print extends SingleQuadParticle {
		private final FacingCameraMode flat;
		private int left = LASTS;

		Print(ClientLevel level, double x, double y, double z, double yaw, int kind, double size, SpriteSet sprites) {
			super(level, x, y, z, sprites.get(kind, 3));
			quadSize = (float) (0.22 * size);
			lifetime = Integer.MAX_VALUE;
			hasPhysics = false;
			xo = x;
			yo = y;
			zo = z;
			float turn = (float) (Math.PI - yaw);
			flat = (rotation, camera, partial) -> rotation.rotationY(turn).rotateX(-Mth.HALF_PI);
			PRINTS.addLast(this);
			if (PRINTS.size() > MOST) PRINTS.removeFirst().remove();
		}

		@Override
		public void tick() {
			left -= Ambience.snowing ? SNOWFALL : 1;
			// Gone with the snow it is in, or under the snow that fell on it.
			boolean gone = left <= 0 || age++ % 10 == 0 && !(Math.abs(top(level, x, y - 0.1, z) + 0.015 - y) < 0.01);
			if (gone) {
				PRINTS.remove(this);
				remove();
			} else setAlpha(Math.min(1, left / 600F));
		}

		@Override
		public FacingCameraMode getFacingCameraMode() {
			return flat;
		}

		@Override
		protected Layer getLayer() {
			return Layer.TRANSLUCENT;
		}

		static ParticleProvider<SimpleParticleType> provider(SpriteSet sprites) {
			return (type, level, x, y, z, yaw, kind, size, random) -> new Print(level, x, y, z, yaw, (int) kind, size, sprites);
		}
	}
}
