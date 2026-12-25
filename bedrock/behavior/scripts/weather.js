import { clamp, noise } from "./clock.js";

/** What the sky does in each month. Every spell is rolled at random, from dice that suit the time of year. */
const DAY = 24000;
/** Shortest and longest wet spell, shortest and longest gap after it (in days), how often a storm has thunder, how often it is a blizzard, and how often it is a snow shower while it does not freeze. */
const CLIMATE = [
  [0.12, 0.4, 0.3, 1.2, 0.03, 0, 0.4], // March: rain, and snow showers between mild days
  [0.3, 0.9, 0.2, 0.7, 0.15, 0, 0], // April: the wettest month
  [0.1, 0.35, 0.6, 1.8, 0.2, 0, 0],
  [0.08, 0.25, 1, 3, 0.5, 0, 0],
  [0.12, 0.35, 0.2, 1.2, 0.85, 0, 0], // July: storms in the afternoon
  [0, 0, 0.5, 1, 0, 0, 0], // August: not a drop
  [0.15, 0.45, 1, 2.6, 0.12, 0, 0],
  [0.2, 0.6, 0.5, 1.6, 0.06, 0, 0],
  [0.25, 0.9, 0.35, 1.3, 0.02, 0.1, 0.5], // November: rain, then flurries
  [0.3, 1, 0.4, 1.4, 0, 0.15, 0], // December: steady snow
  [0.4, 1.1, 0.3, 1, 0, 0.5, 0], // January: the worst of it
  [0.2, 0.6, 0.8, 2.4, 0, 0.35, 0], // February: fewer storms, some of them late blizzards
];
const JULY = 4, AUGUST = 5;

/** True while nothing at all falls from the sky: August and the first days of September. */
export const parched = (clock) => clock.month() === AUGUST || (clock.year >= 2 && clock.year < 2.05);

const climate = (clock) => CLIMATE[parched(clock) ? AUGUST : clock.month()];

/** Is it a time of year for snow showers on ground that is not frozen? */
export const showery = (clock) => climate(clock)[6] > 0;

/**
 * What comes after the weather there is now. With fresh set there is no "now": the season was jumped to.
 * With the time of day given, dry spells in July last until some afternoon.
 */
export function next(clock, wetNow, fresh, blizzards, time) {
  const [wetMin, wetMax, dryMin, dryMax, thunder, blizzard, shower] = climate(clock), cold = clock.freezing(66);
  const share = (wetMin + wetMax) / (wetMin + wetMax + dryMin + dryMax);
  const wet = wetMax > 0 && (fresh ? Math.random() < share : !wetNow);
  const lo = wet ? wetMin : dryMin, hi = wet ? wetMax : dryMax;
  let length = Math.round((lo + Math.random() * (hi - lo)) * DAY);
  if (!wet && time !== undefined && clock.month() === JULY) length += (((6500 + Math.floor(Math.random() * 3500) - time - length) % DAY) + DAY) % DAY;
  const flurry = wet && !cold && Math.random() < shower;
  return { wet, flurry, thunder: wet && !cold && !flurry && Math.random() < thunder, blizzard: wet && cold && blizzards && Math.random() < blizzard, length };
}

/** Every other thunderstorm is a severe one. */
export const severe = () => Math.random() < 0.5;

/** How many mornings are foggy, by month: most in early fall, none when it is too dry or too cold. */
const FOGGY = [0.2, 0.3, 0.25, 0.1, 0.08, 0, 0.5, 0.4, 0.3, 0, 0, 0];

/** Which morning this is, or which one comes next, given the ticks since the world began. A new one starts before dawn. */
export const morning = (time) => Math.floor((time + 4000) / 24000);

/** Is it a foggy one? The same answer however often it is asked, so nothing has to be remembered. */
export const foggy = (clock, morning, seed) => noise(morning, 31, seed) < (parched(clock) || clock.freezing(66) ? 0 : FOGGY[clock.month()]);

/** How thick fog is at this time of day, 0 to 1: it gathers before dawn and the sun has burned it off by the middle of the morning. */
export function fogAt(time) {
  const t = (((time + 4000) % 24000) + 24000) % 24000;
  return clamp((t - 1500) / 2000, 0, 1) * (1 - clamp((t - 5000) / 3000, 0, 1));
}

/** How many nights leave a light frost: many in March, the last ones early in May, the first ones in October. In winter the ground is frozen anyway. */
export function frostChance(clock) {
  const y = clock.year;
  return y < 0.75 ? 0.6 - 0.6 * y : y > 2.33 && y < 2.9 ? 0.35 + 0.8 * (y - 2.33) : 0;
}

export const frostyNight = (clock, morning, seed) => noise(morning, 37, seed) < frostChance(clock);

/** How white the grass is at this time of day, 0 to 1: it comes late at night, and the sun has melted it well before noon. */
export function rimeAt(time) {
  const t = (((time + 4000) % 24000) + 24000) % 24000;
  return clamp((t - 1000) / 3000, 0, 1) * (1 - clamp((t - 5500) / 3000, 0, 1));
}

const hump = (y, at, wide) => Math.max(0, 1 - ((y - at) / wide) ** 2);

function wave(t) {
  const i = Math.floor(t), f = t - i, s = f * f * (3 - 2 * f);
  return noise(i, 13, i * 7) * (1 - s) + noise(i + 1, 13, i * 7 + 7) * s;
}

/** How hard it blows, 0 to 1: windiest in November, stillest in August, stronger in bad weather, and never steady. */
export function wind(clock, time, storm) {
  const y = clock.year;
  const season = 0.4 + 0.22 * hump(y, 2.8, 0.7) + 0.06 * hump(y, 0.1, 0.6) - 0.16 * hump(y, 1.7, 0.8);
  return clamp(season * (0.35 + 1.1 * wave(time / 5000)) + (storm ? (clock.blizzard ? 0.6 : clock.severe ? 0.5 : 0.2) : 0) + (wave(time / 90) - 0.5) * 0.35, 0, 1);
}
