package dev.stormvisuals.client.hud;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.hud.HudDragManager.HudWidgetId;
import dev.stormvisuals.client.hud.HudDragManager.WidgetState;
import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;

/**
 * Smooth, Gaussian-blurred toast notification manager for module toggles and client events.
 */
public final class NotificationManager {
	private static final NotificationManager INSTANCE = new NotificationManager();
	private static final int MAX_VISIBLE = 6;
	private static final float BAR_WIDTH = 128f;
	private static final float BAR_HEIGHT = 16f;
	private static final float ROW_STEP = BAR_HEIGHT + 3f;

	public enum Type {
		ENABLED,
		DISABLED,
		INFO
	}

	private static final class Entry {
		final String key;
		String title;
		String message;
		Type type;
		long createdNanos;
		float durationSec;
		float anim = 0f;
		float yAnim = Float.NaN;

		Entry(String key, String title, String message, Type type, float durationSec) {
			this.key = key;
			this.title = title;
			this.message = message;
			this.type = type;
			this.durationSec = durationSec;
			this.createdNanos = System.nanoTime();
		}
	}

	private final List<Entry> entries = new ArrayList<>();
	private float chatPreviewAlpha;

	private NotificationManager() {
	}

	public static NotificationManager get() {
		return INSTANCE;
	}

	public void pushModuleToggle(String moduleName, boolean enabled) {
		ModuleManager mm = ModuleManager.get();
		if (mm == null || mm.notifications == null || !mm.notifications.isEnabled()) {
			return;
		}
		float duration = mm.notificationsDuration != null ? mm.notificationsDuration.get() : 2.5f;
		push(
			"mod:" + moduleName,
			StormLang.moduleName(moduleName),
			enabled ? StormLang.t("notif.enabled") : StormLang.t("notif.disabled"),
			enabled ? Type.ENABLED : Type.DISABLED,
			duration
		);
	}

	public void pushInfo(String title, String message) {
		ModuleManager mm = ModuleManager.get();
		if (mm == null || mm.notifications == null || !mm.notifications.isEnabled()) {
			return;
		}
		float duration = mm.notificationsDuration != null ? mm.notificationsDuration.get() : 2.5f;
		push("info:" + title, title, message, Type.INFO, duration);
	}

	public synchronized void push(String key, String title, String message, Type type, float durationSec) {
		long now = System.nanoTime();
		for (Entry e : this.entries) {
			if (e.key.equals(key)) {
				e.title = title;
				e.message = message;
				e.type = type;
				e.durationSec = Math.max(0.8f, durationSec);
				e.createdNanos = now;
				return;
			}
		}
		this.entries.add(new Entry(key, title, message, type, Math.max(0.8f, durationSec)));
		while (this.entries.size() > MAX_VISIBLE) {
			this.entries.remove(0);
		}
	}

	public synchronized void clear() {
		this.entries.clear();
		this.chatPreviewAlpha = 0f;
	}

	public synchronized void render(
		GuiGraphicsExtractor graphics, GuiTheme theme, ThemeManager tm, ModuleManager mm, DesignConfig d,
		HudDragManager drag, float guiW, float guiH, float dt, boolean chatOpen
	) {
		boolean enabled = dev.stormvisuals.client.showcase.ShowcaseState.get().hudOverlayEnabled && mm.notifications.isEnabled();
		if (!enabled) {
			for (int i = 0; i < this.entries.size(); i++) {
				this.entries.get(i).durationSec = 0f;
			}
		}
		long now = System.nanoTime();
		this.entries.removeIf(e -> {
			float elapsed = (now - e.createdNanos) / 1_000_000_000.0f;
			boolean expired = elapsed >= e.durationSec;
			e.anim = AnimUtil.damp(e.anim, expired ? 0f : 1f, expired ? 13f : 15f, dt);
			return expired && e.anim <= 0.015f;
		});

		float width = Math.min(BAR_WIDTH, guiW - 16f);
		if (width < 64f) return;
		int count = this.entries.size();
		this.chatPreviewAlpha = count == 0 ? AnimUtil.damp(this.chatPreviewAlpha, (enabled && chatOpen) ? 1f : 0f, 18f, dt) : 0f;
		HudAnimManager.setWidgetAlpha(HudWidgetId.NOTIFICATIONS.name(), count > 0 ? 1f : this.chatPreviewAlpha);
		if (count == 0 && this.chatPreviewAlpha <= 0.015f) return;

		float height = BAR_HEIGHT + Math.max(0, count - 1) * ROW_STEP;
		WidgetState widget = drag.updateWidget(HudWidgetId.NOTIFICATIONS,
			(guiW - width) * 0.5f, (guiH - height) * 0.5f, width, height, guiW, guiH, dt);
		float x = widget.renderX;
		float y = widget.renderY;
		float highlight = Math.max(widget.hoverAnim * 0.55f, widget.dragAnim);
		Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.94f);
		if (count == 0) {
			drawBar(graphics, tm, bg, theme.primary(), StormLang.t("notif.title"), StormLang.t("notif.preview"),
				x, y, width, this.chatPreviewAlpha, 0f, highlight);
			return;
		}

		for (int i = 0; i < count; i++) {
			Entry e = this.entries.get(count - 1 - i);
			float elapsed = (now - e.createdNanos) / 1_000_000_000.0f;
			float remain = Math.clamp(1f - elapsed / e.durationSec, 0f, 1f);
			float alpha = AnimUtil.easeOutCubic(e.anim);
			float targetY = i * ROW_STEP;
			e.yAnim = Float.isNaN(e.yAnim) ? targetY : AnimUtil.damp(e.yAnim, targetY, 15f, dt);
			Color4 accent = switch (e.type) {
				case ENABLED -> Color4.ofArgb(0xFF4ADE80);
				case DISABLED -> Color4.ofArgb(0xFFF87171);
				case INFO -> theme.primary();
			};
			drawBar(graphics, tm, bg, accent, e.title, e.message,
				x, y + e.yAnim - (1f - alpha) * 4f, width, alpha, remain, highlight);
		}
	}

	private void drawBar(GuiGraphicsExtractor graphics, ThemeManager tm, Color4 bg, Color4 accent, String title, String message,
		float x, float y, float width, float alpha, float remaining, float highlight) {
		float radius = 7f;
		float sidePadding = 7f;
		Color4 surface = Color4.lerp(bg, Color4.WHITE.withAlpha(bg.a()), highlight * 0.05f);
		if (tm.backgroundBlur) {
			Render2D.blurRect(graphics, x, y, width, BAR_HEIGHT, radius, surface, alpha);
		} else {
			Render2D.rect(x, y, width, BAR_HEIGHT).radius(radius).color(surface).alpha(alpha).draw(graphics);
		}

		float textY = y + BAR_HEIGHT * 0.5f;
		float titleSize = 7.5f;
		float messageSize = 7f;
		float textWidth = width - 2f * sidePadding - 5f;
		float messageWidth = MsdfFonts.MEDIUM.width(message, messageSize);
		String label = MsdfFonts.SEMIBOLD.truncate(title, titleSize, Math.max(textWidth * 0.5f, textWidth - messageWidth));
		float titleW = MsdfFonts.SEMIBOLD.width(label, titleSize);
		String detail = MsdfFonts.MEDIUM.truncate(message, messageSize, textWidth - titleW);
		float detailW = MsdfFonts.MEDIUM.width(detail, messageSize);
		MsdfFonts.SEMIBOLD.draw(graphics, label, x + sidePadding, textY - MsdfFonts.SEMIBOLD.capHeight(titleSize) * 0.5f,
			titleSize, Color4.WHITE.mulAlpha(alpha).toArgb());
		MsdfFonts.MEDIUM.draw(graphics, detail, x + width - detailW - sidePadding,
			textY - MsdfFonts.MEDIUM.capHeight(messageSize) * 0.5f, messageSize, Color4.ofArgb(0xFFCCD5E2).mulAlpha(alpha).toArgb());

		float progressWidth = (width - 2f * sidePadding) * remaining;
		if (progressWidth > 1f) {
			Render2D.rect(x + sidePadding, y + BAR_HEIGHT - 2f, progressWidth, 1f)
				.radius(0.5f).color(accent.withAlpha(0.8f)).alpha(alpha).draw(graphics);
		}
	}
}
