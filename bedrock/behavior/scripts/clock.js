/**
 * What time of year it is. year runs 0..4: 0 = spring, 1 = summer, 2 = fall, 3 = winter.
 * Higher blocks are colder, so fall reaches them first and spring reaches them last.
 */
const COLDEST = 3.5, WARMEST = 1.5, MAX_SHIFT = 0.5;
export const SEASONS = ["Spring", "Summer", "Fall", "Winter"];
/** One for every month. */
export const STAGES = ["Early Spring", "Mid-Spring", "Late Spring", "Early Summer", "Midsummer", "Late Summer", "Early Fall", "Mid-Fall", "Late Fall", "Early Winter", "Midwinter", "Late Winter"];
const MONTHS = ["March", "April", "May", "June", "July", "August", "September", "October", "November", "December", "January", "February"];
const DAYS = [31, 30, 31, 30, 31, 31, 30, 31, 30, 31, 31, 28];
/** How heavily it snows in each of them: lightly in the snow showers of March and November, most of all in January. */
const SNOWS = [0.6, 1, 1, 1, 1, 1, 1, 1, 0.6, 0.8, 1.4, 1];

export const wrap = (y) => ((y % 4) + 4) % 4;
export const clamp = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);
const ramp = (x, from, to) => clamp((x - from) / (to - from), 0, 1);

export class Clock {
  constructor(year, windX = 1, windZ = 0, blizzard = false, severe = false, flurry = false, rime = 0) {
    this.year = wrap(year);
    this.windX = windX;
    this.windZ = windZ;
    this.blizzard = blizzard;
    this.severe = severe;
    /** It is snowing although it does not freeze: a snow shower in early spring or late fall. */
    this.flurry = flurry;
    /** How white the grass is after a frosty night, 0 to 1. */
    this.rime = rime;
  }

  /** Month, 0 is March, and the day of it, 0 is the first. */
  calendar() {
    let day = Math.min(364, Math.floor((this.year / 4) * 365)), m = 0;
    while (day >= DAYS[m]) day -= DAYS[m++];
    return [m, day];
  }

  month() {
    return this.calendar()[0];
  }

  /** Calendar date, with spring starting on 1 March. */
  date() {
    const [m, day] = this.calendar();
    return `${day + 1} ${MONTHS[m]}`;
  }

  stage() {
    return STAGES[this.month()];
  }

  snows() {
    return SNOWS[this.month()];
  }

  season() {
    return SEASONS[Math.floor(this.year)];
  }

  /** The time of year as felt at height y. */
  local(y) {
    const shift = clamp((y - 66) / 110, 0, 1) * MAX_SHIFT, yr = this.year;
    if (yr >= WARMEST && yr <= COLDEST) return Math.min(yr + shift, COLDEST);
    return wrap(COLDEST + Math.max(0, wrap(yr - COLDEST) - shift));
  }

  /**
   * The time of year as the trees feel it. Fall takes a good while to come down even a modest hill, so the leaves run
   * further ahead with height than the cold does. The rest of the year is the same as local().
   */
  leafYear(y) {
    const yr = this.year;
    if (yr < WARMEST || yr > COLDEST) return this.local(y);
    return Math.min(yr + clamp((y - 66) / 64, 0, 1) * MAX_SHIFT, COLDEST);
  }

  /** 0 = green, 1 = fully turned. */
  leafTurn(y) {
    const l = this.leafYear(y);
    // Green again by the time the new leaves come out.
    return l < 0.5 ? 1 - ramp(l, 0.05, 0.2) : ramp(l, 2.25, 2.5);
  }

  /** 0 = alive, 1 = all the grass has died back to bare earth. It goes late in fall and comes back with spring. */
  wither(y) {
    const l = this.local(y);
    return l < 1 ? 1 - ramp(l, 0.04, 0.2) : ramp(l, 2.55, 2.85);
  }

  /** Has the grass in this very spot died? It goes in patches. */
  dead(x, y, z) {
    return this.wither(y) > noise(x >> 1, 17, z >> 1) * 0.5 + noise(x, 19, z) * 0.35 + 0.05;
  }

  /** Chance weight for a leaf to let go. */
  leafDrop(y) {
    const l = this.leafYear(y);
    return l > 2.45 ? ramp(l, 2.45, 3.05) : 0;
  }

  leavesRegrow(y) {
    const l = this.local(y);
    return l > 0.2 && l < 2.0;
  }

  /** Precipitation falls as snow and water freezes. */
  freezing(y) {
    const l = this.local(y);
    return l >= 2.88;
  }

  /** Is the ground frozen at this height? The edge is a clean line that comes down from the peaks in winter and goes back up in spring, all gone by a tenth of it. */
  frosty(y) {
    return this.year < 1 ? this.year < 0.02 + 0.06 * Math.min(1, Math.max(0, (y - 66) / 110)) : this.local(y) >= 2.9;
  }

  /** 0 = no thaw. Melting is under way from the first day of spring, and at its height a third of the way in. */
  thaw(y) {
    if (this.freezing(y)) return 0;
    const l = this.local(y);
    return l < 2 ? 0.15 + 0.85 * ramp(l, 0, 0.35) : 0.15;
  }

  /** Late in spring it is warm enough for shaded snow to go quickly too. */
  shadeThaws(y) {
    const l = this.local(y);
    return l > 0.75 && l < 2.4;
  }

  dormant(y) {
    const l = this.local(y);
    return l >= 2.88 || l < 0.12;
  }

  /** 0..1 how yellow and flammable the grass is: a little from early July on, between the storms, most in August, and over by the middle of September. */
  drought() {
    const yr = this.year;
    return yr > 1 && yr < 2.2 ? Math.max(0.4 * ramp(yr, 1.34, 1.42), ramp(yr, 1.6, 1.75)) * (1 - ramp(yr, 2, 2.2)) : 0;
  }

  evaporating() {
    return this.year >= 1.0 && this.year < 2.3;
  }

  /** Height of the noon sun in radians: low in winter, high in summer. The sun leans south. */
  noonSun() {
    return ((52 - 24 * Math.cos(((this.year - WARMEST) * Math.PI) / 2 + Math.PI)) * Math.PI) / 180;
  }
}

/** When a part of the year starts. Months are not all equally long. */
export function stageStart(i, share = 0) {
  let day = 0;
  for (let m = 0; m < i; m++) day += DAYS[m];
  return ((day + DAYS[i] * share + 0.01) / 365) * 4;
}

/** Cheap repeatable noise, so colours look patchy rather than uniform. */
export function noise(x, y, z) {
  let h = Math.imul(x, 3129871) ^ Math.imul(z, 116129781) ^ Math.imul(y, 42317861);
  h = Math.imul(h ^ (h >>> 15), 0x2c1b3c6d);
  h = Math.imul(h ^ (h >>> 12), 0x297a2d39);
  return ((h ^ (h >>> 15)) & 0xffff) / 65536;
}

/** The one shared state every part of the mod reads. */
export const now = {
  clock: new Clock(0.7),
  /** It is raining, or snowing in winter. */
  storm: false,
  /** How thick the fog is, 0 to 1. */
  fog: 0,
  /** Seasons elapsed since the world began. Never goes back. */
  total: 0,
  /** Ticks played, for food to go bad by. Time away does not count, or every pantry would be ruined overnight. */
  food: 0,
  /** Missed time is being replayed: no particles, no wrecked roofs. */
  replay: false,
  /** Meltwater from this long ago has drained away. */
  longAgo: false,
  /** The sun is up. */
  day: true,
  /** Time runs too fast for day and night to matter. */
  fast: false,
};
