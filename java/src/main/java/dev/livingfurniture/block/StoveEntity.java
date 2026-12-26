package dev.livingfurniture.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.ArrayList;
import java.util.List;

/** Cooks what lies in it, while nobody has it open: dishes first, then whatever is raw. */
public class StoveEntity extends StorageEntity {
	/** Ticks between two looks, and looks until something is done: five seconds, twice as fast as a furnace. */
	private static final int LOOK = 20, DONE = 5;
	/** How many things the fire still cooks, and how far this one is. */
	private int heat, done;

	/** What comes out, and how much of which slot goes into it. */
	private record Job(ItemStack out, int[] take) {
	}

	public StoveEntity(BlockPos pos, BlockState s) {
		super(ModBlocks.STOVES, pos, s);
	}

	/** How many things one piece of this cooks. */
	static int fuel(ItemStack s) {
		if (s.is(Items.COAL) || s.is(Items.CHARCOAL)) return 8;
		if (s.is(Items.COAL_BLOCK)) return 80;
		if (s.is(Items.BLAZE_ROD)) return 12;
		if (s.is(Items.DRIED_KELP_BLOCK)) return 20;
		return s.is(ItemTags.LOGS_THAT_BURN) ? 2 : 0;
	}

	static void tick(Level level, BlockPos pos, BlockState s, StoveEntity stove) {
		if ((level.getGameTime() + pos.asLong()) % LOOK == 0) stove.look((ServerLevel) level, pos, s);
	}

	private void look(ServerLevel level, BlockPos pos, BlockState s) {
		if (s.getValue(StorageBlock.OPEN)) return;
		Job job = job(level);
		if (job != null && heat == 0) light();
		boolean on = job != null && heat > 0;
		if (s.getValue(StoveBlock.LIT) != on) level.setBlock(pos, s.setValue(StoveBlock.LIT, on), Block.UPDATE_ALL);
		if (!on) {
			done = 0;
			return;
		}
		if (++done < DONE) {
			setChanged();
			return;
		}
		done = 0;
		heat--;
		for (int i = 0; i < job.take.length; i++) if (job.take[i] > 0) getItems().get(i).shrink(job.take[i]);
		put(job.out);
		setChanged();
		level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.2F, 1.8F);
	}

	private void light() {
		for (ItemStack i : getItems()) {
			int n = fuel(i);
			if (n == 0) continue;
			i.shrink(1);
			heat = n;
			return;
		}
	}

	private Job job(ServerLevel level) {
		List<ItemStack> in = getItems();
		for (Meals.Meal m : Meals.ALL) {
			int[] take = new int[in.size()];
			if (m.needs().stream().allMatch(n -> gather(in, n, take))) {
				Job j = new Job(new ItemStack(m.dish()), take);
				if (fits(j)) return j;
			}
		}
		for (int i = 0; i < in.size(); i++) {
			ItemStack raw = in.get(i);
			// Wood is for the fire, and what is no food is not for a kitchen.
			if (raw.isEmpty() || fuel(raw) > 0) continue;
			SingleRecipeInput one = new SingleRecipeInput(raw);
			var recipe = level.recipeAccess().getRecipeFor(RecipeType.SMOKING, one, level);
			if (recipe.isEmpty()) continue;
			int[] take = new int[in.size()];
			take[i] = 1;
			Job j = new Job(recipe.get().value().assemble(one, level.registryAccess()), take);
			if (fits(j)) return j;
		}
		return null;
	}

	private static boolean gather(List<ItemStack> in, Meals.Need need, int[] take) {
		int left = need.count();
		for (int i = 0; i < take.length && left > 0; i++) {
			if (!need.is(in.get(i))) continue;
			int n = Math.min(left, in.get(i).getCount() - take[i]);
			take[i] += n;
			left -= n;
		}
		return left == 0;
	}

	/** Whether there is a place for it once what goes in is gone. */
	private boolean fits(Job j) {
		List<ItemStack> in = getItems();
		for (int i = 0; i < in.size(); i++) if (in.get(i).getCount() == j.take[i] || joins(in.get(i), j.out)) return true;
		return false;
	}

	private static boolean joins(ItemStack a, ItemStack b) {
		return ItemStack.isSameItemSameComponents(a, b) && a.getCount() + b.getCount() <= a.getMaxStackSize();
	}

	private void put(ItemStack out) {
		List<ItemStack> in = getItems();
		for (ItemStack i : new ArrayList<>(in)) if (joins(i, out)) {
			i.grow(out.getCount());
			return;
		}
		for (int i = 0; i < in.size(); i++) if (in.get(i).isEmpty()) {
			in.set(i, out);
			return;
		}
	}

	@Override
	protected void saveAdditional(ValueOutput out) {
		super.saveAdditional(out);
		out.putInt("heat", heat);
	}

	@Override
	protected void loadAdditional(ValueInput in) {
		super.loadAdditional(in);
		heat = in.getIntOr("heat", 0);
	}
}
