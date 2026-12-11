package dev.stormvisuals.client.alt;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class AltPanel {
	private AltPanel() {}

	static void glass(GuiGraphicsExtractor g, float x, float y, float w, float h, float alpha) {
		Render2D.rect(x, y, w, h).radius(13f).color(Color4.TRANSPARENT)
			.shadow(18f, 0f, 0f, 5f, 0x66000618).alpha(alpha).draw(g);
		Render2D.blurRect(g, x, y, w, h, 13f, Color4.ofArgb(0x80091329), alpha);
		Render2D.rect(x, y, w, h).radius(13f)
			.gradientVertical(0x125F99E6, 0x38050A18)
			.border(0.65f, 0x55C9DDFF, 0x3099B7F3, 0x1C96AAE2, 0x269FBFF9)
			.borderAlign(BorderAlign.INNER).alpha(alpha).draw(g);
	}

	static void header(GuiGraphicsExtractor g, float x, float cy, float width, float hover,
					   String count, String current, float pulse, float alpha) {
		Render2D.rect(x, cy - 8f, 16f, 16f).radius(5f).color(0x20FFFFFF).alpha(hover * alpha).draw(g);
		float ax = x + 5f - hover;
		Color4 arrow = Color4.lerp(Color4.ofArgb(0xFFBDD2EC), Color4.WHITE, hover).mulAlpha(alpha);
		Render2D.capsule(ax, cy, ax + 3f, cy - 3f, 0.62f).color(arrow).draw(g);
		Render2D.capsule(ax, cy, ax + 3f, cy + 3f, 0.62f).color(arrow).draw(g);
		Render2D.capsule(ax, cy, ax + 7f, cy, 0.62f).color(arrow).draw(g);

		String title = StormLang.t("menu.accounts");
		float titleX = x + 20f;
		MsdfFonts.SEMIBOLD.draw(g, title, titleX, cy - MsdfFonts.SEMIBOLD.capHeight(9f) * 0.5f,
			9f, Color4.WHITE.mulAlpha(alpha).toArgb());
		float countX = titleX + MsdfFonts.SEMIBOLD.width(title, 9f) + 4f;
		MsdfFonts.MEDIUM.draw(g, count, countX, cy - MsdfFonts.MEDIUM.capHeight(6.8f) * 0.5f,
			6.8f, Color4.ofArgb(0xFF98AFD2).mulAlpha(alpha).toArgb());

		float right = x + width - 2f;
		float room = right - countX - MsdfFonts.MEDIUM.width(count, 6.8f) - 16f;
		if (room < 8f) return;
		String name = MsdfFonts.SEMIBOLD.truncate(current, 6.8f, room);
		float dotX = right - MsdfFonts.SEMIBOLD.width(name, 6.8f) - 5.5f;
		Render2D.circle(dotX, cy, 1.75f + pulse * 0.5f).color(0xFF72ECC5)
			.glow(4f + pulse * 3f, 0x8061E6C3).alpha(alpha).draw(g);
		MsdfFonts.SEMIBOLD.drawRight(g, name, right, cy - MsdfFonts.SEMIBOLD.capHeight(6.8f) * 0.5f,
			6.8f, Color4.lerp(Color4.ofArgb(0xFFC1D4F0), Color4.WHITE, pulse).mulAlpha(alpha).toArgb());
	}

	static void empty(GuiGraphicsExtractor g, float cx, float cy, boolean searching, boolean shortName,
					  float alpha, float height) {
		if (alpha < 0.01f || height < 24f) return;
		float y = cy;
		if (height > 54f) {
			Render2D.circle(cx, cy - 12f, 11.5f).color(0x1590BDFF).alpha(alpha).draw(g);
			(searching ? Icons.SEARCH : Icons.USER).drawCentered(g, cx, cy - 12f, 12f,
				Color4.ofArgb(0xFFC2D8FF).mulAlpha(alpha));
			y += 7f;
		} else {
			y -= 5f;
		}
		String title = StormLang.t(searching ? "alt.empty.not_found" : "alt.empty.title");
		String hint = shortName ? StormLang.t("alt.err.length")
			: StormLang.t(searching ? "alt.empty.add_hint" : "alt.empty.hint");
		MsdfFonts.SEMIBOLD.drawCenteredXY(g, title, cx, y, 8f, Color4.ofArgb(0xFFE6F0FF).mulAlpha(alpha).toArgb());
		MsdfFonts.MEDIUM.drawCenteredXY(g, hint, cx, y + 11f, 6.6f, Color4.ofArgb(0xFFA2B8D7).mulAlpha(alpha).toArgb());
	}

	static void check(GuiGraphicsExtractor g, float x, float y, float amount, float alpha) {
		if (amount < 0.03f) return;
		float scale = amount * (1f + 0.3f * (1f - amount));
		Render2D.circle(x, y, 4.5f * scale).color(0xFF0A1630).alpha(alpha).draw(g);
		Render2D.circle(x, y, 3.6f * scale).color(0xFF72ECC5).alpha(alpha).draw(g);
		Color4 ink = Color4.ofArgb(0xFF073039).mulAlpha(alpha * amount);
		Render2D.capsule(x - 1.55f * scale, y, x - 0.4f * scale, y + scale, 0.5f).color(ink).draw(g);
		Render2D.capsule(x - 0.4f * scale, y + scale, x + 1.6f * scale, y - 1.15f * scale, 0.5f).color(ink).draw(g);
	}

	static void status(GuiGraphicsExtractor g, String text, boolean error, float age,
					   float centerX, float y, float width, float alpha) {
		if (text.isEmpty() || age > 2.5f) return;
		float reveal = AnimUtil.easeOutCubic(Math.min(age / 0.22f, (2.5f - age) / 0.32f));
		String label = MsdfFonts.MEDIUM.truncate(text, 6.8f, width - 23f);
		float w = MsdfFonts.MEDIUM.width(label, 6.8f) + 23f;
		float x = centerX - w * 0.5f;
		y -= (1f - reveal) * 5f;
		float a = reveal * alpha;
		Color4 ink = Color4.ofArgb(error ? 0xFFFF9EA9 : 0xFFBEE4FA);
		Render2D.blurRect(g, x, y, w, 17f, 6.5f, Color4.ofArgb(error ? 0xB72F1120 : 0xA5091833), a);
		Render2D.circle(x + 7.5f, y + 8.5f, 1.5f).color(ink).alpha(a).draw(g);
		MsdfFonts.MEDIUM.draw(g, label, x + 13f, y + 8.5f - MsdfFonts.MEDIUM.capHeight(6.8f) * 0.5f,
			6.8f, ink.mulAlpha(a).toArgb());
	}
}
