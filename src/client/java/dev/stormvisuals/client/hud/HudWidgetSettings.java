package dev.stormvisuals.client.hud;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.gui.ThemeManager;
import dev.stormvisuals.client.hotswap.DesignConfig;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-HUD-widget right-click settings popup and persistent runtime flags.
 *
 * <p>Kept as a standalone class (no new fields on {@link HudDragManager.WidgetState})
 * so HotSwap works cleanly without JVM schema changes.</p>
 */
public final class HudWidgetSettings {
	private static final HudWidgetSettings INSTANCE = new HudWidgetSettings();

	private static final float POPUP_W = 148f;
	private static final float POPUP_H = 42f;
	private static final float PAD_X = 8f;
	private static final float ROW_Y_OFFSET = 18f;
	private static final float ROW_H = 19f;

	private final Map<String, Boolean> allowConnectMap = new HashMap<>();

	private String openWidgetKey = null;
	private String lastWidgetKey = null;
	private float popupX = 0f;
	private float popupY = 0f;
	private float openAnim = 0f;
	private float rowHoverAnim = 0f;

	private HudWidgetSettings() {
	}

	public static HudWidgetSettings get() {
		return INSTANCE;
	}

	public boolean isConnectAllowed(String widgetKey) {
		if (widgetKey == null || widgetKey.isEmpty()) {
			return true;
		}
		return this.allowConnectMap.getOrDefault(widgetKey, true);
	}

	public void setConnectAllowed(String widgetKey, boolean allowed) {
		if (widgetKey != null && !widgetKey.isEmpty()) {
			this.allowConnectMap.put(widgetKey, allowed);
		}
	}

	public void toggleConnectAllowed(String widgetKey) {
		setConnectAllowed(widgetKey, !isConnectAllowed(widgetKey));
	}

	public boolean isOpen() {
		return this.openWidgetKey != null;
	}

	public void openFor(HudDragManager.WidgetState widget, float clickX, float clickY, float guiW, float guiH) {
		if (widget == null) {
			close();
			return;
		}
		String key = widget.key();
		if (key.equals(this.openWidgetKey)) {
			close();
			return;
		}
		this.openWidgetKey = key;
		this.lastWidgetKey = key;

		float x = clickX + 6f;
		float y = clickY + 6f;
		if (x + POPUP_W > guiW - 6f) {
			x = Math.max(6f, clickX - POPUP_W - 6f);
		}
		if (y + POPUP_H > guiH - 36f) {
			y = Math.max(6f, clickY - POPUP_H - 6f);
		}
		this.popupX = x;
		this.popupY = y;
	}

	public void close() {
		this.openWidgetKey = null;
	}

	/**
	 * Handles mouse clicks while the settings popup is open.
	 *
	 * @return {@code true} if the click was consumed by the popup.
	 */
	public boolean handleClick(double mx, double my, int button) {
		if (this.openWidgetKey == null) {
			return false;
		}
		boolean insideBox = mx >= this.popupX && mx <= this.popupX + POPUP_W
			&& my >= this.popupY && my <= this.popupY + POPUP_H;
		if (!insideBox) {
			close();
			return false;
		}
		if (button == 0) {
			float rowY = this.popupY + ROW_Y_OFFSET;
			if (my >= rowY && my <= rowY + ROW_H) {
				toggleConnectAllowed(this.openWidgetKey);
			}
		}
		return true;
	}

	public void render(
		GuiGraphicsExtractor graphics,
		GuiTheme theme,
		ThemeManager tm,
		DesignConfig d,
		float guiW,
		float guiH,
		float dt
	) {
		Minecraft mc = Minecraft.getInstance();
		if (!(mc.gui.screen() instanceof ChatScreen)) {
			this.openWidgetKey = null;
		}

		boolean open = this.openWidgetKey != null;
		this.openAnim = AnimUtil.damp(this.openAnim, open ? 1f : 0f, open ? 15f : 18f, dt);
		if (this.openAnim < 0.01f && !open) {
			this.lastWidgetKey = null;
			return;
		}

		String key = open ? this.openWidgetKey : this.lastWidgetKey;
		if (key == null) {
			return;
		}

		double winScale = mc.getWindow().getGuiScale();
		float mx = (float) (mc.mouseHandler.xpos() / Math.max(1.0, winScale));
		float my = (float) (mc.mouseHandler.ypos() / Math.max(1.0, winScale));

		float ease = AnimUtil.easeOutCubic(this.openAnim);
		float alpha = Math.clamp(this.openAnim * 1.25f, 0f, 1f);
		float drawX = this.popupX;
		float drawY = this.popupY - (1f - ease) * 4f;

		float rowX = drawX + 4f;
		float rowY = drawY + ROW_Y_OFFSET;
		float rowW = POPUP_W - 8f;
		boolean hovered = open && mx >= rowX && mx <= rowX + rowW && my >= rowY && my <= rowY + ROW_H;
		this.rowHoverAnim = AnimUtil.damp(this.rowHoverAnim, hovered ? 1f : 0f, 16f, dt);

		Color4 bg = DesignConfig.resolveColor(
			d.bodyColorOverride,
			theme.windowTop(),
			tm.backgroundBlur ? d.hudBlurAlpha : 0.94f
		);
		if (tm.backgroundBlur) {
			Render2D.blurRect(graphics, drawX, drawY, POPUP_W, POPUP_H, 8f, bg, alpha);
		} else {
			Render2D.rect(drawX, drawY, POPUP_W, POPUP_H).radius(8f).color(bg).alpha(alpha).draw(graphics);
		}

		// Subtle border
		Render2D.rect(drawX, drawY, POPUP_W, POPUP_H)
			.radius(8f)
			.color(Color4.TRANSPARENT)
			.border(0.75f, new Color4(1f, 1f, 1f, 0.10f * alpha))
			.draw(graphics);

		// Header: widget name
		String header = prettyWidgetName(key);
		int headerCol = withAlpha(0xFF9AA7BC, alpha);
		MsdfFonts.MEDIUM.draw(graphics, header, drawX + PAD_X, drawY + 5.5f, 6.0f, headerCol);

		// Hover highlight on setting row
		if (this.rowHoverAnim > 0.02f) {
			Render2D.rect(rowX, rowY, rowW, ROW_H)
				.radius(5.5f)
				.color(new Color4(1f, 1f, 1f, 0.07f * this.rowHoverAnim * alpha))
				.draw(graphics);
		}

		// Setting label: "Разрешить соединение"
		int labelCol = withAlpha(0xFFEFF4FC, alpha);
		float labelSize = 6.6f;
		float labelY = rowY + (ROW_H - MsdfFonts.MEDIUM.capHeight(labelSize)) * 0.5f - 0.2f;
		MsdfFonts.MEDIUM.draw(graphics, "Разрешить соединение", drawX + PAD_X, labelY, labelSize, labelCol);

		// Status badge on the right: green checkmark or red cross
		boolean allowed = isConnectAllowed(key);
		float badgeSize = 14f;
		float badgeX = drawX + POPUP_W - PAD_X - badgeSize;
		float badgeY = rowY + (ROW_H - badgeSize) * 0.5f;
		float cx = badgeX + badgeSize * 0.5f;
		float cy = badgeY + badgeSize * 0.5f;

		if (allowed) {
			Color4 greenBg = new Color4(0.20f, 0.83f, 0.60f, 0.18f * alpha);
			Color4 greenFg = new Color4(0.22f, 0.90f, 0.62f, alpha);
			Render2D.rect(badgeX, badgeY, badgeSize, badgeSize)
				.radius(4.5f)
				.color(greenBg)
				.draw(graphics);
			// Crisp vector checkmark (short left stroke + longer right stroke)
			Render2D.rect(cx - 3.3f, cy - 0.1f, 3.3f, 1.35f)
				.radius(0.65f)
				.rotationDeg(45f)
				.color(greenFg)
				.draw(graphics);
			Render2D.rect(cx - 1.5f, cy - 0.8f, 5.6f, 1.35f)
				.radius(0.65f)
				.rotationDeg(-45f)
				.color(greenFg)
				.draw(graphics);
		} else {
			Color4 redBg = new Color4(0.96f, 0.36f, 0.38f, 0.18f * alpha);
			Color4 redFg = new Color4(0.98f, 0.42f, 0.44f, alpha);
			Render2D.rect(badgeX, badgeY, badgeSize, badgeSize)
				.radius(4.5f)
				.color(redBg)
				.draw(graphics);
			// Crisp vector cross (X)
			Render2D.rect(cx - 3.4f, cy - 0.65f, 6.8f, 1.3f)
				.radius(0.65f)
				.rotationDeg(45f)
				.color(redFg)
				.draw(graphics);
			Render2D.rect(cx - 3.4f, cy - 0.65f, 6.8f, 1.3f)
				.radius(0.65f)
				.rotationDeg(-45f)
				.color(redFg)
				.draw(graphics);
		}
	}

	private static String prettyWidgetName(String key) {
		return switch (key) {
			case "WATERMARK" -> "Watermark";
			case "ARRAYLIST" -> "ArrayList";
			case "KEYSTROKES" -> "Keystrokes";
			case "TARGET_HUD" -> "TargetHUD";
			case "MUSIC_HUD" -> "MusicHUD";
			case "COORDS_HUD" -> "Coords";
			case "BPS_HUD" -> "BPS";
			case "POTIONS" -> "Potions";
			case "COOLDOWNS" -> "Cooldowns";
			case "HOTKEYS" -> "Hotkeys";
			case "NOTIFICATIONS" -> "Notifications";
			case "BOSS_BAR" -> "BossBar";
			default -> key;
		};
	}

	private static int withAlpha(int argb, float alpha) {
		int a = Math.clamp(Math.round(((argb >>> 24) & 0xFF) * alpha), 0, 255);
		return (a << 24) | (argb & 0x00FFFFFF);
	}
}
