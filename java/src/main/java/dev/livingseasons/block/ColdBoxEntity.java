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
import net.minecraft.world.level.block.entity.ChestLidController;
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
			level.blockEvent(pos, s.getBlock(), 1, is);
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

	/** The door swings like the lid of a chest. The block loses its own door at once and gets it back when this one has swung to. */
	private static final int SWING = 11;
	private final ChestLidController lid = new ChestLidController();
	private boolean seen;
	private long shutAt;

	/** 0 = shut, 1 = wide open. */
	public float openness(float partial) {
		return lid.getOpenness(partial);
	}

	public static void swing(Level level, BlockPos pos, BlockState s, ColdBoxEntity box) {
		// Somebody had it open before we got here.
		if (!box.seen && s.getValue(ColdBoxBlock.OPEN)) box.lid.shouldBeOpen(true);
		box.seen = true;
		box.lid.tickLid();
	}

	@Override
	public boolean triggerEvent(int what, int people) {
		if (what != 1) return super.triggerEvent(what, people);
		seen = true;
		lid.shouldBeOpen(people > 0);
		return true;
	}

	/** Has it swung to? */
	private void settle() {
		BlockState s = getBlockState();
		if (remove || openers.getOpenerCount() > 0 || !s.getValue(ColdBoxBlock.OPEN)) return;
		long left = shutAt - level.getGameTime();
		if (left > 0 && left <= SWING) level.scheduleTick(worldPosition, s.getBlock(), (int) left);
		else if (s.getBlock() instanceof ColdBoxBlock b) b.setOpen(level, worldPosition, s, false);
	}

	private void door(BlockState s, boolean open, SoundEvent sound) {
		if (open && s.getBlock() instanceof ColdBoxBlock b) b.setOpen(level, worldPosition, s, true);
		if (!open) {
			shutAt = level.getGameTime() + SWING;
			level.scheduleTick(worldPosition, s.getBlock(), SWING);
		}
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
		settle();
	}
}
