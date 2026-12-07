package dev.stormvisuals.client.hotswap;

import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Crash-proof render & input shield for live HotSwap development.
 * <p>
 * Any exception thrown inside HotSwapped ClickGUI, HUD, or Showcase code is caught cleanly
 * so Minecraft never crashes; instead a minimal toast/banner reports the exact class & line.
 */
public final class SafeRenderGuard {
	private static final Map<String, String> LAST_ERROR_BY_ZONE = new ConcurrentHashMap<>();
	private static volatile String activeErrorBanner = null;
	private static volatile long errorBannerUntilNanos = 0L;

	private static volatile String toastMessage = null;
	private static volatile boolean toastIsError = false;
	private static volatile long toastStartNanos = 0L;
	private static volatile long toastDurationNanos = 2_800_000_000L;
	private static float toastAnim = 0f;
	private static long lastOverlayNanos = 0L;

	private SafeRenderGuard() {
	}

	/** Executes a render or update block safely; never lets a HotSwap bug crash Minecraft. */
	public static void run(String zone, Runnable action) {
		try {
			action.run();
			// If this zone previously errored and now succeeds after HotSwap, clear its error!
			if (LAST_ERROR_BY_ZONE.remove(zone) != null && LAST_ERROR_BY_ZONE.isEmpty()) {
				activeErrorBanner = null;
			}
		} catch (Throwable t) {
			handleError(zone, t);
		}
	}

	/** Executes a boolean input callback safely, returning {@code fallback} on error. */
	public static boolean runInput(String zone, BooleanThrowingSupplier action, boolean fallback) {
		try {
			return action.get();
		} catch (Throwable t) {
			handleError(zone, t);
			return fallback;
		}
	}

	private static void handleError(String zone, Throwable t) {
		Throwable root = t;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		String loc = "";
		StackTraceElement[] trace = root.getStackTrace();
		if (trace != null && trace.length > 0) {
			StackTraceElement top = trace[0];
			for (StackTraceElement el : trace) {
				if (el.getClassName().startsWith("dev.stormvisuals.")) {
					top = el;
					break;
				}
			}
			loc = top.getFileName() + ":" + top.getLineNumber();
		}
		String msg = root.getClass().getSimpleName()
			+ (root.getMessage() != null ? (": " + root.getMessage()) : "")
			+ (loc.isEmpty() ? "" : " (" + loc + ")");

		String prev = LAST_ERROR_BY_ZONE.put(zone, msg);
		if (!msg.equals(prev)) {
			StormVisualsClient.LOGGER.error("[HotSwap Guard] Caught error in {} -> {}", zone, msg, t);
		}
		activeErrorBanner = "[" + zone + "] " + msg;
		errorBannerUntilNanos = System.nanoTime() + 4_000_000_000L;
	}

	public static void showToast(String message, boolean isError) {
		toastMessage = message;
		toastIsError = isError;
		toastStartNanos = System.nanoTime();
		toastDurationNanos = isError ? 4_500_000_000L : 2_600_000_000L;
	}

	public static void clearErrors() {
		LAST_ERROR_BY_ZONE.clear();
		activeErrorBanner = null;
	}

	/**
	 * Renders non-intrusive HotSwap status toast or error banner.
	 * Falls back safely to vanilla fill/text if custom shaders/fonts themselves are broken.
	 */
	public static void renderStatusOverlay(GuiGraphicsExtractor graphics) {
		long now = System.nanoTime();
		float dt = lastOverlayNanos == 0L
			? (1f / 60f)
			: Math.clamp((now - lastOverlayNanos) / 1_000_000_000.0f, 0.0005f, 0.05f);
		lastOverlayNanos = now;

		int guiW = graphics.guiWidth();
		int guiH = graphics.guiHeight();

		// 1. Live error banner (safe vanilla fallback so it ALWAYS renders even if shaders failed)
		String err = activeErrorBanner;
		if (err != null && now < errorBannerUntilNanos) {
			String shown = err.length() > 96 ? err.substring(0, 93) + "..." : err;
			Minecraft mc = Minecraft.getInstance();
			int tw = mc.font.width(shown);
			int bx = Math.max(8, (guiW - tw) / 2 - 8);
			int by = guiH - 32;
			graphics.fill(bx, by, bx + tw + 16, by + 18, 0xE6281016);
			graphics.outline(bx, by, tw + 16, 18, 0xCCEF4444);
			graphics.text(mc.font, shown, bx + 8, by + 5, 0xFFFCA5A5, false);
		}

		// 2. Smooth HotSwap success/warning toast (bottom-right)
		String msg = toastMessage;
		boolean visible = msg != null && (now - toastStartNanos) < toastDurationNanos;
		toastAnim = AnimUtil.damp(toastAnim, visible ? 1f : 0f, 12f, dt);

		if (msg != null && toastAnim > 0.02f) {
			try {
				float fontSize = 7.8f;
				float textW = MsdfFonts.SEMIBOLD.width(msg, fontSize);
				float w = Math.max(88f, textW + 24f);
				float h = 19f;
				float x = guiW - 10f - w;
				float y = guiH - 10f - h + (1f - toastAnim) * 14f;

				Color4 bg = toastIsError ? Color4.ofArgb(0xEB261116) : Color4.ofArgb(0xEB10151F);
				Color4 dot = toastIsError ? Color4.ofArgb(0xFFEF4444) : Color4.ofArgb(0xFF10B981);

				Render2D.rect(x, y, w, h)
					.radius(7f)
					.color(bg)
					.alpha(toastAnim)
					.draw(graphics);
				Render2D.circle(x + 9.5f, y + h * 0.5f, 2.7f)
					.color(dot)
					.alpha(toastAnim)
					.draw(graphics);
				MsdfFonts.SEMIBOLD.draw(
					graphics, msg, x + 16.5f,
					y + (h - MsdfFonts.SEMIBOLD.capHeight(fontSize)) * 0.5f,
					fontSize, Color4.WHITE.mulAlpha(toastAnim).toArgb()
				);
			} catch (Throwable ignored) {
				Minecraft mc = Minecraft.getInstance();
				int tw = mc.font.width(msg);
				graphics.fill(guiW - tw - 20, guiH - 26, guiW - 8, guiH - 8, 0xDD111520);
				graphics.text(mc.font, msg, guiW - tw - 14, guiH - 21, 0xFFFFFFFF, false);
			}
		}
	}

	@FunctionalInterface
	public interface BooleanThrowingSupplier {
		boolean get() throws Throwable;
	}
}
