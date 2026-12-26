package dev.livingseasons.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.world.Dunes;
import dev.livingseasons.world.SeasonEngine;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;

/** Goes to a real desert in a real world, photographs its dunes, and lets the wind blow. */
public class DunesClientTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
			long until = System.nanoTime() + 20_000_000;
			while (System.nanoTime() < until && server.overworld().getChunkSource().pollTask()) ;
		});
		context.runOnClient(mc -> {
			mc.options.renderDistance().set(9);
			mc.options.simulationDistance().set(6);
			mc.options.framerateLimit().set(30);
		});
		try (TestSingleplayerContext w = context.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> s.setSeed("dunes")).create()) {
			int[] at = new int[3];
			w.getServer().runOnServer(server -> {
				SeasonConfig.INSTANCE = new SeasonConfig();
				ServerLevel l = server.overworld();
				l.setDayTime(11300);
				find(l, at);
				ServerPlayer player = l.players().getFirst();
				player.setGameMode(GameType.SPECTATOR);
				at[1] = l.getChunk(at[0] >> 4, at[2] >> 4).getHeight(Heightmap.Types.MOTION_BLOCKING, at[0] & 15, at[2] & 15);
				player.teleportTo(l, at[0], at[1] + 22, at[2], java.util.Set.of(), 135, 24, true);
				System.out.println("[dunes] desert at " + at[0] + " " + at[1] + " " + at[2]);
			});
			context.getInput().resizeWindow(1280, 720);
			context.getInput().pressKey(InputConstants.KEY_F1);
			context.waitTicks(500);
			for (int i = 0; i < 4; i++) {
				float yaw = i * 90 + 45;
				w.getServer().runOnServer(server -> server.overworld().players().getFirst().teleportTo(server.overworld(), at[0], at[1] + 22, at[2], java.util.Set.of(), yaw, 24, true));
				context.waitTicks(20);
				context.takeScreenshot("dunes_" + i);
			}
			long before = w.getServer().computeOnServer(server -> sum(server.overworld(), at));
			String first = w.getServer().computeOnServer(server -> map(server.overworld(), at));
			w.getServer().runOnServer(server -> SeasonEngine.setSpeed(400));
			context.waitTicks(400);
			w.getServer().runOnServer(server -> SeasonEngine.setSpeed(1));
			String then = w.getServer().computeOnServer(server -> map(server.overworld(), at));
			long after = w.getServer().computeOnServer(server -> sum(server.overworld(), at));
			context.takeScreenshot("dunes_later");
			System.out.println("[dunes] layers " + before + ", then " + after + ", moved " + !first.equals(then));
			if (before == 0 || first.equals(then)) throw new AssertionError("no dunes, or they stand still");
		}
	}

	/** As far inside a desert as it gets. */
	private static void find(ServerLevel l, int[] at) {
		var land = l.getChunkSource();
		int best = -1;
		for (int i = 0; i < 25 && best < 24; i++) {
			var found = l.findClosestBiome3d(b -> b.is(Biomes.DESERT), new BlockPos(i % 5 * 2000 - 4000, 70, i / 5 * 2000 - 4000), 1500, 64, 64);
			if (found == null) continue;
			for (int dx = -192; dx <= 192; dx += 64) for (int dz = -192; dz <= 192; dz += 64) {
				int x = found.getFirst().getX() + dx, z = found.getFirst().getZ() + dz, score = 0;
				for (int k = 0; k < 24; k++) if (l.getBiome(new BlockPos(x + (int) (Math.cos(k * Math.PI / 4) * 50 * (1 + k / 8)), 70, z + (int) (Math.sin(k * Math.PI / 4) * 50 * (1 + k / 8)))).is(Biomes.DESERT)) score++;
				// Under a mountain of something else it does not count.
				if (score <= best || land.getGenerator().getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, l, land.randomState()) > 85) continue;
				best = score;
				at[0] = x;
				at[2] = z;
			}
		}
	}

	private static long sum(ServerLevel l, int[] at) {
		return map(l, at).chars().map(c -> c - 'A').sum();
	}

	private static String map(ServerLevel l, int[] at) {
		StringBuilder s = new StringBuilder();
		for (int x = -64; x < 64; x++) for (int z = -64; z < 64; z++) s.append((char) ('A' + Dunes.depth(l, at[0] + x, at[2] + z)));
		return s.toString();
	}
}
