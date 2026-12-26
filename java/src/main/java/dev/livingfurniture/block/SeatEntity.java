package dev.livingfurniture.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** What people really sit on: nothing to see, and gone as soon as they get up. */
public class SeatEntity extends Entity {
	public SeatEntity(EntityType<? extends SeatEntity> type, Level level) {
		super(type, level);
		noPhysics = true;
		setNoGravity(true);
	}

	@Override
	public void tick() {
		if (!level().isClientSide() && (getPassengers().isEmpty() || !(level().getBlockState(blockPosition()).getBlock() instanceof SeatBlock))) discard();
	}

	/** In front if there is room, or else beside it. */
	@Override
	public Vec3 getDismountLocationForPassenger(LivingEntity who) {
		Direction f = Direction.fromYRot(getYRot());
		BlockPos here = blockPosition();
		for (Direction d : List.of(f, f.getCounterClockWise(), f.getClockWise(), f.getOpposite())) for (int dy = 0; dy >= -1; dy--) {
			Vec3 to = DismountHelper.findSafeDismountLocation(who.getType(), level(), here.relative(d).above(dy), false);
			if (to != null) return to;
		}
		return super.getDismountLocationForPassenger(who);
	}

	/** Never with the world. With somebody who leaves the game sitting down, it is, and they come back that way. */
	@Override
	public boolean shouldBeSaved() {
		return false;
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder b) {
	}

	@Override
	protected void readAdditionalSaveData(ValueInput in) {
	}

	@Override
	protected void addAdditionalSaveData(ValueOutput out) {
	}
}
