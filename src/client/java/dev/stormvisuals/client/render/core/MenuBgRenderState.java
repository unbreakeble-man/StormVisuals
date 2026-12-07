package dev.stormvisuals.client.render.core;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fc;

/**
 * Full-screen procedural GLSL menu background render state.
 */
public record MenuBgRenderState(
	RenderPipeline pipeline,
	Matrix3x2fc pose,
	float width,
	float height,
	float mouseXNorm,
	float mouseYNorm,
	float timeSeconds,
	@Nullable ScreenRectangle scissorArea,
	@Nullable ScreenRectangle bounds
) implements GuiElementRenderState {

	public MenuBgRenderState(
		RenderPipeline pipeline,
		Matrix3x2fc pose,
		float width,
		float height,
		float mouseXNorm,
		float mouseYNorm,
		float timeSeconds,
		@Nullable ScreenRectangle scissorArea
	) {
		this(
			pipeline,
			pose,
			width,
			height,
			mouseXNorm,
			mouseYNorm,
			timeSeconds,
			scissorArea,
			new ScreenRectangle(0, 0, Math.max(1, (int) Math.ceil(width)), Math.max(1, (int) Math.ceil(height)))
		);
	}

	@Override
	public TextureSetup textureSetup() {
		return TextureSetup.noTexture();
	}

	@Override
	public void buildVertices(VertexConsumer consumer) {
		float aspect = this.height > 1f ? (this.width / this.height) : 1.777f;
		int mr = Math.clamp(Math.round(this.mouseXNorm * 255f), 0, 255);
		int mg = Math.clamp(Math.round(this.mouseYNorm * 255f), 0, 255);
		int tTicks = ((int) (this.timeSeconds * 120.0f)) & 0xFFFF;
		int tLo = tTicks & 0xFF;
		int tHi = (tTicks >> 8) & 0xFF;

		consumer.addVertexWith2DPose(this.pose, 0f, 0f).setUv(0f, 0f).setColor(mr, mg, tLo, tHi);
		consumer.addVertexWith2DPose(this.pose, 0f, this.height).setUv(0f, 1f).setColor(mr, mg, tLo, tHi);
		consumer.addVertexWith2DPose(this.pose, this.width, this.height).setUv(aspect, 1f).setColor(mr, mg, tLo, tHi);
		consumer.addVertexWith2DPose(this.pose, this.width, 0f).setUv(aspect, 0f).setColor(mr, mg, tLo, tHi);
	}
}
