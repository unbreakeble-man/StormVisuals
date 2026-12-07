package dev.stormvisuals.client.render;

/**
 * Immutable RGBA color in [0..1] float space with ARGB/HSB conversion helpers.
 */
public record Color4(float r, float g, float b, float a) {
	public static final Color4 TRANSPARENT = new Color4(0f, 0f, 0f, 0f);
	public static final Color4 WHITE = new Color4(1f, 1f, 1f, 1f);
	public static final Color4 BLACK = new Color4(0f, 0f, 0f, 1f);

	public static Color4 ofArgb(int argb) {
		float a = ((argb >>> 24) & 0xFF) / 255.0f;
		float r = ((argb >>> 16) & 0xFF) / 255.0f;
		float g = ((argb >>> 8) & 0xFF) / 255.0f;
		float b = (argb & 0xFF) / 255.0f;
		return new Color4(r, g, b, a);
	}

	public static Color4 ofRgb(int rgb, float alpha) {
		float r = ((rgb >>> 16) & 0xFF) / 255.0f;
		float g = ((rgb >>> 8) & 0xFF) / 255.0f;
		float b = (rgb & 0xFF) / 255.0f;
		return new Color4(r, g, b, Math.clamp(alpha, 0f, 1f));
	}

	public static Color4 rgba(int r, int g, int b, int a) {
		return new Color4(
			Math.clamp(r, 0, 255) / 255.0f,
			Math.clamp(g, 0, 255) / 255.0f,
			Math.clamp(b, 0, 255) / 255.0f,
			Math.clamp(a, 0, 255) / 255.0f
		);
	}

	public static Color4 hsb(float hue, float saturation, float brightness, float alpha) {
		float h = ((hue % 1.0f) + 1.0f) % 1.0f;
		float s = Math.clamp(saturation, 0f, 1f);
		float v = Math.clamp(brightness, 0f, 1f);
		float a = Math.clamp(alpha, 0f, 1f);

		if (s <= 0.0001f) {
			return new Color4(v, v, v, a);
		}
		float sector = h * 6.0f;
		int i = (int) Math.floor(sector);
		float f = sector - i;
		float p = v * (1.0f - s);
		float q = v * (1.0f - s * f);
		float t = v * (1.0f - s * (1.0f - f));
		return switch (i % 6) {
			case 0 -> new Color4(v, t, p, a);
			case 1 -> new Color4(q, v, p, a);
			case 2 -> new Color4(p, v, t, a);
			case 3 -> new Color4(p, q, v, a);
			case 4 -> new Color4(t, p, v, a);
			default -> new Color4(v, p, q, a);
		};
	}

	public static Color4 lerp(Color4 c0, Color4 c1, float t) {
		float k = Math.clamp(t, 0f, 1f);
		return new Color4(
			c0.r + (c1.r - c0.r) * k,
			c0.g + (c1.g - c0.g) * k,
			c0.b + (c1.b - c0.b) * k,
			c0.a + (c1.a - c0.a) * k
		);
	}

	public Color4 withAlpha(float newAlpha) {
		return new Color4(this.r, this.g, this.b, Math.clamp(newAlpha, 0f, 1f));
	}

	public Color4 mulAlpha(float factor) {
		return new Color4(this.r, this.g, this.b, Math.clamp(this.a * factor, 0f, 1f));
	}

	public int toArgb() {
		int ia = Math.clamp(Math.round(this.a * 255.0f), 0, 255);
		int ir = Math.clamp(Math.round(this.r * 255.0f), 0, 255);
		int ig = Math.clamp(Math.round(this.g * 255.0f), 0, 255);
		int ib = Math.clamp(Math.round(this.b * 255.0f), 0, 255);
		return (ia << 24) | (ir << 16) | (ig << 8) | ib;
	}

	public String toHexRgba() {
		int ir = Math.clamp(Math.round(this.r * 255.0f), 0, 255);
		int ig = Math.clamp(Math.round(this.g * 255.0f), 0, 255);
		int ib = Math.clamp(Math.round(this.b * 255.0f), 0, 255);
		int ia = Math.clamp(Math.round(this.a * 255.0f), 0, 255);
		return String.format("#%02X%02X%02X (%d%%)", ir, ig, ib, Math.round(ia / 2.55f));
	}
}
