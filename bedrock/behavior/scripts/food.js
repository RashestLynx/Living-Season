import { world, system, ItemStack } from "@minecraft/server";
import { config } from "./config.js";
import { now } from "./clock.js";
import { later } from "./later.js";
import { MEALS } from "./furniture/meals.js";

/**
 * Food goes bad. Every piece carries the moment it spoils, so nothing has to be counted down. It gets that moment when
 * it first turns up in somebody's inventory or in a chest somebody opens; food nobody has touched yet stays fresh.
 * All food of one kind in sight shares one date, the average, so it always stacks.
 */
const DAY = 24000;
/** On ice, food ages this many times slower. */
const ICE = 6;
const SPOILED = "ls:spoiled_food";
/** Minecraft days each food keeps. What is not here keeps for good. */
const DAYS = new Map();
const keeps = (days, names) => names.split(" ").forEach((n) => DAYS.set(n.includes(":") ? n : "minecraft:" + n, days));
keeps(3, "beef porkchop chicken mutton rabbit cod salmon tropical_fish pufferfish deermod:venison");
keeps(5, "sweet_berries glow_berries melon_slice mushroom_stew beetroot_soup rabbit_stew suspicious_stew");
keeps(8, "cooked_beef cooked_porkchop cooked_chicken cooked_mutton cooked_rabbit cooked_cod cooked_salmon deermod:cooked_venison");
// The dishes of the stove.
for (const [dish] of MEALS) DAYS.set(dish, 8);
keeps(10, "bread baked_potato pumpkin_pie");
keeps(20, "apple carrot potato beetroot");
keeps(40, "cookie");

/** The chance that a bite of spoiled food makes you ill. */
const POISONED = 0.5;

/** Somebody finished a meal. Half the time spoiled food gives food poisoning, which milk cures and which alone kills nobody. */
export function ate(player, item) {
  if (item?.typeId !== SPOILED || !player?.isValid) return;
  if (Math.random() < 0.8) player.addEffect("hunger", 600);
  if (Math.random() >= POISONED) return;
  player.addEffect("nausea", 300);
  player.addEffect("poison", 160);
  player.onScreenDisplay.setActionBar("You got food poisoning. Milk helps.");
}

// ---------------------------------------------------------------- the date

/**
 * Bedrock has no place to keep a number on things that stack, except the line of text under their name. The date is
 * written there twice: in words, and exactly, in color codes that do not show.
 */
const MARK = "\u00a7r\u00a77Spoils ";
const hidden = (n) => [...Math.max(0, n).toString(16)].map((c) => "\u00a7" + c).join("");

function line(date) {
  const days = (date - now.food) / DAY;
  return MARK + (days < 1 ? "within a day" : `in ${Math.ceil(days)} days`) + hidden(date);
}

const isOurs = (l) => l.startsWith(MARK);

function dateOf(lore) {
  const l = lore.find(isOurs);
  if (!l) return undefined;
  const code = l.match(/(?:\u00a7[0-9a-f])+$/)?.[0];
  return code ? parseInt(code.replaceAll("\u00a7", ""), 16) : undefined;
}

// ---------------------------------------------------------------- pockets and chests

const STORES = /chest$|barrel$|shulker_box$|^minecraft:(hopper|dispenser|dropper)$/;
const COLD = /^minecraft:(ice|packed_ice|blue_ice|frosted_ice|snow|powder_snow)$|^ls:thin_ice$/;
const NEXT = [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]];
const open = new Map(), busy = new Map();

/** Somebody used a block. If it holds things, its food is looked after for as long as they stand there. */
export function opened(player, block) {
  if (!STORES.test(block.typeId) || block.typeId === "minecraft:ender_chest") return;
  const { x, y, z } = block;
  open.set(player.id, { dim: block.dimension, x, y, z, at: { ...player.location }, since: system.currentTick });
  look(player);
}

/** The same for a fridge or a freezer, whose things are kept by an entity. */
export function openedStore(player, store, slower) {
  open.set(player.id, { dim: store.dimension, store, slower, at: { ...player.location }, since: system.currentTick });
  look(player);
}

/** A meal in progress is cut short if the food in the hand changes. */
export function eating(player, on) {
  if (on) busy.set(player.id, system.currentTick);
  else busy.delete(player.id);
}

export function broken({ x, y, z, dimension }) {
  const k = keyOf(dimension, x, y, z), looked = world.getDynamicProperty(k);
  if (looked === undefined) return;
  world.setDynamicProperty(k, undefined);
  // What fell out was on ice until now.
  if (now.food - looked > 40) later(1, () => {
    for (const e of dimension.getEntities({ type: "minecraft:item", location: { x: x + 0.5, y: y + 0.5, z: z + 0.5 }, maxDistance: 2 })) {
      const s = e.getComponent("minecraft:item")?.itemStack, date = s && DAYS.has(s.typeId) ? dateOf(s.getLore()) : undefined;
      if (date === undefined) continue;
      const box = { getItem: () => s, setItem: () => dimension.spawnItem(s, e.location), size: 1 };
      giveBack(box, now.food - looked, ICE);
      e.remove();
    }
  });
}

export function tickFood() {
  const t = system.currentTick;
  if (t % 5) return;
  let i = 0;
  for (const p of world.getAllPlayers()) if ((t / 5 + i++) % 4 === 0 && p.isValid) look(p);
}

function look(p) {
  const mode = p.getGameMode();
  if (mode === "Creative" || mode === "Spectator") return;
  if (system.currentTick - (busy.get(p.id) ?? -100) < 60) return;
  const pockets = p.getComponent("minecraft:inventory")?.container;
  if (pockets && check(pockets, chest(p))) p.onScreenDisplay.setActionBar("Some of your food has spoiled");
}

const keyOf = (dim, x, y, z) => `f${dim.id.replace("minecraft:", "")}${x},${y},${z}`;

function insides(dim, x, y, z) {
  try {
    const b = dim.getBlock({ x, y, z });
    return b && STORES.test(b.typeId) ? { b, container: b.getComponent("minecraft:inventory")?.container } : undefined;
  } catch (e) {
    return undefined;
  }
}

const held = (e) => (e.isValid ? { container: e.getComponent("minecraft:inventory")?.container } : undefined);

/** The chest this player has open, if any. */
function chest(p) {
  const o = open.get(p.id);
  if (!o) return undefined;
  const far = Math.hypot(p.location.x - o.at.x, p.location.y - o.at.y, p.location.z - o.at.z) > 0.2;
  const it = !far && p.dimension.id === o.dim.id && system.currentTick - o.since < 12000 ? (o.store ? held(o.store) : insides(o.dim, o.x, o.y, o.z)) : undefined;
  if (!it?.container) {
    open.delete(p.id);
    return undefined;
  }
  if (o.store) coolStore(o);
  else chill(o, it);
  return it.container;
}

/** The other half of a double chest: the neighbor that holds exactly the same things. */
function otherHalf(o, { b, container }) {
  if (container.size !== 54) return undefined;
  const contents = (c) => Array.from({ length: 54 }, (_, i) => c.getItem(i)).map((s) => (s ? s.typeId + s.amount : "")).join();
  const mine = contents(container);
  for (const [dx, dy, dz] of NEXT) {
    if (dy) continue;
    const n = insides(o.dim, o.x + dx, o.y, o.z + dz);
    if (n?.b.typeId === b.typeId && n.container?.size === 54 && contents(n.container) === mine) return { x: o.x + dx, y: o.y, z: o.z + dz };
  }
  return undefined;
}

function onIce(dim, { x, y, z }) {
  return NEXT.some(([dx, dy, dz]) => {
    try {
      return COLD.test(dim.getBlock({ x: x + dx, y: y + dy, z: z + dz })?.typeId ?? "");
    } catch (e) {
      return false;
    }
  });
}

/** A chest on ice hands back most of the time that went by since somebody last looked into it. */
function chill(o, it) {
  o.parts ??= [o, otherHalf(o, it)].filter(Boolean).map(({ x, y, z }) => ({ x, y, z }));
  const keys = o.parts.map((q) => keyOf(o.dim, q.x, q.y, q.z)), cold = o.parts.some((q) => onIce(o.dim, q));
  const looked = keys.map((k) => world.getDynamicProperty(k)).find((v) => v !== undefined);
  for (const k of keys) if (cold || looked !== undefined) world.setDynamicProperty(k, cold ? now.food : undefined);
  // While the chest is open its dates are left alone.
  if (!cold || looked === undefined || now.food - looked <= 40) return;
  giveBack(it.container, now.food - looked, ICE);
}

/** A fridge or a freezer does the same, only better. */
const coolStore = ({ store, slower }) => settle(store, slower);

/** Brings the dates in it up to date. Also before its food goes somewhere else. */
export function settle(store, slower) {
  const c = store.getComponent("minecraft:inventory")?.container;
  if (!c) return;
  const looked = store.getDynamicProperty("looked");
  store.setDynamicProperty("looked", now.food);
  if (looked !== undefined && now.food - looked > 40) giveBack(c, now.food - looked, slower);
}

function giveBack(c, time, slower) {
  const back = Math.floor((time * (slower - 1)) / slower);
  for (let i = 0; i < c.size; i++) {
    const s = c.getItem(i), date = s && DAYS.has(s.typeId) ? dateOf(s.getLore()) : undefined;
    if (date !== undefined) write(c, i, s, Math.min(date + back, now.food + DAYS.get(s.typeId) * DAY));
  }
}

function write(c, i, s, date) {
  const others = s.getLore().filter((l) => !isOurs(l));
  s.setLore(date === undefined ? others : [...others, line(date)]);
  c.setItem(i, s);
}

/** Dates new food, throws out what is past its date. True if anything went bad. */
export function check(pockets, store) {
  const kinds = new Map(), fresh = [];
  let lost = false;
  for (const c of store ? [store, pockets] : [pockets]) for (let i = 0; i < c.size; i++) {
    const s = c.getItem(i);
    if (!s || !DAYS.has(s.typeId)) continue;
    const lore = s.getLore(), date = dateOf(lore);
    if (!config.foodSpoils) {
      if (date !== undefined) write(c, i, s, undefined);
      continue;
    }
    if (date !== undefined && date <= now.food) {
      c.setItem(i, new ItemStack(SPOILED, s.amount));
      lost = true;
      continue;
    }
    if (date === undefined && c === pockets) fresh.push(i);
    if (!kinds.has(s.typeId)) kinds.set(s.typeId, []);
    kinds.get(s.typeId).push({ c, i, s, lore, date: date ?? now.food + DAYS.get(s.typeId) * DAY });
  }
  for (const kind of kinds.values()) {
    let sum = 0, count = 0;
    for (const k of kind) {
      sum += k.date * k.s.amount;
      count += k.s.amount;
    }
    const date = Math.round(sum / count), want = line(date);
    for (const k of kind) if (!k.lore.includes(want)) write(k.c, k.i, k.s, date);
  }
  for (const i of fresh) gather(pockets, i);
  return lost;
}

/** Freshly picked food had no date yet and could not join the stack it belongs to. Now it can. */
function gather(c, from) {
  const s = c.getItem(from);
  if (!s) return;
  let left = s.amount;
  for (let i = 0; i < c.size && left > 0; i++) {
    const to = i === from ? undefined : c.getItem(i);
    if (!to || to.amount >= to.maxAmount || !to.isStackableWith(s)) continue;
    const n = Math.min(left, to.maxAmount - to.amount);
    to.amount += n;
    left -= n;
    c.setItem(i, to);
  }
  if (left === s.amount) return;
  if (left > 0) s.amount = left;
  c.setItem(from, left > 0 ? s : undefined);
}
