import { ButtonState, InputButton, system, world } from "@minecraft/server";

/**
 * A ridden reindeer walks until its rider jumps, and walks again once it lands. Bedrock's data files cannot see the jump
 * button, so that part lives here.
 */
const REINDEER = "deermod:reindeer";
const TAKEOFF_TICKS = 10; // time to get clear of the ground before landing counts
const LANDING_GAP = 0.3; // blocks between hooves and ground

const flights = new Map(); // reindeer id -> { reindeer, rider, since }

const mountOf = (player) => {
  const mount = player.getComponent("minecraft:riding")?.entityRidingOn;
  return mount?.isValid && mount.typeId === REINDEER ? mount : undefined;
};
const isFlying = (reindeer) => reindeer.hasComponent("minecraft:can_fly");
const isJumping = (player) => player.inputInfo.getButtonState(InputButton.Jump) === ButtonState.Pressed;

// isOnGround is unreliable while hovering, so measure the gap to solid ground under the body and each corner.
function nearGround({ location: { x, y, z }, dimension }) {
  const start = 0.1;
  return [[0, 0], [0.5, 0.5], [0.5, -0.5], [-0.5, 0.5], [-0.5, -0.5]].some(([dx, dz]) => {
    // maxDistance works in whole blocks, so look 2 down and compare heights.
    const hit = dimension.getBlockFromRay({ x: x + dx, y: y + start, z: z + dz }, { x: 0, y: -1, z: 0 },
      { maxDistance: 2, includePassableBlocks: false, includeLiquidBlocks: false });
    if (!hit) return false;
    const top = hit.block.y + (hit.faceLocation.y || 1); // a full block's top face reads as 0
    const gap = y - top;
    return gap >= -start && gap <= LANDING_GAP; // a higher top means the ray began inside a wall
  });
}

world.afterEvents.playerButtonInput.subscribe(({ player, button, newButtonState }) => {
  if (button !== InputButton.Jump || newButtonState !== ButtonState.Pressed) return;
  const reindeer = mountOf(player);
  if (reindeer && !isFlying(reindeer)) reindeer.triggerEvent("deermod:take_off");
});

export function tick() {
  if (system.currentTick % 2) return;
  for (const player of world.getAllPlayers()) {
    const reindeer = mountOf(player);
    if (reindeer && isFlying(reindeer) && !flights.has(reindeer.id)) flights.set(reindeer.id, { reindeer, rider: player, since: system.currentTick });
  }
  for (const [id, { reindeer, rider, since }] of flights) {
    if (!rider.isValid || !reindeer.isValid || mountOf(rider)?.id !== id || !isFlying(reindeer)) flights.delete(id);
    else if (system.currentTick - since >= TAKEOFF_TICKS && !isJumping(rider) && nearGround(reindeer)) {
      reindeer.triggerEvent("deermod:land");
      flights.delete(id);
    }
  }
}
