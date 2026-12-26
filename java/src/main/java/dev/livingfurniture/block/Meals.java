package dev.livingfurniture.block;

import dev.livingdeer.LivingDeer;
import dev.livingfurniture.LivingFurniture;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/** What the stove makes of things that lie in it together. */
public class Meals {
	/** So many of any of these. */
	public record Need(int count, Item... any) {
		boolean is(ItemStack s) {
			for (Item i : any) if (s.is(i)) return true;
			return false;
		}
	}

	public record Meal(Item dish, List<Need> needs) {
	}

	/** The bigger ones come first. */
	public static final List<Meal> ALL = List.of(
		meal("chocolate_cake", 12, 0.6F, new Need(2, Items.COCOA_BEANS), new Need(2, Items.WHEAT), new Need(1, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG), new Need(1, Items.SUGAR)),
		meal("carrot_cake", 12, 0.7F, new Need(2, Items.CARROT), new Need(1, Items.WHEAT), new Need(1, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG), new Need(1, Items.SUGAR)),
		meal("pancakes", 10, 0.7F, new Need(2, Items.WHEAT), new Need(1, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG), new Need(1, Items.SUGAR)),
		meal("pizza", 14, 0.8F, new Need(2, Items.WHEAT), new Need(1, Items.BEETROOT), new Need(1, Items.PORKCHOP)),
		meal("apple_pie", 10, 0.6F, new Need(2, Items.APPLE), new Need(1, Items.WHEAT), new Need(1, Items.SUGAR)),
		meal("berry_pie", 9, 0.6F, new Need(2, Items.SWEET_BERRIES), new Need(1, Items.WHEAT), new Need(1, Items.SUGAR)),
		meal("brownies", 9, 0.6F, new Need(2, Items.COCOA_BEANS), new Need(1, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG), new Need(1, Items.SUGAR)),
		meal("bacon_and_eggs", 12, 0.9F, new Need(2, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG), new Need(1, Items.PORKCHOP)),
		meal("steak_and_potatoes", 14, 0.9F, new Need(1, Items.BEEF), new Need(2, Items.POTATO)),
		meal("chicken_dinner", 13, 0.9F, new Need(1, Items.CHICKEN), new Need(1, Items.CARROT), new Need(1, Items.POTATO)),
		meal("venison_roast", 13, 0.9F, new Need(1, LivingDeer.VENISON), new Need(1, Items.CARROT), new Need(1, Items.SWEET_BERRIES)),
		meal("fish_and_chips", 12, 0.8F, new Need(1, Items.COD), new Need(2, Items.POTATO)),
		meal("omelet", 9, 0.8F, new Need(2, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG), new Need(1, Items.BROWN_MUSHROOM)),
		meal("roasted_vegetables", 10, 0.8F, new Need(1, Items.CARROT), new Need(1, Items.POTATO), new Need(1, Items.BEETROOT)),
		meal("shepherds_pie", 13, 0.9F, new Need(1, Items.MUTTON), new Need(2, Items.POTATO)),
		meal("meat_pie", 14, 0.9F, new Need(1, Items.BEEF), new Need(1, Items.POTATO), new Need(1, Items.WHEAT)),
		meal("chicken_pot_pie", 13, 0.9F, new Need(1, Items.CHICKEN), new Need(1, Items.CARROT), new Need(1, Items.WHEAT)),
		meal("salmon_rolls", 11, 0.8F, new Need(1, Items.SALMON), new Need(1, Items.KELP), new Need(1, Items.WHEAT)),
		meal("french_toast", 10, 0.7F, new Need(1, Items.BREAD), new Need(1, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG), new Need(1, Items.SUGAR)),
		meal("berry_muffin", 8, 0.6F, new Need(1, Items.SWEET_BERRIES), new Need(1, Items.WHEAT), new Need(1, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG)),
		meal("glow_berry_muffin", 8, 0.6F, new Need(1, Items.GLOW_BERRIES), new Need(1, Items.WHEAT), new Need(1, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG)),
		meal("chocolate_donut", 8, 0.5F, new Need(1, Items.COCOA_BEANS), new Need(1, Items.WHEAT), new Need(1, Items.SUGAR)),
		meal("pumpkin_bread", 11, 0.7F, new Need(1, Items.PUMPKIN), new Need(2, Items.WHEAT)),
		meal("burger", 14, 0.9F, new Need(1, Items.BEEF), new Need(1, Items.BREAD)),
		meal("chicken_sandwich", 12, 0.8F, new Need(1, Items.CHICKEN), new Need(1, Items.BREAD)),
		meal("ham_sandwich", 13, 0.8F, new Need(1, Items.PORKCHOP), new Need(1, Items.BREAD)));

	private static Meal meal(String name, int nutrition, float saturation, Need... needs) {
		Item dish = Items.registerItem(ResourceKey.create(Registries.ITEM, LivingFurniture.id(name)), Item::new, new Item.Properties().food(new FoodProperties.Builder().nutrition(nutrition).saturationModifier(saturation).build()));
		return new Meal(dish, List.of(needs));
	}
}
