package dev.livingdeer.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.livingdeer.Deer;
import dev.livingdeer.LivingDeer;
import dev.livingdeer.Reindeer;
import java.util.function.BiConsumer;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.animal.Animal;

public class DeerRenderer<T extends Animal> extends MobRenderer<T, DeerRenderState, DeerModel> {
	public static final ModelLayerLocation DEER_LAYER = new ModelLayerLocation(LivingDeer.id("deer"), "main");
	public static final ModelLayerLocation REINDEER_LAYER = new ModelLayerLocation(LivingDeer.id("reindeer"), "main");
	private static final float BABY_SCALE = 0.5F;

	private final Identifier adultTexture;
	private final Identifier babyTexture;
	private final float adultScale;
	private final BiConsumer<T, DeerRenderState> extractor;

	private DeerRenderer(
		final EntityRendererProvider.Context context, final ModelLayerLocation layer, final String adult, final String baby,
		final float adultScale, final BiConsumer<T, DeerRenderState> extractor
	) {
		super(context, new DeerModel(context.bakeLayer(layer)), 0.6F);
		this.adultTexture = LivingDeer.id("textures/entity/" + adult + ".png");
		this.babyTexture = LivingDeer.id("textures/entity/" + baby + ".png");
		this.adultScale = adultScale;
		this.extractor = extractor;
	}

	public static DeerRenderer<Deer> deer(final EntityRendererProvider.Context context) {
		return new DeerRenderer<>(context, DEER_LAYER, "deer/deer", "deer/fawn", 1.0F, (deer, state) -> state.antlers = deer.isBuck());
	}

	public static DeerRenderer<Reindeer> reindeer(final EntityRendererProvider.Context context) {
		return new DeerRenderer<>(context, REINDEER_LAYER, "reindeer/reindeer", "reindeer/calf", 1.15F, (reindeer, state) -> {
			state.antlers = true;
			state.saddled = reindeer.isSaddled();
			state.airborne = reindeer.isAirborneWithRider();
		});
	}

	@Override
	public DeerRenderState createRenderState() {
		return new DeerRenderState();
	}

	@Override
	public void extractRenderState(final T entity, final DeerRenderState state, final float partialTicks) {
		super.extractRenderState(entity, state, partialTicks);
		this.extractor.accept(entity, state);
	}

	@Override
	public Identifier getTextureLocation(final DeerRenderState state) {
		return state.isBaby ? this.babyTexture : this.adultTexture;
	}

	@Override
	protected void scale(final DeerRenderState state, final PoseStack poseStack) {
		float scale = state.isBaby ? this.adultScale * BABY_SCALE : this.adultScale;
		poseStack.scale(scale, scale, scale);
	}
}
