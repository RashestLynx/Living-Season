import { world } from "@minecraft/server";
import { config } from "./config.js";
import { now, clamp, noise } from "./clock.js";
import * as W from "./world.js";
import { col, block, typeAt, perm, SIDES, NONE, AIR, SAND, rnd } from "./world.js";

/**
 * Dunes. The wind lifts one layer of sand at a time and drops it five blocks on. Behind anything that stands up there is
 * no wind: sand that lands there stays, and none is lifted. Sand piled too steep slides. That is all there is to it, and
 * dunes grow, wander with the wind, small ones faster than big ones, bury what is in their way and leave it again.
 * Only sand on top of the land moves, never the land itself.
 */
/** How often in a Minecraft day the wind tries each column. A dune eight blocks tall then moves about half a block a day. */
const LIFTS_PER_DAY = 4;
const HOP = 5, MOST_HOPS = 8;
/** Layers per block. SHADOW: how fast the shelter behind something gets lower, fifteen degrees. STEEPEST: more than this slides, and it can still be walked up. */
const SHADOW = 2.14, STEEPEST = 4, FARTHEST_SHADOW = 48;
/** Layers. Sand does not blow up a wall higher than WALL, and flies over holes deeper than HOLE. */
const WALL = 10, HOLE = 48;
/** Of what the land missed while nobody was near, this many days are made up for. */
const MOST_DAYS = 3;
/** The dunes a desert starts with: blocks from one to the next, and layers at the highest. */
const APART = 52, TALLEST = 72;
/** Blocks around anything built, and along the edge of the desert, where no dune starts, and where they reach full height. */
const CLEAR = 5, FULL = 16;
const DESERT = 8, CACTUS = /^minecraft:cactus/;
const WILD = /^minecraft:(sand|red_sand|sandstone|stone|granite|diorite|andesite|tuff|deepslate|dirt|grass_block|gravel|clay|cactus|cactus_flower)$/;

/** Up to when the wind has worked on a chunk, in seasons, and what of that is saved. Land without it has no dunes yet, and BEGUN is land with some sand on it that has yet to get its first dunes. */
const BEGUN = -1;
const blown = new Map(), saved = new Map();
/** Desert that is awake, and which of the chunks have any. */
let fields = new Map(), work = [], turn = 0;
/** Layers that blew out over the edge. As many blow in on the other side, or the desert would run out of sand. */
let adrift = 0;
let seed = 1;

/** Where the wind blew before anybody came, in degrees. The same all over the world, or the first dunes would not fit together. New worlds start with this wind. */
export const heading = () => noise(seed, 57, seed >> 3) * 360;
export function plant(s) {
  seed = s;
}

function last(id) {
  if (!saved.has(id)) {
    const t = world.getDynamicProperty("d" + id);
    saved.set(id, t);
    if (t !== undefined) blown.set(id, t);
  }
  return blown.get(id);
}

function mark(id, t) {
  blown.set(id, t);
  saved.set(id, t);
  world.setDynamicProperty("d" + id, t);
}

// ---------------------------------------------------------------- columns

const layersOf = (b) => (b?.typeId === SAND ? b.permutation.getState("ls:layers") : 0);

/** The column with two more things known about it: land, the first free y above the ground, for which a cactus does not count, and sand, how many layers lie on that. */
function look(x, z) {
  const c = col(x, z);
  if (c.g === NONE || c.sand !== undefined) return c;
  c.land = c.g;
  if (CACTUS.test(c.top)) while (CACTUS.test(typeAt(x, c.land - 1, z))) c.land--;
  c.sand = 0;
  for (let y = c.land, n = 8; n === 8; y++) c.sand += n = layersOf(block(x, y, z));
  return c;
}

/** The surface, sand and all, in layers. */
function height(x, z) {
  const c = look(x, z);
  return c.g === NONE ? NONE : c.land * 8 + c.sand;
}

/** Layers of dune sand here. */
export const depth = (x, z) => look(x, z).sand ?? 0;

const desert = (x, z) => {
  const g = col(x, z).g;
  return g !== NONE && (W.climate(x, g, z) & DESERT) > 0;
};
/** Is any of this chunk desert? Biomes are four blocks wide, so sixteen looks miss none: sand may lie in the smallest corner, and has to be looked after there. */
function anyDesert(c) {
  for (let i = 0; i < 16; i++) if (desert(c.x + (i & 3) * 4 + 2, c.z + (i >> 2) * 4 + 2)) return true;
  return false;
}
/** Awake, and desert. */
const open = (x, z) => fields.has(W.key(x >> 4, z >> 4)) && desert(x, z);

/** Wild things that sand buries, and that are there again when it has gone. */
const coverable = (t) => t === AIR || t === SAND || W.isLight(t) || CACTUS.test(t) || /^minecraft:(deadbush|short_dry_grass|tall_dry_grass)$/.test(t);

/** Takes a cactus away before the sand touches it, which would break it. */
function uproot(x, y, z) {
  if (!CACTUS.test(typeAt(x, y, z))) return;
  let from = y, to = y;
  while (CACTUS.test(typeAt(x, from - 1, z))) from--;
  for (let b; CACTUS.test((b = block(x, to, z))?.typeId ?? ""); to++);
  for (let i = from; i < to; i++) W.remember(x, i, z, block(x, i, z).permutation);
  while (--to >= from) W.clear(x, to, z);
  W.forget(x, z);
}

/** Rewrites a column so it is `layers` deep. Returns the depth reached. */
export function setDepth(x, z, layers) {
  const c = look(x, z);
  if (c.g === NONE) return 0;
  const g = c.land, old = c.sand;
  if (layers === old) return old;
  if (layers > 0 && old === 0 && ((c.g === g && (!W.flatTop(c) || /farmland|field$/.test(c.top))) || !typeAt(x, g, z))) return 0;
  for (let i = old >> 3; i < (layers + 7) >> 3; i++)
    if (!coverable(typeAt(x, g + i, z))) {
      layers = Math.max(old, i * 8);
      break;
    }
  if (layers === old) return old;
  // Whatever happens next, it is known that there is sand here to take away again.
  const id = layers > old && fields.get(W.key(x >> 4, z >> 4));
  if (id && last(id) === undefined) mark(id, BEGUN);
  const cells = (Math.max(old, layers) + 7) >> 3;
  // Top down when shrinking and bottom up when growing, so nothing is ever left hanging.
  for (let k = 0; k < cells; k++) {
    const i = layers < old ? cells - 1 - k : k, y = g + i, n = clamp(layers - i * 8, 0, 8), was = block(x, y, z), t = was?.typeId;
    if (n > 0) {
      if (t !== SAND) {
        uproot(x, y, z);
        for (const [dx, dz] of SIDES) uproot(x + dx, y, z + dz);
        if (W.isPlant(t)) W.remember(x, y, z, was.permutation);
      }
      if (layersOf(was) !== n) W.put(x, y, z, perm(SAND, { "ls:layers": n }));
    } else if (t === SAND) W.clear(x, y, z);
  }
  look(x, z).sand = layers;
  if (layers === 0) {
    restore(x, z);
    // A cactus next to it may have waited for this.
    for (const [dx, dz] of SIDES) if (!depth(x + dx, z + dz)) restore(x + dx, z + dz);
  }
  return layers;
}

/** What a cactus can stand next to. */
const beside = (t) => t === AIR || W.isLight(t) || (W.isPlant(t) && !CACTUS.test(t));

/** Puts back what grew here. A cactus waits until there is no sand beside it either. */
function restore(x, z) {
  for (const [y, [type, , permutation]] of W.remembered(x, z)) {
    const cactus = CACTUS.test(type);
    if (!cactus && !W.isPlant(type)) continue;
    const there = typeAt(x, y, z);
    if (there === SAND || there === "") return;
    if (there === AIR) {
      if (cactus && SIDES.some(([dx, dz]) => !beside(typeAt(x + dx, y, z + dz)))) return;
      const under = typeAt(x, y - 1, z);
      if (cactus ? /sand$|cactus$/.test(under) && under !== SAND : /sand|dirt|grass_block|terracotta/.test(under)) {
        W.put(x, y, z, permutation);
        W.forget(x, z);
      }
    }
    W.drop(x, y, z);
  }
}

// ---------------------------------------------------------------- the wind

/** Is this spot behind something, out of the wind? */
function sheltered(wx, wz, x, z, h) {
  for (let i = 1; i <= FARTHEST_SHADOW; i += i < 12 ? 1 : 2) {
    const up = height(x - Math.round(wx * i), z - Math.round(wz * i));
    if (up === NONE) return false;
    if (up - h > i * SHADOW) return true;
  }
  return false;
}

/** The wind's one try at a column. */
function blow(x, z, show) {
  if (!open(x, z)) return;
  const { windX: wx, windZ: wz } = now.clock;
  if (adrift > 0 && !open(x - Math.round(wx * HOP), z - Math.round(wz * HOP)) && add(x, z)) adrift--;
  const d = depth(x, z), h = height(x, z);
  if (!d) return restore(x, z);
  if (sheltered(wx, wz, x, z, h)) return;
  let px = x, pz = z, ph = h, tx = x, tz = z, gone = false, landed = false;
  for (let hop = 0; hop < MOST_HOPS && !landed && !gone; hop++) {
    const fx = px, fz = pz;
    for (let i = 1; i <= HOP; i++) {
      const nx = fx + Math.round(wx * i), nz = fz + Math.round(wz * i);
      if (!open(nx, nz)) {
        gone = true;
        break;
      }
      const nh = height(nx, nz);
      if (nh - ph > WALL) {
        // It drops at the foot of the wall.
        landed = true;
        break;
      }
      px = nx;
      pz = nz;
      ph = Math.max(nh, h - HOLE);
    }
    if (gone) break;
    const at = height(px, pz);
    if (h - at > HOLE) {
      landed = false;
      continue;
    }
    // Sand bounces off hard ground more often than off sand.
    landed ||= Math.random() < (depth(px, pz) > 0 ? 0.6 : 0.4) || sheltered(wx, wz, px, pz, at);
    tx = px;
    tz = pz;
  }
  if (!gone && ((tx === x && tz === z) || !add(tx, tz))) return;
  if (gone) adrift = Math.min(adrift + 1, 100000);
  setDepth(x, z, d - 1);
  cave(x, z);
  if (show && rnd(2) === 0) W.puff("ls:sand_puff", x + 0.5, h / 8 + 0.15, z + 0.5);
}

/** The neighbour that differs most, by more than sand can stand. way: -1 for the lowest, 1 for the highest that has sand. */
function steepest(x, z, way) {
  const h = height(x, z);
  let most = STEEPEST, found;
  for (const [dx, dz] of SIDES) {
    if (!open(x + dx, z + dz) || (way > 0 && !depth(x + dx, z + dz))) continue;
    const by = (height(x + dx, z + dz) - h) * way;
    if (by <= most || (way < 0 && by > HOLE)) continue;
    most = by;
    found = [x + dx, z + dz];
  }
  return found;
}

function move(x, z, toX, toZ) {
  const d = depth(x, z), there = depth(toX, toZ);
  if (!d || setDepth(toX, toZ, there + 1) <= there) return false;
  setDepth(x, z, d - 1);
  return true;
}

/** One layer lands, and slides on if that makes it too steep. False if it cannot lie here. */
function add(x, z) {
  const was = depth(x, z);
  if (setDepth(x, z, was + 1) <= was) return false;
  for (let steps = 0, to; steps < 64 && (to = steepest(x, z, -1)) && move(x, z, to[0], to[1]); steps++) [x, z] = to;
  return true;
}

/** Where sand was taken away, what stands too steep beside it comes down. */
function cave(x, z) {
  for (let steps = 0, from; steps < 64 && (from = steepest(x, z, 1)) && move(from[0], from[1], x, z); steps++) [x, z] = from;
}

// ---------------------------------------------------------------- the first dunes

function smooth(x, y, z, size) {
  const X = Math.floor(x / size), Z = Math.floor(z / size), s = (t) => t * t * (3 - 2 * t), u = s(x / size - X), v = s(z / size - Z);
  return (noise(X, y, Z) * (1 - u) + noise(X + 1, y, Z) * u) * (1 - v) + (noise(X, y, Z + 1) * (1 - u) + noise(X + 1, y, Z + 1) * u) * v;
}

/** Layers of sand the wind has left here before anybody came: long slopes facing the wind, steep ones behind. */
export function first(x, z) {
  const a = (heading() * Math.PI) / 180, c = Math.cos(a), s = Math.sin(a), along = x * c + z * s, across = z * c - x * s;
  const tall = TALLEST * clamp((smooth(along, 51, across, 70) - 0.3) * 2.2, 0, 1);
  if (tall < 6) return 0;
  const at = along + smooth(along, 53, across, 45) * 50, t = at - Math.floor(at / APART) * APART;
  const lee = tall / (STEEPEST - 0.5), crest = APART - lee, up = Math.min(1, t / crest);
  return tall * (t < crest ? up * up * (3 - 2 * up) : 1 - (t - crest) / lee);
}

/** Gives a chunk {id, x, z} its first dunes, once. Goes on where it stopped when time ran out. True once it is done. */
export function begin(c, until) {
  if (!config.dunes || last(c.id) >= 0) return true;
  if (!c.kept) {
    if (!anyDesert(c)) return true;
    c.kept = [];
    c.look = c.lay = 0;
  }
  // Everything around that is not land the desert came with. Beyond the edge of what is awake nobody can tell.
  const wide = (16 + 2 * FULL) / 4;
  for (; c.look < wide * wide; c.look++) {
    if (Date.now() >= until) return false;
    const x = c.x - FULL + (c.look % wide) * 4, z = c.z - FULL + Math.floor(c.look / wide) * 4, at = look(x, z);
    if (at.g !== NONE && !(WILD.test(at.top) && coverable(typeAt(x, at.land, z)) && desert(x, z))) c.kept.push([x, z]);
  }
  if (last(c.id) === undefined) mark(c.id, BEGUN);
  for (; c.lay < 256; c.lay++) {
    if (Date.now() >= until) return false;
    const x = c.x + (c.lay & 15), z = c.z + (c.lay >> 4), d = first(x, z);
    if (d < 1 || !desert(x, z) || !WILD.test(look(x, z).top)) continue;
    let near = FULL;
    for (const [kx, kz] of c.kept) near = Math.min(near, Math.hypot(kx - x, kz - z));
    const layers = Math.floor(d * clamp((near - CLEAR) / (FULL - CLEAR), 0, 1));
    if (layers > 0) setDepth(x, z, layers);
  }
  c.kept = undefined;
  mark(c.id, now.total);
  return true;
}

/** With dunes turned off the sand goes, and the land is as it was. */
function end(c) {
  if (Date.now() < c.again) return;
  let waits = false;
  for (let i = 0; i < 256; i++) {
    const x = c.x + (i & 15), z = c.z + (i >> 4);
    if (depth(x, z)) setDepth(x, z, 0);
    else restore(x, z);
    waits ||= W.remembered(x, z).some(([, [type]]) => CACTUS.test(type));
  }
  // A cactus at the edge of what is awake cannot come back before the land beside it is.
  if (waits) c.again = Date.now() + 5000;
  else mark(c.id, undefined);
}

// ---------------------------------------------------------------- ticking

/** The chunks {id, x, z} that are awake now. */
export function awake(near) {
  fields = new Map();
  const old = new Map(work.map((c) => [c.id, c]));
  work = [];
  for (const c of near) {
    fields.set(W.key(c.x >> 4, c.z >> 4), c.id);
    if (old.has(c.id) || anyDesert(c)) work.push(old.get(c.id) ?? { id: c.id, x: c.x, z: c.z });
  }
}

export function tick(until) {
  if (!work.length) return;
  const days = config.daysPerYear / 4, each = 1 / (days * LIFTS_PER_DAY * 256);
  // A few looks at every chunk in turn: they all have to move on together, or sand would heap up between them.
  for (let idle = 0; idle < work.length && Date.now() < until; idle++) {
    const c = work[(turn = (turn + 1) % work.length)], had = last(c.id);
    if (!config.dunes) {
      if (had !== undefined) end(c);
      continue;
    }
    if (!(had >= 0)) {
      begin(c, until);
      continue;
    }
    let done = Math.max(had, now.total - MOST_DAYS / days);
    const owed = (now.total - done) / each;
    if (owed < 1) {
      blown.set(c.id, done);
      continue;
    }
    idle = -1;
    for (let n = Math.min(Math.floor(owed), 4); n > 0; n--, done += each) blow(c.x + rnd(16), c.z + rnd(16), owed < 100);
    // Half a day at a time, for everything saved costs time.
    if (done - saved.get(c.id) > 0.5 / days) mark(c.id, done);
    else blown.set(c.id, done);
  }
}
