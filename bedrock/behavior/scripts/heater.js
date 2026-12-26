import { system } from "@minecraft/server";
import * as W from "./world.js";
import { later } from "./later.js";
import { config } from "./config.js";
import { beside, LEFT, RIGHT } from "./fridge.js";

/**
 * A stove for indoors. It burns coal, and under a roof it warms far more of a house than a campfire does. Two side by
 * side become one long heater that reaches farther. Each half burns its own coal and helps the other out when it is empty.
 */
export const HEATER = "ls:heater";
const LIT = "ls:lit", SIDE = "ls:side", FACING = "minecraft:cardinal_direction";
/** Ticks one coal burns, by how hard winter is, how many fit, and what each fuel is worth. */
const COAL = [24000, 48000, 24000, 12000], MOST = 9;
const FUEL = { "minecraft:coal": 1, "minecraft:charcoal": 1, "minecraft:coal_block": 9 };
/** How far it warms indoors, sideways and up or down. Out in the wind no farther than a campfire. */
export const INDOORS = [8, 14], UP = [4, 6], OUTDOORS = [3, 5];

const keyOf = (b) => (b.dimension.id === "minecraft:overworld" ? "" : b.dimension.id + " ") + `${b.x},${b.y},${b.z}`;
/** Ticks of fuel left in each. Kept in the world. */
let fuel, dirty = false;
const all = () => (fuel ??= new Map(W.reminder("heaters") ?? []));
/** Those that burn in the overworld right now: where, whether indoors, and when they last said so. */
const hot = new Map();

function set(key, left) {
  if (left > 0) all().set(key, Math.round(left));
  else all().delete(key);
  dirty = true;
}

export function saveHeaters() {
  if (!dirty) return;
  dirty = false;
  W.remind("heaters", [...all()]);
}

/** The other half of a long heater. */
function otherOf(b) {
  const side = b.permutation.getState(SIDE);
  if (side !== LEFT && side !== RIGHT) return undefined;
  const o = b.dimension.getBlock(beside(b, b.permutation.getState(FACING), side));
  return o?.typeId === HEATER && o.permutation.getState(SIDE) === (side === LEFT ? RIGHT : LEFT) && o.permutation.getState(FACING) === b.permutation.getState(FACING) ? o : undefined;
}

/** An empty half gets half of what the other one has. */
function share(b, o) {
  const a = keyOf(b), c = keyOf(o), have = all().get(a) ?? 0, half = Math.floor((all().get(c) ?? 0) / 2);
  if (have > 20 || half < 20) return;
  set(a, have + half);
  set(c, all().get(c) - half);
}

/** How long it goes on burning. */
const lasts = (b, o) => ((all().get(keyOf(b)) ?? 0) + (o ? (all().get(keyOf(o)) ?? 0) : 0)) / (o ? 2 : 1);

function light(b, on) {
  if (b.permutation.getState(LIT) === on) return;
  b.setPermutation(b.permutation.withState(LIT, on));
  if (b.dimension.id === "minecraft:overworld") W.forgetNear(b.x, b.z, 3);
  if (!on) hot.delete(keyOf(b));
}

function glow(b) {
  if (b.dimension.id !== "minecraft:overworld") return;
  const { x, y, z } = b;
  hot.set(keyOf(b), { x, y, z, two: otherOf(b) ? 1 : 0, roof: W.roofOver({ x, y, z }), at: system.currentTick });
}

export function register(registry) {
  registry.registerCustomComponent("ls:heater", {
    onTick({ block }) {
      const other = otherOf(block), side = block.permutation.getState(SIDE);
      // Its other half was taken away by something other than a player. One in a chunk that is not there may well still stand.
      if (side && !other && block.dimension.getBlock(beside(block, block.permutation.getState(FACING), side))) block.setPermutation(block.permutation.withState(SIDE, 0));
      if (!block.permutation.getState(LIT)) return;
      if (other) share(block, other);
      const key = keyOf(block), left = (all().get(key) ?? 0) - 20;
      set(key, left);
      if (left > 0) return glow(block);
      light(block, false);
      if (other) light(other, false);
      block.dimension.playSound("random.fizz", block.center(), { volume: 0.4 });
    },
  });
}

/** Is a heater warming this spot? Farther away than a campfire reaches it takes a roof over both. */
export function warms({ x, y, z }, indoors) {
  for (const [key, h] of hot) {
    if (system.currentTick - h.at > 60) {
      hot.delete(key);
      continue;
    }
    const far = Math.hypot(h.x + 0.5 - x, h.z + 0.5 - z), high = Math.abs(h.y - y);
    if ((far <= OUTDOORS[h.two] + 0.5 && high <= 2.5) || (h.roof && far <= INDOORS[h.two] + 0.5 && high <= UP[h.two] + 0.5 && indoors())) return true;
  }
  return false;
}

const minutes = (ticks) => `${Math.max(1, Math.round(ticks / 1200))} minute${Math.round(ticks / 1200) > 1 ? "s" : ""}`;

/** Fuel goes in, or an empty hand turns it on and off. Whether the click was ours. */
export function tend({ player, block, itemStack, isFirstEvent }) {
  if (block.typeId !== HEATER || player.isSneaking) return false;
  const worth = FUEL[itemStack?.typeId];
  if (itemStack && !worth) return false;
  if (isFirstEvent === false) return true;
  const { dimension } = block, at = { x: block.x, y: block.y, z: block.z }, slot = player.selectedSlotIndex, id = itemStack?.typeId;
  later(0, () => {
    const b = dimension.getBlock(at);
    if (!player.isValid || b?.typeId !== HEATER) return;
    const o = otherOf(b), both = o ? [b, o] : [b], one = COAL[config.winterSurvival] ?? COAL[2];
    const tell = (t) => player.onScreenDisplay.setActionBar(t), lit = b.permutation.getState(LIT);
    if (worth) {
      // A block of coal fits into an empty one, and whatever was still glowing in there does not count.
      if (lasts(b, o) * both.length + worth * one >= (MOST * both.length + 1) * one) return tell(`No more fits. Fuel for about ${minutes(lasts(b, o))}.`);
      if (!pay(player, slot, id)) return;
      const [low] = both.map(keyOf).sort((p, q) => (all().get(p) ?? 0) - (all().get(q) ?? 0));
      set(low, (all().get(low) ?? 0) + worth * one);
      dimension.playSound("dig.stone", b.center(), { volume: 0.7, pitch: 0.7 });
    }
    if (lasts(b, o) <= 0) return tell("Empty. Fill it with coal or charcoal.");
    const on = worth ? true : !lit;
    if (on && o) {
      share(b, o);
      share(o, b);
    }
    for (const h of both) {
      light(h, on);
      if (on) glow(h);
    }
    if (on !== lit) dimension.playSound(on ? "fire.ignite" : "random.fizz", b.center(), { volume: 0.4 });
    saveHeaters();
    tell(`${on ? "On" : "Off"}. Fuel for about ${minutes(lasts(b, o))}.`);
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

/** A new one is empty, even where another stood before. Next to a single one that faces the same way it joins it. */
export function placedHeater(block) {
  if (block.typeId !== HEATER) return;
  if (all().has(keyOf(block))) set(keyOf(block), 0);
  const facing = block.permutation.getState(FACING);
  for (const side of [LEFT, RIGHT]) {
    const o = block.dimension.getBlock(beside(block, facing, side));
    if (o?.typeId !== HEATER || o.permutation.getState(SIDE) || o.permutation.getState(FACING) !== facing) continue;
    const lit = o.permutation.getState(LIT);
    block.setPermutation(block.permutation.withState(SIDE, side));
    o.setPermutation(o.permutation.withState(SIDE, side === LEFT ? RIGHT : LEFT));
    if (!lit) return;
    share(block, o);
    for (const h of [block, o]) {
      light(h, true);
      glow(h);
    }
    return;
  }
}

/** Taken away: the coal that was not burned yet falls out. Returns how many. */
export function brokenHeater(block, was) {
  if (was.type.id !== HEATER) return 0;
  const key = keyOf(block), n = Math.floor((all().get(key) ?? 0) / (COAL[config.winterSurvival] ?? COAL[2]));
  hot.delete(key);
  set(key, 0);
  const side = was.getState(SIDE), o = side && block.dimension.getBlock(beside(block, was.getState(FACING), side));
  if (o && o.typeId === HEATER && o.permutation.getState(SIDE)) o.setPermutation(o.permutation.withState(SIDE, 0));
  return n;
}
