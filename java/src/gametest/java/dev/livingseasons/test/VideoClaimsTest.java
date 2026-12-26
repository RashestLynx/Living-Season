package dev.livingseasons.test;

import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.block.ThinIceBlock;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.*;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.tags.BlockTags;

import java.util.ArrayList;
import java.util.List;

/** One year in the scene from the video. Every check is something the narrator says. */
public class VideoClaimsTest {
	private Scene s;
	private ServerLevel level;
	private final List<String> failed = new ArrayList<>();
	private Cow soft, hard;
	private double uphill, forest, roofDebris;
	/** LS_PART=1 stops after the avalanche; LS_PART=2 starts right before it on ready-made snow. Unset runs the whole year. */
	private final String part = String.valueOf(System.getenv("LS_PART"));
	private int queued;
	private double worst, houseBefore;
	private long lastTick;
	private int stage, wait, crowns, burnable, floodPeak, leavesBefore, logsBefore;
	private long started;

	private void check(boolean ok, String claim, Object seen) {
		System.out.println((ok ? "[claim ok]   " : "[claim FAIL] ") + claim + "  (" + seen + ")");
		if (!ok) failed.add(claim);
	}

	@GameTest(maxTicks = 20000)
	public void yearInTheVideo(GameTestHelper helper) {
		started = System.currentTimeMillis();
		helper.onEachTick(() -> {
			long t = System.nanoTime();
			if (level != null) level.setDayTime(6000);
			if (lastTick != 0 && queued == 0 && Avalanche.running()) worst = Math.max(worst, (t - lastTick) / 1e6);
			lastTick = t;
			if (queued > 0) {
				s.simulate(Math.min(5, queued));
				queued -= 5;
				return;
			}
			if (stage == 19 && wait % 10 == 0) crowns = Math.max(crowns, s.count(b -> b.is(Blocks.FIRE)));
			if (wait-- > 0) return;
			if (!step(helper)) return;
			if (failed.isEmpty()) helper.succeed();
			else helper.fail(Component.literal("Failed: " + failed));
		});
	}

	private void profile(String when) {
		StringBuilder line = new StringBuilder("[profile] " + when + ", mean depth by row: ");
		for (int z = -66; z <= 26; z += 4) line.append(z).append('=').append(Math.round(s.snow(-7, 7, z, z))).append(' ');
		System.out.println(line);
	}

	private void year(double y) {
		SeasonEngine.setYear(y);
	}

	private Cow dropCow(int x, int z) {
		Cow cow = EntityType.COW.create(level, EntitySpawnReason.COMMAND);
		cow.snapTo(s.ox + x + 0.5, s.y + 14, s.oz + z + 0.5);
		cow.setNoAi(false);
		level.addFreshEntity(cow);
		return cow;
	}

	private void grow(int visits) {
		queued = visits;
	}

	/** Returns true when everything has been checked. */
	private boolean step(GameTestHelper helper) {
		if (level == null) {
			level = helper.getLevel();
			SeasonConfig.INSTANCE = new SeasonConfig();
			level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.ADVANCE_WEATHER, false, level.getServer());
			SeasonEngine.setSpeed(0);
			SeasonEngine.setWind(0);
			level.setDayTime(6000);
			int ground = 64;
			level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, level.getServer());
			s = new Scene(level, 4000, 4000, ground);
			s.load();
			wait = 20;
			return false;
		}
		System.out.println("[stage " + stage + "] " + (System.currentTimeMillis() - started) / 1000.0 + "s");
		switch (stage++) {
			case 0 -> {
				year(1.5);
				s.build();
				if (part.equals("2")) {
					year(3.4);
					for (int x = -Scene.W; x <= Scene.W; x++) for (int z = Scene.NORTH; z < 29; z++) {
						int g = SnowPhysics.ground(level, s.ox + x, s.oz + z), up = Scene.hill(x, z);
						if (g == s.y + up) SnowPhysics.setDepth(level, s.ox + x, g, s.oz + z, up == 0 ? 11 : 14 + up / 4);
					}
					stage = 9;
					return false;
				}
				SeasonClock c = new SeasonClock(2.05, 0, 1, 0, false);
				check(c.leafTurn(170) > 0.9 && c.leafTurn(66) < 0.2, "fall starts at the top of the mountain and rolls down", c.leafTurn(170) + " vs " + c.leafTurn(66));
				wait = 5;
			}
			case 1 -> {
				leavesBefore = s.count(b -> b.getBlock() instanceof LeavesBlock);
				year(2.8);
				grow(150);
			}
			case 2 -> {
				int leaves = leavesBefore;
				int left = s.count(b -> b.getBlock() instanceof LeavesBlock);
				check(left < leaves * 0.4, "leaves drop", leaves + " -> " + left);
				int under = s.count(b -> b.is(ModBlocks.LEAF_PILE), x -> x <= -17, z -> z >= -15 && z <= 8), deep = s.count(b -> b.is(ModBlocks.LEAF_PILE) && b.getValue(dev.livingseasons.block.LeafPileBlock.LAYERS) >= 4, x -> x <= -17, z -> z >= -15 && z <= 8);
				check(under > 250 && deep > 40, "leaves heap up under the trees", under + " piles, " + deep + " deep enough to land in");
				int lee = 0, windward = 0;
				for (int d = 8; d < 16; d++) for (int z = -11; z <= -1; z++) {
					lee += FallLeaves.pile(level, s.ox + d, s.y, s.oz + z);
					windward += FallLeaves.pile(level, s.ox - d, s.y, s.oz + z);
				}
				// The side the wind hits holds a low row of pinned leaves, 2 to 3 deep on average. The big pile is behind.
				check(lee > 60 && lee > windward * 1.3 && windward > 11 && windward < 80, "wind piles them behind every wall", "layers: lee " + lee + ", windward " + windward);
				double pinned = 0;
				StringBuilder rows = new StringBuilder();
				for (int x = -14; x <= -8; x++) {
					double row = 0;
					for (int z = -9; z <= -3; z++) row += FallLeaves.pile(level, s.ox + x, s.y, s.oz + z) / 7.0;
					pinned = Math.max(pinned, row);
					rows.append(" %.1f".formatted(row));
				}
				check(pinned > 1 && pinned < 8, "and pins some against the side it hits", "layers from far to near" + rows);
				int deepest = 0;
				for (int x = 8; x < 14; x++) for (int z = -9; z <= -3; z++) deepest = Math.max(deepest, FallLeaves.pile(level, s.ox + x, s.y, s.oz + z));
				check(deepest >= 5, "deep enough to land in", deepest + " layers");
				for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
					s.set(12 + dx, 0, 8 + dz, ModBlocks.LEAF_PILE.defaultBlockState().setValue(dev.livingseasons.block.LeafPileBlock.LAYERS, 8));
				soft = dropCow(12, 8);
				hard = dropCow(20, 5);
				wait = 60;
			}
			case 3 -> {
				check(soft.getHealth() == soft.getMaxHealth() && hard.getHealth() < hard.getMaxHealth(), "landing in leaves breaks the fall", soft.getHealth() + " vs " + hard.getHealth());
				soft.discard();
				hard.discard();
				year(3.4);
				BlockPos air = s.at(0, 3, 15);
				check(level.getBiome(air).value().getPrecipitationAt(air, 63) == Biome.Precipitation.SNOW, "it snows in winter", "SNOW");
				int before = s.count(b -> b.is(Blocks.WHEAT) && b.getValue(CropBlock.AGE) == 3);
				for (int i = 0; i < 400; i++) for (int x = -22; x <= -9; x++) s.get(x, 0, 25).randomTick(level, s.at(x, 0, 25), level.random);
				check(s.count(b -> b.is(Blocks.WHEAT) && b.getValue(CropBlock.AGE) == 3) == before, "nothing grows in winter", before + " unchanged");
				s.simulate(4);
				int shore = 0, middle = 0;
				for (int x = -40; x <= 40; x++) {
					if (s.get(x, -1, 30).is(ModBlocks.THIN_ICE)) shore++;
					if (s.get(x, -1, 34).is(Blocks.WATER)) middle++;
				}
				check(shore > 45 && middle > 60, "lakes freeze from the shore in", "shore ice " + shore + "/81, open middle " + middle + "/81");
			}
			case 4 -> {
				s.simulate(25);
				BlockPos ice = null;
				for (int x = -40; x <= 40 && ice == null; x++) if (s.get(x, -1, 31).is(ModBlocks.THIN_ICE)) ice = s.at(x, -1, 31);
				check(ice != null, "ice starts thin", ice);
				if (ice != null) {
					level.setBlockAndUpdate(ice, ModBlocks.THIN_ICE.defaultBlockState());
					int cracks = 0;
					while (level.getBlockState(ice).is(ModBlocks.THIN_ICE) && cracks < 10) {
						ThinIceBlock.crack(level, ice);
						cracks++;
					}
					check(level.getBlockState(ice).is(Blocks.WATER) && cracks == 4, "thin ice cracks if you sprint", "gave way after " + cracks);
				}
				level.setWeatherParameters(0, 1000000, true, false);
				wait = 120; // rain level has to ramp up
			}
			case 5 -> {
				check(level.isRaining(), "storm is running", level.getRainLevel(1));
				grow(65);
			}
			case 6 -> {
				double field = s.snow(8, 18, 4, 9);
				check(field > 1.5, "snow doesn't stop at one layer", "%.1f layers".formatted(field));
				int roof = 0;
				for (int x = 23; x <= 29; x++) for (int z = -7; z <= -3; z++) if (s.get(x, 3, z).is(Blocks.SPRUCE_PLANKS)) roof++;
				check(roof == 35, "a flat roof holds under eight", roof + "/35 planks at " + "%.1f layers".formatted(s.snow(23, 29, -7, -3)));
			}
			case 7 -> grow(220);
			case 8 -> wait = 40;
			case 9 -> {
				int roof = 0, rim = 0;
				for (int x = 22; x <= 30; x++) for (int z = -8; z <= -2; z++) {
					boolean planks = s.get(x, 3, z).is(Blocks.SPRUCE_PLANKS);
					if (x > 23 && x < 29 && z > -7 && z < -3) roof += planks ? 0 : 1;
					if ((x == 22 || x == 30 || z == -8 || z == -2) && planks) rim++;
				}
				check(roof > 8 && rim == 28, "flat roofs break at eight", roof + "/15 of the middle gone, rim " + rim + "/28");
				double onRoof = 0;
				for (int row = 0; row < 5; row++) for (int x = -6; x <= 6; x++) onRoof += s.depth(x, -1 - row) / 65.0;
				roofDebris = s.snow(-5, 5, 0, 1);
				check(onRoof < 4 && roofDebris > 10, "steep roofs dump it on my front door", "roof %.1f, at the door %.1f".formatted(onRoof, roofDebris));
				int buried = 0;
				for (int z = 3; z <= 27; z += 4) if (!s.get(0, 0, z).is(Blocks.TORCH) || s.depth(1, z) > 0 || s.depth(-1, z) > 0) buried++;
				check(buried == 0, "a line of torches never gets buried", buried + " of 7 buried");
				int thick = s.count(b -> b.is(Blocks.ICE));
				check(thick > 700, "thick ice turns the river into a highway", thick + " ice of 970");
				double bare = s.snow(-9, -8, -9, -3), lee = s.snow(8, 9, -9, -3);
				check(lee > 12 && bare < lee / 4, "this side bare grass, that side buried", "windward %.1f, lee %.1f".formatted(bare, lee));
				if (!part.equals("2")) {
					double drift = 0;
					StringBuilder rows = new StringBuilder();
					for (int x = -16; x <= -8; x++) {
						double row = s.snow(x, x, -9, -3);
						if (x >= -13 && x <= -10) drift = Math.max(drift, row);
						rows.append(" %.1f".formatted(row));
					}
					check(drift > bare + 2 && drift < lee, "with a low drift a little way out", "layers from far to near" + rows);
				}
				int broken = 0, pairs = 0;
				for (int x = -10; x <= 40; x++) for (int z = -70; z <= -24; z++) {
					if (Scene.hill(x, z) != Scene.hill(x, z + 1) + 1) continue;
					pairs++;
					if (s.depth(x, z) - s.depth(x, z + 1) >= 2) broken++;
				}
				check(broken < pairs * 0.02, "a pile two layers taller than its neighbour slides", broken + " of " + pairs + " steps still too tall");
				profile("before");
				houseBefore = s.snow(-7, 7, -17, 0);
				uphill = s.snow(-8, 40, -60, -30);
				forest = s.snow(-44, -24, -60, -30);
				check(uphill > 10, "the whole slope is loaded", "%.1f layers, forest %.1f".formatted(uphill, forest));
				Snowball ball = new Snowball(level, s.ox + 2.5, s.y + 40, s.oz - 40.5, new ItemStack(Items.SNOWBALL));
				ball.setDeltaMovement(0, -1, 0);
				level.addFreshEntity(ball);
				wait = 40;
			}
			case 10 -> {
				check(Avalanche.running(), "I threw one snowball", "avalanche running");
				wait = 600;
			}
			case 11 -> {
				if (part.equals("1")) stage = 22;
				check(worst < 50, "avalanche keeps up with the game", "slowest tick %.0f ms".formatted(worst));
				double after = s.snow(-8, 40, -60, -30), trees = s.snow(-44, -26, -60, -30), front = s.snow(-7, 7, -17, 0);
				profile("after");
				check(!Avalanche.running() && after < uphill * 0.45, "the slope lets go", "%.1f -> %.1f in %d ticks, still moving: %s".formatted(uphill, after, Avalanche.lastAge, Avalanche.running()));
				check(trees > forest * 0.7, "trees stop avalanches", "forest %.1f -> %.1f".formatted(forest, trees));
				check(front > houseBefore + 5, "it reaches the house", "%.1f -> %.1f layers on and around the house".formatted(houseBefore, front));
				level.setWeatherParameters(1000000, 0, false, false);
				year(0.4);
				wait = 100;
			}
			case 12 -> grow(200);
			case 13 -> {
				// Compare every open column with what the sun can see from it.
				double sunny = 0, shade = 0;
				int lit = 0, dark = 0;
				for (int x = -10; x <= 40; x++) for (int z = -16; z <= 27; z++) {
					int g = SnowPhysics.ground(level, s.ox + x, s.oz + z);
					if (g != s.y || SnowPhysics.warm(level, s.ox + x, g, s.oz + z)) continue;
					if (dev.livingseasons.world.Meltwater.sun(level, SeasonClock.current, s.ox + x, g, s.oz + z) >= 0.5) {
						sunny += s.depth(x, z);
						lit++;
					} else {
						shade += s.depth(x, z);
						dark++;
					}
				}
				sunny /= lit;
				shade /= dark;
				check(lit > 200 && dark > 50 && sunny < 1.5 && shade > sunny * 5 && shade > 3, "sunlit snow melts first, what is left copies every shadow", "sun %.1f, shade %.1f".formatted(sunny, shade));
				wait = 400;
			}
			case 14, 15, 16 -> {
				year(0.4 + (stage - 14) * 0.2);
				grow(80);
				wait = 500;
			}
			case 17 -> {
				floodPeak = s.count(b -> b.is(ModBlocks.FLOODWATER));
				int farm = s.count(b -> b.is(ModBlocks.FLOODWATER), x -> x >= -22 && x <= -9, z -> z >= 19 && z <= 27);
				int house = s.count(b -> b.is(ModBlocks.FLOODWATER), x -> x >= -14 && x <= 14, z -> z >= -17 && z <= 8);
				check(floodPeak > 300, "every layer that fell is water now", floodPeak + " blocks of floodwater");
				// Chance decides where the water runs: 22 to 86 in forty runs.
				check(farm > 12, "the river floods my farm", farm + "/126 of the farm");
				check(house > 60, "the avalanche becomes a pond around my house", house + " around the house");
				check(s.count(b -> b.is(Blocks.ICE)) == 0, "the river thaws", "no ice");
				int leaves = s.count(b -> b.getBlock() instanceof LeavesBlock);
				check(leaves > 1500, "the forest leafs out again", leaves + " leaves");
				year(1.3);
				grow(300);
			}
			case 18 -> {
				int now = s.count(b -> b.is(ModBlocks.FLOODWATER));
				int pond = s.count(b -> b.is(ModBlocks.FLOODWATER), x -> x >= -14 && x <= 14, z -> z >= -17 && z <= 8);
				check(now < floodPeak * 0.75 && pond > 30, "small ponds dry up in summer, the big one stays", floodPeak + " -> " + now + ", house pond " + pond);
				year(1.8);
				check(SeasonClock.current.drought() > 0.9, "the grass turns yellow", SeasonClock.current.drought());
				// A pond around the house, as in the video.
				for (int x = -11; x <= 11; x++) for (int z = -15; z <= 4; z++) if ((Math.abs(x) >= 9 || z <= -13 || z >= 2) && s.depth(x, z) == 0) s.set(x, 0, z, ModBlocks.FLOODWATER.defaultBlockState());
				burnable = s.count(b -> b.is(Blocks.GRASS_BLOCK), x -> true, z -> z < 28);
				check(Wildfire.ignite(level, s.ox - 40, s.oz + 8, 2), "one lightning strike sends fire running", "caught");
				crowns = 0;
				wait = 90;
			}
			case 19 -> {
				int east = 0, west = 0;
				for (int x = -W(); x <= W(); x++) for (int z = -17; z < 28; z++) if (s.get(x, -1, z).is(ModBlocks.BURNED_GROUND) || s.get(x, 0, z).is(ModBlocks.WILDFIRE)) {
					east = Math.max(east, x + 40);
					west = Math.max(west, -40 - x);
				}
				check(crowns > 20, "leaves catch fire", crowns + " flames in the treetops at once");
				check(east > west + 3, "fire runs with the wind", east + " blocks downwind, " + west + " upwind");
				wait = 1500;
			}
			case 20 -> {
				for (int z = Scene.NORTH; z <= Scene.SOUTH; z += 2) {
					StringBuilder row = new StringBuilder("[map] ");
					for (int x = -Scene.W; x <= Scene.W; x++) {
						int h = Scene.hill(x, z);
						var soil = s.get(x, h - 1, z);
						var on = s.get(x, h, z);
						row.append(on.is(ModBlocks.FLOODWATER) ? '~' : on.is(ModBlocks.WILDFIRE) ? '!' : soil.is(ModBlocks.BURNED_GROUND) ? '#' : on.is(Blocks.SNOW) ? '*' : on.is(BlockTags.LOGS) ? 'T' : soil.is(Blocks.GRASS_BLOCK) ? '.' : soil.is(Blocks.DIRT) ? 'd' : '?');
					}
					System.out.println(row);
				}
				// Everything the fire could walk to from the strike, on the flat and downwind, without crossing damp ground.
				java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
				java.util.Set<Long> reach = new java.util.HashSet<>();
				queue.add(new int[]{-40, 8});
				int path = 0, burned = 0;
				while (!queue.isEmpty()) {
					int[] c = queue.poll();
					int x = c[0], z = c[1];
					if (x < -40 || x > W() || z < 6 || z > 27 || !reach.add(BlockPos.asLong(x, 0, z))) continue;
					boolean burnt = s.get(x, -1, z).is(ModBlocks.BURNED_GROUND), wet = false;
					for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 0; dy++) wet |= !s.get(x + dx, dy, z + dz).getFluidState().isEmpty();
					if (!burnt && (wet || !s.get(x, -1, z).is(Blocks.GRASS_BLOCK))) continue;
					path++;
					if (burnt) burned++;
					for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) queue.add(new int[]{x + dx, z + dz});
				}
				int across = s.count(b -> b.is(ModBlocks.BURNED_GROUND), x -> true, z -> z > 40);
				int inside = s.count(b -> b.is(ModBlocks.BURNED_GROUND), x -> Math.abs(x) <= 7, z -> z >= -11 && z <= 1);
				check(path > 300 && burned > path * 0.95 && across == 0 && inside == 0, "until it hits water: my pond", burned + " of " + path + " reachable burned, " + across + " across the river, " + inside + " inside the pond");
				check(s.count(b -> b.is(Blocks.MANGROVE_STAIRS)) == 150, "the house survives", s.count(b -> b.is(Blocks.MANGROVE_STAIRS)) + " roof stairs");
				logsBefore = s.count(b -> b.is(BlockTags.LOGS));
				year(1.95);
				grow(200);
			}
			case 21 -> {
				int logs = logsBefore;
				int grown = s.count(b -> b.is(BlockTags.LOGS)), leaves = s.count(b -> b.getBlock() instanceof LeavesBlock);
				check(grown > logs + 100 && leaves > 500, "burned ground grows trees fastest", logs + " -> " + grown + " logs, " + leaves + " leaves");
				return true;
			}
		}
		return stage >= 22;
	}

	private static int W() {
		return Scene.W;
	}
}
