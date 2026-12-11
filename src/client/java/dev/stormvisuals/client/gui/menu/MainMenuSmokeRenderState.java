package dev.stormvisuals.client.gui.menu;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fc;

record MainMenuSmokeRenderState(
	RenderPipeline pipeline, Matrix3x2fc pose, int width, int height, long frameNanos,
	@Nullable ScreenRectangle scissorArea
) implements GuiElementRenderState {
	private static final long LOOP_NANOS = 96_000_000_000L;

	@Override
	public TextureSetup textureSetup() {
		return TextureSetup.noTexture();
	}

	@Override
	public ScreenRectangle bounds() {
		return new ScreenRectangle(0, 0, this.width, this.height);
	}

	@Override
	public void buildVertices(VertexConsumer consumer) {
		// Slow, smooth 240s loop (2.5x slower than 96s), keeping LOOP_NANOS field intact for HotSwap.
		long loopNanos = 240_000_000_000L;
		int phase = (int) (Math.floorMod(this.frameNanos, loopNanos) * 0x1000000L / loopNanos);
		int fraction = phase & 255;
		int low = (phase >>> 8) & 255;
		int high = phase >>> 16;

		consumer.addVertexWith2DPose(this.pose, 0f, 0f).setUv(0f, 0f).setColor(fraction, 0, low, high);
		consumer.addVertexWith2DPose(this.pose, 0f, this.height).setUv(0f, 1f).setColor(fraction, 0, low, high);
		consumer.addVertexWith2DPose(this.pose, this.width, this.height).setUv(1f, 1f).setColor(fraction, 0, low, high);
		consumer.addVertexWith2DPose(this.pose, this.width, 0f).setUv(1f, 0f).setColor(fraction, 0, low, high);
	}
}
