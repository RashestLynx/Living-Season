import { MolangVariableMap, system } from "@minecraft/server";
import { clamp } from "./clock.js";
import * as W from "./world.js";
import * as Scour from "./scour.js";
import { col, block, perm, LEAF, KINDS, NONE, rnd } from "./world.js";

/**
 * A tornado. It forms far from everybody and drifts past at a distance: whoever wants a closer look has to walk there.
 * It throws about whatever is out in the open and tears up the land, as scour.js says, but never breaks a building.
 * Over water it is a waterspout. How bad it is depends on its category, 1 to 5.
 */
export const NEAREST = 140, FURTHEST = 190;
/** Blocks a tick: a slow walk. */
const PACE = 0.05, FADE = 300, SOAK = 60, LIFT = 24;
/** For categories 1 to 5: how thick the funnel is, how far it grabs things and how hard. */
const WIDTH = [0.7, 0.85, 1.05, 1.35, 1.8], REACH = [9, 11, 14, 18, 23], FORCE = [0.7, 0.85, 1, 1.2, 1.4];
let now, ground = 63;

export const current = () => now;
export function clear() {
  now = undefined;
  Scour.clear();
  Scour.leave();
}

/** Every category is as likely as any other. */
export const roll = () => 1 + rnd(5);

/** Four in ten severe thunderstorms bring one. */
export const strikes = () => Math.random() < 0.4;

const xOf = (t) => t.x + t.dx * t.age, zOf = (t) => t.z + t.dz * t.age;

/** The closest it ever comes to this place. */
export function closest(t, x, z) {
  let least = Infinity;
  for (let i = 0; i <= t.life; i += 40) least = Math.min(least, Math.hypot(t.x + t.dx * i - x, t.z + t.dz * i - z));
  return least;
}

/** Somewhere on the horizon of one of these people, and far from the others too. Nothing if they are too spread out for that. */
export function place(people) {
  for (let i = 0; i < 40 && people.length; i++) {
    const who = people[rnd(people.length)], a = Math.random() * Math.PI * 2, r = NEAREST + Math.random() * (FURTHEST - NEAREST), side = rnd(2) ? 1 : -1, life = 3600 + rnd(2400);
    // Across their view: closest halfway through its life.
    const dx = -Math.sin(a) * PACE * side, dz = Math.cos(a) * PACE * side;
    const t = { x: who.x + Math.cos(a) * r - (dx * life) / 2, z: who.z + Math.sin(a) * r - (dz * life) / 2, dx, dz, age: 0, life };
    if (people.every((p) => closest(t, p.x, p.z) >= NEAREST - 1)) return t;
  }
}

/** True if one formed. */
export function form(players, category = roll()) {
  const t = place(players.map((p) => p.location));
  if (!t) return false;
  Scour.clear();
  now = { ...t, category, water: false, soaked: 0 };
  const g = col(Math.floor(t.x), Math.floor(t.z)).bare;
  ground = g === NONE ? 63 : g;
  return true;
}

/** 0 to 1: how far it has come down from the clouds. Near 1 it touches the ground. */
const strength = (t) => clamp(Math.min(t.age, t.life - t.age) / FADE, 0, 1);

/** storm: the thunderstorm it hangs from is still there. */
export function tick(players, storm, light) {
  if (!now) return;
  now.age++;
  if (!storm) now.life = Math.min(now.life, now.age + FADE);
  if (now.age >= now.life) return clear();
  const x = xOf(now), z = zOf(now);
  if (now.age % 20 === 1) Scour.follow(x, z);
  now.soaked = clamp(now.soaked + (now.water ? 1 : -1), 0, SOAK);
  if (now.age % 20 === 0) {
    now.water = overWater(x, z, now.water);
    const g = col(Math.floor(x), Math.floor(z)).bare;
    if (g !== NONE) ground += clamp(g - ground, -4, 4);
  }
  for (const p of players) show(p, now, x, z, light);
  if (now.age % 2 === 0 && strength(now) > 0.85) rage(x, z, now.category);
}

/** Whether most of the ground at its foot is open water. A puddle or a brook is not enough. */
export function overWater(x, z, was) {
  let wet = 0, known = 0;
  for (const [dx, dz] of [[0, 0], [5, 0], [-5, 0], [0, 5], [0, -5]]) {
    const c = col(Math.floor(x) + dx, Math.floor(z) + dz);
    if (c.g === NONE) continue;
    known++;
    if (c.water) wet++;
  }
  return known ? wet * 2 > known : was;
}

/** From the middle to the edge at this share of its height: a rope at the ground that flares out where it meets the clouds. */
const radius = (h) => 4.5 + 24 * h ** 1.4 + 26 * h ** 4;
/** Blocks from low ground up to the clouds, which hide whatever is above them. */
const HEIGHT = 128, CLOUDS = 192;
/** Heights of the rings of streaked cloud that overlap into one smooth funnel, closer together where it is thin. */
const HEIGHTS = [];
for (let h = 0; h < 1; h += (radius(h) * 0.14) / HEIGHT) HEIGHTS.push(h);
/** The dust cloud thrown up at the foot, and the low dark cloud it all hangs from. */
const DUST = 6, WALL = 6, RINGS = DUST + HEIGHTS.length + WALL;
/** A slim rope for category 1, a wedge for category 5. No two are quite alike. */
const width = (t) => WIDTH[t.category - 1] * (0.93 + (0.14 * (((Math.floor(t.x * 7 + t.z * 13) % 100) + 100) % 100)) / 99);
const mix = (from, to, share) => from + (to - from) * share;

/** Each ring is drawn anew this often, and lasts twice as long: one fades in as the last fades out. */
const RENEW = 15;

function send(p, id, at, values) {
  const m = new MolangVariableMap();
  for (const name in values) m.setFloat("variable." + name, values[name]);
  p.spawnParticle(id, at, m);
}

/** Size, height, strength and colour of one ring right now. */
function ring(i, t, light) {
  const wet = t.soaked / SOAK, down = strength(t), wide = width(t), tall = clamp(CLOUDS - ground, 50, HEIGHT + 10), climb = t.age * 0.09, sky = 0.012 + 0.19 * light;
  // Lumps that travel up the funnel, so its outline is never still.
  const lump = Math.sin(i * 0.38 - climb) * 0.6 + Math.sin(i * 0.86 - climb * 1.7 + 2) * 0.4;
  // Each ring is two steps further round than the one below, so the streaks wind up the funnel, but never evenly.
  const frame = i * 2 + 3.5 * Math.sin(i * 0.22 + 1) + 2.5 * Math.sin(i * 0.54 - climb * 0.4);
  if (i < DUST) {
    // Dust, or white spray over water: a bowl that is widest a little above the ground.
    const up = i / DUST, l = 0.05 + 0.28 * light, spray = 0.12 + 0.88 * light;
    return { h: (1 + up * mix(17, 11, wet)) / tall, r: (9 + 17 * Math.sin(Math.PI * (0.2 + 0.7 * up))) * Math.sqrt(wide) * (1 + 0.16 * Math.sin(i * 2.5 - climb * 1.3)), frame, speed: 30, power: mix(0.45, 0.6, wet) * (1 - up * 0.68) * clamp((down - 0.75) * 4, 0, 1), red: mix(l * 1.08, spray * 0.9, wet), green: mix(l * 0.98, spray * 0.97, wet), blue: mix(l * 0.82, spray, wet) };
  }
  const n = i - DUST - HEIGHTS.length;
  // The cloud it hangs from, darker than the sky around it and wider the higher up.
  if (n >= 0) return { h: 0.87 + n * 0.025, r: (46 + n * 9) * Math.sqrt(wide) * (1 + 0.06 * lump), frame: frame + n * 9, speed: 10, power: 0.6 * clamp(down * 3, 0, 1), red: sky * 0.92, green: sky * 0.95, blue: sky * 1.08 };
  const h = HEIGHTS[i - DUST], l = (0.07 + (0.43 + 0.1 * wet) * light) * (1 + 0.1 * lump), a = clamp((h - 0.4) / 0.5, 0, 1), up = a * a * (3 - 2 * a);
  // It comes down out of the cloud, and is drawn up into it again at the end.
  return { h, r: radius(h) * wide * (1 - 0.35 * wet * (1 - h)) * (1 + 0.07 * lump), frame, speed: 30, power: 0.62 * clamp((down * 1.25 - (1 - h)) / 0.25, 0, 1), red: mix(l * (1 - 0.12 * wet), sky, up), green: mix(l * 1.01, sky * 1.03, up), blue: mix(l * (1.06 + 0.08 * wet), sky * 1.17, up) };
}

/**
 * Beyond the edge of the visible world it is drawn nearer and smaller by the same amount, which looks just the same. The
 * particles start at the player, whose land is always loaded, and are moved out to where they belong.
 */
function show(p, t, x, z, light) {
  const eye = p.getHeadLocation(), far = Math.max(1, Math.hypot(x - eye.x, z - eye.z)), power = strength(t), time = t.age * 0.012, tall = clamp(CLOUDS - ground, 50, HEIGHT + 10);
  const k = Math.min(1, ((p.clientSystemInfo?.maxRenderDistance ?? 12) * 16 * 0.6) / far, 130 / far);
  try {
    for (let i = t.age % RENEW; i < RINGS; i += RENEW) {
      const { h, r, frame, ...look } = ring(i, t, light);
      if (look.power < 0.01) continue;
      const up = Math.min(1, h);
      send(p, "ls:funnel", eye, {
        ...look,
        // It bends and sways, more so towards the top.
        ox: (x + Math.sin(up * 3.5 + time) * 11 * up - eye.x) * k,
        oy: (ground + h * tall - eye.y) * k,
        oz: (z + Math.cos(up * 2.8 + time * 0.8) * 11 * up - eye.z) * k,
        r: r * k,
        frame: (((t.age * look.speed) / 20 + frame) % 64 + 64) % 64,
      });
    }
    const loose = clamp((power - 0.75) * 4, 0, 1);
    if (t.age % 5 === 0 && loose > 0) send(p, "ls:debris", eye, { ox: (x - eye.x) * k, oy: (ground - eye.y) * k, oz: (z - eye.z) * k, k, light, power: loose, wet: t.soaked / SOAK, many: 2 + t.category, wide: Math.sqrt(width(t)) });
    if (t.age % 60 === 0) {
      // A low rumble from that way, just loud enough to turn your head.
      const at = { x: eye.x + ((x - eye.x) / far) * 6, y: eye.y, z: eye.z + ((z - eye.z) / far) * 6 };
      p.playSound("ls.rumble", { location: at, volume: power * clamp(1.2 - far / 260, 0.15, 1), pitch: 0.5 });
    }
  } catch (e) {
    /* between two worlds */
  }
}

const ENEMY = "monster", cap = (v) => clamp(v, -0.9, 0.9);

export function rage(x, z, category) {
  Scour.tick(x, z, category, tear);
  const reach = REACH[category - 1], force = FORCE[category - 1];
  const g = col(Math.floor(x), Math.floor(z)).bare;
  if (g === NONE) return;
  let caught;
  try {
    caught = W.dim.getEntities({ location: { x, y: g + 10, z }, maxDistance: 20 + reach });
  } catch (e) {
    return;
  }
  for (const e of caught) {
    try {
      fling(e, x, z, g, reach, force);
    } catch (err) {
      /* it is gone, or cannot be moved */
    }
  }
}

function fling(e, x, z, g, reach, force) {
  const player = e.typeId === "minecraft:player", item = e.typeId === "minecraft:item";
  if (!player && !item && !e.getComponent("minecraft:health")) return;
  if (player && /creative|spectator/i.test(e.getGameMode())) return;
  const at = e.location, r = Math.max(0.5, Math.hypot(at.x - x, at.z - z)), high = at.y - g;
  // A roof is shelter.
  if (r > reach || high > LIFT + 10 || high < -6 || col(Math.floor(at.x), Math.floor(at.z)).bare > at.y + 2.5) return;
  const dx = (at.x - x) / r, dz = (at.z - z) / r, pull = (1 - r / (reach + 2)) * force, into = high > LIFT ? -0.24 : 0.1, up = high > LIFT ? 0 : 0.3 * pull;
  const vx = (-dz * 0.24 - dx * into) * pull, vz = (dx * 0.24 - dz * into) * pull;
  const v = e.getVelocity();
  if (player) {
    if (system.currentTick % 6 < 2) e.applyKnockback({ x: cap(v.x + vx * 3), z: cap(v.z + vz * 3) }, Math.min(0.6, Math.max(0, v.y) + up * 1.5));
    return;
  }
  e.applyImpulse({ x: cap(v.x + vx) - v.x, y: Math.min(0.5, v.y + up) - v.y, z: cap(v.z + vz) - v.z });
  // Farm animals and villagers come down softly.
  if (!item && !e.matches({ families: [ENEMY] })) e.addEffect("slow_falling", 300, { showParticles: false });
}

/** Strips one column of its fall leaves. They grow back like any others. The game's own leaves would let the rest of the tree wither. */
function tear(x, z) {
  const c = col(x, z);
  if (c.g === NONE || c.top !== LEAF) return;
  for (let y = c.g - 1; y >= Math.max(c.bare, c.g - 24); y--) {
    const b = block(x, y, z);
    if (b?.typeId !== LEAF) continue;
    W.remember(x, y, z, perm(KINDS[b.permutation.getState("ls:kind")], { persistent_bit: false, update_bit: false }));
    W.clear(x, y, z);
    W.puff("ls:leaf_drop", x + 0.5, y + 0.3, z + 0.5);
  }
  W.forget(x, z);
}

/** What to call it: "CATEGORY 3 WATERSPOUT". */
export const name = () => `CATEGORY ${now.category} ${now.water ? "WATERSPOUT" : "TORNADO"}`;

/** "150 blocks to the north-west", or nothing when there is none. */
export function where({ x, z }, compass) {
  if (!now) return undefined;
  const dx = xOf(now) - x, dz = zOf(now) - z;
  return `${Math.round(Math.hypot(dx, dz))} blocks to the ${compass[Math.round((Math.atan2(dz, dx) * 4) / Math.PI + 8) % 8]}`;
}
