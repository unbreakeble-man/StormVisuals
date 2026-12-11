package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.module.VisualModule;
import dev.stormvisuals.client.render.BorderAlign;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;
import java.util.function.Consumer;

/**
 * Centered animated search popup for StormClickGuiScreen (opened via Ctrl+F).
 * Kept in a dedicated helper class so StormClickGuiScreen remains HotSwap-safe.
 */
final class ClickGuiSearchPopup {
	private static final int COL_TEXT_PRIMARY     = 0xFFF1F3F7;
	private static final int COL_TEXT_STRONG      = 0xFFDEE4ED;
	private static final int COL_TEXT_TERTIARY    = 0xFF9EA6B3;
	private static final int COL_TEXT_PLACEHOLDER = 0xFF97A1AF;

	private static float lastPopupX, lastPopupY, lastPopupW, lastPopupH;

	private ClickGuiSearchPopup() {
	}

	static boolean isInsidePopup(double mx, double my) {
		return mx >= lastPopupX && mx <= lastPopupX + lastPopupW
			&& my >= lastPopupY && my <= lastPopupY + lastPopupH;
	}

	static void render(
		GuiGraphicsExtractor graphics,
		GuiTheme theme,
		float time,
		float winX, float winY, float winW, float winH, float winRadius,
		boolean blurActive,
		float openAlpha,
		float popupAnim,
		boolean searchFocused,
		String searchQuery,
		int mouseX, int mouseY,
		Consumer<PopupAction> registerZone
	) {
		if (popupAnim <= 0.004f) {
			lastPopupW = 0f;
			lastPopupH = 0f;
			return;
		}

		float eased = AnimUtil.easeOutQuint(Math.clamp(popupAnim, 0f, 1f));
		float alpha = eased * openAlpha;

		// Soft dim overlay over the entire ClickGUI window
		Render2D.rect(winX, winY, winW, winH)
			.radius(winRadius)
			.color(Color4.BLACK.withAlpha(0.48f * alpha))
			.draw(graphics);

		// Compute centered popup geometry
		boolean hasQuery = !searchQuery.isBlank();
		List<VisualModule> matches = hasQuery ? ModuleManager.get().search(searchQuery) : List.of();
		int visibleRows = hasQuery ? Math.min(matches.size(), 5) : 0;

		float popupW = Math.clamp(winW * 0.62f, 200f, 268f);
		float inputH = 28f;
		float rowH = 21f;
		float rowGap = 2.5f;
		float listPadTop = 6f;
		float listPadBot = 8f;
		float footerH = hasQuery
			? (visibleRows > 0 ? listPadTop + visibleRows * rowH + Math.max(0, visibleRows - 1) * rowGap + listPadBot : 26f)
			: 22f;
		float popupH = inputH + footerH;

		float popupX = winX + (winW - popupW) * 0.5f;
		float popupY = winY + (winH - popupH) * 0.5f;
		float slideY = (1f - eased) * 7f;
		float scale = 0.93f + 0.07f * eased;

		lastPopupX = popupX;
		lastPopupY = popupY;
		lastPopupW = popupW;
		lastPopupH = popupH;

		float cx = popupX + popupW * 0.5f;
		float cy = popupY + popupH * 0.5f;

		graphics.pose().pushMatrix();
		graphics.pose().translate(cx, cy + slideY);
		graphics.pose().scale(scale, scale);
		graphics.pose().translate(-cx, -cy);

		try {
			float popupRadius = 10f;

			// Drop shadow
			Render2D.rect(popupX, popupY, popupW, popupH)
				.radius(popupRadius)
				.color(Color4.TRANSPARENT)
				.glow(16f, Color4.ofArgb(0x78000000).mulAlpha(alpha))
				.draw(graphics);

			// Popup surface
			Color4 bg = Color4.lerp(theme.cardSurface(1f), Color4.ofArgb(0xFF0C0E11), 0.35f)
				.withAlpha(blurActive ? 0.94f : 0.98f);
			if (blurActive) {
				Render2D.blurRect(graphics, popupX, popupY, popupW, popupH, popupRadius, bg, alpha);
			} else {
				Render2D.rect(popupX, popupY, popupW, popupH)
					.radius(popupRadius)
					.color(bg)
					.alpha(alpha)
					.draw(graphics);
			}

			// Crisp border with subtle theme accent
			Color4 borderCol = Color4.lerp(Color4.WHITE.withAlpha(0.14f), theme.primary().withAlpha(0.45f), 0.55f);
			Render2D.rect(popupX, popupY, popupW, popupH)
				.radius(popupRadius)
				.color(Color4.TRANSPARENT)
				.border(0.8f, borderCol.mulAlpha(alpha))
				.borderAlign(BorderAlign.INNER)
				.draw(graphics);

			// Search icon
			Icons.SEARCH.drawCentered(
				graphics,
				popupX + 14.5f,
				popupY + inputH * 0.5f,
				8.6f,
				theme.primary().mulAlpha(alpha)
			);

			// Input text / placeholder
			float textX = popupX + 25.5f;
			float textY = popupY + (inputH - MsdfFonts.MEDIUM.capHeight(7.4f)) * 0.5f;
			float rightLimit = popupX + popupW - (hasQuery ? 44f : 32f);

			if (searchQuery.isEmpty()) {
				boolean blink = searchFocused && ((int) (time * 2.2f) % 2 == 0);
				if (blink) {
					Render2D.rect(textX, popupY + 8.5f, 0.9f, inputH - 17f)
						.radius(0.45f)
						.color(theme.primary().mulAlpha(alpha))
						.draw(graphics);
				}
				MsdfFonts.MEDIUM.draw(
					graphics,
					StormLang.t("search.placeholder_short"),
					textX + 2.5f,
					textY,
					7.4f,
					Color4.ofArgb(COL_TEXT_PLACEHOLDER).mulAlpha(alpha).toArgb()
				);
			} else {
				boolean blink = searchFocused && ((int) (time * 2.2f) % 2 == 0);
				String shown = searchQuery + (blink ? "|" : "");
				MsdfFonts.MEDIUM.drawClippedFade(
					graphics,
					shown,
					textX,
					textY,
					7.4f,
					Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(alpha).toArgb(),
					textX,
					rightLimit,
					8f
				);
			}

			// Clear button when query is non-empty
			if (hasQuery && searchFocused) {
				float clearX = popupX + popupW - 39f;
				float clearY = popupY + (inputH - 12f) * 0.5f;
				boolean clearHov = isInside(mouseX, mouseY, clearX, clearY, 12f, 12f);
				Render2D.circle(clearX + 6f, clearY + 6f, 5.2f)
					.color(Color4.WHITE.withAlpha((clearHov ? 0.22f : 0.10f) * alpha))
					.draw(graphics);
				Icons.CLOSE.drawCentered(graphics, clearX + 6f, clearY + 6f, 5.6f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(alpha));
				registerZone.accept(new PopupAction(clearX, clearY, 12f, 12f, PopupAction.Type.CLEAR, null));
			}

			// ESC badge
			float escW = 20f;
			float escH = 12f;
			float escX = popupX + popupW - escW - 7f;
			float escY = popupY + (inputH - escH) * 0.5f;
			boolean escHov = searchFocused && isInside(mouseX, mouseY, escX, escY, escW, escH);
			Render2D.rect(escX, escY, escW, escH)
				.radius(3.5f)
				.color(theme.kbdSurface().withAlpha((escHov ? 0.95f : 0.72f) * alpha))
				.draw(graphics);
			MsdfFonts.MEDIUM.drawCenteredXY(
				graphics,
				"ESC",
				escX + escW * 0.5f,
				escY + escH * 0.5f,
				5.2f,
				Color4.ofArgb(escHov ? COL_TEXT_PRIMARY : COL_TEXT_PLACEHOLDER).mulAlpha(alpha).toArgb()
			);
			if (searchFocused) {
				registerZone.accept(new PopupAction(escX, escY, escW, escH, PopupAction.Type.CLOSE, null));
			}

			// Divider between input and results/footer
			Render2D.rect(popupX + 8f, popupY + inputH, popupW - 16f, 0.75f)
				.color(theme.dividerColor().mulAlpha(alpha))
				.draw(graphics);

			// Results or helper footer
			if (!hasQuery) {
				MsdfFonts.MEDIUM.draw(
					graphics,
					StormLang.t("search.start_typing"),
					popupX + 12f,
					popupY + inputH + (footerH - MsdfFonts.MEDIUM.capHeight(6.1f)) * 0.5f,
					6.1f,
					Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(alpha * 0.85f).toArgb()
				);
			} else if (matches.isEmpty()) {
				MsdfFonts.MEDIUM.draw(
					graphics,
					StormLang.t("search.nothing_short"),
					popupX + 12f,
					popupY + inputH + (footerH - MsdfFonts.MEDIUM.capHeight(6.4f)) * 0.5f,
					6.4f,
					Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(alpha).toArgb()
				);
			} else {
				float curY = popupY + inputH + listPadTop;
				float rowX = popupX + 7f;
				float rowW = popupW - 14f;
				for (int i = 0; i < visibleRows; i++) {
					VisualModule mod = matches.get(i);
					boolean hov = searchFocused && isInside(mouseX, mouseY, rowX, curY, rowW, rowH);
					boolean enabled = mod.isEnabled();

					if (hov || enabled) {
						Color4 rowBg = hov
							? Color4.lerp(theme.rowSelectedSurface(), theme.primary(), 0.12f).withAlpha(0.82f * alpha)
							: theme.rowSelectedSurface().withAlpha(0.45f * alpha);
						Render2D.rect(rowX, curY, rowW, rowH)
							.radius(5.5f)
							.color(rowBg)
							.draw(graphics);
					}

					// Status dot
					Color4 dotCol = enabled
						? theme.primary().mulAlpha(alpha)
						: Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(0.45f * alpha);
					Render2D.circle(rowX + 9f, curY + rowH * 0.5f, 2.3f)
						.color(dotCol)
						.draw(graphics);

					// Module name
					float nameY = curY + (rowH - MsdfFonts.MEDIUM.capHeight(6.9f)) * 0.5f;
					int nameCol = Color4.ofArgb(enabled ? COL_TEXT_PRIMARY : COL_TEXT_STRONG).mulAlpha(alpha).toArgb();
					MsdfFonts.MEDIUM.draw(graphics, StormLang.moduleName(mod.getName()), rowX + 17f, nameY, 6.9f, nameCol);

					// Category tag on the right
					String cat = StormLang.category(mod.getCategory());
					float catW = MsdfFonts.MEDIUM.width(cat, 5.5f);
					MsdfFonts.MEDIUM.draw(
						graphics,
						cat,
						rowX + rowW - catW - 7f,
						curY + (rowH - MsdfFonts.MEDIUM.capHeight(5.5f)) * 0.5f,
						5.5f,
						Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(0.8f * alpha).toArgb()
					);

					if (searchFocused) {
						registerZone.accept(new PopupAction(rowX, curY, rowW, rowH, PopupAction.Type.TOGGLE_MODULE, mod));
					}
					curY += rowH + rowGap;
				}
			}
		} finally {
			graphics.pose().popMatrix();
		}
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	record PopupAction(float x, float y, float w, float h, Type type, VisualModule module) {
		enum Type {
			CLEAR,
			CLOSE,
			TOGGLE_MODULE
		}
	}
}
