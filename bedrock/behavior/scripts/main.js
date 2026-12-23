import { world, system } from "@minecraft/server";
import * as W from "./world.js";
import * as Engine from "./engine.js";
import * as Avalanche from "./avalanche.js";
import * as Fire from "./fire.js";
import * as Ice from "./ice.js";
import * as Leaves from "./leaves.js";
import { tickWarmth, sweepLights } from "./warmth.js";
import { tickAmbience } from "./ambience.js";
import { registerCommands } from "./menu.js";
import { later } from "./later.js";

const overworld = (d) => d.id === "minecraft:overworld";

system.beforeEvents.startup.subscribe(({ blockComponentRegistry, customCommandRegistry }) => {
  Fire.registerFire(blockComponentRegistry);
  registerCommands(customCommandRegistry);
});

function every(run) {
  let told = 0;
  system.runInterval(() => {
    try {
      run();
    } catch (e) {
      if (told++ < 20) console.warn(`Living Seasons: ${e} ${e.stack}`);
    }
  }, 1);
}

world.afterEvents.worldLoad.subscribe(() => {
  Engine.start();
  sweepLights();
  every(tickWarmth);
  every(tickAmbience);
  every(walkOnIce);
});
system.beforeEvents.shutdown.subscribe(() => Engine.stop());

world.afterEvents.playerSpawn.subscribe(({ player, initialSpawn }) => {
  if (initialSpawn) later(60, () => player.isValid && Engine.greet(player));
});
world.afterEvents.weatherChange.subscribe(({ dimension, newWeather }) => {
  if (/overworld/.test(dimension)) Engine.weatherChanged(newWeather);
});

/** "I threw one snowball." */
world.afterEvents.projectileHitBlock.subscribe(({ projectile, dimension, location }) => {
  if (overworld(dimension) && (!projectile?.isValid || projectile.typeId === "minecraft:snowball")) Avalanche.trigger(Math.floor(location.x), Math.floor(location.z));
});
world.afterEvents.explosion.subscribe((e) => {
  const blown = e.getImpactedBlocks();
  if (!overworld(e.dimension) || !blown.length) return;
  for (const b of blown) W.forget(b.x, b.z);
  const { x, z } = blown[blown.length >> 1];
  later(2, () => {
    for (let i = 0; i < 4; i++) if (Avalanche.trigger(x + (i - 2) * 4, z + (((i * 3) % 4) - 2) * 4)) return;
  });
});
world.afterEvents.entitySpawn.subscribe(({ entity }) => {
  if (!entity.isValid || entity.typeId !== "minecraft:lightning_bolt" || !overworld(entity.dimension)) return;
  const { x, z } = entity.location;
  later(3, () => Fire.ignite(Math.floor(x), Math.floor(z), 2));
});

/** Straw and faded grass are still grass: a tool or a plant turns the block back so it can do its work. */
world.beforeEvents.playerInteractWithBlock.subscribe(({ block, itemStack }) => {
  const id = itemStack?.typeId;
  if (!id || block.typeId !== W.DRY || !(W.isPlant(id) || /_hoe$|_shovel$|sapling|propagule|azalea$|bone_meal/.test(id))) return;
  const { x, y, z } = block;
  later(0, () => W.typeAt(x, y, z) === W.DRY && W.put(x, y, z, W.perm(W.GRASS)));
});

/** Anything built or dug changes what the seasons see there. */
world.afterEvents.playerPlaceBlock.subscribe(({ block }) => W.forgetNear(block.x, block.z, 2));
world.afterEvents.playerBreakBlock.subscribe(({ block, brokenBlockPermutation }) => {
  if (!overworld(block.dimension)) return;
  W.forgetNear(block.x, block.z, 2);
  if (brokenBlockPermutation.type.id === W.THIN) W.put(block.x, block.y, block.z, W.perm("minecraft:water", { liquid_depth: 0 }));
});

world.beforeEvents.entityHurt.subscribe((e) => {
  if (e.damageSource.cause === "fall" && overworld(e.hurtEntity.dimension) && Leaves.cushions(e.hurtEntity)) e.cancel = true;
});

/** Thin ice holds you if you walk. It cracks, then gives way, if you sprint or drop onto it. */
const fell = new Map();
function walkOnIce() {
  for (const p of Engine.players()) {
    const v = p.getVelocity().y, was = fell.get(p.id) ?? 0;
    fell.set(p.id, v);
    if (!p.isOnGround) continue;
    const landed = was < -0.5;
    if (!landed && !(p.isSprinting && system.currentTick % 5 === 0)) continue;
    const { x, y, z } = p.location;
    Ice.crack(Math.floor(x), Math.floor(y - 0.1), Math.floor(z));
  }
}
