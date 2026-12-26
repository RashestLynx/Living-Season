package dev.livingseasons;

import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Biome;
import dev.livingseasons.block.ModBlocks;
import dev.livingseasons.core.SeasonClock;
import dev.livingseasons.core.Tornado;
import dev.livingseasons.net.SeasonPayload;
import dev.livingseasons.net.TornadoPayload;
import dev.livingseasons.world.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LivingSeasons implements ModInitializer {
	public static final String ID = "living_seasons";
	public static final Logger LOG = LoggerFactory.getLogger(ID);

	/** Leaves carried on the wind, streaks of blowing snow, and the white cloud of an avalanche. */
	public static final SimpleParticleType DRIFTING_LEAF = FabricParticleTypes.simple();
	public static final SimpleParticleType SNOW_STREAK = FabricParticleTypes.simple(true);
	public static final SimpleParticleType WIND_LINE = FabricParticleTypes.simple();
	public static final SimpleParticleType MIST = FabricParticleTypes.simple(true);
	public static final SimpleParticleType FOOTPRINT = FabricParticleTypes.simple(true);
	public static final SimpleParticleType SNOW_POWDER = FabricParticleTypes.simple(true);

	/** One ring of a tornado, and a scrap it has picked up. Their place in it is passed where others have a speed. */
	public static final SimpleParticleType FUNNEL = FabricParticleTypes.simple(true);
	public static final SimpleParticleType DEBRIS = FabricParticleTypes.simple(true);

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ID, path);
	}

	@Override
	public void onInitialize() {
		SeasonConfig.load();
		ModBlocks.init();
		dev.livingseasons.item.WarmArmor.init();
		dev.livingseasons.item.Warmth.init();
		Spoilage.init();
		Winter.init();
		ChunkMemory.init();
		CatchUp.init();
		Dunes.init();
		SeasonEngine.init();
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("drifting_leaf"), DRIFTING_LEAF);
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("snow_streak"), SNOW_STREAK);
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("wind_line"), WIND_LINE);
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("mist"), MIST);
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("footprint"), FOOTPRINT);
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("snow_powder"), SNOW_POWDER);
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("funnel"), FUNNEL);
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("debris"), DEBRIS);
		PayloadTypeRegistry.playS2C().register(TornadoPayload.TYPE, TornadoPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(SeasonPayload.TYPE, SeasonPayload.CODEC);

		// Something green for the winter: spruces mixed into the woods that go bare, and a few out in the open.
		spruces("spruce_in_forests", Biomes.FOREST, Biomes.FLOWER_FOREST, Biomes.BIRCH_FOREST, Biomes.OLD_GROWTH_BIRCH_FOREST, Biomes.DARK_FOREST, Biomes.WINDSWEPT_FOREST);
		spruces("spruce_in_the_open", Biomes.PLAINS, Biomes.SUNFLOWER_PLAINS, Biomes.MEADOW, Biomes.CHERRY_GROVE, Biomes.WINDSWEPT_HILLS, Biomes.SWAMP);

		CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> SeasonCommands.register(dispatcher));
		ServerLifecycleEvents.SERVER_STARTED.register(SeasonEngine::start);
		ServerLifecycleEvents.SERVER_STOPPED.register(s -> SeasonEngine.stop());
		ServerTickEvents.START_SERVER_TICK.register(server -> CatchUp.tickStarts());
		ServerTickEvents.END_WORLD_TICK.register(level -> {
			for (var player : level.players()) dev.livingseasons.block.HeldLightBlock.follow(level, player);
			if (level.dimension() == ServerLevel.OVERWORLD) SeasonEngine.tick(level);
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayNetworking.send(handler.player, SeasonPayload.of(SeasonClock.current));
			ServerPlayNetworking.send(handler.player, TornadoPayload.of(Tornado.current));
			SeasonEngine.greet(handler.player);
		});

		// "Deep enough to land in."
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
			!(source.is(DamageTypeTags.IS_FALL) && entity.level() instanceof ServerLevel level && FallLeaves.cushions(level, entity)));

		// One lightning strike on yellow grass is all it takes.
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof LightningBolt && !entity.getTags().contains(SeasonEngine.HARMLESS) && level.dimension() == ServerLevel.OVERWORLD) {
				BlockPos at = entity.blockPosition();
				SeasonEngine.later(3, () -> Wildfire.ignite(level, at.getX(), at.getZ(), 2));
			}
		});

		// Bone meal can't beat winter either.
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			BlockPos pos = hit.getBlockPos();
			var held = player.getItemInHand(hand);
			// Nor does anything take root in frozen ground.
			boolean sowing = held.getItem() instanceof BlockItem seed && seed.getBlock().defaultBlockState().is(BlockTags.CROPS) && level.getBlockState(pos).is(Blocks.FARMLAND);
			if (!sowing && !held.is(Items.BONE_MEAL) || level.dimension() != ServerLevel.OVERWORLD
				|| !Seasonal.is(level.getBiome(pos).value()) || !SeasonClock.current.dormant(pos.getY())) return InteractionResult.PASS;
			player.displayClientMessage(Component.translatable("living_seasons.winter.frozen"), true);
			return InteractionResult.FAIL;
		});
	}

	@SafeVarargs
	private static void spruces(String feature, ResourceKey<Biome>... biomes) {
		BiomeModifications.addFeature(BiomeSelectors.includeByKey(biomes), GenerationStep.Decoration.VEGETAL_DECORATION, ResourceKey.create(Registries.PLACED_FEATURE, id(feature)));
	}
}
