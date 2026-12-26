package dev.livingseasons.block;

import dev.livingseasons.world.Winter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** What burns in a heater, and which of them give off warmth right now. */
public class HeaterEntity extends BlockEntity {
	/** Ticks one coal burns, by how hard winter is, and how many fit. */
	private static final int[] COAL = {24000, 48000, 24000, 12000};
	private static final int MOST = 9;
	/** How far it warms indoors, sideways and up or down, alone and as a pair. Out in the wind no farther than a campfire, or a little. */
	private static final double[] INDOORS = {8.5, 14.5}, UP = {4.5, 6.5}, OUTDOORS = {3.5, 5.5};

	private record Heat(boolean roof, int two, long at) {
	}

	private static final Map<Level, Map<BlockPos, Heat>> HOT = new WeakHashMap<>();
	private int fuel;

	public HeaterEntity(BlockPos pos, BlockState s) {
		super(ModBlocks.HEATER_ENTITY, pos, s);
	}

	public int fuel() {
		return fuel;
	}

	private static int one() {
		return COAL[Winter.harsh()];
	}

	/** A block of coal fits into an empty one, and whatever was still glowing in there does not count. */
	boolean add(int coals) {
		HeaterEntity other = other();
		int halves = other == null ? 1 : 2;
		if (lasts() * halves + coals * one() >= (MOST * halves + 1) * one()) return false;
		HeaterEntity low = other != null && other.fuel < fuel ? other : this;
		low.fuel += coals * one();
		low.setChanged();
		return true;
	}

	/** The other half of a long heater. */
	private HeaterEntity other() {
		net.minecraft.core.Direction d = HeaterBlock.partner(getBlockState());
		return d != null && level != null && level.getBlockEntity(worldPosition.relative(d)) instanceof HeaterEntity h ? h : null;
	}

	/** How many more ticks it burns. Both halves of a long one burn coal. */
	public int lasts() {
		HeaterEntity other = other();
		return other == null ? fuel : (fuel + other.fuel) / 2;
	}

	static void burn(Level level, BlockPos pos, BlockState s, HeaterEntity heater) {
		if (heater.fuel <= 1) {
			// An empty half gets half of what the other one has.
			HeaterEntity other = heater.other();
			int half = other == null ? 0 : other.fuel / 2;
			if (half > 1) {
				other.fuel -= half;
				heater.fuel += half;
			}
		}
		heater.fuel--;
		if (level.getGameTime() % 10 == 0) {
			heater.setChanged();
			glow(level, pos);
		}
		if (heater.fuel <= 0) {
			heater.fuel = 0;
			HeaterBlock.turn(level, pos, s, false);
		}
	}

	/** It says so again twice a second, for as long as it burns. */
	public static void glow(Level level, BlockPos pos) {
		boolean roof = level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) > pos.getY() + 1;
		HOT.computeIfAbsent(level, l -> new HashMap<>()).put(pos.immutable(), new Heat(roof, HeaterBlock.partner(level.getBlockState(pos)) == null ? 0 : 1, level.getGameTime()));
	}

	/** Is a heater warming this spot? Farther away than a campfire reaches it takes a roof over both. */
	public static boolean warms(Level level, double x, double y, double z, boolean indoors) {
		var hot = HOT.get(level);
		if (hot == null) return false;
		long now = level.getGameTime();
		hot.values().removeIf(h -> now - h.at > 30 || h.at > now);
		for (var e : hot.entrySet()) {
			BlockPos p = e.getKey();
			double far = Math.hypot(p.getX() + 0.5 - x, p.getZ() + 0.5 - z), high = Math.abs(p.getY() - y);
			int two = e.getValue().two;
			if (far <= OUTDOORS[two] && high <= 2.5 || e.getValue().roof && indoors && far <= INDOORS[two] && high <= UP[two]) return true;
		}
		return false;
	}

	/** The coal that was not burned yet falls out. */
	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState s) {
		super.preRemoveSideEffects(pos, s);
		int left = fuel / one();
		if (level != null && left > 0) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), new ItemStack(Items.COAL, left));
	}

	@Override
	protected void saveAdditional(ValueOutput out) {
		super.saveAdditional(out);
		out.putInt("fuel", fuel);
	}

	@Override
	protected void loadAdditional(ValueInput in) {
		super.loadAdditional(in);
		fuel = in.getIntOr("fuel", 0);
	}
}
