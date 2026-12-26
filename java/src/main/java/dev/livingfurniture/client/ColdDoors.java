package dev.livingfurniture.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.livingfurniture.LivingFurniture;
import dev.livingfurniture.block.StorageBlock;
import dev.livingfurniture.block.StorageEntity;
import dev.livingfurniture.block.FreezerBlock;
import dev.livingfurniture.block.ModBlocks;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.SimpleUnbakedExtraModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;

/** Swings the door of a fridge and the lid of a freezer. While they are shut the block shows them itself, and nothing is drawn here. */
public class ColdDoors implements BlockEntityRenderer<StorageEntity, ColdDoors.State> {
	public static class State extends BlockEntityRenderState {
		float swing;
	}

	private static final ExtraModelKey<BlockStateModel> DOOR = key("fridge_door"), LID = key("freezer_lid"), LEFT = key("freezer_left_lid"), RIGHT = key("freezer_right_lid");

	private static ExtraModelKey<BlockStateModel> key(String name) {
		return ExtraModelKey.create(() -> name);
	}

	public static void register() {
		ModelLoadingPlugin.register(c -> {
			c.addModel(DOOR, SimpleUnbakedExtraModel.blockStateModel(LivingFurniture.id("block/fridge_door")));
			c.addModel(LID, SimpleUnbakedExtraModel.blockStateModel(LivingFurniture.id("block/freezer_lid")));
			c.addModel(LEFT, SimpleUnbakedExtraModel.blockStateModel(LivingFurniture.id("block/freezer_left_lid")));
			c.addModel(RIGHT, SimpleUnbakedExtraModel.blockStateModel(LivingFurniture.id("block/freezer_right_lid")));
		});
		BlockEntityRenderers.register(ModBlocks.STORAGE, c -> new ColdDoors());
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(StorageEntity box, State to, float partial, Vec3 camera, ModelFeatureRenderer.CrumblingOverlay cracks) {
		BlockEntityRenderer.super.extractRenderState(box, to, partial, camera, cracks);
		float shut = 1 - box.openness(partial);
		// Quick at first and then slowing down, like a chest.
		to.swing = 1 - shut * shut * shut;
	}

	@Override
	public void submit(State at, PoseStack pose, SubmitNodeCollector to, CameraRenderState camera) {
		BlockState s = at.blockState;
		if (!(s.getBlock() instanceof StorageBlock b) || b.slower() == 1 || !s.getValue(StorageBlock.OPEN)) return;
		boolean freezer = s.getBlock() instanceof FreezerBlock;
		ChestType type = freezer ? s.getValue(FreezerBlock.TYPE) : ChestType.SINGLE;
		BlockStateModel model = Minecraft.getInstance().getModelManager().getModel(!freezer ? DOOR : type == ChestType.LEFT ? LEFT : type == ChestType.RIGHT ? RIGHT : LID);
		if (model == null) return;
		pose.pushPose();
		pose.translate(0.5F, 0, 0.5F);
		pose.mulPose(Axis.YP.rotationDegrees(180 - s.getValue(StorageBlock.FACING).toYRot()));
		pose.translate(-0.5F, 0, -0.5F);
		if (freezer) {
			pose.translate(0, 14.5F / 16, 14.5F / 16);
			pose.mulPose(Axis.XP.rotationDegrees(90 * at.swing));
			pose.translate(0, -14.5F / 16, -14.5F / 16);
		} else {
			pose.translate(1 / 16F, 0, 2 / 16F);
			pose.mulPose(Axis.YP.rotationDegrees(90 * at.swing));
			pose.translate(-1 / 16F, 0, -2 / 16F);
		}
		to.submitBlockModel(pose, Sheets.solidBlockSheet(), model, 1, 1, 1, at.lightCoords, OverlayTexture.NO_OVERLAY, 0);
		pose.popPose();
	}
}
