package dev.livingfurniture;

import dev.livingfurniture.block.ModBlocks;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;

public class LivingFurniture implements ModInitializer {
	public static final String ID = "living_furniture";

	public static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath(ID, name);
	}

	@Override
	public void onInitialize() {
		ModBlocks.init();
	}
}
