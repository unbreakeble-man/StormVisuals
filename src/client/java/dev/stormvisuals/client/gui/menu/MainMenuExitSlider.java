package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Map;
import java.util.WeakHashMap;

final class MainMenuExitSlider {
	private static final Map<StormMainMenuScreen, MainMenuExitSlider> SLIDERS = new WeakHashMap<>();
	private static final float FINISH = 0.98f;
	private static final float INSET = 1.6f;

	private float x, y, width, height;
	private float position;
	private float hover;
	private float grabOffset;
	private double pressX;
	private boolean dragging;
	private boolean moved;

	static MainMenuExitSlider forScreen(StormMainMenuScreen screen) {
		return SLIDERS.computeIfAbsent(screen, unused -> new MainMenuExitSlider());
	}

	static void remove(StormMainMenuScreen screen) {
		SLIDERS.remove(screen);
	}

	void layout(float x, float y, float width, float height) {
		if (this.x != x || this.y != y || this.width != width || this.height != height) {
			cancel();
			this.position = 0f;
		}
		this.x = x;
		this.y = y;
		this.width = width;
		this.height = height;
	}

	void draw(GuiGraphicsExtractor graphics, double mouseX, double mouseY, float dt) {
		if (this.width <= 0f || this.height <= 2f * INSET) return;
		float target = this.dragging ? progressAt(mouseX) : 0f;
		this.position = AnimUtil.damp(this.position, target, this.dragging ? 48f : 19f, dt);
		this.hover = AnimUtil.damp(this.hover, this.dragging || overThumb(mouseX, mouseY) ? 1f : 0f, 16f, dt);

		float thumbW = thumbWidth();
		float thumbH = this.height - 2f * INSET;
		float thumbX = this.x + INSET + travel() * this.position;
		float thumbY = this.y + INSET;
		float centerY = this.y + this.height * 0.5f;
		float tint = smooth(0.03f, 0.96f, this.position);
		Color4 trackFill = Color4.lerp(Color4.ofArgb(0x6E0A193A), Color4.ofArgb(0x82300911), tint);
		Color4 trackReflection = Color4.lerp(Color4.ofArgb(0xFF5690EB), Color4.ofArgb(0xFFFF3848), tint);

		MainMenuGlass.pill(graphics, this.x, this.y, this.width, this.height,
			trackFill, trackFill, trackReflection, 0.85f + 0.35f * tint);

		float trackRadius = Math.min(this.height * 0.36f, 8.0f);
		float thumbRadius = Math.max(2.5f, trackRadius - INSET * 0.7f);

		if (this.position > 0.004f) {
			float trailWidth = thumbX - this.x - INSET + thumbW * 0.5f;
			Render2D.rect(this.x + INSET, thumbY, trailWidth, thumbH)
				.radius(thumbRadius)
				.gradientHorizontal(
					Color4.ofArgb(0xFFD92334).withAlpha(0.18f + tint * 0.24f),
					Color4.ofArgb(0xFFFF3546).withAlpha(0.32f + tint * 0.40f)
				)
				.draw(graphics);
		}

		drawHints(graphics, thumbX, thumbW, centerY, tint);

		Color4 thumbTop = Color4.lerp(Color4.ofArgb(0xE0C41D2C), Color4.ofArgb(0xF0E02637), this.hover);
		Color4 thumbBot = Color4.lerp(Color4.ofArgb(0xE6961320), Color4.ofArgb(0xF4B21928), this.hover);
		thumbTop = Color4.lerp(thumbTop, Color4.ofArgb(0xFAF52E40), tint);
		thumbBot = Color4.lerp(thumbBot, Color4.ofArgb(0xFAC6182A), tint);
		Render2D.rect(thumbX, thumbY, thumbW, thumbH)
			.radius(thumbRadius)
			.gradientVertical(thumbTop, thumbBot)
			.draw(graphics);

		float centerX = thumbX + thumbW * 0.5f;
		float arrow = thumbH * 0.21f;
		float stroke = Math.max(0.55f, thumbH * 0.036f);
		Color4 ink = Color4.ofArgb(0xFFFFF5F6);
		Render2D.capsule(centerX - arrow, centerY, centerX + arrow, centerY, stroke).color(ink).draw(graphics);
		Render2D.capsule(centerX + arrow, centerY, centerX + arrow * 0.05f, centerY - arrow * 0.88f, stroke).color(ink).draw(graphics);
		Render2D.capsule(centerX + arrow, centerY, centerX + arrow * 0.05f, centerY + arrow * 0.88f, stroke).color(ink).draw(graphics);
	}

	private void drawHints(GuiGraphicsExtractor graphics, float thumbX, float thumbW, float centerY, float tint) {
		var font = MsdfFonts.MEDIUM;
		String ahead = StormLang.tr("Потяните для выхода", "Slide to quit", "Przeciągnij, aby wyjść");
		String behind = StormLang.tr("Отпустите для выхода", "Release to quit", "Puść, aby wyjść");
		float pad = this.height * 0.36f;
		float labelRoom = Math.max(0f, this.width - thumbW - pad * 2f);
		float nominalSize = Math.clamp(this.height * 0.41f, 4.5f, 8.2f);
		float widest = Math.max(font.width(ahead, nominalSize), font.width(behind, nominalSize));
		float size = nominalSize * Math.min(1f, labelRoom / Math.max(1f, widest));
		if (size <= 0f) return;

		float aheadW = font.width(ahead, size);
		float behindW = font.width(behind, size);
		float textY = centerY - font.capHeight(size) * 0.48f;
		float trackCenterX = this.x + this.width * 0.5f;
		float safeMinAheadX = this.x + INSET + thumbW + pad * 0.55f;
		float safeMaxAheadX = this.x + this.width - pad * 0.55f - aheadW;
		float aheadX = Math.clamp(trackCenterX - aheadW * 0.5f, safeMinAheadX, Math.max(safeMinAheadX, safeMaxAheadX));
		float safeMinBehindX = this.x + pad * 0.55f;
		float safeMaxBehindX = this.x + this.width - INSET - thumbW - pad * 0.55f - behindW;
		float behindX = Math.clamp(trackCenterX - behindW * 0.5f, safeMinBehindX, Math.max(safeMinBehindX, safeMaxBehindX));

		float aheadAlpha = 1f - smooth(0.04f, 0.72f, this.position);
		float behindAlpha = smooth(0.10f, 0.72f, this.position);
		float fadeWidth = size * 0.82f;
		font.drawClippedFade(graphics, ahead, aheadX, textY, size, Color4.ofArgb(0xFFD8E4F8).mulAlpha(aheadAlpha).toArgb(),
			thumbX + thumbW + INSET, this.x + this.width - pad * 0.45f, fadeWidth);
		Color4 behindInk = Color4.lerp(Color4.ofArgb(0xFFFFD6DA), Color4.ofArgb(0xFFFFF4F5), tint);
		font.drawClippedFade(graphics, behind, behindX, textY, size, behindInk.mulAlpha(behindAlpha).toArgb(),
			this.x + pad * 0.45f, thumbX - INSET, fadeWidth);
	}

	boolean press(double mouseX, double mouseY) {
		if (this.width <= 0f || mouseX < this.x || mouseX >= this.x + this.width
			|| mouseY < this.y || mouseY >= this.y + this.height) {
			return false;
		}
		if (overThumb(mouseX, mouseY) && travel() > 0f) {
			this.dragging = true;
			this.moved = false;
			this.pressX = mouseX;
			this.grabOffset = (float) mouseX - (this.x + INSET + travel() * this.position);
		}
		return true;
	}

	boolean drag(double mouseX) {
		if (!this.dragging) return false;
		this.moved |= Math.abs(mouseX - this.pressX) > 0.75;
		return true;
	}

	boolean release(double mouseX, double mouseY, Runnable quit) {
		if (!this.dragging) return false;
		boolean finished = this.moved && progressAt(mouseX) >= FINISH && withinSlideHeight(mouseY);
		cancel();
		if (finished) quit.run();
		return true;
	}

	boolean cancel() {
		boolean wasDragging = this.dragging;
		this.dragging = false;
		this.moved = false;
		return wasDragging;
	}

	private boolean overThumb(double mouseX, double mouseY) {
		float left = this.x + INSET + this.position * travel();
		return mouseX >= left && mouseX <= left + thumbWidth() && mouseY >= this.y && mouseY <= this.y + this.height;
	}

	private boolean withinSlideHeight(double mouseY) {
		float tolerance = this.height * 0.55f;
		return mouseY >= this.y - tolerance && mouseY <= this.y + this.height + tolerance;
	}

	private float progressAt(double mouseX) {
		return Math.clamp(((float) mouseX - this.x - INSET - this.grabOffset) / travel(), 0f, 1f);
	}

	private float travel() {
		return Math.max(0f, this.width - 2f * INSET - thumbWidth());
	}

	private float thumbWidth() {
		return Math.min(this.width * 0.36f, this.height * 1.18f);
	}

	private static float smooth(float start, float end, float value) {
		float t = Math.clamp((value - start) / (end - start), 0f, 1f);
		return t * t * (3f - 2f * t);
	}
}
