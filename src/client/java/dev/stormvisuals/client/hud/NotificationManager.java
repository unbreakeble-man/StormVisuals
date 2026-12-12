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
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Smooth, Gaussian-blurred toast notification manager for module toggles and client events.
 */
public final class NotificationManager {
	private static final NotificationManager INSTANCE = new NotificationManager();
	private static final int MAX_VISIBLE = 6;
	private static final float BAR_WIDTH = 118f;
	private static final float BAR_HEIGHT = 17f;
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
			null,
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
		// A real event always replaces the chat demo, even during its exit animation.
		if (!entries.isEmpty() && entries.getFirst().key.startsWith("preview:")) {
			entries.removeFirst();
		}
		// Each toggle gets its own row. Only repeated informational messages refresh in place.
		if (type == Type.INFO) {
			for (Entry e : this.entries) {
				if (e.type == Type.INFO && e.key.equals(key)) {
					e.title = title;
					e.message = message;
					e.durationSec = Math.max(0.8f, durationSec);
					e.createdNanos = now;
					return;
				}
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
		Entry previous = entries.isEmpty() ? null : entries.getFirst();
		this.entries.removeIf(e -> {
			float elapsed = (now - e.createdNanos) / 1_000_000_000.0f;
			boolean expired = elapsed >= e.durationSec;
			boolean demo = e.key.startsWith("preview:");
			float enter = demo ? 0.17f : 0.36f;
			float exit = demo ? 0.14f : 0.19f;
			e.anim = Math.clamp(e.anim + (expired ? -dt / exit : dt / enter), 0f, 1f);
			return expired && e.anim == 0f;
		});

		boolean showDemo = enabled && chatOpen;
		if (showDemo && entries.isEmpty()) {
			float duration = mm.notificationsDuration != null ? mm.notificationsDuration.get() : 2.5f;
			// Rotate only after the previous card has fully faded out.
			Entry sample = switch (previous == null ? "" : previous.key) {
				case "preview:on" -> new Entry("preview:off", StormLang.moduleName("TargetESP"), null, Type.DISABLED, duration);
				case "preview:off" -> new Entry("preview:helmet", StormLang.tr(
					"У незеритового шлема осталось менее 10%", "Netherite helmet durability is below 10%",
					"Hełm z netherytu ma mniej niż 10% trwałości"), null, Type.INFO, duration);
				case "preview:helmet" -> new Entry("preview:effect", StormLang.tr(
					"Эффект \"Скорость\" скоро закончится", "The Speed effect will expire soon",
					"Efekt szybkości wkrótce wygaśnie"), null, Type.INFO, duration);
				default -> new Entry("preview:on", StormLang.moduleName("TargetESP"), null, Type.ENABLED, duration);
			};
			sample.createdNanos = now;
			entries.add(sample);
		}
		boolean preview = !entries.isEmpty() && entries.getFirst().key.startsWith("preview:");
		chatPreviewAlpha = preview ? AnimUtil.damp(chatPreviewAlpha, showDemo ? 1f : 0f, 18f, dt) : 0f;
		if (preview && !showDemo && chatPreviewAlpha <= 0.015f) entries.clear();
		int count = entries.size();
		HudAnimManager.setWidgetAlpha(HudWidgetId.NOTIFICATIONS.name(), count == 0 ? 0f : preview ? chatPreviewAlpha : 1f);
		if (!preview || count == 0) NotificationLayout.reset();
		if (count == 0) return;

		// The saved drag position always refers to the same anchor, regardless of row lengths.
		float anchorWidth = Math.min(BAR_WIDTH, guiW - 16f);
		if (anchorWidth < 64f) return;
		float height = BAR_HEIGHT + Math.max(0, count - 1) * ROW_STEP;
		WidgetState widget = drag.updateWidget(HudWidgetId.NOTIFICATIONS,
			(guiW - anchorWidth) * 0.5f, (guiH - BAR_HEIGHT) * 0.5f, anchorWidth, height, guiW, guiH, dt);
		float centerX = widget.renderX + anchorWidth * 0.5f;
		float maxWidth = Math.max(anchorWidth, Math.min(188f, 2f * (Math.min(centerX, guiW - centerX) - 2f)));
		float y = widget.renderY;
		float highlight = Math.max(widget.hoverAnim * 0.55f, widget.dragAnim);
		Color4 bg = DesignConfig.resolveColor(d.bodyColorOverride, theme.windowTop(), tm.backgroundBlur ? d.hudBlurAlpha : 0.94f);

		Color4 surface = Color4.lerp(bg, Color4.WHITE.withAlpha(bg.a()), highlight * 0.05f);
		float nextRowY = -Math.min(y, ROW_STEP);
		for (int i = 0; i < count; i++) {
			Entry e = this.entries.get(count - 1 - i);
			float elapsed = (now - e.createdNanos) / 1_000_000_000.0f;
			boolean exiting = elapsed >= e.durationSec;
			float remain = exiting ? 0f : 1f - elapsed / e.durationSec;
			float alpha = preview ? chatPreviewAlpha * e.anim * e.anim * (3f - 2f * e.anim) : e.anim * (2f - e.anim);
			float t = 1f - e.anim;
			float offset = preview ? 0f : exiting ? t * t * 0.4f : t * t * (2.35f * t - 1.35f);
			float scale = 1f - 0.12f * offset;
			float targetY = i * ROW_STEP;
			e.yAnim = Float.isNaN(e.yAnim) ? targetY : AnimUtil.damp(e.yAnim, targetY, 18f, dt);
			float rowY = Math.max(nextRowY, e.yAnim - ROW_STEP * offset);
			nextRowY = rowY + ROW_STEP;
			float cy = y + rowY + BAR_HEIGHT * 0.5f;
			boolean helmet = e.key.equals("preview:helmet");
			boolean effect = e.key.equals("preview:effect");
			float width = NotificationLayout.width(e.title, e.message, anchorWidth, maxWidth, preview, dt);
			Color4 accent = switch (e.type) {
				case ENABLED -> Color4.ofArgb(0xFF00F58B);
				case DISABLED -> Color4.ofArgb(0xFFFF384F);
				case INFO -> helmet ? Color4.ofArgb(0xFFFFAC00) : effect ? Color4.ofArgb(0xFF00D9FF) : theme.primary();
			};
			var pose = graphics.pose();
			pose.pushMatrix();
			try {
				pose.translate(centerX, cy);
				pose.scale(scale, scale);
				float left = -width * 0.5f;
				boolean toggle = e.type != Type.INFO;
				drawBar(graphics, tm, surface, accent, e.title, toggle ? null : e.message,
					left, -BAR_HEIGHT * 0.5f, width, alpha, remain, preview ? chatPreviewAlpha : alpha);
				if (toggle) {
					float progress = preview || exiting ? 1f : AnimUtil.easeOutCubic(e.anim);
					float knob = e.type == Type.ENABLED ? progress : 1f - progress;
					Render2D.rect(left + 5f, -4f, 14f, 8f).radius(4f).color(accent).alpha(alpha).draw(graphics);
					Render2D.circle(left + 9f + 6f * knob, 0f, 3f).color(Color4.WHITE).alpha(alpha).draw(graphics);
				} else if (helmet || effect) {
					Identifier sprite = Identifier.withDefaultNamespace(helmet
						? "textures/item/netherite_helmet.png" : "textures/mob_effect/speed.png");
					Render2D.roundedTexture(graphics, sprite, left + 6f, -5.5f, 11f, 11f, 0f, 0f, 0f, 1f, 1f, alpha);
				} else {
					var icon = e.key.equals("info:HUD") ? Icons.HUD
						: e.title.equals(StormLang.t("gui.cfg_notif_title")) ? Icons.CONFIGS : Icons.WORLD;
					icon.drawCentered(graphics, left + 11f, 0f, 10f, accent.mulAlpha(alpha));
				}
			} finally {
				pose.popMatrix();
			}
		}
	}

	private void drawBar(GuiGraphicsExtractor graphics, ThemeManager tm, Color4 bg, Color4 accent, String title, String message,
		float x, float y, float width, float alpha, float remaining, float surfaceAlpha) {
		float radius = BAR_HEIGHT * 0.5f;
		if (tm.backgroundBlur) {
			Render2D.blurRect(graphics, x, y, width, BAR_HEIGHT, radius, bg, surfaceAlpha);
		} else {
			Render2D.rect(x, y, width, BAR_HEIGHT).radius(radius).color(bg).alpha(surfaceAlpha).draw(graphics);
		}

		float textY = y + BAR_HEIGHT * 0.5f;
		float messageSize = 6.6f;
		float ringRadius = 4f;
		float ringX = x + width - 5f - ringRadius;
		float textRight = ringX - ringRadius - 5f;
		float textLeft = x + 24f;
		float textWidth = textRight - textLeft;
		float titleSize = Math.clamp(7.5f * textWidth / Math.max(1f, MsdfFonts.SEMIBOLD.width(title, 7.5f)), 5.8f, 7.5f);
		float messageWidth = message == null ? 0f : MsdfFonts.MEDIUM.width(message, messageSize) + 5f;
		String label = MsdfFonts.SEMIBOLD.truncate(title, titleSize, Math.max(textWidth * 0.5f, textWidth - messageWidth));
		MsdfFonts.SEMIBOLD.draw(graphics, label, textLeft, textY - MsdfFonts.SEMIBOLD.capHeight(titleSize) * 0.5f,
			titleSize, Color4.WHITE.mulAlpha(alpha).toArgb());
		if (message != null) {
			float titleW = MsdfFonts.SEMIBOLD.width(label, titleSize);
			String detail = MsdfFonts.MEDIUM.truncate(message, messageSize, textWidth - titleW - 5f);
			float detailW = MsdfFonts.MEDIUM.width(detail, messageSize);
			MsdfFonts.MEDIUM.draw(graphics, detail, textRight - detailW,
				textY - MsdfFonts.MEDIUM.capHeight(messageSize) * 0.5f, messageSize, Color4.ofArgb(0xFFCCD5E2).mulAlpha(alpha).toArgb());
		}

		Render2D.ring(ringX, textY, ringRadius, 1.25f).color(accent).alpha(0.2f * alpha).draw(graphics);
		if (remaining > 0f) {
			float sweep = 360f * remaining;
			// Fade the rounded cap as the arc shrinks to a dot.
			Render2D.arc(ringX, textY, ringRadius, 270f - sweep, sweep, 1.25f)
				.color(accent).alpha(alpha * Math.min(1f, sweep / 15f)).draw(graphics);
		}
	}
}
