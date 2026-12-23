import { config } from "./config.js";
import { clamp } from "./clock.js";
import * as W from "./world.js";
import { NONE, rnd } from "./world.js";
import { depth, setDepth } from "./snow.js";

/**
 * A loaded slope letting go. The release races outward across every connected column that is deep and steep enough,
 * and the snow it frees runs downhill, picking up more, until it loses its speed. Trees anchor the snow around
 * them and break up whatever hits them, so a forested slope never gets going.
 */
export const LOADED = 8;
const BED = 2, MAX_COLUMNS = 3000;
/** Straight neighbours first, then diagonals. */
const DX = [1, -1, 0, 0, 1, 1, -1, -1], DZ = [0, 0, 1, -1, 1, -1, 1, -1];
const active = [];

/** One column of the map, looked up once. */
class Col {
  constructor(x, z) {
    this.x = x;
    this.z = z;
    const c = W.col(x, z);
    this.ground = c.g;
    this.open = c.g !== NONE;
    this.depth = this.open ? depth(x, c.g, z) : 0;
    this.tree = this.open && (W.isLog(c.top) || W.isLeaf(c.top));
    this.near = [];
    this.held = undefined;
    this.dirty = this.released = false;
  }

  /** Snow surface height in layers. */
  get top() {
    return this.ground * 8 + this.depth;
  }
}

class Avalanche {
  constructor() {
    this.columns = new Map();
    this.dirty = [];
    this.front = [];
    this.flows = new Map();
    this.resting = new Map();
    this.age = this.count = 0;
  }

  col(x, z) {
    const k = W.key(x, z);
    let c = this.columns.get(k);
    if (!c) this.columns.set(k, (c = new Col(x, z)));
    return c;
  }

  near(c, k) {
    return (c.near[k] ??= this.col(c.x + DX[k], c.z + DZ[k]));
  }

  set(c, layers) {
    c.depth = layers;
    if (c.dirty) return;
    c.dirty = true;
    this.dirty.push(c);
  }

  /** Within two blocks of a tree. Snow there stays put. */
  anchored(c) {
    if (c.held === undefined) {
      c.held = false;
      for (let dx = -2; dx <= 2 && !c.held; dx++) for (let dz = -2; dz <= 2; dz++)
        if (this.col(c.x + dx, c.z + dz).tree) {
          c.held = true;
          break;
        }
    }
    return c.held;
  }

  steep(c) {
    let low = c.ground, high = c.ground;
    for (let k = 0; k < 4; k++) {
      const n = this.near(this.near(c, k), k);
      if (!n.open) continue;
      low = Math.min(low, n.ground);
      high = Math.max(high, n.ground);
    }
    return high - low >= 2;
  }

  release(c) {
    if (this.count >= MAX_COLUMNS || c.released || !c.open || c.depth < LOADED || this.anchored(c) || !this.steep(c)) return;
    c.released = true;
    this.count++;
    this.front.push(c);
    let f = this.flows.get(c);
    if (!f) this.flows.set(c, (f = { mass: 0, energy: 0, dx: 0, dz: 0, steps: 0 }));
    f.mass += c.depth - BED;
    f.energy = Math.max(f.energy, 2);
    this.set(c, BED);
  }

  /** One tick. False once everything has come to rest. */
  tick(until) {
    this.age++;
    // The crack runs outward up to a block a tick, and the snow it frees moves ten blocks a second.
    const wave = this.front;
    this.front = [];
    while (wave.length && Date.now() < until) {
      const c = wave.pop();
      for (let k = 0; k < 8; k++) this.release(this.near(c, k));
    }
    for (const c of wave) this.front.push(c);
    if (this.age % 2 === 0) this.move();
    else this.rest();
    if (this.age % 5 === 0 && this.flows.size) this.sweep();
    while (this.dirty.length && Date.now() < until) {
      const c = this.dirty.pop();
      c.dirty = false;
      if (c.open) c.depth = setDepth(c.x, c.ground, c.z, c.depth);
    }
    return this.age < 2400 && (this.flows.size > 0 || this.resting.size > 0 || this.dirty.length > 0 || this.front.length > 0);
  }

  move() {
    const next = new Map(), powder = 1 + Math.floor(this.flows.size / 25);
    for (const [c, f] of this.flows) {
      const here = c.top, inertia = 1 + f.energy * 0.12;
      let best, way = 0, high = -Infinity;
      for (let k = 0; k < 8; k++) {
        const n = this.near(c, k);
        if (!n.open) continue;
        // Deep moving snow rides over whatever is lower than itself, and speed keeps it going straight.
        let fall = (here - n.top) / 8;
        if (fall < 0) fall *= -fall * 8 <= f.mass ? 0.25 : 3;
        const score = (fall + (DX[k] * f.dx + DZ[k] * f.dz) * inertia) / (k < 4 ? 1 : 1.414) + Math.random() * 0.5;
        if (score > high) {
          high = score;
          best = n;
          way = k;
        }
      }
      if (!best) {
        this.settle(c, f.mass);
        continue;
      }
      const drop = (here - best.top) / 8;
      // Climbing costs what falling gave, or snow caught in a pit would bounce in and out of it for ever.
      f.energy = Math.min(12, f.energy + clamp(drop, -2, 2) - 0.45);
      if (++f.steps > 400) f.energy = 0;
      if (f.energy <= 0) {
        this.settle(c, f.mass);
        continue;
      }
      if (best.tree || this.anchored(best)) {
        // Trees stop avalanches.
        const lost = (f.mass + 1) >> 1;
        this.settle(c, lost);
        f.mass -= lost;
        f.energy *= 0.4;
        if (best.tree || f.mass <= 0) {
          this.settle(c, f.mass);
          continue;
        }
      } else if (best.ground - c.ground >= 2) {
        // A wall: half of it heaps up in front, the rest goes over the top.
        const lost = f.mass >> 1;
        this.settle(c, lost);
        f.mass -= lost;
        f.energy *= 0.6;
        if (f.mass <= 0) continue;
      } else if (best.depth > BED + 2 && drop > 0 && f.mass < 60) {
        const picked = Math.min(3, best.depth - BED);
        this.set(best, best.depth - picked);
        f.mass += picked;
      }
      f.dx = f.dx * 0.6 + DX[way] * 0.4;
      f.dz = f.dz * 0.6 + DZ[way] * 0.4;
      const into = next.get(best);
      if (into) {
        const total = into.mass + f.mass;
        for (const p of ["energy", "dx", "dz"]) into[p] = (into[p] * into.mass + f[p] * f.mass) / total;
        into.mass = total;
        into.steps = Math.max(into.steps, f.steps);
      } else next.set(best, f);
      if (rnd(powder) === 0) W.puff("ls:avalanche_powder", c.x + 0.5, here / 8 + 0.8, c.z + 0.5);
    }
    if (this.age % 8 === 0 && this.flows.size) {
      const [any] = this.flows.keys();
      W.sound("dig.snow", any.x, any.ground, any.z, 4, 0.4);
    }
    this.flows = next;
  }

  settle(c, mass) {
    if (mass > 0) this.resting.set(c, (this.resting.get(c) ?? 0) + mass);
  }

  /** Snow coming to rest rolls to the lowest spot nearby, so debris heaps up against walls and over them. */
  rest() {
    let budget = 900;
    for (const [c, all] of this.resting) {
      if (budget <= 0) break;
      this.resting.delete(c);
      let mass = all;
      const lump = clamp(Math.floor(mass / 6), 1, 4);
      while (mass > 0 && budget-- > 0) {
        const n = Math.min(lump, mass);
        let at = c;
        for (let step = 0; step < 24; step++) {
          let low = at;
          for (let k = 0; k < 4; k++) {
            const to = this.near(at, k);
            if (to.open && to.top < low.top - (low === at ? 3 : 0)) low = to;
          }
          if (low === at) break;
          at = low;
        }
        this.set(at, at.depth + n);
        mass -= n;
      }
      this.settle(c, mass);
      if (mass > 0) break;
    }
  }

  /** Carries off whoever is in the way. */
  sweep() {
    let x0 = Infinity, z0 = Infinity, y0 = Infinity, x1 = -Infinity, z1 = -Infinity, y1 = -Infinity;
    for (const c of this.flows.keys()) {
      x0 = Math.min(x0, c.x);
      x1 = Math.max(x1, c.x);
      z0 = Math.min(z0, c.z);
      z1 = Math.max(z1, c.z);
      y0 = Math.min(y0, c.ground);
      y1 = Math.max(y1, c.ground);
    }
    let found = [];
    try {
      found = W.dim.getEntities({ location: { x: x0, y: y0 - 2, z: z0 }, volume: { x: x1 - x0 + 1, y: y1 - y0 + 10, z: z1 - z0 + 1 }, excludeTypes: ["minecraft:item"] });
    } catch (e) {
      return;
    }
    for (const e of found) {
      const at = e.location, c = this.col(Math.floor(at.x), Math.floor(at.z)), f = this.flows.get(c);
      if (!f || Math.abs(at.y - c.top / 8) > 3) continue;
      try {
        e.applyKnockback({ x: f.dx * 1.6, z: f.dz * 1.6 }, 0.3);
        e.applyDamage(2, { cause: "flyIntoWall" });
      } catch (err) {
        /* boats and the like cannot be pushed */
      }
    }
  }
}

/** Something hit the snow. Returns true if the slope was loaded and let go. */
export function trigger(x, z) {
  if (!config.avalanches) return false;
  const a = new Avalanche();
  for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) a.release(a.col(x + dx, z + dz));
  if (!a.count) return false;
  active.push(a);
  W.sound("ambient.weather.thunder", x, a.col(x, z).ground, z, 4, 0.5);
  return true;
}

export function tickAll(until) {
  for (let i = active.length - 1; i >= 0; i--) if (!active[i].tick(until)) active.splice(i, 1);
}

export const sliding = () => active.length > 0;
