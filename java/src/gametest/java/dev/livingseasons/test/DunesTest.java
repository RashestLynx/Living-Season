package dev.livingseasons.test;

import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.Dunes;
import dev.livingseasons.world.SnowPhysics;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;

/** Dunes start in the desert, walk with the wind, bury a house without harming it, and leave the land as it was. */
public class DunesTest {
	private static final SeasonClock EAST = new SeasonClock(0.7, 0, 1, 0, false);

	/** A flat square of desert, this many chunks wide. */
	private static class Desert {
		final ServerLevel level;
		final int x, z, wide, g;
		final List<LevelChunk> chunks = new ArrayList<>();

		Desert(ServerLevel level, int cx, int cz, int chunksWide) {
			this.level = level;
			x = cx << 4;
			z = cz << 4;
			wide = chunksWide * 16;
			for (int i = -2; i < chunksWide + 2; i++) for (int j = -2; j < chunksWide + 2; j++) {
				level.setChunkForced(cx + i, cz + j, true);
				level.getChunk(cx + i, cz + j);
			}
			g = SnowPhysics.ground(level, x, z);
			var source = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
			for (int i = -2; i < chunksWide + 2; i++) for (int j = -2; j < chunksWide + 2; j++) {
				int x0 = x + i * 16, z0 = z + j * 16;
				level.getServer().getCommands().performPrefixedCommand(source, "fillbiome %d %d %d %d %d %d minecraft:desert".formatted(x0, g - 4, z0, x0 + 15, g + 28, z0 + 15));
				for (int a = 0; a < 16; a++) for (int b = 0; b < 16; b++) set(x0 - x + a, -1, z0 - z + b, Blocks.SANDSTONE.defaultBlockState());
				if (i >= 0 && j >= 0 && i < chunksWide && j < chunksWide) chunks.add(level.getChunk(cx + i, cz + j));
			}
		}

		BlockPos at(int dx, int dy, int dz) {
			return new BlockPos(x + dx, g + dy, z + dz);
		}

		void set(int dx, int dy, int dz, BlockState s) {
			level.setBlock(at(dx, dy, dz), s, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}

		int depth(int dx, int dz) {
			return Dunes.depth(level, x + dx, z + dz);
		}

		/** All the sand, in layers, and how far east the middle of it lies. */
		double[] sand() {
			double sum = 0, east = 0, most = 0;
			for (int i = 0; i < wide; i++) for (int j = 0; j < wide; j++) {
				int d = depth(i, j);
				sum += d;
				east += d * i;
				most = Math.max(most, d);
			}
			return new double[]{sum, sum == 0 ? 0 : east / sum, most};
		}

		/** Everything but the dunes. */
		List<BlockState> land() {
			List<BlockState> all = new ArrayList<>();
			for (int i = 0; i < wide; i++) for (int j = 0; j < wide; j++) for (int k = -2; k < 14; k++) all.add(level.getBlockState(at(i, k, j)));
			return all;
		}

		void leave() {
			for (int i = -2; i < wide / 16 + 2; i++) for (int j = -2; j < wide / 16 + 2; j++) level.setChunkForced((x >> 4) + i, (z >> 4) + j, false);
		}
	}

	private static void tell(GameTestHelper helper, String what, String seen, boolean ok) {
		System.out.println("[claim " + (ok ? "ok]   " : "FAIL] ") + what + ": " + seen);
		if (ok) helper.succeed();
		else helper.fail(Component.literal(what + ": " + seen));
	}

	/** Small dunes are faster than big ones, no sand is lost, and the steep side can still be walked up. */
	@GameTest
	public void dunesWalk(GameTestHelper helper) {
		double[] moved = new double[2];
		String seen = "";
		boolean ok = true;
		for (int n = 0; n < 2; n++) {
			Desert d = new Desert(helper.getLevel(), 600 + n * 20, 600, 6);
			int tall = n == 0 ? 24 : 56;
			for (int i = 0; i < d.wide; i++) for (int j = 0; j < d.wide; j++) Dunes.setDepth(d.level, d.x + i, d.z + j, (int) Math.max(0, tall - 3 * Math.hypot(i - 34, j - 48)));
			double[] before = d.sand();
			long began = System.nanoTime();
			Dunes.simulate(d.level, EAST, d.chunks, 12);
			double ms = (System.nanoTime() - began) / 1e6;
			double[] after = d.sand();
			moved[n] = after[1] - before[1];
			int steep = 0;
			for (int i = 1; i < d.wide; i++) for (int j = 0; j < d.wide; j++) if (Math.abs(d.depth(i, j) - d.depth(i - 1, j)) > 5) steep++;
			seen += "%d layers tall: moved %.1f blocks in 12 days, now %.0f tall, sand %.0f to %.0f, %d too steep, %.1f us a look. ".formatted(tall, moved[n], after[2], before[0], after[0], steep, ms * 1000 / (12 * 4 * 256 * 36));
			ok &= moved[n] > 0.5 && after[0] <= before[0] && after[0] > before[0] * 0.8 && steep == 0;
			d.leave();
		}
		tell(helper, "dunes walk", seen, ok && moved[0] > moved[1]);
	}

	/** Sand goes over a house, a cactus and a bush. Then the dunes are turned off, and everything is as it was. */
	@GameTest
	public void dunesHarmNothing(GameTestHelper helper) {
		Desert d = new Desert(helper.getLevel(), 600, 640, 5);
		for (int i = 40; i <= 46; i++) for (int j = 37; j <= 43; j++) for (int k = 0; k < 4; k++)
			d.set(i, k, j, k == 3 || i == 40 || i == 46 || j == 37 || j == 43 ? Blocks.SMOOTH_SANDSTONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
		for (int j = 30; j < 50; j += 4) {
			// Right at the edge of a chunk.
			d.set(31, -1, j, Blocks.SAND.defaultBlockState());
			for (int k = 0; k < 3; k++) d.set(31, k, j, Blocks.CACTUS.defaultBlockState());
			d.set(34, -1, j, Blocks.SAND.defaultBlockState());
			d.set(34, 0, j, Blocks.DEAD_BUSH.defaultBlockState());
		}
		List<BlockState> before = d.land();
		for (int i = 0; i < 37; i++) for (int j = 10; j < 70; j++) Dunes.setDepth(d.level, d.x + i, d.z + j, Math.min(48, 3 * Math.min(i, Math.min(37 - i, Math.min(j - 9, 70 - j)))));
		Dunes.simulate(d.level, EAST, d.chunks, 25);
		int inside = 0, roof = 0, against = 0;
		for (int i = 41; i < 46; i++) for (int j = 38; j < 43; j++) {
			for (int k = 0; k < 3; k++) if (!d.level.getBlockState(d.at(i, k, j)).isAir()) inside++;
			if (d.depth(i, j) > 0) roof++;
		}
		for (int j = 37; j <= 43; j++) against = Math.max(against, d.depth(39, j));
		Dunes.lay(d.level, d.chunks, false);
		List<BlockState> after = d.land();
		int changed = 0;
		for (int i = 0; i < before.size(); i++) if (before.get(i) != after.get(i)) changed++;
		d.leave();
		tell(helper, "dunes harm nothing", "sand in the house " + inside + ", on the roof " + roof + " of 25, against the wall " + against + " layers, blocks changed afterwards " + changed, inside == 0 && against >= 16 && changed == 0);
	}

	/** As the game goes along: dunes come, and go again when they are turned off. */
	@GameTest(maxTicks = 600)
	public void dunesComeAndGo(GameTestHelper helper) {
		int cx = 680;
		// Some of the desert is flat. Look for a place where it is not.
		while (Dunes.first(helper.getLevel(), (cx << 4) + 48, 9648) < 30) cx++;
		Desert d = new Desert(helper.getLevel(), cx, 600, 6);
		Dunes.lay(d.level, d.chunks, false);
		int[] sand = new int[1];
		// Another test has paused the seasons, so nothing here would happen by itself.
		helper.onEachTick(() -> {
			d.chunks.forEach(c -> Dunes.awake(d.level, c));
			Dunes.tick(d.level);
		});
		helper.startSequence().thenWaitUntil(() -> {
			sand[0] = (int) d.sand()[0];
			helper.assertTrue(sand[0] > 500, Component.literal("no dunes"));
		}).thenExecute(() -> dev.livingseasons.SeasonConfig.INSTANCE.dunes = false).thenWaitUntil(() -> helper.assertTrue(d.sand()[0] == 0, Component.literal("dunes stay"))).thenExecute(() -> {
			dev.livingseasons.SeasonConfig.INSTANCE.dunes = true;
			d.leave();
			System.out.println("[claim ok]   dunes come and go: " + sand[0] + " layers came");
		}).thenSucceed();
	}

	/** A desert has dunes from the start, but none near a house. Bare ground with loose sand makes its own. */
	@GameTest
	public void desertsHaveDunes(GameTestHelper helper) {
		Desert d = new Desert(helper.getLevel(), 640, 640, 8);
		for (int k = 0; k < 4; k++) d.set(64, k, 64, Blocks.SMOOTH_SANDSTONE.defaultBlockState());
		long began = System.nanoTime();
		Dunes.lay(d.level, d.chunks, true);
		double ms = (System.nanoTime() - began) / 1e6 / d.chunks.size();
		double[] sand = d.sand();
		int near = 0;
		for (int i = 61; i <= 67; i++) for (int j = 61; j <= 67; j++) near += d.depth(i, j);
		Dunes.lay(d.level, d.chunks, false);
		for (int i = 0; i < d.wide; i++) for (int j = 0; j < d.wide; j++) Dunes.setDepth(d.level, d.x + i, d.z + j, 8 + d.level.random.nextInt(4));
		int most = 0;
		for (int day = 0; day < 30; day += 10) {
			Dunes.simulate(d.level, EAST, d.chunks, 10);
			most = (int) d.sand()[2];
		}
		d.leave();
		tell(helper, "deserts have dunes", "tallest %.0f layers, %.1f on average, %d near a house, %.1f ms a chunk. Flat sand grew to %d layers".formatted(sand[2], sand[0] / d.wide / d.wide, near, ms, most), sand[2] >= 24 && near == 0 && most >= 20);
	}
}
