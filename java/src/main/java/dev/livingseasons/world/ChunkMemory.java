package dev.livingseasons.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.livingseasons.LivingSeasons;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What each chunk looked like before the season changed it: leaves that dropped, plants and crops under the snow,
 * water under the ice. Saved with the chunk, so spring puts back exactly what winter took.
 */
public class ChunkMemory {
	private record Saved(BlockState state, List<Long> at) {
		static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
			BlockState.CODEC.fieldOf("state").forGetter(Saved::state),
			Codec.LONG.listOf().fieldOf("at").forGetter(Saved::at)).apply(i, Saved::new));
	}

	private static final Codec<ChunkMemory> CODEC = Saved.CODEC.listOf().xmap(ChunkMemory::read, ChunkMemory::write);
	private static final AttachmentType<ChunkMemory> TYPE = AttachmentRegistry.createPersistent(LivingSeasons.id("memory"), CODEC);

	private final Int2ObjectOpenHashMap<Map<BlockPos, BlockState>> columns = new Int2ObjectOpenHashMap<>();
	private LevelChunk chunk;

	public static void init() {
	}

	public static ChunkMemory of(LevelChunk chunk) {
		ChunkMemory m = chunk.getAttached(TYPE);
		if (m == null) {
			m = new ChunkMemory();
			chunk.setAttached(TYPE, m);
		}
		m.chunk = chunk;
		return m;
	}

	private static int key(BlockPos pos) {
		return (pos.getX() & 15) | (pos.getZ() & 15) << 4;
	}

	public BlockState get(BlockPos pos) {
		Map<BlockPos, BlockState> col = columns.get(key(pos));
		return col == null ? null : col.get(pos);
	}

	public void put(BlockPos pos, BlockState state) {
		columns.computeIfAbsent(key(pos), k -> new HashMap<>(4)).put(pos.immutable(), state);
		if (chunk != null) chunk.markUnsaved();
	}

	public BlockState forget(BlockPos pos) {
		Map<BlockPos, BlockState> col = columns.get(key(pos));
		if (col == null) return null;
		BlockState old = col.remove(pos);
		if (col.isEmpty()) columns.remove(key(pos));
		if (old != null && chunk != null) chunk.markUnsaved();
		return old;
	}

	/** Snapshot of everything remembered in one column. */
	public List<Map.Entry<BlockPos, BlockState>> column(int x, int z) {
		Map<BlockPos, BlockState> col = columns.get((x & 15) | (z & 15) << 4);
		return col == null ? List.of() : List.copyOf(col.entrySet());
	}

	private static ChunkMemory read(List<Saved> saved) {
		ChunkMemory m = new ChunkMemory();
		for (Saved s : saved) for (long at : s.at) m.put(BlockPos.of(at), s.state);
		return m;
	}

	private List<Saved> write() {
		Map<BlockState, List<Long>> by = new HashMap<>();
		for (var col : columns.values()) col.forEach((p, s) -> by.computeIfAbsent(s, k -> new ArrayList<>()).add(p.asLong()));
		return by.entrySet().stream().map(e -> new Saved(e.getKey(), e.getValue())).toList();
	}
}
