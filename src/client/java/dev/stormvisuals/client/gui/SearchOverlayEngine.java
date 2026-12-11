package dev.stormvisuals.client.gui;

import dev.stormvisuals.client.lang.StormLang;
import dev.stormvisuals.client.module.AucHelperModule;
import dev.stormvisuals.client.module.Category;
import dev.stormvisuals.client.module.ModuleManager;
import dev.stormvisuals.client.module.Setting;
import dev.stormvisuals.client.module.VisualModule;
import dev.stormvisuals.client.render.Color4;
import dev.stormvisuals.client.render.Render2D;
import dev.stormvisuals.client.render.font.MsdfFonts;
import dev.stormvisuals.client.render.icon.Icons;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Fully animated centered search overlay for StormClickGuiScreen.
 * Supports searching both modules and individual module settings,
 * pre-populated random suggestions, pure fade open/close, borderless design,
 * smooth height morphing, gliding hover/selection pill, and staggered row animations.
 */
final class SearchOverlayEngine {
	private static final int COL_TEXT_PRIMARY     = 0xFFF1F3F7;
	private static final int COL_TEXT_STRONG      = 0xFFDEE4ED;
	private static final int COL_TEXT_SECONDARY   = 0xFFB6BFCD;
	private static final int COL_TEXT_TERTIARY    = 0xFF9EA6B3;
	private static final int COL_TEXT_PLACEHOLDER = 0xFF8A94A3;

	private static final int MAX_VISIBLE_ROWS = 5;
	private static final float INPUT_H = 30f;
	private static final float SUBHEADER_H = 15f;
	private static final float ROW_H = 26f;
	private static final float ROW_GAP = 3f;
	private static final float LIST_PAD_TOP = 3f;
	private static final float LIST_PAD_BOT = 8f;

	private static final Random RNG = new Random();

	private static float lastPopupX, lastPopupY, lastPopupW, lastPopupH;
	private static float animatedPopupH = 0f;
	private static float scrollTarget = 0f;
	private static float scrollCurrent = 0f;
	private static float maxScroll = 0f;
	private static float highlightY = 0f;
	private static float highlightAlpha = 0f;
	private static float clearBtnAnim = 0f;
	private static float listRevealAnim = 1f;
	private static int selectedIndex = -1;
	private static String lastQuery = "";
	private static boolean wasOpen = false;
	private static List<SearchEntry> randomSuggestions = List.of();
	private static List<SearchEntry> currentEntries = List.of();

	private SearchOverlayEngine() {
	}

	static void onOpened() {
		scrollTarget = 0f;
		scrollCurrent = 0f;
		selectedIndex = -1;
		highlightAlpha = 0f;
		listRevealAnim = 0f;
		SearchInputHotkeys.clearSelection();
		regenerateRandomSuggestions();
	}

	static boolean isInsidePopup(double mx, double my) {
		return mx >= lastPopupX && mx <= lastPopupX + lastPopupW
			&& my >= lastPopupY && my <= lastPopupY + lastPopupH;
	}

	static void onScroll(double scrollY) {
		if (maxScroll > 0.5f) {
			scrollTarget = Math.clamp(scrollTarget - (float) scrollY * 26f, 0f, maxScroll);
		}
	}

	static void moveSelection(int delta) {
		if (currentEntries.isEmpty()) {
			selectedIndex = -1;
			return;
		}
		if (selectedIndex < 0) {
			selectedIndex = delta > 0 ? 0 : currentEntries.size() - 1;
		} else {
			selectedIndex = (selectedIndex + delta + currentEntries.size()) % currentEntries.size();
		}
		float rowTop = selectedIndex * (ROW_H + ROW_GAP);
		float rowBot = rowTop + ROW_H;
		float viewportH = MAX_VISIBLE_ROWS * ROW_H + (MAX_VISIBLE_ROWS - 1) * ROW_GAP;
		if (rowTop < scrollTarget) {
			scrollTarget = rowTop;
		} else if (rowBot > scrollTarget + viewportH) {
			scrollTarget = Math.clamp(rowBot - viewportH, 0f, maxScroll);
		}
	}

	@Nullable
	static SearchEntry getSelectedEntry() {
		if (selectedIndex >= 0 && selectedIndex < currentEntries.size()) {
			return currentEntries.get(selectedIndex);
		}
		return null;
	}

	private static void regenerateRandomSuggestions() {
		List<SearchEntry> settingPool = new ArrayList<>();
		List<SearchEntry> modulePool = new ArrayList<>();

		for (VisualModule mod : ModuleManager.get().getAll()) {
			modulePool.add(SearchEntry.ofModule(mod));
			for (Setting s : mod.getSettings()) {
				if (s.isVisible()) {
					settingPool.add(SearchEntry.ofSetting(mod, s));
				}
			}
		}

		Collections.shuffle(settingPool, RNG);
		Collections.shuffle(modulePool, RNG);

		List<SearchEntry> picked = new ArrayList<>(5);
		int sCount = Math.min(3, settingPool.size());
		for (int i = 0; i < sCount; i++) {
			picked.add(settingPool.get(i));
		}
		int mCount = Math.min(5 - picked.size(), modulePool.size());
		for (int i = 0; i < mCount; i++) {
			picked.add(modulePool.get(i));
		}
		Collections.shuffle(picked, RNG);
		randomSuggestions = picked;
	}

	private static List<SearchEntry> computeMatches(String query) {
		String q = query.trim().toLowerCase(Locale.ROOT);
		if (q.isEmpty()) {
			if (randomSuggestions.isEmpty()) {
				regenerateRandomSuggestions();
			}
			return randomSuggestions;
		}

		List<String> variants = SearchRussianMatcher.expandQuery(q);
		List<SearchEntry> exactModules = new ArrayList<>();
		List<SearchEntry> exactSettings = new ArrayList<>();
		List<SearchEntry> partialModules = new ArrayList<>();
		List<SearchEntry> partialSettings = new ArrayList<>();

		for (VisualModule mod : ModuleManager.get().getAll()) {
			int modScore = SearchRussianMatcher.matchModule(mod, q, variants);
			if (modScore == 2) {
				exactModules.add(SearchEntry.ofModule(mod));
			} else if (modScore == 1) {
				partialModules.add(SearchEntry.ofModule(mod));
			}

			for (Setting s : mod.getSettings()) {
				if (!s.isVisible()) continue;
				int setScore = SearchRussianMatcher.matchSetting(mod, s, q, variants);
				if (setScore == 2) {
					exactSettings.add(SearchEntry.ofSetting(mod, s));
				} else if (setScore == 1) {
					partialSettings.add(SearchEntry.ofSetting(mod, s));
				}
			}
		}

		List<SearchEntry> out = new ArrayList<>(24);
		addCapped(out, exactModules, 24);
		addCapped(out, exactSettings, 24);
		addCapped(out, partialModules, 24);
		addCapped(out, partialSettings, 24);
		return out;
	}

	private static void addCapped(List<SearchEntry> dst, List<SearchEntry> src, int cap) {
		for (SearchEntry e : src) {
			if (dst.size() >= cap) return;
			dst.add(e);
		}
	}

	static void render(
		GuiGraphicsExtractor graphics,
		GuiTheme theme,
		float time,
		float dt,
		float winX, float winY, float winW, float winH, float winRadius,
		boolean blurActive,
		float openAlpha,
		float popupAnim,
		boolean searchFocused,
		String searchQuery,
		int mouseX, int mouseY,
		Consumer<PopupAction> registerZone
	) {
		if (searchFocused && !wasOpen) {
			onOpened();
		}
		wasOpen = searchFocused;

		if (popupAnim <= 0.004f) {
			lastPopupW = 0f;
			lastPopupH = 0f;
			animatedPopupH = 0f;
			return;
		}

		if (!searchQuery.equals(lastQuery)) {
			lastQuery = searchQuery;
			scrollTarget = 0f;
			selectedIndex = -1;
		}

		// Pure fade open/close
		float alpha = AnimUtil.easeOutCubic(Math.clamp(popupAnim, 0f, 1f)) * openAlpha;
		listRevealAnim = Math.min(1f, listRevealAnim + dt * 5.2f);
		clearBtnAnim = AnimUtil.damp(clearBtnAnim, searchQuery.isEmpty() ? 0f : 1f, 16f, dt);

		// Soft dim over the ClickGUI window
		Render2D.rect(winX, winY, winW, winH)
			.radius(winRadius)
			.color(Color4.BLACK.withAlpha(0.50f * alpha))
			.draw(graphics);

		boolean hasQuery = !searchQuery.isBlank();
		currentEntries = computeMatches(searchQuery);
		int count = currentEntries.size();
		int visibleRows = Math.min(count, MAX_VISIBLE_ROWS);

		float popupW = Math.clamp(winW * 0.66f, 224f, 286f);
		float contentH = visibleRows > 0
			? 6f + visibleRows * ROW_H + Math.max(0, visibleRows - 1) * ROW_GAP + LIST_PAD_BOT
			: 32f;
		float targetPopupH = INPUT_H + contentH;

		if (animatedPopupH <= 1f) {
			animatedPopupH = targetPopupH;
		} else {
			animatedPopupH = AnimUtil.damp(animatedPopupH, targetPopupH, 11f, dt);
		}

		float totalListH = count > 0 ? count * ROW_H + Math.max(0, count - 1) * ROW_GAP : 0f;
		float viewportH = visibleRows > 0 ? visibleRows * ROW_H + Math.max(0, visibleRows - 1) * ROW_GAP : 0f;
		maxScroll = Math.max(0f, totalListH - viewportH);
		scrollTarget = Math.clamp(scrollTarget, 0f, maxScroll);
		scrollCurrent = AnimUtil.damp(scrollCurrent, scrollTarget, 14f, dt);

		float maxPopupH = INPUT_H + 6f
			+ MAX_VISIBLE_ROWS * ROW_H + (MAX_VISIBLE_ROWS - 1) * ROW_GAP + LIST_PAD_BOT;
		float popupX = winX + (winW - popupW) * 0.5f;
		float popupY = winY + (winH - maxPopupH) * 0.5f;

		lastPopupX = popupX;
		lastPopupY = popupY;
		lastPopupW = popupW;
		lastPopupH = animatedPopupH;

		float popupRadius = 11f;

		// Soft ambient shadow (no border!)
		Render2D.rect(popupX, popupY, popupW, animatedPopupH)
			.radius(popupRadius)
			.color(Color4.TRANSPARENT)
			.glow(20f, Color4.ofArgb(0x8A000000).mulAlpha(alpha))
			.draw(graphics);

		// Clean borderless opaque surface
		Color4 bg = Color4.lerp(theme.cardSurface(1f), Color4.ofArgb(0xFF0B0D10), 0.35f).withAlpha(1.0f);
		Render2D.rect(popupX, popupY, popupW, animatedPopupH)
			.radius(popupRadius)
			.color(bg)
			.alpha(alpha)
			.draw(graphics);

		// Search icon
		Icons.SEARCH.drawCentered(
			graphics,
			popupX + 15f,
			popupY + INPUT_H * 0.5f,
			8.6f,
			theme.primary().mulAlpha(alpha)
		);

		// Input text / placeholder with smooth breathing caret
		float textX = popupX + 27f;
		float textY = popupY + (INPUT_H - MsdfFonts.MEDIUM.capHeight(7.5f)) * 0.5f;
		float rightLimit = popupX + popupW - (clearBtnAnim > 0.05f ? 46f : 33f);
		float caretPulse = 0.25f + 0.75f * (0.5f + 0.5f * (float) Math.sin(time * 6.5f));

		if (searchQuery.isEmpty()) {
			if (searchFocused) {
				Render2D.rect(textX, popupY + 10.5f, 0.4f, INPUT_H - 21f)
					.color(Color4.WHITE.mulAlpha(alpha * caretPulse))
					.draw(graphics);
			}
			MsdfFonts.MEDIUM.draw(
				graphics,
				StormLang.t("search.placeholder"),
				textX + 1.4f,
				textY,
				7.5f,
				Color4.ofArgb(COL_TEXT_PLACEHOLDER).mulAlpha(alpha).toArgb()
			);
		} else {
			float textW = Math.min(MsdfFonts.MEDIUM.width(searchQuery, 7.5f), Math.max(0f, rightLimit - textX));
			if (searchFocused && SearchInputHotkeys.isAllSelected() && textW > 0.5f) {
				Render2D.rect(textX - 2f, popupY + 8f, textW + 4f, INPUT_H - 16f)
					.radius(3.5f)
					.color(theme.primary().withAlpha(0.28f * alpha))
					.draw(graphics);
			}
			MsdfFonts.MEDIUM.drawClippedFade(
				graphics,
				searchQuery,
				textX,
				textY,
				7.5f,
				Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(alpha).toArgb(),
				textX,
				rightLimit,
				8f
			);
			if (searchFocused && !SearchInputHotkeys.isAllSelected()) {
				float caretX = Math.min(textX + textW - 0.25f, rightLimit);
				Render2D.rect(caretX, popupY + 10.5f, 0.4f, INPUT_H - 21f)
					.color(Color4.WHITE.mulAlpha(alpha * caretPulse))
					.draw(graphics);
			}
		}

		// Animated clear (x) button
		if (clearBtnAnim > 0.02f) {
			float clearX = popupX + popupW - 41f;
			float clearY = popupY + (INPUT_H - 12f) * 0.5f;
			boolean clearHov = searchFocused && isInside(mouseX, mouseY, clearX, clearY, 12f, 12f);
			float ca = clearBtnAnim * alpha;
			Render2D.circle(clearX + 6f, clearY + 6f, 5.2f)
				.color(Color4.WHITE.withAlpha((clearHov ? 0.20f : 0.09f) * ca))
				.draw(graphics);
			Icons.CLOSE.drawCentered(graphics, clearX + 6f, clearY + 6f, 5.4f, Color4.ofArgb(COL_TEXT_STRONG).mulAlpha(ca));
			if (searchFocused) {
				registerZone.accept(new PopupAction(clearX, clearY, 12f, 12f, PopupAction.Type.CLEAR, null));
			}
		}

		// ESC keycap button
		float escW = 21f;
		float escH = 12.5f;
		float escX = popupX + popupW - escW - 8f;
		float escY = popupY + (INPUT_H - escH) * 0.5f;
		boolean escHov = searchFocused && isInside(mouseX, mouseY, escX, escY, escW, escH);
		Render2D.rect(escX, escY, escW, escH)
			.radius(4f)
			.color(theme.kbdSurface().withAlpha((escHov ? 0.92f : 0.60f) * alpha))
			.draw(graphics);
		MsdfFonts.MEDIUM.drawCenteredXY(
			graphics,
			"ESC",
			escX + escW * 0.5f,
			escY + escH * 0.5f,
			5.1f,
			Color4.ofArgb(escHov ? COL_TEXT_PRIMARY : COL_TEXT_PLACEHOLDER).mulAlpha(alpha).toArgb()
		);
		if (searchFocused) {
			registerZone.accept(new PopupAction(escX, escY, escW, escH, PopupAction.Type.CLOSE, null));
		}

		// Subtle hairline divider
		Render2D.rect(popupX + 10f, popupY + INPUT_H, popupW - 20f, 0.75f)
			.color(Color4.WHITE.withAlpha(0.06f * alpha))
			.draw(graphics);

		// Clipped list area (so morphing height and scrolling are silky smooth)
		float listX = popupX + 7f;
		float listY = popupY + INPUT_H + 6f;
		float listW = popupW - 14f;
		float listH = Math.max(0f, (popupY + animatedPopupH - LIST_PAD_BOT) - listY);

		if (listH > 2f) {
			graphics.enableScissor(
				(int) Math.floor(popupX + 2f),
				(int) Math.floor(listY - 1f),
				(int) Math.ceil(popupX + popupW - 2f),
				(int) Math.ceil(listY + listH + 1f)
			);
			try {
				if (currentEntries.isEmpty()) {
					MsdfFonts.MEDIUM.draw(
						graphics,
						StormLang.nothingFoundFor(searchQuery.trim()),
						popupX + 11f,
						listY + 6f,
						6.5f,
						Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(alpha).toArgb()
					);
				} else {
					// Determine active hover / keyboard-selected row for gliding highlight pill
					int hoveredIdx = -1;
					for (int i = 0; i < count; i++) {
						float ry = listY + i * (ROW_H + ROW_GAP) - scrollCurrent;
						if (searchFocused
							&& mouseY >= listY && mouseY <= listY + listH
							&& isInside(mouseX, mouseY, listX, ry, listW, ROW_H)) {
							hoveredIdx = i;
							break;
						}
					}
					int activeIdx = hoveredIdx >= 0 ? hoveredIdx : selectedIndex;
					if (activeIdx >= 0 && activeIdx < count) {
						float targetHY = listY + activeIdx * (ROW_H + ROW_GAP) - scrollCurrent;
						if (highlightAlpha < 0.05f) {
							highlightY = targetHY;
						} else {
							highlightY = AnimUtil.damp(highlightY, targetHY, 14f, dt);
						}
						highlightAlpha = AnimUtil.damp(highlightAlpha, 1f, 12f, dt);
					} else {
						highlightAlpha = AnimUtil.damp(highlightAlpha, 0f, 12f, dt);
					}

					// Gliding highlight pill
					if (highlightAlpha > 0.01f) {
						Color4 pillCol = Color4.lerp(theme.rowSelectedSurface(), theme.primary(), 0.14f)
							.withAlpha(0.75f * highlightAlpha * alpha);
						Render2D.rect(listX, highlightY, listW, ROW_H)
							.radius(6.5f)
							.color(pillCol)
							.draw(graphics);
					}

					// Draw each row smoothly without jerky resets
					for (int i = 0; i < count; i++) {
						float ry = listY + i * (ROW_H + ROW_GAP) - scrollCurrent;
						if (ry + ROW_H < listY - 4f || ry > listY + listH + 4f) {
							continue;
						}

						float rowReveal = AnimUtil.easeOutCubic(Math.clamp(listRevealAnim * 1.35f - i * 0.07f, 0f, 1f));
						float rowAlpha = alpha * rowReveal;

						SearchEntry entry = currentEntries.get(i);
						boolean isFocusedRow = (i == activeIdx);
						renderEntryRow(graphics, theme, dt, entry, listX, ry, listW, ROW_H, rowAlpha, isFocusedRow);

						if (searchFocused && ry + ROW_H > listY && ry < listY + listH) {
							registerZone.accept(new PopupAction(listX, ry, listW, ROW_H, PopupAction.Type.ACTIVATE_ENTRY, entry));
						}
					}
				}
			} finally {
				graphics.disableScissor();
			}

			// Subtle scrollbar if scrollable
			if (maxScroll > 1f && listH > 12f) {
				float thumbH = Math.max(16f, listH * (listH / (listH + maxScroll)));
				float thumbY = listY + (scrollCurrent / maxScroll) * (listH - thumbH);
				Render2D.rect(popupX + popupW - 4.2f, thumbY, 1.8f, thumbH)
					.radius(0.9f)
					.color(theme.scrollbarColor().mulAlpha(0.75f * alpha))
					.draw(graphics);
			}
		}
	}

	private static void renderEntryRow(
		GuiGraphicsExtractor graphics,
		GuiTheme theme,
		float dt,
		SearchEntry entry,
		float x, float y, float w, float h,
		float alpha,
		boolean active
	) {
		VisualModule mod = entry.module();
		Setting setting = entry.setting();

		if (setting == null) {
			// ---- MODULE ROW ----
			mod.toggleAnim = AnimUtil.damp(mod.toggleAnim, mod.isEnabled() ? 1f : 0f, 14f, dt);

			// Module name + category subtitle
			float textX = x + 8f;
			int nameCol = Color4.ofArgb(active || mod.isEnabled() ? COL_TEXT_PRIMARY : COL_TEXT_STRONG).mulAlpha(alpha).toArgb();
			MsdfFonts.MEDIUM.draw(graphics, StormLang.moduleName(mod.getName()), textX, y + 5.2f, 7.0f, nameCol);

			String sub = StormLang.searchModuleSub(mod.getCategory());
			MsdfFonts.MEDIUM.draw(graphics, sub, textX, y + 14.8f, 5.4f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(0.8f * alpha).toArgb());

			// Animated toggle switch on the right
			drawMiniToggle(graphics, theme, x + w - 25f, y + (h - 10f) * 0.5f, 18f, 10f, mod.toggleAnim, alpha);
		} else {
			// ---- SETTING ROW ----
			if (setting instanceof Setting.BooleanSetting bs) {
				bs.anim = AnimUtil.damp(bs.anim, bs.get() ? 1f : 0f, 14f, dt);
			}

			// Setting header ("Настройка <Module>") + specific setting name below
			float textX = x + 8f;
			int nameCol = Color4.ofArgb(active ? COL_TEXT_PRIMARY : COL_TEXT_STRONG).mulAlpha(alpha).toArgb();
			String title = StormLang.searchSettingTitle(mod);
			MsdfFonts.MEDIUM.drawClippedFade(graphics, title, textX, y + 5.2f, 6.9f, nameCol, textX, x + w - 58f, 6f);

			String sub = StormLang.settingName(setting.getName());
			MsdfFonts.MEDIUM.drawClippedFade(graphics, sub, textX, y + 14.8f, 5.4f, Color4.ofArgb(COL_TEXT_TERTIARY).mulAlpha(0.82f * alpha).toArgb(), textX, x + w - 58f, 6f);

			// Right-side interactive badge / toggle
			if (setting instanceof Setting.BooleanSetting bs) {
				drawMiniToggle(graphics, theme, x + w - 25f, y + (h - 10f) * 0.5f, 18f, 10f, bs.anim, alpha);
			} else if (setting instanceof Setting.ModeSetting ms) {
				ms.changeAnim = AnimUtil.damp(ms.changeAnim, 1f, 10f, dt);
				String val = StormLang.option(ms.get());
				float badgeW = Math.min(MsdfFonts.MEDIUM.width(val, 5.6f) + 10f, 68f);
				float badgeH = 13f;
				float bx = x + w - badgeW - 7f;
				float by = y + (h - badgeH) * 0.5f;
				Color4 pillBg = Color4.lerp(theme.primary().withAlpha(0.35f), theme.controlSurface().withAlpha(0.85f), ms.changeAnim);
				Render2D.rect(bx, by, badgeW, badgeH)
					.radius(4.5f)
					.color(pillBg.mulAlpha(alpha))
					.draw(graphics);
				MsdfFonts.MEDIUM.drawCenteredXY(graphics, val, bx + badgeW * 0.5f, by + badgeH * 0.5f, 5.6f, Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(alpha).toArgb());
			} else if (setting instanceof Setting.SliderSetting ss) {
				String val = ss.formattedValue();
				float badgeW = MsdfFonts.MEDIUM.width(val, 5.6f) + 10f;
				float badgeH = 13f;
				float bx = x + w - badgeW - 7f;
				float by = y + (h - badgeH) * 0.5f;
				Render2D.rect(bx, by, badgeW, badgeH)
					.radius(4.5f)
					.color(theme.controlSurface().withAlpha(0.75f * alpha))
					.draw(graphics);
				MsdfFonts.MEDIUM.drawCenteredXY(graphics, val, bx + badgeW * 0.5f, by + badgeH * 0.5f, 5.6f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());
			} else if (setting instanceof Setting.MultiModeSetting mms) {
				String val = mms.selectedCount() + "/" + mms.getOptions().size();
				float badgeW = MsdfFonts.MEDIUM.width(val, 5.6f) + 10f;
				float badgeH = 13f;
				float bx = x + w - badgeW - 7f;
				float by = y + (h - badgeH) * 0.5f;
				Render2D.rect(bx, by, badgeW, badgeH)
					.radius(4.5f)
					.color(theme.controlSurface().withAlpha(0.75f * alpha))
					.draw(graphics);
				MsdfFonts.MEDIUM.drawCenteredXY(graphics, val, bx + badgeW * 0.5f, by + badgeH * 0.5f, 5.6f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());
			} else if (setting instanceof Setting.ActionSetting as) {
				String val = StormLang.actionLabel(as.getButtonLabel());
				float badgeW = Math.min(MsdfFonts.MEDIUM.width(val, 5.5f) + 10f, 64f);
				float badgeH = 13f;
				float bx = x + w - badgeW - 7f;
				float by = y + (h - badgeH) * 0.5f;
				Render2D.rect(bx, by, badgeW, badgeH)
					.radius(4.5f)
					.color(theme.primary().withAlpha(0.24f * alpha))
					.draw(graphics);
				MsdfFonts.MEDIUM.drawCenteredXY(graphics, val, bx + badgeW * 0.5f, by + badgeH * 0.5f, 5.5f, Color4.ofArgb(COL_TEXT_PRIMARY).mulAlpha(alpha).toArgb());
			} else if (setting instanceof Setting.ColorSetting) {
				String val = StormLang.t("search.open");
				float badgeW = MsdfFonts.MEDIUM.width(val, 5.5f) + 10f;
				float badgeH = 13f;
				float bx = x + w - badgeW - 7f;
				float by = y + (h - badgeH) * 0.5f;
				Render2D.rect(bx, by, badgeW, badgeH)
					.radius(4.5f)
					.color(theme.controlSurface().withAlpha(0.72f * alpha))
					.draw(graphics);
				MsdfFonts.MEDIUM.drawCenteredXY(graphics, val, bx + badgeW * 0.5f, by + badgeH * 0.5f, 5.5f, Color4.ofArgb(COL_TEXT_SECONDARY).mulAlpha(alpha).toArgb());
			}
		}
	}

	private static void drawMiniToggle(
		GuiGraphicsExtractor graphics, GuiTheme theme,
		float x, float y, float w, float h, float anim, float alpha
	) {
		Color4 trackCol = Color4.lerp(theme.trackSurface(), theme.primary(), anim).mulAlpha(alpha);
		Render2D.rect(x, y, w, h)
			.radius(h * 0.5f)
			.color(trackCol)
			.draw(graphics);

		float knobR = (h - 3.4f) * 0.5f;
		float knobX = x + 1.7f + knobR + anim * (w - 3.4f - knobR * 2f);
		float knobY = y + h * 0.5f;
		Render2D.circle(knobX, knobY, knobR)
			.color(Color4.WHITE.withAlpha((0.78f + 0.22f * anim) * alpha))
			.draw(graphics);
	}

	private static String settingTypeLabel(Setting s) {
		if (s instanceof Setting.BooleanSetting) return "Переключатель";
		if (s instanceof Setting.ModeSetting) return "Режим";
		if (s instanceof Setting.SliderSetting) return "Слайдер";
		if (s instanceof Setting.MultiModeSetting) return "Выбор";
		if (s instanceof Setting.ColorSetting) return "Цвет";
		if (s instanceof Setting.ActionSetting) return "Действие";
		return "Настройка";
	}

	/**
	 * Executes the entry action. Returns true if the popup should close (e.g. navigating to a module).
	 */
	static boolean activateEntry(SearchEntry entry, Consumer<VisualModule> navigateToModule) {
		VisualModule mod = entry.module();
		Setting s = entry.setting();
		if (s == null) {
			mod.toggle();
			return false;
		}
		if (s instanceof Setting.BooleanSetting bs) {
			bs.toggle();
			return false;
		}
		if (s instanceof Setting.ModeSetting ms) {
			ms.cycleNext();
			return false;
		}
		if (s instanceof Setting.ActionSetting as) {
			as.trigger();
			return true;
		}
		// Slider, Color, MultiMode -> jump to module and expand its settings
		mod.setExpanded(true);
		navigateToModule.accept(mod);
		return true;
	}

	static Category resolveTabCategory(VisualModule mod) {
		return mod.getCategory();
	}

	static boolean isUtility(VisualModule mod) {
		return AucHelperModule.isUtilityModule(mod);
	}

	private static boolean isInside(double mx, double my, float x, float y, float w, float h) {
		return mx >= x && mx <= x + w && my >= y && my <= y + h;
	}

	record SearchEntry(VisualModule module, @Nullable Setting setting) {
		static SearchEntry ofModule(VisualModule m) {
			return new SearchEntry(m, null);
		}

		static SearchEntry ofSetting(VisualModule m, Setting s) {
			return new SearchEntry(m, s);
		}
	}

	record PopupAction(float x, float y, float w, float h, Type type, @Nullable SearchEntry entry) {
		enum Type {
			CLEAR,
			CLOSE,
			ACTIVATE_ENTRY
		}
	}
}
