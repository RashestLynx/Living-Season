package dev.livingseasons.world;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.core.Tornado;
import dev.livingseasons.net.TornadoPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** What a tornado does where it passes: throws about whatever is out in the open and tears up the land, as Scour says. It never breaks a building. */
public class Twister {
	private static final int LIFT = 24;

	/** True if one formed. */
	static boolean form(ServerLevel level, int category) {
		List<double[]> people = level.players().stream().map(p -> new double[]{p.getX(), p.getZ()}).toList();
		Tornado t = Tornado.form(people, category, level.random);
		if (t == null) return false;
		Tornado.current = t;
		Scour.clear();
		tell(level);
		LivingSeasons.LOG.info("A category {} tornado forms near {}, {}", category, (int) t.x(), (int) t.z());
		return true;
	}

	static void clear() {
		Tornado.current = null;
		Scour.clear();
	}

	/** For tests: as if no tornado had been here. */
	public static void forget() {
		Scour.clear();
	}

	private static void tell(ServerLevel level) {
		TornadoPayload payload = TornadoPayload.of(Tornado.current);
		for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) ServerPlayNetworking.send(p, payload);
	}

	/** storm: the thunderstorm it hangs from is still there. */
	static void tick(ServerLevel level, boolean storm) {
		Tornado t = Tornado.current;
		if (t == null) return;
		t = t.older();
		if (!storm) t = t.dying();
		// It passes too far away for the land there to be awake, so keep the little it touches awake.
		if (t.age() % 100 == 1) level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, new ChunkPos((int) Math.floor(t.x()) >> 4, (int) Math.floor(t.z()) >> 4), 3);
		if (t.age() % 20 == 5) t = t.above(water(level, t.x(), t.z()));
		Tornado.current = t.over() ? null : t;
		if (t.over() || t.age() % 40 == 0) tell(level);
		if (!t.over() && t.strength() > 0.85) rage(level, t);
	}

	/** Whether most of the ground at its foot is open water. A puddle or a brook is not enough. */
	public static boolean water(ServerLevel level, double x, double z) {
		int wet = 0;
		for (int[] d : new int[][]{{0, 0}, {5, 0}, {-5, 0}, {0, 5}, {0, -5}}) if (waterAt(level, (int) Math.floor(x) + d[0], (int) Math.floor(z) + d[1])) wet++;
		return wet >= 3;
	}

	private static boolean waterAt(ServerLevel level, int x, int z) {
		LevelChunk chunk = SnowPhysics.chunk(level, x, z);
		if (chunk != null) {
			// It draws the top layers of the water up, so look a little below too.
			BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15), z);
			return chunk.getFluidState(p).is(FluidTags.WATER);
		}
		// Not loaded yet, but the map of the world still tells where the seas and rivers are.
		var biome = level.getUncachedNoiseBiome(x >> 2, level.getSeaLevel() >> 2, z >> 2);
		return biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER);
	}

	/** Tearing up land beside a chunk that is still loading would make the whole game wait for it. */
	private static boolean landIsThere(ServerLevel level, int x, int z) {
		for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) if (SnowPhysics.chunk(level, x + dx * 16, z + dz * 16) == null) return false;
		return true;
	}

	public static void rage(ServerLevel level, Tornado t) {
		int x = (int) Math.floor(t.x()), z = (int) Math.floor(t.z());
		if (SnowPhysics.chunk(level, x, z) == null) return;
		if (landIsThere(level, x, z)) Scour.tick(level, t);
		double reach = t.reach(), force = t.force();
		double g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		for (Entity e : level.getEntities((Entity) null, new AABB(t.x() - reach, g - 6, t.z() - reach, t.x() + reach, g + LIFT + 10, t.z() + reach), e -> (e instanceof LivingEntity || e instanceof ItemEntity) && !e.isPassenger())) {
			if (e instanceof ServerPlayer p && (p.isCreative() || p.isSpectator())) continue;
			double dx = e.getX() - t.x(), dz = e.getZ() - t.z(), r = Math.max(0.5, Math.hypot(dx, dz));
			// A roof is shelter.
			if (r > reach || level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, e.getBlockX(), e.getBlockZ()) > e.getY() + e.getBbHeight() + 0.5) continue;
			double pull = (1 - r / (reach + 2)) * force, in = e.getY() - g > LIFT ? -0.12 : 0.05;
			dx /= r;
			dz /= r;
			Vec3 v = e.getDeltaMovement();
			e.setDeltaMovement(cap(v.x + (-dz * 0.12 - dx * in) * pull), Math.min(0.5, v.y + (e.getY() - g > LIFT ? 0 : 0.14 * pull)), cap(v.z + (dx * 0.12 - dz * in) * pull));
			e.hurtMarked = true;
			// Farm animals and villagers come down softly.
			if (e instanceof LivingEntity alive && !(e instanceof Enemy) && !(e instanceof ServerPlayer)) alive.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 300, 0, false, false));
		}
	}

	private static double cap(double v) {
		return Math.clamp(v, -0.9, 0.9);
	}

	/** Lightning in the distance. It is only for show: no fire, and nobody is hurt. */
	static void flashes(ServerLevel level) {
		for (ServerPlayer p : level.players()) {
			if (level.random.nextInt(130) != 0) continue;
			double a = level.random.nextDouble() * Math.PI * 2, r = 50 + level.random.nextDouble() * 70;
			SeasonEngine.strike(level, p.getBlockX() + (int) (Math.cos(a) * r), p.getBlockZ() + (int) (Math.sin(a) * r), true);
		}
	}

	/** "150 blocks to the north-west", or null when there is none. */
	public static String where(BlockPos from) {
		Tornado t = Tornado.current;
		if (t == null) return null;
		double dx = t.x() - from.getX(), dz = t.z() - from.getZ();
		return "%d blocks to the %s".formatted(Math.round(Math.hypot(dx, dz)), SeasonEngine.COMPASS[(int) Math.round(Math.toDegrees(Math.atan2(dz, dx)) / 45 + 8) % 8]);
	}
}
