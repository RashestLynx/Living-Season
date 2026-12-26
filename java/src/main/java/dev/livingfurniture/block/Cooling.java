package dev.livingfurniture.block;

import dev.livingseasons.world.Spoilage;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Every piece of food carries the moment it spoils. This moves that moment for food in the cold. */
class Cooling {
	/** Below this many ticks the food is left alone, so it does not change under the hands of whoever looks at it. */
	private static final int LEAST = 40;

	/** Brings the dates up to date. Returns when that was, for the next time. */
	static long settle(List<ItemStack> items, long looked, int slower) {
		long t = Spoilage.now;
		if (looked < 0 || looked > t) return t;
		if (t - looked <= LEAST) return looked;
		long back = (t - looked) * (slower - 1) / slower;
		for (ItemStack s : items) {
			Long until = s.get(Spoilage.SPOILS);
			if (until != null) s.set(Spoilage.SPOILS, Math.min(until + back, t + Math.max(Spoilage.life(s), 1)));
		}
		return t;
	}
}
