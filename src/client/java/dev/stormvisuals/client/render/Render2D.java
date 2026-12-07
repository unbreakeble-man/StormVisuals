package dev.stormvisuals.client.render;

import dev.stormvisuals.client.render.blur.GaussianBlurEngine;
import dev.stormvisuals.client.render.core.MenuBgRenderState;
import dev.stormvisuals.client.render.core.StormGuiGraphicsAccess;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import dev.stormvisuals.client.render.icon.IconManager;
import dev.stormvisuals.client.render.icon.PngIcon;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

import java.nio.file.Path;

/**
 * Main entry point for StormVisuals 2D GLSL SDF rendering in Minecraft 26.2.
 * <p>
 * Example:
 * <pre>{@code
 * Render2D.rect(20, 20, 180, 90)
 *     .radii(24, 8, 24, 8)
 *     .cornerColors(0xFF6366F1, 0xFFEC4899, 0xFFF59E0B, 0xFF06B6D4)
 *     .border(2f, 0x99FFFFFF)
 *     .glow(14f, 0x55EC4899)
 *     .draw(graphics);
 * }</pre>
 */
public final class Render2D {
	private Render2D() {
	}

	/** Rounded rectangle with up to 4 independent corner radii and 4-corner gradients. */
	public static ShapeBuilder rect(float x, float y, float width, float height) {
		return new ShapeBuilder(ShapeType.ROUNDED_RECT, x, y, width, height);
	}

	/** Exact Euclidean circle centered at (cx, cy) with given radius. */
	public static ShapeBuilder circle(float cx, float cy, float radius) {
		float d = Math.max(radius * 2f, 1f);
		return new ShapeBuilder(ShapeType.CIRCLE, cx - radius, cy - radius, d, d);
	}

	/** Smooth ellipse / oval filling the bounding box (x, y, width, height). */
	public static ShapeBuilder oval(float x, float y, float width, float height) {
		return new ShapeBuilder(ShapeType.OVAL, x, y, width, height);
	}

	/** Arbitrary 3-point triangle with optional corner rounding via {@link ShapeBuilder#radius(float)}. */
	public static ShapeBuilder triangle(float x0, float y0, float x1, float y1, float x2, float y2) {
		float minX = Math.min(x0, Math.min(x1, x2));
		float minY = Math.min(y0, Math.min(y1, y2));
		float maxX = Math.max(x0, Math.max(x1, x2));
		float maxY = Math.max(y0, Math.max(y1, y2));
		float w = Math.max(maxX - minX, 1f);
		float h = Math.max(maxY - minY, 1f);
		float cx = minX + w * 0.5f;
		float cy = minY + h * 0.5f;

		return new ShapeBuilder(ShapeType.TRIANGLE, minX, minY, w, h)
			.setParam(0, x0 - cx)
			.setParam(1, y0 - cy)
			.setParam(2, x1 - cx)
			.setParam(3, y1 - cy)
			.setParam(4, x2 - cx)
			.setParam(5, y2 - cy)
			.setParam(6, 0f);
	}

	/** Regular N-sided polygon centered at (cx, cy) with outer radius and optional corner rounding & rotation. */
	public static ShapeBuilder polygon(float cx, float cy, float radius, int sides) {
		float d = Math.max(radius * 2f, 1f);
		return new ShapeBuilder(ShapeType.REGULAR_POLYGON, cx - radius, cy - radius, d, d)
			.setParam(0, Math.max(3, sides))
			.setParam(1, (float) (-Math.PI / 2.0));
	}

	/** N-pointed star centered at (cx, cy) with outer radius, inner-to-outer ratio (0.15..0.95), and optional rounding. */
	public static ShapeBuilder star(float cx, float cy, float outerRadius, int points, float innerRatio) {
		float d = Math.max(outerRadius * 2f, 1f);
		return new ShapeBuilder(ShapeType.STAR, cx - outerRadius, cy - outerRadius, d, d)
			.setParam(0, Math.max(3, points))
			.setParam(1, (float) (-Math.PI / 2.0))
			.setParam(2, Math.clamp(innerRatio, 0.15f, 0.95f));
	}

	/** Circular arc / progress ring centered at (cx, cy). Angles are in degrees (0 = right, -90 = top). */
	public static ShapeBuilder arc(float cx, float cy, float outerRadius, float startDeg, float sweepDeg, float thickness) {
		float d = Math.max(outerRadius * 2f, 1f);
		return new ShapeBuilder(ShapeType.ARC, cx - outerRadius, cy - outerRadius, d, d)
			.setParam(0, (float) Math.toRadians(startDeg))
			.setParam(1, (float) Math.toRadians(sweepDeg))
			.setParam(2, Math.max(1f, thickness))
			.setParam(3, 1.0f); // rounded caps by default
	}

	/** Complete 360-degree smooth ring centered at (cx, cy). */
	public static ShapeBuilder ring(float cx, float cy, float outerRadius, float thickness) {
		return arc(cx, cy, outerRadius, 0f, 360f, thickness);
	}

	/** Rounded line / capsule from (x0, y0) to (x1, y1) with given half-thickness radius. */
	public static ShapeBuilder capsule(float x0, float y0, float x1, float y1, float radius) {
		float r = Math.max(0.5f, radius);
		float minX = Math.min(x0, x1) - r;
		float minY = Math.min(y0, y1) - r;
		float maxX = Math.max(x0, x1) + r;
		float maxY = Math.max(y0, y1) + r;
		float w = Math.max(maxX - minX, 1f);
		float h = Math.max(maxY - minY, 1f);
		float cx = minX + w * 0.5f;
		float cy = minY + h * 0.5f;

		return new ShapeBuilder(ShapeType.CAPSULE, minX, minY, w, h)
			.setParam(0, x0 - cx)
			.setParam(1, y0 - cy)
			.setParam(2, x1 - cx)
			.setParam(3, y1 - cy)
			.setParam(4, r);
	}

	/** iOS-style superellipse / squircle (exponent typically 3.0 - 5.0). */
	public static ShapeBuilder squircle(float x, float y, float width, float height, float power) {
		return new ShapeBuilder(ShapeType.SQUIRCLE, x, y, width, height)
			.setParam(0, Math.clamp(power, 1.5f, 12.0f));
	}

	/**
	 * Arbitrary 2D polygon (convex or concave) with 3 to 7 vertices in screen space.
	 * Supports optional corner rounding via {@code cornerRadius}.
	 */
	public static ShapeBuilder customPolygon(float[] xs, float[] ys, float cornerRadius) {
		int count = Math.clamp(Math.min(xs.length, ys.length), 3, 7);
		float minX = Float.POSITIVE_INFINITY;
		float minY = Float.POSITIVE_INFINITY;
		float maxX = Float.NEGATIVE_INFINITY;
		float maxY = Float.NEGATIVE_INFINITY;
		for (int i = 0; i < count; i++) {
			minX = Math.min(minX, xs[i]);
			minY = Math.min(minY, ys[i]);
			maxX = Math.max(maxX, xs[i]);
			maxY = Math.max(maxY, ys[i]);
		}
		float w = Math.max(maxX - minX, 1f);
		float h = Math.max(maxY - minY, 1f);
		float cx = minX + w * 0.5f;
		float cy = minY + h * 0.5f;

		ShapeBuilder b = new ShapeBuilder(ShapeType.CUSTOM_POLYGON, minX, minY, w, h)
			.extraPad(Math.max(0f, cornerRadius));
		for (int i = 0; i < count; i++) {
			b.setParam(i * 2, xs[i] - cx);
			b.setParam(i * 2 + 1, ys[i] - cy);
		}
		b.setParam(14, count);
		b.setParam(15, Math.max(0f, cornerRadius));
		return b;
	}

	/** Loads or retrieves a mipmapped high-DPI PNG icon from {@code assets/stormvisuals/textures/icons/<name>.png}. */
	public static PngIcon icon(String name) {
		return IconManager.get().of(name);
	}

	/** Loads or retrieves a mipmapped high-DPI PNG icon from any Minecraft resource {@link Identifier}. */
	public static PngIcon icon(Identifier resourceId) {
		return IconManager.get().load(resourceId);
	}

	/** Loads or retrieves a mipmapped high-DPI PNG icon from an external PNG file on disk. */
	public static PngIcon icon(Path externalFile) {
		return IconManager.get().loadExternal(externalFile);
	}

	/** Draws an optimized Gaussian-blurred frosted glass rounded rectangle over the live world scene. */
	public static void blurRect(
		GuiGraphicsExtractor graphics,
		float x, float y, float width, float height,
		float radius,
		Color4 tintColor,
		float alpha
	) {
		GaussianBlurEngine.get().submitRoundedBlur(graphics, x, y, width, height, radius, radius, radius, radius, tintColor, alpha);
	}

	/** Draws an optimized Gaussian-blurred frosted glass rounded rectangle with 4 independent corner radii. */
	public static void blurRect(
		GuiGraphicsExtractor graphics,
		float x, float y, float width, float height,
		float rTL, float rTR, float rBR, float rBL,
		Color4 tintColor,
		float alpha
	) {
		GaussianBlurEngine.get().submitRoundedBlur(graphics, x, y, width, height, rTL, rTR, rBR, rBL, tintColor, alpha);
	}

	/** Draws a GPU SDF smooth-union metaball bridge connecting two nearby rounded rectangles. */
	public static void metaballBridge(
		GuiGraphicsExtractor graphics,
		float ax, float ay, float aw, float ah, float ra,
		float bx, float by, float bw, float bh, float rb,
		float smoothK,
		Color4 tintColor,
		float alpha,
		boolean useBlur
	) {
		GaussianBlurEngine.get().submitMetaballBridge(
			graphics, ax, ay, aw, ah, ra, bx, by, bw, bh, rb, smoothK, tintColor, alpha, useBlur
		);
	}

	/** Draws a GPU SDF-rounded textured quad with true antialiased transparent corners. */
	public static void roundedTexture(
		GuiGraphicsExtractor graphics,
		Identifier textureId,
		float x, float y, float width, float height,
		float radius,
		float u0, float v0, float u1, float v1,
		float alpha
	) {
		GaussianBlurEngine.get().submitRoundedTexture(
			graphics, textureId, x, y, width, height, radius, u0, v0, u1, v1, Color4.WHITE, alpha
		);
	}

	/** Draws StormVisuals' real-time procedural GLSL monochrome obsidian-silk menu background. */
	public static void menuBackground(
		GuiGraphicsExtractor graphics,
		float width, float height,
		float mouseX, float mouseY,
		float timeSeconds
	) {
		StormGuiGraphicsAccess access = (StormGuiGraphicsAccess) graphics;
		float mx = width > 1f ? Math.clamp(mouseX / width, 0f, 1f) : 0.5f;
		float my = height > 1f ? Math.clamp(mouseY / height, 0f, 1f) : 0.5f;
		access.stormvisuals$submitElement(new MenuBgRenderState(
			StormRenderPipelines.getMenuBg(),
			new Matrix3x2f(graphics.pose()),
			width, height,
			mx, my,
			timeSeconds,
			access.stormvisuals$peekScissor()
		));
	}
}
