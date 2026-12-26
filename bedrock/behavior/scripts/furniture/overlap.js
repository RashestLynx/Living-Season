import { ItemStack } from "@minecraft/server";

/**
 * Living Furniture was a pack of its own once, with its own fridge and freezer. They turn into those of the seasons the
 * moment somebody has one. What stands in the world already stays as it is.
 */
const TWINS = { "lf:fridge": "ls:fridge", "lf:freezer": "ls:freezer" };

function twin(item) {
  const id = TWINS[item?.typeId];
  if (!id) return undefined;
  try {
    const other = new ItemStack(id, item.amount);
    other.nameTag = item.nameTag;
    return other;
  } catch (e) {
    // No Living Seasons here, or one from before it had them.
    return undefined;
  }
}

export function got(player, slot, item) {
  if (!(item?.typeId in TWINS) || !player.isValid) return;
  const c = player.getComponent("minecraft:inventory")?.container, there = c?.getItem(slot);
  const other = twin(there);
  if (other) c.setItem(slot, other);
}

/** Somebody who had them from before. */
export function joined(player) {
  const c = player.getComponent("minecraft:inventory")?.container;
  for (let i = 0; c && i < c.size; i++) got(player, i, c.getItem(i));
}
