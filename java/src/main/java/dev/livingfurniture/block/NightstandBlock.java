package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.BaseEntityBlock;

/** One block with a drawer that slides out. */
public class NightstandBlock extends StorageBlock {
	public NightstandBlock(Properties props) {
		super(props);
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return simpleCodec(NightstandBlock::new);
	}

	@Override
	public int slower() {
		return 1;
	}
}
