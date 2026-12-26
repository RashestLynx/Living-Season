package dev.livingdeer;

import java.util.function.Function;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;

public class LivingDeer implements ModInitializer {
	public static final String ID = "deermod";

	public static final TagKey<Item> DEER_FOOD = TagKey.create(Registries.ITEM, id("deer_food"));
	public static final TagKey<Item> REINDEER_FOOD = TagKey.create(Registries.ITEM, id("reindeer_food"));
	public static final TagKey<Biome> SPAWNS_DEER = TagKey.create(Registries.BIOME, id("spawns_deer"));
	public static final TagKey<Biome> SPAWNS_REINDEER = TagKey.create(Registries.BIOME, id("spawns_reindeer"));

	public static final EntityType<Deer> DEER = entity("deer",
		EntityType.Builder.of(Deer::new, MobCategory.CREATURE).sized(0.9F, 1.4F).eyeHeight(1.45F).clientTrackingRange(10));
	public static final EntityType<Reindeer> REINDEER = entity("reindeer",
		EntityType.Builder.of(Reindeer::new, MobCategory.CREATURE).sized(1.3F, 1.6F).eyeHeight(1.6F).passengerAttachments(1.4F).clientTrackingRange(10));

	// Same food values as beef and steak.
	public static final Item VENISON = item("venison", Item::new,
		new Item.Properties().food(new FoodProperties.Builder().nutrition(3).saturationModifier(0.3F).build()));
	public static final Item COOKED_VENISON = item("cooked_venison", Item::new,
		new Item.Properties().food(new FoodProperties.Builder().nutrition(8).saturationModifier(0.8F).build()));
	public static final Item DEER_SPAWN_EGG = item("deer_spawn_egg", SpawnEggItem::new,
		new Item.Properties().spawnEgg(DEER));
	public static final Item REINDEER_SPAWN_EGG = item("reindeer_spawn_egg", SpawnEggItem::new,
		new Item.Properties().spawnEgg(REINDEER));

	public static Identifier id(final String path) {
		return Identifier.fromNamespaceAndPath(ID, path);
	}

	private static <T extends Entity> EntityType<T> entity(final String name, final EntityType.Builder<T> builder) {
		ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, id(name));
		return Registry.register(BuiltInRegistries.ENTITY_TYPE, key, builder.build(key));
	}

	private static Item item(final String name, final Function<Item.Properties, Item> factory, final Item.Properties properties) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(properties.setId(key)));
	}

	/** The game only teaches dispensers about its own eggs. */
	private static class SpawnEggDispenseBehavior extends DefaultDispenseItemBehavior {
		@Override
		public ItemStack execute(final BlockSource source, final ItemStack stack) {
			Direction facing = source.state().getValue(DispenserBlock.FACING);
			EntityType<?> type = ((SpawnEggItem) stack.getItem()).getType(stack);
			if (type != null && type.spawn(source.level(), stack, null, source.pos().relative(facing), EntitySpawnReason.DISPENSER, facing != Direction.UP, false) != null) {
				stack.shrink(1);
				source.level().gameEvent(null, GameEvent.ENTITY_PLACE, source.pos());
			}

			return stack;
		}
	}

	@Override
	public void onInitialize() {
		FabricDefaultAttributeRegistry.register(DEER, Deer.createAttributes());
		FabricDefaultAttributeRegistry.register(REINDEER, Reindeer.createAttributes());
		SpawnPlacements.register(DEER, SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Animal::checkAnimalSpawnRules);
		SpawnPlacements.register(REINDEER, SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Reindeer::checkSpawnRules);
		DispenserBlock.registerBehavior(DEER_SPAWN_EGG, new SpawnEggDispenseBehavior());
		DispenserBlock.registerBehavior(REINDEER_SPAWN_EGG, new SpawnEggDispenseBehavior());

		// Cows are weight 8 in groups of 4. Reindeer are weight 1 and always alone.
		BiomeModifications.addSpawn(BiomeSelectors.tag(SPAWNS_DEER), MobCategory.CREATURE, DEER, 10, 2, 4);
		BiomeModifications.addSpawn(BiomeSelectors.tag(SPAWNS_REINDEER), MobCategory.CREATURE, REINDEER, 1, 1, 1);

		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FOOD_AND_DRINKS)
			.register(tab -> tab.addAfter(Items.COOKED_BEEF, VENISON, COOKED_VENISON));
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.SPAWN_EGGS)
			.register(tab -> tab.addAfter(Items.COW_SPAWN_EGG, DEER_SPAWN_EGG, REINDEER_SPAWN_EGG));
	}
}
