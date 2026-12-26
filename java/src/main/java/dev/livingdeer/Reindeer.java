package dev.livingdeer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowParentGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** A rare snow-country animal. Tame it with food, saddle it, and it can carry a rider into the sky. */
public class Reindeer extends TamableAnimal {
	private static final byte TAMING_FAILED = 6;
	private static final byte TAMING_SUCCEEDED = 7;
	private static final int HOME_RADIUS = 16;
	private static final float AIR_DRAG = 0.91F;
	private static final double TAKEOFF_BOOST = 0.42;

	/** Only meaningful where movement is simulated, which is the riding player's client. */
	private boolean flying;

	public Reindeer(final EntityType<? extends Reindeer> type, final Level level) {
		super(type, level);
	}

	public static AttributeSupplier.Builder createAttributes() {
		return Animal.createAnimalAttributes()
			.add(Attributes.MAX_HEALTH, 30.0)
			.add(Attributes.MOVEMENT_SPEED, 0.25)
			.add(Attributes.FLYING_SPEED, 0.6)
			.add(Attributes.STEP_HEIGHT, 1.0);
	}

	@Override
	protected void registerGoals() {
		this.goalSelector.addGoal(0, new FloatGoal(this));
		this.goalSelector.addGoal(1, new PanicGoal(this, 1.6));
		this.goalSelector.addGoal(2, new BreedGoal(this, 1.0));
		this.goalSelector.addGoal(3, new TemptGoal(this, 1.1, this::isFood, false));
		this.goalSelector.addGoal(4, new FollowParentGoal(this, 1.2));
		this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
		this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
		this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));
	}

	/** Where a cow could be, and on deep snow too. */
	public static boolean checkSpawnRules(final EntityType<Reindeer> type, final LevelAccessor level, final EntitySpawnReason reason, final BlockPos pos, final RandomSource random) {
		return Animal.checkAnimalSpawnRules(type, level, reason, pos, random)
			|| level.getBlockState(pos.below()).is(BlockTags.SNOW) && Animal.isBrightEnoughToSpawn(level, pos);
	}

	// ---- taming, feeding, saddling

	@Override
	public boolean isFood(final ItemStack stack) {
		return stack.is(LivingDeer.REINDEER_FOOD);
	}

	@Override
	public InteractionResult mobInteract(final Player player, final InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (this.isBaby()) {
			return super.mobInteract(player, hand);
		}

		if (this.isFood(stack)) {
			if (!this.isTame()) {
				if (!this.level().isClientSide()) {
					this.usePlayerItem(player, hand, stack);
					this.playEatingSound();
					this.setPersistenceRequired();
					this.tryToTame(player);
				}

				return InteractionResult.SUCCESS;
			}

			if (this.getHealth() < this.getMaxHealth()) {
				if (!this.level().isClientSide()) {
					this.usePlayerItem(player, hand, stack);
					this.playEatingSound();
					this.heal(4.0F);
				}

				return InteractionResult.SUCCESS;
			}

			return super.mobInteract(player, hand);
		}

		if (!stack.isEmpty()) {
			InteractionResult result = stack.interactLivingEntity(player, this, hand);
			if (result.consumesAction()) {
				return result;
			}
		}

		if (this.isSaddled() && !this.isVehicle() && !player.isSecondaryUseActive()) {
			if (!this.level().isClientSide()) {
				player.startRiding(this);
			}

			return InteractionResult.SUCCESS;
		}

		return super.mobInteract(player, hand);
	}

	private void tryToTame(final Player player) {
		if (this.random.nextInt(3) == 0) {
			this.tame(player);
			this.navigation.stop();
			this.setHomeTo(this.blockPosition(), HOME_RADIUS);
			this.level().broadcastEntityEvent(this, TAMING_SUCCEEDED);
		} else {
			this.level().broadcastEntityEvent(this, TAMING_FAILED);
		}
	}

	@Override
	public boolean canUseSlot(final EquipmentSlot slot) {
		return slot == EquipmentSlot.SADDLE ? this.isAlive() && !this.isBaby() && this.isTame() : super.canUseSlot(slot);
	}

	@Override
	protected boolean canDispenserEquipIntoSlot(final EquipmentSlot slot) {
		return slot == EquipmentSlot.SADDLE || super.canDispenserEquipIntoSlot(slot);
	}

	@Override
	public @Nullable AgeableMob getBreedOffspring(final ServerLevel level, final AgeableMob partner) {
		Reindeer calf = LivingDeer.REINDEER.create(level, EntitySpawnReason.BREEDING);
		if (calf != null && this.isTame()) {
			calf.setOwnerReference(this.getOwnerReference());
			calf.setTame(true, true);
		}

		return calf;
	}

	// ---- riding and flying

	@Override
	public @Nullable LivingEntity getControllingPassenger() {
		return this.isSaddled() && this.getFirstPassenger() instanceof Player player ? player : super.getControllingPassenger();
	}

	@Override
	protected void tickRidden(final Player rider, final Vec3 input) {
		super.tickRidden(rider, input);
		float yRot = this.getYRot() + Mth.wrapDegrees(rider.getYRot() - this.getYRot()) * 0.4F;
		this.setRot(yRot, rider.getXRot() * 0.5F);
		this.yRotO = this.yBodyRot = this.yHeadRot = yRot;

		if (this.canSimulateMovement()) {
			if (rider.isJumping()) {
				if (!this.flying) {
					this.flying = true;
					this.setDeltaMovement(this.getDeltaMovement().add(0.0, TAKEOFF_BOOST, 0.0));
				}
			} else if (this.onGround()) {
				this.flying = false;
			}
		}
	}

	/** In the air the reindeer goes where the rider looks, and jump climbs. On the ground it handles like a horse. */
	@Override
	protected Vec3 getRiddenInput(final Player rider, final Vec3 selfInput) {
		float forward = rider.zza < 0.0F ? rider.zza * 0.4F : rider.zza;
		if (!this.flying) {
			return new Vec3(rider.xxa * 0.5F, 0.0, forward);
		}

		float pitch = rider.getXRot() * Mth.DEG_TO_RAD;
		double up = -Mth.sin(pitch) * forward + (rider.isJumping() ? 0.7 : 0.0);
		return new Vec3(rider.xxa * 0.5F, up, Mth.cos(pitch) * forward);
	}

	@Override
	protected float getRiddenSpeed(final Player rider) {
		return (float)this.getAttributeValue(Attributes.MOVEMENT_SPEED);
	}

	@Override
	public void travel(final Vec3 input) {
		if (this.flying && this.hasControllingPassenger()) {
			// Drag makes the top speed equal to the flying speed attribute, in blocks per tick.
			float acceleration = (float)this.getAttributeValue(Attributes.FLYING_SPEED) * (1.0F - AIR_DRAG);
			this.travelFlying(input, acceleration, acceleration, acceleration);
		} else {
			this.flying = false;
			super.travel(input);
		}
	}

	/** Stops the server from treating a rider in mid-air as a cheater. */
	@Override
	public boolean isFlyingVehicle() {
		return this.isSaddled();
	}

	@Override
	public boolean causeFallDamage(final double distance, final float modifier, final DamageSource source) {
		return false;
	}

	@Override
	protected void removePassenger(final Entity passenger) {
		super.removePassenger(passenger);
		this.flying = false;
		if (!this.level().isClientSide()) {
			this.setHomeTo(this.blockPosition(), HOME_RADIUS);
			// Sneak is the dismount key, so slipping off in mid-air should not be deadly.
			if (!this.onGround() && passenger instanceof Player player) {
				player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 400));
			}
		}
	}

	public boolean isAirborneWithRider() {
		return this.isVehicle() && !this.onGround() && !this.isInWater();
	}

	@Override
	public void aiStep() {
		super.aiStep();
		if (this.level().isClientSide() && this.isAirborneWithRider()) {
			for (int i = 0; i < 2; i++) {
				this.level().addParticle(ParticleTypes.SNOWFLAKE, this.getRandomX(0.6), this.getY() + 0.2, this.getRandomZ(0.6), 0.0, -0.04, 0.0);
			}

			if (this.tickCount % 12 == 0) {
				this.level().playLocalSound(this, SoundEvents.AMETHYST_BLOCK_CHIME, this.getSoundSource(), 0.6F, 1.4F + this.random.nextFloat() * 0.4F);
			}
		}
	}

	// ---- sounds

	@Override
	protected SoundEvent getAmbientSound() {
		return SoundEvents.HORSE_BREATHE;
	}

	@Override
	protected SoundEvent getHurtSound(final DamageSource source) {
		return SoundEvents.LLAMA_HURT;
	}

	@Override
	protected SoundEvent getDeathSound() {
		return SoundEvents.LLAMA_DEATH;
	}

	@Override
	protected void playStepSound(final BlockPos pos, final BlockState state) {
		this.playSound(SoundEvents.LLAMA_STEP, 0.15F, 0.9F);
	}
}
