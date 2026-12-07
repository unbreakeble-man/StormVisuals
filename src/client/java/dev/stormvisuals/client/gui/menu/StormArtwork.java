package dev.stormvisuals.client.gui.menu;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;

/**
 * Pure GPU-geometry primitives for the early splash screen (runs before resource reload completes).
 * Matches StormVisuals' refined obsidian-graphite aesthetic with zero purple AI-slop.
 */
public final class StormArtwork {
	public static final int BACKGROUND = 0xFF07080B;
	static final int INK = 0xFFF4F6F8;
	static final int MUTED = 0xFF6B7280;
	static final int TRACK = 0xFF181B22;

	// Crisp geometric lightning bolt matching StormVisuals' Icons.LOGO silhouette (normalized -1..1)
	private static final float[][] BOLT_QUADS = {
		// Upper blade: top-right peak down to left-mid waist
		{ 0.14f, -0.96f,  0.34f, -0.96f, -0.18f,  0.04f, -0.58f,  0.04f },
		// Center bridge: horizontal crossbar connecting upper & lower blades
		{-0.58f, -0.06f,  0.58f, -0.06f,  0.58f,  0.10f, -0.58f,  0.10f },
		// Lower blade: right-mid waist down to bottom-left tip
		{ 0.18f, -0.04f,  0.58f, -0.04f, -0.12f,  0.96f, -0.32f,  0.96f }
	};

	private StormArtwork() {
	}

	static int fade(int color, float opacity) {
		int a = Math.clamp(Math.round(((color >>> 24) & 0xFF) * opacity), 0, 255);
		return (color & 0x00FFFFFF) | (a << 24);
	}

	/** Draws StormVisuals' crisp vector lightning emblem. */
	static void drawBolt(GuiGraphicsExtractor graphics, float cx, float cy, float size, int color) {
		if (((color >>> 24) & 0xFF) <= 1) return;
		int pad = Math.round(size * 1.4f) + 2;
		graphics.guiRenderState.addGuiElement(new BoltMark(
			new Matrix3x2f(graphics.pose()),
			new ScreenRectangle(Math.round(cx) - pad, Math.round(cy) - pad, pad * 2, pad * 2),
			cx, cy, size, color
		));
	}

	/** Draws a smooth circular arc (for the ring track and live loading progress arc). */
	static void drawRingArc(
		GuiGraphicsExtractor graphics, float cx, float cy,
		float radius, float thickness, float startAngleRad, float sweepRad, int color
	) {
		if (sweepRad <= 0.002f || ((color >>> 24) & 0xFF) <= 1) return;
		int pad = Math.round(radius + thickness) + 2;
		graphics.guiRenderState.addGuiElement(new RingArc(
			new Matrix3x2f(graphics.pose()),
			new ScreenRectangle(Math.round(cx) - pad, Math.round(cy) - pad, pad * 2, pad * 2),
			cx, cy, radius, thickness, startAngleRad, sweepRad, color
		));
	}

	/** Draws a soft circular radial glow disc using fan triangles (center alpha -> 0 at edge). */
	static void drawRadialGlow(GuiGraphicsExtractor graphics, float cx, float cy, float radius, int centerColor) {
		if (radius <= 1f || ((centerColor >>> 24) & 0xFF) <= 1) return;
		int pad = Math.round(radius) + 2;
		graphics.guiRenderState.addGuiElement(new RadialDisc(
			new Matrix3x2f(graphics.pose()),
			new ScreenRectangle(Math.round(cx) - pad, Math.round(cy) - pad, pad * 2, pad * 2),
			cx, cy, radius, centerColor
		));
	}

	/** Draws a smooth rounded pill/panel with optional border. */
	static void drawPanel(
		GuiGraphicsExtractor graphics, float x, float y, float width, float height,
		float radius, float border, int fill, int edge
	) {
		if (width <= 0.5f || height <= 0.5f) return;
		graphics.guiRenderState.addGuiElement(new Panel(
			new Matrix3x2f(graphics.pose()),
			new ScreenRectangle((int) Math.floor(x), (int) Math.floor(y), (int) Math.ceil(width) + 1, (int) Math.ceil(height) + 1),
			x, y, width, height, Math.min(radius, Math.min(width, height) * 0.5f), border, fill, edge
		));
	}

	private interface GuiShape extends GuiElementRenderState {
		@Override
		default RenderPipeline pipeline() {
			return RenderPipelines.GUI;
		}

		@Override
		default TextureSetup textureSetup() {
			return TextureSetup.noTexture();
		}

		@Override
		default ScreenRectangle scissorArea() {
			return null;
		}
	}

	private record BoltMark(
		Matrix3x2f pose, ScreenRectangle bounds, float cx, float cy, float size, int color
	) implements GuiShape {
		@Override
		public void buildVertices(VertexConsumer consumer) {
			for (float[] q : BOLT_QUADS) {
				// Emit vertices in consistent winding order
				for (int i = q.length - 2; i >= 0; i -= 2) {
					consumer.addVertexWith2DPose(this.pose, this.cx + q[i] * this.size, this.cy + q[i + 1] * this.size)
						.setColor(this.color);
				}
			}
		}
	}

	private record RingArc(
		Matrix3x2f pose, ScreenRectangle bounds, float cx, float cy,
		float radius, float thickness, float startAngle, float sweep, int color
	) implements GuiShape {
		@Override
		public void buildVertices(VertexConsumer consumer) {
			int segs = Math.max(8, Math.round(Math.abs(this.sweep) / (float) (Math.PI * 2.0) * 64f));
			float rOut = this.radius + this.thickness * 0.5f;
			float rIn = Math.max(0.5f, this.radius - this.thickness * 0.5f);

			for (int i = 0; i < segs; i++) {
				float a0 = this.startAngle + this.sweep * (i / (float) segs);
				float a1 = this.startAngle + this.sweep * ((i + 1) / (float) segs);
				float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
				float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

				consumer.addVertexWith2DPose(this.pose, this.cx + c0 * rOut, this.cy + s0 * rOut).setColor(this.color);
				consumer.addVertexWith2DPose(this.pose, this.cx + c1 * rOut, this.cy + s1 * rOut).setColor(this.color);
				consumer.addVertexWith2DPose(this.pose, this.cx + c1 * rIn,  this.cy + s1 * rIn ).setColor(this.color);
				consumer.addVertexWith2DPose(this.pose, this.cx + c0 * rIn,  this.cy + s0 * rIn ).setColor(this.color);
			}
		}
	}

	private record RadialDisc(
		Matrix3x2f pose, ScreenRectangle bounds, float cx, float cy, float radius, int centerColor
	) implements GuiShape {
		@Override
		public void buildVertices(VertexConsumer consumer) {
			int segs = 36;
			int edgeColor = this.centerColor & 0x00FFFFFF;
			for (int i = 0; i < segs; i++) {
				double a0 = (Math.PI * 2.0) * i / segs;
				double a1 = (Math.PI * 2.0) * (i + 1) / segs;
				float x0 = this.cx + (float) Math.cos(a0) * this.radius;
				float y0 = this.cy + (float) Math.sin(a0) * this.radius;
				float x1 = this.cx + (float) Math.cos(a1) * this.radius;
				float y1 = this.cy + (float) Math.sin(a1) * this.radius;

				consumer.addVertexWith2DPose(this.pose, this.cx, this.cy).setColor(this.centerColor);
				consumer.addVertexWith2DPose(this.pose, x0, y0).setColor(edgeColor);
				consumer.addVertexWith2DPose(this.pose, x1, y1).setColor(edgeColor);
				consumer.addVertexWith2DPose(this.pose, this.cx, this.cy).setColor(this.centerColor);
			}
		}
	}

	private record Panel(
		Matrix3x2f pose, ScreenRectangle bounds, float x, float y, float w, float h,
		float radius, float border, int fill, int edge
	) implements GuiShape {
		private static final int POINTS_PER_CORNER = 7;
		private static final int TOTAL_POINTS = 4 * POINTS_PER_CORNER;

		@Override
		public void buildVertices(VertexConsumer consumer) {
			float midX = this.x + this.w * 0.5f;
			float midY = this.y + this.h * 0.5f;
			float ir = Math.max(0f, this.radius - this.border);
			float[] outer = corner(0, this.radius);
			float[] inner = corner(0, ir);
			boolean drawBorder = this.border > 0.05f && (((this.edge >>> 24) & 0xFF) > 0);
			boolean drawFill = (((this.fill >>> 24) & 0xFF) > 0);

			for (int i = 1; i <= TOTAL_POINTS; i++) {
				float[] nextOuter = corner(i % TOTAL_POINTS, this.radius);
				float[] nextInner = corner(i % TOTAL_POINTS, ir);
				if (drawBorder) {
					quad(consumer, outer[0], outer[1], nextOuter[0], nextOuter[1], nextInner[0], nextInner[1], inner[0], inner[1], this.edge);
				}
				if (drawFill) {
					quad(consumer, midX, midY, inner[0], inner[1], nextInner[0], nextInner[1], midX, midY, this.fill);
				}
				outer = nextOuter;
				inner = nextInner;
			}
		}

		private float[] corner(int index, float r) {
			int corner = index / POINTS_PER_CORNER;
			int step = index % POINTS_PER_CORNER;
			double angle = -(Math.PI / 2.0) * (corner + step / (double) (POINTS_PER_CORNER - 1));
			float cx = (corner == 0 || corner == 3) ? (this.x + this.w - this.radius) : (this.x + this.radius);
			float cy = (corner < 2) ? (this.y + this.radius) : (this.y + this.h - this.radius);
			return new float[] { cx + r * (float) Math.cos(angle), cy + r * (float) Math.sin(angle) };
		}

		private void quad(VertexConsumer c, float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy, int col) {
			c.addVertexWith2DPose(this.pose, ax, ay).setColor(col);
			c.addVertexWith2DPose(this.pose, bx, by).setColor(col);
			c.addVertexWith2DPose(this.pose, cx, cy).setColor(col);
			c.addVertexWith2DPose(this.pose, dx, dy).setColor(col);
		}
	}
}
