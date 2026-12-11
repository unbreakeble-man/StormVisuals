package dev.stormvisuals.client.lang;

import dev.stormvisuals.client.gui.AnimUtil;
import dev.stormvisuals.client.gui.GuiTheme;
import dev.stormvisuals.client.hud.NotificationManager;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Self-contained, HotSwap-safe UI helper for language switching in:
 * <ul>
 *     <li>Main Menu (top-right frosted-glass RU / EN / PL pill)</li>
 *     <li>ClickGUI Settings tab (dedicated Language card with Русский | English | Polski)</li>
 * </ul>
 * Stores all hover/bounds state in WeakHashMaps so existing Screen classes require zero new fields, methods, or lambdas.
 */
public final class LangSwitcherUi {
	private static final Map<Screen, PillState> MAIN_MENU_STATES = Collections.synchronizedMap(new WeakHashMap<>());
	private static final Map<Screen, CardState> CLICK_GUI_STATES = Collections.synchronizedMap(new WeakHashMap<>());

	private static final int COL_TEXT_PRIMARY = 0xFFF1F3F7;
	private static final int COL_TEXT_STRONG = 0xFFDEE4ED;
	private static final int COL_TEXT_PLACEHOLDER = 0xFF97A1AF;
	private static final int COL_BORDER_CARD = 0x0AFFFFFF;

	private LangSwitcherUi() {
	}

	private static final class PillState {
		float x, y, w, h;
		final float[] segX = new float[3];
		final float[] segW = new float[3];
		final float[] hover = new float[3];
		float activeIndicatorX = -1f;
	}

	private static final class CardState {
		boolean visible;
		float segX, segY, segW, segH;
		final float[] tabX = new float[3];
		final float[] tabW = new float[3];
	}

	/**
	 * Renders a compact top-right frosted-glass [ RU | EN | PL ] selector on {@code StormMainMenuScreen}.
	 */
	public static void renderMainMenuPill(
		GuiGraphicsExtractor graphics, Screen screen,
		int screenW, int screenH, GuiTheme theme,
		float alpha, float dt, int mouseX, int mouseY
	) {
		PillState st = MAIN_MENU_STATES.computeIfAbsent(screen, s -> new PillState());
		StormLanguage[] langs = StormLanguage.values();
		StormLanguage active = StormLang.get();

		float pad = 2.0f;
		float segW = 22.0f;
		float segH = 14.5f;
		float pillW = segW * langs.length + pad * 2f;
		float pillH = segH + pad * 2f;
		float pillX = screenW - pillW - 10f;
		float pillY = 10f;

		st.x = pillX;
		st.y = pillY;
		st.w = pillW;
		st.h = pillH;

		float pillRadius = Math.min(pillH * 0.36f, 8.0f);
		Render2D.blurRect(graphics, pillX, pillY, pillW, pillH, pillRadius, Color4.ofArgb(0x6E0B1B3E), alpha);

		float targetIndX = pillX + pad + active.ordinal() * segW;
		if (st.activeIndicatorX < 0f) {
			st.activeIndicatorX = targetIndX;
		} else {
			st.activeIndicatorX = AnimUtil.damp(st.activeIndicatorX, targetIndX, 16f, dt);
		}

		float indRadius = Math.max(2.0f, pillRadius - pad * 0.7f);
		Render2D.rect(st.activeIndicatorX, pillY + pad, segW, segH)
			.radius(indRadius)
			.color(Color4.ofArgb(0x96163B85))
			.alpha(alpha)
			.draw(graphics);

		for (int i = 0; i < langs.length; i++) {
			StormLanguage lang = langs[i];
			float sx = pillX + pad + i * segW;
			st.segX[i] = sx;
			st.segW[i] = segW;

			boolean isAct = (lang == active);
			boolean hov = isInside(mouseX, mouseY, sx, pillY + pad, segW, segH);
			st.hover[i] = AnimUtil.damp(st.hover[i], hov ? 1f : 0f, 15f, dt);

			int col = isAct
				? Color4.WHITE.mulAlpha(alpha).toArgb()
				: Color4.lerp(Color4.ofArgb(0xFF94A3B8), Color4.ofArgb(0xFFE6EAE9), st.hover[i]).mulAlpha(alpha).toArgb();
			MsdfFonts.SEMIBOLD.drawCenteredXY(
				graphics, lang.shortLabel,
				sx + segW * 0.5f, pillY + pillH * 0.5f,
				6.1f, col
			);
		}
	}

	/** Handles clicks on the Main Menu language pill. Returns true if consumed. */
	public static boolean handleMainMenuClick(Screen screen, double mx, double my) {
		PillState st = MAIN_MENU_STATES.get(screen);
		if (st == null || !isInside(mx, my, st.x, st.y, st.w, st.h)) {
			return false;
		}
		StormLanguage[] langs = StormLanguage.values();
		for (int i = 0; i < langs.length; i++) {
			if (mx >= st.segX[i] && mx <= st.segX[i] + st.segW[i]) {
				StormLang.set(langs[i]);
				return true;
			}
		}
		return true;
	}

	/** Clears ClickGUI language card visibility at the start of every frame. */
	public static void resetClickGuiCard(Screen screen) {
		CardState st = CLICK_GUI_STATES.get(screen);
		if (st != null) {
			st.visible = false;
		}
	}

	/**
	 * Renders the dedicated Language Card inside ClickGUI's Settings dashboard left column
	 * with zero new fields or lambdas required on {@code StormClickGuiScreen}.
	 */
	public static float renderClickGuiLanguageCard(
		GuiGraphicsExtractor graphics, Screen screen,
		float x, float y, float w,
		GuiTheme theme, float cardFillAlpha, float alpha,
		boolean inContent, int mouseX, int mouseY
	) {
		CardState st = CLICK_GUI_STATES.computeIfAbsent(screen, s -> new CardState());
		float cardH = 37f;

		Render2D.rect(x, y, w, cardH)
			.radius(8.0f)
			.color(theme.cardSurface(cardFillAlpha))
			.border(0.65f, Color4.ofArgb(COL_BORDER_CARD))
			.borderAlign(BorderAlign.INNER)
			.alpha(alpha)
			.draw(graphics);

		MsdfFonts.MEDIUM.draw(
			graphics, StormLang.t("gui.lang_title"),
			x + 9f, y + 7.2f, 7.2f,
			Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(alpha).toArgb()
		);
		StormLanguage active = StormLang.get();
		MsdfFonts.MEDIUM.drawRight(
			graphics, active.shortLabel,
			x + w - 9f, y + 7.8f, 5.8f,
			theme.primary().mulAlpha(0.92f * alpha).toArgb()
		);

		float segX = x + 8f;
		float segY = y + 18.2f;
		float segW = w - 16f;
		float segH = 13.5f;
		float pad = 1.4f;
		StormLanguage[] langs = StormLanguage.values();
		float tabW = (segW - pad * 2f) / langs.length;

		st.visible = true;
		st.segX = segX;
		st.segY = segY;
		st.segW = segW;
		st.segH = segH;

		Render2D.rect(segX, segY, segW, segH)
			.radius(4.6f)
			.color(theme.controlSurface().withAlpha(0.84f))
			.alpha(alpha)
			.draw(graphics);

		for (int i = 0; i < langs.length; i++) {
			StormLanguage lang = langs[i];
			boolean isAct = (lang == active);
			float tx = segX + pad + i * tabW;
			st.tabX[i] = tx;
			st.tabW[i] = tabW;
			boolean hov = inContent && isInside(mouseX, mouseY, tx, segY, tabW, segH);

			if (isAct) {
				Render2D.rect(tx, segY + pad, tabW, segH - pad * 2f)
					.radius(3.5f)
					.color(theme.controlActiveSurface())
					.alpha(alpha)
					.draw(graphics);
			} else if (hov) {
				Render2D.rect(tx, segY + pad, tabW, segH - pad * 2f)
					.radius(3.5f)
					.color(Color4.WHITE.withAlpha(0.05f))
					.alpha(alpha)
					.draw(graphics);
			}

			int txtCol = isAct ? COL_TEXT_STRONG : (hov ? COL_TEXT_STRONG : COL_TEXT_PLACEHOLDER);
			String label = MsdfFonts.MEDIUM.truncate(lang.nativeName, 5.6f, tabW - 3f);
			MsdfFonts.MEDIUM.drawCenteredXY(
				graphics, label,
				tx + tabW * 0.5f, segY + segH * 0.5f,
				5.6f, Color4.ofArgb(txtCol).mulAlpha(alpha).toArgb()
			);
		}

		return cardH;
	}

	/** Handles clicks on the ClickGUI Settings Language card. Returns true if consumed. */
	public static boolean handleClickGuiCardClick(Screen screen, double mx, double my, int btn, boolean inContent) {
		if (btn != 0 || !inContent) {
			return false;
		}
		CardState st = CLICK_GUI_STATES.get(screen);
		if (st == null || !st.visible || !isInside(mx, my, st.segX, st.segY, st.segW, st.segH)) {
			return false;
		}
		StormLanguage[] langs = StormLanguage.values();
		for (int i = 0; i < langs.length; i++) {
			if (mx >= st.tabX[i] && mx <= st.tabX[i] + st.tabW[i]) {
				if (StormLang.get() != langs[i]) {
					StormLang.set(langs[i]);
					NotificationManager.get().pushInfo(StormLang.t("gui.lang_notif_title"), StormLang.t("gui.lang_notif_msg"));
				}
				return true;
			}
		}
		return true;
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}
}
