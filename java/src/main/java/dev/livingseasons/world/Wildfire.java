package dev.livingseasons.world;

import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.BurnedGroundBlock;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.block.WildfireBlock;
import dev.livingseasons.core.SeasonClock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Fire that runs through dry grass, fastest with the wind, takes nearly everything with it, and stops at water. */
public class Wildfire {
	private static final int WAVES = 6;
	/** Trees that are alight, until they are gone. */
	private static final Set<BlockPos> BURNING = new HashSet<>();

	public static void clear() {
		BURNING.clear();
	}

	/** Starts a fire if the grass is dry enough. Returns true if anything caught. */
	public static boolean ignite(ServerLevel level, int x, int z, int radius) {
		if (!SeasonConfig.INSTANCE.wildfires || !level.canSpreadFireAround(new BlockPos(x, level.getSeaLevel(), z))) return false;
		boolean any = false;
		for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++)
			if (dx * dx + dz * dz <= radius * radius + 1) any |= catchFire(level, x + dx, SnowPhysics.ground(level, x + dx, z + dz), z + dz, true);
		return any;
	}

	private static boolean dry(ServerLevel level, BlockPos soil) {
		return SeasonClock.current.drought() > 0.25 && Seasonal.is(level.getBiome(soil).value()) && !level.isRainingAt(soil.above());
	}

	/** Water, or grass kept damp by water right beside it. */
	private static boolean damp(ServerLevel level, BlockPos air) {
		for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 0; dy++)
			if (level.getFluidState(air.offset(dx, dy, dz)).is(FluidTags.WATER)) return true;
		return false;
	}

	/** Surface under trees too: finds the grass at about height near. */
	private static BlockPos surface(ServerLevel level, int x, int near, int z) {
		if (!level.hasChunkAt(new BlockPos(x, near, z))) return null;
		for (int y = near + 2; y >= near - 3; y--) {
			BlockPos p = new BlockPos(x, y, z);
			if (!level.getBlockState(p).blocksMotion() && level.getBlockState(p.below()).blocksMotion()) return p;
		}
		return null;
	}

	private static boolean fuel(BlockState soil) {
		return soil.is(Blocks.GRASS_BLOCK) || soil.is(Blocks.PODZOL);
	}

	private static boolean catchFire(ServerLevel level, int x, int near, int z, boolean first) {
		if (near == SnowPhysics.NONE) return false;
		BlockPos p = surface(level, x, near, z);
		if (p == null) return false;
		BlockState soil = level.getBlockState(p.below()), above = level.getBlockState(p);
		if (!fuel(soil) && !above.is(ModBlocks.LEAF_PILE)) return false;
		if (!(above.isAir() || above.canBeReplaced() || above.getBlock() instanceof VegetationBlock) || above.is(ModBlocks.WILDFIRE) || !above.getFluidState().isEmpty()) return false;
		if (!dry(level, p.below())) return false;
		if (damp(level, p)) {
			if (!first && level.random.nextInt(3) == 0) {
				level.sendParticles(ParticleTypes.POOF, x + 0.5, p.getY() + 0.4, z + 0.5, 4, 0.3, 0.3, 0.3, 0.03);
				if (level.random.nextInt(6) == 0) level.playSound(null, p, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 1);
			}
			return false;
		}
		if (above.getBlock() instanceof DoublePlantBlock) level.removeBlock(p.above(), false);
		level.setBlock(p, ModBlocks.WILDFIRE.defaultBlockState(), Block.UPDATE_ALL);
		return true;
	}

	/** One step in the life of a burning block. */
	public static void burn(ServerLevel level, BlockPos pos, int age) {
		SeasonClock clock = SeasonClock.current;
		double drought = clock.drought();
		if (level.isRainingAt(pos)) age = 3;
		else for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
			if (dx == 0 && dz == 0) continue;
			double len = Math.sqrt(dx * dx + dz * dz);
			double downwind = (dx * clock.windX() + dz * clock.windZ()) / len;
			if (level.random.nextDouble() < Math.max(0.24 + 0.36 * drought + 0.42 * downwind, 0.22 * drought) / len) catchFire(level, pos.getX() + dx, pos.getY(), pos.getZ() + dz, false);
		}
		// Low branches over a fire catch before the trunk does.
		if (age == 0) for (int y = 1; y <= 12; y++) {
			BlockPos up = pos.above(y);
			BlockState s = level.getBlockState(up);
			if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT) && level.random.nextInt(3) == 0) kindle(level, up);
		}
		if (age < 2) {
			level.setBlock(pos, ModBlocks.WILDFIRE.defaultBlockState().setValue(WildfireBlock.AGE, age + 1), Block.UPDATE_CLIENTS);
			level.scheduleTick(pos, ModBlocks.WILDFIRE, 7 + level.random.nextInt(9));
			return;
		}
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		BlockPos soil = pos.below();
		if (fuel(level.getBlockState(soil))) level.setBlock(soil, ModBlocks.BURNED_GROUND.defaultBlockState(), Block.UPDATE_ALL);
		for (Direction d : Direction.values()) {
			if (d == Direction.DOWN) continue;
			BlockPos n = pos.relative(d);
			BlockState s = level.getBlockState(n);
			if (s.is(BlockTags.LOGS) && burnTree(level, n)) continue;
			// Anything wooden someone built is on its own: ordinary fire takes over from here.
			if (s.ignitedByLava() && !(s.getBlock() instanceof LeavesBlock) && s.blocksMotion() && level.getBlockState(pos).isAir()) {
				BlockState fire = BaseFireBlock.getState(level, pos);
				if (fire.canSurvive(level, pos)) level.setBlock(pos, fire, Block.UPDATE_ALL);
			}
		}
		for (int y = 1; y <= 12; y++) {
			BlockPos up = pos.above(y);
			BlockState s = level.getBlockState(up);
			if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT) && !BURNING.contains(up) && level.random.nextInt(3) > 0) consume(level, up);
		}
	}

	/** Sets one leaf alight: a flame in the open air beside it. */
	private static void kindle(ServerLevel level, BlockPos leaf) {
		int first = level.random.nextInt(6);
		for (int i = 0; i < 6; i++) {
			BlockPos p = leaf.relative(Direction.from3DDataValue((first + i) % 6));
			if (!level.getBlockState(p).isAir()) continue;
			level.setBlock(p, BaseFireBlock.getState(level, p), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			return;
		}
	}

	/** Burns one block of a tree away, with any flame that has nothing left to hold on to. */
	private static void consume(ServerLevel level, BlockPos p) {
		if (!level.hasChunkAt(p)) return;
		BlockState s = level.getBlockState(p);
		if (!s.is(BlockTags.LOGS) && !(s.getBlock() instanceof LeavesBlock)) return;
		level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		for (Direction d : Direction.values()) {
			BlockPos n = p.relative(d);
			BlockState flame = level.getBlockState(n);
			if (flame.is(Blocks.FIRE) && !flame.canSurvive(level, n)) level.setBlock(n, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}
		if (level.random.nextInt(7) == 0) level.sendParticles(ParticleTypes.FLAME, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 3, 0.4, 0.4, 0.4, 0.02);
		if (level.random.nextInt(12) == 0) level.sendParticles(ParticleTypes.LARGE_SMOKE, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 3, 0.4, 0.4, 0.4, 0.02);
	}

	/** Takes down one natural tree. Log buildings are left alone: they have no living leaves attached. */
	private static boolean burnTree(ServerLevel level, BlockPos log) {
		if (BURNING.contains(log)) return true;
		Set<BlockPos> tree = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		queue.add(log);
		tree.add(log);
		boolean alive = false;
		while (!queue.isEmpty() && tree.size() < 420) {
			BlockPos p = queue.poll();
			boolean trunk = level.getBlockState(p).is(BlockTags.LOGS);
			for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
				if (tree.contains(q) || Math.abs(q.getX() - log.getX()) > 5 || Math.abs(q.getZ() - log.getZ()) > 5) continue;
				BlockState s = level.getBlockState(q);
				boolean leaf = s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT);
				if (!leaf && !(trunk && s.is(BlockTags.LOGS))) continue;
				alive |= leaf;
				BlockPos at = q.immutable();
				tree.add(at);
				queue.add(at);
			}
		}
		if (!alive) return false;
		// The flames climb first. The leaves burn away over the next few seconds, and the wood goes last.
		BURNING.addAll(tree);
		List<List<BlockPos>> parts = new ArrayList<>();
		for (int i = 0; i <= WAVES; i++) parts.add(new ArrayList<>());
		for (BlockPos p : tree) {
			boolean leaf = level.getBlockState(p).getBlock() instanceof LeavesBlock;
			if (leaf && level.random.nextInt(5) < 3) kindle(level, p);
			parts.get(leaf ? level.random.nextInt(WAVES) : WAVES).add(p);
		}
		for (int i = 0; i <= WAVES; i++) {
			List<BlockPos> part = parts.get(i);
			SeasonEngine.later(30 + i * 12, () -> {
				for (BlockPos p : part) consume(level, p);
				part.forEach(BURNING::remove);
				if (part == parts.get(WAVES)) ash(level, log);
			});
		}
		// Burning branches come down all around and light whatever the fire on the ground missed.
		for (BlockPos p : tree) if (level.random.nextInt(4) == 0) catchFire(level, p.getX(), log.getY(), p.getZ(), true);
		level.playSound(null, log, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 2, 0.6F);
		return true;
	}

	/** The richest ground is where a tree stood: the forest returns there first. */
	private static void ash(ServerLevel level, BlockPos log) {
		for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
			BlockPos s = surface(level, log.getX() + dx, log.getY(), log.getZ() + dz);
			if (s == null) continue;
			BlockState soil = level.getBlockState(s.below());
			if (soil.is(ModBlocks.BURNED_GROUND) || fuel(soil) || soil.is(Blocks.DIRT) && dx == 0 && dz == 0)
				level.setBlock(s.below(), ModBlocks.BURNED_GROUND.defaultBlockState().setValue(BurnedGroundBlock.FERTILE, true), Block.UPDATE_ALL);
		}
	}
}
