import { noise } from "./clock.js";
import * as W from "./world.js";
import { block, typeAt, perm, AIR, BURNED, GRASS, SIDES, rnd } from "./world.js";
import { depth } from "./snow.js";

const EARTH = "minecraft:dirt";
/** What a yard or a path is made of is no meadow. */
const WILD = /^$|^minecraft:(grass_block|dirt|coarse_dirt|dirt_with_roots|podzol|mycelium|mud|moss_block|sand|gravel|clay|stone|granite|diorite|andesite|water|flowing_water|ice|snow|powder_snow)$|_log$|_leaves|^ls:(dry_grass|leaves|frozen_ground|burned_ground|thin_ice)$/;

/** Grass creeps back over bare earth from the grass next to it, in spring and summer. */
function green(clock, x, y, z, boost) {
  const l = clock.local(y);
  if (l < 0.2 || l > 2 || !(typeAt(x, y + 1, z) === AIR || W.isTuft(typeAt(x, y + 1, z))) || Math.random() >= 0.08 * boost) return;
  let beside = 0;
  for (const [dx, dz] of SIDES) for (let dy = -1; dy <= 1; dy++) if ([GRASS, W.DRY].includes(typeAt(x + dx, y + dy, z + dz))) beside++;
  if (Math.random() >= beside / 4) return;
  for (let dx = -2; dx <= 2; dx++) for (let dz = -2; dz <= 2; dz++) if (!WILD.test(W.col(x + dx, z + dz).low)) return;
  W.put(x, y, z, perm(GRASS));
  W.forget(x, z);
}

/** Burned ground grows trees fastest: a stump, then a rising trunk, then the crown, then grass creeping back in. */
export function grow(clock, x, z, boost) {
  const c = W.col(x, z);
  // Under a growing trunk the surface is the top of the trunk, so walk back down.
  let y = c.bare - 1, trunk = 0;
  while (trunk < 9 && W.isLog(trunk ? typeAt(x, y, z) : c.low)) {
    y--;
    trunk++;
  }
  const low = trunk ? typeAt(x, y, z) : c.low;
  if (low === EARTH) return green(clock, x, y, z, boost);
  if (low !== BURNED || clock.dormant(y)) return;
  const soil = block(x, y, z);
  if (soil?.typeId !== BURNED) return;
  if (trunk > 0) {
    let steps = W.some(0.16 * boost);
    const target = 4 + Math.floor(noise(x, 7, z) * 3), log = block(x, y + trunk, z)?.permutation;
    while (steps-- > 0 && log) {
      if (trunk < target && typeAt(x, y + trunk + 1, z) === AIR) {
        W.put(x, y + ++trunk, z, log);
        continue;
      }
      crown(x, y + trunk, z, log.type.id);
      W.put(x, y, z, perm("minecraft:dirt"));
      break;
    }
    return W.forgetNear(x, z, 2);
  }
  if (depth(x, y + 1, z) > 0) return;
  if (Math.random() < (soil.permutation.getState("ls:fertile") ? 0.02 : 0.0006) * boost && typeAt(x, y + 1, z) === AIR && room(x, y, z)) {
    const birch = noise(x >> 3, 3, z >> 3) * 0.6 + noise(x, 5, z) * 0.4 > 0.6;
    W.put(x, y + 1, z, perm((W.climate(x, y, z) & 3) === 2 ? "minecraft:spruce_log" : birch ? "minecraft:birch_log" : "minecraft:oak_log"));
    return W.forget(x, z);
  }
  let grass = 0.0008;
  for (const [dx, dz] of SIDES) for (let dy = -1; dy <= 1; dy++) if ([GRASS, W.DRY, W.FROZEN].includes(typeAt(x + dx, y + dy, z + dz))) grass += 0.006;
  if (Math.random() >= grass * boost) return;
  W.put(x, y, z, perm(GRASS));
  if (rnd(4) === 0 && typeAt(x, y + 1, z) === AIR) W.put(x, y + 1, z, perm("minecraft:short_grass"));
  W.forget(x, z);
}

function room(x, y, z) {
  if (W.trunkIn(x - 2, y, z - 2, x + 2, y + 3, z + 2)) return false;
  for (let i = 1; i <= 8; i++) if (typeAt(x, y + i, z) !== AIR) return false;
  return true;
}

function crown(x, y, z, log) {
  const leaf = perm(log.replace("_log", "_leaves"), { persistent_bit: false, update_bit: false });
  for (let dy = -2; dy <= 1; dy++) {
    const r = dy < 0 ? 2 : 1;
    for (let dx = -r; dx <= r; dx++) for (let dz = -r; dz <= r; dz++) {
      const corner = Math.abs(dx) === r && Math.abs(dz) === r;
      if (corner && (dy === 1 || rnd(2) === 0)) continue;
      if (typeAt(x + dx, y + dy, z + dz) === AIR) W.put(x + dx, y + dy, z + dz, leaf);
    }
  }
}
