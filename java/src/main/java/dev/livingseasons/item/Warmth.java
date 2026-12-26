package dev.livingseasons.item;

import com.mojang.serialization.Codec;
import dev.livingseasons.LivingSeasons;
import dev.livingseasons.block.HeaterEntity;
import dev.livingseasons.world.SeasonEngine;
import dev.livingseasons.world.Winter;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Works like breath under water: a blizzard uses it up, and once it is gone the cold starts to hurt.
 * Without warm clothes or a torch there is nothing to use up, and it hurts at once.
 * On any other winter day it goes slowly. See {@link Winter}.
 */
public class Warmth {
	/** Seconds from warm to freezing with next to nothing on, and from freezing to warm out of the wind and beside a fire. */
	private static final float BARE = 30, SHELTER = 15, FIRE = 5;

	public static final AttachmentType<Float> LEFT = AttachmentRegistry.create(LivingSeasons.id("warmth"),
		b -> b.persistent(Codec.FLOAT).syncWith(ByteBufCodecs.FLOAT, AttachmentSyncPredicate.targetOnly()));

	/** Who has been told what to do about the cold. */
	private static final java.util.Set<java.util.UUID> TOLD = new java.util.HashSet<>();

	public static void init() {
	}

	/** 1 = warm, 0 = freezing. */
	public static float left(Player p) {
		return p.getAttachedOrElse(LEFT, 1F);
	}

	public static void tick(ServerLevel level, ServerPlayer p) {
		if (p.isCreative() || p.isSpectator()) {
			if (left(p) < 1) p.setAttached(LEFT, 1F);
			return;
		}
		float was = left(p), now = was;
		boolean storm = SeasonEngine.inBlizzard(p), winter = Winter.harsh() > 0 && Winter.cold(level, p.blockPosition()), out = storm || winter && Winter.outside(level, p);
		float cold = 1 - WarmArmor.protection(p);
		if (!out && was >= 1) return;
		if (p.tickCount % 10 == 0 || !out && !winter) {
			int ticks = out || winter ? 10 : 1;
			if (byFire(level, p)) now += ticks / (FIRE * 20);
			// In winter walls keep the cold out, but only a fire makes you warm. On easy, walls are enough.
			else if (!out && (!winter || Winter.harsh() == 1)) now += ticks / (SHELTER * 20);
		}
		if (storm) {
			now = cold >= 1 ? 0 : now - cold / (BARE * 20);
			p.causeFoodExhaustion(0.01F * cold);
		} else if (out) {
			now -= Winter.drain(level, p) * cold;
			p.causeFoodExhaustion(Winter.hunger() * cold);
		}
		now = Math.clamp(now, 0, 1);
		if (now != was) p.setAttached(LEFT, now);
		if (winter && was >= 0.5F && now < 0.5F && TOLD.add(p.getUUID())) p.sendSystemMessage(Component.translatable("living_seasons.winter.cold"));
		// Frost creeps in from the edges of the screen over the last three flames. All the way only in a blizzard: from there on the game hurts you too.
		int full = p.getTicksRequiredToFreeze(), frost = now <= 0 ? full + 2 : (int) ((0.3F - now) / 0.3F * full);
		if (!storm) frost = Math.min(frost, full - 4);
		if (out && p.getTicksFrozen() < frost) p.setTicksFrozen(Math.min(frost, p.getTicksFrozen() + 6));
		if (!out || now > 0) return;
		// Half a heart a second in a blizzard. The game deals every other one itself, unless leather or wool stops it.
		if (storm ? p.tickCount % 40 == 20 || p.tickCount % 40 == 0 && !(p.isFullyFrozen() && p.canFreeze()) : p.tickCount % Winter.hurts() == 0)
			p.hurtServer(level, level.damageSources().freeze(), 1);
	}

	private static boolean byFire(ServerLevel level, ServerPlayer p) {
		if (HeaterEntity.warms(level, p.getX(), p.getY(), p.getZ(), !level.canSeeSky(BlockPos.containing(p.getEyePosition())))) return true;
		BlockPos at = p.blockPosition();
		for (BlockPos q : BlockPos.betweenClosed(at.offset(-3, -1, -3), at.offset(3, 2, 3))) {
			BlockState s = level.getBlockState(q);
			if (s.isAir()) continue;
			if (s.is(BlockTags.FIRE) || s.getFluidState().is(FluidTags.LAVA) || CampfireBlock.isLitCampfire(s)
				|| s.getBlock() instanceof net.minecraft.world.level.block.AbstractFurnaceBlock && s.getValue(BlockStateProperties.LIT)) return true;
		}
		return false;
	}
}
