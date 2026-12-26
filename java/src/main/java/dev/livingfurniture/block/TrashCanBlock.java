package dev.livingfurniture.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** What lies in it is gone once the last one to look inside closes it. */
public class TrashCanBlock extends CaseBlock {
	public TrashCanBlock(Properties props) {
		super(props, Block.box(3, 0, 3, 13, 14.5, 13));
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return simpleCodec(TrashCanBlock::new);
	}
}
