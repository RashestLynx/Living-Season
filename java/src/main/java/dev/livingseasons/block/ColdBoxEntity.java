package dev.livingseasons.block;

import dev.livingseasons.world.Spoilage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** The 27 slots inside a fridge or a freezer. */
public class ColdBoxEntity extends RandomizableContainerBlockEntity {
	private NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
	private final ContainerOpenersCounter openers = new ContainerOpenersCounter() {
		@Override
		protected void onOpen(Level level, BlockPos pos, BlockState s) {
			door(s, true, SoundEvents.IRON_DOOR_OPEN);
		}

		@Override
		protected void onClose(Level level, BlockPos pos, BlockState s) {
			door(s, false, SoundEvents.IRON_DOOR_CLOSE);
		}

		@Override
		protected void openerCountChanged(Level level, BlockPos pos, BlockState s, int was, int is) {
		}

		@Override
		public boolean isOwnContainer(Player p) {
			return p.containerMenu instanceof ChestMenu m
				&& (m.getContainer() == ColdBoxEntity.this || m.getContainer() instanceof CompoundContainer both && both.contains(ColdBoxEntity.this));
		}
	};

	public ColdBoxEntity(BlockPos pos, BlockState s) {
		super(ModBlocks.COLD_BOX, pos, s);
	}

	/** Food inside ages this many times slower. */
	public int slower() {
		return getBlockState().getBlock() instanceof ColdBoxBlock b ? b.slower() : 1;
	}

	private void door(BlockState s, boolean open, SoundEvent sound) {
		if (s.getBlock() instanceof ColdBoxBlock b) b.setOpen(level, worldPosition, s, open);
		level.playSound(null, worldPosition, sound, SoundSource.BLOCKS, 0.35F, level.getRandom().nextFloat() * 0.1F + 1.3F);
	}

	/** What falls out has been kept cold until now. */
	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState s) {
		Spoilage.settle(this);
		super.preRemoveSideEffects(pos, s);
	}

	@Override
	protected void saveAdditional(ValueOutput out) {
		super.saveAdditional(out);
		if (!trySaveLootTable(out)) ContainerHelper.saveAllItems(out, items);
	}

	@Override
	protected void loadAdditional(ValueInput in) {
		super.loadAdditional(in);
		items = NonNullList.withSize(getContainerSize(), ItemStack.EMPTY);
		if (!tryLoadLootTable(in)) ContainerHelper.loadAllItems(in, items);
	}

	@Override
	public int getContainerSize() {
		return 27;
	}

	@Override
	protected NonNullList<ItemStack> getItems() {
		return items;
	}

	@Override
	protected void setItems(NonNullList<ItemStack> all) {
		items = all;
	}

	@Override
	protected Component getDefaultName() {
		return getBlockState().getBlock().getName();
	}

	@Override
	protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
		return ChestMenu.threeRows(id, inventory, this);
	}

	@Override
	public void startOpen(ContainerUser u) {
		if (!remove && !u.getLivingEntity().isSpectator()) openers.incrementOpeners(u.getLivingEntity(), level, worldPosition, getBlockState(), u.getContainerInteractionRange());
	}

	@Override
	public void stopOpen(ContainerUser u) {
		if (!remove && !u.getLivingEntity().isSpectator()) openers.decrementOpeners(u.getLivingEntity(), level, worldPosition, getBlockState());
	}

	void recheckOpen() {
		if (!remove) openers.recheckOpeners(level, worldPosition, getBlockState());
	}
}
