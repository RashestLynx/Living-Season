package dev.livingfurniture.block;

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

/** The 27 slots inside a fridge, a freezer or a nightstand. */
public class StorageEntity extends RandomizableContainerBlockEntity {
	/** When Living Seasons' food in here was last brought up to date, by its clock. -1 = never. */
	private long looked = -1;
	private NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
	private final ContainerOpenersCounter openers = new ContainerOpenersCounter() {
		@Override
		protected void onOpen(Level level, BlockPos pos, BlockState s) {
			door(s, true, slower() > 1 ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.BARREL_OPEN);
		}

		@Override
		protected void onClose(Level level, BlockPos pos, BlockState s) {
			door(s, false, slower() > 1 ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.BARREL_CLOSE);
			if (s.getBlock() instanceof TrashCanBlock) clearContent();
		}

		@Override
		protected void openerCountChanged(Level level, BlockPos pos, BlockState s, int was, int is) {
			level.blockEvent(pos, s.getBlock(), 1, is);
		}

		@Override
		public boolean isOwnContainer(Player p) {
			return p.containerMenu instanceof ChestMenu m
				&& (m.getContainer() == StorageEntity.this || m.getContainer() instanceof CompoundContainer both && both.contains(StorageEntity.this));
		}
	};

	public StorageEntity(BlockPos pos, BlockState s) {
		this(ModBlocks.STORAGE, pos, s);
	}

	protected StorageEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type, BlockPos pos, BlockState s) {
		super(type, pos, s);
	}

	/** With Living Seasons, food inside ages this many times slower. */
	public int slower() {
		return getBlockState().getBlock() instanceof StorageBlock b ? b.slower() : 1;
	}

	/** A cold door swings like the lid of a chest. The block loses its own at once and gets it back when this one has swung to. */
	private static final int SWING = 11;
	private final ChestLidController lid = new ChestLidController();
	private boolean seen;
	private long shutAt;

	/** 0 = shut, 1 = wide open. */
	public float openness(float partial) {
		return lid.getOpenness(partial);
	}

	public static void swing(Level level, BlockPos pos, BlockState s, StorageEntity box) {
		// Somebody had it open before we got here.
		if (!box.seen && s.getValue(StorageBlock.OPEN)) box.lid.shouldBeOpen(true);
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

	/** Shuts the block once nobody has it open and the door has swung to. */
	private void shut() {
		BlockState s = getBlockState();
		if (remove || openers.getOpenerCount() > 0 || !(s.getBlock() instanceof StorageBlock b) || !s.getValue(StorageBlock.OPEN)) return;
		long left = shutAt - level.getGameTime();
		if (left > 0 && left <= SWING) level.scheduleTick(worldPosition, b, (int) left);
		else b.setOpen(level, worldPosition, s, false);
	}

	private void door(BlockState s, boolean open, SoundEvent sound) {
		if (open && s.getBlock() instanceof StorageBlock b) b.setOpen(level, worldPosition, s, true);
		if (!open) {
			shutAt = level.getGameTime() + (slower() > 1 ? SWING : 0);
			shut();
		}
		level.playSound(null, worldPosition, sound, SoundSource.BLOCKS, 0.35F, level.getRandom().nextFloat() * 0.1F + 1.3F);
	}

	/** Hands back the days the cold has saved the food since it was last looked at. */
	private void settle() {
		if (level != null && !level.isClientSide() && slower() > 1) looked = Cooling.settle(items, looked, slower());
	}

	@Override
	public ItemStack removeItem(int slot, int count) {
		settle();
		return super.removeItem(slot, count);
	}

	/** What falls out has been kept cold until now. */
	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState s) {
		settle();
		super.preRemoveSideEffects(pos, s);
	}

	@Override
	protected void saveAdditional(ValueOutput out) {
		super.saveAdditional(out);
		if (looked >= 0) out.putLong("looked", looked);
		if (!trySaveLootTable(out)) ContainerHelper.saveAllItems(out, items);
	}

	@Override
	protected void loadAdditional(ValueInput in) {
		super.loadAdditional(in);
		looked = in.getLongOr("looked", -1);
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
		return getBlockState().getBlock() instanceof TrashCanBlock ? Component.translatable("container.living_furniture.trash_can") : getBlockState().getBlock().getName();
	}

	@Override
	protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
		return ChestMenu.threeRows(id, inventory, this);
	}

	@Override
	public void startOpen(ContainerUser u) {
		settle();
		if (!remove && !u.getLivingEntity().isSpectator()) openers.incrementOpeners(u.getLivingEntity(), level, worldPosition, getBlockState(), u.getContainerInteractionRange());
	}

	@Override
	public void stopOpen(ContainerUser u) {
		settle();
		if (!remove && !u.getLivingEntity().isSpectator()) openers.decrementOpeners(u.getLivingEntity(), level, worldPosition, getBlockState());
	}

	void recheckOpen() {
		if (!remove) openers.recheckOpeners(level, worldPosition, getBlockState());
		shut();
	}
}
