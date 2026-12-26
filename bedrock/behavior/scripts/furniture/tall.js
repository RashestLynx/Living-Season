/** Floor lamps are two blocks tall. */
const LAMP = "lf:floor_lamp", TOP = "lf:top";

export const up = (block, dy) => {
  try {
    return block.offset({ x: 0, y: dy, z: 0 });
  } catch (e) {
    return undefined;
  }
};
/** The other half of a lamp, seen from where one half is or was. */
export function other(block) {
  const above = up(block, 1), below = up(block, -1);
  if (above?.typeId === LAMP && above.permutation.getState(TOP)) return above;
  return below?.typeId === LAMP && !below.permutation.getState(TOP) ? below : undefined;
}

export function register(registry) {
  registry.registerCustomComponent("lf:tall", {
    beforeOnPlayerPlace(e) {
      const above = up(e.block, 1);
      if (!above?.isAir && above?.typeId !== "lf:glow") e.cancel = true;
    },
    onPlace({ block }) {
      if (!block.permutation.getState(TOP)) up(block, 1)?.setPermutation(block.permutation.withState(TOP, true));
    },
    onBreak({ block }) {
      other(block)?.setType("minecraft:air");
    },
  });
}
