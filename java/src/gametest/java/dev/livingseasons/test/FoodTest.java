package dev.livingseasons.test;

import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.ColdBoxBlock;
import dev.livingseasons.block.ColdBoxEntity;
import dev.livingseasons.block.FreezerBlock;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.Season;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.world.SeasonEngine;
import dev.livingseasons.world.Spoilage;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Food goes bad, ice keeps it, nobody sows in winter, and a new world starts in a green spring. */
public class FoodTest {
	private static final long DAY = Spoilage.DAY;
	private final List<String> wrong = new ArrayList<>();

	private void check(boolean ok, String claim, Object seen) {
		System.out.println((ok ? "[claim ok]   " : "[claim FAIL] ") + claim + "  (" + seen + ")");
		if (!ok) wrong.add(claim);
	}

	private void done(GameTestHelper helper) {
		String all = wrong.toString();
		// The tests share one of these.
		wrong.clear();
		if (all.equals("[]")) helper.succeed();
		else helper.fail(Component.literal(all));
	}

	private static int count(Container c, Item i) {
		return c.countItem(i);
	}

	@GameTest
	public void foodSpoils(GameTestHelper helper) {
		long real = Spoilage.now;
		try {
			Spoilage.now = 1000;
			SimpleContainer bag = new SimpleContainer(9);
			bag.setItem(0, new ItemStack(Items.BEEF, 10));
			bag.setItem(1, new ItemStack(Items.WHEAT, 10));
			bag.setItem(2, new ItemStack(Items.HONEY_BOTTLE, 3));
			bag.setItem(3, new ItemStack(Items.CARROT, 60));
			Spoilage.check(bag, List.of());
			check(Objects.equals(bag.getItem(0).get(Spoilage.SPOILS), 1000 + 3 * DAY), "raw meat gets three days", bag.getItem(0).get(Spoilage.SPOILS));
			check(!bag.getItem(1).has(Spoilage.SPOILS) && !bag.getItem(2).has(Spoilage.SPOILS), "wheat and honey keep for good", "no date");
			Spoilage.now += DAY;
			bag.setItem(5, new ItemStack(Items.BEEF, 10));
			bag.setItem(6, new ItemStack(Items.CARROT, 10));
			Spoilage.check(bag, List.of());
			check(bag.getItem(0).getCount() == 20 && bag.getItem(5).isEmpty() && bag.getItem(0).get(Spoilage.SPOILS) == 1000 + 3 * DAY + DAY / 2, "new meat joins the old stack at the average date", bag.getItem(0));
			check(bag.getItem(3).getCount() == 64 && bag.getItem(6).getCount() == 6, "a full stack leaves the rest", bag.getItem(3).getCount() + " + " + bag.getItem(6).getCount());
			Spoilage.now += 2 * DAY + DAY / 4;
			check(!Spoilage.check(bag, List.of()) && count(bag, Items.BEEF) == 20, "still good just before its date", count(bag, Items.BEEF));
			Spoilage.now += DAY / 2;
			check(Spoilage.check(bag, List.of()) && count(bag, Items.BEEF) == 0 && count(bag, Spoilage.SPOILED) == 20 && count(bag, Items.CARROT) == 70, "then it spoils, and the carrots do not", count(bag, Spoilage.SPOILED) + " spoiled");
			SeasonConfig.INSTANCE.foodSpoils = false;
			Spoilage.check(bag, List.of());
			check(!bag.getItem(3).has(Spoilage.SPOILS), "switched off, food has no date", bag.getItem(3));
			SeasonConfig.INSTANCE.foodSpoils = true;

			var level = helper.getLevel();
			CraftingInput in = CraftingInput.of(3, 1, List.of(new ItemStack(Spoilage.SPOILED), new ItemStack(Spoilage.SPOILED), new ItemStack(Spoilage.SPOILED)));
			ItemStack out = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, in, level).map(r -> r.value().assemble(in, level.registryAccess())).orElse(ItemStack.EMPTY);
			check(out.is(Items.BONE_MEAL), "spoiled food makes bone meal", out);
			int ill = 0, odd = 0, meals = 600;
			var eater = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
			for (int i = 0; i < meals; i++) {
				eater.removeAllEffects();
				ItemStack rest = new ItemStack(Spoilage.SPOILED, 2).finishUsingItem(level, eater);
				boolean sick = eater.hasEffect(net.minecraft.world.effect.MobEffects.POISON);
				if (sick) ill++;
				if (sick != eater.hasEffect(net.minecraft.world.effect.MobEffects.NAUSEA) || rest.getCount() != 1) odd++;
			}
			check(ill > meals * 0.4 && ill < meals * 0.6 && odd == 0, "about half of all spoiled meals give food poisoning", ill + " of " + meals + ", " + odd + " odd");
			eater.removeAllEffects();
			for (int i = 0; i < 100; i++) new ItemStack(Items.BREAD).finishUsingItem(level, eater);
			check(eater.getActiveEffects().isEmpty(), "good bread is safe", eater.getActiveEffects());
		} finally {
			Spoilage.now = real;
			SeasonConfig.INSTANCE.foodSpoils = true;
		}
		done(helper);
	}

	@GameTest
	public void iceKeepsFood(GameTestHelper helper) {
		long real = Spoilage.now;
		try {
			Spoilage.now = 5000;
			var level = helper.getLevel();
			var player = helper.makeMockPlayer(GameType.SURVIVAL);
			// A double chest with ice under one half, and a plain one.
			BlockPos a = helper.absolutePos(new BlockPos(1, 2, 1)), b = a.east(), plain = a.offset(0, 0, 4);
			for (BlockPos p : List.of(a, b, plain)) for (int dy = -1; dy <= 1; dy++) level.setBlockAndUpdate(p.above(dy), Blocks.AIR.defaultBlockState());
			level.setBlockAndUpdate(b.below(), Blocks.PACKED_ICE.defaultBlockState());
			var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
			level.setBlock(a, chest.setValue(ChestBlock.TYPE, ChestType.LEFT), 2);
			level.setBlock(b, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT), 2);
			level.setBlock(plain, chest, 2);
			Map<String, long[]> left = new HashMap<>();
			for (BlockPos p : List.of(a, plain)) {
				Spoilage.now = 5000;
				Container c = ChestBlock.getContainer((ChestBlock) Blocks.CHEST, level.getBlockState(p), level, p, true);
				int rows = c.getContainerSize() / 9;
				var menu = rows == 6 ? ChestMenu.sixRows(1, player.getInventory(), c) : ChestMenu.threeRows(1, player.getInventory(), c);
				Set<Container> open = Spoilage.opened(menu);
				check(open.size() == 1 && open.contains(c), "the open chest is found", rows + " rows");
				c.setItem(0, new ItemStack(Items.BREAD, 5));
				c.setItem(c.getContainerSize() - 1, new ItemStack(Items.CARROT, 5));
				Spoilage.check(player.getInventory(), open);
				Spoilage.now += 12 * DAY;
				Spoilage.check(player.getInventory(), open);
				left.put(rows + "", new long[]{count(c, Items.BREAD), count(c, Items.CARROT), c.getItem(c.getContainerSize() - 1).getOrDefault(Spoilage.SPOILS, 0L) - Spoilage.now});
			}
			long[] ice = left.get("6"), warm = left.get("3");
			check(ice != null && ice[0] == 5 && Math.abs(ice[2] - 18 * DAY) < 5, "twelve days on ice count as two", Arrays.toString(ice));
			check(warm != null && warm[0] == 0 && warm[1] == 5 && warm[2] == 8 * DAY, "in a plain chest they count as twelve", Arrays.toString(warm));
		} finally {
			Spoilage.now = real;
		}
		done(helper);
	}

	@GameTest
	public void fridgeAndFreezer(GameTestHelper helper) {
		long real = Spoilage.now;
		try {
			var level = helper.getLevel();
			var player = helper.makeMockPlayer(GameType.SURVIVAL);
			var ice = Map.of(ModBlocks.FRIDGE, Items.PACKED_ICE, ModBlocks.FREEZER, Items.BLUE_ICE);
			var shape = Map.of(ModBlocks.FRIDGE, "IIIICIIPI", ModBlocks.FREEZER, "IPIPCPIII");
			int n = 0;
			for (var block : List.of(ModBlocks.FRIDGE, ModBlocks.FREEZER)) {
				List<ItemStack> grid = new ArrayList<>();
				for (char c : shape.get(block).toCharArray()) grid.add(new ItemStack(c == 'I' ? Items.IRON_INGOT : c == 'C' ? Items.CHEST : ice.get(block)));
				CraftingInput in = CraftingInput.of(3, 3, grid);
				ItemStack made = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, in, level).map(r -> r.value().assemble(in, level.registryAccess())).orElse(ItemStack.EMPTY);
				check(made.is(block.asItem()), "crafted: " + block, made);

				BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1 + 4 * n++));
				for (int dy = 0; dy < 3; dy++) level.setBlockAndUpdate(at.above(dy), Blocks.AIR.defaultBlockState());
				level.setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
				player.setPos(at.getX() + 0.5, at.getY(), at.getZ() - 1.5);
				player.setYRot(0);
				player.setItemInHand(InteractionHand.MAIN_HAND, made.copy());
				made.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, made, new BlockHitResult(Vec3.atCenterOf(at.below()).add(0, 0.5, 0), Direction.UP, at.below(), false)));
				boolean tall = block == ModBlocks.FRIDGE;
				var s = level.getBlockState(at);
				check(s.is(block) && s.getValue(ColdBoxBlock.FACING) == Direction.NORTH && level.getBlockState(at.above()).is(block) == tall, "placed, facing the player: " + block, s);
				if (!(level.getBlockEntity(at) instanceof ColdBoxEntity c)) {
					check(false, "it holds things: " + block, "nothing");
					continue;
				}
				Spoilage.now = 5000;
				c.setItem(0, new ItemStack(Items.BREAD, 5));
				var menu = ChestMenu.threeRows(1, player.getInventory(), c);
				Set<Container> open = Spoilage.opened(menu);
				check(level.getBlockState(at).getValue(ColdBoxBlock.OPEN) && (!tall || level.getBlockState(at.above()).getValue(ColdBoxBlock.OPEN)), "the door opens", open.size());
				Spoilage.check(player.getInventory(), open);
				int winter = 120;
				Spoilage.now += winter * DAY - DAY;
				Spoilage.check(player.getInventory(), open);
				long left = c.getItem(0).getOrDefault(Spoilage.SPOILS, 0L) - Spoilage.now, want = 10 * DAY - (winter - 1) * DAY / (tall ? 12 : 30);
				check(count(c, Items.BREAD) == 5 && Math.abs(left - want) < 5, "bread lasts the whole winter: " + block, left / (double) DAY + " days left");
				menu.removed(player);
				// Taking the top off a fridge takes all of it down.
				level.destroyBlock(tall ? at.above() : at, true);
				Map<Item, Integer> dropped = new HashMap<>();
				for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(1.9))) dropped.merge(e.getItem().getItem(), e.getItem().getCount(), Integer::sum);
				check(level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir() && dropped.getOrDefault(block.asItem(), 0) == 1 && dropped.getOrDefault(Items.BREAD, 0) == 5, "broken, it drops itself once and the food: " + block, dropped);
			}
		} finally {
			Spoilage.now = real;
		}
		done(helper);
	}

	/** The door swings for half a second before the box is shut. Somebody opening it meanwhile keeps it open. */
	@GameTest(maxTicks = 100)
	public void doorsSwing(GameTestHelper helper) {
		var level = helper.getLevel();
		var player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1)), a = helper.absolutePos(new BlockPos(3, 2, 3)), b = a.east();
		level.setBlockAndUpdate(at, ModBlocks.FRIDGE.defaultBlockState());
		level.setBlockAndUpdate(at.above(), ModBlocks.FRIDGE.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
		level.setBlockAndUpdate(a, ModBlocks.FREEZER.defaultBlockState().setValue(FreezerBlock.TYPE, ChestType.LEFT));
		level.setBlockAndUpdate(b, ModBlocks.FREEZER.defaultBlockState().setValue(FreezerBlock.TYPE, ChestType.RIGHT));
		List<BlockPos> all = List.of(at, at.above(), a, b);
		java.util.function.IntSupplier open = () -> (int) all.stream().filter(p -> level.getBlockState(p).getValue(ColdBoxBlock.OPEN)).count();
		var fridge = (ColdBoxEntity) level.getBlockEntity(at);
		Container big = new CompoundContainer((ColdBoxEntity) level.getBlockEntity(b), (ColdBoxEntity) level.getBlockEntity(a));
		List<String> bad = new ArrayList<>();
		java.util.function.BiConsumer<String, Integer> want = (t, n) -> {
			int is = open.getAsInt();
			System.out.println((is == n ? "[claim ok]   " : "[claim FAIL] ") + t + "  (" + is + " of 4 open)");
			if (is != n) bad.add(t);
		};
		fridge.startOpen(player);
		big.startOpen(player);
		want.accept("all four blocks open", 4);
		fridge.stopOpen(player);
		big.stopOpen(player);
		want.accept("shutting takes a moment", 4);
		helper.runAfterDelay(6, () -> {
			want.accept("still swinging", 4);
			fridge.startOpen(player);
		});
		helper.runAfterDelay(9, () -> fridge.stopOpen(player));
		helper.runAfterDelay(14, () -> want.accept("the freezer has shut, the fridge was opened again", 2));
		helper.runAfterDelay(24, () -> {
			want.accept("all shut", 0);
			if (bad.isEmpty()) helper.succeed();
			else helper.fail(Component.literal(bad.toString()));
		});
	}

	@GameTest
	public void twoFreezersMakeALargeOne(GameTestHelper helper) {
		long real = Spoilage.now;
		try {
			var level = helper.getLevel();
			var player = helper.makeMockPlayer(GameType.SURVIVAL);
			int n = 0;
			for (Direction facing : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) for (boolean second : new boolean[]{true, false}) {
				// The second one goes to either side of the first.
				BlockPos a = helper.absolutePos(new BlockPos(2, 2, 2)), b = a.relative(second ? facing.getClockWise() : facing.getCounterClockWise());
				for (BlockPos p : BlockPos.betweenClosed(a.offset(-2, 0, -2), a.offset(2, 1, 2))) level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
				level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(a).inflate(3)).forEach(e -> e.discard());
				for (BlockPos p : List.of(a, b)) {
					level.setBlockAndUpdate(p.below(), Blocks.STONE.defaultBlockState());
					player.setYRot(facing.getOpposite().toYRot());
					ItemStack one = new ItemStack(ModBlocks.FREEZER);
					one.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, one, new BlockHitResult(Vec3.atCenterOf(p.below()).add(0, 0.5, 0), Direction.UP, p.below(), false)));
				}
				var sa = level.getBlockState(a);
				var sb = level.getBlockState(b);
				check(sa.is(ModBlocks.FREEZER) && sb.is(ModBlocks.FREEZER) && sa.getValue(FreezerBlock.TYPE) == (second ? ChestType.LEFT : ChestType.RIGHT) && sb.getValue(FreezerBlock.TYPE) == sa.getValue(FreezerBlock.TYPE).getOpposite(), "they join, facing " + facing, sa.getValue(FreezerBlock.TYPE) + " + " + sb.getValue(FreezerBlock.TYPE));
				if (n++ > 1) continue;
				Spoilage.now = 5000;
				var menu = ((FreezerBlock) ModBlocks.FREEZER).menu(sa, level, a, (ColdBoxEntity) level.getBlockEntity(a)).createMenu(1, player.getInventory(), player);
				Set<Container> open = Spoilage.opened(menu);
				Container all = open.iterator().next();
				check(all.getContainerSize() == 54, "54 slots", all.getContainerSize());
				check(level.getBlockState(a).getValue(ColdBoxBlock.OPEN) && level.getBlockState(b).getValue(ColdBoxBlock.OPEN), "the lid opens in one piece", "");
				all.setItem(0, new ItemStack(Items.BREAD, 5));
				all.setItem(53, new ItemStack(Items.BREAD, 7));
				Spoilage.check(player.getInventory(), open);
				menu.removed(player);
				// Nobody looks for 150 days, then half of it is taken down.
				Spoilage.now += 150 * DAY;
				int kept = ((Container) level.getBlockEntity(a)).countItem(Items.BREAD);
				level.destroyBlock(b, true);
				check(level.getBlockState(a).getValue(FreezerBlock.TYPE) == ChestType.SINGLE && ((Container) level.getBlockEntity(a)).countItem(Items.BREAD) == kept && kept > 0, "the other half stays, with its food", kept);
				var fell = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(b).inflate(1.5));
				var bread = fell.stream().map(e -> e.getItem()).filter(s -> s.is(Items.BREAD)).toList();
				long left = bread.isEmpty() ? -1 : bread.getFirst().getOrDefault(Spoilage.SPOILS, 0L) - Spoilage.now;
				check(bread.stream().mapToInt(ItemStack::getCount).sum() == 12 - kept && Math.abs(left - 5 * DAY) < 5, "what falls out was kept cold", bread + ", " + left / (double) DAY + " days left");
				fell.forEach(e -> e.discard());
			}
		} finally {
			Spoilage.now = real;
		}
		done(helper);
	}

	@GameTest
	public void noSowingInWinterAndSpringStart(GameTestHelper helper) {
		SeasonClock real = SeasonClock.current;
		try {
			var level = helper.getLevel();
			SeasonClock first = new SeasonClock(new SeasonConfig().startYear, 0, 1, 0, false);
			check(first.season() == Season.values()[0] && !first.dormant(64) && first.leafTurn(64) == 0 && !first.freezing(64), "a new world starts in a green spring", first.date());
			boolean green = true;
			for (int y = 60; y < 320; y++) green &= first.leafTurn(y) < 1e-6 && !first.dormant(y) && !first.freezing(y);
			check(green, "and it is green all the way up the mountains", green);
			var player = helper.makeMockPlayer(GameType.SURVIVAL);
			BlockPos field = helper.absolutePos(new BlockPos(1, 1, 1)), stone = field.east();
			level.setBlockAndUpdate(field, Blocks.FARMLAND.defaultBlockState());
			level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
			for (Item seed : List.of(Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO, Items.BEETROOT_SEEDS, Items.MELON_SEEDS, Items.PUMPKIN_SEEDS, Items.BONE_MEAL)) {
				player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(seed));
				for (double y : new double[]{3.4, 0.45}) {
					SeasonClock.current = new SeasonClock(y, 0, 1, 0, false);
					var got = UseBlockCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(field), Direction.UP, field, false));
					check((got == InteractionResult.FAIL) == (y > 3), seed + (y > 3 ? " will not go in the ground in winter" : " will in spring"), got);
				}
			}
			SeasonClock.current = new SeasonClock(3.4, 0, 1, 0, false);
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARROT));
			var got = UseBlockCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(stone), Direction.UP, stone, false));
			check(got == InteractionResult.PASS, "a carrot can still be eaten in winter", got);
		} finally {
			SeasonClock.current = real;
		}
		done(helper);
	}
}
