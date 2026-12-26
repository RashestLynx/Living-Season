import { ItemStack } from "@minecraft/server";

/** Sinks fill buckets and bottles. */
const FULL = { "minecraft:bucket": ["minecraft:water_bucket", "bucket.fill_water"], "minecraft:glass_bottle": ["minecraft:potion", "bottle.fill"] };

export function register(registry) {
  registry.registerCustomComponent("lf:tap", {
    onPlayerInteract({ block, player, dimension }) {
      const slot = player?.getComponent("minecraft:equippable")?.getEquipmentSlot("Mainhand"), [full, sound] = FULL[slot?.typeId] ?? [];
      if (!full) return;
      const one = new ItemStack(full, 1);
      if (player.getGameMode() === "Creative") player.getComponent("minecraft:inventory").container.addItem(one);
      else if (slot.amount > 1) {
        slot.amount--;
        const left = player.getComponent("minecraft:inventory").container.addItem(one);
        if (left) dimension.spawnItem(left, player.location);
      } else slot.setItem(one);
      dimension.playSound(sound, block.center());
    },
  });
}
