package dev.livingseasons.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.livingseasons.client.Footprints;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collection;

/** Walks over full snow, a thin layer of snow and a dune: the first two keep the prints, the dune gets none. */
public class FootprintsClientTest implements FabricClientGameTest {
	private static final int Y = 200;

	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			mc.options.renderDistance().set(4);
			mc.options.framerateLimit().set(30);
		});
		try (TestSingleplayerContext w = context.worldBuilder().create()) {
			context.waitTicks(40);
			String wrong = "";
			BlockState[] floors = {Blocks.SNOW_BLOCK.defaultBlockState(), Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3), dev.livingseasons.block.ModBlocks.DUNE_SAND.defaultBlockState()};
			String[] names = {"full snow", "thin snow", "dune"};
			for (int i = 0; i < floors.length; i++) {
				int x = i * 40;
				BlockState floor = floors[i];
				w.getServer().runOnServer(server -> {
					ServerLevel l = server.overworld();
					for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 24; dz++) {
						l.setBlock(new BlockPos(x + dx, Y - 1, dz), Blocks.STONE.defaultBlockState(), 2);
						l.setBlock(new BlockPos(x + dx, Y, dz), floor, 2);
					}
					var player = l.players().getFirst();
					player.setGameMode(GameType.SURVIVAL);
					player.teleportTo(l, x + 0.5, Y + 1, 0.5, java.util.Set.of(), 0, 40, true);
				});
				context.waitTicks(30);
				context.getInput().holdKeyFor(options -> options.keyUp, 60);
				// Long enough for a print to look at the snow below it a few times.
				context.waitTicks(40);
				int seen = context.computeOnClient(mc -> prints(x));
				context.takeScreenshot("footprints_" + i);
				System.out.println("[footprints] " + names[i] + ": " + seen);
				if (i < 2 ? seen < 8 : seen > 0) wrong += names[i] + " has " + seen + " prints. ";
				if (i == 0) {
					w.getServer().runOnServer(server -> {
						for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 24; dz++) server.overworld().setBlock(new BlockPos(x + dx, Y + 1, dz), Blocks.SNOW.defaultBlockState(), 2);
					});
					context.waitTicks(30);
					int left = context.computeOnClient(mc -> prints(x));
					System.out.println("[footprints] under new snow: " + left);
					if (left > 0) wrong += left + " prints under new snow. ";
				}
			}
			if (!wrong.isEmpty()) throw new AssertionError(wrong);
		}
	}

	private static int prints(int x) {
		try {
			var all = Footprints.class.getDeclaredField("PRINTS");
			all.setAccessible(true);
			int n = 0;
			for (Object p : (Collection<?>) all.get(null)) if (((Particle) p).isAlive() && Math.abs(((Particle) p).getBoundingBox().getCenter().x - x - 0.5) < 3) n++;
			return n;
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}
}
