package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.config.ClientConfig;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.awt.Color;
import java.util.Locale;

/** The last swatch keeps its color even when another theme is selected. */
public final class CustomAccent {
	static final int INDEX = 12;
	static final float ROW = 26f;
	static final float PAD_HEIGHT = 36f;
	static boolean expanded;
	private static float hue = 0.56f, saturation = 0.78f, value = 1f;
	private static int rgb = Color4.hsb(hue, saturation, value, 1f).toArgb();

	private CustomAccent() {}

	public static int rgb() {
		return rgb;
	}

	public static void restore(int color) {
		rgb = color | 0xFF000000;
		float[] hsb = Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
		hue = hsb[0];
		saturation = hsb[1];
		value = hsb[2];
	}

	static void select(ThemeManager tm, int index) {
		expanded = index == INDEX && !expanded;
		tm.setActiveIndex(index);
	}

	static void setHue(float h) {
		hue = h;
		update();
	}

	static void setPad(float x, float y) {
		saturation = x;
		value = 1f - y;
		update();
	}

	private static void update() {
		rgb = Color4.hsb(hue, saturation, value, 1f).toArgb();
		ClientConfig.markDirty();
	}

	static void draw(GuiGraphicsExtractor g, float x, float y, float w, float alpha) {
		SettingsMotion.picker(hue, saturation, value);
		Color4 pure = Color4.hsb(SettingsMotion.hue, 1f, 1f, 1f);
		Color4 shown = Color4.hsb(SettingsMotion.hue, SettingsMotion.saturation, SettingsMotion.value, 1f);
		Render2D.rect(x, y, w, PAD_HEIGHT).radius(4f)
			.cornerColors(Color4.WHITE, pure, Color4.BLACK, Color4.BLACK).alpha(alpha).draw(g);
		float cx = x + SettingsMotion.saturation * w;
		float cy = y + (1f - SettingsMotion.value) * PAD_HEIGHT;
		Render2D.ring(cx, cy, 3.4f, 1.7f).color(0xC0000000).alpha(alpha).draw(g);
		Render2D.ring(cx, cy, 3f, 1f).color(Color4.WHITE).alpha(alpha).draw(g);
		float barY = y + PAD_HEIGHT + 6f;
		for (int i = 0; i < 6; i++) {
			float left = i == 0 ? 2f : 0f;
			float right = i == 5 ? 2f : 0f;
			Render2D.rect(x + i * w / 6f, barY, w / 6f + (i == 5 ? 0f : 0.4f), 4f)
				.radii(left, right, right, left)
				.gradientHorizontal(Color4.hsb(i / 6f, 1f, 1f, 1f), Color4.hsb((i + 1) / 6f, 1f, 1f, 1f))
				.alpha(alpha).draw(g);
		}
		Render2D.rect(x + SettingsMotion.hue * w - 0.8f, barY - 1f, 1.6f, 6f).radius(0.8f).color(Color4.WHITE).alpha(alpha).draw(g);
		float mid = x + w + 28f;
		Render2D.rect(mid - 19f, y, 38f, 29f).radius(5f).color(shown).border(0.6f, 0x50FFFFFF).alpha(alpha).draw(g);
		MsdfFonts.SEMIBOLD.drawCenteredXY(g, String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF),
			mid, y + 39f, 6.5f, Color4.WHITE.mulAlpha(alpha).toArgb());
	}
}
