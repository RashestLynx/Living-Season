import { EquipmentSlot, GameMode, system } from "@minecraft/server";
import { clamp, now } from "./clock.js";
import * as W from "./world.js";
import { perm, AIR } from "./world.js";
import { players } from "./engine.js";
import * as Survive from "./survive.js";
import * as Heater from "./heater.js";

/**
 * Works like breath under water: a blizzard uses it up, and once it is gone the cold starts to hurt.
 * Without warm clothes or a torch there is nothing to use up, and it hurts at once. An ordinary winter day does the
 * same, only slowly, and then it takes a fire to get warm again.
 */
/** Seconds from warm to freezing with next to nothing on, and from freezing to warm out of the wind and beside a fire. */
const BARE = 30, SHELTER = 15, FIRE = 5;
const WORN = [EquipmentSlot.Head, EquipmentSlot.Chest, EquipmentSlot.Legs, EquipmentSlot.Feet];
const TORCH = /^(minecraft:(torch|soul_torch|copper_torch|underwater_torch)|ls:hand_torch)$/;
/** Little pictures in our own page of the font: a full, a half and a burnt-out flame. */
const FULL = "\uE900", HALF = "\uE901", EMPTY = "\uE902";
const EVERY = 4;
const people = new Map();

function person(p) {
  let me = people.get(p.id);
  if (!me) people.set(p.id, (me = { left: p.getDynamicProperty("ls:warmth") ?? 1, out: false, kept: 0, torch: false, shown: false, light: undefined, hurt: 0 }));
  return me;
}

export const leftOf = (p) => person(p).left;
export const isOut = (p) => person(p).out;

/** How much of the cold is kept out. A full warm set makes warmth last ten times as long; with a torch as well it never runs out. */
export function protection(p) {
  const worn = p.getComponent("minecraft:equippable");
  let w = holdsTorch(p) && !p.isInWater ? 0.25 : 0;
  if (worn)
    for (const slot of WORN) {
      const id = worn.getEquipment(slot)?.typeId ?? "";
      if (id.startsWith("ls:warm_")) w += 0.225;
      else if (id.startsWith("minecraft:leather_")) w += 0.1125;
    }
  return Math.min(1, w);
}

function holdsTorch(p) {
  const worn = p.getComponent("minecraft:equippable");
  return !!worn && (TORCH.test(worn.getEquipment(EquipmentSlot.Mainhand)?.typeId ?? "") || TORCH.test(worn.getEquipment(EquipmentSlot.Offhand)?.typeId ?? ""));
}

const eyeOf = (p) => {
  const e = p.getHeadLocation();
  return { x: Math.floor(e.x), y: Math.floor(e.y), z: Math.floor(e.z) };
};

/** Any roof will do, glass and leaves included. */
export const underRoof = (p) => W.roofOver(eyeOf(p));

/** Out in the open, in the snow, while a blizzard blows. */
export function inBlizzard(p) {
  if (!now.clock.blizzard || !now.storm) return false;
  const { x, y, z } = eyeOf(p), climate = W.climate(x, y, z) & 3;
  return climate > 0 && (climate === 2 || now.clock.freezing(y)) && !underRoof(p);
}

/** The cold gets at somebody here: out in the open, or in the water under the ice. */
function outside(p) {
  const eye = eyeOf(p);
  if (!W.roofOver(eye)) return true;
  if (!p.isInWater) return false;
  try {
    return /ice$/.test(W.dim.getTopmostBlock({ x: eye.x, z: eye.z })?.typeId ?? "");
  } catch (e) {
    return false;
  }
}

function byFire(p) {
  const { x, y, z } = p.location, a = Math.floor(x), b = Math.floor(y), c = Math.floor(z);
  return Heater.warms(p.location, () => underRoof(p)) || W.hearth(a - 3, b - 1, c - 3, a + 3, b + 2, c + 3);
}

/** Called every tick. The cold itself is worked out five times a second. */
export function tickWarmth() {
  const tick = system.currentTick, here = players();
  for (const p of here) {
    const me = person(p);
    if (tick % EVERY === 0) me.torch = holdsTorch(p);
    if (tick % 2 === 0) carryLight(p, me);
    if (tick % EVERY === 0) cold(p, me, tick);
  }
  if (tick % 100 === 0)
    for (const [id, me] of people) {
      if (here.some((p) => p.id === id)) continue;
      putOut(me);
      people.delete(id);
    }
}

function cold(p, me, tick) {
  const mode = p.getGameMode();
  if (mode === GameMode.Creative || mode === GameMode.Spectator) {
    me.out = false;
    me.left = 1;
    return show(p, me);
  }
  const wasOut = me.out;
  const storm = inBlizzard(p), eye = eyeOf(p), winter = Survive.harsh() > 0 && Survive.coldAt(eye.x, eye.y, eye.z);
  me.out = storm || (winter && outside(p));
  if (!me.out && me.left >= 1) return show(p, me);
  const was = me.left, chill = 1 - protection(p);
  if (tick % (EVERY * 3) === 0 || me.out !== wasOut) me.fire = byFire(p);
  if (me.fire) me.left += EVERY / (FIRE * 20);
  // In winter walls keep the cold out, but only a fire makes you warm. On easy, walls are enough.
  else if (!me.out && (!winter || Survive.harsh() === 1)) me.left += EVERY / (SHELTER * 20);
  if (me.out) {
    if (!storm) me.left -= Survive.drain(p) * chill * EVERY;
    else me.left = chill >= 0.999 && !me.fire ? 0 : me.left - (chill * EVERY) / (BARE * 20);
    // Shivering makes you hungry.
    const tired = p.getComponent("minecraft:player.exhaustion");
    if (tired) tired.setCurrentValue(clamp(tired.currentValue + (storm ? 0.01 : Survive.hunger()) * chill * EVERY, tired.effectiveMin, tired.effectiveMax));
  }
  me.left = clamp(me.left, 0, 1);
  if (me.out && me.left <= 0) {
    // Half a heart a second in a blizzard.
    if (tick - me.hurt >= (storm ? 20 : Survive.hurts())) {
      me.hurt = tick;
      p.applyDamage(1, { cause: "freezing" });
    }
  }
  if (winter && !me.told && was >= 0.5 && me.left < 0.5) {
    me.told = true;
    p.sendMessage("You are getting cold. Warm up beside a fire. Warm armor or a torch in your hand keeps the cold off longer.");
  }
  if (me.left !== was && tick % 40 === 0) p.setDynamicProperty("ls:warmth", me.left);
  show(p, me);
}

/**
 * Ten little flames above the hunger bar, shown only while you are cold. Our ui/hud_screen.json knows these texts and
 * draws them there as a picture. A space at the end moves them up a row, clear of air bubbles or the hearts of a mount.
 */
function show(p, me) {
  const on = me.left < 1;
  if (on) {
    const halves = Math.ceil(me.left * 20);
    let bar = "";
    for (let i = 9; i >= 0; i--) bar += i * 2 + 1 < halves ? FULL : i * 2 + 1 === halves ? HALF : EMPTY;
    p.onScreenDisplay.setActionBar(rowTaken(p, me) ? bar + " " : bar);
  } else if (me.shown) {
    p.onScreenDisplay.setActionBar(" ");
    p.setDynamicProperty("ls:warmth", undefined);
  }
  me.shown = on;
}

/** The game counts air left and air in all in different units, so full is the most we have seen. */
function rowTaken(p, me) {
  if (p.getComponent("minecraft:riding")) return true;
  const { x, y, z } = eyeOf(p), air = p.getComponent("minecraft:breathable")?.airSupply ?? 0;
  me.air = Math.max(me.air ?? 0, air);
  return W.isWater(W.typeAt(x, y, z)) || air < me.air;
}

// ---------------------------------------------------------------- the light of a torch in your hand

const lights = new Set();

function carryLight(p, me) {
  if (!me.torch) return putOut(me);
  const at = eyeOf(p), was = me.light;
  if (was && was.x === at.x && was.y === at.y && was.z === at.z) return;
  // In a doorway, or with the head in snow, the old light does until there is air again.
  if (W.typeAt(at.x, at.y, at.z) !== AIR) {
    if (was && Math.abs(was.x - at.x) + Math.abs(was.y - at.y) + Math.abs(was.z - at.z) > 3) putOut(me);
    return;
  }
  if (!W.put(at.x, at.y, at.z, perm("minecraft:light_block_14"))) return;
  putOut(me);
  me.light = at;
  lights.add(at);
  keep();
}

function putOut(me) {
  const at = me.light;
  if (!at) return;
  me.light = undefined;
  lights.delete(at);
  if (W.isLight(W.typeAt(at.x, at.y, at.z))) W.clear(at.x, at.y, at.z);
  keep();
}

/** Written down, so that a light left burning when the game closed can be cleared away next time. */
let stale = [];
function keep() {
  W.remind("lights", [...lights, ...stale]);
}

export function sweepLights() {
  stale = W.reminder("lights") ?? [];
  system.runInterval(() => {
    if (!stale.length) return;
    const had = stale.length;
    stale = stale.filter(({ x, y, z }) => {
      const t = W.typeAt(x, y, z);
      if (t === "") return true;
      if (W.isLight(t) && ![...lights].some((l) => l.x === x && l.y === y && l.z === z)) W.clear(x, y, z);
      return false;
    });
    if (stale.length !== had) keep();
  }, 40);
}
