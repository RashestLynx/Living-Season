import { world, system, BlockPermutation } from "@minecraft/server";

/** Chairs and couches. Nobody can sit on a block, so a click puts an unseen seat there and the player on it. */
const SEAT = "lf:seat", FACING = "minecraft:cardinal_direction";
const FORWARD = { north: [0, -1, 180], south: [0, 1, 0], west: [-1, 0, 90], east: [1, 0, -90] };
const SIT_ON = /^lf:(.*_(chair|couch|armchair|stool|bench)|toilet|bathtub)$/;

/** The couch color in this player's hand, if it is a dye. */
const dye = (player) => player.getComponent("minecraft:equippable")?.getEquipment("Mainhand")?.typeId.match(/^minecraft:(.+)_dye$/)?.[1];

const riders = (seat) => seat.getComponent("minecraft:rideable")?.getRiders() ?? [];

export function register(registry) {
  registry.registerCustomComponent("lf:sit", {
    onPlayerInteract({ block, player, dimension }, { params }) {
      if (!player) return;
      // One click does one thing: whoever holds a dye colors the couch and does not sit down.
      if (/_(couch|armchair)$/.test(block.typeId) && dye(player)) return color(block, player);
      if (player.isSneaking || player.getComponent("minecraft:riding")) return;
      const { x, y, z } = block;
      const taken = dimension.getEntities({ type: SEAT, location: { x: x + 0.5, y: y + 0.5, z: z + 0.5 }, maxDistance: 0.6 });
      if (taken.some((s) => riders(s).length)) return;
      for (const s of taken) s.remove();
      const [dx, dz, yaw] = FORWARD[block.permutation.getState(FACING)] ?? FORWARD.north;
      const seat = dimension.spawnEntity(SEAT, { x: x + 0.5 + dx * 0.1, y: y + params.height / 16, z: z + 0.5 + dz * 0.1 });
      seat.setRotation({ x: 0, y: yaw });
      if (!seat.getComponent("minecraft:rideable")?.addRider(player)) seat.remove();
    },
  });
}

/** A click with a dye colors a couch or an armchair. */
function color(block, player) {
  const c = dye(player), id = `lf:${c}_${block.typeId.endsWith("_couch") ? "couch" : "armchair"}`;
  if (!c || block.typeId === id) return;
  block.setPermutation(BlockPermutation.resolve(id, block.permutation.getAllStates()));
  block.dimension.playSound("dig.cloth", block.center());
  if (player.getGameMode() === "Creative") return;
  const slot = player.getComponent("minecraft:equippable").getEquipmentSlot("Mainhand");
  if (slot.amount > 1) slot.amount--;
  else slot.setItem(undefined);
}

/** A seat goes when its sitter gets up, or when the chair under it is gone. */
export function tick() {
  if (system.currentTick % 10) return;
  for (const id of new Set(world.getAllPlayers().map((p) => p.dimension.id))) {
    for (const seat of world.getDimension(id).getEntities({ type: SEAT })) {
      let on;
      try {
        on = seat.dimension.getBlock(seat.location);
      } catch (e) {
        continue;
      }
      if (!riders(seat).length || (on && !SIT_ON.test(on.typeId))) seat.remove();
    }
  }
}
