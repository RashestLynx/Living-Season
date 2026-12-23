import { MolangVariableMap, system } from "@minecraft/server";
import { now, clamp } from "./clock.js";
import * as W from "./world.js";
import { col, NONE, LEAF } from "./world.js";
import { players } from "./engine.js";
import { wind } from "./weather.js";
import { underRoof, inBlizzard } from "./warmth.js";

/** Falling snow, whiteouts, leaves in the air and the wind. Everyone gets their own, just around them. */
const views = new Map();
const rand = (r) => (Math.random() - 0.5) * 2 * r;

function vars(values) {
  const m = new MolangVariableMap();
  for (const k in values) m.setFloat("variable." + k, values[k]);
  return m;
}

function spawn(p, id, x, y, z, v) {
  try {
    p.spawnParticle(id, { x, y, z }, v);
  } catch (e) {
    /* not loaded on their side */
  }
}

/** Would it snow here right now? */
function snowing(x, y, z) {
  const climate = W.climate(x, y, z) & 3;
  return now.storm && climate > 0 && (now.clock.freezing(66) ? climate === 2 || now.clock.freezing(y) : false);
}

export function tickAmbience() {
  const tick = system.currentTick, clock = now.clock, here = players(), blow = wind(clock, tick, now.storm);
  for (const p of here) {
    let v = views.get(p.id);
    if (!v) views.set(p.id, (v = { fog: "", roof: false, sound: 0 }));
    const { x, y, z } = p.location, ex = Math.floor(x), ey = Math.floor(y + 1.6), ez = Math.floor(z);
    if (tick % 10 === 0) {
      v.roof = underRoof(p);
      v.snow = snowing(ex, ey, ez);
      fog(p, v, !v.snow ? "" : clock.blizzard ? "blizzard" : "snowfall");
    }
    if (v.snow) snow(p, x, y, z, clock);
    else if (tick % 2 === 0) {
      if (Math.random() < (blow - 0.3) * 1.6) {
        const wx = x + rand(16) - clock.windX * 8, wy = y + 1.6 + rand(4) + 1, wz = z + rand(16) - clock.windZ * 8;
        if (col(Math.floor(wx), Math.floor(wz)).g < wy) spawn(p, "ls:wind_line", wx, wy, wz, vars({ wx: clock.windX, wz: clock.windZ, speed: 4 + blow * 10 }));
      }
    }
    if (clock.year > 1.9 || clock.year < 0.1) leaves(p, x, z, clock, blow);
    if (tick >= v.sound) {
      v.sound = tick + 100;
      const loud = clamp((blow - 0.25) / 0.75, 0, 1) * (v.roof ? 0.25 : 1);
      if (loud > 0.03) p.playSound("ls.wind", { volume: loud, pitch: 0.6 + blow * 0.4 });
    }
  }
  if (tick % 200 === 0) for (const id of views.keys()) if (!here.some((p) => p.id === id)) views.delete(id);
}

function snow(p, x, y, z, clock) {
  const heavy = clock.blizzard, v = heavy ? 11 : 1.6, down = heavy ? 4 : 2.6;
  for (let i = heavy ? 7 : 5; i > 0; i--) {
    // Upwind of where they are looking, so it drifts through the view.
    const life = heavy ? 1.1 : 3.2, px = x + rand(heavy ? 13 : 15) - (clock.windX * v * life) / 2, pz = z + rand(heavy ? 13 : 15) - (clock.windZ * v * life) / 2;
    const py = y + (heavy ? -1 + Math.random() * 9 : 2 + Math.random() * 9), g = col(Math.floor(px), Math.floor(pz)).g;
    if (g === NONE || g > py) continue;
    spawn(p, heavy ? "ls:blizzard" : "ls:snowfall", px, py, pz, vars({ wx: clock.windX * v, wy: -down, wz: clock.windZ * v }));
  }
}

function leaves(p, x, z, clock, blow) {
  for (let i = 0; i < 9; i++) {
    const cx = Math.floor(x + rand(22)), cz = Math.floor(z + rand(22)), c = col(cx, cz);
    if (c.g === NONE || c.top !== LEAF) continue;
    const l = clock.local(c.g);
    if (l < 2.3 || l > 3.15) continue;
    spawn(p, "ls:falling_leaf", cx + Math.random(), c.g - Math.random() * 3, cz + Math.random(), vars({ wx: clock.windX * (0.5 + blow * 3), wz: clock.windZ * (0.5 + blow * 3) }));
  }
}

function fog(p, v, want) {
  if (v.fog === want) return;
  try {
    if (v.fog) p.runCommand("fog @s remove ls_weather");
    if (want) p.runCommand(`fog @s push ls:${want} ls_weather`);
    v.fog = want;
  } catch (e) {
    v.fog = want;
  }
}
