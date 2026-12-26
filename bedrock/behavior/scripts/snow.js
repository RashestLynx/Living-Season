import { config } from "./config.js";
import { clamp, noise, now } from "./clock.js";
import * as W from "./world.js";
import { col, typeAt, block, perm, SIDES, NONE, SNOW, PILE, FLOOD, AIR, rnd } from "./world.js";
import * as Frost from "./frost.js";
import { later } from "./later.js";
import { pileAt } from "./leaves.js";
import { dusting } from "./glacier.js";

/** Snow is measured per column, in layers (8 layers = one block), sitting on the ground. */
export const ROOF_LIMIT = 8, STEEP_ROOF_LIMIT = 4;

const layersOf = (b) => (b.typeId === SNOW ? b.permutation.getState("ls:layers") : b.typeId === "minecraft:snow_layer" ? b.permutation.getState("height") + 1 : 0);

export function depth(x, g, z) {
  let d = 0;
  for (let y = g; ; y++) {
    const b = block(x, y, z), n = b ? layersOf(b) : 0;
    d += n;
    if (n < 8) return d;
  }
}

export const depthAt = (x, z) => {
  const g = col(x, z).g;
  return g === NONE ? 0 : depth(x, g, z);
};

const coverable = (t) => t === AIR || W.isLight(t) || W.isSnow(t) || t === PILE || W.isPlant(t);

/** Can snow lie here at all? Not on water or ice, not next to a torch. */
export function canLie(x, z) {
  const c = col(x, z);
  return W.flatTop(c) && coverable(typeAt(x, c.g, z)) && !W.warm(x, z);
}

/** Rewrites a column so it is exactly `layers` deep. Returns the depth actually reached. */
export function setDepth(x, g, z, layers) {
  if (g === NONE) return 0;
  const old = depth(x, g, z);
  if (old === layers) return old;
  if (layers > 0 && old === 0) {
    // What melts out of the snow in spring is the field as it was.
    if (typeAt(x, g, z) === W.FROZEN_CROP) Frost.unfreeze(x, g - 1, z);
    if (!canLie(x, z)) return 0;
  }
  const cells = Math.max((old + 7) >> 3, (layers + 7) >> 3);
  if (layers > old) {
    for (let i = old >> 3; i < (layers + 7) >> 3; i++) {
      if (coverable(typeAt(x, g + i, z))) continue;
      layers = Math.max(old, i * 8);
      break;
    }
  }
  // Top down when shrinking and bottom up when growing, so nothing is ever left hanging.
  for (let k = 0; k < cells; k++) {
    const i = layers < old ? cells - 1 - k : k, y = g + i, was = block(x, y, z);
    if (!was) return old;
    const n = clamp(layers - i * 8, 0, 8), t = was.typeId;
    if (n > 0) {
      if (W.isPlant(t)) {
        cover(was);
        // Wild plants come back in spring. What somebody sowed does not: the snow kills it.
        if (W.isSown(t)) for (const h of [y, y + 1]) W.drop(x, h, z);
      }
      if (t !== SNOW || layersOf(was) !== n) W.put(x, y, z, perm(SNOW, { "ls:layers": n }));
    } else if (W.isSnow(t)) W.clear(x, y, z);
  }
  if (layers === 0) restorePlants(x, z);
  return layers;
}

/** Remembers a plant that is about to disappear under something, both halves of it if it is a tall one. */
export function cover(b) {
  const { x, y, z } = b, p = b.permutation;
  W.remember(x, y, z, p);
  if (p.getState("upper_block_bit") !== false) return;
  const up = block(x, y + 1, z);
  if (up?.typeId !== b.typeId) return;
  W.remember(x, y + 1, z, up.permutation);
  // Take the lower half first, or removing the top breaks it and drops an item.
  W.clear(x, y, z);
  W.clear(x, y + 1, z);
}

const SOIL = /grass|dirt|podzol|mycelium|farmland|mud|moss|sand|clay|gravel|stone$/;

/** Puts back whatever was growing here before the snow, or the flood, covered it. */
export function restorePlants(x, z) {
  for (const [y, [type, , saved]] of W.remembered(x, z)) {
    if (!W.isPlant(type)) continue;
    const there = typeAt(x, y, z);
    if (there === "" || W.isSnow(there) || there === FLOOD || there === PILE) continue;
    // Grass comes up again once the ground it stood on does.
    if (W.isTuft(type) && now.clock.dead(x, y, z)) continue;
    W.drop(x, y, z);
    if (there !== AIR) continue;
    const under = typeAt(x, y - 1, z);
    if (under === W.DRY || under === W.FROZEN) W.put(x, y - 1, z, perm(W.GRASS));
    // The weight of snow turns farmland to dirt. Put the field back as well as the crop.
    if (W.isCrop(type) && under === "minecraft:dirt") W.put(x, y - 1, z, perm("minecraft:farmland"));
    if (under === type || (SOIL.test(under) && under !== W.BURNED) || under === W.FROZEN) W.put(x, y, z, saved);
  }
}

const SNOWS = [SNOW, "minecraft:snow_layer"];

/**
 * Snow that lies neither on the ground nor on top of the tree. It was left behind when the leaves under it went, or
 * covered when new ones grew above it. Hanging in the air it drops at once, and once it thaws up to `layers` of the rest go.
 */
export function leftover(x, z, layers) {
  const { g, bare } = col(x, z);
  if (g === NONE) return;
  const tops = [bare, g].map((y) => [y, y + ((depth(x, y, z) + 7) >> 3)]);
  let y = Math.min(319, g + 32);
  for (let i = 0; i < 24 && y > bare; i++) {
    const b = W.snowBelow(x, y, z, y - bare, SNOWS);
    if (!b || b.y < bare) return;
    y = b.y;
    if (tops.some(([from, to]) => y >= from && y < to)) continue;
    const left = typeAt(x, y - 1, z) === AIR ? 0 : layersOf(b) - layers;
    if (left <= 0) W.clear(x, y, z);
    else if (layers > 0) W.put(x, y, z, perm(SNOW, { "ls:layers": left }));
  }
}

// ---------------------------------------------------------------- falling and sliding

/** Snow gets deeper with altitude, and the canopy only ever holds a dusting. */
export const snowfallCap = (c, x, z) => (W.isLeaf(c.top) ? 2 : c.top === W.GLACIER ? dusting(x, z) : 14 + clamp(Math.floor((c.g - 66) / 3), 0, 20));

/** Falling snow evens itself out: a flake lands on the lowest of the level columns around it. */
export function snowfall(x, g, z, layers) {
  let low = depth(x, g, z), bx = x, bz = z;
  if (low > 0)
    for (const [dx, dz] of SIDES) {
      if (col(x + dx, z + dz).g !== g) continue;
      const d = depth(x + dx, g, z + dz);
      // A column kept bare by the wind stays bare.
      if (d < low && d > 0) {
        low = d;
        bx = x + dx;
        bz = z + dz;
      }
    }
  deposit(bx, bz, layers);
}

/** Snow lands on a column, then the one rule is applied. */
export function deposit(x, z, layers) {
  const c = col(x, z), g = c.g;
  if (g === NONE) return;
  const was = depth(x, g, z), steep = c.stair >= 0;
  if (now.replay) {
    // Nobody comes home to a wrecked house: roofs fill up to the brink but hold until you are there to see it.
    const limit = steep ? STEEP_ROOF_LIMIT : was + layers >= ROOF_LIMIT - 1 && unsupportedRoof(x, z) ? ROOF_LIMIT : 0;
    if (limit) {
      if (was < limit - 1) setDepth(x, g, z, Math.min(limit - 1, was + layers));
      return;
    }
  }
  const got = setDepth(x, g, z, was + layers);
  if (got <= was) return;
  if (steep) {
    if (got >= STEEP_ROOF_LIMIT) dumpRoof(x, z);
  } else if (!(got >= ROOF_LIMIT && config.roofsCollapse && collapseRoof(x, z))) {
    // Every layer finds its own way down, or a sped up winter would be full of pillars.
    for (let i = got - was; i > 0 && slide(x, z) > 0; i--);
  }
}

/**
 * Mountain snow has one rule: a pile two layers taller than its downhill neighbour slides.
 * On level ground snow holds a gentler heap instead, five layers per block.
 */
export function slide(x, z) {
  let steps = 0;
  for (; steps < 48; steps++) {
    const g = col(x, z).g, d = depth(x, g, z);
    if (d < 2) break;
    let best = 0, bx = 0, bz = 0;
    for (const [dx, dz] of SIDES) {
      const nx = x + dx, nz = z + dz, ng = col(nx, nz).g;
      if (ng === NONE || ng > g || ng < g - 2) continue;
      const excess = d - depth(nx, ng, nz) - (ng < g ? 2 : 6);
      if (excess + 1 > best && canLie(nx, nz)) {
        best = excess + 1;
        bx = nx;
        bz = nz;
      }
    }
    if (best === 0) break;
    const bg = col(bx, bz).g, bd = depth(bx, bg, bz);
    if (setDepth(bx, bg, bz, bd + 1) <= bd) break;
    setDepth(x, g, z, d - 1);
    if (rnd(4) === 0) W.puff("ls:snow_puff", bx + 0.5, bg + bd / 8 + 0.3, bz + 0.5);
    x = bx;
    z = bz;
  }
  return steps;
}

// ---------------------------------------------------------------- roofs

/** Which way a stair climbs, by its weirdo_direction. */
const CLIMB = [[1, 0], [-1, 0], [0, 1], [0, -1]];
const sliding = new Set();

/** The whole side of a steep roof lets go, lowest row first, and lands in front of the wall below. */
export function dumpRoof(x, z) {
  const first = col(x, z), facing = first.stair;
  if (facing < 0 || sliding.has(W.key(x, z))) return;
  const [ux, uz] = CLIMB[facing], dx = -ux, dz = -uz;
  const side = [[x, first.g, z]], seen = new Set([W.key(x, z)]);
  for (let i = 0; i < side.length && side.length < 400; i++) {
    const [cx, cg, cz] = side[i];
    for (const [sx, sz] of SIDES) {
      const nx = cx + sx, nz = cz + sz, n = col(nx, nz), k = W.key(nx, nz);
      if (n.stair !== facing || Math.abs(n.g - cg) > 1 || seen.has(k)) continue;
      seen.add(k);
      side.push([nx, n.g, nz]);
    }
  }
  const lowest = Math.min(...side.map((c) => c[1]));
  W.sound("dig.snow", x, first.g, z, 2, 0.5);
  for (const [cx, cg, cz] of side) {
    const k = W.key(cx, cz);
    if (sliding.has(k)) continue;
    sliding.add(k);
    later(1 + (cg - lowest) * 3, () => {
      sliding.delete(k);
      const d = col(cx, cz).g === cg ? depth(cx, cg, cz) : 0;
      if (!d) return;
      setDepth(cx, cg, cz, 0);
      let ex = cx, ez = cz, e;
      for (let i = 0; i < 24; i++) {
        ex += dx;
        ez += dz;
        e = col(ex, ez);
        if (e.g === NONE) return;
        if (e.stair < 0) break;
      }
      for (let i = 0; i < d; i++) {
        const out = rnd(10), far = out < 5 ? 0 : out < 8 ? 1 : 2;
        heap(ex + dx * far, ez + dz * far, cg);
      }
      W.puff("ls:snow_powder", ex + 0.5, e.g + 1.2, ez + 0.5);
      if (rnd(4) === 0) W.sound("step.snow", ex, e.g, ez, 2, 0.6);
    });
  }
}

/** Drops one layer without letting it climb back above the height it fell from. */
function heap(x, z, from) {
  const g = col(x, z).g;
  if (g === NONE || g >= from) return;
  const d = depth(x, g, z);
  // Two and a half blocks is plenty for a front door; most of the rest bursts into powder.
  if (d > 20 && rnd(8) !== 0) return;
  if (g + (d + 1) / 8 < from - 1 && setDepth(x, g, z, d + 1) > d) slide(x, z);
}

const NATURAL = /grass_block|dirt|podzol|mycelium|mud$|^minecraft:(stone|granite|diorite|andesite|deepslate|tuff)$|sand|gravel|clay|terracotta$|calcite|minecraft:snow|powder_snow|farmland|grass_path|magma|ice$|moss/;
const STRONG = /obsidian|iron_block|gold_block|diamond_block|netherite_block|reinforced|end_bricks|bedrock|barrier|chest|furnace|beacon|shulker|spawner|command|structure|^ls:/;
const hollow = (t) => t === AIR || W.isLoose(t) || /torch|lantern|vine|carpet$/.test(t);
/** Two blocks of nothing below the roof. */
const hollowUnder = (x, g, z) => hollow(typeAt(x, g - 2, z)) && hollow(typeAt(x, g - 3, z));

/** A roof block with air below it on every side: nothing nearby is holding it up. */
export function unsupportedRoof(x, z) {
  const c = col(x, z);
  if (c.g === NONE || c.water || c.stair >= 0 || NATURAL.test(c.top) || STRONG.test(c.top) || W.isLog(c.top) || W.isLeaf(c.top) || !hollowUnder(x, c.g, z)) return false;
  for (const [dx, dz] of SIDES) {
    const n = col(x + dx, z + dz);
    if (n.g < c.g || typeAt(x + dx, c.g - 1, z + dz) === AIR || !hollowUnder(x + dx, c.g, z + dz)) return false;
  }
  return true;
}

/** Flat roofs break at eight. Takes the unsupported middle with it and drops the snow inside. */
export function collapseRoof(x, z) {
  if (!unsupportedRoof(x, z)) return false;
  const g = col(x, z).g, hole = [[x, z]], seen = new Set([W.key(x, z)]);
  for (let i = 0; i < hole.length && hole.length < 64; i++)
    for (const [dx, dz] of SIDES) {
      const nx = hole[i][0] + dx, nz = hole[i][1] + dz, k = W.key(nx, nz);
      if (seen.has(k) || col(nx, nz).g !== g || depth(nx, g, nz) < ROOF_LIMIT - 2 || !unsupportedRoof(nx, nz)) continue;
      seen.add(k);
      hole.push([nx, nz]);
    }
  const loads = hole.map(([hx, hz]) => {
    const d = depth(hx, g, hz);
    setDepth(hx, g, hz, 0);
    return d;
  });
  for (const [hx, hz] of hole) {
    W.smash(hx, g - 1, hz);
    W.forget(hx, hz);
  }
  W.sound("mob.zombie.woodbreak", x, g, z, 1.5, 0.6);
  hole.forEach(([hx, hz], i) => {
    const floor = col(hx, hz).g;
    if (floor === NONE || floor >= g) return;
    setDepth(hx, floor, hz, depth(hx, floor, hz) + loads[i]);
    W.puff("ls:snow_powder", hx + 0.5, floor + 1, hz + 0.5);
  });
  return true;
}

// ---------------------------------------------------------------- wind

/** How many layers can lie at this spot before they stick up into the wind. 0 = fully exposed. */
export function shelter(clock, x, z) {
  const here = col(x, z).wind;
  if (here === NONE) return 0;
  let best = 0, prev = here;
  for (let d = 1; d <= 14; d++) {
    const h = col(x - Math.round(clock.windX * d), z - Math.round(clock.windZ * d)).wind;
    if (h === NONE) break;
    // Only a wall counts: ground that merely slopes does not shelter anything.
    if (h - prev >= 2) best = Math.max(best, (h - here) * 8 - (d - 1) * 5);
    prev = h;
  }
  return best;
}

/** How far away the wall is that the wind hits next, up to six blocks. 0 = none. */
export function facing(clock, x, z) {
  let prev = col(x, z).wind;
  for (let d = 1; d <= 6 && prev !== NONE; d++) {
    const h = col(x + Math.round(clock.windX * d), z + Math.round(clock.windZ * d)).wind;
    if (h !== NONE && h - prev >= 2) return d;
    prev = h;
  }
  return 0;
}

/**
 * How deep snow or leaves may lie that far in front of a wall the wind hits.
 * Leaves are pinned against it. Snow is swept away right at the wall and makes a low drift a little way out.
 */
export function front(clock, x, z, d, leaves) {
  // Not the same everywhere, or it looks like a hedge.
  if (leaves) return d === 1 ? 1 + Math.floor(noise(x, 53, z) * 5) : d === 2 ? Math.floor(noise(x, 53, z) * 3) : 0;
  if (d <= 1) return 0;
  // A little higher than what lies in the open, farther upwind.
  const g = col(x, z).g;
  let open = 0, n = 0;
  for (const far of [6, 8, 10]) {
    const ox = x - Math.round(clock.windX * far), oz = z - Math.round(clock.windZ * far), og = col(ox, oz).g;
    if (og === NONE || Math.abs(og - g) > 1) continue;
    open += depth(ox, og, oz);
    n++;
  }
  if (n) open = Math.round(open / n);
  const gap = Math.min(4, Math.floor(open * 0.3)), peak = Math.min(14, open + Math.min(4, open + 1));
  const deep = d === 2 ? gap : d === 3 ? Math.min(gap + 5, peak - 1) : d === 4 ? peak : d === 5 ? Math.max(peak - 2, 0) : Math.min(open + 1, 14);
  // Never so much that it breaks a roof.
  return deep >= ROOF_LIMIT && unsupportedRoof(x, z) ? ROOF_LIMIT - 1 : deep;
}

/** Finds where something blown from here comes to rest: the first sheltered column downwind with room left. Some of it does not get past the wall. */
export function lee(clock, x, z, reach, leaves) {
  const side = (Math.random() - 0.5) * 0.5, spin = rnd(3) - 1, stops = rnd(4) === 0;
  const dx = clock.windX - clock.windZ * side, dz = clock.windZ + clock.windX * side;
  for (let d = 1; d <= reach; d++) {
    const cx = x + Math.round(dx * d) + (Math.abs(clock.windZ) > 0.5 ? spin : 0), cz = z + Math.round(dz * d) + (Math.abs(clock.windX) > 0.5 ? spin : 0);
    const room = shelter(clock, cx, cz);
    if (room === 0) {
      const wall = stops ? facing(clock, cx, cz) : 0, y = wall ? col(cx, cz).g : NONE;
      if (y !== NONE && (leaves ? pileAt(cx, y, cz) : depth(cx, y, cz)) < front(clock, cx, cz, wall, leaves)) return [cx, y, cz];
      continue;
    }
    const g = col(cx, cz).g;
    if (g === NONE) return undefined;
    if ((leaves ? pileAt(cx, g, cz) : depth(cx, g, cz)) < (leaves ? Math.min(room, 14) : room)) return [cx, g, cz];
  }
  return undefined;
}

/** What the wind sweeps off right in front of a wall swirls back and lands in the drift a little way out. */
function swirl(clock, x, z, wall) {
  if (wall > 2 || rnd(3) === 0) return undefined;
  const back = 3 + rnd(3) - wall, cx = x - Math.round(clock.windX * back), cz = z - Math.round(clock.windZ * back), g = col(cx, cz).g;
  if (g === NONE || Math.abs(g - col(x, z).g) > 1) return undefined;
  const there = facing(clock, cx, cz);
  return there && depth(cx, g, cz) < front(clock, cx, cz, there, false) ? [cx, g, cz] : undefined;
}

/** Wind does to snow what it did to leaves: little on the side it hits, and the other side buried to the roof. False once it has nothing to do here. */
export function drift(clock, x, g, z, d) {
  const c = col(x, z);
  if (d < 1 || W.isLeaf(c.top) || c.stair >= 0) return false;
  const room = shelter(clock, x, z), wall = room === 0 ? facing(clock, x, z) : 0, bare = wall > 0;
  if (d <= room || (bare && d <= front(clock, x, z, wall, false)) || (!bare && d < 4)) return false;
  // In the open only some of the gusts take anything along.
  if (!bare && rnd(6) !== 0) return true;
  const to = (bare && swirl(clock, x, z, wall)) || lee(clock, x, z, 28, false);
  if (!bare && !to) return false;
  setDepth(x, g, z, d - 1);
  if (to) {
    setDepth(...to, depth(...to) + 1);
    slide(to[0], to[2]);
  }
  // Taking snow away can leave the pile uphill too tall.
  for (const [dx, dz] of SIDES) if (col(x + dx, z + dz).g > g) slide(x + dx, z + dz);
  return true;
}
