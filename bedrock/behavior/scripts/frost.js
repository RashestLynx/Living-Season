import * as W from "./world.js";
import { block, typeAt, perm, AIR, GRASS, DRY, FROZEN, FIELD, FROZEN_CROP } from "./world.js";

/** Bare ground freezes over in winter. The grass is dead by then, so all of it looks like earth. */
const DIRT = "minecraft:dirt";

const FARM = "minecraft:farmland";
/** Crops that can stand on frosted farmland. They would fall off it, so they stand there as a block of ours, and come back as they were. */
const KINDS = ["wheat", "carrots", "potatoes", "beetroot", "melon_stem", "pumpkin_stem"].map((n) => "minecraft:" + n);

const plain = (p) => (p.type.id === FIELD ? perm(FARM, { moisturized_amount: p.getState("ls:wet") ? 7 : 0 }) : p.getState("ls:soil") === 1 ? perm(DIRT) : perm(DRY, { "ls:faded": 2 }));
const isFrozen = (t) => t === FROZEN || t === FIELD;

/** Back to what it was, with what stands on it. */
export function unfreeze(x, y, z) {
  const b = block(x, y, z);
  if (!b || !isFrozen(b.typeId)) return false;
  const over = b.typeId === FIELD ? block(x, y + 1, z) : undefined, crop = over?.typeId === FROZEN_CROP ? over.permutation : undefined;
  W.put(x, y, z, plain(b.permutation));
  if (crop) W.put(x, y + 1, z, perm(KINDS[crop.getState("ls:kind")], { growth: crop.getState("ls:growth") }));
  W.forget(x, z);
  return true;
}

/** Ground or crop, whichever was hit. Whether it was frozen: then it is what it was again. */
export function thawAt(b) {
  if (b.typeId === FROZEN_CROP) return unfreeze(b.x, b.y - 1, b.z);
  return b.typeId === FIELD && unfreeze(b.x, b.y, b.z);
}

/** Farmland, with or without a crop on it. */
function field(clock, x, bare, z, low, on) {
  const is = low === FIELD, cold = clock.frosty(bare);
  if (!cold) return is && unfreeze(x, bare - 1, z);
  if (is) return true;
  const kind = KINDS.indexOf(on);
  if (kind < 0 && on !== AIR) return false;
  const soil = block(x, bare - 1, z)?.permutation, plant = kind < 0 ? undefined : block(x, bare, z)?.permutation;
  // A stem that leans to its fruit is left as it is.
  if (!soil || (plant?.getState("facing_direction") ?? 0) > 1) return false;
  if (plant) W.put(x, bare, z, perm(FROZEN_CROP, { "ls:kind": kind, "ls:growth": plant.getState("growth") }));
  W.put(x, bare - 1, z, perm(FIELD, { "ls:wet": soil.getState("moisturized_amount") > 0 }));
  W.forget(x, z);
  return true;
}

/** One column without snow. `bare` is just above the ground, `low` the ground, `on` what stands on it. True if frost has the say here. */
export function freeze(clock, x, bare, z, low, on) {
  if (low === FARM || low === FIELD) return field(clock, x, bare, z, low, on);
  if (on !== AIR) return low === FROZEN && unfreeze(x, bare - 1, z);
  const is = low === FROZEN;
  if (!is && low !== GRASS && low !== DRY && low !== DIRT) return false;
  if (!clock.frosty(bare)) return is && unfreeze(x, bare - 1, z);
  if (is) return true;
  W.put(x, bare - 1, z, perm(FROZEN, { "ls:soil": low === DIRT ? 1 : 0 }));
  W.forget(x, z);
  return true;
}
