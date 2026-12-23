package dev.livingseasons.world;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * A loaded slope letting go. The release races outward across every connected column that is deep and steep enough,
 * and the snow it frees runs downhill, picking up more, until it loses its speed. Trees anchor the snow around
 * them and break up whatever hits them, so a forested slope never gets going.
 */
public class Avalanche {
	/** A slope this deep (in layers) is ready to go. */
	public static final int LOADED = 8;
	private static final int BED = 2, MAX_COLUMNS = 9000;
	private static final List<Avalanche> ACTIVE = new ArrayList<>();

	/** One column of the map, looked up once. */
	private static class Col {
		final int x, z, ground;
		final boolean tree;
		int depth;
		byte anchored = -1;
		boolean dirty, released;
		final Col[] near = new Col[8];

		Col(int x, int z, int ground, int depth, boolean tree) {
			this.x = x;
			this.z = z;
			this.ground = ground;
			this.depth = depth;
			this.tree = tree;
		}

		boolean open() {
			return ground != SnowPhysics.NONE;
		}

		/** Snow surface height in layers. */
		int top() {
			return ground * 8 + depth;
		}
	}

	private static class Flow {
		int mass, steps;
		float energy, dx, dz;
	}

	/** Straight neighbours first, then diagonals. */
	private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1}, DZ = {0, 0, 1, -1, 1, -1, 1, -1};

	/** Age in ticks of the last one to move, for tests. */
	public static int lastAge;

	private final ServerLevel level;
	private final RandomSource random = RandomSource.createNewThreadLocalInstance();
	private final Long2ObjectOpenHashMap<Col> columns = new Long2ObjectOpenHashMap<>();
	private final ArrayDeque<Col> dirty = new ArrayDeque<>();
	private List<Col> front = new ArrayList<>();
	private Map<Col, Flow> flows = new LinkedHashMap<>();
	private final LinkedHashMap<Col, Integer> resting = new LinkedHashMap<>();
	private int age, releasedCount;

	private Avalanche(ServerLevel level) {
		this.level = level;
	}

	/** Something hit the snow. Returns true if the slope was loaded and let go. */
	public static boolean trigger(ServerLevel level, int x, int z) {
		if (!SeasonConfig.INSTANCE.avalanches) return false;
		Avalanche a = new Avalanche(level);
		for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) a.release(a.col(x + dx, z + dz));
		if (a.releasedCount == 0) return false;
		ACTIVE.add(a);
		level.playSound(null, new BlockPos(x, a.col(x, z).ground, z), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 4, 0.5F);
		return true;
	}

	public static void tickAll() {
		ACTIVE.removeIf(a -> !a.tick());
	}

	public static boolean running() {
		return !ACTIVE.isEmpty();
	}

	public static void clear() {
		ACTIVE.clear();
	}

	private Col col(int x, int z) {
		long key = ChunkPos.asLong(x, z);
		Col c = columns.get(key);
		if (c != null) return c;
		int g = SnowPhysics.ground(level, x, z);
		if (g == SnowPhysics.NONE) c = new Col(x, z, g, 0, false);
		else {
			BlockState s = level.getBlockState(new BlockPos(x, g - 1, z));
			c = new Col(x, z, g, SnowPhysics.depth(level, x, g, z), s.is(BlockTags.LOGS) || s.getBlock() instanceof LeavesBlock);
		}
		columns.put(key, c);
		return c;
	}

	private Col near(Col c, int k) {
		Col n = c.near[k];
		if (n == null) n = c.near[k] = col(c.x + DX[k], c.z + DZ[k]);
		return n;
	}

	private void set(Col c, int layers) {
		c.depth = layers;
		if (c.dirty) return;
		c.dirty = true;
		dirty.add(c);
	}

	/** Within two blocks of a tree. Snow there stays put. */
	private boolean anchored(Col c) {
		if (c.anchored < 0) {
			c.anchored = 0;
			for (int dx = -2; dx <= 2 && c.anchored == 0; dx++) for (int dz = -2; dz <= 2; dz++)
				if (col(c.x + dx, c.z + dz).tree) {
					c.anchored = 1;
					break;
				}
		}
		return c.anchored == 1;
	}

	private boolean steep(Col c) {
		int low = c.ground, high = c.ground;
		for (int k = 0; k < 4; k++) {
			Col n = near(near(c, k), k);
			if (!n.open()) continue;
			low = Math.min(low, n.ground);
			high = Math.max(high, n.ground);
		}
		return high - low >= 2;
	}

	private void release(Col c) {
		if (releasedCount >= MAX_COLUMNS || c.released || !c.open() || c.depth < LOADED || anchored(c) || !steep(c)) return;
		c.released = true;
		releasedCount++;
		front.add(c);
		Flow f = flows.computeIfAbsent(c, k -> new Flow());
		f.mass += c.depth - BED;
		f.energy = Math.max(f.energy, 2);
		set(c, BED);
	}

	private boolean tick() {
		age++;
		// The crack runs outward a block a tick, and the snow it frees moves ten blocks a second.
		List<Col> now = front;
		front = new ArrayList<>();
		for (Col c : now) for (int k = 0; k < 8; k++) release(near(c, k));
		if (age % 2 == 0) move();
		else rest();
		if (age % 5 == 0 && !flows.isEmpty()) sweepEntities();
		long deadline = System.nanoTime() + 12_000_000;
		while (!dirty.isEmpty() && System.nanoTime() < deadline) {
			Col c = dirty.poll();
			c.dirty = false;
			if (c.open()) c.depth = SnowPhysics.setDepth(level, c.x, c.ground, c.z, c.depth);
		}
		lastAge = age;
		return age < 2400 && (!flows.isEmpty() || !resting.isEmpty() || !dirty.isEmpty() || !front.isEmpty());
	}

	private void move() {
		Map<Col, Flow> next = new LinkedHashMap<>(flows.size() * 2);
		int powder = 1 + flows.size() / 90;
		for (var e : flows.entrySet()) {
			Col c = e.getKey();
			Flow f = e.getValue();
			int here = c.top();
			Col best = null;
			int way = 0;
			float bestScore = Float.NEGATIVE_INFINITY, inertia = 1 + f.energy * 0.12F;
			for (int k = 0; k < 8; k++) {
				Col n = near(c, k);
				if (!n.open()) continue;
				float len = k < 4 ? 1 : 1.414F;
				// Deep moving snow rides over whatever is lower than itself, and speed keeps it going straight.
				float fall = (here - n.top()) / 8F;
				if (fall < 0) fall *= -fall * 8 <= f.mass ? 0.25F : 3;
				float score = (fall + (DX[k] * f.dx + DZ[k] * f.dz) * inertia) / len + random.nextFloat() * 0.5F;
				if (score > bestScore) {
					bestScore = score;
					best = n;
					way = k;
				}
			}
			if (best == null) {
				settle(c, f.mass);
				continue;
			}
			float drop = (here - best.top()) / 8F;
			// Climbing costs what falling gave, or snow caught in a pit would bounce in and out of it for ever.
			f.energy = Math.min(12, f.energy + Math.clamp(drop, -2, 2) - 0.45F);
			if (++f.steps > 400) f.energy = 0;
			if (f.energy <= 0) {
				settle(c, f.mass);
				continue;
			}
			if (best.tree || anchored(best)) {
				// Trees stop avalanches.
				int lost = (f.mass + 1) / 2;
				settle(c, lost);
				f.mass -= lost;
				f.energy *= 0.4F;
				if (best.tree || f.mass <= 0) {
					settle(c, f.mass);
					continue;
				}
			} else if (best.ground - c.ground >= 2) {
				// A wall: half of it heaps up in front, the rest goes over the top.
				int lost = f.mass / 2;
				settle(c, lost);
				f.mass -= lost;
				f.energy *= 0.6F;
				if (f.mass <= 0) continue;
			} else if (best.depth > BED + 2 && drop > 0 && f.mass < 60) {
				int picked = Math.min(3, best.depth - BED);
				set(best, best.depth - picked);
				f.mass += picked;
			}
			f.dx = f.dx * 0.6F + DX[way] * 0.4F;
			f.dz = f.dz * 0.6F + DZ[way] * 0.4F;
			Flow into = next.putIfAbsent(best, f);
			if (into != null) {
				float total = into.mass + f.mass;
				into.energy = (into.energy * into.mass + f.energy * f.mass) / total;
				into.dx = (into.dx * into.mass + f.dx * f.mass) / total;
				into.dz = (into.dz * into.mass + f.dz * f.mass) / total;
				into.mass += f.mass;
				into.steps = Math.max(into.steps, f.steps);
			}
			if (random.nextInt(powder) == 0) {
				level.sendParticles(LivingSeasons.SNOW_POWDER, true, false, c.x + 0.5, here / 8.0 + 0.8, c.z + 0.5, 5, 0.9, 0.7, 0.9, 0.08);
				if (random.nextInt(3) == 0) level.sendParticles(ParticleTypes.CLOUD, true, false, c.x + 0.5, here / 8.0 + 1.2, c.z + 0.5, 4, 1, 0.7, 1, 0.05);
			}
		}
		if (age % 8 == 0 && !flows.isEmpty()) {
			Col any = flows.keySet().iterator().next();
			level.playSound(null, new BlockPos(any.x, any.ground, any.z), SoundEvents.SNOW_BREAK, SoundSource.WEATHER, 5, 0.4F);
		}
		flows = next;
	}

	private void settle(Col c, int mass) {
		if (mass > 0) resting.merge(c, mass, Integer::sum);
	}

	/**
	 * Snow coming to rest rolls to the lowest spot nearby, so debris heaps up against walls and over them.
	 * Spread over several ticks: a big slope brings down tens of thousands of layers.
	 */
	private void rest() {
		int budget = 2500;
		while (!resting.isEmpty() && budget > 0) {
			var e = resting.pollFirstEntry();
			Col c = e.getKey();
			int mass = e.getValue(), lump = Math.clamp(mass / 6, 1, 4);
			while (mass > 0 && budget-- > 0) {
				int n = Math.min(lump, mass);
				Col at = c;
				for (int step = 0; step < 24; step++) {
					Col low = at;
					for (int k = 0; k < 4; k++) {
						Col to = near(at, k);
						if (to.open() && to.top() < low.top() - (low == at ? 3 : 0)) low = to;
					}
					if (low == at) break;
					at = low;
				}
				set(at, at.depth + n);
				mass -= n;
			}
			settle(c, mass);
		}
	}

	private void sweepEntities() {
		int x0 = Integer.MAX_VALUE, z0 = x0, x1 = Integer.MIN_VALUE, z1 = x1, y0 = x0, y1 = x1;
		for (Col c : flows.keySet()) {
			x0 = Math.min(x0, c.x);
			x1 = Math.max(x1, c.x);
			z0 = Math.min(z0, c.z);
			z1 = Math.max(z1, c.z);
			y0 = Math.min(y0, c.ground);
			y1 = Math.max(y1, c.ground);
		}
		for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(x0, y0 - 2, z0, x1 + 1, y1 + 8, z1 + 1))) {
			Col c = col(e.getBlockX(), e.getBlockZ());
			Flow f = flows.get(c);
			if (f == null || Math.abs(e.getY() - c.top() / 8.0) > 3) continue;
			e.push(f.dx * 0.9, 0.25, f.dz * 0.9);
			e.hurtMarked = true;
			e.setTicksFrozen(Math.min(e.getTicksRequiredToFreeze(), e.getTicksFrozen() + 40));
			e.hurtServer(level, level.damageSources().flyIntoWall(), 2);
		}
	}
}
