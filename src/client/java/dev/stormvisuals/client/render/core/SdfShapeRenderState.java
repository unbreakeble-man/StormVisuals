package dev.stormvisuals.client.render.core;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fc;

public record SdfShapeRenderState(
	RenderPipeline pipeline,
	TextureSetup textureSetup,
	Matrix3x2fc pose,
	float x0,
	float y0,
	float x1,
	float y1,
	float u0,
	float v0,
	float u1,
	float v1,
	int shapeIndex,
	int alphaByte,
	@Nullable ScreenRectangle scissorArea,
	@Nullable ScreenRectangle bounds
) implements GuiElementRenderState {

	public SdfShapeRenderState(
		RenderPipeline pipeline,
		TextureSetup textureSetup,
		Matrix3x2fc pose,
		float x0,
		float y0,
		float x1,
		float y1,
		float u0,
		float v0,
		float u1,
		float v1,
		int shapeIndex,
		int alphaByte,
		@Nullable ScreenRectangle scissorArea
	) {
		this(
			pipeline,
			textureSetup,
			pose,
			x0, y0, x1, y1,
			u0, v0, u1, v1,
			shapeIndex,
			alphaByte,
			scissorArea,
			computeBounds(x0, y0, x1, y1, pose, scissorArea)
		);
	}

	@Override
	public void buildVertices(VertexConsumer consumer) {
		int lo = this.shapeIndex & 0xFF;
		int hi = (this.shapeIndex >> 8) & 0xFF;
		int a = Math.clamp(this.alphaByte, 0, 255);

		consumer.addVertexWith2DPose(this.pose, this.x0, this.y0).setUv(this.u0, this.v0).setColor(lo, hi, 0, a);
		consumer.addVertexWith2DPose(this.pose, this.x0, this.y1).setUv(this.u0, this.v1).setColor(lo, hi, 0, a);
		consumer.addVertexWith2DPose(this.pose, this.x1, this.y1).setUv(this.u1, this.v1).setColor(lo, hi, 0, a);
		consumer.addVertexWith2DPose(this.pose, this.x1, this.y0).setUv(this.u1, this.v0).setColor(lo, hi, 0, a);
	}

	@Nullable
	private static ScreenRectangle computeBounds(
		float x0, float y0, float x1, float y1,
		Matrix3x2fc pose,
		@Nullable ScreenRectangle scissorArea
	) {
		int ix0 = (int) Math.floor(x0);
		int iy0 = (int) Math.floor(y0);
		int ix1 = (int) Math.ceil(x1);
		int iy1 = (int) Math.ceil(y1);
		ScreenRectangle rect = new ScreenRectangle(ix0, iy0, Math.max(1, ix1 - ix0), Math.max(1, iy1 - iy0))
			.transformMaxBounds(pose);
		return scissorArea != null ? scissorArea.intersection(rect) : rect;
	}
}
