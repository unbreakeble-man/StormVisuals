package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.render.font.MsdfFont;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Smooth vertical slot-machine / rolling digit animator for HUD numbers.
 * When any character changes, the old digit slides downward while fading out
 * and the new digit slides in from above while fading in, clipped cleanly via scissor.
 * Zero per-frame heap allocations.
 */
public final class RollingNumberText {
	private static final int MAX_SLOTS = 16;
	private static final String[] ASCII_CHARS = new String[128];

	static {
		for (int i = 0; i < ASCII_CHARS.length; i++) {
			ASCII_CHARS[i] = String.valueOf((char) i);
		}
	}

	private final char[] cur = new char[MAX_SLOTS];
	private final char[] prev = new char[MAX_SLOTS];
	private final float[] anim = new float[MAX_SLOTS];
	private int len = 0;
	private boolean initialized = false;
	private float speed = 6.2f;

	private String cachedText = "";
	private float cachedSize = -1f;
	private float cachedWidth = 0f;

	public RollingNumberText() {
	}

	public RollingNumberText(float speed) {
		this.speed = speed;
	}

	/**
	 * Updates the target numeric string and advances per-character roll animations.
	 */
	public void update(String text, float dt) {
		if (text == null) text = "";
		int newLen = Math.min(text.length(), MAX_SLOTS);

		if (!this.initialized) {
			for (int i = 0; i < newLen; i++) {
				char c = text.charAt(i);
				this.cur[i] = c;
				this.prev[i] = c;
				this.anim[i] = 1f;
			}
			for (int i = newLen; i < MAX_SLOTS; i++) {
				this.cur[i] = 0;
				this.prev[i] = 0;
				this.anim[i] = 1f;
			}
			this.len = newLen;
			this.initialized = true;
			this.cachedText = text;
			this.cachedSize = -1f;
			return;
		}

		boolean changed = (newLen != this.len) || !text.equals(this.cachedText);
		if (changed) {
			for (int i = 0; i < newLen; i++) {
				char nc = text.charAt(i);
				if (i >= this.len || this.cur[i] != nc) {
					this.prev[i] = (i < this.len) ? this.cur[i] : 0;
					this.cur[i] = nc;
					this.anim[i] = 0f;
				}
			}
			for (int i = newLen; i < MAX_SLOTS; i++) {
				this.cur[i] = 0;
				this.prev[i] = 0;
				this.anim[i] = 1f;
			}
			this.len = newLen;
			this.cachedText = text;
			this.cachedSize = -1f;
		}

		float step = Math.max(0f, dt) * this.speed;
		for (int i = 0; i < this.len; i++) {
			if (this.anim[i] < 1f) {
				this.anim[i] = Math.min(1f, this.anim[i] + step);
			}
		}
	}

	public float width(MsdfFont font, float size) {
		if (this.cachedSize == size) {
			return this.cachedWidth;
		}
		float w = 0f;
		for (int i = 0; i < this.len; i++) {
			w += font.width(charStr(this.cur[i]), size);
		}
		this.cachedSize = size;
		this.cachedWidth = w;
		return w;
	}

	/**
	 * Draws the rolling number at {@code (x, y)} where {@code y} is the top of the cap-height.
	 */
	public void draw(GuiGraphicsExtractor graphics, MsdfFont font, float x, float y, float size, int argb) {
		if (this.len <= 0) return;

		int baseAlpha = (argb >>> 24) & 0xFF;
		if (baseAlpha <= 0) return;
		int rgb = argb & 0x00FFFFFF;

		float totalW = width(font, size);
		float capH = font.capHeight(size);
		float slideDist = capH * 1.15f;

		// Scissor strictly to the vertical text band so entering/exiting digits clip cleanly
		int sx1 = (int) Math.floor(x - 1.5f);
		int sy1 = (int) Math.floor(y - 2.5f);
		int sx2 = (int) Math.ceil(x + totalW + 2.0f);
		int sy2 = (int) Math.ceil(y + capH + 2.5f);
		graphics.enableScissor(sx1, sy1, sx2, sy2);
		try {
			float cx = x;
			for (int i = 0; i < this.len; i++) {
				String curS = charStr(this.cur[i]);
				float cw = font.width(curS, size);
				float t = this.anim[i];

				if (t >= 0.999f) {
					font.draw(graphics, curS, cx, y, size, argb);
				} else {
					float inv = 1f - t;
					float ease = 1f - inv * inv * inv; // Smooth cubic ease-out

					// Old digit slides DOWN and fades out
					if (this.prev[i] != 0) {
						int oldA = Math.round(baseAlpha * (1f - ease));
						if (oldA > 2) {
							String prevS = charStr(this.prev[i]);
							font.draw(graphics, prevS, cx, y + ease * slideDist, size, (oldA << 24) | rgb);
						}
					}

					// New digit slides IN FROM ABOVE and fades in
					int newA = Math.round(baseAlpha * ease);
					if (newA > 2) {
						font.draw(graphics, curS, cx, y - (1f - ease) * slideDist, size, (newA << 24) | rgb);
					}
				}
				cx += cw;
			}
		} finally {
			graphics.disableScissor();
		}
	}

	private static String charStr(char c) {
		if (c < ASCII_CHARS.length) {
			return ASCII_CHARS[c];
		}
		return String.valueOf(c);
	}
}
