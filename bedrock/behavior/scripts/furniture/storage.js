import { system, ItemStack } from "@minecraft/server";
import * as Food from "../food.js";
import { cook } from "./stove.js";

/**
 * Fridges, freezers, nightstands and everything else with room inside. A block of our own cannot hold things on Bedrock, so the blocks are only what people see: what
 * is inside belongs to an unseen helper standing in them, which is also what people touch. A fridge is two blocks tall
 * and two freezers side by side make a large one; either way there is one helper for both blocks.
 */
const FRIDGE = "lf:fridge", FREEZER = "lf:freezer";
const WOODS = ["oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak", "bamboo", "crimson", "warped"];
/** The one-block kinds that are not cold, and the helper of each. */
const HOME = { "lf:stove": "lf:stove_store", "lf:trash_can": "lf:trash_can_store" };
for (const kind of ["nightstand", "desk", "dresser", "bookcase", "kitchen_counter", "wall_cabinet"]) for (const w of WOODS) HOME[`lf:${w}_${kind}`] = `lf:${kind}_store`;
/** Everything that holds things, and how many times slower food ages in it. */
const SLOWER = { [FRIDGE]: 12, [FREEZER]: 30, ...Object.fromEntries(Object.keys(HOME).map((id) => [id, 1])) };
const HELPER = { "lf:fridge_store": FRIDGE, "lf:freezer_store": FREEZER, "lf:large_freezer_store_x": FREEZER, "lf:large_freezer_store_z": FREEZER };
const PLAIN = new Set(Object.values(HOME)), TRASH = "lf:trash_can_store";
/** Whether this helper belongs to this kind of block. All nightstands share one kind of helper, and so on. */
const belongs = (entity, id) => (PLAIN.has(entity.typeId) ? HOME[id] === entity.typeId : HELPER[entity.typeId] === id);
const isHelper = (entity) => PLAIN.has(entity.typeId) || entity.typeId in HELPER;
const isWood = (entity) => PLAIN.has(entity.typeId) && !/stove|trash/.test(entity.typeId);
const TOP = "lf:top", OPEN = "lf:open", SIDE = "lf:side", FACING = "minecraft:cardinal_direction";
/** For each way a freezer can face, where the other half of a left one is. A right one has it on the other side. */
const LEFT = 1, RIGHT = 2, BESIDE = { north: [1, 0], east: [0, 1], south: [-1, 0], west: [0, -1] };
const using = new Map(), hits = new Map();

const at = (dim, p) => {
  try {
    return dim.getBlock(p);
  } catch (e) {
    return undefined;
  }
};
const same = (a, b) => a.x === b.x && a.y === b.y && a.z === b.z;
const cell = ({ x, y, z }) => ({ x, y, z });
const middle = ({ x, y, z }) => ({ x: x + 0.5, y, z: z + 0.5 });

function beside({ x, y, z }, facing, side) {
  const [dx, dz] = BESIDE[facing] ?? BESIDE.north, s = side === LEFT ? 1 : -1;
  return { x: x + dx * s, y, z: z + dz * s };
}

/** The blocks that belong together with this one: bottom then top, left then right, or just itself. */
function cells(p, perm) {
  const me = cell(p);
  if (perm.type.id === FRIDGE) {
    const low = perm.getState(TOP) ? { ...me, y: me.y - 1 } : me;
    return [low, { ...low, y: low.y + 1 }];
  }
  const side = perm.getState(SIDE);
  if (side !== LEFT && side !== RIGHT) return [me];
  const other = beside(me, perm.getState(FACING), side);
  return side === LEFT ? [me, other] : [other, me];
}

/** Which helper belongs in these blocks, and where it stands. */
function post(id, all) {
  if (id === FRIDGE) return { type: "lf:fridge_store", location: middle(all[0]) };
  if (id !== FREEZER) return { type: HOME[id], location: middle(all[0]) };
  if (all.length === 1) return { type: "lf:freezer_store", location: middle(all[0]) };
  const [a, b] = all;
  return { type: `lf:large_freezer_store_${a.x === b.x ? "z" : "x"}`, location: { x: (a.x + b.x + 1) / 2, y: a.y, z: (a.z + b.z + 1) / 2 } };
}

const find = (dim, id, all) => {
  const { type, location } = post(id, all);
  return dim.getEntities({ type, location, maxDistance: 0.4 })[0];
};
const summon = (dim, id, all) => {
  const { type, location } = post(id, all);
  const e = dim.spawnEntity(type, location);
  pose(e, at(dim, all[0])?.permutation, false);
  return e;
};
/** The helper draws the door of a cold one, so it has to know which way it faces. While it is shut, the door of the block hides that one. */
const WAYS = ["south", "west", "north", "east"], SWING = 11;
const closing = new Map();
const spot = (dim, all) => `${dim.id},${all[0].x},${all[0].y},${all[0].z}`;

function pose(e, perm, open) {
  if (!e || !(SLOWER[perm?.type.id] > 1)) return;
  e.setProperty("lf:facing", Math.max(0, WAYS.indexOf(perm.getState(FACING))));
  e.setProperty("lf:open", open);
}

/** One from before doors could swing, or one that was left open. */
export function loaded(entity) {
  if (!(entity.typeId in HELPER)) return;
  system.runTimeout(() => {
    if (!entity.isValid) return;
    const perm = at(entity.dimension, footOf(entity))?.permutation;
    if (perm) pose(entity, perm, perm.getState(OPEN) === true);
  }, 1);
}
const inside = (e) => e?.getComponent("minecraft:inventory")?.container;

/** A block this helper stands in. */
function footOf(entity) {
  const { x, y, z } = entity.location;
  return {
    x: Math.floor(x - (entity.typeId.endsWith("_x") ? 0.5 : 0)),
    y: Math.floor(y + 0.01),
    z: Math.floor(z - (entity.typeId.endsWith("_z") ? 0.5 : 0)),
  };
}

/** Whether somebody has these blocks open. Whoever left the game does not. */
function inUse(dim, all) {
  for (const [id, u] of using) if (!u.player.isValid || !u.entity.isValid) using.delete(id);
  return [...using.values()].some((u) => u.dim.id === dim.id && same(u.all[0], all[0]));
}

export function register(registry) {
  registry.registerCustomComponent("lf:storage", {
    beforeOnPlayerPlace(e) {
      if (e.permutationToPlace.type.id !== FRIDGE) return;
      const { x, y, z, dimension } = e.block;
      const above = at(dimension, { x, y: y + 1, z });
      if (!above?.isAir && above?.typeId !== "lf:glow") e.cancel = true;
    },
    onTick({ block }) {
      // Left open with nobody at it: it falls shut.
      if (!block.permutation.getState(OPEN)) {
        if (block.typeId === "lf:stove") cook(block, find(block.dimension, block.typeId, [cell(block)]));
        return;
      }
      const all = cells(block, block.permutation);
      if (!inUse(block.dimension, all)) door(block.dimension, all, false);
    },
  });
}

export function placed(block) {
  const id = block.typeId, dim = block.dimension, perm = block.permutation;
  if (!SLOWER[id] || perm.getState(TOP)) return;
  const me = cell(block);
  if (id === FRIDGE) at(dim, { ...me, y: me.y + 1 })?.setPermutation(perm.withState(TOP, true));
  else if (id === FREEZER) for (const side of [LEFT, RIGHT]) {
    const facing = perm.getState(FACING), p = beside(me, facing, side), b = at(dim, p);
    if (b?.typeId !== FREEZER || b.permutation.getState(SIDE) || b.permutation.getState(FACING) !== facing) continue;
    return join(dim, me, side, b);
  }
  find(dim, id, cells(me, perm)) ?? summon(dim, id, cells(me, perm));
}

/** The one that was there and the new one become one large freezer. */
function join(dim, me, side, b) {
  const old = find(dim, FREEZER, [cell(b)]), mine = at(dim, me);
  mine.setPermutation(mine.permutation.withState(SIDE, side).withState(OPEN, false));
  b.setPermutation(b.permutation.withState(SIDE, side === LEFT ? RIGHT : LEFT).withState(OPEN, false));
  const big = summon(dim, FREEZER, cells(me, mine.permutation));
  Food.settle(big, SLOWER[FREEZER]);
  if (!old) return;
  Food.settle(old, SLOWER[FREEZER]);
  // Each half keeps its own things in its own half of the slots.
  move(inside(old), 0, inside(big), side === LEFT ? 27 : 0);
  old.remove();
}

function move(from, start, to, first) {
  for (let i = 0; from && to && i < 27; i++) {
    const s = from.getItem(start + i);
    if (!s) continue;
    from.setItem(start + i, undefined);
    to.setItem(first + i, s);
  }
}

/** Opening: the block loses its door at once and the helper swings it. Shutting: the block gets it back when it has swung to. */
function door(dim, all, open) {
  const low = at(dim, all[0]), id = low?.typeId, key = spot(dim, all), was = closing.has(key), cold = SLOWER[id] > 1;
  if (!SLOWER[id] || (!open && (was || low.permutation.getState(OPEN) !== true))) return;
  if (open) closing.delete(key);
  pose(find(dim, id, all), low.permutation, open);
  if (open || !cold) {
    if (!setOpen(dim, all, open) && !was) return;
  } else {
    const mine = {};
    closing.set(key, mine);
    system.runTimeout(() => {
      if (closing.get(key) !== mine) return;
      closing.delete(key);
      setOpen(dim, all, false);
    }, SWING);
  }
  const word = open ? "open" : "close";
  dim.playSound(cold ? `${word}.iron_door` : `block.barrel.${word}`, middle(all[0]), { volume: 0.35, pitch: 1.4 });
}

function setOpen(dim, all, open) {
  let moved = false;
  for (const p of all) {
    const b = at(dim, p);
    if (!SLOWER[b?.typeId] || b.permutation.getState(OPEN) === open) continue;
    b.setPermutation(b.permutation.withState(OPEN, open));
    moved = true;
  }
  return moved;
}

/** Somebody opened the helper: the door opens. */
export function opened(player, entity) {
  if (!isHelper(entity) || !player) return;
  const dim = entity.dimension, foot = footOf(entity), b = at(dim, foot);
  if (!b) return;
  // The blocks were taken away from around it.
  if (!belongs(entity, b.typeId)) return empty(entity);
  const all = cells(foot, b.permutation), slower = SLOWER[b.typeId];
  Food.openedStore(player, entity, slower);
  using.set(player.id, { player, entity, slower, dim, all });
  door(dim, all, true);
}

/** And closed it again. The door shuts behind the last one. */
export function closed(player, entity) {
  const u = player && using.get(player.id);
  if (!u || u.entity.id !== entity?.id) return;
  using.delete(player.id);
  if (u.entity.isValid) Food.settle(u.entity, u.slower);
  if (inUse(u.dim, u.all)) return;
  // What lies in a trash can is gone once the last one closes it.
  if (u.entity.isValid && u.entity.typeId === TRASH) inside(u.entity).clearAll();
  door(u.dim, u.all, false);
}

/** Touching the block itself only happens when its helper is gone. */
export function usedBlock(block) {
  const id = block.typeId;
  if (!SLOWER[id]) return;
  const all = cells(block, block.permutation);
  find(block.dimension, id, all) ?? summon(block.dimension, id, all);
}

/** Hitting it hits the helper. Three quick hits take it down, one in creative. */
export function struck(player, entity) {
  if (player?.typeId !== "minecraft:player" || !isHelper(entity)) return;
  const mode = player.getGameMode(), t = system.currentTick, dim = entity.dimension;
  if (mode !== "Survival" && mode !== "Creative") return;
  const h = hits.get(entity.id), n = h && t - h.t < 40 ? h.n + 1 : 1;
  if (mode === "Survival" && n < 3) {
    hits.set(entity.id, { t, n });
    dim.playSound(isWood(entity) ? "hit.wood" : "hit.iron", entity.location);
    return;
  }
  hits.delete(entity.id);
  dim.playSound(isWood(entity) ? "dig.wood" : "dig.stone", entity.location);
  const foot = footOf(entity), b = at(dim, foot), id = b?.typeId;
  if (!belongs(entity, id)) return empty(entity);
  const all = cells(foot, b.permutation);
  takeDown(dim, all, all.length > 1 && id === FREEZER ? aimed(player, all) : all[0], id, mode !== "Creative");
}

/** Which half of a large freezer somebody is looking at. */
function aimed(player, all) {
  const seen = player.getBlockFromViewDirection({ maxDistance: 8 })?.block;
  const hit = seen && all.find((p) => same(p, seen));
  if (hit) return hit;
  const far = (p) => Math.hypot(p.x + 0.5 - player.location.x, p.z + 0.5 - player.location.z);
  return far(all[0]) <= far(all[1]) ? all[0] : all[1];
}

function spill(c, from, n, dim, { x, y, z }) {
  for (let i = from; c && i < from + n; i++) {
    const s = c.getItem(i);
    if (!s) continue;
    c.setItem(i, undefined);
    dim.spawnItem(s, { x, y: y + 0.5, z });
  }
}

function empty(entity) {
  Food.settle(entity, SLOWER[HELPER[entity.typeId]] ?? 1);
  const c = inside(entity);
  spill(c, 0, c?.size ?? 0, entity.dimension, entity.location);
  entity.remove();
}

/** Removes what stands at `gone`. A fridge goes as a whole; of a large freezer the other half stays, with its food. */
function takeDown(dim, all, gone, id, drop) {
  const e = find(dim, id, all), rest = id === FREEZER ? all.filter((p) => !same(p, gone)) : [];
  for (const p of all) if (!rest.includes(p) && at(dim, p)?.typeId === id) at(dim, p).setType("minecraft:air");
  if (e && rest.length) {
    Food.settle(e, SLOWER[id]);
    spill(inside(e), same(all[0], gone) ? 0 : 27, 27, dim, middle(gone));
  }
  for (const p of rest) {
    const b = at(dim, p);
    if (b?.typeId !== id) continue;
    b.setPermutation(b.permutation.withState(SIDE, 0).withState(OPEN, false));
    const one = summon(dim, id, [p]);
    Food.settle(one, SLOWER[id]);
    if (e) move(inside(e), same(all[0], p) ? 0 : 27, inside(one), 0);
  }
  if (e) empty(e);
  if (drop) dim.spawnItem(new ItemStack(id, 1), { x: gone.x + 0.5, y: gone.y + 0.5, z: gone.z + 0.5 });
}

export function broken(player, block, perm) {
  if (SLOWER[perm.type.id]) takeDown(block.dimension, cells(block, perm), cell(block), perm.type.id, player.getGameMode() !== "Creative");
}
