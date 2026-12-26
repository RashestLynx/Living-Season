import { world } from "@minecraft/server";

/** Settings, saved with the world. Change them in the game with /seasons. */
export const DEFAULTS = {
  /** Minecraft days in a year. A Minecraft day is 20 real minutes, so 365 is about 5 real days. */
  daysPerYear: 365,
  /** Keep the calendar moving on the real clock while nobody is playing. */
  timePassesWhileAway: true,
  leavesFall: true,
  roofsCollapse: true,
  avalanches: true,
  blizzards: true,
  floods: true,
  /** Ice that gathers in high valleys, advances in winter and retreats in summer. */
  glaciers: true,
  /** Sand that the wind heaps up in deserts and moves along. */
  dunes: true,
  wildfires: true,
  /** Half of all thunderstorms: strong wind and lightning all around. */
  severeStorms: true,
  /** Four in ten severe storms bring one, far away. */
  tornadoes: true,
  /** Fog that gathers before dawn in low land and over water, mostly in spring and fall. */
  foggyMornings: true,
  /** Everybody who walks through snow leaves a trail. */
  footprints: true,
  /** Food goes bad with the time played. */
  foodSpoils: true,
  /** How hard winter is on people: 0 off, 1 easy, 2 normal, 3 hard. */
  winterSurvival: 2,
  /** Average number of dry-lightning strikes near each player during a summer drought. */
  droughtLightningPerSummer: 1.5,
  /** Fraction of melted layers that runs off as water instead of soaking into the ground. */
  meltwaterRunoff: 0.3,
  /**
   * How many chunks around each player have seasons, and how many milliseconds a tick they may use. Land further out than
   * the world's own simulation distance is asleep, so nothing can happen there however high this is.
   */
  radius: 4,
  /** How many chunks away the land still gets the look of the season: snow, bare trees, faded grass. 0 turns it off. */
  view: 40,
  msPerTick: 8,
};
/** Where a brand new world starts: early May. By then the highest hills are green too, and winter is far off. */
export const START_YEAR = 0.7;

export const config = { ...DEFAULTS };

export const FARTHEST = 12;
export const reach = (chunks) => Math.min(FARTHEST, Math.max(1, Math.round(chunks) || DEFAULTS.radius));

export const FARTHEST_VIEW = 64;
export const sight = (chunks) => Math.min(FARTHEST_VIEW, Math.max(0, Number.isFinite(chunks) ? Math.round(chunks) : DEFAULTS.view));

export const toughness = (n) => Math.min(3, Math.max(0, Number.isFinite(n) ? Math.round(n) : DEFAULTS.winterSurvival));

export function loadConfig() {
  try {
    Object.assign(config, JSON.parse(world.getDynamicProperty("config") ?? "{}"));
  } catch (e) {
    console.warn("Living Seasons: could not read the settings, using defaults");
  }
  config.radius = reach(config.radius);
  config.view = sight(config.view);
  config.winterSurvival = toughness(config.winterSurvival);
}

export function saveConfig() {
  world.setDynamicProperty("config", JSON.stringify(config));
}
