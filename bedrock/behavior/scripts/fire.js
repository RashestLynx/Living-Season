import { world, system } from "@minecraft/server";
import { config } from "./config.js";
import { now } from "./clock.js";
import * as W from "./world.js";
import { later } from "./later.js";
import { FROZEN, block, typeAt, perm, AIR, GRASS, DRY, BURNED, FIRE, FLOOD, PILE, SIDES, rnd } from "./world.js";

/** Fire that runs through dry grass, fastest with the wind, takes nearly everything with it, and stops at water. */
const BUILT = /planks|_wood$|fence|bookshelf|hay_block|wool|(oak|spruce|birch|jungle|acacia|cherry|mangrove|bamboo|poplar)_(stairs|slab|double_slab|door|trapdoor)$/;
const thin = (t) => t === AIR || W.isPlant(t) || W.isLoose(t);
/** How many blocks are alight, roughly. Keeps a huge fire from slowing the game to a crawl. */
let alight = 0;
export const burning = () => alight;
const WAVES = 6;
/** Trees that are alight, until they are gone. */
const BURNING = new Set();
/** Flames up in the trees. Ours to put out again, so they never burn on after the tree is gone. */
let flames = 0;
const at = (x, y, z) => `${x},${y},${z}`;
const AROUND = [...SIDES.map(([a, c]) => [a, 0, c]), [0, 1, 0], [0, -1, 0]];

/** Starts a fire if the grass is dry enough. Returns true if anything caught. */
export function ignite(x, z, radius) {
  if (!config.wildfires || !world.gameRules.doFireTick) return false;
  let any = false;
  for (let dx = -radius; dx <= radius; dx++) for (let dz = -radius; dz <= radius; dz++)
    if (dx * dx + dz * dz <= radius * radius + 1 && catchFire(x + dx, W.col(x + dx, z + dz).bare, z + dz, true)) any = true;
  return any;
}

/** Surface under trees too: finds the ground at about height near. */
function surface(x, near, z) {
  if (near === W.NONE) return undefined;
  for (let y = near + 2; y >= near - 3; y--) {
    const t = typeAt(x, y, z);
    if (t === "") return undefined;
    if (thin(t) && !thin(typeAt(x, y - 1, z))) return y;
  }
  return undefined;
}

/** Water, or grass kept damp by water right beside it. */
function damp(x, y, z) {
  for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) for (let dy = -1; dy <= 0; dy++) {
    const t = typeAt(x + dx, y + dy, z + dz);
    if (W.isWater(t) || t === FLOOD) return true;
  }
  return false;
}

function catchFire(x, near, z, first) {
  if (now.storm || now.clock.drought() <= 0.25 || (alight > 700 && !first)) return false;
  const y = surface(x, near, z);
  if (y === undefined) return false;
  const soil = typeAt(x, y - 1, z), over = typeAt(x, y, z);
  if ((soil !== GRASS && soil !== DRY && soil !== FROZEN && over !== PILE) || over === FIRE || over === FLOOD || W.isSnow(over)) return false;
  if ((W.climate(x, y, z) & 3) !== 1) return false;
  if (damp(x, y, z)) {
    if (!first && rnd(3) === 0) {
      W.puff("minecraft:basic_smoke_particle", x + 0.5, y + 0.4, z + 0.5);
      if (rnd(6) === 0) W.sound("random.fizz", x, y, z, 0.5);
    }
    return false;
  }
  if (W.isTall(over)) W.clear(x, y + 1, z);
  if (W.put(x, y, z, perm(FIRE, { "ls:age": 0 }))) alight++;
  return true;
}

/** One step in the life of a burning block. Called by the block itself every half second or so. */
export function burn(b) {
  const { x, y, z } = b, clock = now.clock, drought = clock.drought();
  let age = b.permutation.getState("ls:age");
  if (now.storm) age = 3;
  else {
    for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) {
      if (dx === 0 && dz === 0) continue;
      const len = Math.hypot(dx, dz), downwind = (dx * clock.windX + dz * clock.windZ) / len;
      if (Math.random() < Math.max(0.24 + 0.36 * drought + 0.42 * downwind, 0.22 * drought) / len) catchFire(x + dx, y, z + dz, false);
    }
    if (rnd(3) === 0) W.puff("ls:wildfire_smoke", x + 0.5, y + 0.8, z + 0.5);
    if (rnd(25) === 0) W.sound("fire.fire", x, y, z, 1, 0.8);
  }
  const c = W.col(x, z), shaded = c.g > c.bare;
  // Low branches over a fire catch before the trunk does.
  if (age === 0 && shaded) for (let i = 1; i <= 12; i++) if (rnd(3) === 0 && natural(block(x, y + i, z))) kindle(x, y + i, z, 60);
  if (age < 2) return b.setPermutation(perm(FIRE, { "ls:age": age + 1 }));
  alight = Math.max(0, alight - 1);
  W.clear(x, y, z);
  const soil = typeAt(x, y - 1, z);
  if (soil === GRASS || soil === DRY || soil === FROZEN) W.put(x, y - 1, z, perm(BURNED, { "ls:fertile": false }));
  for (const [dx, dy, dz] of [...SIDES.map(([a, c]) => [a, 0, c]), [0, 1, 0]]) {
    const t = typeAt(x + dx, y + dy, z + dz);
    if (W.isLog(t)) {
      // No leaves left on it: they burned first, and this is what is left of a tree.
      if (!burnTree(x + dx, y + dy, z + dz)) later(200, () => remains(x + dx, y + dy, z + dz));
      continue;
    }
    // Anything wooden someone built is on its own: ordinary fire takes over from here.
    if (BUILT.test(t) && typeAt(x, y, z) === AIR) W.put(x, y, z, perm("minecraft:fire"));
  }
  if (shaded) for (let i = 1; i <= 12; i++) if (rnd(3) > 0 && !BURNING.has(at(x, y + i, z)) && natural(block(x, y + i, z))) consume(x, y + i, z);
  W.forget(x, z);
}

const natural = (b) => !!b && W.isLeaf(b.typeId) && !b.permutation.getState("persistent_bit");

/** Sets one leaf alight: a flame in the open air beside it, put out again after a while. */
function kindle(x, y, z, ticks) {
  if (flames > 900) return;
  const first = rnd(6);
  for (let i = 0; i < 6; i++) {
    const [dx, dy, dz] = AROUND[(first + i) % 6], fx = x + dx, fy = y + dy, fz = z + dz;
    if (typeAt(fx, fy, fz) !== AIR) continue;
    if (!W.put(fx, fy, fz, perm("minecraft:fire"))) return;
    flames++;
    later(ticks, () => {
      flames--;
      if (typeAt(fx, fy, fz) === "minecraft:fire") W.clear(fx, fy, fz);
    });
    return;
  }
}

/** Burns one block of a tree away. */
function consume(x, y, z) {
  const t = typeAt(x, y, z);
  if (!W.isLog(t) && !W.isLeaf(t)) return;
  W.clear(x, y, z);
  if (rnd(7) === 0) W.puff("ls:tree_flame", x + 0.5, y + 0.5, z + 0.5);
  if (rnd(12) === 0) W.puff("ls:wildfire_smoke", x + 0.5, y + 0.5, z + 0.5);
}

/** Takes down one natural tree. Log buildings are left alone: they have no living leaves attached. */
function burnTree(lx, ly, lz) {
  if (BURNING.has(at(lx, ly, lz))) return true;
  const tree = [[lx, ly, lz, true]], seen = new Set([`${lx},${ly},${lz}`]);
  let alive = false;
  for (let i = 0; i < tree.length && tree.length < 420; i++) {
    const [x, y, z, trunk] = tree[i];
    for (let dx = -1; dx <= 1; dx++) for (let dy = -1; dy <= 1; dy++) for (let dz = -1; dz <= 1; dz++) {
      const qx = x + dx, qy = y + dy, qz = z + dz, k = `${qx},${qy},${qz}`;
      if (Math.abs(qx - lx) > 5 || Math.abs(qz - lz) > 5 || seen.has(k)) continue;
      seen.add(k);
      const b = block(qx, qy, qz);
      if (!b) continue;
      const leaf = W.isLeaf(b.typeId) && !b.permutation.getState("persistent_bit"), log = !leaf && trunk && W.isLog(b.typeId);
      if (!leaf && !log) continue;
      if (leaf) alive = true;
      tree.push([qx, qy, qz, log]);
    }
  }
  if (!alive) return false;
  // The flames climb first. The leaves burn away over the next few seconds, and the wood goes last.
  const parts = Array.from({ length: WAVES + 1 }, () => []);
  for (const p of tree) {
    const [x, y, z, log] = p, wave = log ? WAVES : rnd(WAVES);
    BURNING.add(at(x, y, z));
    if (!log && rnd(5) < 3) kindle(x, y, z, 36 + wave * 12);
    parts[wave].push(p);
  }
  parts.forEach((part, i) =>
    later(30 + i * 12, () => {
      for (const [x, y, z] of part) {
        BURNING.delete(at(x, y, z));
        consume(x, y, z);
      }
      W.forgetNear(lx, lz, 5);
      if (i !== WAVES) return;
      ash(lx, ly, lz);
      later(160, () => remains(lx, ly, lz));
      later(500, () => remains(lx, ly, lz));
      later(1200, () => remains(lx, ly, lz));
    })
  );
  // Burning branches come down all around and light whatever the fire on the ground missed.
  if (alight < 900) for (const [x, , z] of tree) if (rnd(4) === 0) catchFire(x, ly, z, true);
  W.sound("fire.fire", lx, ly, lz, 2, 0.6);
  return true;
}

const OPEN = (t) => t === "minecraft:fire" || t === FIRE || thin(t);
const EARTH = /dirt|grass_block|podzol|mycelium|mud|moss_block/;

/**
 * The game's own fire eats leaves and logs in no order, and can leave a charred pole or a log hanging in the air. Those
 * come down as well. Only bare poles standing on earth or on nothing: a log that touches or holds up anything else may
 * be part of something someone built.
 */
function remains(lx, ly, lz) {
  const poles = new Map();
  for (const { x, y, z } of W.logsIn(lx - 7, ly - 3, lz - 7, lx + 7, ly + 16, lz + 7)) {
    const k = `${x},${z}`;
    if (!poles.has(k)) poles.set(k, { x, z, ys: [] });
    poles.get(k).ys.push(y);
  }
  for (const { x, z, ys } of poles.values()) {
    const bare = ys.every((y) => {
      if (BURNING.has(at(x, y, z)) || W.leafNear(x, y, z, 2)) return false;
      const over = typeAt(x, y + 1, z), under = typeAt(x, y - 1, z);
      if (!W.isLog(over) && !OPEN(over)) return false;
      if (!W.isLog(under) && !OPEN(under) && under !== BURNED && under !== DRY && under !== FROZEN && !EARTH.test(under)) return false;
      return SIDES.every(([dx, dz]) => {
        const t = typeAt(x + dx, y, z + dz);
        return OPEN(t) || t === BURNED || t === DRY || t === FROZEN || EARTH.test(t);
      });
    });
    if (!bare) continue;
    for (const y of ys) consume(x, y, z);
    W.forget(x, z);
  }
}

/** The richest ground is where a tree stood: the forest returns there first. */
function ash(lx, ly, lz) {
  for (let dx = -2; dx <= 2; dx++) for (let dz = -2; dz <= 2; dz++) {
    const x = lx + dx, z = lz + dz, y = surface(x, ly, z);
    if (y === undefined) continue;
    const t = typeAt(x, y - 1, z);
    if (t === BURNED || t === GRASS || t === DRY || t === FROZEN || (t === "minecraft:dirt" && dx === 0 && dz === 0)) W.put(x, y - 1, z, perm(BURNED, { "ls:fertile": true }));
  }
}

/** The blocks run their own clocks. */
export function registerFire(registry) {
  registry.registerCustomComponent("ls:wildfire", {
    onTick({ block: b }) {
      try {
        for (const e of b.dimension.getEntitiesAtBlockLocation(b.location)) {
          if (e.typeId === "minecraft:item") continue;
          e.setOnFire(5, true);
          e.applyDamage(1, { cause: "fire" });
        }
        burn(b);
      } catch (e) {
        /* burned out from under us */
      }
    },
  });
  registry.registerCustomComponent("ls:smoulder", {
    onTick({ block: b }) {
      if (rnd(4) === 0) W.puff("minecraft:basic_smoke_particle", b.x + Math.random(), b.y + 1.05, b.z + Math.random());
    },
  });
}

/** The count drifts when fires go out in unloaded land, so let it settle. */
system.runInterval(() => {
  alight = Math.floor(alight * 0.9);
}, 200);
