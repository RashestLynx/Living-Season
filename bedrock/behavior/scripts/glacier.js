import { system } from "@minecraft/server";
import { config } from "./config.js";
import { now, clamp, noise } from "./clock.js";
import * as W from "./world.js";
import { col, block, typeAt, perm, SIDES, NONE, AIR, FLOOD, PILE, GLACIER, some, rnd } from "./world.js";
import * as Snow from "./snow.js";
import { pour } from "./water.js";

/**
 * Glaciers. Ice gathers in the high hollows, where more snow falls in winter than summer can melt, and creeps down the
 * valleys as tongues. How thick it wants to be follows from the shape of the land and the time of year, so it advances in
 * winter, retreats in summer, and never runs away. Each visit takes a column one step closer to that.
 */
export const THICKEST = 14;
/** Below this there is never any ice, so most of the world is done with after one comparison. */
const LOWEST = 72;
/** Height above which ice lasts, at the end of winter. By the end of summer it has gone up by SWING. */
const LINE_COLD = 98, LINE_MILD = 128, SWING = 30;
const NATURAL = /grass_block|dirt$|coarse_dirt|dirt_with_roots|podzol|mycelium|mud$|^minecraft:(stone|granite|diorite|andesite|deepslate|tuff|calcite|snow|powder_snow|packed_ice|blue_ice|gravel|sand|clay|emerald_ore|coal_ore|iron_ore|infested_stone)$|moss_block|^ls:(dry_grass|burned_ground|frozen_ground|glacier)$/;

/** The land under the ice, looked at every four blocks and kept for ten minutes: [height, trees, built on, until]. */
const nodes = new Map();
const KEEP = 12000;
function node(x, z) {
  const k = W.key(x, z), had = nodes.get(k);
  if (had && had[3] > system.currentTick) return had;
  const c = col(x, z);
  if (c.g === NONE) return undefined;
  const wood = c.g !== c.bare || W.isLog(c.low);
  if (nodes.size > 40000) nodes.clear();
  const n = [wood ? c.wind : c.bed, wood, !wood && !c.water && !/ice$/.test(c.low) && !NATURAL.test(c.low), system.currentTick + KEEP];
  nodes.set(k, n);
  return n;
}

/** Repeatable noise without edges. */
function smooth(x, y, z, size) {
  const X = Math.floor(x / size), Z = Math.floor(z / size), u = x / size - X, v = z / size - Z;
  const a = noise(X, y, Z), b = noise(X + 1, y, Z), c = noise(X, y, Z + 1), d = noise(X + 1, y, Z + 1);
  return (a * (1 - u) + b * u) * (1 - v) + (c * (1 - u) + d * u) * v;
}

/** How many blocks of ice this column would like to have, or undefined where too little of the land around is awake to tell. */
export function thickness(clock, x, z, bed, cold) {
  if (!config.glaciers || bed < LOWEST) return 0;
  let sum = 0, high = 0, wood = 0, missing = 0, sx = 0, sz = 0, xx = 0, zz = 0;
  for (let nx = Math.ceil((x - 9) / 4) * 4; nx <= x + 9; nx += 4) for (let nz = Math.ceil((z - 9) / 4) * 4; nz <= z + 9; nz += 4) {
    const w = (10 - Math.abs(nx - x)) * (10 - Math.abs(nz - z)), n = node(nx, nz);
    if (!n) {
      missing += w;
      continue;
    }
    // Ice keeps well away from anything somebody built.
    if (n[2]) return 0;
    const dx = nx - x, dz = nz - z, up = n[0] - bed;
    sum += w;
    high += w * up;
    if (n[1]) wood += w;
    sx += w * dx * up;
    sz += w * dz * up;
    xx += w * dx * dx;
    zz += w * dz * dz;
  }
  if (missing > sum * 0.5) return undefined;
  const hollow = high / sum, mean = bed + hollow, slope = Math.hypot(sx / xx, sz / zz);
  let all = 0, wide = 0;
  for (let nx = Math.ceil((x - 23) / 8) * 8; nx <= x + 23; nx += 8) for (let nz = Math.ceil((z - 23) / 8) * 8; nz <= z + 23; nz += 8) {
    const n = node(nx, nz);
    if (!n) continue;
    const w = (24 - Math.abs(nx - x)) * (24 - Math.abs(nz - z));
    all += w;
    wide += w * n[0];
  }
  const valley = all ? wide / all - mean : 0;
  const line = (cold ? LINE_COLD : LINE_MILD) + SWING * (0.5 - 0.5 * Math.cos((clock.year * Math.PI) / 2)) - clamp(valley * 4, 0, 34);
  // Cliffs are too steep for it, and forests grow where it does not come.
  const fed = clamp((mean - line) / 5, 0, 5) * clamp(1.8 - slope, 0, 1) * clamp(1 - (wood / sum) * 3, 0, 1);
  if (fed <= 0) return 0;
  let t = fed + Math.min(1, fed) * (clamp(hollow, -4, 8) + clamp(valley * 0.5, 0, 4));
  // No thin scraps of ice.
  if (t < 1.6) return 0;
  // Where it bends over a slope it tears open. The cracks travel down the mountain with the ice.
  if (t >= 4 && slope > 0.3 && smooth(x, 31, z, 14) > 0.42) {
    const at = mean / 5 + now.total * 1.5 + smooth(x, 33, z, 9) * 0.8;
    if (at - Math.floor(at) < 0.26) t = Math.max(1, t - 7);
  }
  return clamp(Math.floor(t), 0, THICKEST);
}

/** The wind sweeps the ice: a dusting of snow in some places, bare blue ice in others. More than that is pressed into it. */
export const dusting = (x, z) => clamp(Math.floor((smooth(x, 41, z, 11) - 0.45) * 12), 0, 2);

/** Old ice at the bottom is pressed clear and blue. */
const ice = (i) => perm(GLACIER, { "ls:blue": i < 2 ? 2 : i < 5 ? 1 : 0 });

/** Takes a column up to `steps` blocks closer to what it should be. True if anything changed. */
export function visit(clock, x, z, steps, climate) {
  const c = col(x, z);
  if (c.g === NONE || c.g < LOWEST || climate & 4 || !steps) return false;
  if (c.g !== c.bare) return false;
  const have = c.g - c.bed;
  if (!have && (c.water || c.low === "minecraft:ice" || !NATURAL.test(c.low))) return false;
  const cold = (climate & 2) > 0, want = thickness(clock, x, z, c.bed, cold);
  if (want === undefined) return false;
  if (want > have) {
    // It grows out of snow, so only while it is cold.
    if (!cold && !clock.freezing(c.g) && !now.replay) return false;
    return grow(x, z, c, have, Math.min(want, have + steps));
  }
  if (!have) return false;
  const most = dusting(x, z);
  if (Snow.depth(x, c.g, z) > most) Snow.setDepth(x, c.g, z, most);
  if (want < have) return shrink(clock, x, z, c, have, Math.max(want, have - steps), want);
  return calve(x, z, c, have, steps);
}

/** Signs of somebody living here that the look over the land may have missed. */
function busy(x, y, z) {
  if (W.warm(x, z) || W.lived(x, y, z)) return true;
  if (now.replay) return false;
  try {
    return W.dim.getEntities({ location: { x: x + 0.5, y, z: z + 0.5 }, maxDistance: 2.5 }).length > 0;
  } catch (e) {
    return true;
  }
}

function grow(x, z, c, have, to) {
  if (busy(x, c.g, z)) return false;
  const snow = Snow.depth(x, c.g, z);
  if (snow) Snow.setDepth(x, c.g, z, 0);
  let i = have;
  for (; i < to; i++) {
    const y = c.bed + i, was = block(x, y, z);
    if (!was) break;
    const t = was.typeId;
    if (W.isPlant(t)) Snow.cover(was);
    else if (t !== AIR && t !== FLOOD && t !== PILE) break;
    W.put(x, y, z, ice(i));
  }
  W.forget(x, z);
  // A block of ice is pressed out of the snow that lay here, and some is left on top.
  if (snow) Snow.setDepth(x, col(x, z).g, z, Math.min(snow, i > 0 ? dusting(x, z) : snow));
  if (i > have) groan(x, c.g, z);
  return true;
}

function shrink(clock, x, z, c, have, to, want) {
  const snow = Snow.depth(x, c.g, z);
  // Snow keeps the sun off it. A crack opens all the same.
  if (snow && have - want < 3 && !now.replay) return false;
  if (snow) Snow.setDepth(x, c.g, z, 0);
  for (let i = have - 1; i >= to; i--) if (typeAt(x, c.bed + i, z) === GLACIER) W.clear(x, c.bed + i, z);
  W.forget(x, z);
  if (to) {
    if (snow) Snow.setDepth(x, c.bed + to, z, snow);
  } else Snow.restorePlants(x, z);
  if (config.floods && !now.longAgo && !clock.freezing(c.g) && rnd(4) === 0) pour(x, z, 1);
  groan(x, c.g, z);
  return true;
}

/** Where the ice meets water, pieces break off the front and drift away. */
function calve(x, z, c, have, steps) {
  if (now.replay || have < 2 || Math.random() >= 0.12 * steps) return false;
  for (const [dx, dz] of SIDES) {
    const n = col(x + dx, z + dz);
    if (!n.water || n.g !== n.bare || n.g > c.bed + 2) continue;
    Snow.setDepth(x, c.g, z, 0);
    for (let i = have - 1; i >= have - 2; i--) W.clear(x, c.bed + i, z);
    W.forget(x, z);
    const far = 1 + rnd(3), fx = x + dx * far, fz = z + dz * far, y = n.g - 1, b = block(fx, y, fz);
    if (b?.typeId === "minecraft:water" && b.permutation.getState("liquid_depth") === 0 && typeAt(fx, y + 1, fz) === AIR) {
      W.remember(fx, y, fz, b.permutation);
      b.setPermutation(perm("minecraft:ice"));
      W.forget(fx, fz);
    }
    for (let i = 0; i < 4; i++) W.puff("ls:ice_shard", x + dx + Math.random(), n.g + 0.3 + i * 0.4, z + dz + Math.random());
    W.puff("minecraft:water_splash_particle_manual", x + dx + 0.5, n.g, z + dz + 0.5);
    W.sound("random.explode", x, c.g, z, 0.7, 0.5);
    W.sound("random.glass", x, c.g, z, 2, 0.5);
    return true;
  }
  return false;
}

/** The ice is never quite silent. */
function groan(x, y, z) {
  if (rnd(5) === 0) W.sound("random.glass", x, y, z, 1.2, 0.3 + Math.random() * 0.15);
}

/** For tests. */
export const forgetLand = () => nodes.clear();
