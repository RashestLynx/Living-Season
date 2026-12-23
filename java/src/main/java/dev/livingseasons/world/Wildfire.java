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
import java.util.HashSet;
import java.util.Set;

/** Fire that runs through dry grass with the wind, takes trees with it, and stops at water. */
public class Wildfire {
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

	private static boolean catchFire(ServerLevel level, int x, int near, int z, boolean first) {
		if (near == SnowPhysics.NONE) return false;
		BlockPos p = surface(level, x, near, z);
		if (p == null) return false;
		BlockState soil = level.getBlockState(p.below()), above = level.getBlockState(p);
		if (!soil.is(Blocks.GRASS_BLOCK) && !above.is(ModBlocks.LEAF_PILE)) return false;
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
		if (level.isRainingAt(pos)) age = 3;
		else for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
			if (dx == 0 && dz == 0) continue;
			double len = Math.sqrt(dx * dx + dz * dz);
			double downwind = (dx * clock.windX() + dz * clock.windZ()) / len;
			if (level.random.nextDouble() < (0.24 + 0.42 * downwind) / len) catchFire(level, pos.getX() + dx, pos.getY(), pos.getZ() + dz, false);
		}
		if (age < 2) {
			level.setBlock(pos, ModBlocks.WILDFIRE.defaultBlockState().setValue(WildfireBlock.AGE, age + 1), Block.UPDATE_CLIENTS);
			level.scheduleTick(pos, ModBlocks.WILDFIRE, 7 + level.random.nextInt(9));
			return;
		}
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		BlockPos soil = pos.below();
		if (level.getBlockState(soil).is(Blocks.GRASS_BLOCK)) level.setBlock(soil, ModBlocks.BURNED_GROUND.defaultBlockState(), Block.UPDATE_ALL);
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
		for (int y = 1; y <= 9; y++) {
			BlockPos up = pos.above(y);
			BlockState s = level.getBlockState(up);
			if (s.getBlock() instanceof LeavesBlock && !s.getValue(LeavesBlock.PERSISTENT) && level.random.nextInt(3) > 0) level.setBlock(up, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}
	}

	/** Takes down one natural tree. Log buildings are left alone: they have no living leaves attached. */
	private static boolean burnTree(ServerLevel level, BlockPos log) {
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
		for (BlockPos p : tree) {
			level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			if (level.random.nextInt(7) == 0) level.sendParticles(ParticleTypes.FLAME, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 3, 0.4, 0.4, 0.4, 0.02);
			if (level.random.nextInt(12) == 0) level.sendParticles(ParticleTypes.LARGE_SMOKE, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 3, 0.4, 0.4, 0.4, 0.02);
		}
		for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
			BlockPos s = surface(level, log.getX() + dx, log.getY(), log.getZ() + dz);
			if (s == null) continue;
			BlockState soil = level.getBlockState(s.below());
			if (soil.is(ModBlocks.BURNED_GROUND) || soil.is(Blocks.GRASS_BLOCK) || soil.is(Blocks.DIRT) && dx == 0 && dz == 0)
				level.setBlock(s.below(), ModBlocks.BURNED_GROUND.defaultBlockState().setValue(BurnedGroundBlock.FERTILE, true), Block.UPDATE_ALL);
		}
		level.playSound(null, log, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 2, 0.6F);
		return true;
	}
}
