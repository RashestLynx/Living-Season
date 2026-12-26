package dev.livingdeer.client;

import net.minecraft.client.model.QuadrupedModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/** Shared by deer and reindeer. Only the reindeer mesh has a saddle. */
public class DeerModel extends QuadrupedModel<DeerRenderState> {
	private final ModelPart antlers;
	private final ModelPart tail;
	private final ModelPart saddle;

	public DeerModel(final ModelPart root) {
		super(root);
		this.antlers = this.head.getChild("antlers");
		this.tail = root.getChild("tail");
		this.saddle = root.hasChild("saddle") ? root.getChild("saddle") : null;
	}

	@Override
	public void setupAnim(final DeerRenderState state) {
		super.setupAnim(state);
		this.antlers.visible = state.antlers && !state.isBaby;
		if (this.saddle != null) {
			this.saddle.visible = state.saddled;
		}

		if (state.isBaby) {
			this.head.xScale = this.head.yScale = this.head.zScale = 1.35F;
		}

		// A running deer flags its white tail.
		this.tail.xRot += Math.clamp((state.walkAnimationSpeed - 0.5F) * 4.0F, 0.0F, 2.2F);

		if (state.airborne) {
			// Gallop through the air: front pair and back pair stretch in opposite directions.
			float stride = Mth.sin(state.ageInTicks * 0.35F) * 0.55F;
			this.rightFrontLeg.xRot = -0.55F + stride;
			this.leftFrontLeg.xRot = -0.35F + stride;
			this.rightHindLeg.xRot = 0.55F - stride;
			this.leftHindLeg.xRot = 0.35F - stride;
		} else {
			this.rightFrontLeg.xRot *= 0.6F;
			this.leftFrontLeg.xRot *= 0.6F;
			this.rightHindLeg.xRot *= 0.6F;
			this.leftHindLeg.xRot *= 0.6F;
		}
	}
}
