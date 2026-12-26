import { world } from "@minecraft/server";
import * as W from "./world.js";
import { col, block, typeAt, perm, AIR, GRASS, DRY, LEAF, BURNED, NONE, rnd } from "./world.js";

/**
 * What a tornado does to the land, by category:
 * 1 strips fall leaves and some plants, and ruffles the water.
 * 2 strips every plant, and grass down to patches of bare dirt.
 * 3 also snaps small trees, takes the topsoil, and hollows the water two deep.
 * 4 fells most trees and digs two deep.
 * 5 fells them all and leaves a wide trench four deep.
 * Only natural land is touched: anything with something built on it or right beside it is left alone.
 */
const TRIES = [3, 5, 8, 12, 20], DIG = [0, 0, 1, 2, 4], DRAW = [1, 1, 2, 3, 5], LOGS = [0, 0, 10, 40, 200];
/** How wide a track of damage it leaves. */
export const TRACK = [5, 7, 9, 12, 16];
const AROUND = [[1, 0], [-1, 0], [0, 1], [0, -1], [2, 2], [2, -2], [-2, 2], [-2, -2], [3, 0], [-3, 0], [0, 3], [0, -3]];
const LOOSE = /^minecraft:(grass_block|dirt|coarse_dirt|dirt_with_roots|podzol|mycelium|mud|moss_block|pale_moss_block|sand|red_sand|gravel|clay|snow)$/;
const LAND = /^minecraft:(stone|granite|diorite|andesite|deepslate|tuff|calcite|sandstone|red_sandstone|terracotta|(white|orange|yellow|brown|red|light_gray)_terracotta|powder_snow|dripstone_block|magma|ice|packed_ice|blue_ice)$/;
const GROWN = /sapling$|propagule$|_flower|tulip$|vine|cocoa|bee_nest|web$|reeds$|sweet_berry|mushroom$|waterlily|leaves|kelp|seagrass|sea_pickle|hanging_moss|moss_carpet|resin_clump/;
/** How high each column was before it came, so that it digs only so deep. */
const before = new Map();
/** Logs already found to belong to something built, or to too big a tree. */
const standing = new Set();

export function clear() {
  before.clear();
  standing.clear();
}

const loose = (t) => t === DRY || t === W.FROZEN || t === BURNED || LOOSE.test(t);
const land = (t) => loose(t) || LAND.test(t);
/** Nothing there, or something that grew by itself. */
const wild = (t) => t === AIR || W.isWater(t) || (W.isPlant(t) && !W.isCrop(t) && !/_stem$|crop$/.test(t)) || (W.isLoose(t) && t !== W.SAND) || W.isLeaf(t) || GROWN.test(t);

export function tick(x, z, category, tear, tries = TRIES[category - 1]) {
  for (let i = 0; i < tries; i++) {
    // Evenly over the track, which is worst in the middle.
    const a = Math.random() * Math.PI * 2, out = Math.sqrt(Math.random()), r = out * TRACK[category - 1];
    const cx = Math.floor(x + Math.cos(a) * r), cz = Math.floor(z + Math.sin(a) * r);
    tear(cx, cz);
    hit(cx, cz, category, 1 - out * out);
  }
}

/** might: 1 in the middle of the track, 0 at its edge. */
function hit(x, z, category, might) {
  const c = col(x, z);
  if (c.bare === NONE) return;
  const y = c.bare - 1, t = typeAt(x, y, z), over = typeAt(x, y + 1, z), k = W.key(x, z);
  if (W.isLog(t)) {
    if (LOGS[category - 1]) fell(x, y, z, LOGS[category - 1]);
    return;
  }
  // An empty name is land that is asleep.
  if (!t || !wild(over) || !untouched(x, z)) return;
  if (!before.has(k)) before.set(k, y);
  const gone = before.get(k) - y;
  if (W.isWater(t)) {
    // The water around it runs back in, so the sea heals. A small pond may not.
    if (gone >= Math.ceil(DRAW[category - 1] * might)) return;
    W.clear(x, y, z);
    W.puff("minecraft:water_splash_particle", x + 0.5, y + 1, z + 0.5);
    return W.forget(x, z);
  }
  if (over !== AIR) {
    if (category === 1 && rnd(3)) return;
    if (W.isTall(over) && W.isTall(typeAt(x, y + 2, z))) W.clear(x, y + 2, z);
    W.clear(x, y + 1, z);
  }
  if (loose(t) && gone < Math.round(DIG[category - 1] * might) && [1, 2, 3].every((i) => land(typeAt(x, y - i, z)))) {
    W.clear(x, y, z);
    W.puff("minecraft:falling_dust_gravel_particle", x + 0.5, y + 1.5, z + 0.5);
  } else if (category >= 2 && (t === GRASS || t === DRY || t === W.FROZEN) && Math.random() < (might * category) / 4) W.put(x, y, z, perm(category >= 4 ? "minecraft:coarse_dirt" : "minecraft:dirt"));
  W.forget(x, z);
}

/** No walls, roofs, paths or fields here or within three blocks. */
function untouched(x, z) {
  return AROUND.every(([dx, dz]) => {
    const c = col(x + dx, z + dz);
    if (c.bare === NONE) return false;
    const over = typeAt(x + dx, c.bare, z + dz);
    return (c.water || land(c.low) || W.isLog(c.low) || wild(c.low)) && over !== "" && wild(over);
  });
}

/** Takes down a whole tree, if that is what this log belongs to and it is not too big. */
function fell(sx, sy, sz, most) {
  const id = (x, y, z) => `${x},${y},${z}`;
  if (standing.has(id(sx, sy, sz))) return;
  const logs = [[sx, sy, sz]], seen = new Set([id(sx, sy, sz)]);
  let leaves = false, rooted = false, built = false;
  for (let i = 0; i < logs.length && logs.length <= most && !built; i++) {
    const [x, y, z] = logs[i];
    for (let dx = -1; dx <= 1; dx++) for (let dy = -1; dy <= 1; dy++) for (let dz = -1; dz <= 1; dz++) {
      const qx = x + dx, qy = y + dy, qz = z + dz, k = id(qx, qy, qz);
      if (!dx && !dz && dy === -1 && loose(typeAt(qx, qy, qz))) rooted = true;
      if (seen.has(k)) continue;
      seen.add(k);
      const b = block(qx, qy, qz);
      if (!b) return;
      const t = b.typeId;
      if (W.isLog(t)) logs.push([qx, qy, qz]);
      else if (W.isLeaf(t)) {
        if (b.permutation.getState("persistent_bit")) built = true;
        leaves = true;
      } else if (t === AIR) {
        if (W.isLeaf(W.recall(qx, qy, qz)?.[0])) leaves = true;
      } else if (!land(t) && !wild(t)) built = true;
    }
  }
  if (built || !leaves || !rooted || logs.length > most) {
    for (const p of logs) standing.add(id(...p));
    return;
  }
  for (const [x, y, z] of logs) W.clear(x, y, z);
  W.puff("ls:leaf_drop", sx + 0.5, sy + 0.5, sz + 0.5);
  W.sound("dig.wood", sx, sy, sz, 2, 0.5);
  // The game's own leaves wither without a trunk. Ours have to be taken along, unless they hang on to another tree.
  for (const [x, y, z] of logs) for (let dx = -2; dx <= 2; dx++) for (let dz = -2; dz <= 2; dz++) for (let dy = 0; dy <= 2; dy++)
    if (typeAt(x + dx, y + dy, z + dz) === LEAF && !W.trunkIn(x + dx - 2, y + dy - 2, z + dz - 2, x + dx + 2, y + dy + 1, z + dz + 2)) W.clear(x + dx, y + dy, z + dz);
  for (const [x, , z] of logs) W.forgetNear(x, z, 2);
}

// ---------------------------------------------------------------- keeping the land it passes over awake

/** Land in the distance is put to sleep by this name when a world opens, so one left behind by a crash goes too. */
const AREA = "ls_far_tornado", SIZE = 32;
let area, turn = 0;

/** It passes too far away for the land there to be awake, so the little it touches is kept awake. */
export function follow(x, z) {
  if (area && Math.max(Math.abs(area.x - x), Math.abs(area.z - z)) < 12) return;
  const from = { x: Math.floor(x) - SIZE, y: 0, z: Math.floor(z) - SIZE }, to = { x: Math.floor(x) + SIZE, y: 0, z: Math.floor(z) + SIZE };
  const areas = world.tickingAreaManager, box = { dimension: W.dim, from, to }, old = area?.id;
  try {
    if (!areas.hasCapacity(box)) return;
    area = { x, z, id: AREA + (turn = 1 - turn) };
    areas.createTickingArea(area.id, box).catch(() => {});
  } catch (e) {
    area = undefined;
  }
  if (old) sleep(old);
}

function sleep(id) {
  try {
    world.tickingAreaManager.removeTickingArea(id);
  } catch (e) {
    /* it never woke up */
  }
}

export function leave() {
  if (area) sleep(area.id);
  area = undefined;
}
