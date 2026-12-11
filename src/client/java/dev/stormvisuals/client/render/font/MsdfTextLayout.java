package dev.stormvisuals.client.render.font;

import dev.stormvisuals.client.render.Color4;

import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/** Shared glyph positions for measuring and drawing a single line of atlas text. */
final class MsdfTextLayout<G> {

	private final String text;
	private final float size;
	private final Map<Integer, G> glyphs;
	private final Map<Long, Float> kerning;
	private final ToDoubleFunction<G> advance;
	private int endIndex;
	private int codePoint;
	private int previous = -1;
	private int markSource;
	private G glyph;
	private float x;
	private float endX;

	MsdfTextLayout(String text, float size, Map<Integer, G> glyphs, Map<Long, Float> kerning, ToDoubleFunction<G> advance) {
		this.text = text;
		this.size = size;
		this.glyphs = glyphs;
		this.kerning = kerning;
		this.advance = advance;
	}

	boolean next() {
		while (this.endIndex < this.text.length()) {
			this.codePoint = this.text.codePointAt(this.endIndex);
			this.endIndex += Character.charCount(this.codePoint);
			int resolved = this.codePoint;
			this.markSource = 0;
			this.glyph = this.glyphs.get(resolved);
			if (this.glyph == null) {
				resolved = MsdfCompositeGlyphs.baseCodePoint(this.codePoint);
				if (resolved != this.codePoint) {
					this.glyph = this.glyphs.get(resolved);
					this.markSource = MsdfCompositeGlyphs.markSourceCodePoint(this.codePoint);
				}
			}
			if (this.glyph == null) {
				resolved = '?';
				this.markSource = 0;
				this.glyph = this.glyphs.get(resolved);
				if (this.glyph == null) continue;
			}
			this.x = this.endX + kerningTo(resolved);
			this.endX = this.x + (float) this.advance.applyAsDouble(this.glyph) * this.size;
			this.previous = resolved;
			return true;
		}
		return false;
	}

	float kerningTo(int next) {
		if (this.previous < 0 || this.kerning.isEmpty()) return 0f;
		long pair = ((long) this.previous << 32) | (next & 0xFFFFFFFFL);
		return this.kerning.getOrDefault(pair, 0f) * this.size;
	}

	int codePoint() { return this.codePoint; }
	int endIndex() { return this.endIndex; }
	int markSource() { return this.markSource; }
	G glyph() { return this.glyph; }
	float x() { return this.x; }
	float endX() { return this.endX; }

	static void appendClippedQuad(
		List<MsdfTextRenderState.GlyphQuad> quads,
		float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1,
		Color4 color, float clipLeft, float clipRight, float fadeWidth, float leftFade, float rightFade
	) {
		float clippedLeft = Math.max(x0, clipLeft);
		float clippedRight = Math.min(x1, clipRight);
		if (clippedLeft >= clippedRight) return;

		float uScale = (u1 - u0) / (x1 - x0);
		float clippedU0 = u0 + (clippedLeft - x0) * uScale;
		float clippedU1 = u1 + (clippedRight - x1) * uScale;
		float alphaLeft = edgeAlpha(clippedLeft, clipLeft, clipRight, fadeWidth, leftFade, rightFade);
		float alphaRight = edgeAlpha(clippedRight, clipLeft, clipRight, fadeWidth, leftFade, rightFade);
		if (alphaLeft > 0.004f || alphaRight > 0.004f) {
			quads.add(new MsdfTextRenderState.GlyphQuad(
				clippedLeft, y0, clippedRight, y1, clippedU0, v0, clippedU1, v1,
				color.mulAlpha(alphaLeft).toArgb(), color.mulAlpha(alphaRight).toArgb()
			));
		}
	}

	private static float edgeAlpha(float x, float left, float right, float width, float leftFade, float rightFade) {
		float leftT = Math.clamp((x - left) / width, 0f, 1f);
		float rightT = Math.clamp((right - x) / width, 0f, 1f);
		float leftAlpha = 1f - (1f - leftT * leftT * (3f - 2f * leftT)) * leftFade;
		float rightAlpha = 1f - (1f - rightT * rightT * (3f - 2f * rightT)) * rightFade;
		return Math.min(leftAlpha, rightAlpha);
	}
}
