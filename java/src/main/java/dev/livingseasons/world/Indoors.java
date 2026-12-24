package dev.livingseasons.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** How big the room around somebody is, so that a blizzard can stay outside it. */
public class Indoors {
	/** Nobody looks further than this across a room. */
	public static final int FAR = 24;
	/** Deep inside: no way out to the weather in any direction. */
	public static final int DEEP = 1000;

	/** How far the roof reaches from here: 0 in the open, {@link #DEEP} when it goes on all around. */
	public static int room(Level level, BlockPos eye) {
		if (!roofed(level, eye.getX(), eye.getY(), eye.getZ())) return 0;
		int most = 1, least = FAR;
		for (int i = 0; i < 8; i++) {
			double a = i * Math.PI / 4, dx = Math.cos(a), dz = Math.sin(a);
			int n = 1;
			while (n < FAR && roofed(level, eye.getX() + (int) Math.round(dx * n), eye.getY(), eye.getZ() + (int) Math.round(dz * n))) n++;
			most = Math.max(most, n);
			least = Math.min(least, n);
		}
		return least == FAR ? DEEP : most;
	}

	/** Trees do not make a roof. */
	private static boolean roofed(Level level, int x, int y, int z) {
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, 0, z);
		for (int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1; top > y; top--) {
			BlockState s = level.getBlockState(p.setY(top));
			if (!s.isAir() && !(s.getBlock() instanceof LeavesBlock) && !s.is(Blocks.SNOW)) return true;
		}
		return false;
	}
}
