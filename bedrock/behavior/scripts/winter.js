import { saveHeaters } from "./heater.js";
import { system } from "@minecraft/server";
import { now } from "./clock.js";
import * as W from "./world.js";
import { BlockVolume } from "@minecraft/server";
import { players, awake } from "./engine.js";
import * as Survive from "./survive.js";

/**
 * Nothing grows in winter. Bedrock cannot be told to stop growing things, so the fields around each player are looked
 * over every few seconds, and whatever grew is set back to where it was.
 */
const FIELDS = ["wheat", "carrots", "potatoes", "beetroot", "torchflower_crop", "melon_stem", "pumpkin_stem", "sweet_berry_bush"].map((n) => "minecraft:" + n);
const SEEDS = new Set(["wheat_seeds", "beetroot_seeds", "melon_seeds", "pumpkin_seeds", "torchflower_seeds", "pitcher_pod", "carrot", "potato"].map((n) => "minecraft:" + n));
const BUSH = "minecraft:sweet_berry_bush", LOOKED_AT = [...FIELDS, Survive.CAMPFIRE];
/** Chunks around a player that are looked over, blocks up and down, and ticks before a chunk without crops gets another look. */
const AROUND = 4, TALL = 24, REST = 1200;
/** Which way a stem leans to its fruit. */
const LEAN = { 2: [0, -1], 3: [0, 1], 4: [-1, 0], 5: [1, 0] };
const grown = new Map(), empty = new Map();
let turn = 0, wintry = true;

const dormant = (x, y, z) => now.clock.dormant(y) && (W.climate(x, y, z) & 3) > 0;

/** Sowing on farmland, or bone meal on anything, while it is winter there. */
export function tooCold(block, item) {
  if (block.dimension.id !== "minecraft:overworld") return false;
  if (item !== "minecraft:bone_meal" && !(SEEDS.has(item) && (block.typeId === "minecraft:farmland" || block.typeId === W.FIELD))) return false;
  return block.typeId === W.FIELD || block.typeId === W.FROZEN_CROP || dormant(block.x, block.y, block.z);
}

export function tickWinter() {
  const here = players();
  if (!here.length) return;
  if (system.currentTick % 1200 === 0) {
    Survive.saveFires();
    saveHeaters();
  }
  if (!now.clock.dormant(319) && wintry) {
    wintry = false;
    Survive.springFires();
  }
  const side = AROUND * 2 + 1, n = turn++ % (side * side * here.length);
  const p = here[Math.floor(n / (side * side))], y = Math.floor(p.location.y);
  if (!now.clock.dormant(y + TALL)) {
    if (grown.size) grown.clear();
    empty.clear();
    return;
  }
  wintry = true;
  const i = n % (side * side), cx = (Math.floor(p.location.x) >> 4) + (i % side) - AROUND, cz = (Math.floor(p.location.z) >> 4) + Math.floor(i / side) - AROUND;
  const id = `${cx},${cz},${y >> 4}`;
  if (!awake.has(`${cx},${cz}`) || empty.get(id) > system.currentTick) return;
  if (!hold(cx * 16, y, cz * 16)) {
    if (empty.size > 5000) empty.clear();
    empty.set(id, system.currentTick + REST);
  }
}

/** Something was put down there: do not wait to look at it. */
export function lookAgain(x, z) {
  const near = `${x >> 4},${z >> 4},`;
  for (const id of empty.keys()) if (id.startsWith(near)) empty.delete(id);
}

/** Holds back the crops in one chunk. How many there are. */
export function hold(x0, y, z0) {
  let found = 0, area;
  try {
    area = W.dim.getBlocks(new BlockVolume({ x: x0, y: Math.max(-64, y - TALL), z: z0 }, { x: x0 + 15, y: Math.min(319, y + TALL), z: z0 + 15 }), { includeTypes: LOOKED_AT }, true);
  } catch (e) {
    return 1; // not loaded: look again soon
  }
  for (const at of area.getBlockLocationIterator()) {
    found++;
    const { x, z } = at, b = W.dim.getBlock(at);
    if (!b) continue;
    if (b.typeId === Survive.CAMPFIRE) {
      Survive.burn(at, b);
      continue;
    }
    const key = `${x},${at.y},${z}`, is = b.permutation, was = grown.get(key);
    if (!dormant(x, at.y, z)) {
      grown.delete(key);
      continue;
    }
    if (Survive.harsh() && is.type.id === BUSH && is.getState("growth") > 1) {
      const bare = is.withState("growth", 1);
      W.put(x, at.y, z, bare);
      grown.set(key, bare);
      continue;
    }
    if (!was || was.type.id !== is.type.id || is.getState("growth") < was.getState("growth")) {
      if (grown.size > 50000) grown.clear();
      grown.set(key, is);
      continue;
    }
    const lean = LEAN[is.getState("facing_direction")], fruited = lean && !LEAN[was.getState("facing_direction")];
    if (is.getState("growth") === was.getState("growth") && !fruited) continue;
    if (fruited && /^minecraft:(melon_block|pumpkin)$/.test(W.typeAt(x + lean[0], at.y, z + lean[1]))) W.clear(x + lean[0], at.y, z + lean[1]);
    W.put(x, at.y, z, was);
  }
  return found;
}
