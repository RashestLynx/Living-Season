import { world, system, BlockPermutation, BlockTypes, BlockVolume } from "@minecraft/server";

/** Everything that touches blocks goes through here: looking up columns, remembering what the seasons took away. */
export const NONE = -9999;
export const SIDES = [[1, 0], [-1, 0], [0, 1], [0, -1]];
export let dim;

export const P = (type, states) => BlockPermutation.resolve(type, states);
export const rnd = (n) => Math.floor(Math.random() * n);
/** A whole number that averages out to x. */
export const some = (x) => Math.floor(x) + (Math.random() < x - Math.floor(x) ? 1 : 0);

export const AIR = "minecraft:air", GRASS = "minecraft:grass_block", DRY = "ls:dry_grass", BURNED = "ls:burned_ground", FROZEN = "ls:frozen_ground", FIELD = "ls:frozen_field", FROZEN_CROP = "ls:frozen_crop";
export const SNOW = "ls:snow", PILE = "ls:leaf_pile", FLOOD = "ls:floodwater", FIRE = "ls:wildfire", THIN = "ls:thin_ice", LEAF = "ls:leaves", GLACIER = "ls:glacier", SAND = "ls:dune_sand";
/** Lies on the ground without being ground. */
const LIGHT = "minecraft:light_block_14";
const LOOSE = new Set([SNOW, SAND, PILE, FLOOD, FIRE, LIGHT, "minecraft:snow_layer"]);
const TALL = new Set(["tall_grass", "large_fern", "lilac", "peony", "rose_bush", "sunflower"].map((n) => "minecraft:" + n));
/** Leaves that turn and drop. The position in this list is the ls:kind state of our own leaf block. */
export const KINDS = ["oak_leaves", "dark_oak_leaves", "birch_leaves", "cherry_leaves", "azalea_leaves", "azalea_leaves_flowered",
  "orange_poplar_leaves", "red_poplar_leaves", "yellow_poplar_leaves"].map((n) => "minecraft:" + n);
let leafTypes = [], logTypes = [], lightTypes = [], homeTypes = [], leafAll = new Set(), woodAll = new Set();
const leafSet = new Set(), logSet = new Set();
const deciduous = new Set(KINDS);
const PLANTS = new Set(("allium azure_bluet beetroot blue_orchid brown_mushroom bush carrots closed_eyeblossom cornflower dandelion deadbush fern firefly_bush " +
  "golden_dandelion large_fern leaf_litter lilac lily_of_the_valley melon_stem open_eyeblossom orange_tulip oxeye_daisy peony pink_petals pink_tulip pitcher_crop poppy " +
  "potatoes pumpkin_stem red_mushroom red_tulip rose_bush short_dry_grass short_grass sunflower sweet_berry_bush tall_dry_grass tall_grass torchflower " +
  "torchflower_crop wheat white_tulip wildflowers").split(" ").map((n) => "minecraft:" + n));
const CROPS = new Set(["wheat", "carrots", "potatoes", "beetroot", "torchflower_crop", "pitcher_crop"].map((n) => "minecraft:" + n));
const TUFTS = new Set(["short_grass", "fern", "tall_grass", "large_fern"].map((n) => "minecraft:" + n));
/** Tops snow cannot rest on. */
const BAD_TOP = /ice$|water|lava|slab|fence|wall$|pane|bars|chain|lantern|campfire|bed$|chest|anvil|carpet|cactus|bamboo|hopper|door|torch|_rod|head$|skull|candle|cake|lectern|pot$|scaffolding|azalea$|dripstone$|egg|bell|grindstone|stonecutter|brewing|enchanting|button|sign|rail|conduit|piston|daylight|sculk_sensor|shrieker|sapling|reeds|web$|vine|wire|repeater|comparator|pressure_plate|lever|roots$|sprouts$|fungus$|propagule/;

export const isPlant = (t) => PLANTS.has(t);
export const isCrop = (t) => CROPS.has(t);
export const isSown = (t) => CROPS.has(t) || /_stem$/.test(t);
export const isLoose = (t) => LOOSE.has(t);
export const isLight = (t) => t === LIGHT;
export const isTall = (t) => TALL.has(t);
export const isTuft = (t) => TUFTS.has(t);
export const isLeaf = (t) => t === LEAF || leafSet.has(t);
export const isLog = (t) => logSet.has(t);
export const isDeciduous = (t) => deciduous.has(t);
export const isSnow = (t) => t === SNOW || t === "minecraft:snow_layer";
export const isWater = (t) => t === "minecraft:water" || t === "minecraft:flowing_water";

export function initWorld() {
  dim = world.getDimension("overworld");
  for (const { id } of BlockTypes.getAll()) {
    if (/leaves(_flowered)?$/.test(id) && id !== LEAF) leafSet.add(id);
    if (/(_log|_wood)$/.test(id)) logSet.add(id);
    if (/door$|chest$|planks$|torch$|lantern$|bed$|furnace$|crafting_table|glass|campfire|rail$|fence|ladder|bricks$|_sign$|farmland|grass_path|^ls:(fridge|freezer|heater)|^lf:/.test(id)) homeTypes.push(id);
    if (/^minecraft:(torch|lantern|copper_torch|.*copper_lantern|campfire|glowstone|sea_lantern|shroomlight|lit_pumpkin|lit_redstone_lamp|lava|flowing_lava|fire|beacon|.*froglight|lit_.*furnace|end_rod|soul_.*nothing)$/.test(id) || id === "ls:heater" || /^lf:(lamp$|floor_lamp$|.*_chandelier$)/.test(id)) lightTypes.push(id);
  }
  leafTypes = [LEAF, ...leafSet];
  logTypes = [...logSet];
  leafAll = new Set(leafTypes);
  woodAll = new Set([...leafTypes, ...logTypes]);
  loadPalette();
}

// ---------------------------------------------------------------- blocks

/** The blocks of the column being painted. The game's blocks stay up to date by themselves, so one lookup each is enough. */
let heldX, heldZ;
const held = new Map();
export function hold(x, z) {
  heldX = x;
  heldZ = z;
  held.clear();
}

export function block(x, y, z) {
  const mine = x === heldX && z === heldZ;
  let b = mine ? held.get(y) : undefined;
  if (b) return b;
  try {
    b = dim.getBlock({ x, y, z });
  } catch (e) {
    return undefined;
  }
  if (mine && b) held.set(y, b);
  return b;
}

export const typeAt = (x, y, z) => block(x, y, z)?.typeId ?? "";

export function put(x, y, z, permutation) {
  try {
    dim.setBlockPermutation({ x, y, z }, permutation);
    return true;
  } catch (e) {
    return false;
  }
}

const cache = new Map();
export function perm(type, states) {
  const key = states ? type + JSON.stringify(states) : type;
  let p = cache.get(key);
  if (!p) cache.set(key, (p = P(type, states)));
  return p;
}
export const clear = (x, y, z) => put(x, y, z, perm(AIR));

/** Breaks a block the way a player would, dropping what it drops. */
export function smash(x, y, z) {
  try {
    dim.runCommand(`setblock ${x} ${y} ${z} air destroy`);
  } catch (e) {
    clear(x, y, z);
  }
}

export function sound(id, x, y, z, volume = 1, pitch = 1) {
  if (now_replay()) return;
  try {
    dim.playSound(id, { x: x + 0.5, y, z: z + 0.5 }, { volume, pitch });
  } catch (e) {
    /* nobody near enough to hear */
  }
}

export function puff(id, x, y, z, variables) {
  if (now_replay()) return;
  try {
    dim.spawnParticle(id, { x, y, z }, variables);
  } catch (e) {
    /* not loaded */
  }
}

import { now } from "./clock.js";
const now_replay = () => now.replay;

// ---------------------------------------------------------------- columns

/**
 * What a column is made of, ignoring snow, leaf piles and floodwater lying on it:
 *   g    first free y above the highest solid block or water
 *   top  what is under g
 *   bare the same as g, but looking through leaves
 *   wind the same again, but looking through tree trunks too
 *   bed  the land under a glacier. Everywhere else the same as bare
 */
const columns = new Map();
const KEEP = 1200;
const NOWHERE = { g: NONE, bare: NONE, wind: NONE, bed: NONE, top: "", low: "", until: 0, water: false };
export const key = (x, z) => (x + 33554432) * 67108864 + (z + 33554432);

/** Lamps and heaters can be off. */
function shines(b) {
  const s = b?.permutation.getAllStates() ?? {};
  return s["ls:lit"] !== false && s["lf:lit"] !== false;
}

export function forget(x, z) {
  columns.delete(key(x, z));
}

export function forgetNear(x, z, r) {
  for (let dx = -r; dx <= r; dx++) for (let dz = -r; dz <= r; dz++) forget(x + dx, z + dz);
}

/** The game calls leaves, water and farmland passable, so ask for everything and leave out what only lies on the ground. */
const LYING = [FROZEN_CROP, ...LOOSE, ...PLANTS, "minecraft:kelp", "minecraft:seagrass", "minecraft:sea_pickle"];
const lying = new Set(LYING), ANYTHING = { includeLiquidBlocks: true, includePassableBlocks: true };

const underIce = new Set([GLACIER]);

/** The first thing under here that isn't lying on the ground, nor one of `more`. */
function below(x, y, z, more) {
  // Handing the game a long list of exceptions takes four times as long as looking, so only do it for a deep stack of them.
  for (let i = 0; i < 4; i++) {
    const b = dim.getBlockBelow({ x, y, z }, ANYTHING);
    if (!b) return undefined;
    const t = b.typeId;
    if (!lying.has(t) && !more?.has(t)) return b;
    y = b.y;
  }
  return dim.getBlockBelow({ x, y, z }, { ...ANYTHING, excludeTypes: more ? [...LYING, ...more] : LYING });
}

/** The first of these kinds of snow under here, no further down than `far`. */
export function snowBelow(x, y, z, far, kinds) {
  try {
    return dim.getBlockBelow({ x, y, z }, { ...ANYTHING, includeTypes: kinds, maxDistance: far });
  } catch (e) {
    return undefined;
  }
}

/** Anything overhead that keeps the weather out, glass and leaves included. */
export function roofOver(at) {
  try {
    return !!dim.getBlockAbove(at, { includeLiquidBlocks: true, includePassableBlocks: true, excludeTypes: LYING });
  } catch (e) {
    return true;
  }
}

/** Nobody looks further than this across a room. */
const FAR = 24;
export const DEEP = 1000;

/** How far the roof reaches from here: 0 in the open or under a tree, DEEP when it goes on all around. */
export function room(x, y, z) {
  const roofed = (dx, dz) => col(x + Math.round(dx), z + Math.round(dz)).bare > y + 1;
  if (!roofed(0, 0)) return 0;
  let most = 1, least = FAR;
  for (let i = 0; i < 8; i++) {
    const dx = Math.cos((i * Math.PI) / 4), dz = Math.sin((i * Math.PI) / 4);
    let n = 1;
    while (n < FAR && roofed(dx * n, dz * n)) n++;
    most = Math.max(most, n);
    least = Math.min(least, n);
  }
  return least === FAR ? DEEP : most;
}

export function col(x, z) {
  const k = key(x, z), had = columns.get(k);
  if (had && had.until > system.currentTick) return had;
  let c;
  try {
    c = look(x, z);
  } catch (e) {
    c = undefined;
  }
  if (!c) {
    columns.delete(k);
    return NOWHERE;
  }
  if (columns.size > 60000) columns.clear();
  columns.set(k, c);
  return c;
}

function look(x, z) {
  // This finds the ground quickly but looks straight through leaves and water, so start a little above it.
  const solid = dim.getTopmostBlock({ x, z });
  if (!solid) return undefined;
  let b = below(x, Math.min(319, Math.max(solid.y + 40, 70)), z);
  if (!b) return undefined;
  const c = { g: b.y + 1, bare: b.y + 1, wind: b.y + 1, bed: b.y + 1, top: b.typeId, low: b.typeId, water: b.isLiquid, until: system.currentTick + KEEP + rnd(200), warm: undefined, stair: -1 };
  if (/_stairs$/.test(b.typeId)) c.stair = b.permutation.getState("upside_down_bit") ? -1 : b.permutation.getState("weirdo_direction") ?? -1;
  if (isLeaf(b.typeId)) {
    b = below(x, b.y, z, leafAll) ?? b;
    c.bare = c.wind = c.bed = b.y + 1;
    c.low = b.typeId;
    c.water = b.isLiquid;
  }
  if (b.typeId === GLACIER) c.bed = (below(x, b.y, z, underIce)?.y ?? b.y) + 1;
  if (isLog(b.typeId)) c.wind = (below(x, b.y, z, woodAll)?.y ?? b.y) + 1;
  return c;
}

/** Snow melts within two blocks of a torch or anything as bright, which keeps a lit path about five blocks wide open. */
export function warm(x, z) {
  const c = col(x, z);
  if (c.g === NONE) return false;
  if (c.warm === undefined) {
    c.warm = false;
    try {
      const area = new BlockVolume({ x: x - 2, y: c.g - 1, z: z - 2 }, { x: x + 2, y: c.g + 2, z: z + 2 });
      if (dim.containsBlock(area, { includeTypes: lightTypes }, true))
        for (const p of dim.getBlocks(area, { includeTypes: lightTypes }, true).getBlockLocationIterator())
          if (Math.abs(p.x - x) + Math.abs(p.y - c.g) + Math.abs(p.z - z) <= 3 && shines(dim.getBlock(p))) c.warm = true;
    } catch (e) {
      /* the edge of the loaded world */
    }
  }
  return c.warm;
}

export function logNear(x, y, z) {
  try {
    return dim.containsBlock(new BlockVolume({ x: x - 4, y: y - 3, z: z - 4 }, { x: x + 4, y: y + 2, z: z + 4 }), { includeTypes: logTypes }, true);
  } catch (e) {
    return true;
  }
}

/** Where the logs are in a box. */
export function logsIn(x0, y0, z0, x1, y1, z1) {
  try {
    return [...dim.getBlocks(new BlockVolume({ x: x0, y: y0, z: z0 }, { x: x1, y: y1, z: z1 }), { includeTypes: logTypes }, true).getBlockLocationIterator()];
  } catch (e) {
    return [];
  }
}

export function leafNear(x, y, z, r) {
  try {
    return dim.containsBlock(new BlockVolume({ x: x - r, y: y - 1, z: z - r }, { x: x + r, y: y + 3, z: z + r }), { includeTypes: leafTypes }, true);
  } catch (e) {
    return true;
  }
}

/** Is there anything here that only people put down? */
export function lived(x, y, z) {
  try {
    return dim.containsBlock(new BlockVolume({ x: x - 4, y: y - 3, z: z - 4 }, { x: x + 4, y: y + 3, z: z + 4 }), { includeTypes: homeTypes }, true);
  } catch (e) {
    return true;
  }
}

export function trunkIn(x0, y0, z0, x1, y1, z1) {
  try {
    return dim.containsBlock(new BlockVolume({ x: x0, y: y0, z: z0 }, { x: x1, y: y1, z: z1 }), { includeTypes: logTypes }, true);
  } catch (e) {
    return true;
  }
}

/** Could snow or leaves rest on top of this column? */
export const flatTop = (c) => c.g !== NONE && !c.water && (c.stair >= 0 || !BAD_TOP.test(c.top));

// ---------------------------------------------------------------- biomes

const biomes = new Map();
/** 0 = no seasons here (deserts, savannas, jungles, badlands), 1 = seasons, 2 = always cold. Plus 4 for oceans and 8 for deserts. */
export function climate(x, y, z) {
  const k = key(x >> 2, z >> 2);
  let c = biomes.get(k);
  if (c === undefined) {
    let id;
    try {
      id = dim.getBiome({ x, y, z }).id;
    } catch (e) {
      return 0;
    }
    c = /desert|savanna|jungle|mesa|badlands|bamboo|hell|nether|end|cave|deep_dark/.test(id) && !/taiga/.test(id) ? 0 : /frozen|cold_|ice_|snowy|:grove|^grove|_peaks|_slopes/.test(id) ? 2 : 1;
    if (/ocean/.test(id)) c |= 4;
    if (/:desert|^desert/.test(id)) c |= 8;
    if (biomes.size > 20000) biomes.clear();
    biomes.set(k, c);
  }
  return c;
}

// ---------------------------------------------------------------- memory

/**
 * What the season took from each chunk: leaves that dropped, plants under the snow, water under the ice. Saved in the
 * world, so spring puts back exactly what winter took.
 *
 * Minecraft keeps all of it in a single record and writes the whole record again whenever anything in it changed, and warns
 * above 10 MB a minute. So it is packed tightly, and saved together once a minute instead of all the time.
 */
const palette = [], paletteIndex = new Map(), chunks = new Map(), dirty = new Set();
/** Characters in one saved piece at most, and ticks between two saves. */
const PIECE = 12000;
export const SAVE_EVERY = 1200;
/** Chunks being saved right now, and those an older version saved that still have to be packed. */
let saving = [], old;

function loadPalette() {
  for (const [type, states] of JSON.parse(world.getDynamicProperty("palette") ?? "[]")) {
    let p;
    try {
      p = P(type, states);
    } catch (e) {
      p = perm(AIR);
    }
    paletteIndex.set(type + JSON.stringify(states), palette.length);
    palette.push([type, states, p]);
  }
}

function indexOf(permutation) {
  const type = permutation.type.id, states = permutation.getAllStates(), k = type + JSON.stringify(states);
  let i = paletteIndex.get(k);
  if (i === undefined) {
    paletteIndex.set(k, (i = palette.length));
    palette.push([type, states, permutation]);
    world.setDynamicProperty("palette", JSON.stringify(palette.map((p) => [p[0], p[1]])));
  }
  return i;
}

const OFF = 35, LOW = -64;

/** Everything of one kind together, layer by layer from the bottom, as how many places to skip and how many to fill. */
function pack(m) {
  const kinds = new Map();
  for (const [at, column] of m)
    for (const [y, i] of column) {
      let layers = kinds.get(i);
      if (!layers) kinds.set(i, (layers = new Map()));
      let row = layers.get(y);
      if (!row) layers.set(y, (row = []));
      row.push(at);
    }
  const out = [];
  for (const [i, layers] of kinds) {
    out.push(i, layers.size);
    let below = LOW;
    for (const y of [...layers.keys()].sort((a, b) => a - b)) {
      const row = layers.get(y).sort((a, b) => a - b), count = out.push(y - below, 0) - 1;
      below = y;
      for (let k = 0, next = 0; k < row.length; ) {
        const from = row[k];
        let n = 1;
        while (row[k + n] === from + n) n++;
        out.push(from - next, n);
        next = from + n;
        k += n;
        out[count]++;
      }
    }
  }
  let s = "";
  for (const v of out) s += String.fromCharCode(v + OFF);
  return s;
}

function unpack(s, m) {
  let p = 0;
  const read = () => s.charCodeAt(p++) - OFF;
  while (p < s.length) {
    const i = read();
    for (let layers = read(), y = LOW; layers > 0; layers--) {
      y += read();
      for (let runs = read(), at = 0; runs > 0; runs--) {
        at += read();
        for (let n = read(); n > 0; n--, at++) keep(m, at, y, i);
      }
    }
  }
}

function keep(m, at, y, i) {
  const column = m.get(at);
  if (column) column.set(y, i);
  else m.set(at, new Map([[y, i]]));
}

const piece = (id, n) => id + (n ? "," + n : "");

function chunkMemory(x, z) {
  const k = `${x >> 4},${z >> 4}`;
  let m = chunks.get(k);
  if (!m) {
    m = new Map(); // place in chunk -> Map(y -> palette index)
    m.id = k;
    m.parts = m.oldParts = 0;
    let s = "", t;
    while (typeof (t = world.getDynamicProperty(piece("k" + k, m.parts))) === "string") {
      s += t;
      m.parts++;
    }
    unpack(s, m);
    // Saved by a version before 1.13.2: three characters each, for height, place in the chunk and block.
    if (!m.parts)
      while (typeof (t = world.getDynamicProperty(piece("m" + k, m.oldParts))) === "string") {
        for (let i = 0; i < t.length; i += 3) keep(m, t.charCodeAt(i + 1) - 256, t.charCodeAt(i) - 512, t.charCodeAt(i + 2) - 256);
        m.oldParts++;
      }
    chunks.set(k, m);
  }
  return m;
}

const place = (x, z) => (x & 15) | ((z & 15) << 4);

export function remember(x, y, z, permutation) {
  const m = chunkMemory(x, z), at = place(x, z);
  if (!m.has(at)) m.set(at, new Map());
  const column = m.get(at), i = indexOf(permutation);
  if (column.get(y) === i) return;
  column.set(y, i);
  dirty.add(m);
}

export function recall(x, y, z) {
  const i = chunkMemory(x, z).get(place(x, z))?.get(y);
  return i === undefined ? undefined : palette[i];
}

export function drop(x, y, z) {
  const m = chunkMemory(x, z), column = m.get(place(x, z));
  if (!column?.delete(y)) return;
  if (!column.size) m.delete(place(x, z));
  dirty.add(m);
}

/** Everything remembered in one column, lowest first: [y, [type, states, permutation]]. */
export function remembered(x, z) {
  const column = chunkMemory(x, z).get(place(x, z));
  return column ? [...column].sort((a, b) => a[0] - b[0]).map(([y, i]) => [y, palette[i]]) : [];
}

function save(m) {
  dirty.delete(m);
  const s = m.size ? pack(m) : "";
  let n = 0;
  for (; n * PIECE < s.length; n++) world.setDynamicProperty(piece("k" + m.id, n), s.slice(n * PIECE, (n + 1) * PIECE));
  for (let i = n; i < m.parts; i++) world.setDynamicProperty(piece("k" + m.id, i), undefined);
  for (let i = 0; i < m.oldParts; i++) world.setDynamicProperty(piece("m" + m.id, i), undefined);
  m.parts = n;
  m.oldParts = 0;
}

/** Packs what an older version saved. A few chunks at a time, so nobody notices. */
function packOld(until) {
  if (!old) {
    old = world.getDynamicPropertyIds().filter((id) => /^m-?\d+,-?\d+$/.test(id));
    return;
  }
  while (old.length && Date.now() < until) {
    const [x, z] = old.pop().slice(1).split(",").map(Number), known = chunks.has(`${x},${z}`), m = chunkMemory(x << 4, z << 4);
    if (m.oldParts) save(m);
    if (!known) chunks.delete(m.id);
  }
}

/** Called every five ticks. Once a minute everything that changed is saved, spread over a few ticks. */
export function saveSome(tick) {
  const until = Date.now() + 3;
  if (tick % SAVE_EVERY === 0) saving = [...dirty];
  while (saving.length && Date.now() < until) {
    const m = saving.pop();
    if (dirty.has(m)) save(m);
  }
  if (!saving.length && (!old || old.length)) packOld(until);
}

export function saveAll() {
  for (const m of [...dirty]) save(m);
}

/** For tests: throws away what is in memory, as if the world had been closed and opened again. */
export function reload() {
  saveAll();
  chunks.clear();
  columns.clear();
}

export function remind(name, value) {
  world.setDynamicProperty(name, value.length ? JSON.stringify(value) : undefined);
}

export function reminder(name) {
  const s = world.getDynamicProperty(name);
  return typeof s === "string" ? JSON.parse(s) : undefined;
}

const HOT = ["fire", "soul_fire", "lava", "flowing_lava", "lit_furnace", "lit_smoker", "lit_blast_furnace"].map((n) => "minecraft:" + n);
const CAMPFIRES = ["minecraft:campfire", "minecraft:soul_campfire"];
/** Is there anything here to warm your hands at? */
export function hearth(x0, y0, z0, x1, y1, z1) {
  try {
    const area = new BlockVolume({ x: x0, y: y0, z: z0 }, { x: x1, y: y1, z: z1 });
    if (dim.containsBlock(area, { includeTypes: HOT }, true)) return true;
    for (const p of dim.getBlocks(area, { includeTypes: CAMPFIRES }, true).getBlockLocationIterator()) if (!dim.getBlock(p).permutation.getState("extinguished")) return true;
  } catch (e) {
    /* the edge of the loaded world */
  }
  return false;
}
