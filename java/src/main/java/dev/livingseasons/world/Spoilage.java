package dev.livingseasons.world;

import com.mojang.serialization.Codec;
import dev.livingdeer.LivingDeer;
import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.block.ColdBoxEntity;
import dev.livingseasons.mixin.CompoundContainerAccessor;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/**
 * Food goes bad. Every piece carries the moment it spoils, so nothing has to be counted down. It gets that moment when
 * it first turns up in somebody's inventory or in a chest somebody opens; food nobody has touched yet stays fresh.
 * All food of one kind in sight shares one date, the average, so it always stacks.
 */
public class Spoilage {
	/** Ticks played in this world. The client's copy comes from the server. */
	public static volatile long now;
	public static final int DAY = 24000;
	/** On ice, food ages this many times slower. */
	public static final int ICE = 6;

	/** The moment, by {@link #now}, at which this goes bad. */
	public static final DataComponentType<Long> SPOILS = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, LivingSeasons.id("spoils"),
		DataComponentType.<Long>builder().persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG).build());
	/** When somebody last looked into this cold chest, fridge or freezer. */
	private static final AttachmentType<Long> LOOKED = AttachmentRegistry.createPersistent(LivingSeasons.id("looked"), Codec.LONG);

	public static final Item SPOILED = Items.registerItem(ResourceKey.create(Registries.ITEM, LivingSeasons.id("spoiled_food")), Bad::new, new Item.Properties()
		.food(new FoodProperties.Builder().nutrition(2).saturationModifier(0.1F).build(), Consumables.defaultFood()
			.onConsume(new ApplyStatusEffectsConsumeEffect(new MobEffectInstance(MobEffects.HUNGER, 600, 0), 0.8F)).build()));

	/** The chance that a bite of spoiled food makes you ill. */
	public static final float POISONED = 0.5F;

	/** Spoiled food. Half the time it gives food poisoning, which milk cures. */
	private static class Bad extends Item {
		Bad(Properties props) {
			super(props);
		}

		@Override
		public ItemStack finishUsingItem(ItemStack s, Level level, LivingEntity who) {
			if (!level.isClientSide() && who.getRandom().nextFloat() < POISONED) sicken(who);
			return super.finishUsingItem(s, level, who);
		}
	}

	/** Poison stops at half a heart, so this alone kills nobody. */
	public static void sicken(LivingEntity who) {
		who.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 300, 0));
		who.addEffect(new MobEffectInstance(MobEffects.POISON, 160, 0));
		if (who instanceof ServerPlayer p) p.displayClientMessage(Component.translatable("living_seasons.food.poisoning"), true);
	}

	/** Minecraft days each food keeps. 0 = for good. */
	private static final Map<Item, Integer> DAYS = new HashMap<>();
	private static final int OTHER = 8;

	private static void keeps(int days, Item... foods) {
		for (Item i : foods) DAYS.put(i, days);
	}

	static {
		keeps(3, Items.BEEF, Items.PORKCHOP, Items.CHICKEN, Items.MUTTON, Items.RABBIT, Items.COD, Items.SALMON, Items.TROPICAL_FISH, Items.PUFFERFISH, LivingDeer.VENISON);
		keeps(5, Items.SWEET_BERRIES, Items.GLOW_BERRIES, Items.MELON_SLICE, Items.MUSHROOM_STEW, Items.BEETROOT_SOUP, Items.RABBIT_STEW, Items.SUSPICIOUS_STEW);
		keeps(8, Items.COOKED_BEEF, Items.COOKED_PORKCHOP, Items.COOKED_CHICKEN, Items.COOKED_MUTTON, Items.COOKED_RABBIT, Items.COOKED_COD, Items.COOKED_SALMON, LivingDeer.COOKED_VENISON);
		keeps(10, Items.BREAD, Items.BAKED_POTATO, Items.PUMPKIN_PIE);
		keeps(20, Items.APPLE, Items.CARROT, Items.POTATO, Items.BEETROOT);
		keeps(40, Items.COOKIE);
		keeps(0, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_CARROT, Items.HONEY_BOTTLE, Items.DRIED_KELP, Items.CHORUS_FRUIT,
			Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.POISONOUS_POTATO, SPOILED);
	}

	public static void init() {
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FOOD_AND_DRINKS).register(e -> e.accept(SPOILED));
		// A chest on ice that is taken down: its food was cold until now.
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, s, be) -> {
			if (!level.isClientSide() && be instanceof Container c) settle(c);
			return true;
		});
	}

	/** Ticks this keeps when fresh, or 0 if it never spoils. */
	public static long life(ItemStack s) {
		if (s.isEmpty() || !s.has(DataComponents.FOOD)) return 0;
		return (long) DAYS.getOrDefault(s.getItem(), OTHER) * DAY;
	}

	static void tick(ServerPlayer p) {
		// Changing what is in the hand would interrupt a meal.
		if (p.tickCount % 20 != 0 || p.isCreative() || p.isSpectator() || !p.isAlive() || p.isUsingItem()) return;
		if (check(p.getInventory(), opened(p.containerMenu))) p.displayClientMessage(Component.translatable("living_seasons.food.gone"), true);
	}

	/** What the open window shows, if it is a place to keep things. */
	public static Set<Container> opened(AbstractContainerMenu menu) {
		Set<Container> found = Collections.newSetFromMap(new IdentityHashMap<>());
		if (menu instanceof ChestMenu || menu instanceof ShulkerBoxMenu || menu instanceof HopperMenu || menu instanceof DispenserMenu)
			for (Slot s : menu.slots) if (!(s.container instanceof Inventory)) found.add(s.container);
		return found;
	}

	/** Dates new food, throws out what is past its date. True if anything went bad. */
	public static boolean check(Container pockets, Collection<Container> chests) {
		boolean on = SeasonConfig.INSTANCE.foodSpoils, lost = false;
		for (Container c : chests) chill(c);
		List<Container> all = new ArrayList<>(chests);
		all.add(pockets);
		Map<Item, List<ItemStack>> kinds = new HashMap<>();
		List<Integer> fresh = new ArrayList<>();
		for (Container c : all) for (int i = 0; i < c.getContainerSize(); i++) {
			ItemStack s = c.getItem(i);
			if (s.isEmpty()) continue;
			long life = life(s);
			Long until = s.get(SPOILS);
			if (!on || life == 0) {
				if (until != null) {
					s.remove(SPOILS);
					c.setChanged();
				}
				continue;
			}
			if (until != null && until <= now) {
				c.setItem(i, new ItemStack(SPOILED, s.getCount()));
				lost = true;
				continue;
			}
			if (until == null && c == pockets) fresh.add(i);
			kinds.computeIfAbsent(s.getItem(), k -> new ArrayList<>()).add(s);
		}
		boolean changed = false;
		for (List<ItemStack> kind : kinds.values()) {
			double sum = 0;
			long count = 0;
			for (ItemStack s : kind) {
				sum += (double) s.getOrDefault(SPOILS, now + life(s)) * s.getCount();
				count += s.getCount();
			}
			long date = Math.round(sum / count);
			for (ItemStack s : kind) if (!Objects.equals(s.get(SPOILS), date)) {
				s.set(SPOILS, date);
				changed = true;
			}
		}
		for (int i : fresh) gather(pockets, i);
		if (changed || lost) for (Container c : all) c.setChanged();
		return lost;
	}

	/** Freshly picked food had no date yet and could not join the stack it belongs to. Now it can. */
	private static void gather(Container c, int from) {
		ItemStack s = c.getItem(from);
		for (int i = 0; i < c.getContainerSize() && !s.isEmpty(); i++) {
			ItemStack to = c.getItem(i);
			if (i == from || !ItemStack.isSameItemSameComponents(s, to)) continue;
			int n = Math.min(s.getCount(), to.getMaxStackSize() - to.getCount());
			if (n <= 0) continue;
			to.grow(n);
			s.shrink(n);
		}
		if (s.isEmpty()) c.setItem(from, ItemStack.EMPTY);
	}

	/** Brings the dates in a cold place up to date, before its food goes somewhere else. */
	public static void settle(Container c) {
		if (c instanceof BlockEntity b && b.hasAttached(LOOKED)) chill(c);
	}

	/** A fridge, a freezer or a chest on ice hands back most of the time that went by since somebody last looked into it. */
	private static void chill(Container c) {
		List<BlockEntity> parts = new ArrayList<>();
		if (c instanceof CompoundContainer) {
			var both = (CompoundContainerAccessor) c;
			if (both.livingSeasons$first() instanceof BlockEntity a) parts.add(a);
			if (both.livingSeasons$second() instanceof BlockEntity b) parts.add(b);
		} else if (c instanceof BlockEntity b) parts.add(b);
		if (parts.isEmpty()) return;
		int slower = 1;
		for (BlockEntity b : parts) {
			if (b instanceof ColdBoxEntity box) slower = Math.max(slower, box.slower());
			else if (b.getLevel() != null && onIce(b.getLevel(), b.getBlockPos())) slower = Math.max(slower, ICE);
		}
		boolean cold = slower > 1;
		Long looked = parts.getFirst().getAttached(LOOKED);
		for (BlockEntity b : parts) {
			if (cold) b.setAttached(LOOKED, now);
			else if (b.hasAttached(LOOKED)) b.removeAttached(LOOKED);
		}
		// While the chest is open its dates are left alone.
		if (!cold || looked == null || now - looked <= 40) return;
		long back = (now - looked) * (slower - 1) / slower;
		for (int i = 0; i < c.getContainerSize(); i++) {
			ItemStack s = c.getItem(i);
			Long until = s.get(SPOILS);
			if (until != null) s.set(SPOILS, Math.min(until + back, now + Math.max(life(s), 1)));
		}
	}

	public static boolean onIce(Level level, BlockPos pos) {
		for (Direction d : Direction.values()) {
			BlockState s = level.getBlockState(pos.relative(d));
			if (s.is(BlockTags.ICE) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW)) return true;
		}
		return false;
	}
}
