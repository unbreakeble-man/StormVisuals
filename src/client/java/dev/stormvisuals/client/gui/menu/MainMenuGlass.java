package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.GradientMode;
import dev.stormvisuals.client.render.Render2D;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class MainMenuGlass {
	private MainMenuGlass() {
	}

	static void pill(
		GuiGraphicsExtractor graphics, float x, float y, float width, float height,
		Color4 top, Color4 bottom, Color4 reflection, float intensity
	) {
		// Pure frosted blur with balanced modern rounded corners
		float radius = Math.min(height * 0.36f, 8.0f);
		Color4 tint = Color4.lerp(top, bottom, 0.5f);
		Render2D.blurRect(graphics, x, y, width, height, radius, tint, 1f);
	}

	private static void rimHighlight(
		GuiGraphicsExtractor graphics, float x, float y, float width, float height,
		Color4 reflection, float opacity, float u, float v, float scale
	) {
		// Kept for HotSwap binary compatibility
	}
}
