package dev.stormvisuals.client.media;

import com.mojang.blaze3d.platform.NativeImage;
import dev.stormvisuals.client.StormVisualsClient;
import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.RollingNumberText;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.hud.HudAnimManager;
import dev.stormvisuals.client.hud.HudDragManager;
import dev.stormvisuals.client.hud.HudDragManager.HudWidgetId;
import dev.stormvisuals.client.hud.HudDragManager.WidgetState;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFont;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Zero-allocation-per-frame, 2-state expandable Music HUD widget matching TargetHUD.
 * <p>
 * Closed (playing): compact card with cover, tight title/artist, and inline [time — progress bar — duration].
 * Expanded (cursor hover): smoothly reveals centered playback controls below the bar; clicking the progress bar seeks.
 */
public final class MusicHudRenderer {
	private static final Identifier COVER_TEX_ID = Identifier.fromNamespaceAndPath(StormVisualsClient.MOD_ID, "dynamic/music_cover");
	private static final int COVER_PX = 128;

	private static final Color4 COL_TITLE = Color4.ofArgb(0xFFF8FAFC);
	private static final Color4 COL_ARTIST = Color4.ofArgb(0xFF98A0AC);
	private static final Color4 COL_TIME = Color4.ofArgb(0xFF88919E);
	private static final Color4 COL_TRACK = Color4.ofArgb(0x26FFFFFF);
	private static final Color4 COL_DIVIDER = Color4.ofArgb(0x14FFFFFF);
	private static final Color4 COL_ICON_IDLE = Color4.ofArgb(0xFFB6BDC8);
	private static final Color4 COL_DARK_GLYPH = Color4.ofArgb(0xFF090B0E);

	private static final ExecutorService IMAGE_DECODER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "StormVisuals-MusicCoverDecoder");
		t.setDaemon(true);
		return t;
	});

	private static float fadeAnim = 0f;
	private static float expandAnim = 0f;
	private static float progressAnim = 0f;
	private static float barHoverAnim = 0f;
	private static float prevHover = 0f;
	private static float playHover = 0f;
	private static float nextHover = 0f;
	private static float scrollTimer = 0f;

	// Per-second / per-track cached strings & refs (ZERO per-frame String/byte[] allocations!)
	private static MediaSessionInfo lastInfoRef = null;
	private static String cachedTitle = "Нет музыки";
	private static String cachedArtist = "Spotify / браузер";
	private static String lastTrackIdentity = "";
	private static long cachedPosSec = -1L;
	private static long cachedDurSec = -1L;
	private static String cachedPosStr = "0:00";
	private static String cachedDurStr = "0:00";
	private static float cachedPosW = 12f;
	private static float cachedDurW = 12f;
	private static RollingNumberText rollPosTime;
	private static RollingNumberText rollDurTime;

	// Cover art async decoding + GPU texture cache (identity check, zero Arrays.equals per frame!)
	private static byte[] submittedThumbRef = null;
	private static final AtomicReference<int[]> pendingArgbPixels = new AtomicReference<>(null);
	private static DynamicTexture coverTexture = null;
	private static boolean coverReady = false;

	// Interactive hitboxes (in GUI coordinates)
	private static boolean controlsVisible = false;
	private static boolean seekBarInteractive = false;
	private static long cachedDurationMs = 0L;
	private static float barHitX, barHitY, barHitW, barHitH;
	private static float prevX, prevY, prevW, prevH;
	private static float playX, playY, playW, playH;
	private static float nextX, nextY, nextW, nextH;

	private MusicHudRenderer() {
	}

	public static void render(
		GuiGraphicsExtractor graphics, Minecraft mc,
		GuiTheme theme, ThemeManager tm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt
	) {
		boolean moduleEnabled = dev.stormvisuals.client.showcase.ShowcaseState.get().hudOverlayEnabled
			&& dev.stormvisuals.client.module.ModuleManager.get().musicHud().isEnabled();
		if (!moduleEnabled && fadeAnim <= 0.015f) {
			HudAnimManager.setWidgetAlpha("MUSIC_HUD", 0f);
			controlsVisible = false;
			seekBarInteractive = false;
			return;
		}
		SystemMediaTracker tracker = SystemMediaTracker.get();
		if (moduleEnabled && !tracker.isRunning()) {
			tracker.start();
		}

		MediaSessionInfo info = tracker.getCurrent();
		boolean chatOpen = mc.gui.screen() instanceof ChatScreen;
		boolean hasTrack = info.hasTrack();
		boolean shouldShow = moduleEnabled && (hasTrack || chatOpen);

		fadeAnim = AnimUtil.damp(fadeAnim, shouldShow ? 1f : 0f, shouldShow ? 12f : 14f, dt);
		HudAnimManager.setWidgetAlpha("MUSIC_HUD", fadeAnim);
		if (fadeAnim <= 0.02f) {
			controlsVisible = false;
			seekBarInteractive = false;
			return;
		}

		// Only refresh track metadata & cover art when the immutable snapshot reference actually changed
		if (info != lastInfoRef) {
			lastInfoRef = info;
			cachedDurationMs = info.durationMs();
			cachedTitle = hasTrack ? info.title() : StormLang.t("music.none");
			cachedArtist = hasTrack
				? (info.artist().isBlank() ? info.appName() : info.artist())
				: StormLang.t("music.source");

			String id = hasTrack ? info.trackKey() : "";
			if (!id.equals(lastTrackIdentity)) {
				lastTrackIdentity = id;
				scrollTimer = 0f;
			}
			submitCoverIfChanged(info.thumbnailBytes());
		}
		scrollTimer += dt;
		uploadPendingCover(mc);

		// Cache formatted time strings only when the whole second changes (zero String.format per frame!)
		float timeSize = 4.7f;
		long livePosMs = hasTrack ? info.livePositionMs() : 0L;
		long posSec = livePosMs / 1000L;
		long durSec = Math.max(0L, cachedDurationMs) / 1000L;
		if (posSec != cachedPosSec) {
			cachedPosSec = posSec;
			cachedPosStr = MediaSessionInfo.formatTime(posSec * 1000L);
			cachedPosW = MsdfFonts.MEDIUM.width(cachedPosStr, timeSize);
		}
		if (durSec != cachedDurSec) {
			cachedDurSec = durSec;
			cachedDurStr = MediaSessionInfo.formatTime(durSec * 1000L);
			cachedDurW = MsdfFonts.MEDIUM.width(cachedDurStr, timeSize);
		}

		float alpha = fadeAnim;
		float targetProg = (hasTrack && cachedDurationMs > 0L)
			? Math.clamp((float) livePosMs / (float) cachedDurationMs, 0f, 1f)
			: 0f;
		progressAnim = AnimUtil.damp(progressAnim, targetProg, 16f, dt);

		// Slightly larger balanced card: closed (120x34) -> hovered/expanded (120x52)
		float w = 120f;
		float closedH = 34f;
		float extraH = 18f;
		float rad = 8.0f;

		boolean cursorFree = mc.gui.screen() != null && mc.mouseHandler != null && !mc.mouseHandler.isMouseGrabbed();
		double mx = -9999.0;
		double my = -9999.0;
		if (cursorFree && mc.getWindow() != null) {
			double scale = mc.getWindow().getGuiScale();
			if (scale > 0.0) {
				mx = mc.mouseHandler.xpos() / scale;
				my = mc.mouseHandler.ypos() / scale;
			}
		}

		WidgetState prevState = drag.state("MUSIC_HUD");
		boolean hoveredCard = cursorFree && prevState != null && prevState.initialized
			&& isInside(mx, my, prevState.renderX - 2f, prevState.renderY - 2f, w + 4f, closedH + extraH * expandAnim + 4f);
		expandAnim = AnimUtil.damp(expandAnim, hoveredCard ? 1f : 0f, 13f, dt);

		float h = closedH + extraH * expandAnim;
		float defaultX = 10f;
		float defaultY = Math.max(44f, guiH - closedH - 12f);
		WidgetState st = drag.updateWidget("MUSIC_HUD", defaultX, defaultY, w, h, guiW, guiH, dt);
		float x = st.renderX;
		float y = st.renderY;

		boolean scaling = alpha < 0.995f;
		if (scaling) {
			float s = 0.92f + 0.08f * alpha;
			float cx = x + w * 0.5f;
			float cy = y + h * 0.5f;
			graphics.pose().pushMatrix();
			graphics.pose().translate(cx, cy);
			graphics.pose().scale(s, s);
			graphics.pose().translate(-cx, -cy);
		}
		try {
			// Borderless frosted obsidian surface matching TargetHUD
			Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.92f);
			drawSurface(graphics, tm, x, y, w, h, rad, bg, alpha);

			float chatHl = Math.max(st.hoverAnim * 0.30f, st.dragAnim);
			if (chatHl > 0.02f) {
				Render2D.rect(x, y, w, h).radius(rad).color(theme.primary().withAlpha(0.08f * chatHl * alpha)).draw(graphics);
			}

			// ---- TOP SECTION: COVER ART + TIGHT TITLE/ARTIST + INLINE SEEK BAR ----
			float coverSize = 24.5f;
			float coverX = x + 4.8f;
			float coverY = y + (closedH - coverSize) * 0.5f;
			float coverRad = 4.8f;

			if (hasTrack && coverReady) {
				Render2D.roundedTexture(
					graphics, COVER_TEX_ID,
					coverX, coverY, coverSize, coverSize,
					coverRad, 0f, 0f, 1f, 1f, alpha
				);
			} else {
				Render2D.rect(coverX, coverY, coverSize, coverSize)
					.radius(coverRad)
					.color(theme.cardSurface(0.95f))
					.alpha(alpha)
					.draw(graphics);
				Icons.LOGO.drawCentered(
					graphics, coverX + coverSize * 0.5f, coverY + coverSize * 0.5f, 10.5f,
					theme.primary().mulAlpha(0.85f * alpha)
				);
			}

			float tx = coverX + coverSize + 5.8f;
			float rightEdge = x + w - 6.0f;

			// Tight Title & Artist (slightly larger typography)
			String shownTitle = hasTrack ? cachedTitle : StormLang.t("music.none");
			String shownArtist = hasTrack ? cachedArtist : StormLang.t("music.source");
			drawSmoothMarquee(graphics, MsdfFonts.SEMIBOLD, shownTitle, tx, y + 4.2f, 7.3f, COL_TITLE.mulAlpha(alpha).toArgb(), tx, rightEdge);
			drawSmoothMarquee(graphics, MsdfFonts.MEDIUM, shownArtist, tx, y + 13.0f, 6.0f, COL_ARTIST.mulAlpha(alpha).toArgb(), tx, rightEdge);

			// Inline Timeline Row: [current] [sleek pill seek bar, NO dot] [duration]
			float barCy = y + 25.4f;
			float timeCapH = MsdfFonts.MEDIUM.capHeight(timeSize);
			int timeCol = COL_TIME.mulAlpha(alpha).toArgb();
			float timeY = barCy - timeCapH * 0.5f;

			MsdfFonts.MEDIUM.draw(graphics, cachedPosStr, tx, timeY, timeSize, timeCol);
			float durW = MsdfFonts.MEDIUM.width(cachedDurStr, timeSize);
			MsdfFonts.MEDIUM.draw(graphics, cachedDurStr, rightEdge - durW, timeY, timeSize, timeCol);

			float barX = tx + cachedPosW + 3.6f;
			float barEndX = rightEdge - cachedDurW - 3.6f;
			float barW = Math.max(16f, barEndX - barX);

			seekBarInteractive = chatOpen && hasTrack && cachedDurationMs > 0L;
			barHitX = barX;
			barHitW = barW;
			barHitY = barCy - 4.0f;
			barHitH = 8.0f;

			boolean barHov = seekBarInteractive && isInside(mx, my, barHitX, barHitY, barHitW, barHitH);
			barHoverAnim = AnimUtil.damp(barHoverAnim, barHov ? 1f : 0f, 16f, dt);

			float barH = 2.2f + 0.9f * barHoverAnim;
			float barY = barCy - barH * 0.5f;

			Render2D.rect(barX, barY, barW, barH)
				.radius(barH * 0.5f)
				.color(Color4.lerp(COL_TRACK, Color4.ofArgb(0x3CFFFFFF), barHoverAnim))
				.alpha(alpha)
				.draw(graphics);

			if (progressAnim > 0.004f) {
				float fillW = Math.max(barH, barW * progressAnim);
				Color4 barStart = theme.primary();
				Color4 barEnd = Color4.lerp(theme.primary(), Color4.WHITE, 0.28f + 0.14f * barHoverAnim);
				Render2D.rect(barX, barY, fillW, barH)
					.radius(barH * 0.5f)
					.gradientHorizontal(barStart, barEnd)
					.alpha(alpha)
					.draw(graphics);
			}

			// ---- EXPANDED STATE: CENTERED PLAYBACK CONTROLS BELOW THE PROGRESS BAR ----
			controlsVisible = chatOpen && hasTrack && expandAnim > 0.45f;
			if (expandAnim > 0.03f) {
				float ctrlAlpha = Math.clamp((expandAnim - 0.12f) / 0.88f, 0f, 1f) * alpha;
				float ctrlCy = y + closedH + (extraH * 0.5f - 1.0f) - (1f - expandAnim) * 4.5f;
				float centerX = x + w * 0.5f;

				Render2D.rect(x + 8f, y + closedH - 1.0f, w - 16f, 0.6f)
					.color(COL_DIVIDER.mulAlpha(ctrlAlpha))
					.draw(graphics);

				float playBtnD = 11.5f;
				float sideBtnW = 15.5f;
				float sideBtnH = 11.5f;
				float spread = 21.5f;

				playW = playBtnD; playH = playBtnD;
				playX = centerX - playW * 0.5f;
				playY = ctrlCy - playH * 0.5f;

				prevW = sideBtnW; prevH = sideBtnH;
				prevX = centerX - spread - prevW * 0.5f;
				prevY = ctrlCy - prevH * 0.5f;

				nextW = sideBtnW; nextH = sideBtnH;
				nextX = centerX + spread - nextW * 0.5f;
				nextY = ctrlCy - nextH * 0.5f;

				boolean pHov = controlsVisible && isInside(mx, my, prevX, prevY, prevW, prevH);
				boolean plHov = controlsVisible && isInside(mx, my, playX, playY, playW, playH);
				boolean nHov = controlsVisible && isInside(mx, my, nextX, nextY, nextW, nextH);

				prevHover = AnimUtil.damp(prevHover, pHov ? 1f : 0f, 16f, dt);
				playHover = AnimUtil.damp(playHover, plHov ? 1f : 0f, 16f, dt);
				nextHover = AnimUtil.damp(nextHover, nHov ? 1f : 0f, 16f, dt);

				// Prev pill button |<
				if (prevHover > 0.02f) {
					Render2D.rect(prevX, prevY, prevW, prevH)
						.radius(prevH * 0.5f)
						.color(Color4.WHITE.withAlpha(0.12f * prevHover * ctrlAlpha))
						.draw(graphics);
				}
				drawPrevIcon(graphics, prevX + prevW * 0.5f, ctrlCy, prevHover, ctrlAlpha);

				// Centered Play/Pause pill button
				Color4 playBg = Color4.lerp(theme.primary(), Color4.WHITE, playHover * 0.22f);
				Render2D.circle(centerX, ctrlCy, playBtnD * 0.5f)
					.color(playBg)
					.alpha(ctrlAlpha)
					.draw(graphics);
				Color4 darkGlyph = COL_DARK_GLYPH.mulAlpha(ctrlAlpha);
				if (info.isPlaying()) {
					Render2D.rect(centerX - 1.85f, ctrlCy - 2.2f, 1.25f, 4.4f).radius(0.55f).color(darkGlyph).draw(graphics);
					Render2D.rect(centerX + 0.60f, ctrlCy - 2.2f, 1.25f, 4.4f).radius(0.55f).color(darkGlyph).draw(graphics);
				} else {
					Render2D.triangle(
						centerX - 1.35f, ctrlCy - 2.3f,
						centerX - 1.35f, ctrlCy + 2.3f,
						centerX + 2.45f, ctrlCy
					).radius(0.38f).color(darkGlyph).draw(graphics);
				}

				// Next pill button >|
				if (nextHover > 0.02f) {
					Render2D.rect(nextX, nextY, nextW, nextH)
						.radius(nextH * 0.5f)
						.color(Color4.WHITE.withAlpha(0.12f * nextHover * ctrlAlpha))
						.draw(graphics);
				}
				drawNextIcon(graphics, nextX + nextW * 0.5f, ctrlCy, nextHover, ctrlAlpha);
			}
		} finally {
			if (scaling) {
				graphics.pose().popMatrix();
			}
		}
	}

	/** Handles clicks on the progress seek bar and Prev / Play-Pause / Next buttons while ChatScreen is open. */
	public static boolean handleClick(double mx, double my, int button) {
		if (button != 0) {
			return false;
		}
		if (seekBarInteractive && cachedDurationMs > 0L && isInside(mx, my, barHitX - 2f, barHitY, barHitW + 4f, barHitH)) {
			float ratio = Math.clamp((float) ((mx - barHitX) / Math.max(barHitW, 1f)), 0f, 1f);
			long targetMs = Math.round(ratio * (double) cachedDurationMs);
			progressAnim = ratio;
			SystemMediaTracker.get().seekToMs(targetMs);
			return true;
		}
		if (!controlsVisible) {
			return false;
		}
		if (isInside(mx, my, prevX - 1f, prevY - 1f, prevW + 2f, prevH + 2f)) {
			SystemMediaTracker.get().previousTrack();
			return true;
		}
		if (isInside(mx, my, playX - 1f, playY - 1f, playW + 2f, playH + 2f)) {
			SystemMediaTracker.get().togglePlayPause();
			return true;
		}
		if (isInside(mx, my, nextX - 1f, nextY - 1f, nextW + 2f, nextH + 2f)) {
			SystemMediaTracker.get().nextTrack();
			return true;
		}
		return false;
	}

	private static void drawPrevIcon(GuiGraphicsExtractor graphics, float cx, float cy, float hover, float alpha) {
		Color4 col = Color4.lerp(COL_ICON_IDLE, Color4.WHITE, hover).mulAlpha(alpha);
		Render2D.rect(cx - 2.5f, cy - 2.0f, 0.9f, 4.0f).radius(0.38f).color(col).draw(graphics);
		Render2D.triangle(
			cx + 2.4f, cy - 2.0f,
			cx + 2.4f, cy + 2.0f,
			cx - 1.2f, cy
		).radius(0.32f).color(col).draw(graphics);
	}

	private static void drawNextIcon(GuiGraphicsExtractor graphics, float cx, float cy, float hover, float alpha) {
		Color4 col = Color4.lerp(COL_ICON_IDLE, Color4.WHITE, hover).mulAlpha(alpha);
		Render2D.triangle(
			cx - 2.4f, cy - 2.0f,
			cx - 2.4f, cy + 2.0f,
			cx + 1.2f, cy
		).radius(0.32f).color(col).draw(graphics);
		Render2D.rect(cx + 1.6f, cy - 2.0f, 0.9f, 4.0f).radius(0.38f).color(col).draw(graphics);
	}

	private static void drawSmoothMarquee(
		GuiGraphicsExtractor graphics, MsdfFont font,
		String text, float x, float y, float size, int argb, float clipL, float clipR
	) {
		float maxW = Math.max(20f, clipR - clipL);
		float w = font.width(text, size);
		float offset = 0f;
		if (w > maxW + 1f) {
			float overflow = w - maxW + 6f;
			float speed = 14f;
			float hold = 1.6f;
			float travel = overflow / speed;
			float cycle = hold + travel + hold + travel;
			float t = scrollTimer % cycle;
			if (t < hold) {
				offset = 0f;
			} else if (t < hold + travel) {
				offset = (t - hold) * speed;
			} else if (t < hold + travel + hold) {
				offset = overflow;
			} else {
				offset = overflow - (t - (hold + travel + hold)) * speed;
			}
		}
		font.drawClippedFade(graphics, text, x - offset, y, size, argb, clipL, clipR, 7f);
	}

	private static void drawSurface(
		GuiGraphicsExtractor graphics, ThemeManager tm,
		float x, float y, float w, float h, float rad, Color4 tint, float alpha
	) {
		if (tm.backgroundBlur) {
			Render2D.blurRect(graphics, x, y, w, h, rad, rad, rad, rad, tint, alpha);
		} else {
			Render2D.rect(x, y, w, h)
				.radius(rad)
				.color(tint)
				.alpha(alpha)
				.draw(graphics);
		}
	}

	/** Submits cover decoding ONLY when the byte[] reference changes (zero per-frame scanning). */
	private static void submitCoverIfChanged(byte[] bytes) {
		if (bytes == submittedThumbRef) {
			return;
		}
		submittedThumbRef = bytes;
		if (bytes == null || bytes.length == 0) {
			coverReady = false;
			return;
		}
		final byte[] copy = bytes;
		IMAGE_DECODER.submit(() -> {
			try {
				BufferedImage src = ImageIO.read(new ByteArrayInputStream(copy));
				if (src == null) return;
				BufferedImage scaled = new BufferedImage(COVER_PX, COVER_PX, BufferedImage.TYPE_INT_ARGB);
				Graphics2D g = scaled.createGraphics();
				g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
				g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
				g.drawImage(src, 0, 0, COVER_PX, COVER_PX, null);
				g.dispose();

				int[] argb = new int[COVER_PX * COVER_PX];
				scaled.getRGB(0, 0, COVER_PX, COVER_PX, argb, 0, COVER_PX);
				pendingArgbPixels.set(argb);
			} catch (Exception ignored) {
			}
		});
	}

	private static void uploadPendingCover(Minecraft mc) {
		int[] ready = pendingArgbPixels.getAndSet(null);
		if (ready != null && mc != null && mc.getTextureManager() != null) {
			try {
				NativeImage img = new NativeImage(COVER_PX, COVER_PX, false);
				for (int py = 0; py < COVER_PX; py++) {
					int rowOff = py * COVER_PX;
					for (int px = 0; px < COVER_PX; px++) {
						img.setPixel(px, py, ready[rowOff + px]);
					}
				}
				if (coverTexture == null) {
					coverTexture = new DynamicTexture(() -> "StormVisuals Music Cover", img);
					mc.getTextureManager().register(COVER_TEX_ID, coverTexture);
				} else {
					coverTexture.setPixels(img);
					coverTexture.upload();
				}
				coverReady = true;
			} catch (Exception ignored) {
			}
		}
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}
}
