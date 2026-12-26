import { world, system } from "@minecraft/server";
import * as Frost from "./frost.js";
import { config, loadConfig, saveConfig, START_YEAR } from "./config.js";
import { Clock, now, noise, clamp, wrap } from "./clock.js";
import * as W from "./world.js";
import { col, block, typeAt, perm, NONE, AIR, GRASS, DRY, FLOOD, PILE, SNOW, rnd, some } from "./world.js";
import * as Snow from "./snow.js";
import * as Leaves from "./leaves.js";
import * as Ice from "./ice.js";
import * as Glacier from "./glacier.js";
import * as Dunes from "./dunes.js";
import * as Water from "./water.js";
import * as Regrow from "./regrow.js";
import * as Fire from "./fire.js";
import * as Avalanche from "./avalanche.js";
import * as Weather from "./weather.js";
import * as Far from "./far.js";
import * as Tornado from "./tornado.js";
import { daylight } from "./ambience.js";

/** Drives everything. Work is done one random column at a time, scaled so a season always gets the same amount of it. */
const VISITS_PER_SEASON = 650;
/** How long it takes to look everywhere near the players for leftover snow, one column after another. */
const TIDY_TICKS = 6000;
let tidying = 0, round = [], spot = 0;
/** Storms work at the same pace however long the year is: about five layers per stormy Minecraft day. */
const WEATHER_VISITS_PER_DAY = 93, WEATHER_LUMP = 3;
/** A gap in real time this long means nobody was playing. */
const AWAY_MS = 60000;
/** The category somebody asked for. Nothing leaves it to chance. */
let category;
/** fog: ticks left of a fog somebody asked for. quiet: a morning that stays clear, because somebody chose other weather. asked: somebody chose this weather, so the drought does not cut it short. tornado: ticks until this storm brings one, or -1. */
const state = { year: START_YEAR, speed: 1, wind: 0, storm: 0, asked: false, wet: false, thunder: false, blizzard: false, severe: false, tornado: -1, total: 0, wall: 0, food: 0, fog: 0, quiet: -1, seed: 0, look: 0, since: 0, flurry: false };
/** Raised when an update changes how the land looks. Land painted by an older version is painted again once, and not hours later when it next falls behind. */
const LOOK = 2;
let windTarget = 0, windLocked = false, expected = "Clear", tick = 0, note, noteUntil = 0, carry = 0, snowCarry = 0;
/** What one visit has been costing lately, in milliseconds. */
let cost = 0.15;
/**
 * Milliseconds a tick for everything here: more while the game keeps up, a good deal less once it falls behind.
 * Single ticks come early or late all the time, by 15 ms and more, and the game makes up for it. Only time it does not make up counts.
 * One long hitch is not enough either. limit is what turned out to be too much last time: it is gone back to carefully, and forgotten bit by bit.
 */
const LEAST = 1.5, MOST = 32, JITTER = 20, BEHIND = 40;
let allowance = 8, debt = 0, limit = MOST;
function listen(gap) {
  debt = Math.max(0, debt + Math.min(gap, 85) - 50.2);
  limit = Math.min(MOST, limit + 0.03);
  if (debt >= BEHIND) {
    limit = allowance;
    allowance = Math.max(LEAST, allowance * 0.7);
    debt = 0;
  } else if (debt < JITTER) allowance = Math.min(MOST, allowance + (allowance < limit * 0.8 ? 0.15 : 0.02));
}
/** How well the device keeps up, from nearly 0 to 1. */
export const pace = () => allowance / MOST;

export function start() {
  loadConfig();
  W.initWorld();
  const saved = world.getDynamicProperty("clock");
  if (typeof saved === "string") Object.assign(state, JSON.parse(saved));
  state.seed ||= 1 + Math.floor(Math.random() * 1e6);
  Dunes.plant(state.seed);
  if (typeof saved !== "string") {
    state.wind = Dunes.heading();
    state.look = LOOK;
  }
  if (state.look !== LOOK) {
    state.look = LOOK;
    // A moment later than anything painted so far.
    state.since = state.total += 1e-6;
  }
  windTarget = state.wind;
  const gone = Date.now() - state.wall;
  publish();
  sky();
  if (state.wall > 0) away(gone);
  state.wall = Date.now();
  Far.start();
  system.runInterval(step, 1);
}

/** Milliseconds a tick may use. Seasons that reach further get more, up to twice as much. */
const budget = () => config.msPerTick * clamp(config.radius / 6, 1, 2) * clamp(pace() * 2, 0.1, 1);

const perTick = () => (state.speed / (config.daysPerYear * 24000)) * 4;

function publish() {
  const a = (state.wind * Math.PI) / 180;
  now.clock = new Clock(state.year, Math.cos(a), Math.sin(a), state.blizzard, state.severe, state.wet && state.flurry);
  now.storm = state.wet;
  now.fog = fogNow();
  now.clock.rime = rimeNow();
  now.total = state.total;
  now.food = Math.floor(state.food);
  now.fast = perTick() > 4 / (24000 * 8);
}

/** Fog lies under a dry sky only. */
function fogNow() {
  if (state.wet) return 0;
  if (state.fog > 0) return Math.min(1, state.fog / 1200);
  const time = world.getAbsoluteTime(), thick = config.foggyMornings ? Weather.fogAt(time) : 0;
  if (!thick || Weather.morning(time) === state.quiet || !world.gameRules.doWeatherCycle) return 0;
  return Weather.foggy(now.clock, Weather.morning(time), state.seed) ? thick : 0;
}

/** Light frost needs a dry night. */
function rimeNow() {
  if (state.wet || !world.gameRules.doWeatherCycle) return 0;
  const time = world.getAbsoluteTime(), white = Weather.rimeAt(time);
  return white && Weather.frostyNight(now.clock, Weather.morning(time), state.seed) ? white : 0;
}

/** Whatever falls now falls as snow. */
const snowy = () => state.flurry || now.clock.freezing(66);

function save() {
  world.setDynamicProperty("clock", JSON.stringify(state));
}

export function stop() {
  save();
  W.saveAll();
  saveSeen(true);
}

// ---------------------------------------------------------------- controls used by the menu and the commands

/** Jumps ahead to the next time it is this time of year. */
export function setYear(y) {
  state.total += wrap(y - state.year);
  state.year = wrap(y);
  jumped();
}

/** Moves the calendar on by this many Minecraft days at once. Land catches up as it is seen. */
export function skip(days) {
  state.year = wrap(state.year + days * 24000 * perTick());
  state.total += days * 24000 * perTick();
  jumped();
}

function jumped() {
  state.storm = 0;
  state.asked = false;
  Object.assign(state, { blizzard: false, severe: false, tornado: -1, flurry: false });
  publish();
  save();
}

function away(ms) {
  if (!config.timePassesWhileAway || ms <= AWAY_MS || state.speed <= 0) return;
  const days = ms / 50 / 24000;
  skip(days);
  const passed = Math.floor(days * state.speed);
  if (passed < 1) return;
  note = `While you were away ${passed === 1 ? "1 day" : passed + " days"} went by. It is now ${today()}.`;
  noteUntil = system.currentTick + 1200;
  for (const p of world.getAllPlayers()) greet(p);
}

export function greet(player) {
  if (note && system.currentTick < noteUntil) player.sendMessage(note);
}

export const today = () => `${now.clock.date()}, ${now.clock.stage()}`;

export function configure(changes) {
  Object.assign(config, changes);
  saveConfig();
  if (!config.blizzards) state.blizzard = false;
  publish();
}

export const getSpeed = () => state.speed;
export function setSpeed(s) {
  state.speed = s;
  publish();
  save();
}

export function setWind(degrees) {
  state.wind = ((degrees % 360) + 360) % 360;
  windLocked = true;
  publish();
}

export function setStorm(wet, blizzard, thunder = false) {
  Object.assign(state, { wet, blizzard: wet && blizzard && config.blizzards, thunder, severe: false, flurry: false, tornado: -1, storm: 12000, asked: true, fog: 0, quiet: Weather.morning(world.getAbsoluteTime()) });
  sky();
  publish();
}

/** Snow. When it does not freeze that is a shower, which only early spring and late fall have. False when it is too warm. */
export function setSnow() {
  const cold = now.clock.freezing(66);
  if (!cold && !Weather.showery(now.clock)) return false;
  setStorm(true, false);
  state.flurry = !cold;
  sky();
  publish();
  return true;
}

/** Fog for the next ten minutes, whatever the time of day. */
export function setFog() {
  setStorm(false, false);
  state.fog = 12000;
  publish();
}

/** A severe thunderstorm. False in winter, when it is too cold for one. */
export function setSevere(withTornado, asCategory) {
  if (now.clock.freezing(66)) return false;
  setStorm(true, false, true);
  state.severe = true;
  state.tornado = withTornado ? 100 : brew();
  category = asCategory;
  publish();
  return true;
}

/** Rolls whether this storm brings a tornado, and when. */
const brew = () => (config.tornadoes && Tornado.strikes() ? Math.floor(state.storm / 6 + (Math.random() * state.storm) / 3) : -1);

function severeStorm() {
  if (state.severe && (!state.wet || now.clock.freezing(66))) Object.assign(state, { severe: false, tornado: -1 });
  const here = players();
  if (state.severe) {
    flashes(here);
    // With nobody about, or everybody too spread out, it waits.
    if (state.tornado > 0) state.tornado--;
    else if (state.tornado === 0 && tick % 20 === 0 && Tornado.form(here, category)) state.tornado = -1;
  }
  if (Tornado.current()) Tornado.tick(here, state.severe, daylight());
}

/** Lightning in the distance, only ever on bare ground with nobody near: never on a house. */
function flashes(here) {
  for (const p of here) {
    if (rnd(130)) continue;
    const a = Math.random() * Math.PI * 2, r = 42 + Math.random() * 16, x = Math.floor(p.location.x + Math.cos(a) * r), z = Math.floor(p.location.z + Math.sin(a) * r), c = col(x, z);
    if (c.g === NONE || c.g !== c.bare || !/grass_block|dirt|sand|gravel|stone|water/.test(c.low) || W.trunkIn(x - 3, c.g, z - 3, x + 3, c.g + 3, z + 3)) continue;
    if (!W.dim.getEntities({ location: { x, y: c.g, z }, maxDistance: 8 }).length) strike(x, z);
  }
}

// ---------------------------------------------------------------- weather

/** Bedrock can only rain where it is warm, so in winter its own weather is kept clear and the snow is all ours. */
function sky() {
  const want = !state.wet || snowy() ? "Clear" : state.thunder ? "Thunder" : "Rain";
  expected = want;
  try {
    W.dim.setWeather(want, clamp(state.storm + 400, 400, 900000));
  } catch (e) {
    console.warn(`Living Seasons: could not set the weather: ${e}`);
  }
}

/** The sky changed by itself, somebody slept through a storm, or used /weather: go along with it. */
export function weatherChanged(to) {
  if (to === expected) return;
  const wet = to !== "Clear";
  if (!wet && snowy() && state.wet && expected === "Clear") return;
  setStorm(wet, wet && now.clock.freezing(66) && rnd(5) < 2, to === "Thunder");
  state.storm = 6000 + rnd(12000);
}

function weather() {
  const clock = now.clock, freezing = clock.freezing(66);
  if (state.blizzard && !freezing) state.blizzard = false;
  if (state.wet && tick % 100 === 0 && (expected === "Clear") !== snowy()) sky(); // the storm outlasted its season
  if (!world.gameRules.doWeatherCycle) return;
  const fresh = state.storm <= 0;
  if (state.wet && !state.asked && state.storm > 200 && Weather.parched(clock)) state.storm = 200;
  if (--state.storm > 0) return;
  const spell = Weather.next(clock, state.wet, fresh, config.blizzards, state.speed > 1 ? undefined : world.getAbsoluteTime());
  const severe = spell.thunder && config.severeStorms && Weather.severe();
  Object.assign(state, { asked: false, severe, wet: spell.wet, thunder: spell.thunder, blizzard: spell.blizzard, flurry: spell.flurry, storm: Math.max(200, Math.round(spell.length / Math.max(1, state.speed))) });
  state.tornado = severe ? brew() : -1;
  category = undefined;
  // The wind comes round with the weather.
  if (!windLocked) windTarget = state.wind + (Math.random() - 0.5) * 120;
  publish();
  sky();
}

function droughtLightning() {
  if (!config.wildfires || config.droughtLightningPerSummer <= 0 || now.storm || now.clock.drought() <= 0.25) return;
  // The dry spell lasts roughly 0.4 of a season.
  const chance = (config.droughtLightningPerSummer * perTick() * now.clock.drought()) / 0.5;
  for (const p of players()) {
    if (Math.random() >= chance) continue;
    const a = Math.random() * Math.PI * 2, r = 30 + Math.random() * 28;
    strike(Math.floor(p.location.x + Math.cos(a) * r), Math.floor(p.location.z + Math.sin(a) * r));
  }
}

export function strike(x, z) {
  const g = col(x, z).g;
  if (g !== NONE) W.dim.spawnEntity("minecraft:lightning_bolt", { x: x + 0.5, y: g, z: z + 0.5 });
}

// ---------------------------------------------------------------- the land around the players

export const players = () => world.getAllPlayers().filter((p) => p.isValid && p.dimension.id === "minecraft:overworld");
/** Extra places to keep going, for tests. */
export const watch = [];

/** Chunks that have seasons right now, and the total at which each was last up to date. */
let near = [], behind = [];
const seen = new Map(), unsaved = new Set();
const LATE = 0.05;
/** The ids of those chunks. */
export const awake = new Set();

function lastSeen(id) {
  if (!seen.has(id)) seen.set(id, world.getDynamicProperty("s" + id));
  return seen.get(id);
}

function saveSeen(all) {
  let n = 0;
  for (const id of unsaved) {
    unsaved.delete(id);
    world.setDynamicProperty("s" + id, seen.get(id));
    if (!all && ++n >= 20) return;
  }
}

/** Was this chunk last painted before an update that changed how the land looks? */
function outdated(id) {
  const last = lastSeen(id);
  return last !== undefined && last < state.since;
}

/** Never visited: act as if the last seasons had happened to it, so land first seen in winter is snowy. */
function firstTime() {
  const y = state.year;
  // A new world starts in a green spring: there was no winter before it began.
  return Math.max(0, state.total - (y >= 2 ? y - 2 : y < 1.2 ? y + 2 : y - 1.2));
}

function survey() {
  const at = [...players().map((p) => p.location), ...watch], found = new Map(), r = config.radius;
  for (const { x, z } of at) {
    const cx = Math.floor(x) >> 4, cz = Math.floor(z) >> 4;
    for (let dx = -r; dx <= r; dx++) for (let dz = -r; dz <= r; dz++) {
      const id = `${cx + dx},${cz + dz}`, d = Math.hypot(dx, dz);
      if (d <= r + 0.5 && !(found.get(id)?.d <= d)) found.set(id, { id, x: (cx + dx) << 4, z: (cz + dz) << 4, d });
    }
  }
  near = [];
  const late = new Map(behind.map((c) => [c.id, c]));
  behind = [];
  for (const c of found.values()) {
    // A chunk can be loaded before it can be read, so look at a column in it too.
    if (!W.dim.isChunkLoaded({ x: c.x, y: 64, z: c.z }) || W.col(c.x + 8, c.z + 8).g === W.NONE) continue;
    const old = late.get(c.id);
    if (old) {
      old.d = c.d;
      behind.push(old);
      continue;
    }
    const last = lastSeen(c.id) ?? firstTime();
    if (state.total - last > LATE || outdated(c.id)) {
      c.at = last;
      c.column = 0;
      c.storm = true;
      behind.push(c);
      continue;
    }
    if (!seen.get(c.id) || state.total - last > LATE / 5) upToDate(c.id);
    near.push(c);
  }
  behind.sort((a, b) => a.d - b.d);
  awake.clear();
  for (const c of near) awake.add(c.id);
  for (const c of behind) awake.add(c.id);
  Dunes.awake(near);
}

/** Has this chunk missed more than this much, in seasons? */
export const stale = (id, by) => state.total - (lastSeen(id) ?? firstTime()) > by || outdated(id);

export function upToDate(id) {
  seen.set(id, state.total);
  unsaved.add(id);
}

export const waiting = () => behind.length;
/** How many chunks have seasons at the moment. */
export const keeping = () => near.length + behind.length;

/** Land that nobody was near catches up, nearest first. If it missed a lot it is painted to look right straight away. */
function catchUp(until) {
  while (behind.length && Date.now() < until) {
    const c = behind[0], missed = state.total - c.at;
    c.quick ??= missed > 0.25 || outdated(c.id);
    if (c.quick) {
      if (!Far.paint(c, until)) return;
    } else {
      const boost = VISITS_PER_SEASON * missed;
      now.replay = true;
      try {
        for (let i = 0; i < 16; i++, c.column++) visit(now.clock, c.x + ((c.column * 7) & 15), c.z + (((c.column >> 4) * 5) & 15), boost, boost / 3, true);
      } finally {
        now.replay = false;
      }
      if (c.column < 256) continue;
    }
    behind.shift();
    upToDate(c.id);
    near.push(c);
  }
}

/** Time to fill the pantry, and then the word that it is too late. 0 = nothing to say, 1 = winter is close, 2 = winter, 3 = its last days. */
let stage;
function winterIsComing() {
  const y = state.year, was = stage;
  stage = y > 2 && now.clock.dormant(66) ? 2 : now.clock.dormant(66) ? 3 : y >= 2.6 && y < 2.88 ? 1 : 0;
  const harsh = config.winterSurvival > 0, over = was >= 2 && !stage && y < 1;
  if (was === undefined || stage === was || stage === 3 || (!stage && !(over && harsh))) return;
  if (over) return world.sendMessage("The ground has thawed. You made it through the winter!");
  const days = Math.max(1, Math.round(((2.88 - y) / 4) * config.daysPerYear));
  if (harsh) return world.sendMessage(stage === 2 ? "Winter is here. Nothing grows until spring. Stay near a fire or a heater, keep it fed, and dress warmly to go out."
    : `Winter is about ${days} days away. Bring in the harvest before the snow kills it. Gather food that keeps, firewood and warm armor: nothing grows, animals are scarce and the cold bites until spring.`);
  world.sendMessage(stage === 2 ? "Winter is here. The ground is frozen and nothing grows until spring." : `Winter is about ${days} days away. Bring in the harvest and stock up: nothing grows until spring, and snow kills crops left in the field.`);
}

function step() {
  try {
    advance();
  } catch (e) {
    console.warn(`Living Seasons: ${e} ${e.stack}`);
  }
}

function advance() {
  const began = Date.now(), gap = began - state.wall;
  tick++;
  state.wall = began;
  listen(gap);
  if (gap > AWAY_MS) away(gap);
  state.year = wrap(state.year + perTick());
  state.total += perTick();
  state.food += state.speed;
  if (!windLocked) {
    state.wind += clamp(windTarget - state.wind, -0.02, 0.02);
    if (state.wind < 0 || state.wind >= 360) {
      const whole = state.wind < 0 ? 360 : -360;
      state.wind += whole;
      windTarget += whole;
    }
  }
  weather();
  if (state.fog > 0) state.fog--;
  severeStorm();
  publish();
  winterIsComing();
  if (tick % 20 === 1) {
    const t = world.getTimeOfDay();
    now.day = t < 12500 || t > 23500;
    survey();
  }
  if (tick % 20 === 3) Far.plan();
  // All of it at the same moment: Minecraft writes everything again whenever any of it changes.
  if (tick % W.SAVE_EVERY === 0) save();
  if (tick % 5 === 0) W.saveSome(tick);
  if (tick % W.SAVE_EVERY < 200) saveSeen(false);
  const until = began + budget();
  Avalanche.tickAll(began + Math.max(budget(), 20));
  if (Water.running()) Water.flow(until);
  if (Leaves.leafWork()) Leaves.swapSome(250);
  if (state.speed <= 0) return;
  // Two thirds of the time goes to catching up while there is any to do.
  if (behind.length) catchUp(began + Math.max(budget() * 1.6, 12 * clamp(pace() * 2, 0.1, 1)));
  droughtLightning();
  // However busy the rest was, the season itself always gets its turn.
  live(Math.max(until, Date.now() + budget() / 2) + 3 * clamp(pace() * 2, 0.1, 1));
  Dunes.tick(Date.now() + budget() / 4);
  // The distance comes last, and gets more once the land close by is done.
  const t = Date.now(), spare = Math.max(LEAST, began + (allowance * config.msPerTick) / 8 - t);
  Far.tick(t + (behind.length ? Math.min(spare, config.msPerTick / 2) : spare));
}

/** Looks for snow left behind between the trees and the ground, and in summer for any at all. However slowly the seasons go, every column near a player has its turn within a few minutes. */
export function tidy(clock, x, z) {
  const { g, bare } = col(x, z);
  if (g === NONE) return;
  const climate = W.climate(x, g, z), l = clock.local(g), warm = !clock.freezing(g) && !(climate & 2);
  if (!(climate & 3)) return;
  Snow.leftover(x, z, warm && l >= 0.5 ? 8 : 0);
  // By summer whatever the sun missed is gone as well.
  if (warm && l >= 1) for (const y of bare < g ? [g, bare] : [g]) Snow.setDepth(x, y, z, 0);
}

/** The ordinary course of the season, on random columns near the players. */
function live(until) {
  if (!near.length) return;
  const clock = now.clock;
  tidying += (near.length * 256) / TIDY_TICKS;
  for (; tidying >= 1; tidying--) {
    if (Date.now() > until) {
      tidying = 0;
      break;
    }
    // The same column of every chunk, then the next one.
    if (!round.length) {
      round = near.slice();
      spot = (spot + 1) & 255;
    }
    const c = round.pop();
    tidy(clock, c.x + (spot & 15), c.z + (spot >> 4));
  }
  carry += near.length * 256 * VISITS_PER_SEASON * perTick();
  if (clock.freezing(320) || clock.flurry) snowCarry += near.length * Math.max(256 * VISITS_PER_SEASON * perTick(), (256 * WEATHER_VISITS_PER_DAY * state.speed) / 24000) / WEATHER_LUMP;
  const room = Math.max(4, (until - Date.now()) / cost);
  const most = Math.floor(snowCarry >= 1 ? room / 2 : room);
  const began = Date.now();
  let done = 0;
  // Hands back how much of it there was no time for, so nothing is lost on a slow device or a wide view: it comes later.
  const go = (wanted, season) => {
    const n = Math.max(1, Math.min(most, Math.floor(wanted))), boost = Math.max(1, wanted / n);
    for (let i = 0; i < n; i++) {
      const c = near[rnd(near.length)];
      visit(clock, c.x + rnd(16), c.z + rnd(16), season ? boost : 0, season ? 0 : boost * WEATHER_LUMP, now.storm);
      done++;
      if (Date.now() > until + 6 * clamp(pace() * 2, 0.1, 1)) return Math.max(0, wanted - (i + 1) * boost);
    }
    return Math.max(0, wanted - n * boost);
  };
  if (carry >= 1) carry = go(carry, true);
  if (snowCarry >= 1) snowCarry = go(snowCarry, false);
  if (done > 10) cost = clamp(cost * 0.95 + ((Date.now() - began) / done) * 0.05, 0.02, 2);
}

/** A snow shower whitens ground that is not frozen, but never a field. One layer, for a second could slide onto one. It is gone again within hours. */
function shower(clock, x, z, c, d, weather, storm) {
  if (storm && clock.flurry) {
    if (d < 1 && !/farmland|field/.test(c.low) && Math.random() < 0.05 * weather) Snow.snowfall(x, c.g, z, 1);
  } else if (!storm && d > 0 && d <= 2 && now.day && Math.random() < 0.08 * weather) Snow.setDepth(x, c.g, z, d - 1);
}

/** One column's share of the season. boost scales the slow work of the season, weather the snowfall and drifting. */
export function visit(clock, x, z, boost, weather, storm) {
  const c = col(x, z), g = c.g;
  if (g === NONE || g <= -64) return;
  const climate = W.climate(x, g, z);
  if (!(climate & 3)) return stray(x, c, boost, z);
  const d = Snow.depth(x, g, z), freezing = clock.freezing(g);
  // No grass goes green under the snow: what melts out of it in spring is bare earth, which greens up from there.
  if (freezing) bury(clock, x, z, c);
  // Neither does frozen ground: what melts off it is what was there before.
  if (d > 0) Frost.unfreeze(x, c.bare - 1, z);
  if (freezing || climate & 2) {
    if (storm && weather > 0) {
      // Higher ground catches more. Blizzards dump twice as much.
      const layers = some(0.055 * clock.snows() * (1 + clamp((g - 66) / 50, 0, 1.2)) * (clock.blizzard ? 2 : 1) * weather);
      if (layers > 0 && d < Snow.snowfallCap(c, x, z)) Snow.snowfall(x, g, z, layers);
    }
    if (d > 0 && weather > 0) {
      if (W.warm(x, z)) {
        if (Math.random() < 0.5 * weather) Snow.setDepth(x, g, z, Math.max(0, d - 2));
      } else {
        // As many gusts as the time since the last look makes, or the snow would win whenever time runs fast or the device is slow.
        for (let n = Math.min(20, some((clock.blizzard ? 0.35 : storm ? 0.15 : 0.05) * weather)); n > 0 && Snow.drift(clock, x, g, z, Snow.depth(x, g, z)); n--);
      }
    }
    if (boost <= 0) return;
    if (freezing) Ice.freeze(x, z, boost, (climate & 4) > 0);
    if (Water.level(x, c.bare, z) && Math.random() < 0.1 * boost) Water.dry(x, c.bare, z);
  } else {
    if (weather > 0) shower(clock, x, z, c, d, weather, storm);
    if (boost <= 0) return;
    if (d > 0) Water.melt(clock, x, g, z, d, boost);
    else Snow.restorePlants(x, z);
    // Snow that fell before the leaves came back lies in full shade under the canopy.
    if (c.bare < g) {
      const under = Snow.depth(x, c.bare, z);
      if (under > 0) Water.melt(clock, x, c.bare, z, under, boost);
    }
    if (clock.thaw(g) > 0.1) Ice.thaw(x, z, 0.05 * boost);
    if (clock.evaporating()) Water.evaporate(x, z, boost);
  }
  // Everything else here goes by the ground as it was.
  if (Glacier.visit(clock, x, z, some(0.15 * boost), climate)) return;
  // It takes a look at the whole column, so only now and then.
  const often = Math.min(1, 0.05 * boost);
  if (Math.random() < often) Snow.leftover(x, z, freezing || climate & 2 ? 0 : some((0.3 * clock.thaw(g) * boost) / often));
  if (g !== c.bare) Leaves.canopy(clock, x, z, boost);
  if (clock.leavesRegrow(g)) Leaves.regrow(clock, x, z, boost);
  if (d > 0) return;
  const bare = col(x, z).bare, on = tuft(clock, x, bare, z);
  if (on === PILE) {
    const y = clock.local(g);
    // A full block of leaves turns the game's own grass to dirt for good. Ours outlives it.
    if (y > 2) yellow(clock, x, bare, z, c.low);
    if (y > 2 && y < 3 && Math.random() < 0.1 * boost) Leaves.sweep(clock, x, bare, z);
    else if (y < 2 && Math.random() < 0.05 * boost) Leaves.rot(x, bare, z);
  } else if (!Frost.freeze(clock, x, bare, z, c.low, on) && on === AIR) yellow(clock, x, bare, z, col(x, z).low);
  Regrow.grow(clock, x, z, boost);
}

/** Snow that slid or blew into land without seasons lies on warm ground, and melts there whatever the time of year. */
function stray(x, c, boost, z) {
  if (boost <= 0) return;
  for (const y of c.bare < c.g ? [c.g, c.bare] : [c.g]) {
    if (typeAt(x, y, z) !== SNOW) continue;
    const d = Snow.depth(x, y, z);
    Snow.setDepth(x, y, z, Math.max(0, d - some(0.45 * boost)));
  }
}

/** The grass under the snow and the fallen leaves, or about to go under snow, is dead. */
export function bury(clock, x, z, c) {
  if (c.low !== GRASS && c.low !== DRY) return;
  const on = typeAt(x, c.bare, z);
  if (on === AIR || on === PILE || W.isSnow(on)) yellow(clock, x, c.bare, z, c.low);
}

/** Tufts of grass die back with the ground they stand on, and come up again in spring. Returns what is left standing. */
export function tuft(clock, x, bare, z) {
  const on = typeAt(x, bare, z);
  if (!W.isTuft(on) || clock.local(bare) < 2 || !clock.dead(x, bare, z)) return on;
  Snow.cover(block(x, bare, z));
  if (typeAt(x, bare, z) !== AIR) W.clear(x, bare, z);
  return typeAt(x, bare, z);
}

/** Bare grass turns to straw in a drought, fades to olive in fall, dies back to earth before winter, and greens up again in spring. */
export function yellow(clock, x, bare, z, low) {
  if (low !== GRASS && low !== DRY) return;
  // Under a new spring green grass stays green: only what faded or died has to recover.
  const old = clock.local(bare) >= 2 || low === DRY, dead = old && clock.dead(x, bare, z);
  const dry = !dead && clock.drought() > noise(x >> 1, 9, z >> 1) * 0.55 + noise(x, 11, z) * 0.35 + 0.05;
  const faded = !dead && !dry && old && clock.leafTurn(bare) > noise(x >> 1, 13, z >> 1) * 0.5 + noise(x, 15, z) * 0.35 + 0.05;
  if (!dead && !dry && !faded) {
    if (low === GRASS) return;
    W.put(x, bare - 1, z, perm(GRASS));
  } else {
    const look = dead ? 2 : dry ? 0 : 1;
    if (low === DRY && block(x, bare - 1, z)?.permutation.getState("ls:faded") === look) return;
    W.put(x, bare - 1, z, perm(DRY, { "ls:faded": look }));
  }
  W.forget(x, z);
}

export function status(player) {
  const c = now.clock, { x, y, z } = player.location, bx = Math.floor(x), bz = Math.floor(z);
  const compass = ["east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"];
  const sky = c.blizzard ? "blizzard" : !now.storm ? (now.fog > 0.3 ? "foggy" : "clear") : c.flurry || c.freezing(66) ? "snowing" : state.severe ? "severe thunderstorm" : state.thunder ? "thunderstorm" : "raining";
  return `${today()}. Weather: ${sky}. Wind blowing ${compass[Math.round(state.wind / 45) % 8]}. Snow here: ${Snow.depthAt(bx, bz)} layers.` + (Tornado.current() ? ` ${Tornado.name()} ${Tornado.where(player.location, compass)}.` : "") + (behind.length ? ` ${behind.length} chunks are still catching up.` : "") + (Far.waiting() ? " The land in the distance is still changing." : "");
}
