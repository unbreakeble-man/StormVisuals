package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class SplashSpinner {
	private static final int TRACK = 0xFF172238;
	private static final int ARC = 0xFFE6EFFF;
	private static final float THICKNESS = 1.8f;

	private SplashSpinner() {
	}

	static void draw(GuiGraphicsExtractor graphics, double seconds, float opacity, float progress) {
		float x = graphics.guiWidth() * 0.5f;
		float y = spinnerY(graphics.guiHeight());
		float r = radius(graphics) + THICKNESS * 0.5f;
		Render2D.ring(x, y, r, THICKNESS).color(TRACK).alpha(opacity).draw(graphics);
		if (progress > 0f) {
			Render2D.arc(x, y, r, angle(seconds, progress), sweep(seconds, progress), THICKNESS)
				.gradientVertical(0xFF6A9FFF, ARC).alpha(opacity).draw(graphics);
		}
	}

	static void drawFallback(GuiGraphicsExtractor graphics, double seconds, float opacity, float progress) {
		float x = graphics.guiWidth() * 0.5f;
		float y = spinnerY(graphics.guiHeight());
		float r = radius(graphics);
		StormArtwork.drawBolt(graphics, x, y, 10f, StormArtwork.fade(ARC, opacity));
		StormArtwork.drawRingArc(graphics, x, y, r, THICKNESS, 0f, (float) Math.TAU, StormArtwork.fade(TRACK, opacity));
		StormArtwork.drawRingArc(graphics, x, y, r, THICKNESS,
			(float) Math.toRadians(angle(seconds, progress)), (float) Math.toRadians(sweep(seconds, progress)),
			StormArtwork.fade(ARC, opacity));
	}

	private static float spinnerY(int height) {
		return height * 0.5f - 16f;
	}

	private static float radius(GuiGraphicsExtractor graphics) {
		return 20f;
	}

	private static float angle(double seconds, float progress) {
		return -90f;
	}

	private static float sweep(double seconds, float progress) {
		return Math.max(1f, progress * 360f);
	}
}
