package dev.livingseasons.world;

import com.mojang.serialization.Codec;
import dev.livingseasons.LivingSeasons;
import dev.livingseasons.core.SeasonClock;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.LinkedHashSet;
import java.util.Set;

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
	private static final long BUDGET_NS = 18_000_000;

	private static final Set<LevelChunk> QUEUE = new LinkedHashSet<>();
	private static LevelChunk chunk;
	private static double at, until;
	private static int column;
	private static boolean storm, running;

	public static void init() {
	}

	public static void clear() {
		QUEUE.clear();
		chunk = null;
	}

	/** True while missed time is being replayed: no particles, no wrecked roofs. */
	static boolean running() {
		return running;
	}

	/** Meltwater from this long ago has drained away. */
	static boolean longAgo() {
		return running && SeasonEngine.total() - at > 0.4;
	}

	/** Called for every ticking chunk. True if it has to catch up before normal work goes on. */
	static boolean behind(LevelChunk c) {
		Double seen = c.getAttached(SEEN);
		double total = SeasonEngine.total();
		if (seen == null || total - seen > LATE) {
			QUEUE.add(c);
			return true;
		}
		if (total - seen > LATE / 5) c.setAttached(SEEN, total);
		return false;
	}

	public static int waiting() {
		return QUEUE.size();
	}

	static void tick(ServerLevel level) {
		if (QUEUE.isEmpty()) return;
		long deadline = System.nanoTime() + BUDGET_NS;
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

	private static boolean loaded(ServerLevel level, LevelChunk c) {
		return SnowPhysics.chunk(level, c.getPos().getMinBlockX(), c.getPos().getMinBlockZ()) == c;
	}

	private static boolean next(ServerLevel level) {
		QUEUE.removeIf(c -> !loaded(level, c));
		double nearest = Double.MAX_VALUE;
		for (LevelChunk c : QUEUE) {
			double d = Double.MAX_VALUE / 2;
			for (ServerPlayer p : level.players()) d = Math.min(d, Math.hypot(p.chunkPosition().x - c.getPos().x, p.chunkPosition().z - c.getPos().z));
			if (d < nearest) {
				nearest = d;
				chunk = c;
			}
		}
		if (chunk == null) return false;
		until = SeasonEngine.total();
		// Never visited: act as if the last year had happened to it, so land first seen in winter is snowy.
		Double seen = chunk.getAttached(SEEN);
		at = Math.max(seen == null ? until - REPLAY : seen, until - REPLAY);
		column = 0;
		storm = level.random.nextInt(3) == 0;
		return true;
	}

	/** One column, at one moment in the past. */
	private static void step(ServerLevel level) {
		if (!loaded(level, chunk)) {
			QUEUE.remove(chunk);
			chunk = null;
			return;
		}
		double length = Math.min(STEP, until - at);
		SeasonClock today = SeasonClock.current;
		// yearPerTick of one: far too fast for day and night to matter.
		SeasonClock then = new SeasonClock(SeasonClock.wrap(today.year() - (SeasonEngine.total() - at - length)), 1, today.windX(), today.windZ(), false);
		int x = chunk.getPos().getMinBlockX() + (column * 7 & 15), z = chunk.getPos().getMinBlockZ() + ((column >> 4) * 5 & 15);
		double boost = SeasonEngine.VISITS_PER_SEASON * length / PASSES;
		SeasonEngine.visit(level, then, chunk, x, z, boost, boost, storm);
		if (++column % 256 == 0) storm = level.random.nextInt(3) == 0;
		if (column < 256 * PASSES) return;
		column = 0;
		at += length;
		if (until - at > 1e-9) return;
		chunk.setAttached(SEEN, until);
		QUEUE.remove(chunk);
		chunk = null;
	}
}
