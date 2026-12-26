import { spread, clear } from "./glow.js";
import { other } from "./tall.js";
import { row } from "./joins.js";

/** Lamps and chandeliers: a click turns them on or off. */
export function register(registry) {
  registry.registerCustomComponent("lf:switch", {
    onPlayerInteract({ block, dimension }) {
      const on = !block.permutation.getState("lf:lit"), { x, y, z } = block;
      block.setPermutation(block.permutation.withState("lf:lit", on));
      // Both halves of a floor lamp, and all of a wide television.
      const rest = block.typeId === "lf:floor_lamp" ? [other(block)] : block.typeId === "lf:tv" ? row(block) : [];
      for (const b of rest) b?.setPermutation(b.permutation.withState("lf:lit", on));
      if (/_chandelier$/.test(block.typeId)) (on ? spread : clear)(block);
      dimension.playSound("random.click", { x: x + 0.5, y: y + 0.5, z: z + 0.5 }, { volume: 0.4, pitch: on ? 0.6 : 0.5 });
    },
  });
}

/** A chandelier falls when somebody takes the block it hangs from. */
export function ceilingGone({ x, y, z, dimension }) {
  if (y <= dimension.heightRange.min) return;
  if (/^lf:.*_chandelier$/.test(dimension.getBlock({ x, y: y - 1, z })?.typeId ?? "")) dimension.runCommand(`setblock ${x} ${y - 1} ${z} air destroy`);
}
