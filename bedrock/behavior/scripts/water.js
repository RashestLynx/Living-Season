import { config } from "./config.js";
import { now } from "./clock.js";
import * as W from "./world.js";
import { col, block, typeAt, perm, SIDES, NONE, FLOOD, PILE, AIR, THIN, some, rnd } from "./world.js";
import { setDepth, cover, restorePlants } from "./snow.js";

/**
 * The spring sun, and where the snow goes. Sunlit snow melts first, so what is left traces every shadow.
 * Each melted layer becomes one level of water that runs downhill into hollows and rivers and makes them rise.
 */
const runoff = new Map();
const POND = 160, REACH = 320;

/** Fraction (0..1) of the day this spot is in direct sun, with the sun leaning toward the south. */
export function sun(clock, x, y, z) {
  const e = clock.noonSun();
  let lit = 0;
  for (let i = -1; i <= 1; i++) {
    const h = (i * 40 * Math.PI) / 180;
    const dx = Math.sin(h), dy = Math.cos(h) * Math.sin(e), dz = Math.cos(h) * Math.cos(e);
    let blocked = false;
    for (let t = 1; t < 24 && !blocked; t += t < 6 ? 1 : 2) {
      const cx = Math.floor(x + 0.5 + dx * t), cz = Math.floor(z + 0.5 + dz * t);
      if (cx === x && cz === z) continue;
      if (col(cx, cz).g > y + dy * t) blocked = true;
    }
    if (!blocked) lit += i === 0 ? 2 : 1;
  }
  return lit / 4;
}

export function melt(clock, x, g, z, d, boost) {
  const thaw = clock.thaw(g);
  if (thaw <= 0 || !(now.fast || now.replay || now.day)) return;
  const s = sun(clock, x, g + d / 8, z);
  // Direct noon light does the work. Shade melts slowly from the start and goes for good late in spring.
  const rate = s >= 0.5 ? 0.45 * s * thaw : clock.shadeThaws(g) ? 0.3 : 0.03 * thaw;
  const layers = Math.min(some(rate * boost), d);
  if (!layers) return;
  setDepth(x, g, z, d - layers);
  if (!config.floods || now.longAgo) return;
  // Deep drifts and avalanche debris shed more than the ground can soak up.
  const share = config.meltwaterRunoff * (d > 16 ? 2 : 1);
  let units = 0;
  for (let i = 0; i < layers; i++) if (Math.random() < share) units++;
  if (units) pour(x, z, units);
}

/** Water appearing at a column. What melts close together runs off together. */
export function pour(x, z, units) {
  const k = W.key(x >> 2, z >> 2), had = runoff.get(k);
  if (had) had[2] += units;
  else runoff.set(k, [x, z, units]);
}

export const running = () => runoff.size;

export function flow(until) {
  for (const [k, [x, z, units]] of runoff) {
    runoff.delete(k);
    run(x, z, units);
    if (Date.now() >= until) return;
  }
}

/** Bare ground height, treating floodwater and snow as if they were not there. */
const bed = (x, z) => col(x, z).bare;
const isRiver = (c) => c.water || c.low === "minecraft:ice" || c.low === THIN;

export function level(x, g, z) {
  const b = block(x, g, z);
  return b?.typeId === FLOOD ? b.permutation.getState("ls:depth") : 0;
}

function floodable(x, g, z) {
  const t = typeAt(x, g, z);
  return t === AIR || t === FLOOD || t === PILE || W.isPlant(t) || W.isLight(t);
}

/** Runs downhill to the lowest place it can reach, then fills it one level at a time, spilling over any rim. */
function run(x, z, units) {
  let g = bed(x, z);
  for (let hop = 0; hop < 24 && g !== NONE; hop++) {
    for (let step = 0; step < 64; step++) {
      let bx = x, bz = z, bg = g;
      for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) {
        const n = bed(x + dx, z + dz);
        if (n !== NONE && n < bg) {
          bg = n;
          bx = x + dx;
          bz = z + dz;
        }
      }
      if (bg === g) break;
      x = bx;
      z = bz;
      g = bg;
    }
    const river = isRiver(col(x, z));
    if (river && W.climate(x, g, z) & 4) return;
    // Look outward over the level: either there is lower ground to spill to, or this is where it pools.
    const pool = [[x, z]], seen = new Set([W.key(x, z)]);
    let spill, closed = true, land = 0;
    for (let i = 0; i < pool.length && !spill; i++) {
      const [cx, cz] = pool[i];
      if (!isRiver(col(cx, cz))) land++;
      if (land > POND || i > REACH) {
        closed = false;
        break;
      }
      for (const [dx, dz] of SIDES) {
        const nx = cx + dx, nz = cz + dz, k = W.key(nx, nz);
        if (seen.has(k)) continue;
        seen.add(k);
        const ng = bed(nx, nz);
        if (ng === NONE || ng > g) continue;
        if (ng < g) {
          spill = [nx, nz];
          break;
        }
        if (floodable(nx, g, nz)) pool.push([nx, nz]);
      }
    }
    if (spill) {
      [x, z] = spill;
      g = bed(x, z);
      continue;
    }
    // Open plains soak it up unless there is a lot of it in one place.
    if (!closed && !river && units < 4 && rnd(3) !== 0) return;
    return fill(g, pool, units);
  }
}

function fill(g, pool, units) {
  const here = new Set(pool.map(([x, z]) => W.key(x, z)));
  let from = 0;
  for (let u = 0; u < units; u++) {
    let placed = false;
    for (let i = from; i < pool.length && !placed; i++) {
      const [x, z] = pool[i], w = level(x, g, z);
      if (w >= 8 || !floodable(x, g, z)) continue;
      // Same rule as snow: never two levels above the water next to it.
      if (w > 0 && SIDES.some(([dx, dz]) => here.has(W.key(x + dx, z + dz)) && w - level(x + dx, g, z + dz) >= 1 && floodable(x + dx, g, z + dz))) continue;
      raise(x, g, z, w + 1);
      placed = true;
      from = w === 0 ? i + 1 : 0;
    }
    if (!placed && from === 0) return;
    if (!placed) {
      from = 0;
      u--;
    }
  }
}

function raise(x, g, z, depth) {
  const was = block(x, g, z);
  if (!was) return;
  const t = was.typeId;
  if (W.isCrop(t)) W.smash(x, g, z); // the harvest floats away
  else if (W.isPlant(t)) cover(was);
  W.put(x, g, z, perm(FLOOD, { "ls:depth": depth }));
}

function small(x, g, z) {
  let wet = 0;
  for (let dx = -3; dx <= 3; dx++) for (let dz = -3; dz <= 3; dz++) if (typeAt(x + dx, g, z + dz) === FLOOD) wet++;
  return wet < 30;
}

/** Summer: shallow edges go first, so small ponds vanish and big ones only shrink. */
export function evaporate(x, z, boost) {
  const c = col(x, z), g = c.bare;
  if (g === NONE) return;
  const w = level(x, g, z);
  if (!w) return;
  let open = 0;
  for (const [dx, dz] of SIDES) if (bed(x + dx, z + dz) === g && level(x + dx, g, z + dz) < w) open++;
  const chance = isRiver(c) || w <= 3 ? 0.12 : open === 0 ? 0.002 : small(x, g, z) ? 0.08 : 0.012;
  const n = Math.min(w, some(chance * boost));
  if (!n) return;
  if (w > n) W.put(x, g, z, perm(FLOOD, { "ls:depth": w - n }));
  else dry(x, g, z);
}

export function dry(x, g, z) {
  W.clear(x, g, z);
  restorePlants(x, z);
}
