import { now } from "./clock.js";
import { config } from "./config.js";
import * as W from "./world.js";
import { later } from "./later.js";
import { players } from "./engine.js";

/** Getting through the winter: the cold is always there, a fire needs wood, and there is little to hunt. */
export const LEVELS = ["Off", "Easy", "Normal", "Hard"];
/** By difficulty: seconds from warm to freezing out in the open by day with next to nothing on. */
const LASTS = [0, 600, 300, 150];
/** Ticks between half hearts once nothing is left, and how hungry the cold makes you each tick. */
const HURTS = [0, 160, 80, 40], HUNGRY = [0, 0.001, 0.002, 0.004];
/** Ticks one log burns. */
const LOG = [0, 24000, 12000, 6000];
/** Logs that fit on a fire, and what is left in a cold one that is lit without any. */
const LOGS = 8, EMBERS = 600;
/** Of the animals there would be, this many are there. */
const WILD = 0.25;
/** Animals this close to somebody were put there, not born wild: the game itself never puts any so near. */
const NEAR = 20;

export const CAMPFIRE = "minecraft:campfire";
const WOOD = /^minecraft:(stripped_)?[a-z_]+_(log|wood)$/;
const food = (...names) => new Set(names.map((n) => "minecraft:" + n));
const GRAIN = food("wheat"), SEEDS = food("wheat_seeds", "beetroot_seeds", "melon_seeds", "pumpkin_seeds", "torchflower_seeds", "pitcher_pod");
const BREEDS = {
  "minecraft:cow": GRAIN, "minecraft:mooshroom": GRAIN, "minecraft:sheep": GRAIN, "minecraft:goat": GRAIN,
  "minecraft:pig": food("carrot", "potato", "beetroot"), "minecraft:chicken": SEEDS,
  "minecraft:rabbit": food("carrot", "golden_carrot", "dandelion"), "deermod:deer": food("apple", "wheat", "carrot"),
};
const ANIMALS = new Set([...Object.keys(BREEDS), ...["horse", "donkey", "llama", "fox", "wolf", "armadillo"].map((n) => "minecraft:" + n)]);

/** 0 = off, 1 = easy, 2 = normal, 3 = hard. */
export const harsh = () => config.winterSurvival;
/** Winter at this place. Deserts, badlands, savannas and jungles have none. */
export const coldAt = (x, y, z) => now.clock.freezing(y) && (W.climate(x, y, z) & 3) > 0;

// ---------------------------------------------------------------- people

/** How much warmth one tick out there takes from somebody with nothing warm on. */
export function drain(p) {
  let by = 1 / (LASTS[harsh()] * 20);
  if (p.isInWater) by *= 5;
  if (!now.day) by *= 1.5;
  if (now.storm) by *= 1.3;
  return by;
}
export const hunger = () => HUNGRY[harsh()];
export const hurts = () => HURTS[harsh()];

// ---------------------------------------------------------------- fires

/** Where each fire is, what is left in it and when it was last looked at. It counts down only where the game runs. */
let fires, dirty = false;
const known = () => (fires ??= new Map(W.reminder("fires") ?? []));

function fuelOf(key, lit) {
  const f = known().get(key), left = f ? f[0] : LOG[harsh()];
  return lit && left <= 0 ? EMBERS : left;
}

function note(key, left) {
  const all = known();
  all.delete(key);
  all.set(key, [Math.round(left), now.food]);
  // The one nobody has been near for longest is forgotten first.
  if (all.size > 600) all.delete(all.keys().next().value);
  dirty = true;
}

/** Looked at every few seconds, as long as it is near somebody. A soul campfire needs no wood. */
export function burn({ x, y, z }, block) {
  if (!harsh() || !coldAt(x, y, z)) return;
  const key = `${x},${y},${z}`, lit = !block.permutation.getState("extinguished"), last = known().get(key)?.[1] ?? now.food, gone = now.food - last;
  const left = Math.max(0, fuelOf(key, lit) - (lit && gone < 1200 ? gone : 0));
  note(key, left);
  if (!lit || left > 0) return;
  W.sound("random.fizz", x, y, z, 0.6);
  block.setPermutation(block.permutation.withState("extinguished", true));
}

export function forgetFire({ x, y, z }) {
  if (known().delete(`${x},${y},${z}`)) dirty = true;
}

export function saveFires() {
  if (!dirty) return;
  dirty = false;
  W.remind("fires", [...known()]);
}

/** Winter is over everywhere: next year every fire starts afresh. */
export function springFires() {
  if (known().size) dirty = true;
  fires.clear();
  saveFires();
}

const minutes = (ticks, more = "more ") => `${Math.max(1, Math.round(ticks / 1200))} ${more}minute${Math.round(ticks / 1200) > 1 ? "s" : ""}`;

/** A log on the fire, or a look at it with an empty hand. Whether the click was ours. */
export function tendFire({ player, block, itemStack, isFirstEvent }) {
  if (!harsh() || block.typeId !== CAMPFIRE || player.isSneaking || block.dimension.id !== "minecraft:overworld" || !coldAt(block.x, block.y, block.z)) return false;
  const log = !!itemStack && WOOD.test(itemStack.typeId);
  if (itemStack && !log) return false;
  if (isFirstEvent === false) return true;
  const at = { x: block.x, y: block.y, z: block.z }, slot = player.selectedSlotIndex, id = itemStack?.typeId;
  later(0, () => {
    const b = W.block(at.x, at.y, at.z);
    if (!player.isValid || b?.typeId !== CAMPFIRE) return;
    const key = `${at.x},${at.y},${at.z}`, lit = !b.permutation.getState("extinguished"), one = LOG[harsh()];
    let left = fuelOf(key, lit);
    if (log && left + one > LOGS * one) return player.sendMessage(`No more logs fit. This fire burns for about ${minutes(left)}.`);
    if (log) {
      if (!pay(player, slot, id)) return;
      note(key, (left += one));
      saveFires();
      W.sound("dig.wood", at.x, at.y, at.z, 1, 0.8);
    }
    player.sendMessage(lit ? `This fire burns for about ${minutes(left)}. Add logs to keep it going.` : `There is wood here for about ${minutes(left, "")}. Light it with flint and steel.`);
  });
  return true;
}

function pay(player, slot, id) {
  if (player.getGameMode() === "Creative") return true;
  const bag = player.getComponent("minecraft:inventory")?.container, s = bag?.getItem(slot);
  if (s?.typeId !== id) return false;
  if (s.amount > 1) {
    s.amount--;
    bag.setItem(slot, s);
  } else bag.setItem(slot, undefined);
  return true;
}

// ---------------------------------------------------------------- animals

/** No young in winter. Pets and horses are not farm animals: they still take what they are given. */
export function refuses(player, target, itemStack) {
  if (!harsh() || !itemStack || !BREEDS[target.typeId]?.has(itemStack.typeId) || target.dimension.id !== "minecraft:overworld") return false;
  const { x, y, z } = target.location;
  if (target.getComponent("minecraft:is_baby") || !coldAt(Math.floor(x), Math.floor(y), Math.floor(z))) return false;
  later(0, () => player.isValid && player.sendMessage("Animals have no young in winter."));
  return true;
}

/** Most animals are somewhere warmer. Those already here, and yours above all, are left alone. Reindeer like it here. */
export function spawned(entity, cause) {
  if (!harsh() || cause !== "Spawned" || !ANIMALS.has(entity.typeId) || entity.dimension.id !== "minecraft:overworld") return;
  const { x, y, z } = entity.location;
  if (!coldAt(Math.floor(x), Math.floor(y), Math.floor(z)) || Math.random() < WILD) return;
  if (players().some((p) => Math.hypot(p.location.x - x, p.location.y - y, p.location.z - z) < NEAR)) return;
  later(0, () => entity.isValid && entity.remove());
}
