package dev.stormvisuals.client.gui.menu;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.hotswap.SafeRenderGuard;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.core.StormRenderPipelines;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Storm's logo and a determinate progress ring, including the first resource reload. */
public final class StormLoadingScreen {
	private static float smoothedProgress = 0f;
	private static double lastSeconds = 0.0;

	private StormLoadingScreen() {}

	public static void extract(GuiGraphicsExtractor graphics, double seconds, float progress, float opacity, float motion) {
		if (opacity <= 0.002f) return;
		MenuFrameRate.apply();
		float target = Math.clamp(progress, 0f, 1f);
		if (seconds < lastSeconds || seconds < 0.05 || motion <= 0f) {
			smoothedProgress = target;
		} else {
			float dt = (float) Math.clamp(seconds - lastSeconds, 0.0, 0.10);
			smoothedProgress = AnimUtil.damp(smoothedProgress, Math.max(smoothedProgress, target),
				target == 1f ? 22f : 12f, dt);
		}
		lastSeconds = seconds;
		if (!StormRenderPipelines.ensureSplashReady()) {
			SplashSpinner.drawFallback(graphics, seconds, opacity, smoothedProgress);
			return;
		}
		SafeRenderGuard.run("LoadingScreen", () -> renderWithEngine(graphics, seconds, opacity, motion));
	}

	private static void renderWithEngine(GuiGraphicsExtractor graphics, double seconds, float opacity, float motion) {
		float cx = graphics.guiWidth() * 0.5f;
		float cy = graphics.guiHeight() * 0.5f - 16f;
		float enter = 1f - motion * (1f - AnimUtil.easeOutCubic((float) seconds / 0.36f));
		float alpha = opacity * enter;
		Render2D.rect(0f, 0f, graphics.guiWidth(), graphics.guiHeight())
			.gradientVertical(0xFF080E1C, MenuRedirectHandler.loadingBackgroundColor())
			.alpha(opacity).draw(graphics);

		SplashSpinner.draw(graphics, seconds, alpha, smoothedProgress);
		float size = 24f * (0.85f + 0.15f * enter);
		Color4 top = Color4.ofArgb(0xFFF5F9FF).mulAlpha(alpha);
		Color4 bottom = Color4.ofArgb(0xFF80B0FF).mulAlpha(alpha);
		Icons.LOGO.drawCenteredGradient(graphics, cx, cy, size, top, top, bottom, bottom);

		float titleY = cy + 32f + 4f * (1f - enter);
		MsdfFonts.BOLD.drawCentered(graphics, "StormVisuals", cx, titleY, 12f, top.toArgb());
		MsdfFonts.MEDIUM.drawCentered(graphics, Math.round(smoothedProgress * 100f) + "%",
			cx, titleY + 16f, 7.5f, Color4.ofArgb(0xFFA5B7D3).mulAlpha(alpha).toArgb());
	}
}
