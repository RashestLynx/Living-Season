package dev.livingfurniture.test;

import dev.livingfurniture.LivingFurniture;
import dev.livingfurniture.block.*;
import dev.livingseasons.world.Spoilage;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Plays through everything the mod adds: craft it, put it down, use it, take it away. */
public class FurnitureTest {
	private static final long DAY = Spoilage.DAY;

	/** What went wrong in one test. */
	private static class Claims {
		final List<String> wrong = new ArrayList<>();

		void check(boolean ok, String claim, Object seen) {
			if (!ok) wrong.add(claim + " (" + seen + ")");
			System.out.println((ok ? "[claim ok]   " : "[claim FAIL] ") + claim + "  (" + seen + ")");
		}

		void done(GameTestHelper helper) {
			if (wrong.isEmpty()) helper.succeed();
			else helper.fail(Component.literal(wrong.toString()));
		}
	}

	private static Block block(String name) {
		return BuiltInRegistries.BLOCK.getValue(LivingFurniture.id(name));
	}

	private static Item item(String name) {
		return BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(name));
	}

	/** Lays out a pattern in the crafting grid and takes what comes out. */
	private static ItemStack craft(ServerLevel level, String pattern, Map<Character, Item> key) {
		String[] rows = pattern.split("/");
		List<ItemStack> grid = new ArrayList<>();
		for (String row : rows) for (char c : row.toCharArray()) grid.add(c == ' ' ? ItemStack.EMPTY : new ItemStack(key.get(c)));
		CraftingInput in = CraftingInput.of(rows[0].length(), rows.length, grid);
		return level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, in, level).map(r -> r.value().assemble(in, level.registryAccess())).orElse(ItemStack.EMPTY);
	}

	/** Puts a block down the way a player does who looks the other way than it will face. */
	private static BlockState place(ServerLevel level, Player player, Block b, BlockPos pos, Direction facing) {
		player.setYRot(facing.getOpposite().toYRot());
		player.setXRot(0);
		ItemStack one = new ItemStack(b);
		player.setItemInHand(InteractionHand.MAIN_HAND, one);
		one.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, one, new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, 0.5, 0), Direction.UP, pos.below(), false)));
		player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		return level.getBlockState(pos);
	}

	private static void click(ServerLevel level, Player player, BlockPos pos) {
		level.getBlockState(pos).useWithoutItem(level, player, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
	}

	/** An empty floor, five by five, and its middle. */
	private static BlockPos room(GameTestHelper helper) {
		BlockPos mid = helper.absolutePos(new BlockPos(3, 2, 3));
		ServerLevel level = helper.getLevel();
		for (BlockPos p : BlockPos.betweenClosed(mid.offset(-3, 0, -3), mid.offset(3, 3, 3))) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		for (BlockPos p : BlockPos.betweenClosed(mid.offset(-3, -1, -3), mid.offset(3, -1, 3))) level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
		sweep(level, mid);
		return mid;
	}

	private static void sweep(ServerLevel level, BlockPos mid) {
		level.getEntitiesOfClass(ItemEntity.class, new AABB(mid).inflate(4)).forEach(e -> e.discard());
	}

	private static Map<Item, Integer> fallen(ServerLevel level, BlockPos mid) {
		Map<Item, Integer> all = new HashMap<>();
		for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(mid).inflate(2.5))) all.merge(e.getItem().getItem(), e.getItem().getCount(), Integer::sum);
		return all;
	}

	@GameTest
	public void everythingCanBeCrafted(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Set<Block> made = new HashSet<>();
		for (Block b : ModBlocks.ALL) {
			String n = BuiltInRegistries.BLOCK.getKey(b).getPath(), kind = n.replaceFirst("^.*_(couch|chair|coffee_table|table|nightstand|chandelier)$", "$1");
			if (n.endsWith("_coffee_table")) kind = "coffee_table";
			for (String k : List.of("stool", "bench", "desk", "dresser", "bookcase", "kitchen_counter", "wall_cabinet", "kitchen_sink", "armchair")) if (n.endsWith("_" + k)) kind = k;
			if (n.equals("floor_lamp")) kind = n;
			String of = n.length() > kind.length() ? n.substring(0, n.length() - kind.length() - 1) : "";
			Item planks = item(of + "_planks"), stick = Items.STICK;
			ItemStack out = switch (kind) {
				case "couch" -> craft(level, "W W/WWW/P P", Map.of('W', item(of + "_wool"), 'P', Items.OAK_PLANKS));
				case "chair" -> craft(level, "P  /PPP/S S", Map.of('P', planks, 'S', stick));
				case "table" -> craft(level, "PPP/S S/S S", Map.of('P', planks, 'S', stick));
				case "coffee_table" -> craft(level, "PPP/S S", Map.of('P', planks, 'S', stick));
				case "nightstand" -> craft(level, "PPP/PCP/S S", Map.of('P', planks, 'C', Items.CHEST, 'S', stick));
				case "stool" -> craft(level, "PP/SS", Map.of('P', planks, 'S', stick));
				case "bench" -> craft(level, "LLL/S S", Map.of('L', item(of + "_slab"), 'S', stick));
				case "desk" -> craft(level, "PPP/PCS/P S", Map.of('P', planks, 'C', Items.CHEST, 'S', stick));
				case "dresser" -> craft(level, "PPP/CPC/PPP", Map.of('P', planks, 'C', Items.CHEST));
				case "bookcase" -> craft(level, "PBP/P P/PBP", Map.of('P', planks, 'B', Items.BOOK));
				case "kitchen_counter" -> craft(level, "AAA/PCP/PPP", Map.of('P', planks, 'C', Items.CHEST, 'A', Items.POLISHED_ANDESITE));
				case "wall_cabinet" -> craft(level, "PPP/PCP/PPP", Map.of('P', planks, 'C', Items.CHEST));
				case "kitchen_sink" -> craft(level, "AIA/PBP/PPP", Map.of('P', planks, 'B', Items.BUCKET, 'A', Items.POLISHED_ANDESITE, 'I', Items.IRON_INGOT));
				case "armchair" -> craft(level, "W /WW/PP", Map.of('W', item(of + "_wool"), 'P', Items.OAK_PLANKS));
				case "stove" -> craft(level, "III/IFI/III", Map.of('I', Items.IRON_INGOT, 'F', Items.FURNACE));
				case "tv" -> craft(level, "III/GRG/III", Map.of('I', Items.IRON_INGOT, 'G', Items.GLASS_PANE, 'R', Items.REDSTONE));
				case "trash_can" -> craft(level, "NNN/I I/III", Map.of('I', Items.IRON_INGOT, 'N', Items.IRON_NUGGET));
				case "toilet" -> craft(level, "C  /CBC/ C ", Map.of('C', Items.WHITE_CONCRETE, 'B', Items.BUCKET));
				case "bathtub" -> craft(level, "I  /CBC/CCC", Map.of('C', Items.WHITE_CONCRETE, 'B', Items.BUCKET, 'I', Items.IRON_INGOT));
				case "bathroom_sink" -> craft(level, " I /CBC/ C ", Map.of('C', Items.WHITE_CONCRETE, 'B', Items.BUCKET, 'I', Items.IRON_INGOT));
				case "floor_lamp" -> craft(level, "L/I/I", Map.of('L', ModBlocks.LAMP.asItem(), 'I', Items.IRON_INGOT));
				case "lamp" -> craft(level, "WWW/WTW/ S ", Map.of('W', Items.RED_WOOL, 'T', Items.TORCH, 'S', stick));
				case "chandelier" -> craft(level, " I /TIT/III", Map.of('I', item((of.equals("golden") ? "gold" : of) + "_ingot"), 'T', Items.TORCH));
				default -> ItemStack.EMPTY;
			};
			if (ModBlocks.retired(b)) continue;
			if (out.is(b.asItem())) made.add(b);
			else t.check(false, n + " can be crafted", out);
		}
		t.check(made.size() == 187, "all 187 can be crafted", made.size());
		ItemStack cold = craft(level, "III/ICI/IPI", Map.of('I', Items.IRON_INGOT, 'C', Items.CHEST, 'P', Items.PACKED_ICE));
		t.check(cold.is(dev.livingseasons.block.ModBlocks.FRIDGE.asItem()), "only one fridge can be crafted", cold);
		ItemStack heater = craft(level, "III/ICI/IRI", Map.of('I', Items.IRON_INGOT, 'C', Items.CAMPFIRE, 'R', Items.REDSTONE));
		t.check(heater.is(dev.livingseasons.block.ModBlocks.HEATER.asItem()), "a heater can be crafted", heater);
		ItemStack dyed = craft(level, "CD", Map.of('C', block("red_couch").asItem(), 'D', Items.LIME_DYE));
		t.check(dyed.is(block("lime_couch").asItem()), "a red couch can be dyed lime", dyed);
		t.done(helper);
	}

	@GameTest
	public void everythingDropsItself(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos at = room(helper);
		int ok = 0;
		for (Block b : ModBlocks.ALL) {
			level.setBlockAndUpdate(at.above(b == ModBlocks.FRIDGE || b == ModBlocks.FLOOR_LAMP ? 3 : 1), Blocks.STONE.defaultBlockState());
			if (b == ModBlocks.FRIDGE || b == ModBlocks.FLOOR_LAMP) level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
			boolean there = place(level, player, b, at, Direction.NORTH).is(b);
			level.destroyBlock(at, true);
			Map<Item, Integer> got = fallen(level, at);
			if (there && got.equals(Map.of(b.asItem(), 1))) ok++;
			else t.check(false, b + " can be placed and drops itself", there + " " + got);
			sweep(level, at);
		}
		t.check(ok == 189, "all 189 can be placed and drop themselves", ok);
		t.done(helper);
	}

	@GameTest
	public void couchesJoin(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		Block red = block("red_couch"), blue = block("blue_couch");
		for (Direction f : Direction.Plane.HORIZONTAL) {
			BlockPos mid = room(helper), left = mid.relative(f.getCounterClockWise()), right = mid.relative(f.getClockWise());
			place(level, player, red, mid, f);
			t.check(ends(level, mid).equals("ARM ARM"), "alone it has two arms, facing " + f, ends(level, mid));
			place(level, player, red, left, f);
			place(level, player, blue, right, f);
			t.check((ends(level, left) + ", " + ends(level, mid) + ", " + ends(level, right)).equals("ARM OPEN, OPEN OPEN, OPEN ARM"), "three make one long couch", ends(level, left) + ", " + ends(level, mid) + ", " + ends(level, right));
			level.destroyBlock(left, false);
			// Comes forward from the middle, looking to the right: the middle is the corner now.
			BlockPos front = mid.relative(f);
			place(level, player, red, front, f.getClockWise());
			t.check(ends(level, mid).equals("BACK OPEN") && ends(level, right).equals("OPEN ARM") && ends(level, front).equals("ARM OPEN"), "a corner to the left", ends(level, front) + ", " + ends(level, mid) + ", " + ends(level, right));
			level.destroyBlock(front, false);
			level.destroyBlock(right, false);
			t.check(ends(level, mid).equals("ARM ARM"), "and back to two arms", ends(level, mid));
			place(level, player, red, left, f);
			place(level, player, red, front, f.getCounterClockWise());
			t.check(ends(level, mid).equals("OPEN BACK") && ends(level, left).equals("ARM OPEN") && ends(level, front).equals("OPEN ARM"), "a corner to the right", ends(level, left) + ", " + ends(level, mid) + ", " + ends(level, front));
		}
		t.done(helper);
	}

	@GameTest
	public void dyeColorsACouch(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos mid = room(helper);
		place(level, player, block("white_couch"), mid, Direction.WEST);
		place(level, player, block("white_couch"), mid.north(), Direction.WEST);
		String was = ends(level, mid);
		ItemStack dye = new ItemStack(Items.CYAN_DYE, 2);
		player.setItemInHand(InteractionHand.MAIN_HAND, dye);
		for (int i = 0; i < 2; i++) level.getBlockState(mid).useItemOn(dye, level, player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(mid), Direction.UP, mid, false));
		t.check(level.getBlockState(mid).is(block("cyan_couch")) && ends(level, mid).equals(was) && level.getBlockState(mid).getValue(CouchBlock.FACING) == Direction.WEST && level.getBlockState(mid.north()).is(block("white_couch")), "one half turns cyan and stays joined", level.getBlockState(mid));
		t.check(dye.getCount() == 1 && !player.isPassenger(), "that takes one dye, and none the second time", dye);
		t.done(helper);
	}

	private static String ends(ServerLevel level, BlockPos p) {
		BlockState s = level.getBlockState(p);
		return s.getBlock() instanceof CouchBlock ? s.getValue(CouchBlock.LEFT).name() + " " + s.getValue(CouchBlock.RIGHT).name() : s.toString();
	}

	@GameTest
	public void tablesJoin(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos mid = room(helper);
		place(level, player, block("oak_table"), mid, Direction.NORTH);
		place(level, player, block("oak_table"), mid.east(), Direction.NORTH);
		place(level, player, block("birch_table"), mid.west(), Direction.NORTH);
		BlockState s = level.getBlockState(mid);
		t.check(s.getValue(PipeBlock.EAST) && !s.getValue(PipeBlock.WEST) && level.getBlockState(mid.east()).getValue(PipeBlock.WEST), "joins its own kind only", s);
		level.destroyBlock(mid.east(), false);
		t.check(!level.getBlockState(mid).getValue(PipeBlock.EAST), "and gets its legs back", level.getBlockState(mid));
		t.done(helper);
	}

	@GameTest
	public void peopleSit(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		BlockPos at = room(helper);
		for (String n : List.of("oak_chair", "red_couch", "oak_stool", "oak_bench", "red_armchair", "toilet", "bathtub")) {
			Player player = helper.makeMockPlayer(GameType.SURVIVAL), other = helper.makeMockPlayer(GameType.SURVIVAL);
			place(level, player, block(n), at, Direction.EAST);
			player.setPos(at.getX() + 1.5, at.getY(), at.getZ() + 0.5);
			click(level, player, at);
			t.check(player.getVehicle() instanceof SeatEntity, "a click sits down on the " + n, player.getVehicle());
			click(level, other, at);
			t.check(!other.isPassenger(), "it is taken", other.getVehicle());
			var seat = player.getVehicle();
			if (seat == null) continue;
			Vec3 to = seat.getDismountLocationForPassenger(player);
			t.check(BlockPos.containing(to).equals(at.east()), "gets up in front of it", to.subtract(Vec3.atLowerCornerOf(at)));
			seat.tick();
			t.check(!seat.isRemoved(), "the seat stays while somebody sits", "");
			level.destroyBlock(at, false);
			seat.tick();
			t.check(seat.isRemoved() && !player.isPassenger(), "it goes with the " + n, player.getVehicle());
		}
		t.done(helper);
	}

	@GameTest
	public void lightsSwitch(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos at = room(helper);
		Block gold = block("golden_chandelier");
		t.check(level.getBlockState(at).isAir() && !place(level, player, gold, at, Direction.NORTH).is(gold), "a chandelier needs a ceiling", level.getBlockState(at));
		level.setBlockAndUpdate(at.above(), Blocks.STONE.defaultBlockState());
		for (Block b : List.of(ModBlocks.LAMP, gold)) {
			BlockState s = place(level, player, b, at, Direction.NORTH);
			t.check(s.is(b) && s.getLightEmission() == 15, "shines: " + b, s);
			click(level, player, at);
			t.check(level.getBlockState(at).getLightEmission() == 0, "off", level.getBlockState(at));
			click(level, player, at);
			t.check(level.getBlockState(at).getLightEmission() == 15, "on", level.getBlockState(at));
			if (b == ModBlocks.LAMP) level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
		}
		level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
		t.check(level.getBlockState(at).isAir() && fallen(level, at).equals(Map.of(gold.asItem(), 1)), "falls down with the ceiling", fallen(level, at));
		t.done(helper);
	}

	/** Far above the other tests: fifteen wide, four high. */
	@GameTest(maxTicks = 400)
	public void chandelierLightsTheRoom(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos lamp = helper.absolutePos(new BlockPos(3, 60, 3));
		int r = 7;
		BlockPos low = lamp.offset(-r, -3, -r), high = lamp.offset(r, 0, r);
		Runnable tidy = () -> BlockPos.betweenClosed(low.offset(-1, -1, -1), high.offset(1, 1, 1)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS));
		tidy.run();
		for (BlockPos p : BlockPos.betweenClosed(low.offset(-1, -1, -1), high.offset(1, 1, 1)))
			if (p.getX() < low.getX() || p.getY() < low.getY() || p.getZ() < low.getZ() || p.getX() > high.getX() || p.getY() > high.getY() || p.getZ() > high.getZ()) level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
		java.util.function.Supplier<List<BlockPos>> glows = () -> BlockPos.betweenClosedStream(low.offset(-9, -9, -9), high.offset(9, 9, 9)).filter(p -> level.getBlockState(p).is(ModBlocks.GLOW)).map(BlockPos::immutable).toList();
		// Light is worked out on another thread, and test ticks fly by: give it a moment before each look.
		for (int i = 10; i < 75; i++) helper.runAfterDelay(i, () -> {
			try {
				level.getChunkSource().getLightEngine().tryScheduleUpdate();
				Thread.sleep(20);
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		java.util.function.IntSupplier darkest = () -> BlockPos.betweenClosedStream(low, new BlockPos(high.getX(), low.getY(), high.getZ())).mapToInt(p -> level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, p)).min().orElse(-1);
		level.setBlockAndUpdate(lamp, block("iron_chandelier").defaultBlockState());
		helper.runAfterDelay(40, () -> {
			t.check(glows.get().size() == 16 && darkest.getAsInt() >= 8, "the whole floor is lit", "darkest " + darkest.getAsInt() + ", lights " + glows.get().size());
			int leak = BlockPos.betweenClosedStream(low.offset(-3, -3, -3), high.offset(3, 3, 3)).filter(p -> level.getBlockState(p).isAir() && (p.getX() < low.getX() || p.getY() < low.getY() || p.getZ() < low.getZ() || p.getX() > high.getX() || p.getY() > high.getY() || p.getZ() > high.getZ()))
				.mapToInt(p -> level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, p)).max().orElse(-1);
			t.check(leak == 0, "no light gets out through the walls", leak);
			BlockPos spot = glows.get().getFirst();
			level.setBlockAndUpdate(spot.below(), Blocks.STONE.defaultBlockState());
			t.check(place(level, player, block("oak_table"), spot, Direction.NORTH).is(block("oak_table")), "one can build where a light is", level.getBlockState(spot));
			level.setBlockAndUpdate(spot, Blocks.AIR.defaultBlockState());
			level.setBlockAndUpdate(spot.below(), Blocks.AIR.defaultBlockState());
			click(level, player, lamp);
			t.check(glows.get().isEmpty(), "off is off", glows.get());
		});
		helper.runAfterDelay(80, () -> {
			t.check(darkest.getAsInt() == 0, "and dark", darkest.getAsInt());
			click(level, player, lamp);
			t.check(glows.get().size() == 16, "on again", glows.get().size());
			// A wall through the room.
			for (BlockPos p : BlockPos.betweenClosed(lamp.offset(4, -3, -r), lamp.offset(4, 0, r))) level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
		});
		helper.runAfterDelay(300, () -> {
			t.check(!glows.get().isEmpty() && glows.get().stream().allMatch(p -> p.getX() < lamp.getX() + 4), "a new wall keeps the light in", glows.get());
			level.setBlockAndUpdate(lamp, Blocks.AIR.defaultBlockState());
			t.check(glows.get().isEmpty(), "no chandelier, no light", glows.get());
			tidy.run();
			t.done(helper);
		});
	}

	/** The door swings for half a second before the block is shut. Somebody opening it meanwhile keeps it open. */
	@GameTest(maxTicks = 100)
	public void doorsSwing(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos at = room(helper), up = at.above();
		place(level, player, ModBlocks.FRIDGE, at, Direction.NORTH);
		StorageEntity box = (StorageEntity) level.getBlockEntity(at);
		java.util.function.BooleanSupplier open = () -> level.getBlockState(at).getValue(StorageBlock.OPEN) && level.getBlockState(up).getValue(StorageBlock.OPEN);
		var looking = net.minecraft.world.phys.shapes.CollisionContext.of(player);
		t.check(level.getBlockState(at).getShape(level, at, looking).bounds().equals(new AABB(0, 0, 0, 1, 2, 1)) && level.getBlockState(up).getShape(level, up, looking).bounds().equals(new AABB(0, -1, 0, 1, 1, 1)), "one outline around all of it", level.getBlockState(up).getShape(level, up, looking).bounds());
		t.check(level.getBlockState(at).getCollisionShape(level, at, looking).bounds().equals(new AABB(0, 0, 0, 1, 1, 1)), "but no more to bump into", "");
		box.startOpen(player);
		t.check(open.getAsBoolean(), "opens at once", "");
		box.stopOpen(player);
		helper.runAfterDelay(5, () -> {
			t.check(open.getAsBoolean(), "still swinging", "");
			box.startOpen(player);
		});
		// The mock player has no window open, so the game itself soon finds that nobody is there.
		helper.runAfterDelay(9, () -> t.check(open.getAsBoolean(), "opened again", ""));
		helper.runAfterDelay(50, () -> {
			t.check(!level.getBlockState(at).getValue(StorageBlock.OPEN) && !level.getBlockState(up).getValue(StorageBlock.OPEN), "and shut", level.getBlockState(at));
			t.done(helper);
		});
	}

	@GameTest
	public void storageOpensAndKeeps(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos at = room(helper);
		for (Block b : List.of(block("oak_nightstand"), block("oak_desk"), block("oak_dresser"), block("oak_bookcase"), block("oak_kitchen_counter"), block("oak_wall_cabinet"), ModBlocks.STOVE, ModBlocks.FRIDGE, ModBlocks.FREEZER)) {
			boolean tall = b == ModBlocks.FRIDGE;
			BlockState s = place(level, player, b, at, Direction.NORTH);
			t.check(s.is(b) && s.getValue(StorageBlock.FACING) == Direction.NORTH && level.getBlockState(at.above()).is(b) == tall, "placed: " + b, s);
			if (!(level.getBlockEntity(at) instanceof StorageEntity c)) {
				t.check(false, "holds things: " + b, "nothing");
				continue;
			}
			c.setItem(26, new ItemStack(Items.BREAD, 5));
			var menu = ChestMenu.threeRows(1, player.getInventory(), c);
			t.check(level.getBlockState(at).getValue(StorageBlock.OPEN) && (!tall || level.getBlockState(at.above()).getValue(StorageBlock.OPEN)), "it opens", level.getBlockState(at));
			menu.removed(player);
			// A cold door takes half a second, see doorsSwing.
			if (b == block("oak_nightstand")) t.check(!level.getBlockState(at).getValue(StorageBlock.OPEN), "and shuts", level.getBlockState(at));
			// Taking the top off a fridge takes all of it down.
			level.destroyBlock(tall ? at.above() : at, true);
			t.check(level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir() && fallen(level, at).equals(Map.of(b.asItem(), 1, Items.BREAD, 5)), "drops itself once and what was inside", fallen(level, at));
			sweep(level, at);
		}
		level.setBlockAndUpdate(at.above(), Blocks.STONE.defaultBlockState());
		t.check(place(level, player, ModBlocks.FRIDGE, at, Direction.NORTH).isAir(), "a fridge needs two blocks of room", level.getBlockState(at));
		t.done(helper);
	}

	@GameTest
	public void freezersJoin(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		for (Direction f : Direction.Plane.HORIZONTAL) for (boolean second : new boolean[]{true, false}) {
			BlockPos a = room(helper), b = a.relative(second ? f.getClockWise() : f.getCounterClockWise());
			place(level, player, ModBlocks.FREEZER, a, f);
			place(level, player, ModBlocks.FREEZER, b, f);
			BlockState sa = level.getBlockState(a), sb = level.getBlockState(b);
			t.check(sa.getValue(FreezerBlock.TYPE) == (second ? ChestType.LEFT : ChestType.RIGHT) && sb.getValue(FreezerBlock.TYPE) == sa.getValue(FreezerBlock.TYPE).getOpposite(), "they join, facing " + f, sa.getValue(FreezerBlock.TYPE));
			var menu = ((FreezerBlock) ModBlocks.FREEZER).menu(sa, level, a, (StorageEntity) level.getBlockEntity(a)).createMenu(1, player.getInventory(), player);
			Container all = menu.slots.getFirst().container;
			t.check(all.getContainerSize() == 54 && level.getBlockState(a).getValue(StorageBlock.OPEN) && level.getBlockState(b).getValue(StorageBlock.OPEN), "54 slots under one lid", all.getContainerSize());
			all.setItem(0, new ItemStack(Items.BREAD, 5));
			all.setItem(53, new ItemStack(Items.BREAD, 7));
			menu.removed(player);
			int kept = ((Container) level.getBlockEntity(a)).countItem(Items.BREAD);
			level.destroyBlock(b, true);
			t.check(level.getBlockState(a).getValue(FreezerBlock.TYPE) == ChestType.SINGLE && ((Container) level.getBlockEntity(a)).countItem(Items.BREAD) == kept && kept > 0
				&& fallen(level, b).equals(Map.of(ModBlocks.FREEZER.asItem(), 1, Items.BREAD, 12 - kept)), "one half goes, the other keeps its food", kept + ", " + fallen(level, b));
		}
		t.done(helper);
	}

	@GameTest
	public void coldKeepsLivingSeasonsFood(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos at = room(helper);
		Map<Block, Integer> slower = new LinkedHashMap<>();
		slower.put(block("oak_nightstand"), 1);
		slower.put(ModBlocks.FRIDGE, 12);
		slower.put(ModBlocks.FREEZER, 30);
		for (var e : slower.entrySet()) {
			Spoilage.now = 5000;
			place(level, player, e.getKey(), at, Direction.NORTH);
			StorageEntity c = (StorageEntity) level.getBlockEntity(at);
			ChestMenu.threeRows(1, player.getInventory(), c).removed(player);
			ItemStack bread = new ItemStack(Items.BREAD, 5);
			bread.set(Spoilage.SPOILS, Spoilage.now + 10 * DAY);
			c.setItem(0, bread);
			// 60 days pass, somebody looks, 60 more pass, then it is taken down.
			long want = 10 * DAY - 120 * DAY / e.getValue();
			Spoilage.now += 60 * DAY;
			ChestMenu.threeRows(1, player.getInventory(), c).removed(player);
			Spoilage.now += 60 * DAY;
			level.destroyBlock(at, true);
			long left = level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2)).stream().map(ItemEntity::getItem).filter(s -> s.is(Items.BREAD)).findFirst().map(s -> s.get(Spoilage.SPOILS) - Spoilage.now).orElse(Long.MIN_VALUE);
			t.check(Math.abs(left - want) < 5, "food keeps " + e.getValue() + " times as long: " + e.getKey(), left / (double) DAY + " days left");
			sweep(level, at);
		}
		t.done(helper);
	}

	@GameTest
	public void rowsJoin(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		for (Direction f : Direction.Plane.HORIZONTAL) for (String n : List.of("oak_bench", "bathtub", "tv")) {
			BlockPos mid = room(helper), left = mid.relative(f.getCounterClockWise()), right = mid.relative(f.getClockWise());
			place(level, player, block(n), mid, f);
			place(level, player, block(n), left, f);
			place(level, player, block(n), right, f.getClockWise());
			BlockState s = level.getBlockState(mid);
			t.check(s.getValue(RowBlock.LEFT) && !s.getValue(RowBlock.RIGHT) && level.getBlockState(left).getValue(RowBlock.RIGHT), n + " joins its own row, facing " + f, s);
			if (n.equals("tv")) {
				click(level, player, left);
				t.check(level.getBlockState(mid).getValue(TvBlock.LIT) && level.getBlockState(left).getValue(TvBlock.LIT) && !level.getBlockState(right).getValue(TvBlock.LIT), "one click turns on the wide one", level.getBlockState(mid));
			}
			level.destroyBlock(left, false);
			t.check(!level.getBlockState(mid).getValue(RowBlock.LEFT), "and ends again", level.getBlockState(mid));
		}
		t.done(helper);
	}

	@GameTest
	public void floorLampAndTaps(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos at = room(helper), up = at.above();
		place(level, player, ModBlocks.FLOOR_LAMP, at, Direction.NORTH);
		t.check(level.getBlockState(up).is(ModBlocks.FLOOR_LAMP) && level.getBlockState(up).getLightEmission() == 15, "two blocks tall, and shines", level.getBlockState(up));
		click(level, player, at);
		t.check(level.getBlockState(up).getLightEmission() == 0, "off from below", level.getBlockState(up));
		click(level, player, up);
		t.check(level.getBlockState(at).getValue(FloorLampBlock.LIT) && level.getBlockState(up).getLightEmission() == 15, "on from above", level.getBlockState(at));
		level.destroyBlock(up, true);
		t.check(level.getBlockState(at).isAir() && fallen(level, at).equals(Map.of(ModBlocks.FLOOR_LAMP.asItem(), 1)), "drops itself once", fallen(level, at));
		sweep(level, at);
		for (Block b : List.of(block("oak_kitchen_sink"), ModBlocks.BATHROOM_SINK)) {
			place(level, player, b, at, Direction.NORTH);
			for (var e : Map.of(Items.BUCKET, Items.WATER_BUCKET, Items.GLASS_BOTTLE, Items.POTION).entrySet()) {
				ItemStack one = new ItemStack(e.getKey());
				player.setItemInHand(InteractionHand.MAIN_HAND, one);
				level.getBlockState(at).useItemOn(one, level, player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
				t.check(player.getMainHandItem().is(e.getValue()), b + " fills it", player.getMainHandItem());
				player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
			}
			level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
		}
		place(level, player, ModBlocks.TRASH_CAN, at, Direction.NORTH);
		StorageEntity can = (StorageEntity) level.getBlockEntity(at);
		can.setItem(3, new ItemStack(Items.DIRT, 64));
		var menu = ChestMenu.threeRows(1, player.getInventory(), can);
		t.check(!can.isEmpty(), "trash stays while it is open", can.getItem(3));
		menu.removed(player);
		t.check(can.isEmpty(), "and is gone once it is closed", can.getItem(3));
		t.done(helper);
	}

	private static StoveEntity stove(ServerLevel level, Player player, BlockPos at, ItemStack... in) {
		level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
		place(level, player, ModBlocks.STOVE, at, Direction.NORTH);
		StoveEntity s = (StoveEntity) level.getBlockEntity(at);
		for (int i = 0; i < in.length; i++) s.setItem(i, in[i]);
		return s;
	}

	private static Map<Item, Integer> inside(Container c) {
		Map<Item, Integer> all = new HashMap<>();
		for (int i = 0; i < c.getContainerSize(); i++) if (!c.getItem(i).isEmpty()) all.merge(c.getItem(i).getItem(), c.getItem(i).getCount(), Integer::sum);
		return all;
	}

	@GameTest(maxTicks = 700)
	public void stoveCooks(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos mid = room(helper);
		Item eggs = Meals.ALL.stream().map(Meals.Meal::dish).filter(i -> BuiltInRegistries.ITEM.getKey(i).getPath().equals("bacon_and_eggs")).findFirst().orElseThrow();
		// Every dish on its own, in the air above.
		int[] n = {0};
		List<StoveEntity> all = new ArrayList<>();
		for (Meals.Meal m : Meals.ALL) {
			BlockPos p = helper.absolutePos(new BlockPos(n[0] % 6, 100 + 2 * (n[0]++ / 6), 3));
			List<ItemStack> in = new ArrayList<>();
			for (Meals.Need need : m.needs()) in.add(new ItemStack(need.any()[need.any().length - 1], need.count()));
			in.add(new ItemStack(Items.CHARCOAL));
			level.setBlockAndUpdate(p, ModBlocks.STOVE.defaultBlockState());
			StoveEntity s = (StoveEntity) level.getBlockEntity(p);
			for (int i = 0; i < in.size(); i++) s.setItem(i, in.get(i));
			all.add(s);
		}
		StoveEntity more = stove(level, player, mid, new ItemStack(Items.EGG, 5), new ItemStack(Items.PORKCHOP, 3), new ItemStack(Items.COAL));
		StoveEntity cold = stove(level, player, mid.east(2), new ItemStack(Items.BEEF, 3));
		StoveEntity nothing = stove(level, player, mid.west(2), new ItemStack(Items.DIRT, 3), new ItemStack(Items.OAK_LOG, 3));
		StoveEntity full = stove(level, player, mid.north(2), new ItemStack(Items.BEEF, 2), new ItemStack(Items.COAL, 2));
		for (int i = 2; i < 27; i++) full.setItem(i, new ItemStack(Items.DIRT, 64));
		helper.runAfterDelay(40, () -> t.check(level.getBlockState(mid).getLightEmission() == 10, "the stove burns", level.getBlockState(mid)));
		helper.runAfterDelay(500, () -> {
			for (int i = 0; i < all.size(); i++) if (!inside(all.get(i)).equals(Map.of(Meals.ALL.get(i).dish(), 1))) t.check(false, "makes " + Meals.ALL.get(i).dish(), inside(all.get(i)));
			t.check(all.size() == 26, "26 dishes", all.size());
			t.check(inside(more).equals(Map.of(eggs, 2, Items.EGG, 1, Items.COOKED_PORKCHOP, 1)), "bacon and eggs twice, and the last porkchop alone", inside(more));
			t.check(!level.getBlockState(mid).getValue(StoveBlock.LIT), "then it goes out", level.getBlockState(mid));
			t.check(inside(cold).equals(Map.of(Items.BEEF, 3)), "nothing without fuel", inside(cold));
			t.check(inside(nothing).equals(Map.of(Items.DIRT, 3, Items.OAK_LOG, 3)), "no fuel is burned for nothing", inside(nothing));
			t.check(full.getItem(0).getCount() == 2, "a full stove waits for room", inside(full));
			ItemStack dish = new ItemStack(eggs);
			t.check(Spoilage.life(dish) == 8 * DAY, "a dish keeps eight days", Spoilage.life(dish) / DAY);
			all.forEach(s -> level.setBlockAndUpdate(s.getBlockPos(), Blocks.AIR.defaultBlockState()));
			ItemStack book = craft(level, "BW", Map.of('B', Items.BOOK, 'W', Items.WHEAT));
			var pages = book.get(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT);
			t.check(book.is(Items.WRITTEN_BOOK) && pages != null && pages.pages().size() == 10, "the cookbook can be crafted", book);
			t.done(helper);
		});
	}

	/** All but the old fridge and freezer. */
	@GameTest
	public void everythingIsInTheCreativeMenu(GameTestHelper helper) {
		Claims t = new Claims();
		ServerLevel level = helper.getLevel();
		CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(LivingFurniture.id("furniture"));
		tab.buildContents(new CreativeModeTab.ItemDisplayParameters(level.enabledFeatures(), true, level.registryAccess()));
		t.check(tab.getDisplayItems().size() == ModBlocks.ALL.size() - 2, "all are in the creative menu", tab.getDisplayItems().size() + " of " + ModBlocks.ALL.size());
		t.done(helper);
	}
}
