import { ActionFormData } from "@minecraft/server-ui";
import { HOW, PAGES } from "./furniture/meals.js";

/** The cookbook: a list of all dishes. A click on one opens its own page. */
export function read(player) {
  const f = new ActionFormData().title("Cookbook").body(HOW);
  for (const [name, picture, needs] of PAGES) f.button(`${name}\n${needs}`, picture);
  f.show(player).then((r) => { if (r.selection !== undefined) page(player, PAGES[r.selection]); }).catch(() => {});
}

/** One dish, with all it needs: a long list doesn't fit on a button. */
function page(player, [name, picture, needs]) {
  new ActionFormData().title(name).body(`Put into a stove, with fuel:\n\n- ${needs.split(", ").join("\n- ")}\n`)
    .button("Back to the list", picture).show(player).then((r) => { if (r.selection === 0) read(player); }).catch(() => {});
}
