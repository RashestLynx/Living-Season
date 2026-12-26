import { BlockPermutation } from "@minecraft/server";

/**
 * Light nobody sees or touches. No block shines brighter than 15, which does not reach the corners of a big room, so a
 * lit chandelier puts some of these around it, never past a wall. Each knows where its chandelier is and goes when that
 * does not want it any more. Building into one just replaces it. The Java edition's GlowBlock does the same.
 */
const GLOW = "lf:glow", STRAIGHT = 8, DIAGONAL = 6, DOWN = 8, NEAREST = 2;
const WAYS = [[0, -1], [1, -1], [1, 0], [1, 1], [0, 1], [-1, 1], [-1, 0], [-1, -1]];
const CHANDELIER = /^lf:.*_chandelier$/, THIN = /^(lf:(glow|lamp|.*_chandelier)|minecraft:(light_block.*|.*torch|.*carpet))$/;

class NotLoaded extends Error {}

/** The block here if light passes it, or nothing. */
function open(dimension, p) {
  const { min, max } = dimension.heightRange;
  if (p.y < min || p.y >= max) return;
  const b = dimension.getBlock(p);
  if (!b) throw new NotLoaded();
  return b.isAir || THIN.test(b.typeId) ? b : undefined;
}

/** Where a chandelier here wants its lights, or nothing while part of the room is not loaded. */
function spots(dimension, { x, y, z }) {
  const all = [];
  const ring = (drop) => WAYS.forEach(([dx, dz], way) => {
    const at = (i, j) => open(dimension, { x: x + dx * i, y: y - drop, z: z + dz * j }), slant = dx && dz;
    let best;
    for (let far = 1; far <= (slant ? DIAGONAL : STRAIGHT); far++) {
      // Not through the crack where two walls meet.
      if (slant && !(at(far, far - 1) && at(far - 1, far))) break;
      const b = at(far, far);
      if (!b) break;
      if (far >= NEAREST && (b.isAir || b.typeId === GLOW)) best = { block: b, way, far, drop };
    }
    if (best) all.push(best);
  });
  try {
    ring(0);
    // A second ring at the height of people's heads, unless the ceiling is very low.
    let room = 0;
    while (room <= DOWN && open(dimension, { x, y: y - room - 1, z })) room++;
    if (room >= 3) ring(room - 1);
    return all;
  } catch (e) {
    if (!(e instanceof NotLoaded)) throw e;
  }
}

const is = (permutation, s) => permutation.type.id === GLOW && ["way", "far", "drop"].every((k) => permutation.getState("lf:" + k) === s[k]);

export function spread(block) {
  for (const { block: b, way, far, drop } of spots(block.dimension, block) ?? [])
    if (b.isAir) b.setPermutation(BlockPermutation.resolve(GLOW, { "lf:way": way, "lf:far": far, "lf:drop": drop }));
}

/** Those this misses go by themselves, a little later. */
export function clear(block) {
  for (const s of spots(block.dimension, block) ?? []) if (is(s.block.permutation, s)) s.block.setType("minecraft:air");
}

const lit = (block) => CHANDELIER.test(block.typeId) && block.permutation.getState("lf:lit");

export function register(registry) {
  const look = ({ block }) => lit(block) && spread(block);
  registry.registerCustomComponent("lf:lights_room", { onPlace: look, onTick: look, onBreak: ({ block }) => lit(block) || clear(block) });
  registry.registerCustomComponent("lf:glow", {
    onTick({ block, dimension }) {
      const { x, y, z, permutation } = block, [way, far, drop] = ["way", "far", "drop"].map((k) => permutation.getState("lf:" + k));
      const p = { x: x - WAYS[way][0] * far, y: y + drop, z: z - WAYS[way][1] * far };
      if (p.y >= dimension.heightRange.max) return block.setType("minecraft:air");
      const lamp = dimension.getBlock(p);
      if (!lamp) return;
      const wanted = lit(lamp) ? spots(dimension, lamp) : [];
      if (wanted && !wanted.some((s) => s.block.x === x && s.block.y === y && s.block.z === z && is(permutation, s))) block.setType("minecraft:air");
    },
  });
}
