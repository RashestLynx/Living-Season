package dev.livingseasons.world;

import com.mojang.serialization.Codec;
import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.core.SeasonClock;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The calendar moves while nobody is playing, and in places nobody is near. Every chunk remembers when it was last
 * worked on; one that has fallen behind replays the seasons it missed, nearest to a player first, a little each tick.
 */
public class CatchUp {
	private static final AttachmentType<Double> SEEN = AttachmentRegistry.createPersistent(LivingSeasons.id("seen"), Codec.DOUBLE);
	/** Anything older than this has been undone by later seasons anyway. */
	private static final double REPLAY = 1.5;
	private static final double STEP = 0.1, LATE = 0.05;
	private static final int PASSES = 3;
	/** Land further off than this many chunks is done in one pass of longer steps: it looks the same from there, and is ready far sooner. */
	private static final int CLOSE = 5;
	private static final double FAR_STEP = 0.25;
	/** Time this may take each tick: slowly more while the game keeps up, next to nothing as soon as it falls behind. */
	private static final double LEAST_MS = 1.5, WHOLE_TICK_MS = 34, LATE_MS = 40;
	/** With few processors the game and the picture share them. */
	private static final double MOST_MS = Runtime.getRuntime().availableProcessors() <= 4 ? 12 : 26;
	private static double allowance = LEAST_MS, debt;
	private static long tickBegan;
	/** Ticks to look ahead of somebody who is travelling. */
	private static final int AHEAD = 120;
	private static final Map<UUID, Trip> TRIPS = new HashMap<>();

	/** Where somebody was at the last look, and how many blocks they go each tick. */
	private record Trip(double x, double z, double vx, double vz) {
	}

	private static final Set<LevelChunk> QUEUE = new LinkedHashSet<>();
	private static LevelChunk chunk;
	private static double at, until;
	private static int column, passes;
	private static double stride;
	private static boolean storm, running;
	/** Land from before an update that added the ice: it gets that first, and the rest of it is left alone. */
	private static boolean ice;

	public static void init() {
	}

	/** The start of every server tick. */
	public static void tickStarts() {
		long t = System.nanoTime();
		// The game makes up for late ticks by hurrying through the next ones. Until it has, it needs all the time there is.
		if (tickBegan != 0) debt = Math.clamp(debt * 0.99 + (t - tickBegan) / 1e6 - 50, 0, 2000);
		if (debt < LATE_MS) allowance = Math.min(MOST_MS, allowance + 0.3);
		else allowance = Math.max(LEAST_MS, allowance * 0.6);
		tickBegan = t;
	}

	public static void clear() {
		QUEUE.clear();
		TRIPS.clear();
		allowance = LEAST_MS;
		chunk = null;
	}

	/** True while missed time is being replayed: no particles, no wrecked roofs. */
	static boolean running() {
		return running;
	}

	/** True for land in the distance, where nobody can tell whether the wind has moved the snow about. */
	static boolean rough() {
		return running && passes == 1;
	}

	/** Meltwater from this long ago has drained away. */
	static boolean longAgo() {
		return running && SeasonEngine.total() - at > 0.4;
	}

	/** Called for every ticking chunk. True if it has to catch up before normal work goes on. */
	static boolean behind(LevelChunk c) {
		Double seen = c.getAttached(SEEN);
		double total = SeasonEngine.total();
		if (seen == null || total - seen > LATE || seen < SeasonEngine.since()) {
			QUEUE.add(c);
			return true;
		}
		if (total - seen > LATE / 5) c.setAttached(SEEN, total);
		return false;
	}

	/** Land in the distance is brought up to date once it is this far behind, in seasons. */
	private static final double FAR_LATE = 0.08;

	private static final int LOOK = 5;

	/**
	 * The game only ticks land close to a player, but shows much more. Everything a player can see is looked over
	 * four times a second, so that the distance has the same season.
	 */
	static void lookFar(ServerLevel level) {
		double total = SeasonEngine.total();
		for (ServerPlayer p : level.players()) {
			if ((level.getGameTime() + p.getId()) % LOOK != 0) continue;
			follow(p);
			p.getChunkTrackingView().forEach(pos -> {
				if (!near(p, pos.x, pos.z)) return;
				LevelChunk c = level.getChunkSource().getChunkNow(pos.x, pos.z);
				if (c == null) return;
				Double seen = c.getAttached(SEEN);
				if ((seen == null || total - seen > FAR_LATE || seen < SeasonEngine.since()) && surrounded(level, pos.x, pos.z)) QUEUE.add(c);
			});
		}
	}

	private static void follow(ServerPlayer p) {
		Trip old = TRIPS.get(p.getUUID());
		double vx = 0, vz = 0;
		// Anything faster was a teleport.
		if (old != null && Math.hypot(p.getX() - old.x, p.getZ() - old.z) < 8 * LOOK) {
			vx = old.vx * 0.5 + (p.getX() - old.x) / LOOK * 0.5;
			vz = old.vz * 0.5 + (p.getZ() - old.z) / LOOK * 0.5;
		}
		TRIPS.put(p.getUUID(), new Trip(p.getX(), p.getZ(), vx, vz));
	}

	/** How soon a chunk is wanted, in chunks: its distance from the path somebody is about to travel. */
	private static double wanted(ServerPlayer p, double cx, double cz) {
		double dx = cx + 0.5 - p.getX() / 16, dz = cz + 0.5 - p.getZ() / 16;
		Trip t = TRIPS.get(p.getUUID());
		if (t == null) return Math.hypot(dx, dz);
		double ax = t.vx * AHEAD / 16, az = t.vz * AHEAD / 16, far = Math.hypot(ax, az);
		if (far < 1) return Math.hypot(dx, dz);
		double most = Math.min(1, SeasonConfig.INSTANCE.seasonDistance / far);
		ax *= most;
		az *= most;
		double along = Math.clamp((dx * ax + dz * az) / (ax * ax + az * az), 0, 1);
		// What lies further along the way can wait a little, and what lies behind can wait longest.
		double back = Math.max(0, -(dx * ax + dz * az) / Math.hypot(ax, az));
		return Math.hypot(dx - ax * along, dz - az * along) + along * 0.3 * Math.hypot(ax, az) + back * 2;
	}

	private static boolean near(ServerPlayer p, int x, int z) {
		int r = SeasonConfig.INSTANCE.seasonDistance;
		return Math.abs(p.chunkPosition().x - x) <= r && Math.abs(p.chunkPosition().z - z) <= r;
	}

	/** Whether somebody is close enough, by the setting, for this land to have seasons. */
	static boolean inReach(ServerLevel level, LevelChunk c) {
		if (level.players().isEmpty()) return true;
		for (ServerPlayer p : level.players()) if (near(p, c.getPos().x, c.getPos().z)) return true;
		return false;
	}

	public static int waiting() {
		return QUEUE.size();
	}

	static void tick(ServerLevel level) {
		if (SeasonEngine.running()) lookFar(level);
		if (QUEUE.isEmpty()) return;
		long began = System.nanoTime();
		double left = WHOLE_TICK_MS - (began - tickBegan) / 1e6;
		long deadline = began + (long) (Math.max(LEAST_MS, Math.min(allowance, left)) * 1e6);
		running = true;
		try {
			while (System.nanoTime() < deadline) {
				if (chunk == null && !next(level)) return;
				step(level);
			}
		} finally {
			running = false;
		}
	}

	/** Snow slides and leaves blow into the next chunk. If that one is not there yet, the whole game would stop to make it. */
	private static boolean surrounded(ServerLevel level, int x, int z) {
		for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
			if (level.getChunkSource().getChunkNow(x + dx, z + dz) == null) return false;
		return true;
	}

	private static boolean loaded(ServerLevel level, LevelChunk c) {
		return SnowPhysics.chunk(level, c.getPos().getMinBlockX(), c.getPos().getMinBlockZ()) == c;
	}

	private static boolean next(ServerLevel level) {
		QUEUE.removeIf(c -> !loaded(level, c) || !inReach(level, c));
		double nearest = Double.MAX_VALUE;
		for (LevelChunk c : QUEUE) {
			double d = Double.MAX_VALUE / 2;
			for (ServerPlayer p : level.players()) d = Math.min(d, wanted(p, c.getPos().x, c.getPos().z));
			if (d < nearest) {
				nearest = d;
				chunk = c;
			}
		}
		if (chunk == null) return false;
		begin(level);
		return true;
	}

	/** Brings one chunk up to date at once, for tests. False if there was nothing to do. */
	public static boolean bring(ServerLevel level, LevelChunk c) {
		if (!behind(c)) return false;
		running = true;
		try {
			while (chunk != null) step(level);
			chunk = c;
			begin(level);
			while (chunk != null) step(level);
		} finally {
			running = false;
		}
		return true;
	}

	private static void begin(ServerLevel level) {
		until = SeasonEngine.total();
		// Never visited: act as if the last year had happened to it, so land first seen in winter is snowy.
		Double seen = chunk.getAttached(SEEN);
		// A new world starts in a green spring: there was no winter before it began.
		at = Math.max(seen == null ? Math.max(0, until - fresh(SeasonClock.current.year())) : seen, until - REPLAY);
		boolean close = false;
		for (ServerPlayer p : level.players()) close |= Math.hypot(p.chunkPosition().x - chunk.getPos().x, p.chunkPosition().z - chunk.getPos().z) <= CLOSE;
		passes = close || level.players().isEmpty() ? PASSES : 1;
		stride = passes == 1 ? FAR_STEP : STEP;
		column = 0;
		storm = level.random.nextInt(3) == 0;
		ice = seen != null && seen < SeasonEngine.since();
	}

	/** New land starts out green, so there is no need to replay a winter that has long since melted. */
	private static double fresh(double year) {
		if (year >= 1.3 && year < 3) return year - 1.2;
		return REPLAY;
	}

	/** One column, at one moment in the past. */
	private static void step(ServerLevel level) {
		if (!loaded(level, chunk) || column % 64 == 0 && !surrounded(level, chunk.getPos().x, chunk.getPos().z)) {
			QUEUE.remove(chunk);
			chunk = null;
			return;
		}
		if (ice) {
			freeze(level, chunk.getPos().getMinBlockX() + (column & 15), chunk.getPos().getMinBlockZ() + (column >> 4));
			if (++column < 256) return;
			column = 0;
			ice = false;
			if (until - at <= LATE) done(level);
			return;
		}
		double length = Math.min(stride, until - at);
		SeasonClock today = SeasonClock.current;
		// yearPerTick of one: far too fast for day and night to matter.
		SeasonClock then = new SeasonClock(SeasonClock.wrap(today.year() - (SeasonEngine.total() - at - length)), 1, today.windX(), today.windZ(), false);
		int x = chunk.getPos().getMinBlockX() + (column * 7 & 15), z = chunk.getPos().getMinBlockZ() + ((column >> 4) * 5 & 15);
		double boost = SeasonEngine.VISITS_PER_SEASON * length / passes;
		// A third of the time there is a storm. With a single pass that is spread evenly, or some chunks would get no snow at all.
		if (passes == 1) SeasonEngine.visit(level, then, chunk, x, z, boost, boost / 3, true);
		else SeasonEngine.visit(level, then, chunk, x, z, boost, boost, storm);
		if (++column % 256 == 0) storm = level.random.nextInt(3) == 0;
		if (column < 256 * passes) return;
		column = 0;
		at += length;
		if (until - at > 1e-9) return;
		done(level);
	}

	private static void done(ServerLevel level) {
		chunk.setAttached(SEEN, until);
		Dunes.begin(level, chunk);
		QUEUE.remove(chunk);
		chunk = null;
	}

	private static void freeze(ServerLevel level, int x, int z) {
		int g = SnowPhysics.ground(level, x, z);
		if (g == SnowPhysics.NONE) return;
		BlockPos p = new BlockPos(x, g, z);
		Biome biome = level.getBiome(p).value();
		if (Seasonal.is(biome)) Glacier.visit(level, SeasonClock.current, chunk, x, z, Glacier.THICKEST, biome.coldEnoughToSnow(p, level.getSeaLevel()));
	}
}
