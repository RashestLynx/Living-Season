import { clamp, noise } from "./clock.js";

/** What the sky does in each season. Every spell is rolled at random, from dice that suit the time of year. */
const DAY = 24000;
/** Shortest and longest wet spell, shortest and longest gap after it (in days), and how often a storm has thunder. */
const CLIMATE = {
  spring: [0.12, 0.4, 0.25, 1.1, 0.12],
  summer: [0.08, 0.25, 0.9, 3, 0.6],
  drought: [0, 0, 0.5, 1, 0],
  fall: [0.25, 0.9, 0.35, 1.3, 0.08],
  winter: [0.25, 0.75, 0.5, 2, 0],
};

export function kind(clock) {
  if (clock.freezing(66)) return "winter";
  if (clock.drought() > 0.25) return "drought";
  return clock.year < 1 ? "spring" : clock.year < 2 ? "summer" : "fall";
}

/** What comes after the weather there is now. With fresh set there is no "now": the season was jumped to. */
export function next(clock, wetNow, fresh, blizzards) {
  const k = kind(clock), [wetMin, wetMax, dryMin, dryMax, thunder] = CLIMATE[k];
  const share = (wetMin + wetMax) / (wetMin + wetMax + dryMin + dryMax);
  const wet = k !== "drought" && (fresh ? Math.random() < share : !wetNow);
  const lo = wet ? wetMin : dryMin, hi = wet ? wetMax : dryMax;
  return { wet, thunder: wet && Math.random() < thunder, blizzard: wet && k === "winter" && blizzards && Math.random() < 0.4, length: Math.round((lo + Math.random() * (hi - lo)) * DAY) };
}

/** Every other thunderstorm is a severe one. */
export const severe = () => Math.random() < 0.5;

/** How many mornings out of ten are foggy: most in fall and spring, none when it is too dry or too cold. */
const FOGGY = { spring: 0.3, summer: 0.1, drought: 0, fall: 0.4, winter: 0 };

/** Which morning this is, or which one comes next, given the ticks since the world began. A new one starts before dawn. */
export const morning = (time) => Math.floor((time + 4000) / 24000);

/** Is it a foggy one? The same answer however often it is asked, so nothing has to be remembered. */
export const foggy = (clock, morning, seed) => noise(morning, 31, seed) < FOGGY[kind(clock)];

/** How thick fog is at this time of day, 0 to 1: it gathers before dawn and the sun has burned it off by the middle of the morning. */
export function fogAt(time) {
  const t = (((time + 4000) % 24000) + 24000) % 24000;
  return clamp((t - 1500) / 2000, 0, 1) * (1 - clamp((t - 5000) / 3000, 0, 1));
}

function wave(t) {
  const i = Math.floor(t), f = t - i, s = f * f * (3 - 2 * f);
  return noise(i, 13, i * 7) * (1 - s) + noise(i + 1, 13, i * 7 + 7) * s;
}

/** How hard it blows, 0 to 1: windiest in fall, stillest in summer, stronger in bad weather, and never steady. */
export function wind(clock, time, storm) {
  const y = clock.year;
  const season = 0.42 + 0.18 * Math.sin((y - 1.5) * Math.PI - Math.PI / 2) * (y > 1 && y < 3 ? 1 : 0.3);
  return clamp(season * (0.35 + 1.1 * wave(time / 5000)) + (storm ? (clock.blizzard ? 0.6 : clock.severe ? 0.5 : 0.2) : 0) + (wave(time / 90) - 0.5) * 0.35, 0, 1);
}
