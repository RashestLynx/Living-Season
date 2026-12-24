package dev.livingseasons.test;

import dev.livingseasons.world.SeasonEngine;
import dev.livingseasons.world.SnowPhysics;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Snow that slides over the border of a savanna melts there. Snow somebody put deep inside one stays. */
public class StraySnowTest {
	private static final int X = 8008, Z = 8008;

	@GameTest(maxTicks = 200)
	public void straySnowMelts(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		for (int cx = -4; cx <= 7; cx++) for (int cz = -4; cz <= 4; cz++) {
			level.setChunkForced((X >> 4) + cx, (Z >> 4) + cz, true);
			level.getChunk((X >> 4) + cx, (Z >> 4) + cz);
		}
		int g = SnowPhysics.ground(level, X, Z);
		var commands = level.getServer().getCommands();
		var source = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
		// Savanna from the border at X - 6 out to X + 94.
		for (int x = X - 6; x < X + 94; x += 10)
			commands.performPrefixedCommand(source, "fillbiome %d %d %d %d %d %d minecraft:savanna".formatted(x, g - 4, Z - 45, x + 9, g + 4, Z + 45));
		int far = X + 45;
		helper.startSequence().thenIdle(5).thenExecute(() -> {
			SnowPhysics.setDepth(level, X, g, Z, 12);
			SnowPhysics.setDepth(level, far, g, Z, 12);
			int before = SnowPhysics.depth(level, X, Z), beforeFar = SnowPhysics.depth(level, far, Z);
			boolean savanna = level.getBiome(new BlockPos(X, g, Z)).is(net.minecraft.world.level.biome.Biomes.SAVANNA);
			for (int i = 0; i < 200; i++) {
				SeasonEngine.visit(level, level.getChunk(X >> 4, Z >> 4), X, Z, 1);
				SeasonEngine.visit(level, level.getChunk(far >> 4, Z >> 4), far, Z, 1);
			}
			int after = SnowPhysics.depth(level, X, Z), afterFar = SnowPhysics.depth(level, far, Z);
			for (int cx = -4; cx <= 7; cx++) for (int cz = -4; cz <= 4; cz++) level.setChunkForced((X >> 4) + cx, (Z >> 4) + cz, false);
			boolean ok = savanna && before == 12 && beforeFar == 12 && after == 0 && afterFar == 12;
			String seen = "savanna " + savanna + ", near the border " + before + " to " + after + ", deep inside " + beforeFar + " to " + afterFar;
			System.out.println("[claim " + (ok ? "ok]   " : "FAIL] ") + "stray snow melts: " + seen);
			if (!ok) helper.fail(Component.literal(seen));
		}).thenSucceed();
	}

	/** Meltwater stays off the edge of the loaded land. Water put there makes the whole game wait until the land beside it is loaded. */
	@GameTest(maxTicks = 100)
	public void meltwaterWaitsForLand(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		int cx = 700, cz = 700, x = cx << 4, z = cz << 4;
		level.getChunk(cx, cz);
		boolean alone = level.getChunkSource().getChunkNow(cx + 1, cz) == null;
		dev.livingseasons.world.Meltwater.pour(x + 15, z + 8, 40);
		dev.livingseasons.world.Meltwater.pour(x + 8, z + 8, 40);
		for (int i = 0; i < 20; i++) dev.livingseasons.world.Meltwater.tick(level);
		int wet = 0;
		for (int dx = 2; dx < 14; dx++) for (int dz = 2; dz < 14; dz++)
			if (level.getBlockState(new BlockPos(x + dx, SnowPhysics.ground(level, x + dx, z + dz) - 1, z + dz)).is(dev.livingseasons.block.ModBlocks.FLOODWATER)
				|| level.getBlockState(new BlockPos(x + dx, SnowPhysics.ground(level, x + dx, z + dz), z + dz)).is(dev.livingseasons.block.ModBlocks.FLOODWATER)) wet++;
		boolean still = level.getChunkSource().getChunkNow(cx + 1, cz) == null;
		String seen = "alone " + alone + ", still alone " + still + ", wet inside " + wet;
		System.out.println("[claim " + (alone && still && wet > 0 ? "ok]   " : "FAIL] ") + "meltwater waits for land: " + seen);
		if (!alone || !still || wet == 0) helper.fail(Component.literal(seen));
		helper.succeed();
	}
}
