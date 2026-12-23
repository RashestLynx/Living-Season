import * as W from "./world.js";
import { block, typeAt, perm, SIDES, THIN, AIR, rnd } from "./world.js";

/** Lakes freeze from the shore in: thin ice first, thick ice later. Only water the season froze thaws again. */
const WATER = "minecraft:water";
const water = () => perm(WATER, { liquid_depth: 0 });

export function freeze(x, z, boost, ocean) {
  const c = W.col(x, z), y = c.g - 1;
  if (c.top === THIN) {
    const b = block(x, y, z);
    if (b?.typeId !== THIN) return;
    if (W.warm(x, z)) return melt(x, y, z);
    const age = b.permutation.getState("ls:age"), cracks = b.permutation.getState("ls:cracks");
    if (cracks > 0) {
      if (Math.random() < 0.12 * boost) b.setPermutation(perm(THIN, { "ls:age": age, "ls:cracks": cracks - 1 }));
    } else if (Math.random() < 0.045 * boost) {
      if (age < 3 && boost < 60) b.setPermutation(perm(THIN, { "ls:age": age + 1, "ls:cracks": 0 }));
      else {
        W.remember(x, y, z, water());
        b.setPermutation(perm("minecraft:ice"));
        W.forget(x, z);
      }
    }
    return;
  }
  if (!c.water || ocean || c.g !== c.bare || Math.random() >= 0.35 * boost) return;
  const b = block(x, y, z);
  if (b?.typeId !== WATER || b.permutation.getState("liquid_depth") !== 0 || W.warm(x, z) || typeAt(x, y + 1, z) !== AIR) return;
  if (!SIDES.some(([dx, dz]) => {
    const n = block(x + dx, y, z + dz);
    return n && !n.isLiquid && !n.isWaterlogged;
  })) return;
  b.setPermutation(perm(THIN, { "ls:age": 0, "ls:cracks": 0 }));
  W.forget(x, z);
}

function melt(x, y, z) {
  W.drop(x, y, z);
  W.put(x, y, z, water());
  W.forget(x, z);
}

export function thaw(x, z, chance) {
  const c = W.col(x, z), y = c.g - 1;
  if (c.top !== THIN && c.top !== "minecraft:ice") return;
  if (Math.random() >= chance) return;
  if (c.top === THIN || W.recall(x, y, z)) melt(x, y, z);
}

/** Spreads cracks around a spot; ice that was already badly cracked underfoot shatters into a hole. */
export function crack(x, y, z) {
  const here = block(x, y, z);
  if (here?.typeId !== THIN) return;
  if (here.permutation.getState("ls:cracks") >= 3) {
    for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) {
      if (typeAt(x + dx, y, z + dz) !== THIN) continue;
      melt(x + dx, y, z + dz);
      W.puff("ls:ice_shard", x + dx + 0.5, y + 1.1, z + dz + 0.5);
    }
    W.puff("minecraft:water_splash_particle_manual", x + 0.5, y + 1, z + 0.5);
    W.sound("random.glass", x, y, z, 1.2, 0.7);
    return;
  }
  for (let dx = -2; dx <= 2; dx++) for (let dz = -2; dz <= 2; dz++) {
    const far = Math.max(Math.abs(dx), Math.abs(dz));
    if (far > 0 && rnd(far + 1) !== 0) continue;
    const b = block(x + dx, y, z + dz);
    if (b?.typeId !== THIN) continue;
    b.setPermutation(perm(THIN, { "ls:age": b.permutation.getState("ls:age"), "ls:cracks": Math.min(3, b.permutation.getState("ls:cracks") + 1) }));
  }
  W.sound("random.glass", x, y, z, 0.35, 1.5 + Math.random() * 0.4);
}
