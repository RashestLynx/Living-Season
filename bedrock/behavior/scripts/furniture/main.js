import { world, system } from "@minecraft/server";
import * as Seats from "./seats.js";
import * as Joins from "./joins.js";
import * as Lights from "./lights.js";
import * as Glow from "./glow.js";
import * as Storage from "./storage.js";
import * as Taps from "./taps.js";
import * as Tall from "./tall.js";
import * as Overlap from "./overlap.js";

/** Everything for the house: things to sit on, tables, storage, lights, a kitchen and a bathroom. */
export function register(registry) {
  for (const part of [Seats, Joins, Lights, Glow, Storage, Taps, Tall]) part.register(registry);
}

function every(run) {
  let told = 0;
  system.runInterval(() => {
    try {
      run();
    } catch (e) {
      if (told++ < 20) console.warn(`Living Furniture: ${e} ${e.stack}`);
    }
  }, 1);
}

world.afterEvents.worldLoad.subscribe(() => {
  every(Seats.tick);
});

world.afterEvents.playerInventoryItemChange.subscribe(({ player, slot, itemStack }) => Overlap.got(player, slot, itemStack));
world.afterEvents.playerSpawn.subscribe(({ player, initialSpawn }) => initialSpawn && Overlap.joined(player));
world.afterEvents.playerPlaceBlock.subscribe(({ block }) => Storage.placed(block));
world.afterEvents.playerBreakBlock.subscribe(({ player, block, brokenBlockPermutation }) => {
  Storage.broken(player, block, brokenBlockPermutation);
  Lights.ceilingGone(block);
});
world.afterEvents.playerInteractWithBlock.subscribe(({ block }) => Storage.usedBlock(block));
world.afterEvents.entityContainerOpened?.subscribe(({ entity, openSource }) => Storage.opened(openSource?.entity, entity));
world.afterEvents.entityContainerClosed?.subscribe(({ entity, closeSource }) => Storage.closed(closeSource?.entity, entity));
world.afterEvents.entityLoad.subscribe(({ entity }) => entity.isValid && Storage.loaded(entity));
world.afterEvents.entityHitEntity.subscribe(({ damagingEntity, hitEntity }) => Storage.struck(damagingEntity, hitEntity));
