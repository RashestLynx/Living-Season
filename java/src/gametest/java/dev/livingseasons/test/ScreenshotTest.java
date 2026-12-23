package dev.livingseasons.test;

import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.block.ThinIceBlock;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.Avalanche;
import dev.livingseasons.world.SeasonEngine;
import dev.livingseasons.world.SnowPhysics;
import dev.livingseasons.world.Wildfire;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

/** Walks the same scene through one year in a real client and photographs what the video shows. */
public class ScreenshotTest implements FabricClientGameTest {
	private ClientGameTestContext context;
	private TestSingleplayerContext world;
	private Scene s;

	private void server(java.util.function.Consumer<ServerLevel> run) {
		world.getServer().runOnServer(server -> run.accept(server.overworld()));
	}

	private void year(double y) {
		server(l -> SeasonEngine.setYear(y));
	}

	private void grow(int visits) {
		for (int i = 0; i < visits; i += 5) {
			server(l -> s.simulate(5));
			context.waitTick();
		}
	}

	private void look(double x, double dy, double z, float yaw, float pitch) {
		server(l -> {
			ServerPlayer p = l.players().getFirst();
			p.teleportTo(l, s.ox + x, s.y + dy, s.oz + z, java.util.Set.of(), yaw, pitch, true);
		});
		context.waitTicks(3);
	}

	private void shot(String name) {
		context.waitTicks(30);
		context.takeScreenshot(name);
		System.out.println("[shot] " + name + " at " + java.time.LocalTime.now());
	}

	private void weather(boolean snow, boolean blizzard) {
		server(l -> SeasonEngine.setStorm(l, snow, blizzard));
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		// Software rendering keeps the server permanently behind schedule, and then vanilla never gets round to loading chunks.
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> server.tickRateManager().setTickRate(4));
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
			long until = System.nanoTime() + 20_000_000;
			while (System.nanoTime() < until && server.overworld().getChunkSource().pollTask()) ;
		});
		context.runOnClient(mc -> {
			mc.options.renderDistance().set(9);
			mc.options.simulationDistance().set(5);
			mc.options.hideGui = false;
			mc.options.framerateLimit().set(30);
		});
		try (TestSingleplayerContext w = context.worldBuilder().create()) {
			world = w;
			server(l -> {
				l.getServer().tickRateManager().setTickRate(20);
				SeasonConfig.INSTANCE = new SeasonConfig();
				l.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, l.getServer());
				l.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.ADVANCE_WEATHER, false, l.getServer());
				SeasonEngine.setSpeed(0);
				SeasonEngine.setWind(0);
				SeasonEngine.setYear(1.1);
				l.setDayTime(5000);
				s = new Scene(l, 200, 200, 64);
				s.load();
				s.build();
				ServerPlayer p = l.players().getFirst();
				p.setGameMode(GameType.SPECTATOR);
			});
			look(3, 9, 24, 180, 5);
			context.waitTicks(200);
			// Torches set while the chunks were still loading never reach the client's light map, so light them again.
			for (var block : new net.minecraft.world.level.block.Block[]{net.minecraft.world.level.block.Blocks.AIR, net.minecraft.world.level.block.Blocks.TORCH}) {
				server(l -> {
					for (int z = 3; z <= 27; z += 4) l.setBlockAndUpdate(s.at(0, 0, z), block.defaultBlockState());
				});
				context.waitTicks(10);
			}
			shot("01_summer");
			context.setScreen(() -> new net.minecraft.client.gui.screens.PauseScreen(true));
			context.waitTicks(3);
			context.takeScreenshot("00_pause_menu");
			context.clickScreenButton("living_seasons.settings.button");
			context.waitTicks(3);
			context.takeScreenshot("00_settings");
			context.runOnClient(mc -> ((net.minecraft.client.gui.components.AbstractSliderButton) mc.screen.children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.AbstractSliderButton).findFirst().orElseThrow())
				.onClick(new net.minecraft.client.input.MouseButtonEvent(mc.screen.width / 2.0 - 120, 0, new net.minecraft.client.input.MouseButtonInfo(0, 0)), false));
			context.waitTicks(5);
			context.takeScreenshot("00_settings_changed");
			server(l -> System.out.println("[settings] days per year " + SeasonConfig.INSTANCE.daysPerYear));
			context.setScreen(() -> null);
			server(l -> SeasonConfig.INSTANCE.daysPerYear = 28);
			if (System.getenv("LS_WARM") != null) {
				warmArmor();
				return;
			}
			if (System.getenv("LS_MENU") != null) return;
			if (System.getenv("LS_WIND") != null) {
				year(2.55);
				grow(60);
				look(3, 4, 24, 180, 0);
				for (int i = 0; i < 4; i++) {
					context.waitTicks(80);
					shot("40_wind_" + i);
					context.runOnClient(mc -> System.out.println("[wind] " + dev.livingseasons.core.Weather.wind(SeasonClock.current, mc.level.getGameTime(), 0) + ", sound playing " + mc.getSoundManager().getDebugString()));
				}
				return;
			}
			year(1.98);
			context.waitTicks(40);
			shot("02_fall_starts_at_the_top");
			year(2.45);
			context.waitTicks(40);
			shot("03_fall_rolled_down");
			year(2.75);
			grow(160);
			look(20, 5, 3, 125, 18);
			shot("04_leaf_piles_behind_wall");

			year(3.3);
			weather(true, false);
			context.waitTicks(100);
			grow(35);
			look(12, 2.2, 14, 160, 12);
			shot("05_grass_in_snow");
			grow(260);
			look(26, 11, 5, 180, 50);
			shot("06_flat_roof_broke");
			look(3, 9, 12, 180, 25);
			shot("07_front_door");
			look(0, 26, 14, 180, 45);
			shot("08_wind_bare_and_buried");
			server(l -> l.setDayTime(18000));
			server(l -> {
				for (int x = 4; x <= 16; x += 6) {
					SnowPhysics.setDepth(l, s.ox + x, s.y, s.oz + 12, 0);
					l.setBlockAndUpdate(s.at(x, 0, 12), net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState());
				}
			});
			context.waitTicks(60);
			context.runOnClient(mc -> System.out.println("[light] fresh torch, client " + mc.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, s.at(4, 1, 12))));
			look(6, 6, 20, 145, 25);
			context.waitTicks(40);
			shot("09_torches");
			context.runOnClient(mc -> System.out.println("[light] client " + mc.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, s.at(0, 0, 8)) + " sky " + mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, s.at(0, 0, 8))));
			server(l -> System.out.println("[light] server " + l.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, s.at(0, 0, 8))));
			server(l -> l.setDayTime(5000));

			look(-12, 0, 10, 160, 3);
			weather(true, true);
			server(l -> l.players().getFirst().setGameMode(GameType.SURVIVAL));
			context.waitTicks(130);
			shot("10_blizzard");
			server(l -> {
				ServerPlayer p = l.players().getFirst();
				System.out.println("[blizzard] health " + p.getHealth() + " frozen " + p.isFullyFrozen());
				p.setGameMode(GameType.SPECTATOR);
			});
			weather(false, false);
			server(l -> {
				for (int x = -4; x <= 14; x++) for (int z = 31; z <= 38; z++) l.setBlockAndUpdate(s.at(x, -1, z), ModBlocks.THIN_ICE.defaultBlockState());
				ThinIceBlock.crack(l, s.at(3, -1, 34));
				ThinIceBlock.crack(l, s.at(3, -1, 34));
				for (int i = 0; i < 4; i++) ThinIceBlock.crack(l, s.at(9, -1, 34));
			});
			context.waitTicks(100);
			look(6, 3, 27, 0, 35);
			shot("11_thin_ice");

			look(8, 16, 26, 172, 8);
			shot("12_loaded_slope");
			server(l -> System.out.println("[avalanche] " + Avalanche.trigger(l, s.ox + 2, s.oz - 45)));
			context.waitTicks(22);
			context.takeScreenshot("13_avalanche_a");
			context.waitTicks(25);
			context.takeScreenshot("14_avalanche_b");
			context.waitTicks(200);
			shot("15_after_avalanche");

			year(0.4);
			grow(200);
			look(36, 14, -16, 20, 40);
			shot("16_shadow_snow");
			look(8, 16, 26, 172, 14);
			for (double y : new double[]{0.5, 0.65, 0.85}) {
				year(y);
				grow(60);
				context.waitTicks(200);
			}
			shot("17_pond_around_house");
			look(-15, 6, 14, 0, 30);
			shot("18_flooded_farm");
			year(1.4);
			grow(300);
			year(1.8);
			look(-30, 18, 24, 215, 25);
			context.waitTicks(40);
			shot("19_drought");
			server(l -> {
				for (int x = -40; x < 0; x++) if (Wildfire.ignite(l, s.ox + x, s.oz + 14, 2)) {
					SeasonEngine.strike(l, s.ox + x, s.oz + 14);
					System.out.println("[fire] at " + x);
					break;
				}
			});
			context.waitTicks(130);
			context.takeScreenshot("20_wildfire_a");
			context.waitTicks(200);
			context.takeScreenshot("21_wildfire_b");
			context.waitTicks(900);
			look(3, 22, 26, 180, 25);
			shot("22_burned");
			year(1.95);
			grow(60);
			shot("23_regrowth_trunks");
			grow(170);
			shot("24_forest_again");
			server(l -> SeasonEngine.setSpeed(20));
			context.waitTicks(100);
			server(l -> System.out.println("[perf] x20 speed average tick " + l.getServer().getAverageTickTimeNanos() / 1e6 + " ms, year " + SeasonClock.current.year()));
		}
	}

	private static ItemStack warm(String m, String piece) {
		return new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(dev.livingseasons.LivingSeasons.id("warm_" + m + "_" + piece)));
	}

	private static void wear(ServerPlayer p, String... sets) {
		var slots = new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
		String[] pieces = {"helmet", "chestplate", "leggings", "boots"};
		for (int i = 0; i < 4; i++) p.setItemSlot(slots[i], sets[i] == null ? ItemStack.EMPTY : warm(sets[i], pieces[i]));
	}

	/** The same twenty seconds of blizzard, dressed differently, then what it all looks like. */
	private void warmArmor() {
		year(3.4);
		weather(true, true);
		String[][] outfits = {{null, null, null, null}, {"iron", null, "iron", null}, {"iron", "leather", "golden", "diamond"}, {null, null, null, null}, {"copper", "copper", "copper", "netherite"}};
		for (int n = 0; n < outfits.length; n++) {
			String[] outfit = outfits[n];
			boolean torch = n >= 3;
			server(l -> {
				ServerPlayer p = l.players().getFirst();
				p.setGameMode(GameType.SURVIVAL);
				p.removeAllEffects();
				p.setHealth(20);
				p.setTicksFrozen(0);
				p.setAttached(dev.livingseasons.item.Warmth.LEFT, 1F);
				p.getFoodData().setFoodLevel(10);
				p.getFoodData().setSaturation(0);
				p.teleportTo(s.ox - 11.5, s.y, s.oz + 10.5);
				wear(p, outfit);
				p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, torch ? new ItemStack(net.minecraft.world.item.Items.TORCH) : ItemStack.EMPTY);
			});
			context.waitTicks(200);
			context.takeScreenshot("3" + (4 + n) + "_meter");
			if (n == 0) {
				context.takeScreenshot("39_freezing");
			}
			server(l -> {
				ServerPlayer p = l.players().getFirst();
				System.out.println("[warm] " + java.util.Arrays.toString(outfit) + (torch ? " and a torch" : "") + ": flames " + dev.livingseasons.item.Warmth.left(p) * 10 + ", health " + p.getHealth() + ", in blizzard " + SeasonEngine.inBlizzard(p) + ", cold " + SeasonEngine.exposure(p)
					+ ", light at feet " + l.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, p.blockPosition()));
			});
		}
		server(l -> {
			ServerPlayer p = l.players().getFirst();
			wear(p, null, null, null, null);
			p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, ItemStack.EMPTY);
			p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
			p.setHealth(20);
			p.setAttached(dev.livingseasons.item.Warmth.LEFT, 1F);
		});
		context.waitTicks(100);
		server(l -> System.out.println("[warm] plain diamond chestplate, 5 s: flames " + dev.livingseasons.item.Warmth.left(l.players().getFirst()) * 10 + ", health " + l.players().getFirst().getHealth()));
		server(l -> {
			ServerPlayer p = l.players().getFirst();
			wear(p, "iron", "iron", null, null);
			p.setAttached(dev.livingseasons.item.Warmth.LEFT, 0.2F);
			l.setBlockAndUpdate(p.blockPosition().east(2), net.minecraft.world.level.block.Blocks.CAMPFIRE.defaultBlockState());
		});
		context.waitTicks(120);
		server(l -> System.out.println("[warm] six seconds by a campfire in the storm: flames " + dev.livingseasons.item.Warmth.left(l.players().getFirst()) * 10));
		for (int where = 0; where < 3; where++) {
			int w = where;
			server(l -> {
				ServerPlayer p = l.players().getFirst();
				wear(p, null, null, null, null);
				p.setHealth(12);
				p.setAttached(dev.livingseasons.item.Warmth.LEFT, 0.5F);
				l.setBlockAndUpdate(p.blockPosition().east(2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
				if (w == 0) p.teleportTo(s.ox + 0.5, s.y, s.oz - 2.5);
				else p.teleportTo(s.ox - 11.5, s.y, s.oz + 10.5);
				for (int x = -14; x <= -9; x++) for (int z = 8; z <= 13; z++) l.setBlockAndUpdate(s.at(x, 3, z), (w == 1 ? net.minecraft.world.level.block.Blocks.GLASS : net.minecraft.world.level.block.Blocks.AIR).defaultBlockState());
			});
			context.waitTicks(100);
			server(l -> {
				ServerPlayer p = l.players().getFirst();
				System.out.println("[warm] nothing on, 5 s " + new String[]{"in the house", "under glass", "outside again"}[w] + ": flames 5.0 -> " + dev.livingseasons.item.Warmth.left(p) * 10 + ", health 12 -> " + p.getHealth());
			});
		}
		weather(false, false);
		year(1.1);
		String[] mats = {"leather", "copper", "iron", "golden", "diamond", "netherite"};
		server(l -> {
			ServerPlayer p = l.players().getFirst();
			p.setGameMode(GameType.SPECTATOR);
			for (int i = 0; i < 6; i++) {
				var stand = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(l, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
				stand.snapTo(s.ox + 10.5 + i * 1.3, s.y + 3, s.oz + 14.5, 0, 0);
				l.setBlockAndUpdate(net.minecraft.core.BlockPos.containing(stand.getX(), s.y + 2, stand.getZ()), net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState());
				var slots = new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
				String[] pieces = {"helmet", "chestplate", "leggings", "boots"};
				for (int k = 0; k < 4; k++) stand.setItemSlot(slots[k], warm(mats[i], pieces[k]));
				l.addFreshEntity(stand);
			}
		});
		look(13, 3, 18, 180, 8);
		context.waitTicks(40);
		shot("30_armor");
		server(l -> {
			ServerPlayer p = l.players().getFirst();
			p.setGameMode(GameType.CREATIVE);
			p.getInventory().clearContent();
			for (int i = 0; i < 24; i++) p.getInventory().setItem(i + 9 - (i + 9) / 36 * 36, warm(mats[i / 4], new String[]{"helmet", "chestplate", "leggings", "boots"}[i % 4]));
			p.setGameMode(GameType.SURVIVAL);
		});
		context.waitTicks(10);
		context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
		context.waitTicks(10);
		context.takeScreenshot("31_items");
		context.setScreen(() -> null);
		server(l -> {
			l.setDayTime(18000);
			ServerPlayer p = l.players().getFirst();
			p.getInventory().clearContent();
			p.teleportTo(s.ox + 26.5, s.y, s.oz + 14.5);
		});
		look(26, 0, 14, 200, 15);
		context.waitTicks(40);
		shot("32_dark");
		server(l -> l.players().getFirst().setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, new ItemStack(net.minecraft.world.item.Items.TORCH)));
		context.waitTicks(30);
		shot("33_torch_in_hand");
		server(l -> l.players().getFirst().setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, ItemStack.EMPTY));
		context.waitTicks(20);
		server(l -> {
			ServerPlayer p = l.players().getFirst();
			System.out.println("[warm] torch put away: light " + l.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, p.blockPosition()) + ", glow left " + l.getBlockState(net.minecraft.core.BlockPos.containing(p.getEyePosition())));
		});
	}
}
