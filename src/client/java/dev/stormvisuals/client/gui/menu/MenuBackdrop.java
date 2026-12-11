package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Shared real-time GLSL custom monochrome obsidian-silk background & glass surface helpers
 * for StormVisuals' Main Menu, Server List, Settings, and AltManager screens.
 */
public final class MenuBackdrop {
	private MenuBackdrop() {
	}

	/**
	 * Renders our 100% custom procedural GLSL obsidian-silk background (no vanilla panorama!)
	 * when outside a world, or a clean dark obsidian glass tint when opened in-game.
	 */
	public static void renderCustomBg(
		GuiGraphicsExtractor graphics,
		float width, float height,
		float mouseX, float mouseY,
		float time, boolean inWorld
	) {
		if (!inWorld) {
			Render2D.menuBackground(graphics, width, height, mouseX, mouseY, time);

			// Live active-theme aurora mesh glow (updates instantaneously with ClickGUI theme!)
			Color4 accent = ThemeManager.get().active().primary();
			float minDim = Math.min(width, height);
			float mx = (width > 1f ? (mouseX / width - 0.5f) : 0f) * minDim * 0.08f;
			float my = (height > 1f ? (mouseY / height - 0.5f) : 0f) * minDim * 0.08f;

			float x1 = width * (0.28f + 0.08f * (float) Math.sin(time * 0.25)) + mx;
			float y1 = height * (0.30f + 0.07f * (float) Math.cos(time * 0.20)) + my;
			Render2D.circle(x1, y1, minDim * 0.20f)
				.color(Color4.TRANSPARENT)
				.glow(minDim * 0.42f, accent.withAlpha(0.16f))
				.draw(graphics);

			float x2 = width * (0.72f + 0.08f * (float) Math.cos(time * 0.21)) - mx * 0.8f;
			float y2 = height * (0.70f + 0.07f * (float) Math.sin(time * 0.23)) - my * 0.8f;
			Render2D.circle(x2, y2, minDim * 0.18f)
				.color(Color4.TRANSPARENT)
				.glow(minDim * 0.40f, accent.withAlpha(0.13f))
				.draw(graphics);
		} else {
			Render2D.rect(0f, 0f, width, height)
				.gradientVertical(Color4.ofArgb(0x9E06070A), Color4.ofArgb(0xC4050608))
				.draw(graphics);
		}
	}

	/** Keep the title screen's smoke moving continuously across the account switcher. */
	public static void renderAtmosphere(GuiGraphicsExtractor graphics, float width, float height, float time, boolean inWorld) {
		if (!inWorld) {
			MainMenuBackground.draw(graphics, Math.round(width), Math.round(height));
			return;
		}
		renderCustomBg(graphics, width, height, width * 0.5f, height * 0.5f, time, true);
	}

	/**
	 * Draws a sleek StormVisuals frosted-glass rounded panel with a crisp inner hairline.
	 */
	public static void drawGlassPanel(
		GuiGraphicsExtractor graphics, float x, float y, float w, float h,
		float radius, float alpha, boolean darker
	) {
		ThemeManager tm = ThemeManager.get();
		GuiTheme theme = tm.active();
		DesignConfig d = DesignConfig.get();
		Color4 fill = darker
			? DesignConfig.resolveColor(d.sidebarColorOverride, theme.sidebarBg(), tm.backgroundBlur ? d.sidebarAlphaBlur : 0.94f)
			: DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.bodyAlphaBlur : 0.92f);

		if (tm.backgroundBlur) {
			Render2D.blurRect(graphics, x, y, w, h, radius, fill, alpha);
		} else {
			Render2D.rect(x, y, w, h)
				.radius(radius)
				.color(fill)
				.alpha(alpha)
				.draw(graphics);
		}
		Render2D.rect(x, y, w, h)
			.radius(radius)
			.color(Color4.TRANSPARENT)
			.border(0.75f, Color4.ofArgb(0x18FFFFFF).mulAlpha(alpha))
			.borderAlign(BorderAlign.INNER)
			.draw(graphics);
	}

	public static Color4 avatarColor(String name) {
		int h = Math.abs(name == null ? 0 : name.toLowerCase().hashCode());
		float hue = (h % 360) / 360.0f;
		return Color4.hsb(hue, 0.28f, 0.88f, 1.0f);
	}
}
