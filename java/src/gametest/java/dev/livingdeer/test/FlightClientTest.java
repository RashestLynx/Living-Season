package dev.livingdeer.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.livingdeer.LivingDeer;
import dev.livingdeer.Reindeer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

/** Drives the real client with real key presses. */
public class FlightClientTest implements FabricClientGameTest {
	private static void check(final boolean ok, final String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}

	private static Vec3 position(final TestServerContext server) {
		return server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getRootVehicle().position());
	}

	private static Reindeer mount(final ServerPlayer player) {
		return player.getVehicle() instanceof Reindeer reindeer ? reindeer : null;
	}

	private static void look(final ClientGameTestContext context, final float yaw, final float pitch) {
		context.runOnClient(mc -> {
			mc.player.setYRot(yaw);
			mc.player.setXRot(pitch);
		});
	}

	@Override
	public void runTest(final ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			TestServerContext server = world.getServer();
			server.runCommand("time set 6000");
			server.runCommand("gamemode creative @a");
			server.runCommand("tp @a 0.5 -60 0.5 0 12");
			context.getInput().resizeWindow(1280, 720);
			context.getInput().pressKey(InputConstants.KEY_F1);
			server.runCommand("fill -12 -61 -4 12 -61 14 snow_block");
			String still = ",NoAI:1b,Rotation:[%s,0f]}";
			server.runCommand("summon deermod:deer -3.2 -60 5 {Buck:1b" + still.formatted("230f"));
			server.runCommand("summon deermod:deer -1.2 -60 5.5 {Buck:0b" + still.formatted("140f"));
			server.runCommand("summon deermod:deer 0.2 -60 4 {Age:-24000" + still.formatted("220f"));
			server.runCommand("summon deermod:reindeer 2 -60 5 {Owner:[I;1,2,3,4],equipment:{saddle:{id:\"minecraft:saddle\"}},Passengers:[{id:\"minecraft:zombie\",NoAI:1b,equipment:{head:{id:\"minecraft:leather_helmet\"}}}]" + still.formatted("130f"));
			server.runCommand("summon deermod:reindeer 4.2 -60 5.5 {Age:-24000" + still.formatted("130f"));
			context.waitTicks(40);
			context.takeScreenshot("lineup");

			server.runCommand("kill @e[type=!player]");
			server.runCommand("gamemode survival @a");
			server.runCommand("give @a deermod:venison 3");
			server.runCommand("give @a deermod:cooked_venison 3");
			server.runCommand("give @a deermod:deer_spawn_egg");
			server.runCommand("give @a deermod:reindeer_spawn_egg");
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				Reindeer reindeer = LivingDeer.REINDEER.create(player.level(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
				reindeer.snapTo(player.position(), 0, 0);
				reindeer.tame(player);
				reindeer.setItemSlot(net.minecraft.world.entity.EquipmentSlot.SADDLE, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SADDLE));
				player.level().addFreshEntity(reindeer);
				player.startRiding(reindeer);
			});
			context.waitTicks(20);
			context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
			Vec3 start = position(server);

			look(context, 0.0F, 0.0F);
			context.getInput().holdKeyFor(o -> o.keyUp, 20);
			context.waitTicks(5);
			Vec3 walked = position(server);
			System.out.println("[deermod-test] walked " + walked.subtract(start));
			check(walked.distanceTo(start) > 2.0, "W should walk the reindeer, moved " + walked.subtract(start));
			check(Math.abs(walked.y - start.y) < 0.1, "walking should stay on the ground");
			context.takeScreenshot("riding");

			context.getInput().holdKeyFor(o -> o.keyJump, 30);
			context.waitTicks(80);
			Vec3 up = position(server);
			System.out.println("[deermod-test] climbed " + up.subtract(walked));
			check(up.y - walked.y > 5.0, "jump should climb, rose " + (up.y - walked.y));
			context.waitTicks(100);
			Vec3 hover = position(server);
			check(Math.abs(hover.y - up.y) < 0.5, "should hover without input, drifted " + (hover.y - up.y));

			context.getInput().holdKey(o -> o.keyUp);
			context.waitTicks(40);
			context.getInput().releaseKey(o -> o.keyUp);
			context.waitTicks(15);
			Vec3 forward = position(server);
			System.out.println("[deermod-test] flew " + forward.subtract(hover) + " in 40 ticks");
			check(forward.subtract(hover).horizontalDistance() > 12.0, "W should fly forward, moved " + forward.subtract(hover));

			look(context, 35.0F, 15.0F);
			context.waitTicks(2);
			context.takeScreenshot("flying");
			context.waitTicks(20);
			look(context, 0.0F, 60.0F);
			context.getInput().holdKeyFor(o -> o.keyUp, 60);
			context.waitTicks(10);
			check(server.computeOnServer(s -> mount(s.getPlayerList().getPlayers().getFirst()).onGround()), "looking down should land");
			check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getHealth()) == 20.0F, "landing should not hurt");

			look(context, 0.0F, 0.0F);
			context.getInput().holdKeyFor(o -> o.keyJump, 40);
			context.waitTicks(5);
			context.getInput().holdKeyFor(o -> o.keyShift, 5);
			context.waitTicks(5);
			check(server.computeOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				return player.getVehicle() == null && player.hasEffect(MobEffects.SLOW_FALLING);
			}), "bailing out in mid-air should give slow falling");
			context.waitTicks(120);
			check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getHealth()) == 20.0F, "bailing out should not hurt");
		}
	}
}
