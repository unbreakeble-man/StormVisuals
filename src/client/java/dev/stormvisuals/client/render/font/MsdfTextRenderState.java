package dev.stormvisuals.client.render.font;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fc;

import java.util.List;

/**
 * Sub-pixel precision batched MTSDF text render state for Minecraft 26.2's GuiRenderer.
 */
public record MsdfTextRenderState(
	RenderPipeline pipeline,
	TextureSetup textureSetup,
	Matrix3x2fc pose,
	List<GlyphQuad> quads,
	@Nullable ScreenRectangle scissorArea,
	@Nullable ScreenRectangle bounds
) implements GuiElementRenderState {

	public record GlyphQuad(
		float x0, float y0, float x1, float y1,
		float u0, float v0, float u1, float v1,
		int colorLeft, int colorRight
	) {
	}

	public static MsdfTextRenderState create(
		RenderPipeline pipeline,
		TextureSetup textureSetup,
		Matrix3x2fc pose,
		List<GlyphQuad> quads,
		@Nullable ScreenRectangle scissorArea
	) {
		float minX = Float.POSITIVE_INFINITY;
		float minY = Float.POSITIVE_INFINITY;
		float maxX = Float.NEGATIVE_INFINITY;
		float maxY = Float.NEGATIVE_INFINITY;
		for (GlyphQuad q : quads) {
			if (q.x0 < minX) minX = q.x0;
			if (q.y0 < minY) minY = q.y0;
			if (q.x1 > maxX) maxX = q.x1;
			if (q.y1 > maxY) maxY = q.y1;
		}
		ScreenRectangle bounds = null;
		if (minX < maxX && minY < maxY) {
			int ix0 = (int) Math.floor(minX) - 1;
			int iy0 = (int) Math.floor(minY) - 1;
			int ix1 = (int) Math.ceil(maxX) + 1;
			int iy1 = (int) Math.ceil(maxY) + 1;
			ScreenRectangle rect = new ScreenRectangle(ix0, iy0, Math.max(1, ix1 - ix0), Math.max(1, iy1 - iy0))
				.transformMaxBounds(pose);
			bounds = scissorArea != null ? scissorArea.intersection(rect) : rect;
		}
		return new MsdfTextRenderState(pipeline, textureSetup, pose, quads, scissorArea, bounds);
	}

	@Override
	public void buildVertices(VertexConsumer consumer) {
		for (GlyphQuad q : this.quads) {
			consumer.addVertexWith2DPose(this.pose, q.x0, q.y0).setUv(q.u0, q.v0).setColor(q.colorLeft);
			consumer.addVertexWith2DPose(this.pose, q.x0, q.y1).setUv(q.u0, q.v1).setColor(q.colorLeft);
			consumer.addVertexWith2DPose(this.pose, q.x1, q.y1).setUv(q.u1, q.v1).setColor(q.colorRight);
			consumer.addVertexWith2DPose(this.pose, q.x1, q.y0).setUv(q.u1, q.v0).setColor(q.colorRight);
		}
	}
}
