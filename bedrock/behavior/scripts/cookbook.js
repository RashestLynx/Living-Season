import { ActionFormData } from "@minecraft/server-ui";
import { HOW, PAGES } from "./furniture/meals.js";

/** The cookbook: a list of all dishes, and a page for each. */
export function read(player) {
  const f = new ActionFormData().title("Cookbook").body(HOW);
  for (const [name, picture, needs] of PAGES) f.button(`${name}\n\u00a78${needs}`, picture);
  f.show(player).catch(() => {});
}
