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
import { tickFood, opened, broken, eating } from "./food.js";
import * as Fridge from "./fridge.js";
import { tickWinter, tooCold } from "./winter.js";

const overworld = (d) => d.id === "minecraft:overworld";

system.beforeEvents.startup.subscribe(({ blockComponentRegistry, customCommandRegistry }) => {
  Fire.registerFire(blockComponentRegistry);
  Fridge.register(blockComponentRegistry);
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
  every(tickFood);
  every(Fridge.tickDoors);
  every(tickWinter);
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

world.afterEvents.playerInteractWithBlock.subscribe(({ player, block }) => {
  opened(player, block);
  Fridge.usedBlock(block);
  // A hoe or a shovel just changed the ground here. Going by what it was would undo that.
  if (overworld(block.dimension)) W.forget(block.x, block.z);
});
world.beforeEvents.playerInteractWithEntity.subscribe(({ player, target }) => Fridge.touched(player, target));
// The window itself opening and closing says it best, where the game tells us.
world.afterEvents.entityContainerOpened?.subscribe((e) => Fridge.touched(e.openSource?.entity, e.entity));
world.afterEvents.entityContainerClosed?.subscribe((e) => Fridge.left(e.closeSource?.entity, e.entity));
world.afterEvents.entityHitEntity.subscribe(({ damagingEntity, hitEntity }) => Fridge.struck(damagingEntity, hitEntity));
world.afterEvents.itemStartUse.subscribe(({ source }) => eating(source, true));
world.afterEvents.itemStopUse.subscribe(({ source }) => eating(source, false));

/** Nothing takes root in frozen ground. */
world.beforeEvents.playerInteractWithBlock.subscribe((e) => {
  const { player, block, itemStack } = e;
  if (!itemStack || !tooCold(block, itemStack.typeId)) return;
  e.cancel = true;
  later(0, () => player.isValid && player.onScreenDisplay.setActionBar("The ground is frozen. Nothing grows until spring."));
});

/** Straw and faded grass are still grass: a tool or a plant turns the block back so it can do its work. */
world.beforeEvents.playerInteractWithBlock.subscribe(({ block, itemStack }) => {
  const id = itemStack?.typeId;
  if (!id || block.typeId !== W.DRY || !(W.isPlant(id) || /_hoe$|_shovel$|sapling|propagule|azalea$|bone_meal/.test(id))) return;
  const { x, y, z } = block;
  later(0, () => W.typeAt(x, y, z) === W.DRY && W.put(x, y, z, W.perm(W.GRASS)));
});

/** Anything built or dug changes what the seasons see there. */
world.afterEvents.playerPlaceBlock.subscribe(({ block }) => {
  Fridge.placed(block);
  W.forgetNear(block.x, block.z, 2);
});
world.afterEvents.playerBreakBlock.subscribe(({ player, block, brokenBlockPermutation }) => {
  broken(block);
  Fridge.broken(player, block, brokenBlockPermutation);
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
