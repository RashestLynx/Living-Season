import { ItemStack } from "@minecraft/server";
import { MEALS } from "./meals.js";

/**
 * The stove cooks what lies in it, while nobody has it open: dishes first, then whatever is raw. Mods cannot make a
 * furnace on Bedrock, so this looks once a second and does it by hand.
 */
const LIT = "lf:lit", HEAT = "lf:heat";
/** Looks until something is done: five seconds, twice as fast as a furnace. */
const DONE = 5;
const RAW = { "minecraft:potato": "minecraft:baked_potato", "minecraft:kelp": "minecraft:dried_kelp", "deermod:venison": "deermod:cooked_venison" };
for (const n of ["beef", "porkchop", "chicken", "mutton", "rabbit", "cod", "salmon"]) RAW[`minecraft:${n}`] = `minecraft:cooked_${n}`;
/** How many things one piece of these cooks. */
const FUEL = { "minecraft:coal": 8, "minecraft:charcoal": 8, "minecraft:coal_block": 80, "minecraft:blaze_rod": 12, "minecraft:dried_kelp_block": 20 };
const fuel = (id) => FUEL[id] ?? (/_(log|wood)$/.test(id) ? 2 : 0);
/** How far each stove is with what it cooks. */
const far = new Map();

/** What comes out, and how much of which slot goes into it. */
function job(items) {
  for (const [out, needs] of MEALS) {
    const take = new Map();
    const all = needs.every(([ids, count]) => {
      let left = count;
      for (const [i, s] of items) {
        if (left <= 0) break;
        if (!ids.includes(s.typeId)) continue;
        const n = Math.min(left, s.amount - (take.get(i) ?? 0));
        if (n > 0) take.set(i, (take.get(i) ?? 0) + n);
        left -= n;
      }
      return left <= 0;
    });
    if (all) return { out, take };
  }
  for (const [i, s] of items) if (RAW[s.typeId]) return { out: RAW[s.typeId], take: new Map([[i, 1]]) };
}

/** Where it goes: onto a fresh stack of its kind, or into a slot that is empty once what goes in is gone. */
function place(c, items, { out, take }) {
  for (const [i, s] of items) if (s.typeId === out && s.amount < 64 && !s.getLore().length) return i;
  for (let i = 0; i < c.size; i++) if (!items.has(i) || items.get(i).amount === take.get(i)) return i;
  return -1;
}

function less(c, i, s, n) {
  if (s.amount <= n) return c.setItem(i, undefined);
  s.amount -= n;
  c.setItem(i, s);
}

/** Once a second, for every stove that is shut. */
export function cook(block, store) {
  const c = store?.getComponent("minecraft:inventory")?.container, items = new Map();
  for (let i = 0; c && i < c.size; i++) {
    const s = c.getItem(i);
    if (s) items.set(i, s);
  }
  const j = items.size ? job(items) : undefined, to = j ? place(c, items, j) : -1;
  let heat = store?.getDynamicProperty(HEAT) ?? 0;
  if (to >= 0 && !heat) for (const [i, s] of items) {
    heat = fuel(s.typeId);
    if (!heat) continue;
    less(c, i, s, 1);
    store.setDynamicProperty(HEAT, heat);
    break;
  }
  const on = to >= 0 && heat > 0;
  if (block.permutation.getState(LIT) !== on) block.setPermutation(block.permutation.withState(LIT, on));
  if (!on) return void (store && far.delete(store.id));
  const n = (far.get(store.id) ?? 0) + 1;
  if (n < DONE) return void far.set(store.id, n);
  far.delete(store.id);
  store.setDynamicProperty(HEAT, heat - 1);
  for (const [i, k] of j.take) less(c, i, c.getItem(i), k);
  const there = c.getItem(to);
  c.setItem(to, new ItemStack(j.out, there ? there.amount + 1 : 1));
  block.dimension.playSound("random.fizz", block.center(), { volume: 0.2, pitch: 1.8 });
}
