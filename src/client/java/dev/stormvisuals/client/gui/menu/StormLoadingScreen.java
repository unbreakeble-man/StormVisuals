package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Splash loading screen built 100% on StormVisuals' native GLSL SDF renderer (Render2D),
 * MTSDF Quicksand typography (MsdfFonts), and active ThemeManager palette — zero pixelated geometry.
 */
public final class StormLoadingScreen {
	private static float smoothedProgress = 0f;
	private static double lastSeconds = 0.0;

	private StormLoadingScreen() {
	}

	public static void extract(GuiGraphicsExtractor graphics, double seconds, float progress, float opacity, float motion) {
		if (opacity <= 0.002f) return;

		if (seconds < lastSeconds || seconds < 0.05) {
			smoothedProgress = progress;
		} else {
			float dt = (float) Math.clamp(seconds - lastSeconds, 0.001, 0.05);
			smoothedProgress = AnimUtil.damp(smoothedProgress, Math.clamp(progress, 0f, 1f), 10f, dt);
		}
		lastSeconds = seconds;

		if (!StormRenderPipelines.ensureSplashReady()) {
			return;
		}

		SafeRenderGuard.run("LoadingScreen", () -> renderWithEngine(graphics, seconds, opacity, motion));
	}

	private static void renderWithEngine(GuiGraphicsExtractor graphics, double seconds, float opacity, float motion) {
		int w = graphics.guiWidth();
		int h = graphics.guiHeight();
		float cx = w * 0.5f;
		float cy = h * 0.46f;

		GuiTheme theme = ThemeManager.get().active();
		Color4 accent = theme.primary();

		float enter = AnimUtil.easeOutQuint((float) Math.clamp(seconds / 0.55, 0.0, 1.0));
		float alpha = opacity * enter;
		float slideY = (1f - enter) * 8f * motion;
		float ringCy = cy + slideY;

		// 1. Clean obsidian-graphite backdrop matching ClickGUI + subtle ambient glow behind spinner
		Render2D.rect(0f, 0f, w, h)
			.gradientVertical(theme.windowSurface(1.0f), Color4.ofArgb(0xFF050608))
			.alpha(opacity)
			.draw(graphics);

		float ringR = Math.clamp(Math.min(w, h) * 0.082f, 18f, 26f);

		// Soft ambient halo behind spinner
		Render2D.circle(cx, ringCy, ringR * 1.15f)
			.color(Color4.TRANSPARENT)
			.glow(ringR * 1.4f, accent.withAlpha(0.14f * alpha))
			.draw(graphics);

		// 2. Smooth matte inner badge disc
		Render2D.circle(cx, ringCy, ringR - 2.6f)
			.color(theme.cardSurface(0.94f))
			.border(0.75f, Color4.ofArgb(0x14FFFFFF))
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);

		// 3. GPU SDF circular track ring
		float ringThick = 2.2f;
		Render2D.ring(cx, ringCy, ringR, ringThick)
			.color(theme.trackSurface().withAlpha(0.85f * alpha))
			.draw(graphics);

		// 4. Smooth GPU SDF animated loading arc (rotates fluidly & expands with real progress)
		float spinDeg = motion > 0.01f ? (float) ((seconds * 210.0 * motion) % 360.0) : 0f;
		// Sweep smoothly transitions from a sleek 95-deg spinner up to full 360-deg completion
		float sweepDeg = 85f + smoothedProgress * 275f;
		float startDeg = -90f + spinDeg * (1f - smoothedProgress * 0.72f);

		Render2D.arc(cx, ringCy, ringR + ringThick * 0.5f, startDeg, sweepDeg, ringThick + 0.35f)
			.color(accent)
			.glow(8f, accent.withAlpha(0.32f * alpha))
			.alpha(alpha)
			.draw(graphics);

		// 5. Crisp 128x128 Storm logo centered inside the spinner ring
		float pulse = motion > 0.01f ? (0.86f + 0.14f * (float) Math.sin(seconds * 3.4)) : 1.0f;
		Icons.LOGO.drawCentered(graphics, cx, ringCy, ringR * 0.68f, accent.mulAlpha(alpha * pulse));

		// 6. Clean MSDF typography below the spinner (zero pixelated digits!)
		float titleY = ringCy + ringR + 14f;
		MsdfFonts.BOLD.drawCentered(
			graphics, "STORMVISUALS", cx, titleY, 9.6f,
			Color4.ofArgb(0xFFF4F6FA).mulAlpha(alpha).toArgb()
		);

		int pct = Math.clamp(Math.round(smoothedProgress * 100f), 0, 100);
		MsdfFonts.MEDIUM.drawCentered(
			graphics, "Загрузка " + pct + "%", cx, titleY + 13.5f, 6.4f,
			Color4.ofArgb(0xFF6B7471).mulAlpha(alpha).toArgb()
		);
	}
}
