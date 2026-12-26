/** Couches, tables, benches, bathtubs and televisions that stand next to each other become one. */
const FACING = "minecraft:cardinal_direction";
const SIDES = { north: [0, -1], east: [1, 0], south: [0, 1], west: [-1, 0] };
const AROUND = Object.keys(SIDES);
const ARM = 0, OPEN = 1, BACK = 2;
const isCouch = (b) => /^lf:.*_couch$/.test(b?.typeId ?? ""), isTable = (b) => /^lf:.*_table$/.test(b?.typeId ?? "");
const isRow = (b) => /^lf:(.*_bench|bathtub|tv)$/.test(b?.typeId ?? "");
const turn = (side, by) => AROUND[(AROUND.indexOf(side) + by + 4) % 4];
const facing = (b) => b.permutation.getState(FACING);

function next(block, side) {
  const [x, z] = SIDES[side];
  try {
    return block.offset({ x, y: 0, z });
  } catch (e) {
    return undefined;
  }
}

/** What a couch ends in at each side. Left and right are those of somebody sitting on it. */
function couch(block) {
  const f = facing(block), left = turn(f, -1), right = turn(f, 1);
  // A couch right in front that faces sideways makes this one the corner. It has its back on the outside.
  const front = next(block, f), turned = isCouch(front) ? facing(front) : undefined;
  const goesOn = (side) => {
    const n = next(block, side);
    return isCouch(n) && (facing(n) === f || facing(n) === turn(side, 2));
  };
  return {
    "lf:left": turned === right ? BACK : goesOn(left) ? OPEN : ARM,
    "lf:right": turned === left ? BACK : goesOn(right) ? OPEN : ARM,
  };
}

const same = (block, n) => n?.typeId === block.typeId && facing(n) === facing(block);

/** All the others in a row with this one. */
export function row(block) {
  const all = [];
  for (const side of [turn(facing(block), -1), turn(facing(block), 1)])
    for (let n = next(block, side), i = 0; i < 64 && same(block, n); n = next(n, side), i++) all.push(n);
  return all;
}

function shape(block) {
  let states;
  if (isCouch(block)) states = couch(block);
  else if (isTable(block)) states = Object.fromEntries(AROUND.map((s) => [`lf:${s}`, next(block, s)?.typeId === block.typeId]));
  else if (isRow(block)) states = { "lf:left": same(block, next(block, turn(facing(block), -1))), "lf:right": same(block, next(block, turn(facing(block), 1))) };
  else return;
  let perm = block.permutation, changed = false;
  for (const [k, v] of Object.entries(states)) if (perm.getState(k) !== v) {
    perm = perm.withState(k, v);
    changed = true;
  }
  if (changed) block.setPermutation(perm);
}

function around(block) {
  for (const s of AROUND) {
    const n = next(block, s);
    if (n) shape(n);
  }
}

export function register(registry) {
  registry.registerCustomComponent("lf:joins", {
    onPlace({ block }) {
      shape(block);
      // A television next to one that is on comes on, too.
      if (block.typeId === "lf:tv" && row(block).some((b) => b.permutation.getState("lf:lit"))) block.setPermutation(block.permutation.withState("lf:lit", true));
      around(block);
    },
    onBreak({ block }) {
      around(block);
    },
  });
}
