package dev.stormvisuals.client.render.icon;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fc;

/**
 * Sub-pixel precision quad render state for mipmapped PNG icons with 4-corner tinting & rotation support.
 */
public record PngIconRenderState(
	RenderPipeline pipeline,
	TextureSetup textureSetup,
	Matrix3x2fc pose,
	float x0, float y0,
	float x1, float y1,
	float x2, float y2,
	float x3, float y3,
	int colTL, int colBL, int colBR, int colTR,
	@Nullable ScreenRectangle scissorArea,
	@Nullable ScreenRectangle bounds
) implements GuiElementRenderState {

	public static PngIconRenderState axisAligned(
		RenderPipeline pipeline,
		TextureSetup textureSetup,
		Matrix3x2fc pose,
		float x, float y, float w, float h,
		int colTL, int colTR, int colBR, int colBL,
		@Nullable ScreenRectangle scissorArea
	) {
		return create(
			pipeline, textureSetup, pose,
			x, y,
			x, y + h,
			x + w, y + h,
			x + w, y,
			colTL, colBL, colBR, colTR,
			scissorArea
		);
	}

	public static PngIconRenderState create(
		RenderPipeline pipeline,
		TextureSetup textureSetup,
		Matrix3x2fc pose,
		float x0, float y0,
		float x1, float y1,
		float x2, float y2,
		float x3, float y3,
		int colTL, int colBL, int colBR, int colTR,
		@Nullable ScreenRectangle scissorArea
	) {
		float minX = Math.min(Math.min(x0, x1), Math.min(x2, x3));
		float minY = Math.min(Math.min(y0, y1), Math.min(y2, y3));
		float maxX = Math.max(Math.max(x0, x1), Math.max(x2, x3));
		float maxY = Math.max(Math.max(y0, y1), Math.max(y2, y3));
		int ix0 = (int) Math.floor(minX) - 1;
		int iy0 = (int) Math.floor(minY) - 1;
		int ix1 = (int) Math.ceil(maxX) + 1;
		int iy1 = (int) Math.ceil(maxY) + 1;
		ScreenRectangle rect = new ScreenRectangle(ix0, iy0, Math.max(1, ix1 - ix0), Math.max(1, iy1 - iy0))
			.transformMaxBounds(pose);
		ScreenRectangle bounds = scissorArea != null ? scissorArea.intersection(rect) : rect;
		return new PngIconRenderState(
			pipeline, textureSetup, pose,
			x0, y0, x1, y1, x2, y2, x3, y3,
			colTL, colBL, colBR, colTR,
			scissorArea, bounds
		);
	}

	@Override
	public void buildVertices(VertexConsumer consumer) {
		consumer.addVertexWith2DPose(this.pose, this.x0, this.y0).setUv(0f, 0f).setColor(this.colTL);
		consumer.addVertexWith2DPose(this.pose, this.x1, this.y1).setUv(0f, 1f).setColor(this.colBL);
		consumer.addVertexWith2DPose(this.pose, this.x2, this.y2).setUv(1f, 1f).setColor(this.colBR);
		consumer.addVertexWith2DPose(this.pose, this.x3, this.y3).setUv(1f, 0f).setColor(this.colTR);
	}
}
