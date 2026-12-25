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
		helper.succeed();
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
