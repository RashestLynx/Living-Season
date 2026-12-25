import { MolangVariableMap } from "@minecraft/server";
import { now, clamp } from "./clock.js";
import { config } from "./config.js";
import * as W from "./world.js";

/** Everybody who walks through snow leaves a trail. It is only drawn, never saved. */
const HOOVES = /:(cow|mooshroom|pig|sheep|horse|donkey|mule|goat|llama|trader_llama|camel|deer|reindeer)$/, BIRDS = /:(chicken|parrot)$/, PAWS = /:(wolf|cat|ocelot|fox|rabbit|polar_bear|panda|armadillo)$/;
const BOOTS = /:(villager|villager_v2|wandering_trader|zombie|zombie_villager|zombie_villager_v2|husk|drowned|skeleton|stray|bogged|creeper|witch|pillager|vindicator|evocation_illager|iron_golem|snow_golem|piglin|enderman)$/;
/** Kind of print, how wide it is set, and how big it is. */
const boot = [0, 0.13, 1], hoof = [1, 0.2, 1.3], paw = [2, 0.1, 0.8], bird = [3, 0.08, 0.7];
const kinds = new Map();
function kindOf(type) {
  if (!kinds.has(type)) kinds.set(type, type === "minecraft:player" || BOOTS.test(type) ? boot : HOOVES.test(type) ? hoof : PAWS.test(type) ? paw : BIRDS.test(type) ? bird : undefined);
  return kinds.get(type);
}
const RANGE = 24, MOST = 16;
const walkers = new Map();
let herd = [];

/** How high the snow under this foot reaches. On a full block of it one stands in the block above. */
function surface(x, y, z) {
  const by = Math.floor(y + 0.05), b = W.block(Math.floor(x), by, Math.floor(z));
  if (!b) return undefined;
  if (b.typeId === W.SNOW) return by + b.permutation.getState("ls:layers") / 8;
  if (b.typeId === "minecraft:snow_layer") return by + (b.permutation.getState("height") + 1) / 8;
  if (!b.isAir) return undefined;
  const under = W.block(Math.floor(x), by - 1, Math.floor(z));
  return under?.typeId === "minecraft:snow" || (under?.typeId === W.SNOW && under.permutation.getState("ls:layers") === 8) ? by : undefined;
}

function step(e, kind, tick) {
  const { x, y, z } = e.location;
  let w = walkers.get(e.id);
  if (!w) walkers.set(e.id, (w = { x, z, left: false }));
  w.seen = tick;
  const dx = x - w.x, dz = z - w.z, gone = Math.hypot(dx, dz);
  if (gone < 0.4 + kind[1] * 1.8) return;
  w.x = x;
  w.z = z;
  if (gone > 6 || !e.isOnGround || e.isInWater) return;
  w.left = !w.left;
  const side = w.left ? kind[1] : -kind[1], px = x + (dz / gone) * side, pz = z - (dx / gone) * side, top = surface(px, y, pz);
  if (top === undefined) return;
  const v = new MolangVariableMap();
  v.setFloat("variable.kind", kind[0]);
  v.setFloat("variable.size", 0.22 * kind[2]);
  // Unturned, the picture points north.
  v.setFloat("variable.yaw", (Math.atan2(-dx, -dz) * 180) / Math.PI);
  // Falling snow fills them.
  v.setFloat("variable.life", now.storm ? 40 : 200);
  try {
    // A full block of snow ends where the next one begins, so there the print lies in the air above it.
    W.dim.spawnParticle(Number.isInteger(top) ? "ls:footprint_full" : "ls:footprint", { x: px, y: top + 0.015, z: pz }, v);
  } catch (err) {
    /* not loaded */
  }
}

export function walk(here, tick, pace) {
  if (!config.footprints) return;
  if (tick % 2 === 0) for (const p of here) if (!p.isFlying) step(p, boot, tick);
  // Animals only while the device has time to spare, and only a few of the nearest.
  if (tick % 40 === 0) {
    herd = [];
    if (now.clock.freezing(200) && pace > 0.15) for (const p of here) {
      try {
        herd.push(...W.dim.getEntities({ location: p.location, maxDistance: RANGE, closest: MOST, excludeTypes: ["minecraft:item", "minecraft:player"] }).filter((e) => kindOf(e.typeId)));
      } catch (err) {
        /* not loaded */
      }
    }
    for (const [id, w] of walkers) if (tick - w.seen > 200) walkers.delete(id);
  }
  if (tick % 4 === 0) for (const e of herd) {
    try {
      step(e, kindOf(e.typeId), tick);
    } catch (err) {
      /* it is gone */
    }
  }
}
