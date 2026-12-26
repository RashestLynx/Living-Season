package dev.livingdeer;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowParentGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/** A skittish forest animal. It bolts from players it notices, so hunters have to sneak or shoot from range. */
public class Deer extends Animal {
	/** How close a player can walk up before the deer runs. */
	public static final float ALERT_RANGE = 12.0F;
	/** How close a sneaking player can get. */
	public static final float SNEAK_RANGE = 4.0F;

	private static final EntityDataAccessor<Boolean> BUCK = SynchedEntityData.defineId(Deer.class, EntityDataSerializers.BOOLEAN);

	public Deer(final EntityType<? extends Deer> type, final Level level) {
		super(type, level);
	}

	public static AttributeSupplier.Builder createAttributes() {
		return Animal.createAnimalAttributes().add(Attributes.MAX_HEALTH, 10.0).add(Attributes.MOVEMENT_SPEED, 0.22).add(Attributes.STEP_HEIGHT, 1.0);
	}

	@Override
	protected void registerGoals() {
		this.goalSelector.addGoal(0, new FloatGoal(this));
		this.goalSelector.addGoal(1, new PanicGoal(this, 2.0));
		this.goalSelector.addGoal(2, new BreedGoal(this, 1.0));
		this.goalSelector.addGoal(3, new TemptGoal(this, 1.1, this::isFood, false));
		this.goalSelector.addGoal(4, new AvoidEntityGoal<>(this, Player.class, this::isSpookedBy, ALERT_RANGE, 1.5, 1.9, EntitySelector.NO_CREATIVE_OR_SPECTATOR));
		this.goalSelector.addGoal(4, new AvoidEntityGoal<>(this, Wolf.class, 10.0F, 1.5, 1.9));
		this.goalSelector.addGoal(5, new FollowParentGoal(this, 1.2));
		this.goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.9));
		this.goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 16.0F));
		this.goalSelector.addGoal(8, new RandomLookAroundGoal(this));
	}

	/** Deer trust a player holding food, and only notice a sneaking player up close. */
	public boolean isSpookedBy(final LivingEntity entity) {
		if (this.isFood(entity.getMainHandItem()) || this.isFood(entity.getOffhandItem()) || this.isInLove()) {
			return false;
		}

		return !entity.isShiftKeyDown() || this.distanceToSqr(entity) < SNEAK_RANGE * SNEAK_RANGE;
	}

	@Override
	protected void defineSynchedData(final SynchedEntityData.Builder data) {
		super.defineSynchedData(data);
		data.define(BUCK, false);
	}

	/** Bucks grow antlers once they are adults. */
	public boolean isBuck() {
		return this.entityData.get(BUCK);
	}

	public void setBuck(final boolean buck) {
		this.entityData.set(BUCK, buck);
	}

	@Override
	protected void addAdditionalSaveData(final ValueOutput output) {
		super.addAdditionalSaveData(output);
		output.putBoolean("Buck", this.isBuck());
	}

	@Override
	protected void readAdditionalSaveData(final ValueInput input) {
		super.readAdditionalSaveData(input);
		this.setBuck(input.getBooleanOr("Buck", false));
	}

	@Override
	public @Nullable SpawnGroupData finalizeSpawn(
		final ServerLevelAccessor level, final DifficultyInstance difficulty, final EntitySpawnReason reason, final @Nullable SpawnGroupData group
	) {
		this.setBuck(this.random.nextBoolean());
		return super.finalizeSpawn(level, difficulty, reason, group);
	}

	@Override
	public @Nullable AgeableMob getBreedOffspring(final ServerLevel level, final AgeableMob partner) {
		Deer fawn = LivingDeer.DEER.create(level, EntitySpawnReason.BREEDING);
		if (fawn != null) {
			fawn.setBuck(this.random.nextBoolean());
		}

		return fawn;
	}

	@Override
	public boolean isFood(final ItemStack stack) {
		return stack.is(LivingDeer.DEER_FOOD);
	}

	// Healthy deer are silent, so there is no ambient sound.
	@Override
	protected SoundEvent getHurtSound(final DamageSource source) {
		return SoundEvents.LLAMA_HURT;
	}

	@Override
	protected SoundEvent getDeathSound() {
		return SoundEvents.LLAMA_DEATH;
	}

	@Override
	public float getVoicePitch() {
		return super.getVoicePitch() * 1.3F;
	}

	@Override
	protected void playStepSound(final BlockPos pos, final BlockState state) {
		this.playSound(SoundEvents.LLAMA_STEP, 0.1F, 1.2F);
	}
}
