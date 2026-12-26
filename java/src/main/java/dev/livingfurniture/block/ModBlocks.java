package dev.livingfurniture.block;

import dev.livingfurniture.LivingFurniture;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public class ModBlocks {
	/** In the order of the creative tab. */
	public static final List<Block> ALL = new ArrayList<>();
	private static final List<Block> NIGHTSTANDS = new ArrayList<>();
	private static final Map<DyeColor, Block> COUCHES = new EnumMap<>(DyeColor.class);
	private static final List<DyeColor> COLORS = List.of(DyeColor.WHITE, DyeColor.LIGHT_GRAY, DyeColor.GRAY, DyeColor.BLACK, DyeColor.BROWN, DyeColor.RED, DyeColor.ORANGE, DyeColor.YELLOW,
		DyeColor.LIME, DyeColor.GREEN, DyeColor.CYAN, DyeColor.LIGHT_BLUE, DyeColor.BLUE, DyeColor.PURPLE, DyeColor.MAGENTA, DyeColor.PINK);
	private static final List<String> WOODS = List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak", "bamboo", "crimson", "warped");

	private static final Properties COLD = Properties.of().mapColor(MapColor.QUARTZ).strength(2.5F, 6).sound(SoundType.IRON).noOcclusion()
		.lightLevel(s -> s.getValue(StorageBlock.OPEN) ? 8 : 0).pushReaction(PushReaction.BLOCK);

	static {
		for (DyeColor c : COLORS) COUCHES.put(c, register(c.getName() + "_couch", CouchBlock::new, Properties.of().mapColor(c).strength(1).sound(SoundType.WOOL).noOcclusion().ignitedByLava()));
		for (String w : WOODS) register(w + "_chair", ChairBlock::new, wood(w));
		for (String w : WOODS) register(w + "_table", p -> new TableBlock(p, 13, 16, 3), wood(w));
		for (String w : WOODS) register(w + "_coffee_table", p -> new TableBlock(p, 6, 8, 2), wood(w));
		for (String w : WOODS) NIGHTSTANDS.add(register(w + "_nightstand", NightstandBlock::new, wood(w).pushReaction(PushReaction.BLOCK)));
	}

	public static final Block LAMP = register("lamp", p -> new LightBlock(p, false), Properties.of().mapColor(MapColor.SAND).strength(1).sound(SoundType.WOOL).noOcclusion().lightLevel(LightBlock::light));

	static {
		for (String m : List.of("iron", "golden", "copper"))
			register(m + "_chandelier", p -> new LightBlock(p, true), Properties.of().mapColor(MapColor.METAL).strength(1.5F, 6).sound(SoundType.CHAIN).noOcclusion().lightLevel(LightBlock::light).pushReaction(PushReaction.DESTROY));
	}

	/** Not in ALL: it has no item. */
	public static final Block GLOW = Blocks.register(ResourceKey.create(Registries.BLOCK, LivingFurniture.id("glow")), GlowBlock::new,
		Properties.of().replaceable().strength(-1, 3600000).noLootTable().noCollision().noOcclusion().lightLevel(s -> 15).pushReaction(PushReaction.DESTROY));

	public static final Block FRIDGE = register("fridge", FridgeBlock::new, COLD);
	public static final Block FREEZER = register("freezer", FreezerBlock::new, COLD);

	public static final BlockEntityType<StorageEntity> STORAGE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, LivingFurniture.id("storage"),
		FabricBlockEntityTypeBuilder.create(StorageEntity::new, stores()).build());

	private static final ResourceKey<EntityType<?>> SEAT_KEY = ResourceKey.create(Registries.ENTITY_TYPE, LivingFurniture.id("seat"));
	public static final EntityType<SeatEntity> SEAT = Registry.register(BuiltInRegistries.ENTITY_TYPE, SEAT_KEY,
		EntityType.Builder.<SeatEntity>of(SeatEntity::new, MobCategory.MISC).sized(0.01F, 0.01F).passengerAttachments(0F).noSummon().fireImmune().clientTrackingRange(10).build(SEAT_KEY));

	public static Block couch(DyeColor c) {
		return COUCHES.get(c);
	}

	private static Block[] stores() {
		List<Block> all = new ArrayList<>(NIGHTSTANDS);
		all.add(FRIDGE);
		all.add(FREEZER);
		return all.toArray(Block[]::new);
	}

	/** Nether wood does not burn. */
	private static Properties wood(String name) {
		Properties p = Properties.of().mapColor(MapColor.WOOD).strength(1.5F, 3).sound(name.equals("crimson") || name.equals("warped") ? SoundType.NETHER_WOOD : SoundType.WOOD).noOcclusion();
		return name.equals("crimson") || name.equals("warped") ? p : p.ignitedByLava();
	}

	private static Block register(String name, Function<Properties, Block> factory, Properties props) {
		Block b = Blocks.register(ResourceKey.create(Registries.BLOCK, LivingFurniture.id(name)), factory, props);
		ALL.add(b);
		return b;
	}

	public static void init() {
		ALL.forEach(Items::registerBlock);
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, LivingFurniture.id("furniture"), FabricItemGroup.builder().title(Component.translatable("itemGroup.living_furniture"))
			.icon(() -> new ItemStack(BuiltInRegistries.ITEM.getValue(LivingFurniture.id("red_couch")))).displayItems((params, out) -> ALL.stream().filter(b -> !retired(b)).forEach(out::accept)).build());
	}

	/** The seasons have a fridge and a freezer of their own. These are not offered any more, but those already in a world stay. */
	public static boolean retired(Block b) {
		return b == FRIDGE || b == FREEZER;
	}
}
