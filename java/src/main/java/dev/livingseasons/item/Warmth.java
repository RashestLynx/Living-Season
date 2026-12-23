package dev.livingseasons.item;

import com.mojang.serialization.Codec;
import dev.livingseasons.LivingSeasons;
import dev.livingseasons.world.SeasonEngine;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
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
 */
public class Warmth {
	/** Seconds from warm to freezing with next to nothing on, and from freezing to warm out of the wind and beside a fire. */
	private static final float BARE = 30, SHELTER = 15, FIRE = 5;

	public static final AttachmentType<Float> LEFT = AttachmentRegistry.create(LivingSeasons.id("warmth"),
		b -> b.persistent(Codec.FLOAT).syncWith(ByteBufCodecs.FLOAT, AttachmentSyncPredicate.targetOnly()));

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
		boolean out = SeasonEngine.inBlizzard(p);
		float cold = 1 - WarmArmor.protection(p);
		if (!out && was >= 1) return;
		if (p.tickCount % 10 == 0 || !out) {
			if (byFire(level, p)) now += (out ? 10 : 1) / (FIRE * 20);
			else if (!out) now += 1 / (SHELTER * 20);
		}
		if (out) {
			now = cold >= 1 ? 0 : now - cold / (BARE * 20);
			p.causeFoodExhaustion(0.01F * cold);
		}
		now = Math.clamp(now, 0, 1);
		if (now != was) p.setAttached(LEFT, now);
		// Frost creeps in from the edges of the screen over the last three flames.
		int full = p.getTicksRequiredToFreeze(), frost = now <= 0 ? full + 2 : (int) ((0.3F - now) / 0.3F * full);
		if (out && p.getTicksFrozen() < frost) p.setTicksFrozen(Math.min(frost, p.getTicksFrozen() + 6));
		// Half a heart a second. The game deals every other one itself, unless leather or wool stops it.
		if (out && now <= 0 && (p.tickCount % 40 == 20 || p.tickCount % 40 == 0 && !(p.isFullyFrozen() && p.canFreeze())))
			p.hurtServer(level, level.damageSources().freeze(), 1);
	}

	private static boolean byFire(ServerLevel level, ServerPlayer p) {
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
