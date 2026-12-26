package dev.livingseasons.test;

import dev.livingseasons.SeasonConfig;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.SeasonEngine;
import dev.livingseasons.world.Winter;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Fires need wood, animals are few and have no young, bushes are bare, and all of it can be switched off. */
public class WinterTest {
	private final List<String> wrong = new ArrayList<>();

	private void check(boolean ok, String claim, Object seen) {
		System.out.println((ok ? "[claim ok]   " : "[claim FAIL] ") + claim + "  (" + seen + ")");
		if (!ok) wrong.add(claim);
	}

	/** Grass is alive in summer, bare earth in winter and green again well before spring is over, and real snow and leaves never kill the block itself. */
	@GameTest
	public void grassDiesBackAndReturns(GameTestHelper helper) {
		for (int y : new int[]{62, 100, 180, 300}) {
			int summer = 0, winter = 0, spring = 0;
			for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) {
				if (new SeasonClock(1.6, 0, 1, 0, false).dead(x, y, z)) summer++;
				if (new SeasonClock(3.2, 0, 1, 0, false).dead(x, y, z)) winter++;
				if (new SeasonClock(0.7, 0, 1, 0, false).dead(x, y, z)) spring++;
			}
			check(summer == 0 && winter == 1024 && spring == 0, "grass lives, dies and returns at " + y, summer + " " + winter + " " + spring);
		}
		int late = 0;
		for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) if (new SeasonClock(2.68, 0, 1, 0, false).dead(x, 64, z)) late++;
		check(late > 100 && late < 924, "it dies in patches late in fall", late);
		var level = helper.getLevel();
		BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
		for (var cover : List.of(dev.livingseasons.block.ModBlocks.LEAF_PILE.defaultBlockState().setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, 8), Blocks.SNOW.defaultBlockState().setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, 8))) {
			level.setBlockAndUpdate(at.below(), Blocks.GRASS_BLOCK.defaultBlockState());
			level.setBlockAndUpdate(at, cover);
			for (int i = 0; i < 50; i++) level.getBlockState(at.below()).randomTick(level, at.below(), level.random);
			check(level.getBlockState(at.below()).is(Blocks.GRASS_BLOCK), "grass outlives a full block of " + cover, level.getBlockState(at.below()));
			level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
		}
		if (wrong.isEmpty()) helper.succeed();
		else helper.fail(Component.literal(String.join(", ", wrong)));
	}

	/** Ice fills a high hollow in winter, melts away on a low mountain in summer with nothing left behind, and never comes near a house. */
	@GameTest
	public void glaciersComeAndGo(GameTestHelper helper) {
		var level = helper.getLevel();
		SeasonClock clock = SeasonClock.current;
		boolean floods = SeasonConfig.INSTANCE.floods;
		SeasonConfig.INSTANCE.floods = false;
		int cx = 9000, cz = 9000, size = 15; // well away from the village in VideoClaimsTest
		long began = System.nanoTime();
		var stone = Blocks.STONE.defaultBlockState();
		java.util.function.IntBinaryOperator land = (x, z) -> 134 + Math.min(12, (x * x + z * z) / 60);
		java.util.function.IntSupplier ice = () -> {
			int n = 0;
			for (int x = -size; x <= size; x++) for (int z = -size; z <= size; z++) for (int y = 134; y < 165; y++) if (level.getBlockState(new BlockPos(cx + x, y, cz + z)).is(dev.livingseasons.block.ModBlocks.GLACIER)) n++;
			return n;
		};
		java.util.function.DoubleConsumer season = year -> {
			dev.livingseasons.world.Glacier.clear();
			SeasonClock.current = new SeasonClock(year, 1, 1, 0, false);
			for (int x = -size; x <= size; x++) for (int z = -size; z <= size; z++)
				for (int i = 0; i < 2; i++) dev.livingseasons.world.Glacier.visit(level, SeasonClock.current, level.getChunk(cx + x >> 4, cz + z >> 4), cx + x, cz + z, 14, false);
		};
		try {
			for (int x = -39; x <= 39; x += 13) for (int z = -39; z <= 39; z += 13) level.getChunk(cx + x >> 4, cz + z >> 4);
			for (int x = -40; x <= 40; x++) for (int z = -40; z <= 40; z++) level.setBlock(new BlockPos(cx + x, land.applyAsInt(x, z), cz + z), stone, 2 | 16);
			season.accept(1.0);
			check(ice.getAsInt() == 0, "no new ice in summer", ice.getAsInt());
			season.accept(3.95);
			int winter = ice.getAsInt(), mid = dev.livingseasons.world.SnowPhysics.ground(level, cx, cz) - 135;
			check(winter > 2000 && mid >= 4, "ice fills the hollow in winter", winter + " blocks, " + mid + " deep in the middle");
			season.accept(3.95);
			check(ice.getAsInt() == winter, "and then it is settled", ice.getAsInt());
			season.accept(1.95);
			int summer = ice.getAsInt(), bare = 0;
			for (int x = -size; x <= size; x++) for (int z = -size; z <= size; z++) if (level.getBlockState(new BlockPos(cx + x, land.applyAsInt(x, z), cz + z)).is(Blocks.STONE)) bare++;
			check(summer < winter / 2 && bare == (2 * size + 1) * (2 * size + 1), "it retreats in summer and the land is as it was", summer + " of " + winter);
			for (int x = 6; x < 11; x++) for (int z = 6; z < 11; z++) level.setBlock(new BlockPos(cx + x, land.applyAsInt(x, z) + 1, cz + z), Blocks.OAK_PLANKS.defaultBlockState(), 2 | 16);
			SeasonConfig.INSTANCE.glaciers = false;
			season.accept(1.95);
			season.accept(1.95);
			check(ice.getAsInt() == 0, "switched off, all of it goes", ice.getAsInt());
			SeasonConfig.INSTANCE.glaciers = true;
			season.accept(3.95);
			int near = 0;
			for (int x = 0; x < 17; x++) for (int z = 0; z < 17; z++) if (level.getBlockState(new BlockPos(cx + x, land.applyAsInt(x, z) + 1, cz + z)).is(dev.livingseasons.block.ModBlocks.GLACIER)) near++;
			check(near == 0 && ice.getAsInt() > 300, "it keeps six blocks away from a house", near + " near, " + ice.getAsInt() + " elsewhere, " + (System.nanoTime() - began) / 1000000 + " ms");

			// A world from before there were glaciers gets them as soon as it is opened.
			for (int x = 6; x < 11; x++) for (int z = 6; z < 11; z++) level.setBlock(new BlockPos(cx + x, land.applyAsInt(x, z) + 1, cz + z), Blocks.AIR.defaultBlockState(), 2 | 16);
			SeasonConfig.INSTANCE.glaciers = false;
			season.accept(1.95);
			season.accept(1.95);
			java.util.function.IntSupplier bring = () -> {
				int n = 0;
				for (int x = cx - size >> 4; x <= cx + size >> 4; x++) for (int z = cz - size >> 4; z <= cz + size >> 4; z++) if (dev.livingseasons.world.CatchUp.bring(level, level.getChunk(x, z))) n++;
				return n;
			};
			SeasonClock.current = new SeasonClock(3.95, 1, 1, 0, false);
			int first = bring.getAsInt(), none = ice.getAsInt();
			SeasonConfig.INSTANCE.glaciers = true;
			dev.livingseasons.world.Glacier.clear();
			int early = bring.getAsInt(), still = ice.getAsInt();
			SeasonEngine.repaint();
			int late = bring.getAsInt(), grown = ice.getAsInt(), again = bring.getAsInt();
			check(first == 9 && none == 0 && early == 0 && still == 0, "land painted by an older version has no ice", first + " " + none + " " + early + " " + still);
			check(late == 9 && grown > winter * 0.7 && again == 0, "it gets its ice once, right after the update", late + " chunks, " + grown + " of " + winter + ", then " + again);
		} finally {
			SeasonConfig.INSTANCE.glaciers = true;
			SeasonConfig.INSTANCE.floods = floods;
			SeasonClock.current = clock;
			dev.livingseasons.world.Glacier.clear();
		}
		if (wrong.isEmpty()) helper.succeed();
		else helper.fail(Component.literal(String.join(", ", wrong)));
	}

	/** Snow starts to melt on the first day of spring, in the shade as well, and none is left hanging where leaves used to be. */
	@GameTest
	public void snowMeltsFromTheFirstDayOfSpring(GameTestHelper helper) {
		SeasonClock clock = SeasonClock.current;
		boolean floods = SeasonConfig.INSTANCE.floods;
		var level = helper.getLevel();
		BlockPos at = helper.absolutePos(new BlockPos(3, 0, 3));
		int x = at.getX(), z = at.getZ(), g = dev.livingseasons.world.SnowPhysics.ground(level, x, z);
		var floor = level.getBlockState(new BlockPos(x, g - 1, z));
		var chunk = level.getChunkAt(at);
		var leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
		var snow = Blocks.SNOW.defaultBlockState().setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, 6);
		java.util.function.IntFunction<Boolean> snowy = up -> level.getBlockState(new BlockPos(x, g + up, z)).is(Blocks.SNOW);
		try {
			SeasonConfig.INSTANCE.floods = false;
			check(new SeasonClock(3.99, 0, 1, 0, false).freezing(64) && !new SeasonClock(0, 0, 1, 0, false).freezing(64), "it stops freezing on the first day of spring", "");
			level.setBlockAndUpdate(new BlockPos(x, g - 1, z), Blocks.DIRT.defaultBlockState());
			dev.livingseasons.world.SnowPhysics.setDepth(level, x, g, z, 12);
			int before = dev.livingseasons.world.SnowPhysics.depth(level, x, z);
			for (int i = 0; i < 65; i++) {
				SeasonClock.current = new SeasonClock(i / 650.0, 1, 1, 0, false);
				SeasonEngine.visit(level, chunk, x, z, 1);
			}
			int after = dev.livingseasons.world.SnowPhysics.depth(level, x, z);
			check(before == 12 && after < 12, "melting is under way in the first tenth of spring", before + " to " + after + ", light " + level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, new BlockPos(x, g, z)) + ", was on " + floor);
			dev.livingseasons.world.SnowPhysics.setDepth(level, x, g, z, 0);

			int quiet = net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE;
			level.setBlock(new BlockPos(x, g + 2, z), leaves, quiet);
			level.setBlock(new BlockPos(x, g + 3, z), snow, quiet);
			level.setBlock(new BlockPos(x, g + 5, z), leaves, quiet);
			level.setBlock(new BlockPos(x, g + 8, z), snow, quiet);
			SeasonClock.current = new SeasonClock(3.2, 1, 1, 0, false);
			for (int i = 0; i < 400; i++) SeasonEngine.visit(level, chunk, x, z, 1);
			check(!snowy.apply(8) && snowy.apply(3), "in winter snow drops out of the air and stays in the tree", snowy.apply(8) + " " + snowy.apply(3));
			SeasonClock.current = new SeasonClock(0.5, 1, 1, 0, false);
			for (int i = 0; i < 400; i++) SeasonEngine.visit(level, chunk, x, z, 1);
			check(!snowy.apply(3) && level.getBlockState(new BlockPos(x, g + 5, z)).is(Blocks.OAK_LEAVES), "in spring it melts between the leaves too", snowy.apply(3));
			level.setBlock(new BlockPos(x, g + 3, z), snow, quiet);
			SeasonEngine.tidy(level, new SeasonClock(3.2, 0, 1, 0, false), chunk, x, z);
			boolean winter = snowy.apply(3);
			SeasonEngine.tidy(level, new SeasonClock(1.29, 0, 1, 0, false), chunk, x, z);
			check(winter && !snowy.apply(3), "one look clears it in summer, and leaves it alone in winter", winter + " " + snowy.apply(3));
		} finally {
			level.setBlockAndUpdate(new BlockPos(x, g - 1, z), floor);
			for (int up = 0; up < 12; up++) level.setBlockAndUpdate(new BlockPos(x, g + up, z), Blocks.AIR.defaultBlockState());
			SeasonClock.current = clock;
			SeasonConfig.INSTANCE.floods = floods;
		}
		if (wrong.isEmpty()) helper.succeed();
		else helper.fail(Component.literal(String.join(", ", wrong)));
	}

	@GameTest
	public void gettingThroughTheWinter(GameTestHelper helper) {
		SeasonClock clock = SeasonClock.current;
		int was = SeasonConfig.INSTANCE.winterSurvival;
		var level = helper.getLevel();
		var player = helper.makeMockPlayer(GameType.SURVIVAL);
		try {
			SeasonConfig.INSTANCE.winterSurvival = 2;
			SeasonClock.current = new SeasonClock(3.4, 0, 1, 0, false);
			BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
			check(Winter.cold(level, at), "it is winter here", level.getBiome(at).unwrapKey());
			for (var plant : List.of(Blocks.WHEAT, Blocks.CARROTS, Blocks.MELON_STEM, Blocks.SHORT_GRASS)) {
				boolean wild = plant == Blocks.SHORT_GRASS;
				level.setBlockAndUpdate(at.below(), (wild ? Blocks.GRASS_BLOCK : Blocks.FARMLAND).defaultBlockState());
				level.setBlockAndUpdate(at, plant.defaultBlockState());
				int deep = dev.livingseasons.world.SnowPhysics.setDepth(level, at.getX(), at.getY(), at.getZ(), 2);
				dev.livingseasons.world.SnowPhysics.setDepth(level, at.getX(), at.getY(), at.getZ(), 0);
				check(deep == 2 && level.getBlockState(at).is(wild ? plant : Blocks.AIR), wild ? "wild grass comes back after the snow" : "snow kills " + plant.getDescriptionId(), deep + " layers, then " + level.getBlockState(at));
				level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
			}
			level.setBlockAndUpdate(at, Blocks.CAMPFIRE.defaultBlockState());
			var fire = level.getBlockEntity(at);
			var hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false);
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG, 10));
			InteractionResult r = InteractionResult.PASS;
			for (int i = 0; i < 9; i++) r = UseBlockCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, hit);
			check(r == InteractionResult.SUCCESS && player.getMainHandItem().getCount() == 3 && fire.getAttachedOrElse(Winter.FUEL, 0) == 96000, "a fire holds eight logs, one of them its own", player.getMainHandItem() + ", " + fire.getAttachedOrElse(Winter.FUEL, 0));
			for (Item i : List.of(Items.BEEF, Items.WATER_BUCKET, Items.CRIMSON_STEM)) {
				player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(i));
				check(UseBlockCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, hit) == InteractionResult.PASS, "on a fire as always: " + i, "");
			}
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG, 10));
			SeasonConfig.INSTANCE.winterSurvival = 0;
			check(UseBlockCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, hit) == InteractionResult.PASS, "switched off: a log is only a log", "");
			SeasonConfig.INSTANCE.winterSurvival = 2;

			BlockPos stove = at.south();
			level.setBlockAndUpdate(stove, dev.livingseasons.block.ModBlocks.HEATER.defaultBlockState());
			level.setBlockAndUpdate(stove.above(3), Blocks.GLASS.defaultBlockState());
			var heater = (dev.livingseasons.block.HeaterEntity) level.getBlockEntity(stove);
			var on = new BlockHitResult(Vec3.atCenterOf(stove), Direction.UP, stove, false);
			java.util.function.BooleanSupplier lit = () -> level.getBlockState(stove).getValue(dev.livingseasons.block.HeaterBlock.LIT);
			java.util.function.Consumer<ItemStack> use = held -> {
				player.setItemInHand(InteractionHand.MAIN_HAND, held);
				if (held.isEmpty()) level.getBlockState(stove).useWithoutItem(level, player, on);
				else level.getBlockState(stove).useItemOn(held, level, player, InteractionHand.MAIN_HAND, on);
			};
			use.accept(ItemStack.EMPTY);
			check(!lit.getAsBoolean(), "an empty heater stays off", "");
			ItemStack coal = new ItemStack(Items.COAL, 12);
			for (int i = 0; i < 12; i++) use.accept(coal);
			check(lit.getAsBoolean() && coal.getCount() == 3 && heater.fuel() == 9 * 24000, "coal lights a heater, and nine fit", coal + ", " + heater.fuel());
			var ticker = level.getBlockState(stove).getTicker(level, dev.livingseasons.block.ModBlocks.HEATER_ENTITY);
			for (int i = 0; i < 10; i++) ticker.tick(level, stove, level.getBlockState(stove), heater);
			check(heater.fuel() == 9 * 24000 - 10, "and burns", heater.fuel());
			dev.livingseasons.block.HeaterEntity.glow(level, stove);
			double sx = stove.getX() + 0.5, sy = stove.getY(), sz = stove.getZ() + 0.5;
			java.util.function.BiPredicate<Double, Boolean> warm = (d, in) -> dev.livingseasons.block.HeaterEntity.warms(level, sx + d, sy, sz, in);
			check(warm.test(8.0, true) && !warm.test(9.5, true) && !warm.test(6.0, false) && warm.test(3.0, false), "warms eight blocks around it indoors, three for somebody outside", "");
			check(dev.livingseasons.block.HeaterEntity.warms(level, sx, sy + 4, sz, true) && !dev.livingseasons.block.HeaterEntity.warms(level, sx, sy + 6, sz, true), "the floor above as well", "");
			// The test arena has a lid nobody sees.
			BlockPos lid = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, stove).below();
			level.setBlockAndUpdate(stove.above(3), Blocks.AIR.defaultBlockState());
			if (lid.getY() > stove.getY()) level.setBlockAndUpdate(lid, Blocks.AIR.defaultBlockState());
			dev.livingseasons.block.HeaterEntity.glow(level, stove);
			check(!warm.test(6.0, true) && warm.test(3.0, true), "without a roof over it only as far as a campfire", "");
			use.accept(ItemStack.EMPTY);
			check(!lit.getAsBoolean() && heater.fuel() == 9 * 24000 - 10, "an empty hand turns it off and keeps the fuel", heater.fuel());
			level.setBlockAndUpdate(stove, Blocks.AIR.defaultBlockState());
			int fell = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(stove).inflate(2)).stream().filter(e -> e.getItem().is(Items.COAL)).mapToInt(e -> e.getItem().getCount()).sum();
			check(fell == 8, "taken away, its unburned coal falls out", fell);

			var type = dev.livingseasons.block.HeaterBlock.TYPE;
			var single = net.minecraft.world.level.block.state.properties.ChestType.SINGLE;
			BlockPos mate = stove.east();
			level.setBlockAndUpdate(stove, dev.livingseasons.block.ModBlocks.HEATER.defaultBlockState());
			use.accept(new ItemStack(Items.COAL, 1));
			level.setBlockAndUpdate(stove.above(3), Blocks.GLASS.defaultBlockState());
			var place = new net.minecraft.world.item.context.BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, new ItemStack(dev.livingseasons.block.ModBlocks.HEATER), new BlockHitResult(Vec3.atCenterOf(mate), Direction.UP, mate, false)) {
				@Override
				public Direction getHorizontalDirection() {
					return Direction.SOUTH;
				}

				@Override
				public BlockPos getClickedPos() {
					return mate;
				}
			};
			level.setBlockAndUpdate(mate, dev.livingseasons.block.ModBlocks.HEATER.getStateForPlacement(place));
			var second = (dev.livingseasons.block.HeaterEntity) level.getBlockEntity(mate);
			var first = (dev.livingseasons.block.HeaterEntity) level.getBlockEntity(stove);
			check(level.getBlockState(stove).getValue(type) == level.getBlockState(mate).getValue(type).getOpposite() && level.getBlockState(mate).getValue(type) != single && level.getBlockState(mate).getValue(dev.livingseasons.block.HeaterBlock.LIT), "two side by side join, and the new one burns too", level.getBlockState(stove) + " " + level.getBlockState(mate));
			for (BlockPos p : List.of(mate, stove)) level.getBlockState(p).getTicker(level, dev.livingseasons.block.ModBlocks.HEATER_ENTITY).tick(level, p, level.getBlockState(p), p == mate ? second : first);
			check(first.fuel() + second.fuel() == 24000 - 2 && second.fuel() > 11000 && first.lasts() == 11999, "they share the coal", first.fuel() + " + " + second.fuel());
			dev.livingseasons.block.HeaterEntity.glow(level, stove);
			dev.livingseasons.block.HeaterEntity.glow(level, mate);
			check(warm.test(-14.0, true) && !warm.test(-15.5, true) && dev.livingseasons.block.HeaterEntity.warms(level, sx, sy + 6, sz, true), "together they reach 14 blocks and two floors", "");
			ItemStack lots = new ItemStack(Items.COAL, 20);
			for (int i = 0; i < 20; i++) use.accept(lots);
			check(lots.getCount() == 2, "and hold 18 coals", lots);
			use.accept(ItemStack.EMPTY);
			check(!lit.getAsBoolean() && !level.getBlockState(mate).getValue(dev.livingseasons.block.HeaterBlock.LIT), "one click turns both off", "");
			level.setBlockAndUpdate(mate, Blocks.AIR.defaultBlockState());
			check(level.getBlockState(stove).getValue(type) == single && first.fuel() > 24000, "one taken away leaves a single one with its own coal", first.fuel());
			level.setBlockAndUpdate(stove, Blocks.AIR.defaultBlockState());
			level.setBlockAndUpdate(stove.above(3), Blocks.AIR.defaultBlockState());

			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 5));
			var cow = EntityType.COW.create(level, EntitySpawnReason.COMMAND);
			cow.snapTo(Vec3.atCenterOf(at.above()));
			check(UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, cow, null) == InteractionResult.FAIL, "no calves in winter", "");
			cow.setAge(-1000);
			check(UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, cow, null) == InteractionResult.PASS, "but a calf may be fed", "");
			cow.setAge(0);

			int here = 0, egg = 0;
			for (int i = 0; i < 2000; i++) {
				if (!Winter.gone(cow, level, EntitySpawnReason.NATURAL)) here++;
				if (!Winter.gone(cow, level, EntitySpawnReason.SPAWN_ITEM_USE) && !Winter.gone(cow, level, EntitySpawnReason.BREEDING)) egg++;
			}
			Mob zombie = EntityType.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
			zombie.snapTo(Vec3.atCenterOf(at.above()));
			check(Math.abs(here - 500) < 90 && egg == 2000 && !Winter.gone(zombie, level, EntitySpawnReason.NATURAL), "a quarter of the wild animals, all of yours, and every monster", here + " of 2000");

			BlockPos bush = at.east();
			level.setBlockAndUpdate(bush.below(), Blocks.GRASS_BLOCK.defaultBlockState());
			level.setBlockAndUpdate(bush, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3));
			level.getBlockState(bush).randomTick(level, bush, level.getRandom());
			check(level.getBlockState(bush).is(Blocks.SWEET_BERRY_BUSH) && level.getBlockState(bush).getValue(SweetBerryBushBlock.AGE) == 1, "berry bushes are bare", level.getBlockState(bush));

			SeasonClock.current = new SeasonClock(1.4, 0, 1, 0, false);
			check(!Winter.gone(cow, level, EntitySpawnReason.NATURAL) && !Winter.cold(level, at) && UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, cow, null) == InteractionResult.PASS, "in summer everything is as ever", "");
		} finally {
			SeasonClock.current = clock;
			SeasonConfig.INSTANCE.winterSurvival = was;
		}
		String all = wrong.toString();
		wrong.clear();
		if (all.equals("[]")) helper.succeed();
		else helper.fail(Component.literal(all));
	}
}
