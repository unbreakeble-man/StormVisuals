package dev.stormvisuals.client.render;

import dev.stormvisuals.client.render.core.SdfShapeRenderState;
import dev.stormvisuals.client.render.core.ShapeDataAtlas;
import dev.stormvisuals.client.render.core.StormGuiGraphicsAccess;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.joml.Matrix3x2f;

/**
 * Fluent builder for any GLSL SDF shape in StormVisuals.
 * Supports independent per-corner radii, 4-corner / linear / radial / conic gradients,
 * inner/center/outer gradient borders, soft drop shadows / neon glow, glass sheen, and more.
 */
public final class ShapeBuilder {
	private final ShapeType shapeType;
	private float x;
	private float y;
	private float width;
	private float height;

	// Independent corner radii: Top-Left, Top-Right, Bottom-Right, Bottom-Left
	private float radiusTL;
	private float radiusTR;
	private float radiusBR;
	private float radiusBL;

	// 4 independent corner fill colors
	private Color4 colorTL = Color4.WHITE;
	private Color4 colorTR = Color4.WHITE;
	private Color4 colorBR = Color4.WHITE;
	private Color4 colorBL = Color4.WHITE;

	// 4 independent corner border colors
	private Color4 borderTL = Color4.TRANSPARENT;
	private Color4 borderTR = Color4.TRANSPARENT;
	private Color4 borderBR = Color4.TRANSPARENT;
	private Color4 borderBL = Color4.TRANSPARENT;
	private float borderWidth = 0f;
	private BorderAlign borderAlign = BorderAlign.INNER;

	// Shadow / outer glow
	private Color4 shadowColor = Color4.TRANSPARENT;
	private float shadowSoftness = 0f;
	private float shadowSpread = 0f;
	private float shadowOffsetX = 0f;
	private float shadowOffsetY = 0f;

	// Gradient controls
	private GradientMode gradientMode = GradientMode.CORNERS_4;
	private float gradientAngleRad = 0f;
	private float gradientCenterX = 0.5f;
	private float gradientCenterY = 0.5f;
	private float gradientScale = 1.0f;

	// Visual polish
	private float sheenAmount = 0f;
	private float smoothness = 0f; // <= 0 => automatic fwidth subpixel AA
	private float globalAlpha = 1.0f;

	// Shape-specific parameter slots (slots 14..17)
	private final float[] params = new float[16];
	private float extraPad = 0f;

	public ShapeBuilder(ShapeType shapeType, float x, float y, float width, float height) {
		this.shapeType = shapeType;
		this.x = x;
		this.y = y;
		this.width = Math.max(width, 1f);
		this.height = Math.max(height, 1f);
	}

	// ---------- Geometry ----------

	public ShapeBuilder pos(float x, float y) {
		this.x = x;
		this.y = y;
		return this;
	}

	public ShapeBuilder size(float width, float height) {
		this.width = Math.max(width, 1f);
		this.height = Math.max(height, 1f);
		return this;
	}

	public ShapeBuilder radius(float allCorners) {
		float r = Math.max(0f, allCorners);
		this.radiusTL = r;
		this.radiusTR = r;
		this.radiusBR = r;
		this.radiusBL = r;
		return this;
	}

	public ShapeBuilder radii(float topLeft, float topRight, float bottomRight, float bottomLeft) {
		this.radiusTL = Math.max(0f, topLeft);
		this.radiusTR = Math.max(0f, topRight);
		this.radiusBR = Math.max(0f, bottomRight);
		this.radiusBL = Math.max(0f, bottomLeft);
		return this;
	}

	public ShapeBuilder radiusTopLeft(float r) {
		this.radiusTL = Math.max(0f, r);
		return this;
	}

	public ShapeBuilder radiusTopRight(float r) {
		this.radiusTR = Math.max(0f, r);
		return this;
	}

	public ShapeBuilder radiusBottomRight(float r) {
		this.radiusBR = Math.max(0f, r);
		return this;
	}

	public ShapeBuilder radiusBottomLeft(float r) {
		this.radiusBL = Math.max(0f, r);
		return this;
	}

	// ---------- Fill Colors & Gradients ----------

	public ShapeBuilder color(int argb) {
		return color(Color4.ofArgb(argb));
	}

	public ShapeBuilder color(Color4 c) {
		this.colorTL = c;
		this.colorTR = c;
		this.colorBR = c;
		this.colorBL = c;
		return this;
	}

	public ShapeBuilder gradientHorizontal(int leftArgb, int rightArgb) {
		return gradientHorizontal(Color4.ofArgb(leftArgb), Color4.ofArgb(rightArgb));
	}

	public ShapeBuilder gradientHorizontal(Color4 left, Color4 right) {
		this.colorTL = left;
		this.colorBL = left;
		this.colorTR = right;
		this.colorBR = right;
		return this;
	}

	public ShapeBuilder gradientVertical(int topArgb, int bottomArgb) {
		return gradientVertical(Color4.ofArgb(topArgb), Color4.ofArgb(bottomArgb));
	}

	public ShapeBuilder gradientVertical(Color4 top, Color4 bottom) {
		this.colorTL = top;
		this.colorTR = top;
		this.colorBL = bottom;
		this.colorBR = bottom;
		return this;
	}

	public ShapeBuilder gradientDiagonal(int topLeftArgb, int bottomRightArgb) {
		Color4 tl = Color4.ofArgb(topLeftArgb);
		Color4 br = Color4.ofArgb(bottomRightArgb);
		Color4 mid = Color4.lerp(tl, br, 0.5f);
		return cornerColors(tl, mid, br, mid);
	}

	public ShapeBuilder cornerColors(int topLeft, int topRight, int bottomRight, int bottomLeft) {
		return cornerColors(
			Color4.ofArgb(topLeft),
			Color4.ofArgb(topRight),
			Color4.ofArgb(bottomRight),
			Color4.ofArgb(bottomLeft)
		);
	}

	public ShapeBuilder cornerColors(Color4 topLeft, Color4 topRight, Color4 bottomRight, Color4 bottomLeft) {
		this.colorTL = topLeft;
		this.colorTR = topRight;
		this.colorBR = bottomRight;
		this.colorBL = bottomLeft;
		return this;
	}

	public ShapeBuilder colorTopLeft(Color4 c) {
		this.colorTL = c;
		return this;
	}

	public ShapeBuilder colorTopRight(Color4 c) {
		this.colorTR = c;
		return this;
	}

	public ShapeBuilder colorBottomRight(Color4 c) {
		this.colorBR = c;
		return this;
	}

	public ShapeBuilder colorBottomLeft(Color4 c) {
		this.colorBL = c;
		return this;
	}

	public ShapeBuilder gradientMode(GradientMode mode) {
		this.gradientMode = mode;
		return this;
	}

	public ShapeBuilder gradientAngleDeg(float degrees) {
		this.gradientAngleRad = (float) Math.toRadians(degrees);
		return this;
	}

	public ShapeBuilder gradientAngleRad(float radians) {
		this.gradientAngleRad = radians;
		return this;
	}

	public ShapeBuilder gradientCenter(float normX, float normY) {
		this.gradientCenterX = normX;
		this.gradientCenterY = normY;
		return this;
	}

	public ShapeBuilder gradientScale(float scale) {
		this.gradientScale = Math.max(0.05f, scale);
		return this;
	}

	// ---------- Border / Outline ----------

	public ShapeBuilder border(float width, int argb) {
		return border(width, Color4.ofArgb(argb));
	}

	public ShapeBuilder border(float width, Color4 color) {
		this.borderWidth = Math.max(0f, width);
		this.borderTL = color;
		this.borderTR = color;
		this.borderBR = color;
		this.borderBL = color;
		return this;
	}

	public ShapeBuilder border(float width, int topLeft, int topRight, int bottomRight, int bottomLeft) {
		return border(
			width,
			Color4.ofArgb(topLeft),
			Color4.ofArgb(topRight),
			Color4.ofArgb(bottomRight),
			Color4.ofArgb(bottomLeft)
		);
	}

	public ShapeBuilder border(float width, Color4 topLeft, Color4 topRight, Color4 bottomRight, Color4 bottomLeft) {
		this.borderWidth = Math.max(0f, width);
		this.borderTL = topLeft;
		this.borderTR = topRight;
		this.borderBR = bottomRight;
		this.borderBL = bottomLeft;
		return this;
	}

	public ShapeBuilder borderAlign(BorderAlign align) {
		this.borderAlign = align;
		return this;
	}

	// ---------- Shadow & Outer Glow ----------

	public ShapeBuilder glow(float softness, int argb) {
		return shadow(softness, 0f, 0f, 0f, Color4.ofArgb(argb));
	}

	public ShapeBuilder glow(float softness, Color4 color) {
		return shadow(softness, 0f, 0f, 0f, color);
	}

	public ShapeBuilder shadow(float softness, float spread, float offsetX, float offsetY, int argb) {
		return shadow(softness, spread, offsetX, offsetY, Color4.ofArgb(argb));
	}

	public ShapeBuilder shadow(float softness, float spread, float offsetX, float offsetY, Color4 color) {
		this.shadowSoftness = Math.max(0f, softness);
		this.shadowSpread = spread;
		this.shadowOffsetX = offsetX;
		this.shadowOffsetY = offsetY;
		this.shadowColor = color;
		return this;
	}

	// ---------- Effects & Shape-Specific Params ----------

	public ShapeBuilder sheen(float amount) {
		this.sheenAmount = Math.clamp(amount, 0f, 1f);
		return this;
	}

	public ShapeBuilder smoothness(float aaPixels) {
		this.smoothness = Math.max(0f, aaPixels);
		return this;
	}

	public ShapeBuilder alpha(float alpha) {
		this.globalAlpha = Math.clamp(alpha, 0f, 1f);
		return this;
	}

	/** Rotation in degrees for Regular Polygon or Star shapes. */
	public ShapeBuilder rotationDeg(float degrees) {
		this.params[1] = (float) Math.toRadians(degrees);
		return this;
	}

	/** Rounded caps toggle for Arc shapes (default true). */
	public ShapeBuilder roundCaps(boolean rounded) {
		this.params[3] = rounded ? 1.0f : 0.0f;
		return this;
	}

	ShapeBuilder setParam(int index, float value) {
		this.params[index] = value;
		return this;
	}

	ShapeBuilder extraPad(float pad) {
		this.extraPad = Math.max(this.extraPad, pad);
		return this;
	}

	// ---------- Submit to Minecraft 26.2 GuiRenderState ----------

	public void draw(GuiGraphicsExtractor graphics) {
		if (this.globalAlpha <= 0.001f) {
			return;
		}

		float[] buf = new float[ShapeDataAtlas.FLOATS_PER_SHAPE];

		// Slot 0: size, shapeType, smoothness
		buf[0] = this.width;
		buf[1] = this.height;
		buf[2] = this.shapeType.id;
		buf[3] = this.smoothness;

		// Slot 1: 4 independent corner radii
		buf[4] = this.radiusTL;
		buf[5] = this.radiusTR;
		buf[6] = this.radiusBR;
		buf[7] = this.radiusBL;

		// Slots 2..5: 4 corner fill colors
		writeColor(buf, 8, this.colorTL);
		writeColor(buf, 12, this.colorTR);
		writeColor(buf, 16, this.colorBR);
		writeColor(buf, 20, this.colorBL);

		// Slots 6..9: 4 corner border colors
		writeColor(buf, 24, this.borderTL);
		writeColor(buf, 28, this.borderTR);
		writeColor(buf, 32, this.borderBR);
		writeColor(buf, 36, this.borderBL);

		// Slot 10: border & shadow parameters
		buf[40] = this.borderWidth;
		buf[41] = this.borderAlign.value;
		buf[42] = this.shadowSoftness;
		buf[43] = this.shadowSpread;

		// Slot 11: shadow color
		writeColor(buf, 44, this.shadowColor);

		// Slot 12: shadow offset & gradient mode/angle
		buf[48] = this.shadowOffsetX;
		buf[49] = this.shadowOffsetY;
		buf[50] = this.gradientMode.id;
		buf[51] = this.gradientAngleRad;

		// Slot 13: gradient center, scale, sheen
		buf[52] = this.gradientCenterX;
		buf[53] = this.gradientCenterY;
		buf[54] = this.gradientScale;
		buf[55] = this.sheenAmount;

		// Slots 14..17: shape-specific params
		System.arraycopy(this.params, 0, buf, 56, 16);

		ShapeDataAtlas atlas = ShapeDataAtlas.getInstance();
		var textureSetup = atlas.getTextureSetup();
		if (textureSetup == null) {
			return;
		}
		int shapeIndex = atlas.appendShape(buf);
		if (shapeIndex < 0) {
			return;
		}

		// Expand quad bounds cleanly for outer border, shadow/glow, corner inflation, and AA
		float borderOuter = switch (this.borderAlign) {
			case INNER -> 0f;
			case CENTER -> this.borderWidth * 0.5f;
			case OUTER -> this.borderWidth;
		};
		float shadowPad = (this.shadowSoftness > 0f && this.shadowColor.a() > 0.001f)
			? (this.shadowSoftness + Math.max(0f, this.shadowSpread) + 2f)
			: 0f;
		float cornerInflate = 0f;
		if (this.shapeType == ShapeType.TRIANGLE) {
			cornerInflate = Math.max(this.radiusTL, this.params[6]);
		} else if (this.shapeType == ShapeType.CUSTOM_POLYGON) {
			cornerInflate = this.params[15];
		}
		float basePad = Math.max(2f, borderOuter + shadowPad + cornerInflate + this.extraPad + 2f);

		float padLeft = basePad + Math.max(0f, -this.shadowOffsetX);
		float padRight = basePad + Math.max(0f, this.shadowOffsetX);
		float padTop = basePad + Math.max(0f, -this.shadowOffsetY);
		float padBottom = basePad + Math.max(0f, this.shadowOffsetY);

		float qx0 = this.x - padLeft;
		float qy0 = this.y - padTop;
		float qx1 = this.x + this.width + padRight;
		float qy1 = this.y + this.height + padBottom;

		float u0 = -padLeft;
		float v0 = -padTop;
		float u1 = this.width + padRight;
		float v1 = this.height + padBottom;

		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		ScreenRectangle scissor = access.stormvisuals$peekScissor();
		int alphaByte = Math.clamp(Math.round(this.globalAlpha * 255f), 0, 255);

		access.stormvisuals$submitElement(new SdfShapeRenderState(
			StormRenderPipelines.SDF_SHAPE,
			textureSetup,
			new Matrix3x2f(graphics.pose()),
			qx0, qy0, qx1, qy1,
			u0, v0, u1, v1,
			shapeIndex,
			alphaByte,
			scissor
		));
	}

	private static void writeColor(float[] buf, int offset, Color4 c) {
		buf[offset] = c.r();
		buf[offset + 1] = c.g();
		buf[offset + 2] = c.b();
		buf[offset + 3] = c.a();
	}
}
