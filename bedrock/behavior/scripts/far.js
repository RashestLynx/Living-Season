import { world, system } from "@minecraft/server";
import { config } from "./config.js";
import { now, clamp, noise } from "./clock.js";
import * as W from "./world.js";
import { col, block, typeAt, perm, NONE, AIR, PILE } from "./world.js";
import * as Frost from "./frost.js";
import * as Snow from "./snow.js";
import * as Leaves from "./leaves.js";
import * as Ice from "./ice.js";
import * as Glacier from "./glacier.js";
import * as Dunes from "./dunes.js";
import { players, stale, upToDate, awake, yellow, bury, tuft, pace } from "./engine.js";

/**
 * The look of the season, painted in one go instead of lived through day by day. It brings land that is far behind up to
 * date, and it dresses the land in the distance, which Minecraft keeps asleep: a few squares of it at a time are woken
 * up, painted and left to sleep again.
 */

/** Open sea, or land without seasons: nothing to do. Nine looks are enough to tell. */
function plain(c) {
  for (let i = 0; i < 9; i++) {
    const x = c.x + 1 + (i % 3) * 7, z = c.z + 1 + Math.floor(i / 3) * 7, at = col(x, z);
    if (at.g === NONE) return false;
    const climate = W.climate(x, at.g, z);
    if (climate & 3 && !(climate & 4 && at.water)) return false;
  }
  return true;
}

/** Paints more of a chunk until time runs out. True once all of it is done. */
export function paint(c, until) {
  const { replay, longAgo } = now;
  now.replay = now.longAgo = true;
  try {
    if (!c.column && plain(c)) return Dunes.begin(c, until);
    for (c.column ??= 0; c.column < 256; c.column++) {
      if (Date.now() >= until) return false;
      const x = c.x + (c.column & 15), z = c.z + (c.column >> 4);
      W.hold(x, z);
      column(now.clock, x, z);
    }
  } finally {
    W.hold();
    now.replay = replay;
    now.longAgo = longAgo;
  }
  return Dunes.begin(c, until);
}

/** Repeatable, so painting the same place twice changes nothing. */
function column(clock, x, z) {
  let c = col(x, z);
  if (c.g === NONE || c.g <= -64) return;
  const climate = W.climate(x, c.g, z);
  if (climate & 3) {
    const fell = Leaves.paint(clock, x, z);
    if (clock.leavesRegrow(c.g)) Leaves.regrow(clock, x, z, clamp((clock.local(c.g) - 0.2) * 650, 0, 650));
    Glacier.visit(clock, x, z, Glacier.THICKEST, climate);
    c = col(x, z);
    const freezing = clock.freezing(c.g);
    if (freezing || climate & 2) {
      if (freezing) {
        tuft(clock, x, c.bare, z);
        bury(clock, x, z, c);
        c = col(x, z);
      }
      whiten(clock, x, z, c, freezing);
      if (Snow.depth(x, c.g, z) > 0) {
        Frost.unfreeze(x, c.bare - 1, z);
      } else Frost.freeze(clock, x, c.bare, z, c.low, typeAt(x, c.bare, z));
      if (freezing && !(climate & 4)) ice(clock, x, z, c);
    } else {
      thaw(clock, x, z, c);
      if (typeAt(x, c.bare, z) === PILE && clock.local(c.g) < 2) Leaves.clearPile(x, c.bare, z);
      else if (fell && clock.local(c.bare) > 2) Leaves.addPile(x, z, 1 + Math.floor(noise(x, 21, z) * 3));
      c = col(x, z);
      const on = tuft(clock, x, c.bare, z);
      if (!Frost.freeze(clock, x, c.bare, z, c.low, on) && on === AIR) yellow(clock, x, c.bare, z, col(x, z).low);
    }
  }
  W.forget(x, z); // thousands of these go by, and nobody is near enough to need them again soon
}

/** How long it has been freezing here, in seasons. */
function frost(clock, y) {
  const l = clock.local(y);
  return Math.max(0, l - 2.88);
}

function whiten(clock, x, z, c, freezing) {
  const d = Snow.depth(x, c.g, z);
  let want = freezing ? Math.round(1 + frost(clock, c.g) * (8 + 8 * noise(x >> 2, 23, z >> 2))) : 2;
  if (c.stair >= 0) want = Math.min(want, Snow.STEEP_ROOF_LIMIT - 1);
  want = Math.min(want, Snow.snowfallCap(c, x, z));
  if (want <= d) return;
  // Roofs fill up to the brink and hold.
  if (want >= Snow.ROOF_LIMIT && Snow.unsupportedRoof(x, z)) want = Snow.ROOF_LIMIT - 1;
  if (want > d) Snow.setDepth(x, c.g, z, want);
}

function ice(clock, x, z, c) {
  if (!c.water || c.g !== c.bare || frost(clock, c.g) < 0.1 + noise(x >> 1, 25, z >> 1) * 0.2) return;
  const y = c.g - 1, b = block(x, y, z);
  if (b?.typeId !== "minecraft:water" || b.permutation.getState("liquid_depth") !== 0 || typeAt(x, c.g, z) !== AIR || W.warm(x, z)) return;
  W.remember(x, y, z, b.permutation);
  b.setPermutation(perm("minecraft:ice"));
}

function thaw(clock, x, z, c) {
  // In fall any snow is out of season. In spring it goes bit by bit.
  const l = clock.local(c.g), gone = clamp(l * 2 + 0.05, 0, 1);
  for (const y of c.bare < c.g ? [c.g, c.bare] : [c.g]) {
    const d = Snow.depth(x, y, z);
    if (d > 0) Snow.setDepth(x, y, z, Math.floor(d * (1 - gone)));
  }
  Snow.leftover(x, z, Math.ceil(8 * gone));
  if (Snow.depth(x, c.bare, z) === 0) Snow.restorePlants(x, z);
  if (l > 0.12) Ice.thaw(x, z, 1);
}

// ---------------------------------------------------------------- waking the land in the distance

/** Land is woken in squares this many chunks wide, a few at once so there is always one ready to paint. */
const SIDE = 4, LANES = 10, PREFIX = "ls_far_";
/** Land in the distance is painted again once it is this far behind, in seasons. Fall comes down the mountains, and snow melts, in smaller steps. */
const late = () => ((now.clock.year > 1.7 && now.clock.year < 3.1) || now.clock.year < 0.7 ? 0.08 : 0.25);
/** Ticks to look ahead of somebody who is travelling. */
const AHEAD = 160;
const AT_ONCE = 32;
const GIVE_UP = 300, TRY_AGAIN = 1200;
const lanes = new Map(), resting = new Map();
let todo = [];

/** Squares left awake when the game last closed. */
export function start() {
  for (const { identifier } of world.tickingAreaManager.getAllTickingAreas()) if (identifier.startsWith(PREFIX)) sleep(identifier);
}

function sleep(id) {
  lanes.delete(id);
  try {
    world.tickingAreaManager.removeTickingArea(id);
  } catch (e) {
    /* it never woke up */
  }
}

/** How soon a place is wanted: its distance from the way somebody is about to go. Further along can wait a little, behind them longest. */
function wanted(dx, dz, ax, az) {
  const far = Math.hypot(ax, az);
  if (far < 1) return Math.hypot(dx, dz);
  const on = (dx * ax + dz * az) / far, along = clamp(on / far, 0, 1);
  return Math.hypot(dx - ax * along, dz - az * along) + along * far * 0.3 + Math.max(0, -on) * 2;
}

/** Which squares need painting, most wanted first. Land on the way of somebody travelling is painted before it comes into view. */
export function plan() {
  const found = new Map(), tick = system.currentTick;
  for (const p of players()) {
    const view = Math.min(config.view, p.clientSystemInfo?.maxRenderDistance ?? config.view);
    if (view <= config.radius) continue;
    const cx = Math.floor(p.location.x) / 16, cz = Math.floor(p.location.z) / 16, speed = p.getVelocity();
    const ahead = Math.min(AHEAD, (view * 8) / (Math.hypot(speed.x, speed.z) || 1)), ax = (speed.x * ahead) / 16, az = (speed.z * ahead) / 16;
    const x0 = cx - view + Math.min(0, ax), x1 = cx + view + Math.max(0, ax), z0 = cz - view + Math.min(0, az), z1 = cz + view + Math.max(0, az);
    for (let tx = Math.floor(x0 / SIDE); tx <= x1 / SIDE; tx++) for (let tz = Math.floor(z0 / SIDE); tz <= z1 / SIDE; tz++) {
      const id = `${PREFIX}${tx}_${tz}`, mx = (tx + 0.5) * SIDE, mz = (tz + 0.5) * SIDE, d = wanted(mx - cx, mz - cz, ax, az);
      if ((Math.hypot(mx - cx, mz - cz) > view && Math.hypot(mx - cx - ax, mz - cz - az) > view) || found.get(id)?.d <= d || lanes.has(id) || resting.get(id) > tick) continue;
      found.set(id, { id, tx, tz, d });
    }
  }
  for (const [id, until] of resting) if (until <= tick) resting.delete(id);
  // The nearest few are enough: this runs again before they are done.
  todo = [];
  for (const t of [...found.values()].sort((a, b) => a.d - b.d)) {
    if (chunksOf(t).length) todo.push(t);
    if (todo.length >= AT_ONCE) break;
  }
}

function chunksOf({ tx, tz }) {
  const all = [];
  for (let i = 0; i < SIDE * SIDE; i++) {
    const cx = tx * SIDE + (i % SIDE), cz = tz * SIDE + Math.floor(i / SIDE), id = `${cx},${cz}`;
    if (!awake.has(id) && stale(id, late())) all.push({ id, x: cx * 16, z: cz * 16 });
  }
  return all;
}

function wake() {
  const areas = world.tickingAreaManager;
  // Every square that is awake takes memory, so a device that is struggling gets few of them.
  while (lanes.size < Math.max(2, LANES * pace()) && todo.length) {
    const t = todo[0], x = t.tx * SIDE * 16, z = t.tz * SIDE * 16, size = SIDE * 16 - 1;
    const box = { dimension: W.dim, from: { x, y: 0, z }, to: { x: x + size, y: 0, z: z + size } };
    if (!areas.hasCapacity(box)) return;
    todo.shift();
    const lane = { chunks: chunksOf(t), ready: false, since: system.currentTick, done: 0 };
    lanes.set(t.id, lane);
    areas.createTickingArea(t.id, box).then(() => (lane.ready = true), () => (lane.since = -GIVE_UP));
  }
}

/** Does some of the work in the distance. */
export function tick(until) {
  const t = system.currentTick;
  wake();
  for (const [id, lane] of [...lanes]) {
    if (lane.done) {
      // A moment for the changes to reach everybody before it goes back to sleep.
      if (t - lane.done > 10) sleep(id);
      continue;
    }
    if (!lane.ready) {
      if (t - lane.since < GIVE_UP) continue;
      resting.set(id, t + TRY_AGAIN);
      sleep(id);
      continue;
    }
    while (lane.chunks.length && Date.now() < until) {
      const c = lane.chunks[0];
      if (!awake.has(c.id)) {
        if (!W.dim.isChunkLoaded({ x: c.x, y: 64, z: c.z })) resting.set(id, t + TRY_AGAIN);
        else if (!paint(c, until)) return;
        else upToDate(c.id);
      }
      lane.chunks.shift();
    }
    if (!lane.chunks.length) lane.done = t;
  }
}

/** How many squares in the distance are still waiting. */
export const waiting = () => todo.length + lanes.size;
