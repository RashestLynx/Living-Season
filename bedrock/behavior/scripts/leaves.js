import { config } from "./config.js";
import { clamp, noise, now } from "./clock.js";
import * as W from "./world.js";
import { col, block, typeAt, perm, SIDES, NONE, LEAF, PILE, AIR, KINDS, rnd } from "./world.js";
import { setDepth, shelter, facing, front, lee, restorePlants, cover } from "./snow.js";

/**
 * Bedrock cannot recolour a leaf, and a tree whose leaves are swapped one at a time lets the rest wither. So when fall
 * comes a whole tree is swapped at once for leaves of our own that still look green, and those turn one by one.
 */
const queue = [], queued = new Set();
const GREEN = 0;
/** Chance that something happened at least once, for however many visits are rolled into one. */
const likely = (rate) => Math.random() < 1 - Math.exp(-rate);

export const leafWork = () => queue.length;

function enqueue(x, y, z) {
  const k = `${x},${y},${z}`;
  if (queued.has(k)) return;
  queued.add(k);
  queue.push([x, y, z]);
}

const natural = (b) => b && W.isDeciduous(b.typeId) && !b.permutation.getState("persistent_bit");

/** Swaps the trees that were found, following the branches until nothing is left hanging. */
export function swapSome(budget) {
  let n = 0;
  while (queue.length && n < budget) {
    const [x, y, z] = queue.pop(), b = block(x, y, z);
    n++;
    if (!natural(b)) continue;
    b.setPermutation(perm(LEAF, { "ls:kind": KINDS.indexOf(b.typeId), "ls:tint": GREEN }));
    for (let dx = -1; dx <= 1; dx++) for (let dy = -1; dy <= 1; dy++) for (let dz = -1; dz <= 1; dz++)
      if (dx || dy || dz) if (natural(block(x + dx, y + dy, z + dz))) enqueue(x + dx, y + dy, z + dz);
  }
  if (!queue.length) queued.clear();
}

/** Whole patches share a colour, with the odd block that disagrees: 1 rust, 2 orange, 3 gold, 4 olive. */
function colour(x, y, z, kind) {
  const patch = noise(x >> 2, 0, z >> 2) * 0.65 + noise(x, y, z) * 0.35;
  if (kind === 2) return patch < 0.55 ? 3 : patch < 0.8 ? 4 : 2;
  return patch < 0.38 ? 1 : patch < 0.6 ? 2 : patch < 0.78 ? 3 : 4;
}

/** Goes down through the canopy of one column: leaves turn, drop, or go back to being ordinary leaves. */
export function canopy(clock, x, z, boost) {
  const c = col(x, z);
  if (c.g === NONE || !W.isLeaf(c.top)) return;
  const top = c.g - 1, floor = Math.max(c.bare, top - 24);
  let fell = false;
  for (let y = top; y >= floor; y--) {
    const b = block(x, y, z);
    if (!b) return;
    if (b.typeId !== LEAF) {
      if ((clock.leafTurn(y) > 0 && clock.local(y) > 1.9) && natural(b)) enqueue(x, y, z);
      continue;
    }
    const kind = b.permutation.getState("ls:kind"), tint = b.permutation.getState("ls:tint");
    if (clock.leavesRegrow(y)) {
      b.setPermutation(perm(KINDS[kind], { persistent_bit: false, update_bit: false }));
      continue;
    }
    if (tint === GREEN && clock.local(y) >= 2 && clock.leafTurn(y) > noise(x, y, z) * 0.7 + 0.1) b.setPermutation(perm(LEAF, { "ls:kind": kind, "ls:tint": colour(x, y, z, kind) }));
    // Felled trees: these leaves cannot wither by themselves.
    if (!now.replay && rnd(6) === 0 && !W.logNear(x, y, z)) {
      W.smash(x, y, z);
      fell = true;
      continue;
    }
    if (!config.leavesFall || !likely(clock.leafDrop(y) * 0.03 * boost)) continue;
    if (y === top) setDepth(x, c.g, z, 0);
    W.remember(x, y, z, perm(KINDS[kind], { persistent_bit: false, update_bit: false }));
    W.clear(x, y, z);
    fell = true;
    W.puff("ls:leaf_drop", x + 0.5, y + 0.3, z + 0.5);
    blow(clock, x, z);
  }
  if (fell) W.forget(x, z);
}

/** Turns one column of leaves into what this time of year makes of it, all at once. True if any fell. */
export function paint(clock, x, z) {
  const c = col(x, z);
  if (c.g === NONE || !W.isLeaf(c.top)) return false;
  const top = c.g - 1, floor = Math.max(c.bare, top - 24);
  let fell = false;
  for (let y = top; y >= floor; y--) {
    const b = block(x, y, z), ours = b?.typeId === LEAF;
    if (!ours && !natural(b)) continue;
    const l = clock.leafYear(y), kind = ours ? b.permutation.getState("ls:kind") : KINDS.indexOf(b.typeId), turned = clock.leafTurn(y);
    if (clock.leavesRegrow(y)) {
      if (ours) b.setPermutation(perm(KINDS[kind], { persistent_bit: false, update_bit: false }));
      continue;
    }
    if (turned <= 0) continue;
    // The same share as would have dropped one by one by now.
    const days = l <= 0.2 ? 9 : l < 2.45 ? 0 : l < 3.05 ? (l - 2.45) ** 2 / 1.2 : l - 2.75;
    if (config.leavesFall && 1 - Math.exp(-19.5 * days) > noise(x, y + 97, z)) {
      if (y === top) setDepth(x, c.g, z, 0);
      W.remember(x, y, z, perm(KINDS[kind], { persistent_bit: false, update_bit: false }));
      W.clear(x, y, z);
      fell = true;
      continue;
    }
    const tint = turned > noise(x, y, z) * 0.7 + 0.1 ? colour(x, y, z, kind) : GREEN;
    if (!ours || b.permutation.getState("ls:tint") !== tint) b.setPermutation(perm(LEAF, { "ls:kind": kind, "ls:tint": tint }));
  }
  if (fell) W.forget(x, z);
  return fell;
}

/** Leaves come back where they were, provided the trunk is still standing. */
export function regrow(clock, x, z, boost) {
  let any = false;
  for (const [y, [type, , saved]] of W.remembered(x, z)) {
    if (!W.isDeciduous(type) || !clock.leavesRegrow(y) || !likely(0.02 * boost)) continue;
    const there = typeAt(x, y, z);
    if (there === "") continue;
    W.drop(x, y, z);
    if ((there === AIR || W.isSnow(there)) && W.logNear(x, y, z)) any = W.put(x, y, z, saved);
  }
  if (any) W.forget(x, z);
}

/** Some leaves ride the wind until a wall shelters them. The rest settle in heaps around the tree. */
function blow(clock, x, z) {
  if (rnd(5) > 1 && shelter(clock, x, z) <= 0) {
    const to = lee(clock, x, z, 32, true);
    if (to) return addPile(to[0], to[2], 2);
  }
  const cx = x + Math.round(clock.windX * Math.random() * 2 + rnd(3) - 1), cz = z + Math.round(clock.windZ * Math.random() * 2 + rnd(3) - 1);
  const c = col(cx, cz);
  if (c.bare !== NONE && pileAt(cx, c.bare, cz) < heap(cx, cz) && !W.isLog(c.low)) addPile(cx, cz, 2);
}

/** How deep leaves lie in the open: patchy, from a thin cover to heaps deep enough to land in. */
const heap = (x, z) => 1 + Math.floor(noise(x >> 1, 7, z >> 1) * 6);

/** Wind picks loose piles up again and carries them to the nearest wall. */
export function sweep(clock, x, g, z) {
  const have = pileAt(x, g, z);
  if (have <= heap(x, z) || shelter(clock, x, z) > 0) return;
  // Pinned against a wall.
  const wall = facing(clock, x, z);
  if (wall && have <= front(clock, x, z, wall, true)) return;
  const to = lee(clock, x, z, 24, true);
  if (!to) return;
  setPile(x, g, z, have, have - 1);
  addPile(to[0], to[2], 1);
}

export function pileAt(x, g, z) {
  let n = 0;
  for (let y = g; ; y++) {
    const b = block(x, y, z);
    if (b?.typeId !== PILE) return n;
    n += b.permutation.getState("ls:layers");
  }
}

function free(x, g, z) {
  const t = typeAt(x, g, z), c = col(x, z);
  return (t === AIR || t === PILE || W.isTuft(t)) && !c.water && c.stair < 0 && !/ice$|slab|fence|water|lava/.test(c.low);
}

export function addPile(x, z, layers) {
  for (let i = 0; i < layers; i++) {
    // Settle toward the lowest neighbour so heaps get sloping sides.
    let cx = x, cz = z;
    for (let step = 0; step < 4; step++) {
      const g = col(cx, cz).bare, n = pileAt(cx, g, cz);
      const to = SIDES.map(([dx, dz]) => [cx + dx, cz + dz]).filter(([nx, nz]) => col(nx, nz).bare === g && n - pileAt(nx, g, nz) >= 4 && free(nx, g, nz)).pop();
      if (!to) break;
      [cx, cz] = to;
    }
    const g = col(cx, cz).bare;
    if (g === NONE || !free(cx, g, cz)) continue;
    const n = pileAt(cx, g, cz);
    if (n < 24) setPile(cx, g, cz, n, n + 1);
  }
}

function setPile(x, g, z, old, want) {
  for (let i = Math.max(old, want) >> 3; i >= 0; i--) {
    const was = block(x, g + i, z), n = clamp(want - i * 8, 0, 8);
    if (!was) continue;
    if (n > 0) {
      if (was.typeId !== PILE && was.typeId !== AIR && !W.isTuft(was.typeId)) continue;
      if (W.isTuft(was.typeId)) cover(was);
      W.put(x, g + i, z, perm(PILE, { "ls:layers": n, "ls:tint": colour(x, g + i, z, 0) }));
    } else if (was.typeId === PILE) W.clear(x, g + i, z);
  }
  if (want === 0) restorePlants(x, z);
}

/** Piles rot away during spring. */
export function rot(x, g, z) {
  const have = pileAt(x, g, z);
  if (have > 0) setPile(x, g, z, have, have - 1);
}

export const clearPile = (x, g, z) => setPile(x, g, z, pileAt(x, g, z), 0);

/** Lands in a deep pile of leaves? Then it does not hurt. */
export function cushions(entity) {
  const { x, y, z } = entity.location, bx = Math.floor(x), by = Math.floor(y + 0.01), bz = Math.floor(z);
  return pileAt(bx, by, bz) >= 4 || typeAt(bx, by + 1, bz) === PILE;
}
