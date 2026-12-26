package dev.livingseasons.world;

import com.mojang.serialization.Codec;
import dev.livingseasons.LivingSeasons;
import dev.livingseasons.SeasonConfig;
import dev.livingseasons.core.SeasonClock;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Getting through the winter: the cold is always there, a fire needs wood, and there is little to hunt. */
public class Winter {
	public static final String[] LEVELS = {"off", "easy", "normal", "hard"};
	/** By difficulty: seconds from warm to freezing out in the open by day with next to nothing on. */
	private static final float[] LASTS = {0, 600, 300, 150};
	/** Ticks between half hearts once nothing is left, and how hungry the cold makes you each tick. */
	private static final int[] HURTS = {0, 160, 80, 40};
	private static final float[] HUNGRY = {0, 0.001F, 0.002F, 0.004F};
	/** Ticks one log burns. */
	private static final int[] LOG = {0, 24000, 12000, 6000};
	/** Logs that fit on a fire, and what is left in a cold one that is lit without any. */
	private static final int LOGS = 8, EMBERS = 600;
	/** Of the animals there would be, this many are there. */
	private static final float WILD = 0.25F;

	/** Ticks a campfire has left. Counts down only where the game runs. */
	public static final AttachmentType<Integer> FUEL = AttachmentRegistry.createPersistent(LivingSeasons.id("fuel"), Codec.INT);

	public static void init() {
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			BlockPos pos = hit.getBlockPos();
			if (player.isSpectator() || !level.getBlockState(pos).is(Blocks.CAMPFIRE) || !cold(level, pos)) return InteractionResult.PASS;
			var held = player.getItemInHand(hand);
			boolean log = held.is(ItemTags.LOGS_THAT_BURN);
			if (!log && !held.isEmpty()) return InteractionResult.PASS;
			// The server knows the setting. If it is off, the game goes on as it would.
			if (!(level instanceof ServerLevel server)) return log ? InteractionResult.SUCCESS : InteractionResult.PASS;
			if (harsh() == 0 || !(server.getBlockEntity(pos) instanceof BlockEntity fire)) return InteractionResult.PASS;
			boolean lit = CampfireBlock.isLitCampfire(level.getBlockState(pos));
			int fuel = fuel(fire, lit);
			if (log && fuel + LOG[harsh()] <= LOGS * LOG[harsh()]) {
				fire.setAttached(FUEL, fuel += LOG[harsh()]);
				held.consume(1, player);
				server.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1, 0.8F);
			} else if (log) {
				tell(player, Component.translatable("living_seasons.fire.full", minutes(fuel)));
				return InteractionResult.SUCCESS;
			} else if (hand != net.minecraft.world.InteractionHand.MAIN_HAND) return InteractionResult.PASS;
			tell(player, Component.translatable(lit ? "living_seasons.fire.lasts" : "living_seasons.fire.out", minutes(fuel)));
			return InteractionResult.SUCCESS;
		});
		// No young in winter. Pets and horses are not farm animals: they still take what they are given.
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level.isClientSide() || harsh() == 0 || player.isSpectator() || !(entity instanceof Animal a) || !breeds(a, player.getItemInHand(hand)) || !cold(level, a.blockPosition())) return InteractionResult.PASS;
			tell(player, Component.translatable("living_seasons.winter.breed"));
			return InteractionResult.FAIL;
		});
	}

	private static boolean breeds(Animal a, net.minecraft.world.item.ItemStack food) {
		return !(a instanceof TamableAnimal) && !(a instanceof net.minecraft.world.entity.animal.equine.AbstractHorse) && a.isFood(food) && a.getAge() == 0 && a.canFallInLove();
	}

	private static void tell(Player p, Component text) {
		p.displayClientMessage(text, true);
	}

	private static long minutes(int ticks) {
		return Math.max(1, Math.round(ticks / 1200.0));
	}

	/** 0 = off, 1 = easy, 2 = normal, 3 = hard. */
	public static int harsh() {
		return Math.clamp(SeasonConfig.INSTANCE.winterSurvival, 0, 3);
	}

	/** Winter at this place. Deserts, badlands, savannas and jungles have none. */
	public static boolean cold(Level level, BlockPos pos) {
		return level.dimension() == Level.OVERWORLD && SeasonClock.current.freezing(pos.getY()) && Seasonal.is(level.getBiome(pos).value());
	}

	// ---------------------------------------------------------------- people

	/** The cold gets at somebody here: out in the open, or in the water under the ice. */
	public static boolean outside(ServerLevel level, ServerPlayer p) {
		BlockPos eye = BlockPos.containing(p.getEyePosition());
		int roof = level.getHeight(Heightmap.Types.MOTION_BLOCKING, eye.getX(), eye.getZ());
		return roof <= eye.getY() || p.isInWater() && level.getBlockState(eye.atY(roof - 1)).is(BlockTags.ICE);
	}

	/** How much warmth one tick out there takes from somebody with nothing warm on. */
	public static float drain(ServerLevel level, ServerPlayer p) {
		float by = 1 / (LASTS[harsh()] * 20);
		if (p.isInWater()) by *= 5;
		if (level.isDarkOutside()) by *= 1.5F;
		if (level.isRaining()) by *= 1.3F;
		return by;
	}

	public static float hunger() {
		return HUNGRY[harsh()];
	}

	public static int hurts() {
		return HURTS[harsh()];
	}

	// ---------------------------------------------------------------- fires

	private static int fuel(BlockEntity fire, boolean lit) {
		int left = fire.getAttachedOrElse(FUEL, LOG[harsh()]);
		return lit && left <= 0 ? EMBERS : left;
	}

	/** Called every tick for a campfire that burns. A soul campfire needs no wood. */
	public static void burn(ServerLevel level, BlockPos pos, BlockState s, BlockEntity fire) {
		if (level.getGameTime() % 20 != 0 || harsh() == 0 || !s.is(Blocks.CAMPFIRE) || !cold(level, pos)) return;
		int left = fuel(fire, true) - 20;
		fire.setAttached(FUEL, Math.max(0, left));
		if (left > 0) return;
		level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1);
		level.setBlock(pos, s.setValue(CampfireBlock.LIT, false), 3);
	}

	// ---------------------------------------------------------------- animals

	/** Most animals are somewhere warmer. Those already here, and yours above all, are left alone. Reindeer like it here. */
	public static boolean gone(Mob mob, LevelAccessor level, EntitySpawnReason why) {
		if (harsh() == 0 || mob.getType().getCategory() != MobCategory.CREATURE || why != EntitySpawnReason.NATURAL && why != EntitySpawnReason.CHUNK_GENERATION || mob instanceof dev.livingdeer.Reindeer) return false;
		if (mob.level().dimension() != Level.OVERWORLD || !SeasonClock.current.freezing(mob.getBlockY()) || !Seasonal.is(level.getBiome(mob.blockPosition()).value())) return false;
		return mob.getRandom().nextFloat() >= WILD;
	}
}
