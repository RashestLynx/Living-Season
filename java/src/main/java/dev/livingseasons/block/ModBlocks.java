package dev.livingseasons.block;

import dev.livingseasons.LivingSeasons;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.function.Function;

public class ModBlocks {
	public static final Block LEAF_PILE = register("leaf_pile", LeafPileBlock::new, Properties.of().mapColor(MapColor.COLOR_ORANGE)
		.replaceable().forceSolidOff().noOcclusion().noCollision().strength(0.1F).sound(SoundType.GRASS).ignitedByLava().pushReaction(PushReaction.DESTROY));
	/** A snow layer with a tuft of grass still poking out of it. */
	public static final Block SNOWY_GRASS = register("snowy_grass", SnowyGrassBlock::new, Properties.of().mapColor(MapColor.SNOW)
		.replaceable().forceSolidOff().randomTicks().strength(0.1F).sound(SoundType.SNOW).noLootTable().pushReaction(PushReaction.DESTROY));
	public static final Block THIN_ICE = register("thin_ice", ThinIceBlock::new, Properties.of().mapColor(MapColor.ICE)
		.friction(0.98F).strength(0.2F).sound(SoundType.GLASS).noOcclusion().noLootTable());
	public static final Block GLACIER = register("glacier", GlacierBlock::new, Properties.of().mapColor(MapColor.ICE)
		.friction(0.98F).strength(0.8F).sound(SoundType.GLASS).noLootTable());
	/** Not solid to the game's height maps, like snow, so the land under a dune can always be found. */
	public static final Block DUNE_SAND = register("dune_sand", DuneSandBlock::new, Properties.of().mapColor(MapColor.SAND)
		.forceSolidOff().strength(0.5F).sound(SoundType.SAND));
	public static final Block FLOODWATER = register("floodwater", FloodwaterBlock::new, Properties.of().mapColor(MapColor.WATER)
		.replaceable().forceSolidOff().noCollision().strength(100F).noLootTable().sound(SoundType.EMPTY).pushReaction(PushReaction.DESTROY));
	public static final Block WILDFIRE = register("wildfire", WildfireBlock::new, Properties.of().mapColor(MapColor.FIRE)
		.replaceable().noCollision().instabreak().lightLevel(s -> 15).sound(SoundType.WOOL).noLootTable().pushReaction(PushReaction.DESTROY));
	public static final Block BURNED_GROUND = register("burned_ground", BurnedGroundBlock::new, Properties.of().mapColor(MapColor.TERRACOTTA_BLACK)
		.strength(0.5F).sound(SoundType.GRAVEL));

	public static final Block HELD_LIGHT = register("held_light", HeldLightBlock::new, Properties.of()
		.replaceable().forceSolidOff().noCollision().instabreak().noOcclusion().lightLevel(s -> 14).noLootTable().sound(SoundType.EMPTY).pushReaction(PushReaction.DESTROY));

	private static final Properties COLD = Properties.of().mapColor(MapColor.QUARTZ).strength(2.5F, 6).sound(SoundType.IRON).noOcclusion()
		.lightLevel(s -> s.getValue(ColdBoxBlock.OPEN) ? 8 : 0).pushReaction(PushReaction.BLOCK);
	public static final Block FRIDGE = register("fridge", FridgeBlock::new, COLD);
	public static final Block FREEZER = register("freezer", FreezerBlock::new, COLD);
	public static final BlockEntityType<ColdBoxEntity> COLD_BOX = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, LivingSeasons.id("cold_box"),
		FabricBlockEntityTypeBuilder.create(ColdBoxEntity::new, FRIDGE, FREEZER).build());

	public static final Block HEATER = register("heater", HeaterBlock::new, Properties.of().mapColor(MapColor.COLOR_GRAY).strength(2.5F, 6).sound(SoundType.IRON).noOcclusion()
		.lightLevel(s -> s.getValue(HeaterBlock.LIT) ? 14 : 0).pushReaction(PushReaction.BLOCK));
	public static final BlockEntityType<HeaterEntity> HEATER_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, LivingSeasons.id("heater"),
		FabricBlockEntityTypeBuilder.create(HeaterEntity::new, HEATER).build());

	/** Leaves that turn and drop in fall. */
	public static final TagKey<Block> DECIDUOUS = tag("deciduous_leaves");
	/** Plants that do not grow while it is winter. */
	public static final TagKey<Block> WINTER_DORMANT = tag("winter_dormant");
	/** Roofing strong enough to hold any amount of snow. */
	public static final TagKey<Block> SNOW_PROOF_ROOF = tag("snow_proof_roof");
	/** Natural ground, never treated as a roof. */
	public static final TagKey<Block> NATURAL_GROUND = tag("natural_ground");

	private static TagKey<Block> tag(String name) {
		return TagKey.create(Registries.BLOCK, LivingSeasons.id(name));
	}

	private static Block register(String name, Function<Properties, Block> factory, Properties props) {
		return Blocks.register(ResourceKey.create(Registries.BLOCK, LivingSeasons.id(name)), factory, props);
	}

	public static void init() {
		Items.registerBlock(LEAF_PILE);
		Items.registerBlock(THIN_ICE);
		Items.registerBlock(GLACIER);
		Items.registerBlock(BURNED_GROUND);
		Items.registerBlock(DUNE_SAND);
		Items.registerBlock(FRIDGE);
		Items.registerBlock(FREEZER);
		Items.registerBlock(HEATER);
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(e -> {
			e.accept(FRIDGE);
			e.accept(FREEZER);
			e.accept(HEATER);
		});
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.NATURAL_BLOCKS).register(e -> {
			e.accept(LEAF_PILE);
			e.accept(THIN_ICE);
			e.accept(GLACIER);
			e.accept(BURNED_GROUND);
			e.accept(DUNE_SAND);
		});
	}
}
